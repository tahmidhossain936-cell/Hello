package com.example

import android.Manifest
import android.app.PictureInPictureParams
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.os.Bundle
import android.util.Rational
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.core.app.PictureInPictureModeChangedInfo
import androidx.core.content.ContextCompat
import androidx.core.util.Consumer
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import androidx.navigation.NavType
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.rememberNavController
import androidx.navigation.navArgument
import com.example.core.firestore.UiState
import com.example.data.local.AppPreferences
import com.example.data.model.CallType
import com.example.data.model.DecryptedMessage
import com.example.data.model.UserProfile
import com.example.di.HelloContainerProvider
import com.example.notifications.NotificationChannels
import com.example.ui.screens.AboutHelloScreen
import com.example.ui.screens.ActiveCallScreen
import com.example.ui.screens.BlockedUsersScreen
import com.example.ui.screens.CallsTabContent
import com.example.ui.screens.ChatsTabContent
import com.example.ui.screens.ConversationScreen
import com.example.ui.screens.CreateGroupScreen
import com.example.ui.screens.CreateStatusScreen
import com.example.ui.screens.GoogleDriveBackupScreen
import com.example.ui.screens.GroupInfoScreen
import com.example.ui.screens.GroupMembersScreen
import com.example.ui.screens.HomeScaffold
import com.example.ui.screens.IncomingCallScreen
import com.example.ui.screens.MediaPreviewScreen
import com.example.ui.screens.NotificationSettingsScreen
import com.example.ui.screens.OtpVerificationScreen
import com.example.ui.screens.PhoneLoginScreen
import com.example.ui.screens.PrivacySettingsScreen
import com.example.ui.screens.ProfileSetupScreen
import com.example.ui.screens.SettingsTabContent
import com.example.ui.screens.SplashScreen
import com.example.ui.screens.StatusViewerScreen
import com.example.ui.screens.StorageSettingsScreen
import com.example.ui.screens.UpdatesTabContent
import com.example.ui.screens.UserProfileScreen
import com.example.ui.screens.WelcomeScreen
import com.example.ui.theme.HelloTheme
import com.example.ui.viewmodel.AuthViewModel
import com.example.ui.viewmodel.ConversationViewModel
import com.example.ui.viewmodel.MainViewModel
import com.google.firebase.auth.FirebaseUser
import kotlinx.coroutines.launch

class MainActivity : ComponentActivity() {

    private var deepLinkTypeState by mutableStateOf<String?>(null)
    private var deepLinkIdState by mutableStateOf<String?>(null)
    private var inPipModeState by mutableStateOf(false)

    private val pipListener = Consumer<PictureInPictureModeChangedInfo> { info ->
        inPipModeState = info.isInPictureInPictureMode
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        addOnPictureInPictureModeChangedListener(pipListener)
        extractDeepLink(intent)

        val container = (application as HelloContainerProvider).container

        setContent {
            val prefs by container.preferencesRepository.preferencesFlow
                .collectAsStateWithLifecycle(initialValue = AppPreferences())

            val authViewModel: AuthViewModel = viewModel(
                factory = viewModelFactory {
                    initializer {
                        AuthViewModel(container.authRepository, container.userRepository)
                    }
                }
            )

            val currentUser by authViewModel.currentUser.collectAsStateWithLifecycle()
            val myProfile by authViewModel.myProfile.collectAsStateWithLifecycle()
            val profileChecked by authViewModel.profileChecked.collectAsStateWithLifecycle()
            val authUiState by authViewModel.authUiState.collectAsStateWithLifecycle()

            LaunchedEffect(Unit) {
                authViewModel.attemptAutoSignIn(this@MainActivity)
            }

            HelloTheme(themePreference = prefs.theme) {
                when {
                    !profileChecked -> {
                        SplashScreen()
                    }
                    currentUser == null -> {
                        UnauthenticatedFlow(
                            activity = this@MainActivity,
                            authViewModel = authViewModel,
                            authUiState = authUiState
                        )
                    }
                    myProfile == null -> {
                        val user = currentUser!!
                        val initialName = user.displayName.orEmpty()
                        val initialHandle = (user.email?.substringBefore("@") ?: user.displayName.orEmpty())
                            .lowercase()
                            .replace(Regex("[^a-z0-9_]"), "")
                            .take(24)
                        ProfileSetupScreen(
                            initialDisplayName = initialName,
                            initialUsername = initialHandle,
                            initialAbout = "Hey there! I am using Hello.",
                            authState = authUiState,
                            isEditingExisting = false,
                            onSave = { name, handle, about, photoThumb ->
                                authViewModel.saveInitialProfile(name, handle, about, photoThumb)
                            }
                        )
                    }
                    else -> {
                        val uid = currentUser!!.uid
                        key(uid) {
                            AuthenticatedFlow(
                                activity = this@MainActivity,
                                uid = uid,
                                currentUser = currentUser!!,
                                authViewModel = authViewModel,
                                isInPictureInPicture = inPipModeState,
                                deepLinkType = deepLinkTypeState,
                                deepLinkId = deepLinkIdState,
                                onConsumeDeepLink = {
                                    deepLinkTypeState = null
                                    deepLinkIdState = null
                                },
                                onRequestPip = {
                                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                                        val params = PictureInPictureParams.Builder()
                                            .setAspectRatio(Rational(9, 16))
                                            .build()
                                        runCatching { enterPictureInPictureMode(params) }
                                    }
                                }
                            )
                        }
                    }
                }
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        extractDeepLink(intent)
    }

    override fun onDestroy() {
        removeOnPictureInPictureModeChangedListener(pipListener)
        super.onDestroy()
    }

    private fun extractDeepLink(intent: Intent?) {
        val type = intent?.getStringExtra("deep_link_type")
        val id = intent?.getStringExtra("deep_link_id")
        if (!type.isNullOrBlank()) {
            deepLinkTypeState = type
            deepLinkIdState = id
        }
    }
}

@Composable
private fun UnauthenticatedFlow(
    activity: ComponentActivity,
    authViewModel: AuthViewModel,
    authUiState: com.example.ui.viewmodel.AuthUiState
) {
    val navController = rememberNavController()

    LaunchedEffect(authUiState.verificationId) {
        if (!authUiState.verificationId.isNullOrBlank() &&
            navController.currentDestination?.route == "phone_login"
        ) {
            navController.navigate("otp_verify")
        }
    }

    NavHost(navController = navController, startDestination = "welcome") {
        composable("welcome") {
            WelcomeScreen(
                authState = authUiState,
                onGoogleSignIn = { authViewModel.signInWithGoogle(activity, linkToExisting = false) },
                onPhoneLoginClick = {
                    authViewModel.clearMessages()
                    navController.navigate("phone_login")
                }
            )
        }
        composable("phone_login") {
            PhoneLoginScreen(
                title = "Enter Phone Number",
                authState = authUiState,
                onBack = { navController.popBackStack() },
                onSendOtp = { dial, phone ->
                    authViewModel.sendPhoneOtp(activity, dial, phone, isResend = false, linkToExisting = false)
                }
            )
        }
        composable("otp_verify") {
            OtpVerificationScreen(
                authState = authUiState,
                onBack = { navController.popBackStack() },
                onVerifyOtp = { code -> authViewModel.verifyOtpCode(activity, code) },
                onResendOtp = {
                    authViewModel.sendPhoneOtp(
                        activity = activity,
                        countryCode = "",
                        rawPhone = authUiState.pendingPhoneNumber,
                        isResend = true,
                        linkToExisting = false
                    )
                }
            )
        }
    }
}

private data class PendingCallRequest(
    val peerUid: String,
    val peerName: String,
    val callType: CallType,
    val groupId: String? = null,
    val groupMembers: List<String> = emptyList()
)

@Composable
private fun AuthenticatedFlow(
    activity: ComponentActivity,
    uid: String,
    currentUser: FirebaseUser,
    authViewModel: AuthViewModel,
    isInPictureInPicture: Boolean,
    deepLinkType: String?,
    deepLinkId: String?,
    onConsumeDeepLink: () -> Unit,
    onRequestPip: () -> Unit
) {
    val context = LocalContext.current
    val container = (activity.application as HelloContainerProvider).container
    val scope = rememberCoroutineScope()
    val snackbarHostState = remember { SnackbarHostState() }

    val mainViewModel: MainViewModel = viewModel(
        key = uid,
        factory = viewModelFactory {
            initializer {
                MainViewModel(
                    appContext = container.let { activity.applicationContext },
                    currentUserId = uid,
                    userRepository = container.userRepository,
                    chatRepository = container.chatRepository,
                    groupRepository = container.groupRepository,
                    callAndStatusRepository = container.callAndStatusRepository,
                    preferencesRepository = container.preferencesRepository,
                    roomDb = container.roomDb,
                    webRtcCallManager = container.webRtcCallManager,
                    p2pTransferManager = container.p2pTransferManager,
                    driveBackupManager = container.googleDriveBackupManager
                )
            }
        }
    )

    val myProfile by mainViewModel.myProfile.collectAsStateWithLifecycle()
    val myPrivateInfo by mainViewModel.myPrivateInfo.collectAsStateWithLifecycle()
    val preferences by mainViewModel.preferences.collectAsStateWithLifecycle()
    val chatsState by mainViewModel.chatsState.collectAsStateWithLifecycle()
    val callHistoryState by mainViewModel.callHistoryState.collectAsStateWithLifecycle()
    val incomingCalls by mainViewModel.incomingCalls.collectAsStateWithLifecycle()
    val activeCall by mainViewModel.activeCall.collectAsStateWithLifecycle()
    val incomingTransfers by mainViewModel.incomingTransfers.collectAsStateWithLifecycle()
    val activeTransfers by mainViewModel.activeTransfers.collectAsStateWithLifecycle()
    val statusesState by mainViewModel.statusesState.collectAsStateWithLifecycle()
    val blockedUsers by mainViewModel.blockedUsers.collectAsStateWithLifecycle()
    val cachedMedia by mainViewModel.cachedMedia.collectAsStateWithLifecycle()
    val userSearchResults by mainViewModel.userSearchResults.collectAsStateWithLifecycle()
    val isSearchingUsers by mainViewModel.isSearchingUsers.collectAsStateWithLifecycle()
    val userSearchError by mainViewModel.userSearchError.collectAsStateWithLifecycle()
    val backupProgress by mainViewModel.backupProgress.collectAsStateWithLifecycle()
    val statusMessage by mainViewModel.statusMessage.collectAsStateWithLifecycle()
    val authUiState by authViewModel.authUiState.collectAsStateWithLifecycle()

    val navController = rememberNavController()
    var selectedTab by rememberSaveable { mutableIntStateOf(0) }
    var mediaPreviewMsg by remember { mutableStateOf<DecryptedMessage?>(null) }
    var pendingCall by remember { mutableStateOf<PendingCallRequest?>(null) }

    val callPermLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestMultiplePermissions()
    ) { results ->
        val req = pendingCall ?: return@rememberLauncherForActivityResult
        pendingCall = null
        val isVideo = req.callType == CallType.VIDEO || req.callType == CallType.GROUP_VIDEO
        val audioOk = results[Manifest.permission.RECORD_AUDIO] == true ||
            ContextCompat.checkSelfPermission(context, Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED
        val camOk = !isVideo || results[Manifest.permission.CAMERA] == true ||
            ContextCompat.checkSelfPermission(context, Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED
        if (audioOk && camOk) {
            mainViewModel.startCall(req.peerUid, req.peerName, req.callType, req.groupId, req.groupMembers)
        } else {
            scope.launch { snackbarHostState.showSnackbar("Microphone and camera permissions are required for calls.") }
        }
    }

    fun launchCallWithPermission(
        peerUid: String,
        peerName: String,
        callType: CallType,
        groupId: String? = null,
        groupMembers: List<String> = emptyList()
    ) {
        val isVideo = callType == CallType.VIDEO || callType == CallType.GROUP_VIDEO
        val needed = buildList {
            if (ContextCompat.checkSelfPermission(context, Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED) {
                add(Manifest.permission.RECORD_AUDIO)
            }
            if (isVideo && ContextCompat.checkSelfPermission(context, Manifest.permission.CAMERA) != PackageManager.PERMISSION_GRANTED) {
                add(Manifest.permission.CAMERA)
            }
        }
        if (needed.isEmpty()) {
            mainViewModel.startCall(peerUid, peerName, callType, groupId, groupMembers)
        } else {
            pendingCall = PendingCallRequest(peerUid, peerName, callType, groupId, groupMembers)
            callPermLauncher.launch(needed.toTypedArray())
        }
    }

    // Lifecycle online/offline tracking
    val lifecycleOwner = LocalLifecycleOwner.current
    DisposableEffect(lifecycleOwner, uid) {
        val observer = LifecycleEventObserver { _, event ->
            when (event) {
                Lifecycle.Event.ON_RESUME -> scope.launch { container.userRepository.setOnlineStatus(true) }
                Lifecycle.Event.ON_STOP -> scope.launch { container.userRepository.setOnlineStatus(false) }
                else -> Unit
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    // Sync FCM device token
    LaunchedEffect(uid) {
        NotificationChannels.syncDeviceToken(context)
    }

    // Handle snackbars from MainViewModel or AuthViewModel
    LaunchedEffect(statusMessage) {
        if (!statusMessage.isNullOrBlank()) {
            snackbarHostState.showSnackbar(statusMessage!!)
            mainViewModel.clearStatusMessage()
        }
    }
    LaunchedEffect(authUiState.infoMessage, authUiState.errorMessage) {
        val msg = authUiState.infoMessage ?: authUiState.errorMessage
        if (!msg.isNullOrBlank()) {
            snackbarHostState.showSnackbar(msg)
            authViewModel.clearMessages()
        }
    }

    // Handle FCM deep links
    LaunchedEffect(deepLinkType, deepLinkId) {
        if (!deepLinkType.isNullOrBlank()) {
            when (deepLinkType) {
                "private" -> if (!deepLinkId.isNullOrBlank()) navController.navigate("chat/$deepLinkId/false/none")
                "group" -> if (!deepLinkId.isNullOrBlank()) navController.navigate("chat/$deepLinkId/true/none")
                "call" -> selectedTab = 2
                "status" -> selectedTab = 1
            }
            onConsumeDeepLink()
        }
    }

    // Navigate to OTP screen when linking phone number inside authenticated flow
    LaunchedEffect(authUiState.verificationId) {
        if (!authUiState.verificationId.isNullOrBlank() &&
            navController.currentDestination?.route == "link_phone"
        ) {
            navController.navigate("link_otp")
        }
    }

    // Return to home when phone linking completes
    LaunchedEffect(myPrivateInfo?.linkedProviders) {
        val route = navController.currentDestination?.route
        if ((route == "link_phone" || route == "link_otp") &&
            myPrivateInfo?.linkedProviders?.contains("phone") == true
        ) {
            navController.popBackStack("home", inclusive = false)
        }
    }

    Box(modifier = Modifier.fillMaxSize()) {
        Scaffold(
            snackbarHost = { SnackbarHost(hostState = snackbarHostState) },
            contentWindowInsets = WindowInsets(0, 0, 0, 0)
        ) { innerPadding ->
            NavHost(
                navController = navController,
                startDestination = "home",
                modifier = Modifier.padding(innerPadding)
            ) {
                composable("home") {
                    HomeScaffold(
                        selectedTab = selectedTab,
                        onSelectTab = { selectedTab = it },
                        chatsContent = { padding ->
                            ChatsTabContent(
                                modifier = Modifier.padding(padding),
                                myUid = uid,
                                chatsState = chatsState,
                                userSearchResults = userSearchResults,
                                isSearchingUsers = isSearchingUsers,
                                userSearchError = userSearchError,
                                incomingTransfers = incomingTransfers,
                                onSearchUsers = mainViewModel::searchUsers,
                                onOpenUserChat = { peer ->
                                    scope.launch {
                                        val res = mainViewModel.openPrivateChatWith(peer)
                                        res.getOrNull()?.let { chatId ->
                                            navController.navigate("chat/$chatId/false/${peer.uid}")
                                        }
                                    }
                                },
                                onOpenChatItem = { item ->
                                    val peerArg = item.peerUid?.takeIf { it.isNotBlank() } ?: "none"
                                    navController.navigate("chat/${item.chatId}/${item.isGroup}/$peerArg")
                                },
                                onCreateGroupClick = { navController.navigate("create_group") },
                                onTogglePin = { mainViewModel.togglePinChat(it.chatId, it.pinned) },
                                onToggleArchive = { mainViewModel.toggleArchiveChat(it.chatId, it.archived) },
                                onToggleMute = { mainViewModel.toggleMuteChat(it.chatId, it.muted) },
                                onAcceptTransfer = mainViewModel::acceptIncomingTransfer
                            )
                        },
                        updatesContent = { padding ->
                            UpdatesTabContent(
                                modifier = Modifier.padding(padding),
                                myUid = uid,
                                statusesState = statusesState,
                                activeTransfers = activeTransfers,
                                incomingTransfers = incomingTransfers,
                                onCreateStatusClick = { navController.navigate("create_status") },
                                onOpenStatus = { st -> navController.navigate("status_viewer/${st.id}") },
                                onAcceptTransfer = mainViewModel::acceptIncomingTransfer
                            )
                        },
                        callsContent = { padding ->
                            CallsTabContent(
                                modifier = Modifier.padding(padding),
                                callHistoryState = callHistoryState,
                                onCallAgain = { pUid, pName, type ->
                                    launchCallWithPermission(pUid, pName, type)
                                }
                            )
                        },
                        settingsContent = { padding ->
                            SettingsTabContent(
                                modifier = Modifier.padding(padding),
                                profile = myProfile,
                                privateInfo = myPrivateInfo,
                                preferences = preferences,
                                onEditProfile = { navController.navigate("edit_profile") },
                                onLinkGoogle = { authViewModel.signInWithGoogle(activity, linkToExisting = true) },
                                onLinkPhone = {
                                    authViewModel.clearMessages()
                                    navController.navigate("link_phone")
                                },
                                onChangeTheme = mainViewModel::setTheme,
                                onOpenPrivacy = { navController.navigate("privacy_settings") },
                                onOpenNotifications = { navController.navigate("notification_settings") },
                                onOpenBackup = { navController.navigate("backup_settings") },
                                onOpenStorage = { navController.navigate("storage_settings") },
                                onOpenBlockedUsers = { navController.navigate("blocked_users") },
                                onOpenAbout = { navController.navigate("about_hello") },
                                onSignOut = { authViewModel.signOut(activity) },
                                onDeleteAccount = { authViewModel.deleteAccount(activity) }
                            )
                        }
                    )
                }

                composable(
                    route = "chat/{chatId}/{isGroup}/{peerUid}",
                    arguments = listOf(
                        navArgument("chatId") { type = NavType.StringType },
                        navArgument("isGroup") { type = NavType.BoolType },
                        navArgument("peerUid") { type = NavType.StringType }
                    )
                ) { backStackEntry ->
                    val chatId = backStackEntry.arguments?.getString("chatId").orEmpty()
                    val isGroup = backStackEntry.arguments?.getBoolean("isGroup") ?: false
                    val rawPeerUid = backStackEntry.arguments?.getString("peerUid")
                    val resolvedPeerUid = rawPeerUid?.takeIf { it != "none" && it.isNotBlank() }
                        ?: (chatsState as? UiState.Success)?.data?.firstOrNull { it.chatId == chatId }?.peerUid

                    val convVm: ConversationViewModel = viewModel(
                        key = "${uid}_${chatId}",
                        factory = viewModelFactory {
                            initializer {
                                ConversationViewModel(
                                    currentUserId = uid,
                                    conversationId = chatId,
                                    isGroup = isGroup,
                                    peerUid = resolvedPeerUid,
                                    userRepository = container.userRepository,
                                    chatRepository = container.chatRepository,
                                    groupRepository = container.groupRepository,
                                    voiceRecorderManager = container.voiceRecorderManager,
                                    p2pTransferManager = container.p2pTransferManager
                                )
                            }
                        }
                    )

                    val peerProfile by convVm.peerProfile.collectAsStateWithLifecycle()
                    val groupInfo by convVm.groupInfo.collectAsStateWithLifecycle()
                    val typingUsers by convVm.typingUsers.collectAsStateWithLifecycle()
                    val messagesState by convVm.messagesState.collectAsStateWithLifecycle()
                    val voiceRecorderState by convVm.voiceRecorderState.collectAsStateWithLifecycle()
                    val voicePlaybackState by convVm.voicePlaybackState.collectAsStateWithLifecycle()
                    val actionError by convVm.actionError.collectAsStateWithLifecycle()

                    val forwardTargets = remember(chatsState, chatId) {
                        (chatsState as? UiState.Success)?.data?.filter { it.chatId != chatId } ?: emptyList()
                    }

                    ConversationScreen(
                        myUid = uid,
                        isGroup = isGroup,
                        peerProfile = peerProfile,
                        groupInfo = groupInfo,
                        typingUsers = typingUsers,
                        messagesState = messagesState,
                        activeTransfers = activeTransfers,
                        voiceRecorderState = voiceRecorderState,
                        voicePlaybackState = voicePlaybackState,
                        availableForwardTargets = forwardTargets,
                        actionError = actionError,
                        onBack = { navController.popBackStack() },
                        onOpenHeaderInfo = {
                            if (isGroup) {
                                navController.navigate("group_info/$chatId")
                            } else if (!resolvedPeerUid.isNullOrBlank()) {
                                navController.navigate("user_profile/$resolvedPeerUid")
                            }
                        },
                        onStartAudioCall = {
                            if (isGroup) {
                                val grp = groupInfo ?: return@ConversationScreen
                                val target = grp.memberUids.firstOrNull { it != uid } ?: return@ConversationScreen
                                launchCallWithPermission(target, grp.name, CallType.GROUP_AUDIO, grp.id, grp.memberUids)
                            } else {
                                val p = peerProfile ?: return@ConversationScreen
                                launchCallWithPermission(p.uid, p.displayName, CallType.AUDIO)
                            }
                        },
                        onStartVideoCall = {
                            if (isGroup) {
                                val grp = groupInfo ?: return@ConversationScreen
                                val target = grp.memberUids.firstOrNull { it != uid } ?: return@ConversationScreen
                                launchCallWithPermission(target, grp.name, CallType.GROUP_VIDEO, grp.id, grp.memberUids)
                            } else {
                                val p = peerProfile ?: return@ConversationScreen
                                launchCallWithPermission(p.uid, p.displayName, CallType.VIDEO)
                            }
                        },
                        onSendText = { text, replyTo -> convVm.sendTextMessage(text, replyTo) },
                        onEditMessage = convVm::editMessage,
                        onDeleteMessage = convVm::deleteMessage,
                        onForwardMessage = { target, msg ->
                            mainViewModel.forwardMessageToChat(target, msg.text)
                        },
                        onReactMessage = convVm::reactToMessage,
                        onTypingChanged = convVm::setTyping,
                        onLoadOlder = convVm::loadMoreMessages,
                        onSendUriAttachment = convVm::sendP2pUriAttachment,
                        onStartVoiceRecord = { convVm.voiceRecorderManager.startRecording() },
                        onLockVoiceRecord = convVm.voiceRecorderManager::lockRecording,
                        onStopVoiceRecord = { convVm.voiceRecorderManager.stopAndFinalize() },
                        onCancelVoiceRecord = convVm.voiceRecorderManager::cancelRecording,
                        onSendVoiceNote = convVm::sendRecordedVoiceNote,
                        onClearVoicePreview = convVm.voiceRecorderManager::clearPreview,
                        onTogglePlayVoice = convVm.voiceRecorderManager::togglePlay,
                        onCycleVoiceSpeed = convVm.voiceRecorderManager::cyclePlaybackSpeed,
                        onOpenMediaPreview = { msg ->
                            mediaPreviewMsg = msg
                            navController.navigate("media_preview")
                        },
                        onCancelTransfer = container.p2pTransferManager::cancelTransfer,
                        onBlockUser = {
                            peerProfile?.let { mainViewModel.blockUser(it.uid, it.displayName) }
                        },
                        onReportUser = { reason, details ->
                            peerProfile?.let { mainViewModel.reportUser(it.uid, reason, details) }
                        },
                        onDismissError = convVm::clearError
                    )
                }

                composable("create_group") {
                    CreateGroupScreen(
                        searchResults = userSearchResults,
                        onSearchUsers = mainViewModel::searchUsers,
                        onBack = { navController.popBackStack() },
                        onCreateGroup = { name, desc, members ->
                            mainViewModel.createGroup(name, desc, members) { newGroupId ->
                                navController.navigate("chat/$newGroupId/true/none") {
                                    popUpTo("home")
                                }
                            }
                        },
                        onJoinByInviteCode = { code ->
                            mainViewModel.joinGroupByInvite(code) { joinedId ->
                                navController.navigate("chat/$joinedId/true/none") {
                                    popUpTo("home")
                                }
                            }
                        }
                    )
                }

                composable(
                    route = "group_info/{groupId}",
                    arguments = listOf(navArgument("groupId") { type = NavType.StringType })
                ) { entry ->
                    val groupId = entry.arguments?.getString("groupId").orEmpty()
                    val group by remember(groupId) { mainViewModel.observeGroup(groupId) }
                        .collectAsStateWithLifecycle(initialValue = null)
                    val members by remember(groupId) { mainViewModel.observeGroupMembers(groupId) }
                        .collectAsStateWithLifecycle(initialValue = emptyList())

                    GroupInfoScreen(
                        myUid = uid,
                        group = group,
                        members = members,
                        onBack = { navController.popBackStack() },
                        onOpenMembers = { navController.navigate("group_members/$groupId") },
                        onStartGroupAudioCall = {
                            val grp = group ?: return@GroupInfoScreen
                            val target = grp.memberUids.firstOrNull { it != uid } ?: return@GroupInfoScreen
                            launchCallWithPermission(target, grp.name, CallType.GROUP_AUDIO, grp.id, grp.memberUids)
                        },
                        onStartGroupVideoCall = {
                            val grp = group ?: return@GroupInfoScreen
                            val target = grp.memberUids.firstOrNull { it != uid } ?: return@GroupInfoScreen
                            launchCallWithPermission(target, grp.name, CallType.GROUP_VIDEO, grp.id, grp.memberUids)
                        },
                        onUpdateSettings = { name, desc, adminMsg, adminEdit, allowInvites ->
                            mainViewModel.updateGroupSettings(groupId, name, desc, adminMsg, adminEdit, allowInvites)
                        },
                        onLeaveGroup = {
                            val grp = group ?: return@GroupInfoScreen
                            mainViewModel.leaveGroup(grp) {
                                navController.popBackStack("home", inclusive = false)
                            }
                        },
                        onDeleteGroup = {
                            mainViewModel.deleteGroup(groupId) {
                                navController.popBackStack("home", inclusive = false)
                            }
                        }
                    )
                }

                composable(
                    route = "group_members/{groupId}",
                    arguments = listOf(navArgument("groupId") { type = NavType.StringType })
                ) { entry ->
                    val groupId = entry.arguments?.getString("groupId").orEmpty()
                    val group by remember(groupId) { mainViewModel.observeGroup(groupId) }
                        .collectAsStateWithLifecycle(initialValue = null)
                    val members by remember(groupId) { mainViewModel.observeGroupMembers(groupId) }
                        .collectAsStateWithLifecycle(initialValue = emptyList())

                    GroupMembersScreen(
                        myUid = uid,
                        group = group,
                        members = members,
                        searchResults = userSearchResults,
                        onSearchUsers = mainViewModel::searchUsers,
                        onAddMember = { user -> group?.let { mainViewModel.addGroupMember(it, user) } },
                        onToggleAdmin = { targetUid, makeAdmin ->
                            group?.let { mainViewModel.toggleGroupAdmin(it, targetUid, makeAdmin) }
                        },
                        onRemoveMember = { targetUid ->
                            group?.let { mainViewModel.removeGroupMember(it, targetUid) }
                        },
                        onBack = { navController.popBackStack() }
                    )
                }

                composable(
                    route = "user_profile/{peerUid}",
                    arguments = listOf(navArgument("peerUid") { type = NavType.StringType })
                ) { entry ->
                    val peerUid = entry.arguments?.getString("peerUid").orEmpty()
                    val peerProfile by remember(peerUid) { mainViewModel.observePeerProfile(peerUid) }
                        .collectAsStateWithLifecycle(initialValue = null)
                    val isBlocked = blockedUsers.any { it.blockedUid == peerUid }

                    UserProfileScreen(
                        profile = peerProfile,
                        isBlocked = isBlocked,
                        onBack = { navController.popBackStack() },
                        onMessageClick = {
                            val peer = peerProfile ?: return@UserProfileScreen
                            scope.launch {
                                mainViewModel.openPrivateChatWith(peer).getOrNull()?.let { chatId ->
                                    navController.navigate("chat/$chatId/false/${peer.uid}")
                                }
                            }
                        },
                        onAudioCall = {
                            val peer = peerProfile ?: return@UserProfileScreen
                            launchCallWithPermission(peer.uid, peer.displayName, CallType.AUDIO)
                        },
                        onVideoCall = {
                            val peer = peerProfile ?: return@UserProfileScreen
                            launchCallWithPermission(peer.uid, peer.displayName, CallType.VIDEO)
                        },
                        onToggleBlock = {
                            val name = peerProfile?.displayName ?: "User"
                            if (isBlocked) mainViewModel.unblockUser(peerUid)
                            else mainViewModel.blockUser(peerUid, name)
                        },
                        onReport = { reason, details ->
                            mainViewModel.reportUser(peerUid, reason, details)
                        }
                    )
                }

                composable("edit_profile") {
                    val p = myProfile
                    ProfileSetupScreen(
                        initialDisplayName = p?.displayName.orEmpty(),
                        initialUsername = p?.username.orEmpty(),
                        initialAbout = p?.about.orEmpty(),
                        initialPhotoThumb = p?.photoThumb.orEmpty(),
                        authState = authUiState,
                        isEditingExisting = true,
                        onBack = { navController.popBackStack() },
                        onSave = { name, handle, about, thumb ->
                            authViewModel.saveInitialProfile(name, handle, about, thumb)
                            navController.popBackStack()
                        }
                    )
                }

                composable("create_status") {
                    CreateStatusScreen(
                        onBack = { navController.popBackStack() },
                        onPostTextStatus = mainViewModel::postTextStatus,
                        onPostMediaStatus = mainViewModel::postMediaStatus
                    )
                }

                composable(
                    route = "status_viewer/{statusId}",
                    arguments = listOf(navArgument("statusId") { type = NavType.StringType })
                ) { entry ->
                    val statusId = entry.arguments?.getString("statusId").orEmpty()
                    val status = (statusesState as? UiState.Success)?.data?.firstOrNull { it.id == statusId }
                    StatusViewerScreen(
                        myUid = uid,
                        status = status,
                        onViewed = mainViewModel::markStatusViewed,
                        onDelete = mainViewModel::deleteStatus,
                        onBack = { navController.popBackStack() }
                    )
                }

                composable("media_preview") {
                    val msg = mediaPreviewMsg
                    val transferUi = msg?.transferId?.let { activeTransfers[it] }
                    val pendingOffer = msg?.transferId?.let { tid ->
                        incomingTransfers.firstOrNull { it.id == tid }
                    }
                    MediaPreviewScreen(
                        message = msg,
                        transferUi = transferUi,
                        matchingPendingOffer = pendingOffer,
                        onBack = { navController.popBackStack() },
                        onAcceptTransfer = mainViewModel::acceptIncomingTransfer
                    )
                }

                composable("privacy_settings") {
                    PrivacySettingsScreen(
                        privateInfo = myPrivateInfo,
                        onBack = { navController.popBackStack() },
                        onSave = mainViewModel::updatePrivacy
                    )
                }

                composable("notification_settings") {
                    NotificationSettingsScreen(
                        preferences = preferences,
                        onBack = { navController.popBackStack() },
                        onUpdate = mainViewModel::updateNotifications
                    )
                }

                composable("backup_settings") {
                    GoogleDriveBackupScreen(
                        preferences = preferences,
                        backupProgress = backupProgress,
                        onBack = { navController.popBackStack() },
                        onUpdateSettings = mainViewModel::updateBackupSettings,
                        onRequestDriveAuth = mainViewModel::requestDriveAuth,
                        onExtractDriveToken = mainViewModel::extractDriveToken,
                        onRunBackup = mainViewModel::runManualBackup,
                        onRestoreBackup = mainViewModel::restoreBackup
                    )
                }

                composable("storage_settings") {
                    StorageSettingsScreen(
                        cachedMedia = cachedMedia,
                        onBack = { navController.popBackStack() },
                        onClearCache = mainViewModel::clearLocalCache
                    )
                }

                composable("blocked_users") {
                    BlockedUsersScreen(
                        blockedUsers = blockedUsers,
                        onBack = { navController.popBackStack() },
                        onUnblock = mainViewModel::unblockUser
                    )
                }

                composable("about_hello") {
                    AboutHelloScreen(onBack = { navController.popBackStack() })
                }

                composable("link_phone") {
                    PhoneLoginScreen(
                        title = "Link Phone Number",
                        authState = authUiState,
                        onBack = { navController.popBackStack() },
                        onSendOtp = { dial, phone ->
                            authViewModel.sendPhoneOtp(activity, dial, phone, isResend = false, linkToExisting = true)
                        }
                    )
                }

                composable("link_otp") {
                    OtpVerificationScreen(
                        authState = authUiState,
                        onBack = { navController.popBackStack() },
                        onVerifyOtp = { code -> authViewModel.verifyOtpCode(activity, code) },
                        onResendOtp = {
                            authViewModel.sendPhoneOtp(
                                activity = activity,
                                countryCode = "",
                                rawPhone = authUiState.pendingPhoneNumber,
                                isResend = true,
                                linkToExisting = true
                            )
                        }
                    )
                }
            }
        }

        // Fullscreen WebRTC Call Overlay or Incoming Ringing Overlay
        val currentCall = activeCall
        if (currentCall != null) {
            ActiveCallScreen(
                callState = currentCall,
                eglBase = mainViewModel.webRtcCallManager.eglBase,
                isInPictureInPicture = isInPictureInPicture,
                onToggleMute = mainViewModel.webRtcCallManager::toggleMute,
                onToggleSpeaker = mainViewModel.webRtcCallManager::toggleSpeaker,
                onToggleCamera = mainViewModel.webRtcCallManager::toggleCamera,
                onSwitchCamera = mainViewModel.webRtcCallManager::switchCamera,
                onEnterPip = onRequestPip,
                onEndCall = mainViewModel.webRtcCallManager::endCall
            )
        } else if (incomingCalls.isNotEmpty()) {
            val session = incomingCalls.first()
            IncomingCallScreen(
                session = session,
                onAccept = { mainViewModel.acceptIncomingCall(session) },
                onReject = { mainViewModel.rejectIncomingCall(session) }
            )
        }
    }
}
