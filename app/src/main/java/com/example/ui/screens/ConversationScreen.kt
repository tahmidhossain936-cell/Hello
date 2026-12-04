package com.example.ui.screens

import android.Manifest
import android.content.pm.PackageManager
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.gestures.detectDragGesturesAfterLongPress
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.Send
import androidx.compose.material.icons.filled.AttachFile
import androidx.compose.material.icons.filled.Block
import androidx.compose.material.icons.filled.Call
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Description
import androidx.compose.material.icons.filled.Done
import androidx.compose.material.icons.filled.DoneAll
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.Forward
import androidx.compose.material.icons.filled.Image
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.Mic
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Report
import androidx.compose.material.icons.filled.Reply
import androidx.compose.material.icons.filled.Schedule
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Videocam
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import com.example.core.firestore.UiState
import com.example.data.model.ChatListItem
import com.example.data.model.DecryptedMessage
import com.example.data.model.DeliveryStatus
import com.example.data.model.Group
import com.example.data.model.MessageType
import com.example.data.model.TransferStatus
import com.example.data.model.UserProfile
import com.example.media.VoicePlaybackState
import com.example.media.VoiceRecorderState
import com.example.ui.components.EmptyStateView
import com.example.ui.components.UserAvatar
import com.example.ui.components.formatDuration
import com.example.ui.components.formatFileSize
import com.example.ui.components.formatTimeShort
import com.example.ui.theme.HelloIncomingBubbleDark
import com.example.ui.theme.HelloIncomingBubbleLight
import com.example.ui.theme.HelloOutgoingBubbleDark
import com.example.ui.theme.HelloOutgoingBubbleLight
import com.example.ui.theme.HelloReadBlue
import com.example.webrtc.ActiveTransferUi
import java.io.File

@OptIn(ExperimentalMaterial3Api::class, ExperimentalFoundationApi::class)
@Composable
fun ConversationScreen(
    myUid: String,
    isGroup: Boolean,
    peerProfile: UserProfile?,
    groupInfo: Group?,
    typingUsers: List<String>,
    messagesState: UiState<List<DecryptedMessage>>,
    activeTransfers: Map<String, ActiveTransferUi>,
    voiceRecorderState: VoiceRecorderState,
    voicePlaybackState: VoicePlaybackState,
    availableForwardTargets: List<ChatListItem>,
    actionError: String?,
    onBack: () -> Unit,
    onOpenHeaderInfo: () -> Unit,
    onStartAudioCall: () -> Unit,
    onStartVideoCall: () -> Unit,
    onSendText: (text: String, replyTo: DecryptedMessage?) -> Unit,
    onEditMessage: (messageId: String, newText: String) -> Unit,
    onDeleteMessage: (messageId: String) -> Unit,
    onForwardMessage: (target: ChatListItem, msg: DecryptedMessage) -> Unit,
    onReactMessage: (DecryptedMessage, String) -> Unit,
    onTypingChanged: (Boolean) -> Unit,
    onLoadOlder: () -> Unit,
    onSendUriAttachment: (Uri, String, MessageType) -> Unit,
    onStartVoiceRecord: () -> Unit,
    onLockVoiceRecord: () -> Unit,
    onStopVoiceRecord: () -> Unit,
    onCancelVoiceRecord: () -> Unit,
    onSendVoiceNote: (File, Long) -> Unit,
    onClearVoicePreview: () -> Unit,
    onTogglePlayVoice: (String, File) -> Unit,
    onCycleVoiceSpeed: () -> Unit,
    onOpenMediaPreview: (DecryptedMessage) -> Unit,
    onCancelTransfer: (String) -> Unit,
    onBlockUser: () -> Unit,
    onReportUser: (reason: String, details: String) -> Unit,
    onDismissError: () -> Unit
) {
    val context = LocalContext.current
    var inputText by remember { mutableStateOf("") }
    var searchOpen by remember { mutableStateOf(false) }
    var searchQuery by remember { mutableStateOf("") }
    var replyTarget by remember { mutableStateOf<DecryptedMessage?>(null) }
    var editingTarget by remember { mutableStateOf<DecryptedMessage?>(null) }
    var forwardTarget by remember { mutableStateOf<DecryptedMessage?>(null) }
    var showAttachSheet by remember { mutableStateOf(false) }
    var showReportDialog by remember { mutableStateOf(false) }
    var menuExpanded by remember { mutableStateOf(false) }

    val listState = rememberLazyListState()

    val photoVideoPicker = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.PickVisualMedia()
    ) { uri ->
        if (uri != null) {
            val mime = context.contentResolver.getType(uri).orEmpty()
            val isVid = mime.startsWith("video")
            onSendUriAttachment(
                uri,
                if (isVid) "VIDEO" else "PHOTO",
                if (isVid) MessageType.VIDEO else MessageType.IMAGE
            )
        }
    }

    val filePicker = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument()
    ) { uri ->
        if (uri != null) {
            onSendUriAttachment(uri, "FILE", MessageType.FILE)
        }
    }

    val micPermissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission()
    ) { granted ->
        if (granted) onStartVoiceRecord()
    }

    val title = if (isGroup) groupInfo?.name ?: "Group" else peerProfile?.displayName ?: "Chat"
    val subtitle = when {
        typingUsers.isNotEmpty() -> "typing..."
        isGroup -> "${groupInfo?.memberUids?.size ?: 0} members"
        peerProfile?.online == true -> "Online • E2EE"
        peerProfile?.lastSeen != null -> "Last seen ${formatTimeShort(peerProfile.lastSeen.toDate().time)}"
        else -> "End-to-end encrypted"
    }

    val canSendInGroup = if (!isGroup || groupInfo == null) {
        true
    } else {
        !groupInfo.adminOnlyMessaging || myUid in groupInfo.adminUids
    }

    LaunchedEffect(messagesState) {
        if (messagesState is UiState.Success && messagesState.data.isNotEmpty()) {
            listState.animateScrollToItem(messagesState.data.lastIndex)
        }
    }

    if (showReportDialog) {
        var reason by remember { mutableStateOf("") }
        var details by remember { mutableStateOf("") }
        AlertDialog(
            onDismissRequest = { showReportDialog = false },
            title = { Text("Report User") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(
                        value = reason,
                        onValueChange = { reason = it },
                        label = { Text("Reason (e.g. Spam, Abuse)") },
                        singleLine = true
                    )
                    OutlinedTextField(
                        value = details,
                        onValueChange = { details = it },
                        label = { Text("Details (optional)") },
                        maxLines = 3
                    )
                }
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        onReportUser(reason, details)
                        showReportDialog = false
                    },
                    enabled = reason.trim().length >= 3
                ) { Text("Submit") }
            },
            dismissButton = {
                TextButton(onClick = { showReportDialog = false }) { Text("Cancel") }
            }
        )
    }

    if (forwardTarget != null) {
        AlertDialog(
            onDismissRequest = { forwardTarget = null },
            title = { Text("Forward message to") },
            text = {
                if (availableForwardTargets.isEmpty()) {
                    Text("No other conversations available.")
                } else {
                    LazyColumn(modifier = Modifier.height(260.dp)) {
                        items(availableForwardTargets) { chat ->
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clickable {
                                        onForwardMessage(chat, forwardTarget!!)
                                        forwardTarget = null
                                    }
                                    .padding(vertical = 10.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                UserAvatar(name = chat.title, photoThumbBase64 = chat.photoThumb, size = 36.dp, isGroup = chat.isGroup)
                                Spacer(modifier = Modifier.width(12.dp))
                                Text(chat.title, style = MaterialTheme.typography.bodyLarge)
                            }
                        }
                    }
                }
            },
            confirmButton = { TextButton(onClick = { forwardTarget = null }) { Text("Cancel") } }
        )
    }

    if (showAttachSheet) {
        ModalBottomSheet(onDismissRequest = { showAttachSheet = false }) {
            Column(modifier = Modifier.padding(20.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Text("Direct P2P Transfer (No Cloud Storage)", style = MaterialTheme.typography.titleMedium)
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceEvenly
                ) {
                    Column(
                        horizontalAlignment = Alignment.CenterHorizontally,
                        modifier = Modifier
                            .clip(RoundedCornerShape(12.dp))
                            .clickable {
                                showAttachSheet = false
                                photoVideoPicker.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly))
                            }
                            .padding(12.dp)
                    ) {
                        Icon(Icons.Filled.Image, contentDescription = "Photo", tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(32.dp))
                        Spacer(modifier = Modifier.height(4.dp))
                        Text("Photo", style = MaterialTheme.typography.labelMedium)
                    }
                    Column(
                        horizontalAlignment = Alignment.CenterHorizontally,
                        modifier = Modifier
                            .clip(RoundedCornerShape(12.dp))
                            .clickable {
                                showAttachSheet = false
                                photoVideoPicker.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.VideoOnly))
                            }
                            .padding(12.dp)
                    ) {
                        Icon(Icons.Filled.Videocam, contentDescription = "Video", tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(32.dp))
                        Spacer(modifier = Modifier.height(4.dp))
                        Text("Video", style = MaterialTheme.typography.labelMedium)
                    }
                    Column(
                        horizontalAlignment = Alignment.CenterHorizontally,
                        modifier = Modifier
                            .clip(RoundedCornerShape(12.dp))
                            .clickable {
                                showAttachSheet = false
                                filePicker.launch(arrayOf("application/pdf", "application/*", "audio/*", "*/*"))
                            }
                            .padding(12.dp)
                    ) {
                        Icon(Icons.Filled.Description, contentDescription = "Document", tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(32.dp))
                        Spacer(modifier = Modifier.height(4.dp))
                        Text("Document", style = MaterialTheme.typography.labelMedium)
                    }
                }
                Spacer(modifier = Modifier.height(16.dp))
            }
        }
    }

    Scaffold(
        contentWindowInsets = WindowInsets.safeDrawing,
        topBar = {
            TopAppBar(
                title = {
                    if (searchOpen) {
                        OutlinedTextField(
                            value = searchQuery,
                            onValueChange = { searchQuery = it },
                            placeholder = { Text("Search messages...") },
                            singleLine = true,
                            modifier = Modifier.fillMaxWidth()
                        )
                    } else {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable(onClick = onOpenHeaderInfo)
                        ) {
                            UserAvatar(
                                name = title,
                                photoThumbBase64 = peerProfile?.photoThumb.orEmpty(),
                                size = 40.dp,
                                showOnlineDot = !isGroup,
                                online = peerProfile?.online ?: false,
                                isGroup = isGroup
                            )
                            Spacer(modifier = Modifier.width(10.dp))
                            Column {
                                Text(title, style = MaterialTheme.typography.titleMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                Text(subtitle, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            }
                        }
                    }
                },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back")
                    }
                },
                actions = {
                    if (searchOpen) {
                        IconButton(onClick = { searchOpen = false; searchQuery = "" }) {
                            Icon(Icons.Filled.Close, contentDescription = "Close search")
                        }
                    } else {
                        IconButton(onClick = onStartVideoCall, modifier = Modifier.testTag("video_call_button")) {
                            Icon(Icons.Filled.Videocam, contentDescription = "Video call")
                        }
                        IconButton(onClick = onStartAudioCall, modifier = Modifier.testTag("audio_call_button")) {
                            Icon(Icons.Filled.Call, contentDescription = "Audio call")
                        }
                        Box {
                            IconButton(onClick = { menuExpanded = true }) {
                                Icon(Icons.Filled.MoreVert, contentDescription = "More options")
                            }
                            DropdownMenu(expanded = menuExpanded, onDismissRequest = { menuExpanded = false }) {
                                DropdownMenuItem(
                                    text = { Text("Search messages") },
                                    leadingIcon = { Icon(Icons.Filled.Search, null) },
                                    onClick = { menuExpanded = false; searchOpen = true }
                                )
                                DropdownMenuItem(
                                    text = { Text(if (isGroup) "Group info" else "View profile") },
                                    leadingIcon = { Icon(Icons.Filled.Info, null) },
                                    onClick = { menuExpanded = false; onOpenHeaderInfo() }
                                )
                                if (!isGroup) {
                                    DropdownMenuItem(
                                        text = { Text("Block user") },
                                        leadingIcon = { Icon(Icons.Filled.Block, null) },
                                        onClick = { menuExpanded = false; onBlockUser() }
                                    )
                                    DropdownMenuItem(
                                        text = { Text("Report user") },
                                        leadingIcon = { Icon(Icons.Filled.Report, null) },
                                        onClick = { menuExpanded = false; showReportDialog = true }
                                    )
                                }
                            }
                        }
                    }
                }
            )
        }
    ) { padding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding)
                .imePadding()
        ) {
            if (!actionError.isNullOrBlank()) {
                Surface(
                    color = MaterialTheme.colorScheme.error.copy(alpha = 0.14f),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(actionError, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall, modifier = Modifier.weight(1f))
                        IconButton(onClick = onDismissError, modifier = Modifier.size(28.dp)) {
                            Icon(Icons.Filled.Close, contentDescription = "Dismiss", modifier = Modifier.size(16.dp))
                        }
                    }
                }
            }

            Box(modifier = Modifier.weight(1f).fillMaxWidth()) {
                when (messagesState) {
                    is UiState.Loading -> {
                        CircularProgressIndicator(modifier = Modifier.align(Alignment.Center))
                    }
                    is UiState.Error -> {
                        EmptyStateView(
                            title = "Could not load messages",
                            subtitle = messagesState.message,
                            modifier = Modifier.align(Alignment.Center)
                        )
                    }
                    is UiState.Success -> {
                        val filtered = remember(messagesState.data, searchQuery) {
                            if (searchQuery.isBlank()) messagesState.data
                            else messagesState.data.filter { it.text.contains(searchQuery, ignoreCase = true) }
                        }

                        if (filtered.isEmpty()) {
                            EmptyStateView(
                                title = "No messages yet",
                                subtitle = if (isGroup) "Say hello to the group!" else "Messages are end-to-end encrypted.",
                                modifier = Modifier.align(Alignment.Center)
                            )
                        } else {
                            LazyColumn(
                                state = listState,
                                modifier = Modifier.fillMaxSize(),
                                contentPadding = PaddingValues(horizontal = 12.dp, vertical = 10.dp),
                                verticalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                if (messagesState.data.size >= 50) {
                                    item(key = "load_older") {
                                        Box(modifier = Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
                                            TextButton(onClick = onLoadOlder) { Text("Load older messages") }
                                        }
                                    }
                                }
                                items(filtered, key = { it.id }) { msg ->
                                    MessageBubbleItem(
                                        msg = msg,
                                        isMine = msg.senderId == myUid,
                                        isGroup = isGroup,
                                        transferUi = msg.transferId?.let { activeTransfers[it] },
                                        playbackState = voicePlaybackState,
                                        onReply = { replyTarget = msg },
                                        onEdit = {
                                            editingTarget = msg
                                            inputText = msg.text
                                        },
                                        onDelete = { onDeleteMessage(msg.id) },
                                        onForward = { forwardTarget = msg },
                                        onReact = { emoji -> onReactMessage(msg, emoji) },
                                        onTogglePlayVoice = { file -> onTogglePlayVoice(msg.id, file) },
                                        onCycleVoiceSpeed = onCycleVoiceSpeed,
                                        onOpenMedia = { onOpenMediaPreview(msg) },
                                        onCancelTransfer = { tid -> onCancelTransfer(tid) }
                                    )
                                }
                            }
                        }
                    }
                }
            }

            // Reply or Edit banner
            if (replyTarget != null || editingTarget != null) {
                Surface(
                    tonalElevation = 2.dp,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 14.dp, vertical = 8.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = if (editingTarget != null) "Editing message" else "Replying to ${replyTarget?.senderName}",
                                style = MaterialTheme.typography.labelMedium,
                                color = MaterialTheme.colorScheme.primary
                            )
                            Text(
                                text = editingTarget?.text ?: replyTarget?.text.orEmpty(),
                                style = MaterialTheme.typography.bodySmall,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                        IconButton(onClick = {
                            replyTarget = null
                            editingTarget = null
                            inputText = ""
                        }) {
                            Icon(Icons.Filled.Close, contentDescription = "Cancel")
                        }
                    }
                }
            }

            // Voice Preview or Active Recording Bar or Composer
            if (!canSendInGroup) {
                Surface(tonalElevation = 2.dp, modifier = Modifier.fillMaxWidth().navigationBarsPadding()) {
                    Text(
                        text = "Only group admins can send messages in this group.",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(16.dp)
                    )
                }
            } else if (voiceRecorderState.isRecording) {
                VoiceRecordingBar(
                    state = voiceRecorderState,
                    onLock = onLockVoiceRecord,
                    onCancel = onCancelVoiceRecord,
                    onStopAndSend = {
                        onStopVoiceRecord()
                    }
                )
            } else if (voiceRecorderState.recordedFile != null) {
                VoicePreviewBar(
                    state = voiceRecorderState,
                    playbackState = voicePlaybackState,
                    onTogglePlay = { onTogglePlayVoice("preview", voiceRecorderState.recordedFile) },
                    onCycleSpeed = onCycleVoiceSpeed,
                    onDiscard = onClearVoicePreview,
                    onSend = {
                        onSendVoiceNote(voiceRecorderState.recordedFile, voiceRecorderState.elapsedMs)
                    }
                )
            } else {
                var dragOffsetX by remember { mutableFloatStateOf(0f) }
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .background(MaterialTheme.colorScheme.surface)
                        .padding(horizontal = 8.dp, vertical = 8.dp)
                        .navigationBarsPadding(),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    IconButton(
                        onClick = { showAttachSheet = true },
                        modifier = Modifier.testTag("attach_button")
                    ) {
                        Icon(Icons.Filled.AttachFile, contentDescription = "Attach P2P media or file")
                    }
                    OutlinedTextField(
                        value = inputText,
                        onValueChange = {
                            inputText = it
                            onTypingChanged(it.isNotBlank())
                        },
                        placeholder = { Text("Message...") },
                        maxLines = 4,
                        shape = RoundedCornerShape(24.dp),
                        modifier = Modifier
                            .weight(1f)
                            .testTag("message_input")
                    )
                    Spacer(modifier = Modifier.width(6.dp))
                    if (inputText.isNotBlank()) {
                        IconButton(
                            onClick = {
                                val text = inputText.trim()
                                val edit = editingTarget
                                if (edit != null) {
                                    onEditMessage(edit.id, text)
                                    editingTarget = null
                                } else {
                                    onSendText(text, replyTarget)
                                    replyTarget = null
                                }
                                inputText = ""
                                onTypingChanged(false)
                            },
                            modifier = Modifier
                                .size(48.dp)
                                .clip(CircleShape)
                                .background(MaterialTheme.colorScheme.primary)
                                .testTag("send_message_button")
                        ) {
                            Icon(
                                Icons.AutoMirrored.Filled.Send,
                                contentDescription = "Send",
                                tint = MaterialTheme.colorScheme.onPrimary
                            )
                        }
                    } else {
                        Box(
                            modifier = Modifier
                                .size(48.dp)
                                .clip(CircleShape)
                                .background(MaterialTheme.colorScheme.primary)
                                .clickable {
                                    val granted = ContextCompat.checkSelfPermission(
                                        context,
                                        Manifest.permission.RECORD_AUDIO
                                    ) == PackageManager.PERMISSION_GRANTED
                                    if (granted) onStartVoiceRecord()
                                    else micPermissionLauncher.launch(Manifest.permission.RECORD_AUDIO)
                                }
                                .pointerInput(Unit) {
                                    detectDragGesturesAfterLongPress(
                                        onDragStart = {
                                            dragOffsetX = 0f
                                            val granted = ContextCompat.checkSelfPermission(
                                                context,
                                                Manifest.permission.RECORD_AUDIO
                                            ) == PackageManager.PERMISSION_GRANTED
                                            if (granted) onStartVoiceRecord()
                                            else micPermissionLauncher.launch(Manifest.permission.RECORD_AUDIO)
                                        },
                                        onDrag = { _, dragAmount ->
                                            dragOffsetX += dragAmount.x
                                            if (dragOffsetX < -120f) onCancelVoiceRecord()
                                        },
                                        onDragEnd = { onStopVoiceRecord() }
                                    )
                                }
                                .testTag("record_voice_button"),
                            contentAlignment = Alignment.Center
                        ) {
                            Icon(
                                Icons.Filled.Mic,
                                contentDescription = "Record voice message",
                                tint = MaterialTheme.colorScheme.onPrimary
                            )
                        }
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun MessageBubbleItem(
    msg: DecryptedMessage,
    isMine: Boolean,
    isGroup: Boolean,
    transferUi: ActiveTransferUi?,
    playbackState: VoicePlaybackState,
    onReply: () -> Unit,
    onEdit: () -> Unit,
    onDelete: () -> Unit,
    onForward: () -> Unit,
    onReact: (String) -> Unit,
    onTogglePlayVoice: (File) -> Unit,
    onCycleVoiceSpeed: () -> Unit,
    onOpenMedia: () -> Unit,
    onCancelTransfer: (String) -> Unit
) {
    val isDark = isSystemInDarkTheme()
    val bubbleColor = if (isMine) {
        if (isDark) HelloOutgoingBubbleDark else HelloOutgoingBubbleLight
    } else {
        if (isDark) HelloIncomingBubbleDark else HelloIncomingBubbleLight
    }
    var menuOpen by remember { mutableStateOf(false) }

    Column(
        modifier = Modifier.fillMaxWidth(),
        horizontalAlignment = if (isMine) Alignment.End else Alignment.Start
    ) {
        Box {
            Card(
                colors = CardDefaults.cardColors(containerColor = bubbleColor),
                shape = RoundedCornerShape(
                    topStart = 18.dp,
                    topEnd = 18.dp,
                    bottomStart = if (isMine) 18.dp else 4.dp,
                    bottomEnd = if (isMine) 4.dp else 18.dp
                ),
                modifier = Modifier
                    .widthIn(max = 310.dp)
                    .combinedClickable(
                        onClick = {
                            if (msg.messageType != MessageType.TEXT && msg.messageType != MessageType.VOICE) {
                                onOpenMedia()
                            }
                        },
                        onLongClick = { if (!msg.deleted) menuOpen = true }
                    )
            ) {
                Column(modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp)) {
                    if (isGroup && !isMine) {
                        Text(
                            text = msg.senderName,
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.primary
                        )
                    }
                    if (msg.forwarded) {
                        Text(
                            text = "Forwarded",
                            style = MaterialTheme.typography.labelSmall,
                            fontStyle = FontStyle.Italic,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    if (!msg.replyToPreview.isNullOrBlank()) {
                        Surface(
                            color = MaterialTheme.colorScheme.surface.copy(alpha = 0.6f),
                            shape = RoundedCornerShape(8.dp),
                            modifier = Modifier.fillMaxWidth().padding(bottom = 4.dp)
                        ) {
                            Text(
                                text = msg.replyToPreview,
                                style = MaterialTheme.typography.bodySmall,
                                maxLines = 2,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.padding(6.dp)
                            )
                        }
                    }

                    if (msg.deleted) {
                        Text(
                            text = "This message was deleted",
                            style = MaterialTheme.typography.bodyMedium,
                            fontStyle = FontStyle.Italic,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    } else if (msg.messageType == MessageType.VOICE) {
                        val localFile = msg.localFilePath?.let { File(it) }?.takeIf { it.exists() }
                        val isPlaying = playbackState.playingId == msg.id && playbackState.isPlaying
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            IconButton(
                                onClick = { if (localFile != null) onTogglePlayVoice(localFile) },
                                enabled = localFile != null,
                                modifier = Modifier.size(36.dp)
                            ) {
                                Icon(
                                    if (isPlaying) Icons.Filled.Pause else Icons.Filled.PlayArrow,
                                    contentDescription = "Play voice message"
                                )
                            }
                            Column(modifier = Modifier.weight(1f)) {
                                LinearProgressIndicator(
                                    progress = { if (playbackState.playingId == msg.id) playbackState.progress else 0f },
                                    modifier = Modifier.fillMaxWidth()
                                )
                                Text(
                                    text = formatDuration((msg.durationMs ?: 0L) / 1000L),
                                    style = MaterialTheme.typography.labelSmall
                                )
                            }
                            TextButton(onClick = onCycleVoiceSpeed) {
                                Text("${playbackState.speed}x")
                            }
                        }
                    } else if (msg.messageType != MessageType.TEXT) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Icon(
                                imageVector = when (msg.messageType) {
                                    MessageType.IMAGE -> Icons.Filled.Image
                                    MessageType.VIDEO -> Icons.Filled.Videocam
                                    else -> Icons.Filled.Description
                                },
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.primary
                            )
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = msg.fileName ?: msg.text,
                                    style = MaterialTheme.typography.bodyMedium,
                                    fontWeight = FontWeight.Medium,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                                Text(
                                    text = "${formatFileSize(msg.fileSize ?: 0L)} • P2P",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                        }
                        if (transferUi != null && transferUi.status in listOf(TransferStatus.OFFERED, TransferStatus.ACCEPTED, TransferStatus.TRANSFERRING)) {
                            Spacer(modifier = Modifier.height(6.dp))
                            LinearProgressIndicator(progress = { transferUi.progress }, modifier = Modifier.fillMaxWidth())
                            TextButton(onClick = { onCancelTransfer(transferUi.transferId) }) { Text("Cancel") }
                        } else if (transferUi?.error != null) {
                            Text(transferUi.error, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.labelSmall)
                        }
                    } else {
                        Text(text = msg.text, style = MaterialTheme.typography.bodyLarge)
                    }

                    Spacer(modifier = Modifier.height(2.dp))
                    Row(
                        modifier = Modifier.align(Alignment.End),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        if (!isGroup && !msg.deleted) {
                            Icon(
                                Icons.Filled.Lock,
                                contentDescription = "End-to-end encrypted",
                                modifier = Modifier.size(11.dp),
                                tint = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                        if (msg.edited && !msg.deleted) {
                            Text(
                                text = "edited",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                        Text(
                            text = formatTimeShort(msg.createdAtMillis),
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        if (isMine) {
                            val icon = when (msg.status) {
                                DeliveryStatus.SENDING -> Icons.Filled.Schedule
                                DeliveryStatus.SENT -> Icons.Filled.Done
                                DeliveryStatus.DELIVERED, DeliveryStatus.READ -> Icons.Filled.DoneAll
                                DeliveryStatus.FAILED -> Icons.Filled.Close
                            }
                            Icon(
                                imageVector = icon,
                                contentDescription = msg.status.name,
                                modifier = Modifier.size(14.dp),
                                tint = if (msg.status == DeliveryStatus.READ) HelloReadBlue
                                else MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                }
            }

            DropdownMenu(expanded = menuOpen, onDismissRequest = { menuOpen = false }) {
                Row(modifier = Modifier.padding(horizontal = 8.dp)) {
                    listOf("👍", "❤️", "😂", "😮", "🙏").forEach { emoji ->
                        Text(
                            text = emoji,
                            modifier = Modifier
                                .clickable { menuOpen = false; onReact(emoji) }
                                .padding(8.dp)
                        )
                    }
                }
                DropdownMenuItem(
                    text = { Text("Reply") },
                    leadingIcon = { Icon(Icons.Filled.Reply, null) },
                    onClick = { menuOpen = false; onReply() }
                )
                DropdownMenuItem(
                    text = { Text("Forward") },
                    leadingIcon = { Icon(Icons.Filled.Forward, null) },
                    onClick = { menuOpen = false; onForward() }
                )
                if (isMine && msg.messageType == MessageType.TEXT) {
                    DropdownMenuItem(
                        text = { Text("Edit") },
                        leadingIcon = { Icon(Icons.Filled.Edit, null) },
                        onClick = { menuOpen = false; onEdit() }
                    )
                }
                if (isMine) {
                    DropdownMenuItem(
                        text = { Text("Delete") },
                        leadingIcon = { Icon(Icons.Filled.Delete, null) },
                        onClick = { menuOpen = false; onDelete() }
                    )
                }
            }
        }

        if (msg.reactions.isNotEmpty()) {
            Surface(
                shape = RoundedCornerShape(12.dp),
                tonalElevation = 2.dp,
                modifier = Modifier.padding(top = 2.dp)
            ) {
                Text(
                    text = msg.reactions.values.groupingBy { it }.eachCount()
                        .entries.joinToString(" ") { "${it.key} ${it.value}" },
                    style = MaterialTheme.typography.labelSmall,
                    modifier = Modifier.padding(horizontal = 8.dp, vertical = 2.dp)
                )
            }
        }
    }
}

@Composable
private fun VoiceRecordingBar(
    state: VoiceRecorderState,
    onLock: () -> Unit,
    onCancel: () -> Unit,
    onStopAndSend: () -> Unit
) {
    Surface(
        tonalElevation = 4.dp,
        modifier = Modifier.fillMaxWidth().navigationBarsPadding()
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            IconButton(onClick = onCancel) {
                Icon(Icons.Filled.Delete, contentDescription = "Cancel recording", tint = MaterialTheme.colorScheme.error)
            }
            Text(
                text = formatDuration(state.elapsedMs / 1000L),
                style = MaterialTheme.typography.titleSmall,
                color = MaterialTheme.colorScheme.error
            )
            Row(
                modifier = Modifier.weight(1f).height(28.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(2.dp)
            ) {
                state.amplitudes.takeLast(24).forEach { amp ->
                    Box(
                        modifier = Modifier
                            .weight(1f)
                            .height((amp * 24f).dp.coerceAtLeast(4.dp))
                            .clip(RoundedCornerShape(2.dp))
                            .background(MaterialTheme.colorScheme.primary)
                    )
                }
            }
            if (!state.isLocked) {
                IconButton(onClick = onLock) {
                    Icon(Icons.Filled.Lock, contentDescription = "Lock recording")
                }
            }
            IconButton(
                onClick = onStopAndSend,
                modifier = Modifier
                    .size(44.dp)
                    .clip(CircleShape)
                    .background(MaterialTheme.colorScheme.primary)
            ) {
                Icon(Icons.Filled.Done, contentDescription = "Finish recording", tint = MaterialTheme.colorScheme.onPrimary)
            }
        }
    }
}

@Composable
private fun VoicePreviewBar(
    state: VoiceRecorderState,
    playbackState: VoicePlaybackState,
    onTogglePlay: () -> Unit,
    onCycleSpeed: () -> Unit,
    onDiscard: () -> Unit,
    onSend: () -> Unit
) {
    Surface(
        tonalElevation = 4.dp,
        modifier = Modifier.fillMaxWidth().navigationBarsPadding()
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            IconButton(onClick = onDiscard) {
                Icon(Icons.Filled.Delete, contentDescription = "Discard voice note", tint = MaterialTheme.colorScheme.error)
            }
            IconButton(onClick = onTogglePlay) {
                Icon(
                    if (playbackState.playingId == "preview" && playbackState.isPlaying) Icons.Filled.Pause else Icons.Filled.PlayArrow,
                    contentDescription = "Preview voice note"
                )
            }
            LinearProgressIndicator(
                progress = { if (playbackState.playingId == "preview") playbackState.progress else 0f },
                modifier = Modifier.weight(1f)
            )
            TextButton(onClick = onCycleSpeed) { Text("${playbackState.speed}x") }
            IconButton(
                onClick = onSend,
                modifier = Modifier
                    .size(44.dp)
                    .clip(CircleShape)
                    .background(MaterialTheme.colorScheme.primary)
            ) {
                Icon(Icons.AutoMirrored.Filled.Send, contentDescription = "Send voice message", tint = MaterialTheme.colorScheme.onPrimary)
            }
        }
    }
}
