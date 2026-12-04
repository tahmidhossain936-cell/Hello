package com.example.data.repository

import android.util.Base64
import com.example.core.firestore.OperationType
import com.example.core.firestore.handleFirestoreError
import com.example.data.local.CachedMessageEntity
import com.example.data.local.HelloRoomDatabase
import com.example.data.model.DecryptedMessage
import com.example.data.model.DeliveryStatus
import com.example.data.model.FirestoreGroupMessage
import com.example.data.model.Group
import com.example.data.model.GroupMember
import com.example.data.model.MessageType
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

class GroupRepository(
    private val db: FirebaseFirestore,
    private val auth: FirebaseAuth,
    private val roomDb: HelloRoomDatabase
) {
    fun observeMyGroups(uid: String): Flow<List<Group>> = flow {
        if (auth.currentUser?.uid != uid || uid.isBlank()) {
            emit(emptyList())
            return@flow
        }
        val path = "groups"
        emitAll(
            db.collection("groups")
                .whereArrayContains("memberUids", uid)
                .snapshots()
                .map { snap ->
                    snap.toObjects(Group::class.java, DocumentSnapshot.ServerTimestampBehavior.ESTIMATE)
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

    fun observeGroup(groupId: String): Flow<Group?> = flow {
        if (auth.currentUser == null || groupId.isBlank()) {
            emit(null)
            return@flow
        }
        val path = "groups/$groupId"
        emitAll(
            db.collection("groups").document(groupId)
                .snapshots()
                .map { snap ->
                    if (snap.exists()) {
                        snap.toObject(Group::class.java, DocumentSnapshot.ServerTimestampBehavior.ESTIMATE)
                    } else null
                }
                .catch { error ->
                    val fsErr = generateSequence(error) { it.cause }
                        .filterIsInstance<FirebaseFirestoreException>()
                        .firstOrNull()
                    if (fsErr == null && error is CancellationException) throw error
                    if (auth.currentUser != null) {
                        handleFirestoreError(fsErr ?: error, OperationType.GET, path)
                    }
                    throw error
                }
        )
    }

    fun observeGroupMembers(groupId: String, myUid: String): Flow<List<GroupMember>> = flow {
        if (auth.currentUser?.uid != myUid || groupId.isBlank()) {
            emit(emptyList())
            return@flow
        }
        val path = "groups/$groupId/members"
        emitAll(
            db.collection("groups").document(groupId).collection("members")
                .whereArrayContains("memberUids", myUid)
                .snapshots()
                .map { snap ->
                    snap.toObjects(GroupMember::class.java, DocumentSnapshot.ServerTimestampBehavior.ESTIMATE)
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

    fun observeGroupMessages(
        groupId: String,
        myUid: String,
        limit: Long = 50L
    ): Flow<List<DecryptedMessage>> = flow {
        if (auth.currentUser?.uid != myUid || groupId.isBlank()) {
            emit(emptyList())
            return@flow
        }
        val path = "groups/$groupId/messages"
        emitAll(
            db.collection("groups").document(groupId).collection("messages")
                .whereArrayContains("memberUids", myUid)
                .orderBy("createdAt", Query.Direction.DESCENDING)
                .limit(limit)
                .snapshots()
                .map { snap ->
                    val list = snap.toObjects(
                        FirestoreGroupMessage::class.java,
                        DocumentSnapshot.ServerTimestampBehavior.ESTIMATE
                    ).reversed().map { msg ->
                        val text = if (msg.deleted) {
                            "This message was deleted"
                        } else {
                            runCatching {
                                String(Base64.decode(msg.ciphertext, Base64.NO_WRAP), StandardCharsets.UTF_8)
                            }.getOrDefault(msg.ciphertext)
                        }
                        val localMedia = msg.transferId?.let { roomDb.localMediaDao().getByTransferId(it) }
                        DecryptedMessage(
                            id = msg.id,
                            chatId = groupId,
                            senderId = msg.senderId,
                            senderName = msg.senderName,
                            text = text,
                            messageType = MessageType.safeValueOf(msg.messageType),
                            replyToMessageId = msg.replyToMessageId,
                            replyToPreview = msg.replyToPreview,
                            forwarded = msg.forwarded,
                            edited = msg.edited,
                            deleted = msg.deleted,
                            status = if (msg.readByUids.size > 1) DeliveryStatus.READ else DeliveryStatus.SENT,
                            reactions = msg.reactions,
                            readByUids = msg.readByUids,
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
                    if (list.isNotEmpty()) {
                        roomDb.messageCacheDao().upsertMessages(
                            list.map {
                                CachedMessageEntity(
                                    messageId = it.id,
                                    chatId = groupId,
                                    isGroup = true,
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
                    list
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

    suspend fun createGroup(
        name: String,
        description: String,
        creator: UserProfile,
        initialMembers: List<UserProfile>
    ): Result<String> {
        val myUid = auth.currentUser?.uid ?: return Result.failure(IllegalStateException("Not authenticated"))
        val cleanName = name.trim()
        if (cleanName.isBlank() || cleanName.length > 80) {
            return Result.failure(IllegalArgumentException("Group name must be 1 to 80 characters."))
        }
        val groupId = "grp_${UUID.randomUUID().toString().replace("-", "").take(20)}"
        val inviteCode = UUID.randomUUID().toString().replace("-", "").take(10).uppercase()
        val allUsers = (listOf(creator) + initialMembers).distinctBy { it.uid }
        val memberUids = allUsers.map { it.uid }
        val path = "groups/$groupId"

        return try {
            db.collection("groups").document(groupId).set(
                mapOf(
                    "name" to cleanName,
                    "description" to description.trim().take(300),
                    "createdBy" to myUid,
                    "memberUids" to memberUids,
                    "adminUids" to listOf(myUid),
                    "inviteCode" to inviteCode,
                    "adminOnlyMessaging" to false,
                    "adminOnlyEditInfo" to false,
                    "allowMemberInvites" to true,
                    "lastMessagePreview" to "Group created by ${creator.displayName}",
                    "lastMessageSenderName" to creator.displayName,
                    "lastMessageAt" to FieldValue.serverTimestamp(),
                    "createdAt" to FieldValue.serverTimestamp(),
                    "updatedAt" to FieldValue.serverTimestamp()
                )
            ).await()

            for (user in allUsers) {
                db.collection("groups").document(groupId)
                    .collection("members").document(user.uid)
                    .set(
                        mapOf(
                            "uid" to user.uid,
                            "displayName" to user.displayName.ifBlank { "Member" }.take(80),
                            "username" to user.username.ifBlank { "user_${user.uid.take(6)}" }.lowercase(),
                            "role" to if (user.uid == myUid) "ADMIN" else "MEMBER",
                            "memberUids" to memberUids,
                            "muted" to false,
                            "joinedAt" to FieldValue.serverTimestamp()
                        )
                    ).await()
            }

            db.collection("groupInvites").document(inviteCode).set(
                mapOf(
                    "groupId" to groupId,
                    "groupName" to cleanName,
                    "createdBy" to myUid,
                    "active" to true,
                    "updatedAt" to FieldValue.serverTimestamp()
                )
            ).await()

            Result.success(groupId)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.CREATE, path)
            Result.failure(e)
        }
    }

    suspend fun sendGroupMessage(
        group: Group,
        sender: UserProfile,
        text: String,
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
        val myUid = auth.currentUser?.uid ?: return Result.failure(IllegalStateException("Not authenticated"))
        val messageId = UUID.randomUUID().toString()
        val path = "groups/${group.id}/messages/$messageId"
        return try {
            val encoded = Base64.encodeToString(text.toByteArray(StandardCharsets.UTF_8), Base64.NO_WRAP)
            val payload = mutableMapOf<String, Any?>(
                "groupId" to group.id,
                "senderId" to myUid,
                "senderName" to sender.displayName.ifBlank { "Member" }.take(80),
                "memberUids" to group.memberUids,
                "ciphertext" to encoded,
                "iv" to "",
                "encrypted" to false,
                "messageType" to messageType.name,
                "replyToMessageId" to replyToMessageId?.takeIf { it.isNotBlank() },
                "replyToPreview" to replyToPreview?.take(200)?.takeIf { it.isNotBlank() },
                "forwarded" to forwarded,
                "edited" to false,
                "deleted" to false,
                "reactions" to emptyMap<String, String>(),
                "readByUids" to listOf(myUid),
                "transferId" to transferId,
                "fileName" to fileName?.take(255),
                "mimeType" to mimeType?.take(128),
                "fileSize" to fileSize,
                "fileSha256" to fileSha256,
                "durationMs" to durationMs,
                "createdAt" to FieldValue.serverTimestamp(),
                "updatedAt" to FieldValue.serverTimestamp()
            ).filterValues { it != null } as Map<String, Any>

            db.collection("groups").document(group.id)
                .collection("messages").document(messageId)
                .set(payload).await()

            val preview = when (messageType) {
                MessageType.TEXT -> text.take(120)
                MessageType.IMAGE -> "Photo: ${fileName ?: "P2P"}"
                MessageType.VIDEO -> "Video: ${fileName ?: "P2P"}"
                MessageType.VOICE -> "Voice message"
                MessageType.FILE -> "File: ${fileName ?: "Attachment"}"
                MessageType.SYSTEM -> text.take(120)
            }

            db.collection("groups").document(group.id).update(
                mapOf(
                    "lastMessagePreview" to preview,
                    "lastMessageSenderName" to sender.displayName.ifBlank { "Member" }.take(80),
                    "lastMessageAt" to FieldValue.serverTimestamp(),
                    "updatedAt" to FieldValue.serverTimestamp()
                )
            ).await()
            Result.success(messageId)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.CREATE, path)
            Result.failure(e)
        }
    }

    suspend fun addMember(group: Group, newUser: UserProfile): Result<Unit> {
        val path = "groups/${group.id}"
        return try {
            val newMemberUids = (group.memberUids + newUser.uid).distinct()
            db.collection("groups").document(group.id).update(
                mapOf(
                    "memberUids" to newMemberUids,
                    "updatedAt" to FieldValue.serverTimestamp()
                )
            ).await()
            db.collection("groups").document(group.id)
                .collection("members").document(newUser.uid)
                .set(
                    mapOf(
                        "uid" to newUser.uid,
                        "displayName" to newUser.displayName.ifBlank { "Member" }.take(80),
                        "username" to newUser.username.ifBlank { "user_${newUser.uid.take(6)}" }.lowercase(),
                        "role" to "MEMBER",
                        "memberUids" to newMemberUids,
                        "muted" to false,
                        "joinedAt" to FieldValue.serverTimestamp()
                    )
                ).await()
            // Sync memberUids on existing member docs so all members can see the updated list
            for (uid in group.memberUids) {
                db.collection("groups").document(group.id)
                    .collection("members").document(uid)
                    .update("memberUids", newMemberUids).await()
            }
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.UPDATE, path)
            Result.failure(e)
        }
    }

    suspend fun removeMember(group: Group, targetUid: String): Result<Unit> {
        val path = "groups/${group.id}"
        return try {
            val newMemberUids = group.memberUids.filter { it != targetUid }
            val newAdminUids = group.adminUids.filter { it != targetUid }.ifEmpty {
                newMemberUids.take(1)
            }
            if (newMemberUids.isEmpty()) {
                return deleteGroup(group.id)
            }
            db.collection("groups").document(group.id).update(
                mapOf(
                    "memberUids" to newMemberUids,
                    "adminUids" to newAdminUids,
                    "updatedAt" to FieldValue.serverTimestamp()
                )
            ).await()
            db.collection("groups").document(group.id)
                .collection("members").document(targetUid)
                .delete().await()
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.UPDATE, path)
            Result.failure(e)
        }
    }

    suspend fun toggleAdminRole(group: Group, targetUid: String, makeAdmin: Boolean): Result<Unit> {
        val path = "groups/${group.id}"
        return try {
            val newAdmins = if (makeAdmin) {
                (group.adminUids + targetUid).distinct()
            } else {
                group.adminUids.filter { it != targetUid }.ifEmpty { group.adminUids }
            }
            db.collection("groups").document(group.id).update(
                mapOf(
                    "adminUids" to newAdmins,
                    "updatedAt" to FieldValue.serverTimestamp()
                )
            ).await()
            db.collection("groups").document(group.id)
                .collection("members").document(targetUid)
                .update("role", if (targetUid in newAdmins) "ADMIN" else "MEMBER")
                .await()
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.UPDATE, path)
            Result.failure(e)
        }
    }

    suspend fun updateGroupInfoAndPermissions(
        groupId: String,
        name: String,
        description: String,
        adminOnlyMessaging: Boolean,
        adminOnlyEditInfo: Boolean,
        allowMemberInvites: Boolean
    ): Result<Unit> {
        val path = "groups/$groupId"
        return try {
            db.collection("groups").document(groupId).update(
                mapOf(
                    "name" to name.trim().take(80),
                    "description" to description.trim().take(300),
                    "adminOnlyMessaging" to adminOnlyMessaging,
                    "adminOnlyEditInfo" to adminOnlyEditInfo,
                    "allowMemberInvites" to allowMemberInvites,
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

    suspend fun joinByInviteCode(inviteCode: String, user: UserProfile): Result<String> {
        val cleanCode = inviteCode.trim().uppercase()
        val path = "groupInvites/$cleanCode"
        return try {
            val inviteSnap = db.collection("groupInvites").document(cleanCode).get().await()
            if (!inviteSnap.exists() || inviteSnap.getBoolean("active") != true) {
                return Result.failure(IllegalArgumentException("Invalid or expired invite code."))
            }
            val groupId = inviteSnap.getString("groupId")
                ?: return Result.failure(IllegalArgumentException("Invite code has no group."))
            val groupSnap = db.collection("groups").document(groupId).get().await()
            val group = groupSnap.toObject(Group::class.java, DocumentSnapshot.ServerTimestampBehavior.ESTIMATE)
                ?: return Result.failure(IllegalStateException("Group no longer exists."))
            addMember(group, user).getOrThrow()
            Result.success(groupId)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.GET, path)
            Result.failure(e)
        }
    }

    suspend fun deleteGroup(groupId: String): Result<Unit> {
        val path = "groups/$groupId"
        return try {
            db.collection("groups").document(groupId).delete().await()
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.DELETE, path)
            Result.failure(e)
        }
    }

    suspend fun editGroupMessage(groupId: String, messageId: String, newText: String): Result<Unit> {
        val path = "groups/$groupId/messages/$messageId"
        return try {
            val encoded = Base64.encodeToString(newText.toByteArray(StandardCharsets.UTF_8), Base64.NO_WRAP)
            db.collection("groups").document(groupId)
                .collection("messages").document(messageId)
                .update(
                    mapOf(
                        "ciphertext" to encoded,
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

    suspend fun deleteGroupMessage(groupId: String, messageId: String): Result<Unit> {
        val path = "groups/$groupId/messages/$messageId"
        return try {
            db.collection("groups").document(groupId)
                .collection("messages").document(messageId)
                .update(
                    mapOf(
                        "ciphertext" to "",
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

    suspend fun reactToGroupMessage(
        groupId: String,
        messageId: String,
        currentReactions: Map<String, String>,
        emoji: String
    ): Result<Unit> {
        val myUid = auth.currentUser?.uid ?: return Result.failure(IllegalStateException("Not authenticated"))
        val path = "groups/$groupId/messages/$messageId"
        return try {
            val updated = currentReactions.toMutableMap()
            if (updated[myUid] == emoji) updated.remove(myUid) else updated[myUid] = emoji
            db.collection("groups").document(groupId)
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
}
