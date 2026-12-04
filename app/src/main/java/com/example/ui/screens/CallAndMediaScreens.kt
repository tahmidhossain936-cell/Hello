package com.example.ui.screens

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.widget.MediaController
import android.widget.VideoView
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectDragGestures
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
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.CallMade
import androidx.compose.material.icons.automirrored.filled.CallReceived
import androidx.compose.material.icons.filled.Call
import androidx.compose.material.icons.filled.CallEnd
import androidx.compose.material.icons.filled.CallMissed
import androidx.compose.material.icons.filled.Cameraswitch
import androidx.compose.material.icons.filled.Description
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.Mic
import androidx.compose.material.icons.filled.MicOff
import androidx.compose.material.icons.filled.OpenInNew
import androidx.compose.material.icons.filled.PictureInPictureAlt
import androidx.compose.material.icons.filled.Videocam
import androidx.compose.material.icons.filled.VideocamOff
import androidx.compose.material.icons.filled.VolumeDown
import androidx.compose.material.icons.filled.VolumeUp
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.scale
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.content.ContextCompat
import androidx.core.content.FileProvider
import coil.compose.AsyncImage
import com.example.core.firestore.UiState
import com.example.data.model.CallHistoryEntry
import com.example.data.model.CallSession
import com.example.data.model.CallState
import com.example.data.model.CallType
import com.example.data.model.DecryptedMessage
import com.example.data.model.MessageType
import com.example.data.model.P2PTransfer
import com.example.data.model.TransferStatus
import com.example.ui.components.EmptyStateView
import com.example.ui.components.UserAvatar
import com.example.ui.components.formatDuration
import com.example.ui.components.formatFileSize
import com.example.ui.components.formatTimeShort
import com.example.ui.theme.HelloCoral
import com.example.ui.theme.HelloDarkBackground
import com.example.ui.theme.HelloEmeraldDark
import com.example.ui.theme.HelloMint
import com.example.webrtc.ActiveCallUiState
import com.example.webrtc.ActiveTransferUi
import org.webrtc.EglBase
import org.webrtc.RendererCommon
import org.webrtc.SurfaceViewRenderer
import org.webrtc.VideoTrack
import java.io.File
import kotlin.math.roundToInt

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun CallsTabContent(
    modifier: Modifier = Modifier,
    callHistoryState: UiState<List<CallHistoryEntry>>,
    onCallAgain: (peerUid: String, peerName: String, callType: CallType) -> Unit
) {
    Column(modifier = modifier.fillMaxSize()) {
        TopAppBar(
            title = {
                Text(
                    text = "Calls",
                    style = MaterialTheme.typography.headlineMedium,
                    fontWeight = FontWeight.Bold
                )
            }
        )

        when (callHistoryState) {
            is UiState.Loading -> {
                Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    CircularProgressIndicator()
                }
            }
            is UiState.Error -> {
                EmptyStateView(
                    title = "Unable to load call history",
                    subtitle = callHistoryState.message
                )
            }
            is UiState.Success -> {
                if (callHistoryState.data.isEmpty()) {
                    EmptyStateView(
                        title = "No calls yet",
                        subtitle = "Start a peer-to-peer WebRTC audio or video call from any conversation.",
                        modifier = Modifier.fillMaxSize()
                    )
                } else {
                    LazyColumn(
                        modifier = Modifier.fillMaxSize(),
                        contentPadding = PaddingValues(16.dp),
                        verticalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        items(callHistoryState.data, key = { it.id }) { entry ->
                            val type = CallType.safeValueOf(entry.callType)
                            val isVideo = type == CallType.VIDEO || type == CallType.GROUP_VIDEO
                            val missed = entry.state == CallState.MISSED.name || entry.state == CallState.REJECTED.name
                            val incoming = entry.direction == "INCOMING"

                            Card(
                                shape = RoundedCornerShape(16.dp),
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .testTag("call_history_item_${entry.id}")
                            ) {
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(14.dp),
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    UserAvatar(name = entry.peerName, size = 46.dp)
                                    Spacer(modifier = Modifier.width(12.dp))
                                    Column(modifier = Modifier.weight(1f)) {
                                        Text(
                                            text = entry.peerName,
                                            style = MaterialTheme.typography.titleMedium,
                                            color = if (missed) HelloCoral else MaterialTheme.colorScheme.onSurface
                                        )
                                        Row(
                                            verticalAlignment = Alignment.CenterVertically,
                                            horizontalArrangement = Arrangement.spacedBy(6.dp)
                                        ) {
                                            Icon(
                                                imageVector = when {
                                                    missed -> Icons.Filled.CallMissed
                                                    incoming -> Icons.AutoMirrored.Filled.CallReceived
                                                    else -> Icons.AutoMirrored.Filled.CallMade
                                                },
                                                contentDescription = entry.direction,
                                                tint = if (missed) HelloCoral else HelloMint,
                                                modifier = Modifier.size(16.dp)
                                            )
                                            Text(
                                                text = buildString {
                                                    append(if (incoming) "Incoming" else "Outgoing")
                                                    if (entry.durationSeconds > 0L) {
                                                        append(" • ${formatDuration(entry.durationSeconds)}")
                                                    } else if (missed) {
                                                        append(" • ${entry.state.lowercase()}")
                                                    }
                                                    val ts = entry.createdAt?.toDate()?.time ?: 0L
                                                    if (ts > 0L) append(" • ${formatTimeShort(ts)}")
                                                },
                                                style = MaterialTheme.typography.bodySmall,
                                                color = MaterialTheme.colorScheme.onSurfaceVariant
                                            )
                                        }
                                    }
                                    IconButton(
                                        onClick = { onCallAgain(entry.peerUid, entry.peerName, type) },
                                        modifier = Modifier.testTag("callback_button_${entry.id}")
                                    ) {
                                        Icon(
                                            imageVector = if (isVideo) Icons.Filled.Videocam else Icons.Filled.Call,
                                            contentDescription = "Call back",
                                            tint = MaterialTheme.colorScheme.primary
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
fun IncomingCallScreen(
    session: CallSession,
    onAccept: () -> Unit,
    onReject: () -> Unit
) {
    val context = LocalContext.current
    val callType = CallType.safeValueOf(session.callType)
    val isVideo = callType == CallType.VIDEO || callType == CallType.GROUP_VIDEO

    val permLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestMultiplePermissions()
    ) { results ->
        val audioOk = results[Manifest.permission.RECORD_AUDIO] == true
        val videoOk = !isVideo || results[Manifest.permission.CAMERA] == true
        if (audioOk && videoOk) {
            onAccept()
        }
    }

    val pulse = rememberInfiniteTransition(label = "ringPulse")
    val scale by pulse.animateFloat(
        initialValue = 0.94f,
        targetValue = 1.08f,
        animationSpec = infiniteRepeatable(tween(900), RepeatMode.Reverse),
        label = "ringScale"
    )

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(HelloEmeraldDark)
            .windowInsetsPadding(WindowInsets.safeDrawing)
            .padding(28.dp)
    ) {
        Column(
            modifier = Modifier.align(Alignment.Center),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(16.dp)
        ) {
            Text(
                text = if (isVideo) "Incoming Hello Video Call" else "Incoming Hello Audio Call",
                style = MaterialTheme.typography.labelLarge,
                color = Color.White.copy(alpha = 0.85f)
            )
            Box(modifier = Modifier.scale(scale)) {
                UserAvatar(name = session.callerName, size = 112.dp)
            }
            Text(
                text = session.callerName,
                style = MaterialTheme.typography.headlineMedium,
                color = Color.White,
                fontWeight = FontWeight.Bold
            )
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                Icon(Icons.Filled.Lock, contentDescription = null, tint = Color.White.copy(alpha = 0.8f), modifier = Modifier.size(16.dp))
                Text("End-to-end encrypted WebRTC", style = MaterialTheme.typography.bodySmall, color = Color.White.copy(alpha = 0.8f))
            }
        }

        Row(
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .fillMaxWidth()
                .padding(bottom = 28.dp),
            horizontalArrangement = Arrangement.SpaceEvenly
        ) {
            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                IconButton(
                    onClick = onReject,
                    modifier = Modifier
                        .size(68.dp)
                        .clip(CircleShape)
                        .background(HelloCoral)
                        .testTag("reject_call_button")
                ) {
                    Icon(Icons.Filled.CallEnd, contentDescription = "Decline call", tint = Color.White, modifier = Modifier.size(30.dp))
                }
                Spacer(modifier = Modifier.height(8.dp))
                Text("Decline", color = Color.White, style = MaterialTheme.typography.labelMedium)
            }

            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                IconButton(
                    onClick = {
                        val needed = buildList {
                            if (ContextCompat.checkSelfPermission(context, Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED) {
                                add(Manifest.permission.RECORD_AUDIO)
                            }
                            if (isVideo && ContextCompat.checkSelfPermission(context, Manifest.permission.CAMERA) != PackageManager.PERMISSION_GRANTED) {
                                add(Manifest.permission.CAMERA)
                            }
                        }
                        if (needed.isEmpty()) onAccept()
                        else permLauncher.launch(needed.toTypedArray())
                    },
                    modifier = Modifier
                        .size(68.dp)
                        .clip(CircleShape)
                        .background(HelloMint)
                        .testTag("accept_call_button")
                ) {
                    Icon(
                        if (isVideo) Icons.Filled.Videocam else Icons.Filled.Call,
                        contentDescription = "Accept call",
                        tint = Color.White,
                        modifier = Modifier.size(30.dp)
                    )
                }
                Spacer(modifier = Modifier.height(8.dp))
                Text("Accept", color = Color.White, style = MaterialTheme.typography.labelMedium)
            }
        }
    }
}

@Composable
fun ActiveCallScreen(
    callState: ActiveCallUiState,
    eglBase: EglBase,
    isInPictureInPicture: Boolean,
    onToggleMute: () -> Unit,
    onToggleSpeaker: () -> Unit,
    onToggleCamera: () -> Unit,
    onSwitchCamera: () -> Unit,
    onEnterPip: () -> Unit,
    onEndCall: () -> Unit
) {
    val isVideo = callState.callType == CallType.VIDEO || callState.callType == CallType.GROUP_VIDEO
    var pipOffsetX by remember { mutableFloatStateOf(0f) }
    var pipOffsetY by remember { mutableFloatStateOf(0f) }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(HelloDarkBackground)
    ) {
        // Remote Video Surface (if video call & track available)
        if (isVideo && callState.remoteVideoTrack != null) {
            WebRtcVideoView(
                videoTrack = callState.remoteVideoTrack,
                eglBase = eglBase,
                mirror = false,
                modifier = Modifier.fillMaxSize()
            )
        } else {
            Column(
                modifier = Modifier.align(Alignment.Center),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                UserAvatar(name = callState.peerName, size = if (isInPictureInPicture) 56.dp else 110.dp)
                if (!isInPictureInPicture) {
                    Text(
                        text = callState.peerName,
                        style = MaterialTheme.typography.headlineMedium,
                        color = Color.White,
                        fontWeight = FontWeight.Bold
                    )
                    Text(
                        text = if (callState.durationSeconds > 0L) {
                            "${callState.connectionLabel} • ${formatDuration(callState.durationSeconds)}"
                        } else {
                            callState.connectionLabel
                        },
                        style = MaterialTheme.typography.bodyMedium,
                        color = Color.White.copy(alpha = 0.8f)
                    )
                    if (!callState.errorMessage.isNullOrBlank()) {
                        Text(
                            text = callState.errorMessage,
                            style = MaterialTheme.typography.bodySmall,
                            color = HelloCoral
                        )
                    }
                }
            }
        }

        if (!isInPictureInPicture) {
            // Top bar for call metadata + PiP + Camera switch
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .windowInsetsPadding(WindowInsets.safeDrawing)
                    .padding(horizontal = 16.dp, vertical = 12.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column {
                    Text(callState.peerName, color = Color.White, style = MaterialTheme.typography.titleMedium)
                    Text(
                        text = if (callState.durationSeconds > 0L) {
                            formatDuration(callState.durationSeconds)
                        } else {
                            callState.connectionLabel
                        },
                        color = Color.White.copy(alpha = 0.8f),
                        style = MaterialTheme.typography.bodySmall
                    )
                }
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    if (isVideo) {
                        IconButton(onClick = onSwitchCamera, modifier = Modifier.testTag("switch_camera_button")) {
                            Icon(Icons.Filled.Cameraswitch, contentDescription = "Switch camera", tint = Color.White)
                        }
                    }
                    IconButton(onClick = onEnterPip, modifier = Modifier.testTag("enter_pip_button")) {
                        Icon(Icons.Filled.PictureInPictureAlt, contentDescription = "Picture in picture", tint = Color.White)
                    }
                }
            }

            // Draggable Local Camera Preview
            if (isVideo && callState.cameraEnabled && callState.localVideoTrack != null) {
                Box(
                    modifier = Modifier
                        .align(Alignment.TopEnd)
                        .padding(top = 84.dp, end = 16.dp)
                        .offset { IntOffset(pipOffsetX.roundToInt(), pipOffsetY.roundToInt()) }
                        .size(width = 112.dp, height = 160.dp)
                        .clip(RoundedCornerShape(16.dp))
                        .background(Color.Black)
                        .pointerInput(Unit) {
                            detectDragGestures { change, dragAmount ->
                                change.consume()
                                pipOffsetX += dragAmount.x
                                pipOffsetY += dragAmount.y
                            }
                        }
                ) {
                    WebRtcVideoView(
                        videoTrack = callState.localVideoTrack,
                        eglBase = eglBase,
                        mirror = callState.usingFrontCamera,
                        modifier = Modifier.fillMaxSize()
                    )
                }
            }

            // Bottom Control Bar
            Surface(
                color = Color.Black.copy(alpha = 0.55f),
                shape = RoundedCornerShape(28.dp),
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .windowInsetsPadding(WindowInsets.safeDrawing)
                    .padding(horizontal = 20.dp, vertical = 24.dp)
            ) {
                Row(
                    modifier = Modifier.padding(horizontal = 18.dp, vertical = 14.dp),
                    horizontalArrangement = Arrangement.spacedBy(18.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    IconButton(
                        onClick = onToggleMute,
                        modifier = Modifier
                            .size(50.dp)
                            .clip(CircleShape)
                            .background(if (callState.muted) Color.White else Color.White.copy(alpha = 0.2f))
                            .testTag("call_mute_button")
                    ) {
                        Icon(
                            if (callState.muted) Icons.Filled.MicOff else Icons.Filled.Mic,
                            contentDescription = "Mute microphone",
                            tint = if (callState.muted) Color.Black else Color.White
                        )
                    }

                    IconButton(
                        onClick = onToggleSpeaker,
                        modifier = Modifier
                            .size(50.dp)
                            .clip(CircleShape)
                            .background(if (callState.speakerOn) Color.White else Color.White.copy(alpha = 0.2f))
                            .testTag("call_speaker_button")
                    ) {
                        Icon(
                            if (callState.speakerOn) Icons.Filled.VolumeUp else Icons.Filled.VolumeDown,
                            contentDescription = "Toggle speaker",
                            tint = if (callState.speakerOn) Color.Black else Color.White
                        )
                    }

                    if (isVideo) {
                        IconButton(
                            onClick = onToggleCamera,
                            modifier = Modifier
                                .size(50.dp)
                                .clip(CircleShape)
                                .background(if (!callState.cameraEnabled) Color.White else Color.White.copy(alpha = 0.2f))
                                .testTag("call_camera_button")
                        ) {
                            Icon(
                                if (callState.cameraEnabled) Icons.Filled.Videocam else Icons.Filled.VideocamOff,
                                contentDescription = "Toggle camera",
                                tint = if (!callState.cameraEnabled) Color.Black else Color.White
                            )
                        }
                    }

                    IconButton(
                        onClick = onEndCall,
                        modifier = Modifier
                            .size(56.dp)
                            .clip(CircleShape)
                            .background(HelloCoral)
                            .testTag("end_call_button")
                    ) {
                        Icon(Icons.Filled.CallEnd, contentDescription = "End call", tint = Color.White)
                    }
                }
            }
        }
    }
}

@Composable
private fun WebRtcVideoView(
    videoTrack: VideoTrack?,
    eglBase: EglBase,
    mirror: Boolean,
    modifier: Modifier = Modifier
) {
    var rendererRef by remember { mutableStateOf<SurfaceViewRenderer?>(null) }
    var attachedTrack by remember { mutableStateOf<VideoTrack?>(null) }

    DisposableEffect(videoTrack, rendererRef) {
        val renderer = rendererRef
        if (renderer != null && videoTrack != null && attachedTrack != videoTrack) {
            attachedTrack?.removeSink(renderer)
            videoTrack.addSink(renderer)
            attachedTrack = videoTrack
        }
        onDispose {
            if (renderer != null && attachedTrack != null) {
                runCatching { attachedTrack?.removeSink(renderer) }
                attachedTrack = null
            }
        }
    }

    AndroidView(
        modifier = modifier,
        factory = { ctx ->
            SurfaceViewRenderer(ctx).apply {
                init(eglBase.eglBaseContext, null)
                setScalingType(RendererCommon.ScalingType.SCALE_ASPECT_FILL)
                setMirror(mirror)
                setEnableHardwareScaler(true)
                rendererRef = this
            }
        },
        update = { view ->
            view.setMirror(mirror)
        },
        onRelease = { view ->
            runCatching { attachedTrack?.removeSink(view) }
            attachedTrack = null
            runCatching { view.release() }
        }
    )
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun MediaPreviewScreen(
    message: DecryptedMessage?,
    transferUi: ActiveTransferUi?,
    matchingPendingOffer: P2PTransfer?,
    onBack: () -> Unit,
    onAcceptTransfer: (P2PTransfer) -> Unit
) {
    val context = LocalContext.current
    val localPath = transferUi?.localPath ?: message?.localFilePath
    val localFile = localPath?.let { File(it) }?.takeIf { it.exists() }
    var exportStatus by remember { mutableStateOf<String?>(null) }

    val saveAsLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.CreateDocument(message?.mimeType ?: "*/*")
    ) { destUri ->
        if (destUri != null && localFile != null) {
            val res = runCatching {
                context.contentResolver.openOutputStream(destUri)?.use { out ->
                    localFile.inputStream().use { input -> input.copyTo(out) }
                }
            }
            exportStatus = if (res.isSuccess) "Saved to device files." else "Failed to export file."
        }
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = {
                    Text(
                        text = message?.fileName ?: "Media Preview",
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back")
                    }
                }
            )
        },
        contentWindowInsets = WindowInsets.safeDrawing
    ) { padding ->
        if (message == null) {
            EmptyStateView(
                title = "No attachment selected",
                subtitle = "Return to the conversation and tap an attachment.",
                modifier = Modifier.padding(padding)
            )
            return@Scaffold
        }

        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding)
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            Box(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(20.dp))
                    .background(MaterialTheme.colorScheme.surfaceVariant),
                contentAlignment = Alignment.Center
            ) {
                when {
                    localFile == null -> {
                        Column(
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.spacedBy(12.dp),
                            modifier = Modifier.padding(24.dp)
                        ) {
                            Icon(
                                Icons.Filled.Description,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.primary,
                                modifier = Modifier.size(56.dp)
                            )
                            Text(
                                text = "Direct Peer-to-Peer Transfer",
                                style = MaterialTheme.typography.titleMedium
                            )
                            Text(
                                text = "This file is not stored on any cloud server. Accept the transfer while both devices are online.",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                            if (transferUi != null) {
                                LinearProgressIndicator(progress = { transferUi.progress }, modifier = Modifier.fillMaxWidth())
                                Text(
                                    "${transferUi.status.name} • ${(transferUi.progress * 100).toInt()}%",
                                    style = MaterialTheme.typography.labelMedium
                                )
                            }
                            if (matchingPendingOffer != null && matchingPendingOffer.status == TransferStatus.OFFERED.name) {
                                Button(onClick = { onAcceptTransfer(matchingPendingOffer) }) {
                                    Text("Accept P2P Download")
                                }
                            }
                        }
                    }
                    message.messageType == MessageType.IMAGE -> {
                        AsyncImage(
                            model = localFile,
                            contentDescription = message.fileName ?: "Image preview",
                            modifier = Modifier.fillMaxSize(),
                            contentScale = ContentScale.Fit
                        )
                    }
                    message.messageType == MessageType.VIDEO -> {
                        AndroidView(
                            modifier = Modifier.fillMaxSize(),
                            factory = { ctx ->
                                VideoView(ctx).apply {
                                    setVideoPath(localFile.absolutePath)
                                    val mc = MediaController(ctx)
                                    mc.setAnchorView(this)
                                    setMediaController(mc)
                                    start()
                                }
                            }
                        )
                    }
                    else -> {
                        Column(
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.spacedBy(10.dp),
                            modifier = Modifier.padding(24.dp)
                        ) {
                            Icon(
                                Icons.Filled.Description,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.primary,
                                modifier = Modifier.size(64.dp)
                            )
                            Text(message.fileName ?: "Document", style = MaterialTheme.typography.titleLarge)
                            Text(
                                "${formatFileSize(message.fileSize ?: localFile.length())} • ${message.mimeType ?: "file"}",
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                            if (!message.fileSha256.isNullOrBlank()) {
                                Text(
                                    "SHA-256: ${message.fileSha256.take(24)}...",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                        }
                    }
                }
            }

            if (!exportStatus.isNullOrBlank()) {
                Text(exportStatus!!, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.primary)
            }

            if (localFile != null) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    OutlinedButton(
                        onClick = {
                            runCatching {
                                val uri = FileProvider.getUriForFile(
                                    context,
                                    "${context.packageName}.fileprovider",
                                    localFile
                                )
                                val intent = Intent(Intent.ACTION_VIEW).apply {
                                    setDataAndType(uri, message.mimeType ?: "*/*")
                                    addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                                }
                                context.startActivity(Intent.createChooser(intent, "Open with"))
                            }.onFailure {
                                exportStatus = "No viewer app found for this file type."
                            }
                        },
                        modifier = Modifier.weight(1f).testTag("open_external_media_button")
                    ) {
                        Icon(Icons.Filled.OpenInNew, null, modifier = Modifier.size(18.dp))
                        Spacer(modifier = Modifier.width(6.dp))
                        Text("Open")
                    }
                    Button(
                        onClick = {
                            saveAsLauncher.launch(message.fileName ?: localFile.name)
                        },
                        modifier = Modifier.weight(1f).testTag("save_media_copy_button")
                    ) {
                        Icon(Icons.Filled.Download, null, modifier = Modifier.size(18.dp))
                        Spacer(modifier = Modifier.width(6.dp))
                        Text("Save Copy")
                    }
                }
            }
        }
    }
}
