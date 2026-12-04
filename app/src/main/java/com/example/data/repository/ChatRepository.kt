package com.example.data.repository

import android.util.Base64
import com.example.core.crypto.CryptoManager
import com.example.core.firestore.OperationType
import com.example.core.firestore.handleFirestoreError
import com.example.data.local.CachedMessageEntity
import com.example.data.local.HelloRoomDatabase
import com.example.data.local.PendingOutboxEntity
import com.example.data.model.DecryptedMessage
import com.example.data.model.DeliveryStatus
import com.example.data.model.FirestorePrivateMessage
import com.example.data.model.MessageType
import com.example.data.model.PrivateChat
import com.example.data.model.UserChatState
import com.example.data.model.UserProfile
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.firestore.DocumentSnapshot
import com.google.firebase.firestore.FieldValue
import com.google.firebase.firestore.FirebaseFirestore
import com.google.firebase.firestore.FirebaseFirestoreException
import com.google.firebase.firestore.Query
import com.google.firebase.firestore.snapshots
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.emitAll
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.tasks.await
import java.nio.charset.StandardCharsets
import java.util.UUID

class ChatRepository(
    private val db: FirebaseFirestore,
    private val auth: FirebaseAuth,
    private val roomDb: HelloRoomDatabase,
    private val cryptoManager: CryptoManager
) {
    private val messageCacheDao = roomDb.messageCacheDao()
    private val outboxDao = roomDb.outboxDao()

    fun deterministicChatId(uidA: String, uidB: String): String =
        listOf(uidA, uidB).sorted().joinToString("_")

    fun observePrivateChats(uid: String): Flow<List<PrivateChat>> = flow {
        if (auth.currentUser?.uid != uid || uid.isBlank()) {
            emit(emptyList())
            return@flow
        }
        val path = "privateChats"
        emitAll(
            db.collection("privateChats")
                .whereArrayContains("memberUids", uid)
                .snapshots()
                .map { snap ->
                    snap.toObjects(PrivateChat::class.java, DocumentSnapshot.ServerTimestampBehavior.ESTIMATE)
                        .sortedByDescending { it.lastMessageAt?.toDate()?.time ?: 0L }
                }
                .catch { error ->
                    val fsErr = generateSequence(error) { it.cause }
                        .filterIsInstance<FirebaseFirestoreException>()
                        .firstOrNull()
                    if (fsErr == null && error is CancellationException) throw error
                    if (auth.currentUser?.uid == uid) {
                        handleFirestoreError(fsErr ?: error, OperationType.LIST, path)
                    }
                    throw error
                }
        )
    }

    fun observeChatStates(uid: String): Flow<Map<String, UserChatState>> = flow {
        if (auth.currentUser?.uid != uid || uid.isBlank()) {
            emit(emptyMap())
            return@flow
        }
        val path = "users/$uid/chatStates"
        emitAll(
            db.collection("users").document(uid).collection("chatStates")
                .snapshots()
                .map { snap ->
                    snap.toObjects(UserChatState::class.java, DocumentSnapshot.ServerTimestampBehavior.ESTIMATE)
                        .associateBy { it.chatId }
                }
                .catch { error ->
                    val fsErr = generateSequence(error) { it.cause }
                        .filterIsInstance<FirebaseFirestoreException>()
                        .firstOrNull()
                    if (fsErr == null && error is CancellationException) throw error
                    if (auth.currentUser?.uid == uid) {
                        handleFirestoreError(fsErr ?: error, OperationType.LIST, path)
                    }
                    throw error
                }
        )
    }

    fun observePrivateMessages(
        chatId: String,
        myUid: String,
        peerProfile: UserProfile?,
        limit: Long = 50L
    ): Flow<List<DecryptedMessage>> = flow {
        if (auth.currentUser?.uid != myUid || chatId.isBlank()) {
            emit(emptyList())
            return@flow
        }
        val path = "privateChats/$chatId/messages"
        emitAll(
            db.collection("privateChats").document(chatId).collection("messages")
                .whereArrayContains("memberUids", myUid)
                .orderBy("createdAt", Query.Direction.DESCENDING)
                .limit(limit)
                .snapshots()
                .map { snap ->
                    val rawList = snap.toObjects(
                        FirestorePrivateMessage::class.java,
                        DocumentSnapshot.ServerTimestampBehavior.ESTIMATE
                    ).reversed()

                    val decrypted = rawList.map { msg ->
                        val plainText = decryptMessageText(myUid, peerProfile, msg)
                        val localMedia = msg.transferId?.let { roomDb.localMediaDao().getByTransferId(it) }
                        DecryptedMessage(
                            id = msg.id,
                            chatId = chatId,
                            senderId = msg.senderId,
                            senderName = if (msg.senderId == myUid) "You" else (peerProfile?.displayName ?: "Contact"),
                            text = plainText,
                            messageType = MessageType.safeValueOf(msg.messageType),
                            replyToMessageId = msg.replyToMessageId,
                            replyToPreview = msg.replyToPreview,
                            forwarded = msg.forwarded,
                            edited = msg.edited,
                            deleted = msg.deleted,
                            status = DeliveryStatus.safeValueOf(msg.status),
                            reactions = msg.reactions,
                            transferId = msg.transferId,
                            fileName = msg.fileName,
                            mimeType = msg.mimeType,
                            fileSize = msg.fileSize,
                            fileSha256 = msg.fileSha256,
                            durationMs = msg.durationMs,
                            localFilePath = localMedia?.localPath,
                            createdAtMillis = msg.createdAt?.toDate()?.time ?: System.currentTimeMillis()
                        )
                    }

                    // Cache locally in Room for offline access & backup
                    if (decrypted.isNotEmpty()) {
                        messageCacheDao.upsertMessages(
                            decrypted.map {
                                CachedMessageEntity(
                                    messageId = it.id,
                                    chatId = chatId,
                                    isGroup = false,
                                    senderId = it.senderId,
                                    senderName = it.senderName,
                                    text = it.text,
                                    messageType = it.messageType.name,
                                    replyToMessageId = it.replyToMessageId,
                                    replyToPreview = it.replyToPreview,
                                    forwarded = it.forwarded,
                                    edited = it.edited,
                                    deleted = it.deleted,
                                    status = it.status.name,
                                    transferId = it.transferId,
                                    fileName = it.fileName,
                                    mimeType = it.mimeType,
                                    fileSize = it.fileSize,
                                    fileSha256 = it.fileSha256,
                                    durationMs = it.durationMs,
                                    localFilePath = it.localFilePath,
                                    createdAtMillis = it.createdAtMillis
                                )
                            }
                        )
                    }
                    decrypted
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

    fun observeCachedMessages(chatId: String): Flow<List<DecryptedMessage>> =
        messageCacheDao.observeMessagesForChat(chatId).map { list ->
            list.map {
                DecryptedMessage(
                    id = it.messageId,
                    chatId = it.chatId,
                    senderId = it.senderId,
                    senderName = it.senderName,
                    text = it.text,
                    messageType = MessageType.safeValueOf(it.messageType),
                    replyToMessageId = it.replyToMessageId,
                    replyToPreview = it.replyToPreview,
                    forwarded = it.forwarded,
                    edited = it.edited,
                    deleted = it.deleted,
                    status = DeliveryStatus.safeValueOf(it.status),
                    transferId = it.transferId,
                    fileName = it.fileName,
                    mimeType = it.mimeType,
                    fileSize = it.fileSize,
                    fileSha256 = it.fileSha256,
                    durationMs = it.durationMs,
                    localFilePath = it.localFilePath,
                    createdAtMillis = it.createdAtMillis
                )
            }
        }

    fun observeTypingUsers(chatId: String, myUid: String): Flow<List<String>> = flow {
        if (auth.currentUser?.uid != myUid || chatId.isBlank()) {
            emit(emptyList())
            return@flow
        }
        val path = "typing/$chatId/users"
        emitAll(
            db.collection("typing").document(chatId).collection("users")
                .whereArrayContains("memberUids", myUid)
                .snapshots()
                .map { snap ->
                    val now = System.currentTimeMillis()
                    snap.documents.mapNotNull { doc ->
                        val uid = doc.getString("uid") ?: return@mapNotNull null
                        val typing = doc.getBoolean("typing") ?: false
                        val updated = doc.getTimestamp("updatedAt")?.toDate()?.time ?: 0L
                        if (uid != myUid && typing && (now - updated) < 12_000L) uid else null
                    }
                }
                .catch { error ->
                    val fsErr = generateSequence(error) { it.cause }
                        .filterIsInstance<FirebaseFirestoreException>()
                        .firstOrNull()
                    if (fsErr == null && error is CancellationException) throw error
                    emit(emptyList())
                }
        )
    }

    suspend fun getOrCreatePrivateChat(peer: UserProfile, myProfile: UserProfile): Result<String> {
        val myUid = auth.currentUser?.uid
            ?: return Result.failure(IllegalStateException("Not authenticated"))
        val chatId = deterministicChatId(myUid, peer.uid)
        val path = "privateChats/$chatId"
        return try {
            val docRef = db.collection("privateChats").document(chatId)
            val snap = docRef.get().await()
            if (!snap.exists()) {
                val members = listOf(myUid, peer.uid).sorted()
                docRef.set(
                    mapOf(
                        "memberUids" to members,
                        "memberNames" to mapOf(
                            myUid to myProfile.displayName,
                            peer.uid to peer.displayName
                        ),
                        "createdBy" to myUid,
                        "lastMessagePreview" to "",
                        "lastMessageSenderId" to myUid,
                        "lastMessageType" to MessageType.TEXT.name,
                        "lastMessageAt" to FieldValue.serverTimestamp(),
                        "createdAt" to FieldValue.serverTimestamp(),
                        "updatedAt" to FieldValue.serverTimestamp()
                    )
                ).await()
            }
            Result.success(chatId)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.CREATE, path)
            Result.failure(e)
        }
    }

    suspend fun sendPrivateMessage(
        chatId: String,
        peer: UserProfile,
        myProfile: UserProfile,
        plaintext: String,
        messageType: MessageType = MessageType.TEXT,
        replyToMessageId: String? = null,
        replyToPreview: String? = null,
        forwarded: Boolean = false,
        transferId: String? = null,
        fileName: String? = null,
        mimeType: String? = null,
        fileSize: Long? = null,
        fileSha256: String? = null,
        durationMs: Long? = null
    ): Result<String> {
        val myUid = auth.currentUser?.uid
            ?: return Result.failure(IllegalStateException("Not authenticated"))
        if (plaintext.isBlank() && transferId.isNullOrBlank()) {
            return Result.failure(IllegalArgumentException("Message cannot be empty"))
        }

        val messageId = UUID.randomUUID().toString()
        val path = "privateChats/$chatId/messages/$messageId"
        return try {
            // Ensure parent chat exists
            getOrCreatePrivateChat(peer, myProfile).getOrThrow()

            val myPubKey = cryptoManager.getPublicKeyBase64(myUid)
            val useE2ee = peer.publicIdentityKey.isNotBlank()
            val payloadCiphertext: String
            val payloadIv: String
            if (useE2ee) {
                val enc = cryptoManager.encryptForPeer(myUid, peer.publicIdentityKey, plaintext)
                payloadCiphertext = enc.ciphertextBase64
                payloadIv = enc.ivBase64
            } else {
                payloadCiphertext = Base64.encodeToString(plaintext.toByteArray(StandardCharsets.UTF_8), Base64.NO_WRAP)
                payloadIv = ""
            }

            val members = listOf(myUid, peer.uid).sorted()
            val messageMap = mutableMapOf<String, Any?>(
                "senderId" to myUid,
                "memberUids" to members,
                "ciphertext" to payloadCiphertext,
                "iv" to payloadIv,
                "senderPublicKey" to myPubKey,
                "encrypted" to useE2ee,
                "messageType" to messageType.name,
                "replyToMessageId" to replyToMessageId?.takeIf { it.isNotBlank() },
                "replyToPreview" to replyToPreview?.take(200)?.takeIf { it.isNotBlank() },
                "forwarded" to forwarded,
                "edited" to false,
                "deleted" to false,
                "status" to DeliveryStatus.SENT.name,
                "reactions" to emptyMap<String, String>(),
                "transferId" to transferId,
                "fileName" to fileName?.take(255),
                "mimeType" to mimeType?.take(128),
                "fileSize" to fileSize,
                "fileSha256" to fileSha256,
                "durationMs" to durationMs,
                "createdAt" to FieldValue.serverTimestamp(),
                "updatedAt" to FieldValue.serverTimestamp()
            ).filterValues { it != null } as Map<String, Any>

            db.collection("privateChats").document(chatId)
                .collection("messages").document(messageId)
                .set(messageMap)
                .await()

            val preview = when (messageType) {
                MessageType.TEXT -> if (useE2ee) "Encrypted message" else plaintext.take(120)
                MessageType.IMAGE -> "Photo (${fileName ?: "P2P"})"
                MessageType.VIDEO -> "Video (${fileName ?: "P2P"})"
                MessageType.VOICE -> "Voice message"
                MessageType.FILE -> "File: ${fileName ?: "Attachment"}"
                MessageType.SYSTEM -> plaintext.take(120)
            }

            db.collection("privateChats").document(chatId).update(
                mapOf(
                    "lastMessagePreview" to preview,
                    "lastMessageSenderId" to myUid,
                    "lastMessageType" to messageType.name,
                    "lastMessageAt" to FieldValue.serverTimestamp(),
                    "memberNames" to mapOf(myUid to myProfile.displayName, peer.uid to peer.displayName),
                    "updatedAt" to FieldValue.serverTimestamp()
                )
            ).await()

            Result.success(messageId)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            // Queue text messages locally in Room outbox for offline retry
            if (messageType == MessageType.TEXT) {
                outboxDao.enqueue(
                    PendingOutboxEntity(
                        localId = messageId,
                        chatId = chatId,
                        isGroup = false,
                        peerUid = peer.uid,
                        plaintext = plaintext,
                        messageType = messageType.name,
                        replyToMessageId = replyToMessageId,
                        replyToPreview = replyToPreview,
                        createdAtMillis = System.currentTimeMillis()
                    )
                )
            }
            handleFirestoreError(e, OperationType.CREATE, path)
            Result.failure(e)
        }
    }

    suspend fun flushOfflineOutbox(
        myProfile: UserProfile,
        userFetcher: suspend (String) -> UserProfile?
    ) {
        val pending = outboxDao.getPendingOnce()
        for (item in pending) {
            if (!item.isGroup && !item.peerUid.isNullOrBlank()) {
                val peer = userFetcher(item.peerUid) ?: continue
                val res = sendPrivateMessage(
                    chatId = item.chatId,
                    peer = peer,
                    myProfile = myProfile,
                    plaintext = item.plaintext,
                    messageType = MessageType.safeValueOf(item.messageType),
                    replyToMessageId = item.replyToMessageId,
                    replyToPreview = item.replyToPreview
                )
                if (res.isSuccess) {
                    outboxDao.remove(item.localId)
                }
            }
        }
    }

    suspend fun editPrivateMessage(
        chatId: String,
        messageId: String,
        peer: UserProfile,
        newPlaintext: String
    ): Result<Unit> {
        val myUid = auth.currentUser?.uid ?: return Result.failure(IllegalStateException("Not authenticated"))
        val path = "privateChats/$chatId/messages/$messageId"
        return try {
            val myPubKey = cryptoManager.getPublicKeyBase64(myUid)
            val useE2ee = peer.publicIdentityKey.isNotBlank()
            val enc = if (useE2ee) {
                cryptoManager.encryptForPeer(myUid, peer.publicIdentityKey, newPlaintext)
            } else {
                CryptoManager.EncryptedPayload(
                    Base64.encodeToString(newPlaintext.toByteArray(StandardCharsets.UTF_8), Base64.NO_WRAP),
                    ""
                )
            }
            db.collection("privateChats").document(chatId)
                .collection("messages").document(messageId)
                .update(
                    mapOf(
                        "ciphertext" to enc.ciphertextBase64,
                        "iv" to enc.ivBase64,
                        "senderPublicKey" to myPubKey,
                        "edited" to true,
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

    suspend fun deletePrivateMessage(chatId: String, messageId: String): Result<Unit> {
        auth.currentUser?.uid ?: return Result.failure(IllegalStateException("Not authenticated"))
        val path = "privateChats/$chatId/messages/$messageId"
        return try {
            db.collection("privateChats").document(chatId)
                .collection("messages").document(messageId)
                .update(
                    mapOf(
                        "ciphertext" to "",
                        "iv" to "",
                        "deleted" to true,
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

    suspend fun reactToPrivateMessage(
        chatId: String,
        messageId: String,
        currentReactions: Map<String, String>,
        emoji: String
    ): Result<Unit> {
        val myUid = auth.currentUser?.uid ?: return Result.failure(IllegalStateException("Not authenticated"))
        val path = "privateChats/$chatId/messages/$messageId"
        return try {
            val updated = currentReactions.toMutableMap()
            if (updated[myUid] == emoji) updated.remove(myUid) else updated[myUid] = emoji
            db.collection("privateChats").document(chatId)
                .collection("messages").document(messageId)
                .update(
                    mapOf(
                        "reactions" to updated,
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

    suspend fun markMessagesStatus(
        chatId: String,
        messageIds: List<String>,
        status: DeliveryStatus
    ): Result<Unit> {
        if (messageIds.isEmpty()) return Result.success(Unit)
        auth.currentUser?.uid ?: return Result.success(Unit)
        return try {
            val batch = db.batch()
            for (msgId in messageIds.take(25)) {
                val ref = db.collection("privateChats").document(chatId)
                    .collection("messages").document(msgId)
                batch.update(
                    ref,
                    mapOf(
                        "status" to status.name,
                        "updatedAt" to FieldValue.serverTimestamp()
                    )
                )
            }
            batch.commit().await()
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.UPDATE, "privateChats/$chatId/messages")
            Result.failure(e)
        }
    }

    suspend fun setTyping(chatId: String, memberUids: List<String>, isTyping: Boolean) {
        val myUid = auth.currentUser?.uid ?: return
        try {
            db.collection("typing").document(chatId)
                .collection("users").document(myUid)
                .set(
                    mapOf(
                        "uid" to myUid,
                        "memberUids" to memberUids,
                        "typing" to isTyping,
                        "updatedAt" to FieldValue.serverTimestamp()
                    )
                ).await()
        } catch (_: Exception) {
        }
    }

    suspend fun updateChatState(
        chatId: String,
        pinned: Boolean? = null,
        archived: Boolean? = null,
        muted: Boolean? = null,
        unreadCount: Long? = null
    ): Result<Unit> {
        val myUid = auth.currentUser?.uid ?: return Result.failure(IllegalStateException("Not authenticated"))
        val path = "users/$myUid/chatStates/$chatId"
        return try {
            val ref = db.collection("users").document(myUid).collection("chatStates").document(chatId)
            val existing = ref.get().await()
            ref.set(
                mapOf(
                    "chatId" to chatId,
                    "pinned" to (pinned ?: existing.getBoolean("pinned") ?: false),
                    "archived" to (archived ?: existing.getBoolean("archived") ?: false),
                    "muted" to (muted ?: existing.getBoolean("muted") ?: false),
                    "unreadCount" to (unreadCount ?: existing.getLong("unreadCount") ?: 0L),
                    "updatedAt" to FieldValue.serverTimestamp()
                )
            ).await()
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.WRITE, path)
            Result.failure(e)
        }
    }

    private fun decryptMessageText(
        myUid: String,
        peerProfile: UserProfile?,
        msg: FirestorePrivateMessage
    ): String {
        if (msg.deleted) return "This message was deleted"
        if (msg.ciphertext.isBlank()) return ""
        return try {
            if (msg.encrypted && msg.iv.isNotBlank()) {
                val peerKey = if (msg.senderId == myUid) {
                    peerProfile?.publicIdentityKey.orEmpty()
                } else {
                    msg.senderPublicKey.ifBlank { peerProfile?.publicIdentityKey.orEmpty() }
                }
                if (peerKey.isNotBlank()) {
                    cryptoManager.decryptFromPeer(myUid, peerKey, msg.ciphertext, msg.iv)
                } else {
                    "[Encrypted message]"
                }
            } else {
                String(Base64.decode(msg.ciphertext, Base64.NO_WRAP), StandardCharsets.UTF_8)
            }
        } catch (_: Exception) {
            "[Unable to decrypt message]"
        }
    }
}
