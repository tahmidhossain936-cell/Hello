package com.example.data.repository

import com.example.core.firestore.OperationType
import com.example.core.firestore.handleFirestoreError
import com.example.data.model.CallHistoryEntry
import com.example.data.model.CallSession
import com.example.data.model.CallState
import com.example.data.model.CallType
import com.example.data.model.IceCandidateSignal
import com.example.data.model.P2PTransfer
import com.example.data.model.StatusMediaType
import com.example.data.model.StatusPost
import com.example.data.model.StatusPrivacyMode
import com.example.data.model.TransferStatus
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.firestore.DocumentSnapshot
import com.google.firebase.firestore.FieldValue
import com.google.firebase.firestore.FirebaseFirestore
import com.google.firebase.firestore.FirebaseFirestoreException
import com.google.firebase.firestore.snapshots
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.emitAll
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.tasks.await
import java.util.UUID

class CallAndStatusRepository(
    private val db: FirebaseFirestore,
    private val auth: FirebaseAuth
) {
    fun observeIncomingCalls(myUid: String): Flow<List<CallSession>> = flow {
        if (auth.currentUser?.uid != myUid || myUid.isBlank()) {
            emit(emptyList())
            return@flow
        }
        val path = "calls"
        emitAll(
            db.collection("calls")
                .whereArrayContains("memberUids", myUid)
                .snapshots()
                .map { snap ->
                    snap.toObjects(CallSession::class.java, DocumentSnapshot.ServerTimestampBehavior.ESTIMATE)
                        .filter { it.state == CallState.RINGING.name && it.callerId != myUid }
                }
                .catch { error ->
                    val fsErr = generateSequence(error) { it.cause }
                        .filterIsInstance<FirebaseFirestoreException>()
                        .firstOrNull()
                    if (fsErr == null && error is CancellationException) throw error
                    if (auth.currentUser?.uid == myUid) {
                        handleFirestoreError(fsErr ?: error, OperationType.LIST, path)
                    }
                    throw error
                }
        )
    }

    fun observeCallSession(callId: String): Flow<CallSession?> = flow {
        if (auth.currentUser == null || callId.isBlank()) {
            emit(null)
            return@flow
        }
        emitAll(
            db.collection("calls").document(callId)
                .snapshots()
                .map { snap ->
                    if (snap.exists()) {
                        snap.toObject(CallSession::class.java, DocumentSnapshot.ServerTimestampBehavior.ESTIMATE)
                    } else null
                }
        )
    }

    fun observeCallIceCandidates(callId: String, myUid: String): Flow<List<IceCandidateSignal>> = flow {
        if (auth.currentUser?.uid != myUid || callId.isBlank()) {
            emit(emptyList())
            return@flow
        }
        emitAll(
            db.collection("calls").document(callId).collection("iceCandidates")
                .whereArrayContains("memberUids", myUid)
                .snapshots()
                .map { snap ->
                    snap.toObjects(IceCandidateSignal::class.java, DocumentSnapshot.ServerTimestampBehavior.ESTIMATE)
                }
        )
    }

    fun observeCallHistory(myUid: String): Flow<List<CallHistoryEntry>> = flow {
        if (auth.currentUser?.uid != myUid || myUid.isBlank()) {
            emit(emptyList())
            return@flow
        }
        val path = "users/$myUid/callHistory"
        emitAll(
            db.collection("users").document(myUid).collection("callHistory")
                .snapshots()
                .map { snap ->
                    snap.toObjects(CallHistoryEntry::class.java, DocumentSnapshot.ServerTimestampBehavior.ESTIMATE)
                        .sortedByDescending { it.createdAt?.toDate()?.time ?: 0L }
                }
                .catch { error ->
                    val fsErr = generateSequence(error) { it.cause }
                        .filterIsInstance<FirebaseFirestoreException>()
                        .firstOrNull()
                    if (fsErr == null && error is CancellationException) throw error
                    if (auth.currentUser?.uid == myUid) {
                        handleFirestoreError(fsErr ?: error, OperationType.LIST, path)
                    }
                    throw error
                }
        )
    }

    suspend fun createCallSession(
        callId: String,
        callerName: String,
        receiverId: String,
        receiverName: String,
        memberUids: List<String>,
        callType: CallType,
        offerSdp: String,
        groupId: String? = null
    ): Result<Unit> {
        val myUid = auth.currentUser?.uid ?: return Result.failure(IllegalStateException("Not authenticated"))
        val path = "calls/$callId"
        return try {
            val payload = mutableMapOf<String, Any?>(
                "callerId" to myUid,
                "callerName" to callerName.ifBlank { "Caller" }.take(80),
                "receiverId" to receiverId,
                "receiverName" to receiverName.ifBlank { "Receiver" }.take(80),
                "groupId" to groupId,
                "memberUids" to memberUids.distinct(),
                "callType" to callType.name,
                "state" to CallState.RINGING.name,
                "offerSdp" to offerSdp,
                "durationSeconds" to 0L,
                "createdAt" to FieldValue.serverTimestamp(),
                "updatedAt" to FieldValue.serverTimestamp()
            ).filterValues { it != null } as Map<String, Any>
            db.collection("calls").document(callId).set(payload).await()
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.CREATE, path)
            Result.failure(e)
        }
    }

    suspend fun updateCallAnswer(callId: String, answerSdp: String): Result<Unit> {
        val path = "calls/$callId"
        return try {
            db.collection("calls").document(callId).update(
                mapOf(
                    "state" to CallState.ACTIVE.name,
                    "answerSdp" to answerSdp,
                    "updatedAt" to FieldValue.serverTimestamp()
                )
            ).await()
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.UPDATE, path)
            Result.failure(e)
        }
    }

    suspend fun updateCallTerminalState(
        callId: String,
        state: CallState,
        durationSeconds: Long
    ): Result<Unit> {
        val path = "calls/$callId"
        return try {
            db.collection("calls").document(callId).update(
                mapOf(
                    "state" to state.name,
                    "durationSeconds" to durationSeconds.coerceAtLeast(0L),
                    "updatedAt" to FieldValue.serverTimestamp()
                )
            ).await()
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.UPDATE, path)
            Result.failure(e)
        }
    }

    suspend fun addCallIceCandidate(
        callId: String,
        memberUids: List<String>,
        sdpMid: String,
        sdpMLineIndex: Int,
        candidate: String
    ) {
        val myUid = auth.currentUser?.uid ?: return
        val candidateId = UUID.randomUUID().toString()
        try {
            db.collection("calls").document(callId)
                .collection("iceCandidates").document(candidateId)
                .set(
                    mapOf(
                        "senderId" to myUid,
                        "memberUids" to memberUids.distinct(),
                        "sdpMid" to sdpMid,
                        "sdpMLineIndex" to sdpMLineIndex.toLong(),
                        "candidate" to candidate.take(2048),
                        "createdAt" to FieldValue.serverTimestamp()
                    )
                ).await()
        } catch (_: Exception) {
        }
    }

    suspend fun logCallHistory(
        peerUid: String,
        peerName: String,
        direction: String,
        callType: CallType,
        durationSeconds: Long,
        state: CallState
    ): Result<Unit> {
        val myUid = auth.currentUser?.uid ?: return Result.success(Unit)
        val entryId = UUID.randomUUID().toString()
        val path = "users/$myUid/callHistory/$entryId"
        return try {
            db.collection("users").document(myUid)
                .collection("callHistory").document(entryId)
                .set(
                    mapOf(
                        "peerUid" to peerUid,
                        "peerName" to peerName.ifBlank { "Contact" }.take(80),
                        "direction" to direction,
                        "callType" to callType.name,
                        "durationSeconds" to durationSeconds.coerceAtLeast(0L),
                        "state" to state.name,
                        "createdAt" to FieldValue.serverTimestamp()
                    )
                ).await()
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.CREATE, path)
            Result.failure(e)
        }
    }

    // --- P2P Transfers (Signaling Metadata ONLY, NEVER file contents) ---
    fun observeIncomingTransfers(myUid: String): Flow<List<P2PTransfer>> = flow {
        if (auth.currentUser?.uid != myUid || myUid.isBlank()) {
            emit(emptyList())
            return@flow
        }
        emitAll(
            db.collection("transfers")
                .whereArrayContains("memberUids", myUid)
                .snapshots()
                .map { snap ->
                    snap.toObjects(P2PTransfer::class.java, DocumentSnapshot.ServerTimestampBehavior.ESTIMATE)
                        .sortedByDescending { it.createdAt?.toDate()?.time ?: 0L }
                }
        )
    }

    suspend fun createP2PTransferOffer(
        transferId: String,
        chatId: String,
        receiverId: String,
        fileName: String,
        mimeType: String,
        fileSize: Long,
        sha256: String,
        transferType: String,
        offerSdp: String
    ): Result<Unit> {
        val myUid = auth.currentUser?.uid ?: return Result.failure(IllegalStateException("Not authenticated"))
        val path = "transfers/$transferId"
        return try {
            db.collection("transfers").document(transferId).set(
                mapOf(
                    "chatId" to chatId,
                    "senderId" to myUid,
                    "receiverId" to receiverId,
                    "memberUids" to listOf(myUid, receiverId).sorted(),
                    "fileName" to fileName.take(255),
                    "mimeType" to mimeType.take(128),
                    "fileSize" to fileSize,
                    "sha256" to sha256,
                    "transferType" to transferType,
                    "status" to TransferStatus.OFFERED.name,
                    "offerSdp" to offerSdp,
                    "createdAt" to FieldValue.serverTimestamp(),
                    "updatedAt" to FieldValue.serverTimestamp()
                )
            ).await()
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.CREATE, path)
            Result.failure(e)
        }
    }

    suspend fun updateTransferAnswer(
        transferId: String,
        answerSdp: String,
        status: TransferStatus = TransferStatus.ACCEPTED
    ): Result<Unit> {
        val path = "transfers/$transferId"
        return try {
            db.collection("transfers").document(transferId).update(
                mapOf(
                    "status" to status.name,
                    "answerSdp" to answerSdp,
                    "updatedAt" to FieldValue.serverTimestamp()
                )
            ).await()
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.UPDATE, path)
            Result.failure(e)
        }
    }

    suspend fun updateTransferStatus(transferId: String, status: TransferStatus): Result<Unit> {
        val path = "transfers/$transferId"
        return try {
            db.collection("transfers").document(transferId).update(
                mapOf(
                    "status" to status.name,
                    "updatedAt" to FieldValue.serverTimestamp()
                )
            ).await()
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.UPDATE, path)
            Result.failure(e)
        }
    }

    suspend fun addTransferIceCandidate(
        transferId: String,
        memberUids: List<String>,
        sdpMid: String,
        sdpMLineIndex: Int,
        candidate: String
    ) {
        val myUid = auth.currentUser?.uid ?: return
        val candidateId = UUID.randomUUID().toString()
        try {
            db.collection("transfers").document(transferId)
                .collection("iceCandidates").document(candidateId)
                .set(
                    mapOf(
                        "senderId" to myUid,
                        "memberUids" to memberUids.distinct(),
                        "sdpMid" to sdpMid,
                        "sdpMLineIndex" to sdpMLineIndex.toLong(),
                        "candidate" to candidate.take(2048),
                        "createdAt" to FieldValue.serverTimestamp()
                    )
                ).await()
        } catch (_: Exception) {
        }
    }

    fun observeTransferIceCandidates(transferId: String, myUid: String): Flow<List<IceCandidateSignal>> = flow {
        if (auth.currentUser?.uid != myUid || transferId.isBlank()) {
            emit(emptyList())
            return@flow
        }
        emitAll(
            db.collection("transfers").document(transferId).collection("iceCandidates")
                .whereArrayContains("memberUids", myUid)
                .snapshots()
                .map { snap ->
                    snap.toObjects(IceCandidateSignal::class.java, DocumentSnapshot.ServerTimestampBehavior.ESTIMATE)
                }
        )
    }

    // --- 24h Status Updates ---
    fun observeActiveStatuses(myUid: String): Flow<List<StatusPost>> = flow {
        if (auth.currentUser?.uid != myUid || myUid.isBlank()) {
            emit(emptyList())
            return@flow
        }
        val path = "statuses"
        emitAll(
            db.collection("statuses")
                .whereEqualTo("privacyMode", StatusPrivacyMode.ALL_CONTACTS.name)
                .snapshots()
                .map { snap ->
                    val now = System.currentTimeMillis()
                    snap.toObjects(StatusPost::class.java, DocumentSnapshot.ServerTimestampBehavior.ESTIMATE)
                        .filter { it.expiresAtMillis > now }
                        .sortedByDescending { it.createdAt?.toDate()?.time ?: 0L }
                }
                .catch { error ->
                    val fsErr = generateSequence(error) { it.cause }
                        .filterIsInstance<FirebaseFirestoreException>()
                        .firstOrNull()
                    if (fsErr == null && error is CancellationException) throw error
                    if (auth.currentUser?.uid == myUid) {
                        handleFirestoreError(fsErr ?: error, OperationType.LIST, path)
                    }
                    throw error
                }
        )
    }

    fun observeMyStatuses(myUid: String): Flow<List<StatusPost>> = flow {
        if (auth.currentUser?.uid != myUid || myUid.isBlank()) {
            emit(emptyList())
            return@flow
        }
        val path = "statuses"
        emitAll(
            db.collection("statuses")
                .whereEqualTo("authorId", myUid)
                .snapshots()
                .map { snap ->
                    val now = System.currentTimeMillis()
                    snap.toObjects(StatusPost::class.java, DocumentSnapshot.ServerTimestampBehavior.ESTIMATE)
                        .filter { it.expiresAtMillis > now }
                        .sortedByDescending { it.createdAt?.toDate()?.time ?: 0L }
                }
                .catch { error ->
                    val fsErr = generateSequence(error) { it.cause }
                        .filterIsInstance<FirebaseFirestoreException>()
                        .firstOrNull()
                    if (fsErr == null && error is CancellationException) throw error
                    if (auth.currentUser?.uid == myUid) {
                        handleFirestoreError(fsErr ?: error, OperationType.LIST, path)
                    }
                    throw error
                }
        )
    }

    suspend fun postStatus(
        authorName: String,
        mediaType: StatusMediaType,
        textContent: String,
        backgroundColorHex: String,
        privacyMode: StatusPrivacyMode,
        allowedViewerUids: List<String> = emptyList(),
        mediaTransferId: String? = null,
        mediaFileName: String? = null,
        mediaMimeType: String? = null
    ): Result<String> {
        val myUid = auth.currentUser?.uid ?: return Result.failure(IllegalStateException("Not authenticated"))
        val statusId = UUID.randomUUID().toString()
        val path = "statuses/$statusId"
        val expiresAt = System.currentTimeMillis() + 24L * 60L * 60L * 1000L
        return try {
            val payload = mutableMapOf<String, Any?>(
                "authorId" to myUid,
                "authorName" to authorName.ifBlank { "User" }.take(80),
                "mediaType" to mediaType.name,
                "textContent" to textContent.trim().take(700),
                "backgroundColorHex" to backgroundColorHex,
                "mediaTransferId" to mediaTransferId,
                "mediaFileName" to mediaFileName?.take(255),
                "mediaMimeType" to mediaMimeType?.take(128),
                "privacyMode" to privacyMode.name,
                "allowedViewerUids" to allowedViewerUids.take(100),
                "viewerUids" to emptyList<String>(),
                "expiresAtMillis" to expiresAt,
                "createdAt" to FieldValue.serverTimestamp(),
                "updatedAt" to FieldValue.serverTimestamp()
            ).filterValues { it != null } as Map<String, Any>

            db.collection("statuses").document(statusId).set(payload).await()
            Result.success(statusId)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.CREATE, path)
            Result.failure(e)
        }
    }

    suspend fun markStatusViewed(status: StatusPost): Result<Unit> {
        val myUid = auth.currentUser?.uid ?: return Result.success(Unit)
        if (status.authorId == myUid || myUid in status.viewerUids) return Result.success(Unit)
        val path = "statuses/${status.id}"
        return try {
            val updated = (status.viewerUids + myUid).distinct().take(100)
            db.collection("statuses").document(status.id).update(
                mapOf(
                    "viewerUids" to updated,
                    "updatedAt" to FieldValue.serverTimestamp()
                )
            ).await()
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.UPDATE, path)
            Result.failure(e)
        }
    }

    suspend fun deleteStatus(statusId: String): Result<Unit> {
        val path = "statuses/$statusId"
        return try {
            db.collection("statuses").document(statusId).delete().await()
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.DELETE, path)
            Result.failure(e)
        }
    }
}
