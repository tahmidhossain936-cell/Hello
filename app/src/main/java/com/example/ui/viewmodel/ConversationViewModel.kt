package com.example.ui.viewmodel

import android.net.Uri
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.example.core.firestore.UiState
import com.example.core.firestore.extractFirestoreErrorMessage
import com.example.data.model.DecryptedMessage
import com.example.data.model.DeliveryStatus
import com.example.data.model.Group
import com.example.data.model.GroupMember
import com.example.data.model.MessageType
import com.example.data.model.UserProfile
import com.example.data.repository.ChatRepository
import com.example.data.repository.GroupRepository
import com.example.data.repository.UserRepository
import com.example.media.VoicePlaybackState
import com.example.media.VoiceRecorderManager
import com.example.media.VoiceRecorderState
import com.example.webrtc.P2pTransferManager
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import java.io.File

@OptIn(ExperimentalCoroutinesApi::class)
class ConversationViewModel(
    private val currentUserId: String,
    private val conversationId: String,
    private val isGroup: Boolean,
    private val peerUid: String?,
    private val userRepository: UserRepository,
    private val chatRepository: ChatRepository,
    private val groupRepository: GroupRepository,
    val voiceRecorderManager: VoiceRecorderManager,
    val p2pTransferManager: P2pTransferManager
) : ViewModel() {

    private val _pageLimit = MutableStateFlow(50L)
    private val _peerProfile = MutableStateFlow<UserProfile?>(null)
    val peerProfile: StateFlow<UserProfile?> = _peerProfile.asStateFlow()

    private val _myProfile = MutableStateFlow<UserProfile?>(null)
    val myProfile: StateFlow<UserProfile?> = _myProfile.asStateFlow()

    val groupInfo: StateFlow<Group?> = if (isGroup) {
        groupRepository.observeGroup(conversationId)
            .catch { e -> if (e is CancellationException) throw e; emit(null) }
            .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000L), null)
    } else {
        MutableStateFlow(null)
    }

    val groupMembers: StateFlow<List<GroupMember>> = if (isGroup) {
        groupRepository.observeGroupMembers(conversationId, currentUserId)
            .catch { e -> if (e is CancellationException) throw e; emit(emptyList()) }
            .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000L), emptyList())
    } else {
        MutableStateFlow(emptyList())
    }

    val typingUsers: StateFlow<List<String>> = chatRepository.observeTypingUsers(conversationId, currentUserId)
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000L), emptyList())

    val messagesState: StateFlow<UiState<List<DecryptedMessage>>> = combine(
        _pageLimit,
        _peerProfile
    ) { limit, peer -> limit to peer }
        .flatMapLatest { (limit, peer) ->
            if (isGroup) {
                groupRepository.observeGroupMessages(conversationId, currentUserId, limit)
            } else {
                chatRepository.observePrivateMessages(conversationId, currentUserId, peer, limit)
            }
        }
        .map<List<DecryptedMessage>, UiState<List<DecryptedMessage>>> { list ->
            if (!isGroup) {
                val unreadIncoming = list
                    .filter { it.senderId != currentUserId && it.status != DeliveryStatus.READ }
                    .map { it.id }
                if (unreadIncoming.isNotEmpty()) {
                    viewModelScope.launch {
                        chatRepository.markMessagesStatus(conversationId, unreadIncoming, DeliveryStatus.READ)
                        chatRepository.updateChatState(conversationId, unreadCount = 0L)
                    }
                }
            }
            UiState.Success(list)
        }
        .catch { error ->
            if (error is CancellationException &&
                generateSequence<Throwable>(error) { it.cause }.none { it.javaClass.simpleName == "FirebaseFirestoreException" }
            ) throw error
            emit(UiState.Error(extractFirestoreErrorMessage(error, "Failed to load messages")))
        }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000L), UiState.Loading)

    val voiceRecorderState: StateFlow<VoiceRecorderState> = voiceRecorderManager.recorderState
    val voicePlaybackState: StateFlow<VoicePlaybackState> = voiceRecorderManager.playbackState

    private val _actionError = MutableStateFlow<String?>(null)
    val actionError: StateFlow<String?> = _actionError.asStateFlow()

    init {
        viewModelScope.launch {
            userRepository.observeUserProfile(currentUserId).collect { _myProfile.value = it }
        }
        if (!isGroup && !peerUid.isNullOrBlank()) {
            viewModelScope.launch {
                userRepository.observeUserProfile(peerUid).collect { _peerProfile.value = it }
            }
        }
    }

    fun loadMoreMessages() {
        _pageLimit.value += 40L
    }

    fun sendTextMessage(
        text: String,
        replyTo: DecryptedMessage? = null,
        forwarded: Boolean = false
    ) {
        val me = _myProfile.value ?: UserProfile(uid = currentUserId, displayName = "User")
        viewModelScope.launch {
            val res = if (isGroup) {
                val grp = groupInfo.value ?: return@launch
                groupRepository.sendGroupMessage(
                    group = grp,
                    sender = me,
                    text = text,
                    replyToMessageId = replyTo?.id,
                    replyToPreview = replyTo?.text,
                    forwarded = forwarded
                )
            } else {
                val peer = _peerProfile.value ?: return@launch
                chatRepository.sendPrivateMessage(
                    chatId = conversationId,
                    peer = peer,
                    myProfile = me,
                    plaintext = text,
                    replyToMessageId = replyTo?.id,
                    replyToPreview = replyTo?.text,
                    forwarded = forwarded
                )
            }
            if (res.isFailure) {
                _actionError.value = res.exceptionOrNull()?.localizedMessage ?: "Failed to send message"
            }
        }
    }

    fun sendP2pUriAttachment(uri: Uri, transferType: String, messageType: MessageType) {
        val me = _myProfile.value ?: UserProfile(uid = currentUserId, displayName = "User")
        viewModelScope.launch {
            val prepared = p2pTransferManager.copyUriToLocalAppFile(uri)
            if (prepared.isFailure) {
                _actionError.value = prepared.exceptionOrNull()?.localizedMessage ?: "Unable to read file"
                return@launch
            }
            val fileInfo = prepared.getOrThrow()
            val targetUid = if (isGroup) {
                groupInfo.value?.memberUids?.firstOrNull { it != currentUserId }
            } else {
                peerUid
            }
            if (targetUid.isNullOrBlank()) {
                _actionError.value = "No peer available for P2P transfer"
                return@launch
            }

            val trRes = p2pTransferManager.initiateOutgoingTransfer(
                myUid = currentUserId,
                chatId = conversationId,
                receiverId = targetUid,
                localFile = fileInfo.file,
                fileName = fileInfo.fileName,
                mimeType = fileInfo.mimeType,
                transferType = transferType
            )
            if (trRes.isFailure) {
                _actionError.value = trRes.exceptionOrNull()?.localizedMessage ?: "Failed to start P2P transfer"
                return@launch
            }
            val transferId = trRes.getOrThrow()
            if (isGroup) {
                val grp = groupInfo.value ?: return@launch
                groupRepository.sendGroupMessage(
                    group = grp,
                    sender = me,
                    text = fileInfo.fileName,
                    messageType = messageType,
                    transferId = transferId,
                    fileName = fileInfo.fileName,
                    mimeType = fileInfo.mimeType,
                    fileSize = fileInfo.size,
                    fileSha256 = fileInfo.sha256
                )
            } else {
                val peer = _peerProfile.value ?: return@launch
                chatRepository.sendPrivateMessage(
                    chatId = conversationId,
                    peer = peer,
                    myProfile = me,
                    plaintext = fileInfo.fileName,
                    messageType = messageType,
                    transferId = transferId,
                    fileName = fileInfo.fileName,
                    mimeType = fileInfo.mimeType,
                    fileSize = fileInfo.size,
                    fileSha256 = fileInfo.sha256
                )
            }
        }
    }

    fun sendRecordedVoiceNote(file: File, durationMs: Long) {
        val me = _myProfile.value ?: UserProfile(uid = currentUserId, displayName = "User")
        viewModelScope.launch {
            val targetUid = if (isGroup) {
                groupInfo.value?.memberUids?.firstOrNull { it != currentUserId }
            } else {
                peerUid
            } ?: return@launch

            val trRes = p2pTransferManager.initiateOutgoingTransfer(
                myUid = currentUserId,
                chatId = conversationId,
                receiverId = targetUid,
                localFile = file,
                fileName = file.name,
                mimeType = "audio/mp4",
                transferType = "VOICE"
            )
            val transferId = trRes.getOrNull() ?: return@launch
            if (isGroup) {
                val grp = groupInfo.value ?: return@launch
                groupRepository.sendGroupMessage(
                    group = grp,
                    sender = me,
                    text = "Voice message",
                    messageType = MessageType.VOICE,
                    transferId = transferId,
                    fileName = file.name,
                    mimeType = "audio/mp4",
                    fileSize = file.length(),
                    durationMs = durationMs
                )
            } else {
                val peer = _peerProfile.value ?: return@launch
                chatRepository.sendPrivateMessage(
                    chatId = conversationId,
                    peer = peer,
                    myProfile = me,
                    plaintext = "Voice message",
                    messageType = MessageType.VOICE,
                    transferId = transferId,
                    fileName = file.name,
                    mimeType = "audio/mp4",
                    fileSize = file.length(),
                    durationMs = durationMs
                )
            }
            voiceRecorderManager.clearPreview()
        }
    }

    fun editMessage(messageId: String, newText: String) {
        viewModelScope.launch {
            if (isGroup) {
                groupRepository.editGroupMessage(conversationId, messageId, newText)
            } else {
                val peer = _peerProfile.value ?: return@launch
                chatRepository.editPrivateMessage(conversationId, messageId, peer, newText)
            }
        }
    }

    fun deleteMessage(messageId: String) {
        viewModelScope.launch {
            if (isGroup) {
                groupRepository.deleteGroupMessage(conversationId, messageId)
            } else {
                chatRepository.deletePrivateMessage(conversationId, messageId)
            }
        }
    }

    fun reactToMessage(message: DecryptedMessage, emoji: String) {
        viewModelScope.launch {
            if (isGroup) {
                groupRepository.reactToGroupMessage(conversationId, message.id, message.reactions, emoji)
            } else {
                chatRepository.reactToPrivateMessage(conversationId, message.id, message.reactions, emoji)
            }
        }
    }

    fun setTyping(isTyping: Boolean) {
        val members = if (isGroup) {
            groupInfo.value?.memberUids ?: listOf(currentUserId)
        } else {
            listOfNotNull(currentUserId, peerUid).distinct()
        }
        viewModelScope.launch {
            chatRepository.setTyping(conversationId, members, isTyping)
        }
    }

    fun updateGroupSettings(
        name: String,
        description: String,
        adminOnlyMessaging: Boolean,
        adminOnlyEditInfo: Boolean,
        allowMemberInvites: Boolean
    ) {
        viewModelScope.launch {
            val res = groupRepository.updateGroupInfoAndPermissions(
                groupId = conversationId,
                name = name,
                description = description,
                adminOnlyMessaging = adminOnlyMessaging,
                adminOnlyEditInfo = adminOnlyEditInfo,
                allowMemberInvites = allowMemberInvites
            )
            if (res.isFailure) {
                _actionError.value = res.exceptionOrNull()?.localizedMessage ?: "Unable to update group"
            }
        }
    }

    fun addGroupMember(user: UserProfile) {
        val grp = groupInfo.value ?: return
        viewModelScope.launch {
            groupRepository.addMember(grp, user)
        }
    }

    fun removeGroupMember(uid: String) {
        val grp = groupInfo.value ?: return
        viewModelScope.launch {
            groupRepository.removeMember(grp, uid)
        }
    }

    fun toggleGroupAdmin(uid: String, makeAdmin: Boolean) {
        val grp = groupInfo.value ?: return
        viewModelScope.launch {
            groupRepository.toggleAdminRole(grp, uid, makeAdmin)
        }
    }

    fun deleteGroup(onDeleted: () -> Unit) {
        viewModelScope.launch {
            val res = groupRepository.deleteGroup(conversationId)
            if (res.isSuccess) onDeleted()
        }
    }

    fun clearError() {
        _actionError.value = null
    }
}
