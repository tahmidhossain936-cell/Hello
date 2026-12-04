package com.example.ui.viewmodel

import android.content.Context
import android.net.ConnectivityManager
import android.net.Network
import android.util.Log
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.example.backup.DriveAuthState
import com.example.backup.GoogleDriveBackupManager
import com.example.core.firestore.UiState
import com.example.core.firestore.extractFirestoreErrorMessage
import com.example.data.local.AppPreferences
import com.example.data.local.HelloRoomDatabase
import com.example.data.local.LocalMediaEntity
import com.example.data.local.PreferencesRepository
import com.example.data.model.BackupFrequency
import com.example.data.model.BlockedUser
import com.example.data.model.CallHistoryEntry
import com.example.data.model.CallSession
import com.example.data.model.CallType
import com.example.data.model.ChatListItem
import com.example.data.model.Group
import com.example.data.model.GroupMember
import com.example.data.model.P2PTransfer
import com.example.data.model.PrivacyScope
import com.example.data.model.PrivateUserInfo
import com.example.data.model.StatusMediaType
import com.example.data.model.StatusPost
import com.example.data.model.StatusPrivacyMode
import com.example.data.model.ThemePreference
import com.example.data.model.UserProfile
import com.example.data.repository.CallAndStatusRepository
import com.example.data.repository.ChatRepository
import com.example.data.repository.GroupRepository
import com.example.data.repository.UserRepository
import com.example.webrtc.ActiveCallUiState
import com.example.webrtc.ActiveTransferUi
import com.example.webrtc.P2pTransferManager
import com.example.webrtc.WebRtcCallManager
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.firstOrNull
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

class MainViewModel(
    appContext: Context,
    private val currentUserId: String,
    private val userRepository: UserRepository,
    private val chatRepository: ChatRepository,
    private val groupRepository: GroupRepository,
    private val callAndStatusRepository: CallAndStatusRepository,
    private val preferencesRepository: PreferencesRepository,
    private val roomDb: HelloRoomDatabase,
    val webRtcCallManager: WebRtcCallManager,
    val p2pTransferManager: P2pTransferManager,
    private val driveBackupManager: GoogleDriveBackupManager
) : ViewModel() {

    private val connectivityManager =
        appContext.getSystemService(Context.CONNECTIVITY_SERVICE) as ConnectivityManager

    val myProfile: StateFlow<UserProfile?> = userRepository.observeUserProfile(currentUserId)
        .catch { e ->
            if (e is CancellationException) throw e
            Log.w(TAG, "Profile observe error", e)
            emit(null)
        }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000L), null)

    val myPrivateInfo: StateFlow<PrivateUserInfo?> = userRepository.observePrivateInfo(currentUserId)
        .catch { e ->
            if (e is CancellationException) throw e
            emit(null)
        }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000L), null)

    val blockedUsers: StateFlow<List<BlockedUser>> = userRepository.observeBlockedUsers(currentUserId)
        .catch { e ->
            if (e is CancellationException) throw e
            emit(emptyList())
        }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000L), emptyList())

    val preferences: StateFlow<AppPreferences> = preferencesRepository.preferencesFlow
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000L), AppPreferences())

    private val peerProfilesCache = MutableStateFlow<Map<String, UserProfile>>(emptyMap())

    val chatsState: StateFlow<UiState<List<ChatListItem>>> = combine(
        chatRepository.observePrivateChats(currentUserId),
        chatRepository.observeChatStates(currentUserId),
        groupRepository.observeMyGroups(currentUserId),
        peerProfilesCache
    ) { privateChats, states, groups, peerMap ->
        val privateItems = privateChats.map { chat ->
            val peerUid = chat.memberUids.firstOrNull { it != currentUserId } ?: ""
            val peer = peerMap[peerUid]
            val st = states[chat.id]
            val title = peer?.displayName?.ifBlank { null }
                ?: chat.memberNames[peerUid]?.ifBlank { null }
                ?: "Contact"
            ChatListItem(
                chatId = chat.id,
                isGroup = false,
                title = title,
                subtitle = chat.lastMessagePreview.ifBlank { "Tap to send an encrypted message" },
                peerUid = peerUid,
                online = peer?.online ?: false,
                lastSeenMillis = peer?.lastSeen?.toDate()?.time ?: 0L,
                unreadCount = st?.unreadCount ?: 0L,
                pinned = st?.pinned ?: false,
                archived = st?.archived ?: false,
                muted = st?.muted ?: false,
                lastMessageAtMillis = chat.lastMessageAt?.toDate()?.time ?: 0L,
                photoThumb = peer?.photoThumb.orEmpty()
            )
        }

        val groupItems = groups.map { grp ->
            val st = states[grp.id]
            ChatListItem(
                chatId = grp.id,
                isGroup = true,
                title = grp.name,
                subtitle = if (grp.lastMessagePreview.isNotBlank()) {
                    "${grp.lastMessageSenderName}: ${grp.lastMessagePreview}"
                } else {
                    grp.description.ifBlank { "${grp.memberUids.size} members" }
                },
                unreadCount = st?.unreadCount ?: 0L,
                pinned = st?.pinned ?: false,
                archived = st?.archived ?: false,
                muted = st?.muted ?: false,
                lastMessageAtMillis = grp.lastMessageAt?.toDate()?.time ?: 0L
            )
        }

        // Trigger async profile lookup for newly discovered peers
        privateChats.forEach { chat ->
            val peerUid = chat.memberUids.firstOrNull { it != currentUserId }
            if (!peerUid.isNullOrBlank() && !peerMap.containsKey(peerUid)) {
                fetchPeerProfile(peerUid)
            }
        }

        val merged = (privateItems + groupItems)
            .sortedWith(compareByDescending<ChatListItem> { it.pinned }.thenByDescending { it.lastMessageAtMillis })
        UiState.Success(merged) as UiState<List<ChatListItem>>
    }
        .catch { error ->
            if (error is CancellationException &&
                generateSequence<Throwable>(error) { it.cause }.none { it.javaClass.simpleName == "FirebaseFirestoreException" }
            ) throw error
            emit(UiState.Error(extractFirestoreErrorMessage(error, "Failed to load conversations")))
        }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000L), UiState.Loading)

    val callHistoryState: StateFlow<UiState<List<CallHistoryEntry>>> =
        callAndStatusRepository.observeCallHistory(currentUserId)
            .map<List<CallHistoryEntry>, UiState<List<CallHistoryEntry>>> { UiState.Success(it) }
            .catch { error ->
                if (error is CancellationException &&
                    generateSequence<Throwable>(error) { it.cause }.none { it.javaClass.simpleName == "FirebaseFirestoreException" }
                ) throw error
                emit(UiState.Error(extractFirestoreErrorMessage(error, "Failed to load call history")))
            }
            .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000L), UiState.Loading)

    val incomingCalls: StateFlow<List<CallSession>> =
        callAndStatusRepository.observeIncomingCalls(currentUserId)
            .catch { e ->
                if (e is CancellationException) throw e
                emit(emptyList())
            }
            .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000L), emptyList())

    val activeCall: StateFlow<ActiveCallUiState?> = webRtcCallManager.callState

    val incomingTransfers: StateFlow<List<P2PTransfer>> =
        callAndStatusRepository.observeIncomingTransfers(currentUserId)
            .catch { e ->
                if (e is CancellationException) throw e
                emit(emptyList())
            }
            .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000L), emptyList())

    val activeTransfers: StateFlow<Map<String, ActiveTransferUi>> = p2pTransferManager.transfers

    val statusesState: StateFlow<UiState<List<StatusPost>>> = combine(
        callAndStatusRepository.observeActiveStatuses(currentUserId),
        callAndStatusRepository.observeMyStatuses(currentUserId)
    ) { contactsStatuses, ownStatuses ->
        val merged = (ownStatuses + contactsStatuses)
            .distinctBy { it.id }
            .sortedByDescending { it.createdAt?.toDate()?.time ?: 0L }
        UiState.Success(merged) as UiState<List<StatusPost>>
    }
        .catch { error ->
            if (error is CancellationException &&
                generateSequence<Throwable>(error) { it.cause }.none { it.javaClass.simpleName == "FirebaseFirestoreException" }
            ) throw error
            emit(UiState.Error(extractFirestoreErrorMessage(error, "Failed to load updates")))
        }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000L), UiState.Loading)

    val cachedMedia: StateFlow<List<LocalMediaEntity>> = roomDb.localMediaDao().observeAllMedia()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000L), emptyList())

    private val _userSearchResults = MutableStateFlow<List<UserProfile>>(emptyList())
    val userSearchResults: StateFlow<List<UserProfile>> = _userSearchResults.asStateFlow()

    private val _isSearchingUsers = MutableStateFlow(false)
    val isSearchingUsers: StateFlow<Boolean> = _isSearchingUsers.asStateFlow()

    private val _userSearchError = MutableStateFlow<String?>(null)
    val userSearchError: StateFlow<String?> = _userSearchError.asStateFlow()

    private val _backupProgress = MutableStateFlow<Float?>(null)
    val backupProgress: StateFlow<Float?> = _backupProgress.asStateFlow()

    private val _statusMessage = MutableStateFlow<String?>(null)
    val statusMessage: StateFlow<String?> = _statusMessage.asStateFlow()

    private val networkCallback = object : ConnectivityManager.NetworkCallback() {
        override fun onAvailable(network: Network) {
            viewModelScope.launch {
                val me = myProfile.value ?: return@launch
                chatRepository.flushOfflineOutbox(me) { uid ->
                    userRepository.getUserProfileOnce(uid).getOrNull()
                }
            }
        }
    }

    init {
        viewModelScope.launch {
            userRepository.setOnlineStatus(true)
        }
        runCatching { connectivityManager.registerDefaultNetworkCallback(networkCallback) }
    }

    override fun onCleared() {
        super.onCleared()
        runCatching { connectivityManager.unregisterNetworkCallback(networkCallback) }
    }

    private fun fetchPeerProfile(uid: String) {
        viewModelScope.launch {
            val profile = userRepository.getUserProfileOnce(uid).getOrNull() ?: return@launch
            peerProfilesCache.value = peerProfilesCache.value + (uid to profile)
        }
    }

    fun searchUsers(query: String) {
        if (query.isBlank()) {
            _userSearchResults.value = emptyList()
            _userSearchError.value = null
            return
        }
        viewModelScope.launch {
            _isSearchingUsers.value = true
            _userSearchError.value = null
            val res = userRepository.searchUsersByQuery(query)
            _isSearchingUsers.value = false
            if (res.isSuccess) {
                _userSearchResults.value = res.getOrDefault(emptyList())
            } else {
                _userSearchError.value = res.exceptionOrNull()?.localizedMessage ?: "Search failed"
            }
        }
    }

    suspend fun openPrivateChatWith(peer: UserProfile): Result<String> {
        val me = myProfile.value ?: UserProfile(uid = currentUserId, displayName = "User")
        peerProfilesCache.value = peerProfilesCache.value + (peer.uid to peer)
        return chatRepository.getOrCreatePrivateChat(peer, me)
    }

    fun togglePinChat(chatId: String, currentPinned: Boolean) {
        viewModelScope.launch { chatRepository.updateChatState(chatId, pinned = !currentPinned) }
    }

    fun toggleArchiveChat(chatId: String, currentArchived: Boolean) {
        viewModelScope.launch { chatRepository.updateChatState(chatId, archived = !currentArchived) }
    }

    fun toggleMuteChat(chatId: String, currentMuted: Boolean) {
        viewModelScope.launch { chatRepository.updateChatState(chatId, muted = !currentMuted) }
    }

    fun createGroup(
        name: String,
        description: String,
        members: List<UserProfile>,
        onCreated: (String) -> Unit
    ) {
        val me = myProfile.value ?: return
        viewModelScope.launch {
            val res = groupRepository.createGroup(name, description, me, members)
            if (res.isSuccess) {
                onCreated(res.getOrThrow())
            } else {
                _statusMessage.value = res.exceptionOrNull()?.localizedMessage ?: "Failed to create group"
            }
        }
    }

    fun joinGroupByInvite(code: String, onJoined: (String) -> Unit) {
        val me = myProfile.value ?: return
        viewModelScope.launch {
            val res = groupRepository.joinByInviteCode(code, me)
            if (res.isSuccess) {
                onJoined(res.getOrThrow())
            } else {
                _statusMessage.value = res.exceptionOrNull()?.localizedMessage ?: "Invalid invite code"
            }
        }
    }

    fun startCall(peerUid: String, peerName: String, callType: CallType, groupId: String? = null, groupMembers: List<String> = emptyList()) {
        val me = myProfile.value
        webRtcCallManager.startOutgoingCall(
            myUid = currentUserId,
            myName = me?.displayName?.ifBlank { "Hello User" } ?: "Hello User",
            peerUid = peerUid,
            peerName = peerName,
            callType = callType,
            groupId = groupId,
            groupMembers = groupMembers
        )
    }

    fun acceptIncomingCall(session: CallSession) {
        webRtcCallManager.acceptIncomingCall(currentUserId, session)
    }

    fun rejectIncomingCall(session: CallSession) {
        webRtcCallManager.rejectIncomingCall(session)
    }

    fun acceptIncomingTransfer(transfer: P2PTransfer) {
        p2pTransferManager.acceptIncomingTransfer(currentUserId, transfer)
    }

    fun postTextStatus(text: String, bgHex: String, privacyMode: StatusPrivacyMode) {
        val me = myProfile.value ?: return
        viewModelScope.launch {
            val res = callAndStatusRepository.postStatus(
                authorName = me.displayName,
                mediaType = StatusMediaType.TEXT,
                textContent = text,
                backgroundColorHex = bgHex,
                privacyMode = privacyMode
            )
            if (res.isFailure) {
                _statusMessage.value = res.exceptionOrNull()?.localizedMessage ?: "Failed to post update"
            }
        }
    }

    fun postMediaStatus(
        caption: String,
        mediaType: StatusMediaType,
        fileName: String,
        mimeType: String,
        privacyMode: StatusPrivacyMode
    ) {
        val me = myProfile.value ?: return
        viewModelScope.launch {
            val res = callAndStatusRepository.postStatus(
                authorName = me.displayName,
                mediaType = mediaType,
                textContent = caption,
                backgroundColorHex = "#0D7A6F",
                privacyMode = privacyMode,
                mediaFileName = fileName,
                mediaMimeType = mimeType
            )
            if (res.isFailure) {
                _statusMessage.value = res.exceptionOrNull()?.localizedMessage ?: "Failed to post media status"
            }
        }
    }

    fun markStatusViewed(status: StatusPost) {
        viewModelScope.launch { callAndStatusRepository.markStatusViewed(status) }
    }

    fun deleteStatus(statusId: String) {
        viewModelScope.launch { callAndStatusRepository.deleteStatus(statusId) }
    }

    fun blockUser(targetUid: String, displayName: String) {
        viewModelScope.launch {
            val res = userRepository.blockUser(targetUid, displayName)
            _statusMessage.value = if (res.isSuccess) "User blocked." else res.exceptionOrNull()?.localizedMessage
        }
    }

    fun unblockUser(targetUid: String) {
        viewModelScope.launch {
            val res = userRepository.unblockUser(targetUid)
            _statusMessage.value = if (res.isSuccess) "User unblocked." else res.exceptionOrNull()?.localizedMessage
        }
    }

    fun reportUser(targetUid: String, reason: String, details: String) {
        viewModelScope.launch {
            val res = userRepository.reportUser(targetUid, reason, details)
            _statusMessage.value = if (res.isSuccess) "Report submitted." else res.exceptionOrNull()?.localizedMessage
        }
    }

    fun setTheme(theme: ThemePreference) {
        viewModelScope.launch { preferencesRepository.setTheme(theme) }
    }

    fun updatePrivacy(lastSeen: PrivacyScope, photo: PrivacyScope, about: PrivacyScope, readReceipts: Boolean) {
        viewModelScope.launch {
            val res = userRepository.updatePrivacySettings(lastSeen, photo, about, readReceipts)
            if (res.isSuccess) _statusMessage.value = "Privacy settings updated."
        }
    }

    fun updateNotifications(priv: Boolean, grp: Boolean, calls: Boolean, status: Boolean) {
        viewModelScope.launch {
            preferencesRepository.setNotificationSettings(priv, grp, calls, status)
        }
    }

    fun updateBackupSettings(frequency: BackupFrequency, includeAttachments: Boolean) {
        viewModelScope.launch {
            preferencesRepository.setBackupSettings(frequency, includeAttachments)
            driveBackupManager.scheduleAutomaticBackup(frequency)
        }
    }

    suspend fun requestDriveAuth(): DriveAuthState = driveBackupManager.requestDriveAuthorization()

    fun extractDriveToken(activity: android.app.Activity, data: android.content.Intent?): String? =
        driveBackupManager.extractTokenFromActivityResult(activity, data)

    fun runManualBackup(accessToken: String, passphrase: String?) {
        viewModelScope.launch {
            _backupProgress.value = 0.05f
            val res = driveBackupManager.performEncryptedBackup(
                uid = currentUserId,
                accessToken = accessToken,
                passphrase = passphrase,
                onProgress = { _backupProgress.value = it }
            )
            _backupProgress.value = null
            _statusMessage.value = if (res.isSuccess) {
                res.getOrNull()
            } else {
                res.exceptionOrNull()?.localizedMessage ?: "Backup failed"
            }
        }
    }

    fun restoreBackup(accessToken: String, passphrase: String?) {
        viewModelScope.launch {
            _backupProgress.value = 0.3f
            val res = driveBackupManager.restoreLatestBackup(currentUserId, accessToken, passphrase)
            _backupProgress.value = null
            _statusMessage.value = if (res.isSuccess) {
                "Restored ${res.getOrDefault(0)} encrypted messages into local cache."
            } else {
                res.exceptionOrNull()?.localizedMessage ?: "Restore failed"
            }
        }
    }

    fun clearLocalCache() {
        viewModelScope.launch {
            roomDb.messageCacheDao().clearAll()
            roomDb.localMediaDao().clearAll()
            _statusMessage.value = "Local message & media cache cleared."
        }
    }

    fun observePeerProfile(uid: String): Flow<UserProfile?> =
        userRepository.observeUserProfile(uid)
            .catch { e -> if (e is CancellationException) throw e; emit(null) }

    fun observeGroup(groupId: String): Flow<Group?> =
        groupRepository.observeGroup(groupId)
            .catch { e -> if (e is CancellationException) throw e; emit(null) }

    fun observeGroupMembers(groupId: String): Flow<List<GroupMember>> =
        groupRepository.observeGroupMembers(groupId, currentUserId)
            .catch { e -> if (e is CancellationException) throw e; emit(emptyList()) }

    fun updateGroupSettings(
        groupId: String,
        name: String,
        description: String,
        adminOnlyMessaging: Boolean,
        adminOnlyEditInfo: Boolean,
        allowMemberInvites: Boolean
    ) {
        viewModelScope.launch {
            val res = groupRepository.updateGroupInfoAndPermissions(
                groupId = groupId,
                name = name,
                description = description,
                adminOnlyMessaging = adminOnlyMessaging,
                adminOnlyEditInfo = adminOnlyEditInfo,
                allowMemberInvites = allowMemberInvites
            )
            _statusMessage.value = if (res.isSuccess) "Group updated." else res.exceptionOrNull()?.localizedMessage
        }
    }

    fun addGroupMember(group: Group, user: UserProfile) {
        viewModelScope.launch {
            val res = groupRepository.addMember(group, user)
            if (res.isFailure) _statusMessage.value = res.exceptionOrNull()?.localizedMessage
        }
    }

    fun removeGroupMember(group: Group, uid: String) {
        viewModelScope.launch {
            val res = groupRepository.removeMember(group, uid)
            if (res.isFailure) _statusMessage.value = res.exceptionOrNull()?.localizedMessage
        }
    }

    fun leaveGroup(group: Group, onLeft: () -> Unit) {
        viewModelScope.launch {
            val res = groupRepository.removeMember(group, currentUserId)
            if (res.isSuccess) {
                _statusMessage.value = "Left ${group.name}."
                onLeft()
            } else {
                _statusMessage.value = res.exceptionOrNull()?.localizedMessage
            }
        }
    }

    fun toggleGroupAdmin(group: Group, uid: String, makeAdmin: Boolean) {
        viewModelScope.launch {
            groupRepository.toggleAdminRole(group, uid, makeAdmin)
        }
    }

    fun deleteGroup(groupId: String, onDeleted: () -> Unit) {
        viewModelScope.launch {
            val res = groupRepository.deleteGroup(groupId)
            if (res.isSuccess) {
                _statusMessage.value = "Group deleted."
                onDeleted()
            } else {
                _statusMessage.value = res.exceptionOrNull()?.localizedMessage
            }
        }
    }

    fun forwardMessageToChat(target: ChatListItem, text: String) {
        val me = myProfile.value ?: UserProfile(uid = currentUserId, displayName = "User")
        viewModelScope.launch {
            val res = if (target.isGroup) {
                val grp = runCatching { groupRepository.observeGroup(target.chatId).firstOrNull() }.getOrNull()
                if (grp != null) {
                    groupRepository.sendGroupMessage(
                        group = grp,
                        sender = me,
                        text = text,
                        forwarded = true
                    )
                } else {
                    Result.failure(IllegalStateException("Group unavailable"))
                }
            } else {
                val peerUid = target.peerUid ?: return@launch
                val peer = userRepository.getUserProfileOnce(peerUid).getOrNull() ?: return@launch
                chatRepository.sendPrivateMessage(
                    chatId = target.chatId,
                    peer = peer,
                    myProfile = me,
                    plaintext = text,
                    forwarded = true
                )
            }
            _statusMessage.value = if (res.isSuccess) "Forwarded to ${target.title}" else res.exceptionOrNull()?.localizedMessage
        }
    }

    fun clearStatusMessage() {
        _statusMessage.value = null
    }

    companion object {
        private const val TAG = "MainVM"
    }
}
