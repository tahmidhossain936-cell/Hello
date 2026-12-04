package com.example.webrtc

import android.content.Context
import android.net.Uri
import android.provider.OpenableColumns
import com.example.core.crypto.CryptoManager
import com.example.data.local.HelloRoomDatabase
import com.example.data.local.LocalMediaEntity
import com.example.data.model.P2PTransfer
import com.example.data.model.TransferStatus
import com.example.data.repository.CallAndStatusRepository
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import org.webrtc.DataChannel
import org.webrtc.IceCandidate
import org.webrtc.MediaConstraints
import org.webrtc.MediaStream
import org.webrtc.PeerConnection
import org.webrtc.PeerConnectionFactory
import org.webrtc.RtpReceiver
import org.webrtc.SdpObserver
import org.webrtc.SessionDescription
import java.io.File
import java.io.FileOutputStream
import java.nio.ByteBuffer
import java.util.UUID

data class ActiveTransferUi(
    val transferId: String,
    val fileName: String,
    val fileSize: Long,
    val progress: Float,
    val status: TransferStatus,
    val localPath: String? = null,
    val error: String? = null
)

/**
 * Direct Peer-to-Peer file, photo, video, and voice transfer over WebRTC DataChannel.
 * NEVER uploads file bytes to Firebase or any cloud file storage.
 */
class P2pTransferManager(
    context: Context,
    private val repo: CallAndStatusRepository,
    private val roomDb: HelloRoomDatabase,
    private val cryptoManager: CryptoManager
) {
    private val appContext = context.applicationContext
    private val scope = CoroutineScope(Dispatchers.IO)
    private val peerConnections = mutableMapOf<String, PeerConnection>()
    private val jobs = mutableMapOf<String, Job>()

    private val _transfers = MutableStateFlow<Map<String, ActiveTransferUi>>(emptyMap())
    val transfers: StateFlow<Map<String, ActiveTransferUi>> = _transfers.asStateFlow()

    private val mediaDir: File
        get() = File(appContext.filesDir, "p2p_media").apply { mkdirs() }

    private val factory: PeerConnectionFactory by lazy {
        PeerConnectionFactory.initialize(
            PeerConnectionFactory.InitializationOptions.builder(appContext)
                .createInitializationOptions()
        )
        PeerConnectionFactory.builder().createPeerConnectionFactory()
    }

    private fun iceServers(): List<PeerConnection.IceServer> = listOf(
        PeerConnection.IceServer.builder("stun:stun.l.google.com:19302").createIceServer(),
        PeerConnection.IceServer.builder("stun:stun1.l.google.com:19302").createIceServer()
    )

    data class PreparedLocalFile(
        val file: File,
        val fileName: String,
        val mimeType: String,
        val size: Long,
        val sha256: String
    )

    fun copyUriToLocalAppFile(uri: Uri): Result<PreparedLocalFile> {
        return try {
            val resolver = appContext.contentResolver
            val mimeType = resolver.getType(uri) ?: "application/octet-stream"
            var displayName = "file_${System.currentTimeMillis()}"
            resolver.query(uri, null, null, null, null)?.use { cursor ->
                val idx = cursor.getColumnIndex(OpenableColumns.DISPLAY_NAME)
                if (idx >= 0 && cursor.moveToFirst()) {
                    displayName = cursor.getString(idx) ?: displayName
                }
            }
            val safeName = displayName.replace(Regex("[^a-zA-Z0-9._\\-]"), "_")
            val dest = File(mediaDir, "${UUID.randomUUID()}_$safeName")
            resolver.openInputStream(uri)?.use { input ->
                FileOutputStream(dest).use { output ->
                    input.copyTo(output)
                }
            } ?: return Result.failure(IllegalStateException("Unable to read selected file"))

            val sha256 = cryptoManager.sha256File(dest)
            Result.success(
                PreparedLocalFile(
                    file = dest,
                    fileName = displayName,
                    mimeType = mimeType,
                    size = dest.length(),
                    sha256 = sha256
                )
            )
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    suspend fun initiateOutgoingTransfer(
        myUid: String,
        chatId: String,
        receiverId: String,
        localFile: File,
        fileName: String,
        mimeType: String,
        transferType: String
    ): Result<String> {
        val transferId = "tr_${UUID.randomUUID().toString().replace("-", "").take(20)}"
        val sha256 = cryptoManager.sha256File(localFile)
        val fileSize = localFile.length()

        // Cache sender's own local copy immediately in Room
        roomDb.localMediaDao().upsert(
            LocalMediaEntity(
                transferId = transferId,
                chatId = chatId,
                fileName = fileName,
                mimeType = mimeType,
                fileSize = fileSize,
                sha256 = sha256,
                localPath = localFile.absolutePath,
                createdAtMillis = System.currentTimeMillis()
            )
        )

        _transfers.value = _transfers.value + (
            transferId to ActiveTransferUi(
                transferId = transferId,
                fileName = fileName,
                fileSize = fileSize,
                progress = 0f,
                status = TransferStatus.OFFERED,
                localPath = localFile.absolutePath
            )
        )

        val memberUids = listOf(myUid, receiverId).sorted()
        val rtcConfig = PeerConnection.RTCConfiguration(iceServers()).apply {
            sdpSemantics = PeerConnection.SdpSemantics.UNIFIED_PLAN
        }

        val pc = factory.createPeerConnection(rtcConfig, object : PeerConnection.Observer {
            override fun onIceCandidate(candidate: IceCandidate?) {
                if (candidate == null) return
                scope.launch {
                    repo.addTransferIceCandidate(
                        transferId = transferId,
                        memberUids = memberUids,
                        sdpMid = candidate.sdpMid ?: "",
                        sdpMLineIndex = candidate.sdpMLineIndex,
                        candidate = candidate.sdp
                    )
                }
            }

            override fun onConnectionChange(newState: PeerConnection.PeerConnectionState?) {
                if (newState == PeerConnection.PeerConnectionState.FAILED) {
                    markTransferFailed(transferId, "Direct P2P connection failed (NAT/TURN required)")
                }
            }

            override fun onSignalingChange(p0: PeerConnection.SignalingState?) {}
            override fun onIceConnectionChange(p0: PeerConnection.IceConnectionState?) {}
            override fun onIceConnectionReceivingChange(p0: Boolean) {}
            override fun onIceGatheringChange(p0: PeerConnection.IceGatheringState?) {}
            override fun onIceCandidatesRemoved(p0: Array<out IceCandidate>?) {}
            override fun onAddStream(p0: MediaStream?) {}
            override fun onRemoveStream(p0: MediaStream?) {}
            override fun onDataChannel(p0: DataChannel?) {}
            override fun onRenegotiationNeeded() {}
            override fun onAddTrack(p0: RtpReceiver?, p1: Array<out MediaStream>?) {}
        }) ?: return Result.failure(IllegalStateException("WebRTC initialization failed"))

        peerConnections[transferId] = pc
        val dc = pc.createDataChannel("hello-p2p-file", DataChannel.Init().apply { ordered = true })
        dc.registerObserver(object : DataChannel.Observer {
            override fun onBufferedAmountChange(previousAmount: Long) {}
            override fun onStateChange() {
                if (dc.state() == DataChannel.State.OPEN) {
                    scope.launch { streamFileOverDataChannel(transferId, localFile, dc) }
                }
            }
            override fun onMessage(buffer: DataChannel.Buffer?) {}
        })

        pc.createOffer(object : SdpObserver {
            override fun onCreateSuccess(desc: SessionDescription?) {
                if (desc == null) return
                pc.setLocalDescription(NoOpSdpObserver(), desc)
                scope.launch {
                    repo.createP2PTransferOffer(
                        transferId = transferId,
                        chatId = chatId,
                        receiverId = receiverId,
                        fileName = fileName,
                        mimeType = mimeType,
                        fileSize = fileSize,
                        sha256 = sha256,
                        transferType = transferType,
                        offerSdp = desc.description
                    )
                    listenForAnswerAndIce(transferId, myUid, pc)
                }
            }
            override fun onSetSuccess() {}
            override fun onCreateFailure(err: String?) {
                markTransferFailed(transferId, err ?: "Failed to create P2P offer")
            }
            override fun onSetFailure(err: String?) {}
        }, MediaConstraints())

        return Result.success(transferId)
    }

    fun acceptIncomingTransfer(myUid: String, transfer: P2PTransfer) {
        if (peerConnections.containsKey(transfer.id)) return
        val offerSdp = transfer.offerSdp ?: return
        val memberUids = transfer.memberUids

        _transfers.value = _transfers.value + (
            transfer.id to ActiveTransferUi(
                transferId = transfer.id,
                fileName = transfer.fileName,
                fileSize = transfer.fileSize,
                progress = 0f,
                status = TransferStatus.ACCEPTED
            )
        )

        val destFile = File(mediaDir, "${transfer.id}_${transfer.fileName.replace(Regex("[^a-zA-Z0-9._\\-]"), "_")}")
        var outStream: FileOutputStream? = FileOutputStream(destFile)
        var receivedBytes = 0L

        val rtcConfig = PeerConnection.RTCConfiguration(iceServers()).apply {
            sdpSemantics = PeerConnection.SdpSemantics.UNIFIED_PLAN
        }

        val pc = factory.createPeerConnection(rtcConfig, object : PeerConnection.Observer {
            override fun onIceCandidate(candidate: IceCandidate?) {
                if (candidate == null) return
                scope.launch {
                    repo.addTransferIceCandidate(
                        transferId = transfer.id,
                        memberUids = memberUids,
                        sdpMid = candidate.sdpMid ?: "",
                        sdpMLineIndex = candidate.sdpMLineIndex,
                        candidate = candidate.sdp
                    )
                }
            }

            override fun onDataChannel(dc: DataChannel?) {
                dc?.registerObserver(object : DataChannel.Observer {
                    override fun onBufferedAmountChange(previousAmount: Long) {}
                    override fun onStateChange() {}
                    override fun onMessage(buffer: DataChannel.Buffer?) {
                        val buf = buffer?.data ?: return
                        val bytes = ByteArray(buf.remaining())
                        buf.get(bytes)
                        runCatching {
                            outStream?.write(bytes)
                            receivedBytes += bytes.size
                            val progress = if (transfer.fileSize > 0L) {
                                (receivedBytes.toFloat() / transfer.fileSize).coerceIn(0f, 1f)
                            } else 1f
                            _transfers.value = _transfers.value + (
                                transfer.id to ActiveTransferUi(
                                    transferId = transfer.id,
                                    fileName = transfer.fileName,
                                    fileSize = transfer.fileSize,
                                    progress = progress,
                                    status = if (receivedBytes >= transfer.fileSize) TransferStatus.COMPLETED else TransferStatus.TRANSFERRING,
                                    localPath = destFile.absolutePath
                                )
                            )
                            if (receivedBytes >= transfer.fileSize) {
                                outStream?.flush()
                                outStream?.close()
                                outStream = null
                                scope.launch {
                                    val actualSha = cryptoManager.sha256File(destFile)
                                    if (transfer.sha256.isBlank() || actualSha == transfer.sha256) {
                                        roomDb.localMediaDao().upsert(
                                            LocalMediaEntity(
                                                transferId = transfer.id,
                                                chatId = transfer.chatId,
                                                fileName = transfer.fileName,
                                                mimeType = transfer.mimeType,
                                                fileSize = transfer.fileSize,
                                                sha256 = actualSha,
                                                localPath = destFile.absolutePath,
                                                createdAtMillis = System.currentTimeMillis()
                                            )
                                        )
                                        roomDb.messageCacheDao().attachLocalFilePath(transfer.id, destFile.absolutePath)
                                        repo.updateTransferStatus(transfer.id, TransferStatus.COMPLETED)
                                    } else {
                                        markTransferFailed(transfer.id, "File integrity check failed (SHA-256 mismatch)")
                                    }
                                }
                            }
                        }
                    }
                })
            }

            override fun onConnectionChange(newState: PeerConnection.PeerConnectionState?) {
                if (newState == PeerConnection.PeerConnectionState.FAILED) {
                    runCatching { outStream?.close() }
                    markTransferFailed(transfer.id, "Direct P2P connection failed (NAT/TURN required)")
                }
            }

            override fun onSignalingChange(p0: PeerConnection.SignalingState?) {}
            override fun onIceConnectionChange(p0: PeerConnection.IceConnectionState?) {}
            override fun onIceConnectionReceivingChange(p0: Boolean) {}
            override fun onIceGatheringChange(p0: PeerConnection.IceGatheringState?) {}
            override fun onIceCandidatesRemoved(p0: Array<out IceCandidate>?) {}
            override fun onAddStream(p0: MediaStream?) {}
            override fun onRemoveStream(p0: MediaStream?) {}
            override fun onRenegotiationNeeded() {}
            override fun onAddTrack(p0: RtpReceiver?, p1: Array<out MediaStream>?) {}
        }) ?: return

        peerConnections[transfer.id] = pc
        pc.setRemoteDescription(object : NoOpSdpObserver() {
            override fun onSetSuccess() {
                pc.createAnswer(object : NoOpSdpObserver() {
                    override fun onCreateSuccess(answer: SessionDescription?) {
                        if (answer == null) return
                        pc.setLocalDescription(NoOpSdpObserver(), answer)
                        scope.launch {
                            repo.updateTransferAnswer(transfer.id, answer.description, TransferStatus.ACCEPTED)
                            observeIceOnly(transfer.id, myUid, pc)
                        }
                    }
                }, MediaConstraints())
            }
        }, SessionDescription(SessionDescription.Type.OFFER, offerSdp))
    }

    fun cancelTransfer(transferId: String) {
        jobs.remove(transferId)?.cancel()
        peerConnections.remove(transferId)?.close()
        _transfers.value = _transfers.value[transferId]?.let {
            _transfers.value + (transferId to it.copy(status = TransferStatus.CANCELLED))
        } ?: _transfers.value
        scope.launch {
            repo.updateTransferStatus(transferId, TransferStatus.CANCELLED)
        }
    }

    private suspend fun streamFileOverDataChannel(transferId: String, file: File, dc: DataChannel) {
        repo.updateTransferStatus(transferId, TransferStatus.TRANSFERRING)
        val total = file.length().coerceAtLeast(1L)
        var sent = 0L
        val chunk = ByteArray(16 * 1024)
        file.inputStream().use { input ->
            while (true) {
                if (dc.state() != DataChannel.State.OPEN) break
                val read = input.read(chunk)
                if (read <= 0) break
                val buffer = DataChannel.Buffer(ByteBuffer.wrap(chunk.copyOf(read)), true)
                dc.send(buffer)
                sent += read
                val progress = (sent.toFloat() / total).coerceIn(0f, 1f)
                _transfers.value = _transfers.value[transferId]?.let {
                    _transfers.value + (transferId to it.copy(progress = progress, status = TransferStatus.TRANSFERRING))
                } ?: _transfers.value
            }
        }
        if (sent >= total) {
            _transfers.value = _transfers.value[transferId]?.let {
                _transfers.value + (transferId to it.copy(progress = 1f, status = TransferStatus.COMPLETED))
            } ?: _transfers.value
            repo.updateTransferStatus(transferId, TransferStatus.COMPLETED)
        }
    }

    private fun listenForAnswerAndIce(transferId: String, myUid: String, pc: PeerConnection) {
        var appliedAnswer = false
        jobs[transferId] = scope.launch {
            launch {
                repo.observeIncomingTransfers(myUid).collect { list ->
                    val tr = list.firstOrNull { it.id == transferId } ?: return@collect
                    if (!appliedAnswer && !tr.answerSdp.isNullOrBlank()) {
                        appliedAnswer = true
                        pc.setRemoteDescription(
                            NoOpSdpObserver(),
                            SessionDescription(SessionDescription.Type.ANSWER, tr.answerSdp)
                        )
                    }
                }
            }
            observeIceOnly(transferId, myUid, pc)
        }
    }

    private suspend fun observeIceOnly(transferId: String, myUid: String, pc: PeerConnection) {
        val seen = mutableSetOf<String>()
        repo.observeTransferIceCandidates(transferId, myUid).collect { candidates ->
            for (sig in candidates) {
                if (sig.senderId != myUid && seen.add(sig.id)) {
                    pc.addIceCandidate(IceCandidate(sig.sdpMid, sig.sdpMLineIndex.toInt(), sig.candidate))
                }
            }
        }
    }

    private fun markTransferFailed(transferId: String, msg: String) {
        _transfers.value = _transfers.value[transferId]?.let {
            _transfers.value + (transferId to it.copy(status = TransferStatus.FAILED, error = msg))
        } ?: _transfers.value
        scope.launch {
            repo.updateTransferStatus(transferId, TransferStatus.FAILED)
        }
    }

    private open class NoOpSdpObserver : SdpObserver {
        override fun onCreateSuccess(p0: SessionDescription?) {}
        override fun onSetSuccess() {}
        override fun onCreateFailure(p0: String?) {}
        override fun onSetFailure(p0: String?) {}
    }
}
