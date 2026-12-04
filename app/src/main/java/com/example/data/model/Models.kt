package com.example.data.model

import androidx.annotation.Keep
import com.google.firebase.Timestamp
import com.google.firebase.firestore.DocumentId
import com.google.firebase.firestore.IgnoreExtraProperties
import com.google.firebase.firestore.ServerTimestamp

enum class PrivacyScope {
    EVERYONE, CONTACTS, NOBODY;

    companion object {
        fun safeValueOf(raw: String?): PrivacyScope =
            entries.firstOrNull { it.name == raw } ?: EVERYONE
    }
}

enum class MessageType {
    TEXT, IMAGE, VIDEO, FILE, VOICE, SYSTEM;

    companion object {
        fun safeValueOf(raw: String?): MessageType =
            entries.firstOrNull { it.name == raw } ?: TEXT
    }
}

enum class DeliveryStatus {
    SENDING, SENT, DELIVERED, READ, FAILED;

    companion object {
        fun safeValueOf(raw: String?): DeliveryStatus =
            entries.firstOrNull { it.name == raw } ?: SENT
    }
}

enum class CallType {
    AUDIO, VIDEO, GROUP_AUDIO, GROUP_VIDEO;

    companion object {
        fun safeValueOf(raw: String?): CallType =
            entries.firstOrNull { it.name == raw } ?: AUDIO
    }
}

enum class CallState {
    RINGING, ACTIVE, ENDED, MISSED, REJECTED;

    companion object {
        fun safeValueOf(raw: String?): CallState =
            entries.firstOrNull { it.name == raw } ?: ENDED
    }
}

enum class TransferStatus {
    OFFERED, ACCEPTED, TRANSFERRING, COMPLETED, CANCELLED, FAILED;

    companion object {
        fun safeValueOf(raw: String?): TransferStatus =
            entries.firstOrNull { it.name == raw } ?: OFFERED
    }
}

enum class StatusMediaType {
    TEXT, PHOTO, VIDEO;

    companion object {
        fun safeValueOf(raw: String?): StatusMediaType =
            entries.firstOrNull { it.name == raw } ?: TEXT
    }
}

enum class StatusPrivacyMode {
    ALL_CONTACTS, ONLY_SHARE_WITH;

    companion object {
        fun safeValueOf(raw: String?): StatusPrivacyMode =
            entries.firstOrNull { it.name == raw } ?: ALL_CONTACTS
    }
}

enum class ThemePreference {
    SYSTEM, LIGHT, DARK
}

enum class BackupFrequency(val intervalHours: Long, val label: String) {
    OFF(0, "Off"),
    DAILY(24, "Daily"),
    WEEKLY(168, "Weekly")
}

@Keep
@IgnoreExtraProperties
data class UserProfile(
    @DocumentId val id: String = "",
    val uid: String = "",
    val displayName: String = "",
    val username: String = "",
    val about: String = "Hey there! I am using Hello.",
    val photoThumb: String = "",
    val online: Boolean = false,
    val publicIdentityKey: String = "",
    @ServerTimestamp val lastSeen: Timestamp? = null,
    @ServerTimestamp val createdAt: Timestamp? = null,
    @ServerTimestamp val updatedAt: Timestamp? = null
)

@Keep
@IgnoreExtraProperties
data class PrivateUserInfo(
    @DocumentId val id: String = "",
    val uid: String = "",
    val phoneNumber: String = "",
    val email: String = "",
    val privacyLastSeen: String = PrivacyScope.EVERYONE.name,
    val privacyPhoto: String = PrivacyScope.EVERYONE.name,
    val privacyAbout: String = PrivacyScope.EVERYONE.name,
    val readReceiptsEnabled: Boolean = true,
    val linkedProviders: List<String> = emptyList(),
    @ServerTimestamp val updatedAt: Timestamp? = null
)

@Keep
@IgnoreExtraProperties
data class UsernameDirectoryEntry(
    @DocumentId val id: String = "",
    val uid: String = "",
    val username: String = "",
    val displayName: String = "",
    @ServerTimestamp val createdAt: Timestamp? = null,
    @ServerTimestamp val updatedAt: Timestamp? = null
)

@Keep
@IgnoreExtraProperties
data class BlockedUser(
    @DocumentId val id: String = "",
    val blockedUid: String = "",
    val displayName: String = "",
    @ServerTimestamp val createdAt: Timestamp? = null
)

@Keep
@IgnoreExtraProperties
data class UserChatState(
    @DocumentId val id: String = "",
    val chatId: String = "",
    val pinned: Boolean = false,
    val archived: Boolean = false,
    val muted: Boolean = false,
    val unreadCount: Long = 0L,
    @ServerTimestamp val updatedAt: Timestamp? = null
)

@Keep
@IgnoreExtraProperties
data class PrivateChat(
    @DocumentId val id: String = "",
    val memberUids: List<String> = emptyList(),
    val memberNames: Map<String, String> = emptyMap(),
    val createdBy: String = "",
    val lastMessagePreview: String = "",
    val lastMessageSenderId: String = "",
    val lastMessageType: String = MessageType.TEXT.name,
    @ServerTimestamp val lastMessageAt: Timestamp? = null,
    @ServerTimestamp val createdAt: Timestamp? = null,
    @ServerTimestamp val updatedAt: Timestamp? = null
)

@Keep
@IgnoreExtraProperties
data class FirestorePrivateMessage(
    @DocumentId val id: String = "",
    val senderId: String = "",
    val memberUids: List<String> = emptyList(),
    val ciphertext: String = "",
    val iv: String = "",
    val senderPublicKey: String = "",
    val encrypted: Boolean = true,
    val messageType: String = MessageType.TEXT.name,
    val replyToMessageId: String? = null,
    val replyToPreview: String? = null,
    val forwarded: Boolean = false,
    val edited: Boolean = false,
    val deleted: Boolean = false,
    val status: String = DeliveryStatus.SENT.name,
    val reactions: Map<String, String> = emptyMap(),
    val transferId: String? = null,
    val fileName: String? = null,
    val mimeType: String? = null,
    val fileSize: Long? = null,
    val fileSha256: String? = null,
    val durationMs: Long? = null,
    @ServerTimestamp val createdAt: Timestamp? = null,
    @ServerTimestamp val updatedAt: Timestamp? = null
)

data class DecryptedMessage(
    val id: String,
    val chatId: String,
    val senderId: String,
    val senderName: String,
    val text: String,
    val messageType: MessageType,
    val replyToMessageId: String? = null,
    val replyToPreview: String? = null,
    val forwarded: Boolean = false,
    val edited: Boolean = false,
    val deleted: Boolean = false,
    val status: DeliveryStatus = DeliveryStatus.SENT,
    val reactions: Map<String, String> = emptyMap(),
    val readByUids: List<String> = emptyList(),
    val transferId: String? = null,
    val fileName: String? = null,
    val mimeType: String? = null,
    val fileSize: Long? = null,
    val fileSha256: String? = null,
    val durationMs: Long? = null,
    val localFilePath: String? = null,
    val createdAtMillis: Long = System.currentTimeMillis(),
    val isPendingLocal: Boolean = false
)

@Keep
@IgnoreExtraProperties
data class Group(
    @DocumentId val id: String = "",
    val name: String = "",
    val description: String = "",
    val createdBy: String = "",
    val memberUids: List<String> = emptyList(),
    val adminUids: List<String> = emptyList(),
    val inviteCode: String = "",
    val adminOnlyMessaging: Boolean = false,
    val adminOnlyEditInfo: Boolean = false,
    val allowMemberInvites: Boolean = true,
    val lastMessagePreview: String = "",
    val lastMessageSenderName: String = "",
    @ServerTimestamp val lastMessageAt: Timestamp? = null,
    @ServerTimestamp val createdAt: Timestamp? = null,
    @ServerTimestamp val updatedAt: Timestamp? = null
)

@Keep
@IgnoreExtraProperties
data class GroupMember(
    @DocumentId val id: String = "",
    val uid: String = "",
    val displayName: String = "",
    val username: String = "",
    val role: String = "MEMBER",
    val memberUids: List<String> = emptyList(),
    val muted: Boolean = false,
    @ServerTimestamp val joinedAt: Timestamp? = null
)

@Keep
@IgnoreExtraProperties
data class FirestoreGroupMessage(
    @DocumentId val id: String = "",
    val groupId: String = "",
    val senderId: String = "",
    val senderName: String = "",
    val memberUids: List<String> = emptyList(),
    val ciphertext: String = "",
    val iv: String = "",
    val encrypted: Boolean = false,
    val messageType: String = MessageType.TEXT.name,
    val replyToMessageId: String? = null,
    val replyToPreview: String? = null,
    val forwarded: Boolean = false,
    val edited: Boolean = false,
    val deleted: Boolean = false,
    val reactions: Map<String, String> = emptyMap(),
    val readByUids: List<String> = emptyList(),
    val transferId: String? = null,
    val fileName: String? = null,
    val mimeType: String? = null,
    val fileSize: Long? = null,
    val fileSha256: String? = null,
    val durationMs: Long? = null,
    @ServerTimestamp val createdAt: Timestamp? = null,
    @ServerTimestamp val updatedAt: Timestamp? = null
)

@Keep
@IgnoreExtraProperties
data class CallSession(
    @DocumentId val id: String = "",
    val callerId: String = "",
    val callerName: String = "",
    val receiverId: String = "",
    val receiverName: String = "",
    val groupId: String? = null,
    val memberUids: List<String> = emptyList(),
    val callType: String = CallType.AUDIO.name,
    val state: String = CallState.RINGING.name,
    val offerSdp: String? = null,
    val answerSdp: String? = null,
    val durationSeconds: Long = 0L,
    @ServerTimestamp val createdAt: Timestamp? = null,
    @ServerTimestamp val updatedAt: Timestamp? = null
)

@Keep
@IgnoreExtraProperties
data class CallHistoryEntry(
    @DocumentId val id: String = "",
    val peerUid: String = "",
    val peerName: String = "",
    val direction: String = "OUTGOING",
    val callType: String = CallType.AUDIO.name,
    val durationSeconds: Long = 0L,
    val state: String = CallState.ENDED.name,
    @ServerTimestamp val createdAt: Timestamp? = null
)

@Keep
@IgnoreExtraProperties
data class IceCandidateSignal(
    @DocumentId val id: String = "",
    val senderId: String = "",
    val memberUids: List<String> = emptyList(),
    val sdpMid: String = "",
    val sdpMLineIndex: Long = 0L,
    val candidate: String = "",
    @ServerTimestamp val createdAt: Timestamp? = null
)

@Keep
@IgnoreExtraProperties
data class P2PTransfer(
    @DocumentId val id: String = "",
    val chatId: String = "",
    val senderId: String = "",
    val receiverId: String = "",
    val memberUids: List<String> = emptyList(),
    val fileName: String = "",
    val mimeType: String = "application/octet-stream",
    val fileSize: Long = 0L,
    val sha256: String = "",
    val transferType: String = "FILE",
    val status: String = TransferStatus.OFFERED.name,
    val offerSdp: String? = null,
    val answerSdp: String? = null,
    @ServerTimestamp val createdAt: Timestamp? = null,
    @ServerTimestamp val updatedAt: Timestamp? = null
)

@Keep
@IgnoreExtraProperties
data class StatusPost(
    @DocumentId val id: String = "",
    val authorId: String = "",
    val authorName: String = "",
    val mediaType: String = StatusMediaType.TEXT.name,
    val textContent: String = "",
    val backgroundColorHex: String = "#0D7A6F",
    val mediaTransferId: String? = null,
    val mediaFileName: String? = null,
    val mediaMimeType: String? = null,
    val privacyMode: String = StatusPrivacyMode.ALL_CONTACTS.name,
    val allowedViewerUids: List<String> = emptyList(),
    val viewerUids: List<String> = emptyList(),
    val expiresAtMillis: Long = 0L,
    @ServerTimestamp val createdAt: Timestamp? = null,
    @ServerTimestamp val updatedAt: Timestamp? = null
)

data class ChatListItem(
    val chatId: String,
    val isGroup: Boolean,
    val title: String,
    val subtitle: String,
    val peerUid: String? = null,
    val online: Boolean = false,
    val lastSeenMillis: Long = 0L,
    val unreadCount: Long = 0L,
    val pinned: Boolean = false,
    val archived: Boolean = false,
    val muted: Boolean = false,
    val lastMessageAtMillis: Long = 0L,
    val photoThumb: String = ""
)
