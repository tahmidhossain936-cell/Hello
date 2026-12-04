package com.example.ui.screens

import android.Manifest
import android.app.Activity
import android.content.pm.PackageManager
import android.os.Build
import android.provider.OpenableColumns
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.IntentSenderRequest
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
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
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.automirrored.filled.Logout
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Backup
import androidx.compose.material.icons.filled.Block
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.DeleteForever
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.Image
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.Link
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.Notifications
import androidx.compose.material.icons.filled.Phone
import androidx.compose.material.icons.filled.Restore
import androidx.compose.material.icons.filled.Security
import androidx.compose.material.icons.filled.Storage
import androidx.compose.material.icons.filled.Visibility
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FloatingActionButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Switch
import androidx.compose.material3.Tab
import androidx.compose.material3.TabRow
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import com.example.backup.DriveAuthState
import com.example.core.firestore.UiState
import com.example.data.local.AppPreferences
import com.example.data.local.LocalMediaEntity
import com.example.data.model.BackupFrequency
import com.example.data.model.BlockedUser
import com.example.data.model.P2PTransfer
import com.example.data.model.PrivacyScope
import com.example.data.model.PrivateUserInfo
import com.example.data.model.StatusMediaType
import com.example.data.model.StatusPost
import com.example.data.model.StatusPrivacyMode
import com.example.data.model.ThemePreference
import com.example.data.model.UserProfile
import com.example.ui.components.EmptyStateView
import com.example.ui.components.UserAvatar
import com.example.ui.components.formatFileSize
import com.example.ui.components.formatTimeShort
import com.example.ui.components.parseHexColor
import com.example.webrtc.ActiveTransferUi
import kotlinx.coroutines.launch

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun UpdatesTabContent(
    modifier: Modifier = Modifier,
    myUid: String,
    statusesState: UiState<List<StatusPost>>,
    activeTransfers: Map<String, ActiveTransferUi>,
    incomingTransfers: List<P2PTransfer>,
    onCreateStatusClick: () -> Unit,
    onOpenStatus: (StatusPost) -> Unit,
    onAcceptTransfer: (P2PTransfer) -> Unit
) {
    Box(modifier = modifier.fillMaxSize()) {
        Column(modifier = Modifier.fillMaxSize()) {
            TopAppBar(
                title = {
                    Text(
                        text = "Updates",
                        style = MaterialTheme.typography.headlineMedium,
                        fontWeight = FontWeight.Bold
                    )
                }
            )

            if (activeTransfers.isNotEmpty() || incomingTransfers.any { it.receiverId == myUid }) {
                Card(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp, vertical = 6.dp),
                    shape = RoundedCornerShape(16.dp),
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant)
                ) {
                    Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text("P2P Media Transfers", style = MaterialTheme.typography.titleSmall)
                        activeTransfers.values.take(3).forEach { tr ->
                            Column {
                                Text("${tr.fileName} • ${tr.status.name}", style = MaterialTheme.typography.bodySmall)
                                LinearProgressIndicator(progress = { tr.progress }, modifier = Modifier.fillMaxWidth())
                            }
                        }
                        incomingTransfers
                            .filter { it.receiverId == myUid && !activeTransfers.containsKey(it.id) }
                            .take(2)
                            .forEach { offer ->
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Text(
                                        "${offer.fileName} (${formatFileSize(offer.fileSize)})",
                                        style = MaterialTheme.typography.bodySmall,
                                        modifier = Modifier.weight(1f)
                                    )
                                    TextButton(onClick = { onAcceptTransfer(offer) }) { Text("Accept") }
                                }
                            }
                    }
                }
            }

            when (statusesState) {
                is UiState.Loading -> {
                    Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                        CircularProgressIndicator()
                    }
                }
                is UiState.Error -> {
                    EmptyStateView(
                        title = "Unable to load updates",
                        subtitle = statusesState.message
                    )
                }
                is UiState.Success -> {
                    if (statusesState.data.isEmpty()) {
                        EmptyStateView(
                            title = "No status updates yet",
                            subtitle = "Share a text, photo, or video status that automatically expires in 24 hours.",
                            modifier = Modifier.weight(1f)
                        )
                    } else {
                        LazyColumn(
                            modifier = Modifier.fillMaxSize(),
                            contentPadding = PaddingValues(16.dp),
                            verticalArrangement = Arrangement.spacedBy(12.dp)
                        ) {
                            items(statusesState.data, key = { it.id }) { status ->
                                val viewed = myUid == status.authorId || myUid in status.viewerUids
                                Card(
                                    shape = RoundedCornerShape(16.dp),
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .clickable { onOpenStatus(status) }
                                        .testTag("status_item_${status.id}")
                                ) {
                                    Row(
                                        modifier = Modifier.padding(14.dp),
                                        verticalAlignment = Alignment.CenterVertically
                                    ) {
                                        Box(
                                            modifier = Modifier
                                                .size(52.dp)
                                                .clip(CircleShape)
                                                .border(
                                                    width = 2.5.dp,
                                                    color = if (viewed) MaterialTheme.colorScheme.outlineVariant else MaterialTheme.colorScheme.primary,
                                                    shape = CircleShape
                                                )
                                                .background(parseHexColor(status.backgroundColorHex)),
                                            contentAlignment = Alignment.Center
                                        ) {
                                            Text(
                                                text = status.authorName.take(1).uppercase(),
                                                color = Color.White,
                                                fontWeight = FontWeight.Bold
                                            )
                                        }
                                        Spacer(modifier = Modifier.width(12.dp))
                                        Column(modifier = Modifier.weight(1f)) {
                                            Text(
                                                text = if (status.authorId == myUid) "My Status" else status.authorName,
                                                style = MaterialTheme.typography.titleMedium
                                            )
                                            Text(
                                                text = status.textContent.ifBlank { status.mediaFileName ?: "Media update" },
                                                style = MaterialTheme.typography.bodySmall,
                                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                                maxLines = 1,
                                                overflow = TextOverflow.Ellipsis
                                            )
                                        }
                                        Text(
                                            text = formatTimeShort(status.createdAt?.toDate()?.time ?: 0L),
                                            style = MaterialTheme.typography.labelSmall,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }

        FloatingActionButton(
            onClick = onCreateStatusClick,
            modifier = Modifier
                .align(Alignment.BottomEnd)
                .padding(16.dp)
                .testTag("create_status_fab")
        ) {
            Icon(Icons.Filled.Add, contentDescription = "Post status update")
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun CreateStatusScreen(
    onBack: () -> Unit,
    onPostTextStatus: (text: String, bgHex: String, privacyMode: StatusPrivacyMode) -> Unit,
    onPostMediaStatus: (caption: String, type: StatusMediaType, fileName: String, mimeType: String, privacyMode: StatusPrivacyMode) -> Unit
) {
    val context = LocalContext.current
    var selectedTab by remember { mutableIntStateOf(0) }
    var text by remember { mutableStateOf("") }
    var caption by remember { mutableStateOf("") }
    var selectedColorHex by remember { mutableStateOf("#0D7A6F") }
    var privacyMode by remember { mutableStateOf(StatusPrivacyMode.ALL_CONTACTS) }
    var pickedName by remember { mutableStateOf<String?>(null) }
    var pickedMime by remember { mutableStateOf<String?>(null) }
    var pickedType by remember { mutableStateOf(StatusMediaType.PHOTO) }

    val colorChoices = listOf("#0D7A6F", "#1E3A5F", "#7B2CBF", "#B5179E", "#C95B0C", "#2B2D42")

    val mediaPicker = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.PickVisualMedia()
    ) { uri ->
        if (uri != null) {
            val mime = context.contentResolver.getType(uri) ?: "image/jpeg"
            var name = "status_${System.currentTimeMillis()}"
            context.contentResolver.query(uri, null, null, null, null)?.use { c ->
                val idx = c.getColumnIndex(OpenableColumns.DISPLAY_NAME)
                if (idx >= 0 && c.moveToFirst()) name = c.getString(idx) ?: name
            }
            pickedMime = mime
            pickedName = name
            pickedType = if (mime.startsWith("video")) StatusMediaType.VIDEO else StatusMediaType.PHOTO
        }
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("Post 24h Status") },
                navigationIcon = {
                    IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Filled.ArrowBack, "Back") }
                }
            )
        },
        contentWindowInsets = WindowInsets.safeDrawing
    ) { padding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding)
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            TabRow(selectedTabIndex = selectedTab) {
                Tab(selected = selectedTab == 0, onClick = { selectedTab = 0 }, text = { Text("Text Status") })
                Tab(selected = selectedTab == 1, onClick = { selectedTab = 1 }, text = { Text("Photo / Video") })
            }

            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                FilterChip(
                    selected = privacyMode == StatusPrivacyMode.ALL_CONTACTS,
                    onClick = { privacyMode = StatusPrivacyMode.ALL_CONTACTS },
                    label = { Text("All Contacts") }
                )
                FilterChip(
                    selected = privacyMode == StatusPrivacyMode.ONLY_SHARE_WITH,
                    onClick = { privacyMode = StatusPrivacyMode.ONLY_SHARE_WITH },
                    label = { Text("Private") }
                )
            }

            if (selectedTab == 0) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(220.dp)
                        .clip(RoundedCornerShape(20.dp))
                        .background(parseHexColor(selectedColorHex))
                        .padding(20.dp),
                    contentAlignment = Alignment.Center
                ) {
                    Text(
                        text = text.ifBlank { "Type your 24-hour status..." },
                        color = Color.White,
                        style = MaterialTheme.typography.headlineSmall,
                        textAlign = TextAlign.Center
                    )
                }

                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    colorChoices.forEach { hex ->
                        Box(
                            modifier = Modifier
                                .size(34.dp)
                                .clip(CircleShape)
                                .background(parseHexColor(hex))
                                .border(
                                    width = if (selectedColorHex == hex) 3.dp else 0.dp,
                                    color = MaterialTheme.colorScheme.onBackground,
                                    shape = CircleShape
                                )
                                .clickable { selectedColorHex = hex }
                        )
                    }
                }

                OutlinedTextField(
                    value = text,
                    onValueChange = { if (it.length <= 700) text = it },
                    label = { Text("Status text") },
                    maxLines = 4,
                    modifier = Modifier.fillMaxWidth().testTag("status_text_input")
                )

                Button(
                    onClick = {
                        onPostTextStatus(text, selectedColorHex, privacyMode)
                        onBack()
                    },
                    enabled = text.isNotBlank(),
                    modifier = Modifier.fillMaxWidth().height(50.dp).testTag("post_text_status_button")
                ) {
                    Text("Publish Status")
                }
            } else {
                OutlinedButton(
                    onClick = {
                        mediaPicker.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageAndVideo))
                    },
                    modifier = Modifier.fillMaxWidth().height(52.dp)
                ) {
                    Icon(Icons.Filled.Image, null)
                    Spacer(modifier = Modifier.width(8.dp))
                    Text(pickedName ?: "Select Photo or Video")
                }
                Text(
                    text = "Only metadata is posted in Firestore (no cloud file upload). Media remains device-local / P2P.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                OutlinedTextField(
                    value = caption,
                    onValueChange = { if (it.length <= 300) caption = it },
                    label = { Text("Caption (optional)") },
                    modifier = Modifier.fillMaxWidth()
                )
                Button(
                    onClick = {
                        onPostMediaStatus(
                            caption,
                            pickedType,
                            pickedName ?: "status_media",
                            pickedMime ?: "image/jpeg",
                            privacyMode
                        )
                        onBack()
                    },
                    enabled = pickedName != null,
                    modifier = Modifier.fillMaxWidth().height(50.dp)
                ) {
                    Text("Publish Media Status")
                }
            }
        }
    }
}

@Composable
fun StatusViewerScreen(
    myUid: String,
    status: StatusPost?,
    onViewed: (StatusPost) -> Unit,
    onDelete: (String) -> Unit,
    onBack: () -> Unit
) {
    LaunchedEffect(status?.id) {
        if (status != null) onViewed(status)
    }

    if (status == null) {
        Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                Text("Status expired or deleted.")
                TextButton(onClick = onBack) { Text("Back") }
            }
        }
        return
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(parseHexColor(status.backgroundColorHex))
            .windowInsetsPadding(WindowInsets.safeDrawing)
            .padding(20.dp)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth().align(Alignment.TopCenter),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                IconButton(onClick = onBack) {
                    Icon(Icons.AutoMirrored.Filled.ArrowBack, "Back", tint = Color.White)
                }
                Column {
                    Text(
                        text = if (status.authorId == myUid) "My Status" else status.authorName,
                        color = Color.White,
                        style = MaterialTheme.typography.titleMedium
                    )
                    Text(
                        text = formatTimeShort(status.createdAt?.toDate()?.time ?: 0L),
                        color = Color.White.copy(alpha = 0.8f),
                        style = MaterialTheme.typography.bodySmall
                    )
                }
            }
            if (status.authorId == myUid) {
                IconButton(onClick = { onDelete(status.id); onBack() }) {
                    Icon(Icons.Filled.Delete, contentDescription = "Delete status", tint = Color.White)
                }
            }
        }

        Column(
            modifier = Modifier.align(Alignment.Center),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            if (!status.mediaFileName.isNullOrBlank()) {
                Text(
                    text = "${status.mediaType}: ${status.mediaFileName}",
                    color = Color.White.copy(alpha = 0.9f),
                    style = MaterialTheme.typography.titleSmall
                )
            }
            if (status.textContent.isNotBlank()) {
                Text(
                    text = status.textContent,
                    color = Color.White,
                    style = MaterialTheme.typography.headlineMedium,
                    textAlign = TextAlign.Center
                )
            }
        }

        Row(
            modifier = Modifier.align(Alignment.BottomCenter).padding(bottom = 16.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            Icon(Icons.Filled.Visibility, contentDescription = null, tint = Color.White, modifier = Modifier.size(18.dp))
            Text("${status.viewerUids.size} views • Expires in 24h", color = Color.White, style = MaterialTheme.typography.labelLarge)
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SettingsTabContent(
    modifier: Modifier = Modifier,
    profile: UserProfile?,
    privateInfo: PrivateUserInfo?,
    preferences: AppPreferences,
    onEditProfile: () -> Unit,
    onLinkGoogle: () -> Unit,
    onLinkPhone: () -> Unit,
    onChangeTheme: (ThemePreference) -> Unit,
    onOpenPrivacy: () -> Unit,
    onOpenNotifications: () -> Unit,
    onOpenBackup: () -> Unit,
    onOpenStorage: () -> Unit,
    onOpenBlockedUsers: () -> Unit,
    onOpenAbout: () -> Unit,
    onSignOut: () -> Unit,
    onDeleteAccount: () -> Unit
) {
    var confirmDelete by remember { mutableStateOf(false) }

    if (confirmDelete) {
        AlertDialog(
            onDismissRequest = { confirmDelete = false },
            title = { Text("Delete Account?") },
            text = { Text("This permanently deletes your Hello authentication session. Note that Firebase may require a recent sign-in before deletion.") },
            confirmButton = {
                TextButton(
                    onClick = {
                        confirmDelete = false
                        onDeleteAccount()
                    }
                ) { Text("Delete", color = MaterialTheme.colorScheme.error) }
            },
            dismissButton = { TextButton(onClick = { confirmDelete = false }) { Text("Cancel") } }
        )
    }

    val providers = privateInfo?.linkedProviders ?: emptyList()
    val hasGoogle = "google.com" in providers
    val hasPhone = "phone" in providers

    Column(
        modifier = modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
    ) {
        TopAppBar(
            title = {
                Text(
                    text = "Settings",
                    style = MaterialTheme.typography.headlineMedium,
                    fontWeight = FontWeight.Bold
                )
            }
        )

        Column(
            modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Card(
                shape = RoundedCornerShape(18.dp),
                modifier = Modifier
                    .fillMaxWidth()
                    .clickable(onClick = onEditProfile)
                    .testTag("settings_profile_card")
            ) {
                Row(
                    modifier = Modifier.padding(16.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    UserAvatar(
                        name = profile?.displayName ?: "Hello User",
                        photoThumbBase64 = profile?.photoThumb.orEmpty(),
                        size = 62.dp
                    )
                    Spacer(modifier = Modifier.width(14.dp))
                    Column(modifier = Modifier.weight(1f)) {
                        Text(profile?.displayName ?: "Hello User", style = MaterialTheme.typography.titleLarge)
                        Text("@${profile?.username.orEmpty()}", style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.primary)
                        Text(
                            profile?.about.orEmpty(),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                    Icon(Icons.Filled.Edit, contentDescription = "Edit profile")
                }
            }

            // Account Linking Card
            Card(shape = RoundedCornerShape(16.dp)) {
                Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Icon(Icons.Filled.Link, null, tint = MaterialTheme.colorScheme.primary)
                        Spacer(modifier = Modifier.width(8.dp))
                        Text("Account Linking (Same Hello UID)", style = MaterialTheme.typography.titleSmall)
                    }
                    Text(
                        text = buildString {
                            if (!privateInfo?.email.isNullOrBlank()) append("Google: ${privateInfo?.email}\n")
                            if (!privateInfo?.phoneNumber.isNullOrBlank()) append("Phone: ${privateInfo?.phoneNumber}")
                        }.ifBlank { "Link Google and Phone Number to the same account without creating duplicate profiles." },
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        OutlinedButton(
                            onClick = onLinkGoogle,
                            enabled = !hasGoogle,
                            modifier = Modifier.weight(1f).testTag("link_google_button")
                        ) {
                            Text(if (hasGoogle) "Google Linked" else "Link Google")
                        }
                        OutlinedButton(
                            onClick = onLinkPhone,
                            enabled = !hasPhone,
                            modifier = Modifier.weight(1f).testTag("link_phone_button")
                        ) {
                            Text(if (hasPhone) "Phone Linked" else "Link Phone")
                        }
                    }
                }
            }

            // Theme Picker
            Card(shape = RoundedCornerShape(16.dp)) {
                Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text("Appearance", style = MaterialTheme.typography.titleSmall)
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        ThemePreference.entries.forEach { mode ->
                            FilterChip(
                                selected = preferences.theme == mode,
                                onClick = { onChangeTheme(mode) },
                                label = { Text(mode.name.lowercase().replaceFirstChar { it.uppercase() }) }
                            )
                        }
                    }
                }
            }

            SettingsNavRow(Icons.Filled.Lock, "Privacy", "Last seen, photo, about, read receipts", onOpenPrivacy, "nav_privacy")
            SettingsNavRow(Icons.Filled.Notifications, "Notifications", "Messages, groups, calls, permission", onOpenNotifications, "nav_notifications")
            SettingsNavRow(Icons.Filled.Backup, "Google Drive Backup", preferences.lastBackupStatus, onOpenBackup, "nav_backup")
            SettingsNavRow(Icons.Filled.Storage, "Storage & Local Cache", "Manage P2P downloaded media & Room cache", onOpenStorage, "nav_storage")
            SettingsNavRow(Icons.Filled.Block, "Blocked Users", "Manage blocked contacts", onOpenBlockedUsers, "nav_blocked")
            SettingsNavRow(Icons.Filled.Info, "About Hello", "E2EE, P2P architecture & server setup", onOpenAbout, "nav_about")

            HorizontalDivider()

            OutlinedButton(
                onClick = onSignOut,
                modifier = Modifier.fillMaxWidth().height(50.dp).testTag("sign_out_button")
            ) {
                Icon(Icons.AutoMirrored.Filled.Logout, null)
                Spacer(modifier = Modifier.width(8.dp))
                Text("Sign Out")
            }

            OutlinedButton(
                onClick = { confirmDelete = true },
                modifier = Modifier.fillMaxWidth().height(50.dp).testTag("delete_account_button"),
                colors = ButtonDefaults.outlinedButtonColors(contentColor = MaterialTheme.colorScheme.error)
            ) {
                Icon(Icons.Filled.DeleteForever, null)
                Spacer(modifier = Modifier.width(8.dp))
                Text("Delete Account")
            }

            Spacer(modifier = Modifier.height(24.dp))
        }
    }
}

@Composable
private fun SettingsNavRow(
    icon: ImageVector,
    title: String,
    subtitle: String,
    onClick: () -> Unit,
    tag: String
) {
    Card(
        shape = RoundedCornerShape(14.dp),
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick)
            .testTag(tag)
    ) {
        Row(
            modifier = Modifier.padding(14.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Icon(icon, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
            Spacer(modifier = Modifier.width(14.dp))
            Column(modifier = Modifier.weight(1f)) {
                Text(title, style = MaterialTheme.typography.titleSmall)
                Text(
                    subtitle,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
            Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, contentDescription = null)
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun PrivacySettingsScreen(
    privateInfo: PrivateUserInfo?,
    onBack: () -> Unit,
    onSave: (PrivacyScope, PrivacyScope, PrivacyScope, Boolean) -> Unit
) {
    var lastSeen by remember(privateInfo) { mutableStateOf(PrivacyScope.safeValueOf(privateInfo?.privacyLastSeen)) }
    var photo by remember(privateInfo) { mutableStateOf(PrivacyScope.safeValueOf(privateInfo?.privacyPhoto)) }
    var about by remember(privateInfo) { mutableStateOf(PrivacyScope.safeValueOf(privateInfo?.privacyAbout)) }
    var readReceipts by remember(privateInfo) { mutableStateOf(privateInfo?.readReceiptsEnabled ?: true) }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("Privacy Settings") },
                navigationIcon = { IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Filled.ArrowBack, "Back") } }
            )
        },
        contentWindowInsets = WindowInsets.safeDrawing
    ) { padding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding)
                .verticalScroll(rememberScrollState())
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp)
        ) {
            ScopePicker("Last Seen & Online", lastSeen) { lastSeen = it }
            ScopePicker("Profile Photo", photo) { photo = it }
            ScopePicker("About Bio", about) { about = it }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text("Read Receipts", style = MaterialTheme.typography.titleSmall)
                    Text("Send blue checkmarks when you read messages", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                Switch(checked = readReceipts, onCheckedChange = { readReceipts = it })
            }

            Button(
                onClick = { onSave(lastSeen, photo, about, readReceipts); onBack() },
                modifier = Modifier.fillMaxWidth().height(50.dp)
            ) {
                Text("Save Privacy Settings")
            }
        }
    }
}

@Composable
private fun ScopePicker(title: String, selected: PrivacyScope, onSelect: (PrivacyScope) -> Unit) {
    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Text(title, style = MaterialTheme.typography.titleSmall)
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            PrivacyScope.entries.forEach { scope ->
                FilterChip(
                    selected = selected == scope,
                    onClick = { onSelect(scope) },
                    label = { Text(scope.name.lowercase().replaceFirstChar { it.uppercase() }) }
                )
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun NotificationSettingsScreen(
    preferences: AppPreferences,
    onBack: () -> Unit,
    onUpdate: (Boolean, Boolean, Boolean, Boolean) -> Unit
) {
    val context = LocalContext.current
    var hasPostPermission by remember {
        mutableStateOf(
            Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU ||
                ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) == PackageManager.PERMISSION_GRANTED
        )
    }
    val permLauncher = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) {
        hasPostPermission = it
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("Notifications") },
                navigationIcon = { IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Filled.ArrowBack, "Back") } }
            )
        },
        contentWindowInsets = WindowInsets.safeDrawing
    ) { padding ->
        Column(
            modifier = Modifier.fillMaxSize().padding(padding).padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU && !hasPostPermission) {
                Card(colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.primaryContainer)) {
                    Row(
                        modifier = Modifier.fillMaxWidth().padding(14.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text("Allow Android push notifications", modifier = Modifier.weight(1f))
                        Button(onClick = { permLauncher.launch(Manifest.permission.POST_NOTIFICATIONS) }) {
                            Text("Allow")
                        }
                    }
                }
            }

            ToggleRow("Private Messages", preferences.notifyPrivateMessages) {
                onUpdate(it, preferences.notifyGroupMessages, preferences.notifyCalls, preferences.notifyStatus)
            }
            ToggleRow("Group Messages", preferences.notifyGroupMessages) {
                onUpdate(preferences.notifyPrivateMessages, it, preferences.notifyCalls, preferences.notifyStatus)
            }
            ToggleRow("Incoming Calls", preferences.notifyCalls) {
                onUpdate(preferences.notifyPrivateMessages, preferences.notifyGroupMessages, it, preferences.notifyStatus)
            }
            ToggleRow("Status & P2P Transfers", preferences.notifyStatus) {
                onUpdate(preferences.notifyPrivateMessages, preferences.notifyGroupMessages, preferences.notifyCalls, it)
            }
        }
    }
}

@Composable
private fun ToggleRow(label: String, checked: Boolean, onChange: (Boolean) -> Unit) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(label, style = MaterialTheme.typography.bodyLarge)
        Switch(checked = checked, onCheckedChange = onChange)
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun GoogleDriveBackupScreen(
    preferences: AppPreferences,
    backupProgress: Float?,
    onBack: () -> Unit,
    onUpdateSettings: (BackupFrequency, Boolean) -> Unit,
    onRequestDriveAuth: suspend () -> DriveAuthState,
    onExtractDriveToken: (Activity, android.content.Intent?) -> String?,
    onRunBackup: (accessToken: String, passphrase: String?) -> Unit,
    onRestoreBackup: (accessToken: String, passphrase: String?) -> Unit
) {
    val context = LocalContext.current
    val activity = context as? Activity
    val scope = rememberCoroutineScope()
    var passphrase by remember { mutableStateOf("") }
    var pendingAction by remember { mutableStateOf<String?>(null) }
    var authError by remember { mutableStateOf<String?>(null) }

    val consentLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.StartIntentSenderForResult()
    ) { res ->
        if (res.resultCode == Activity.RESULT_OK && activity != null) {
            val token = onExtractDriveToken(activity, res.data)
            if (!token.isNullOrBlank()) {
                val pass = passphrase.takeIf { it.isNotBlank() }
                if (pendingAction == "RESTORE") onRestoreBackup(token, pass)
                else onRunBackup(token, pass)
            } else {
                authError = "Failed to obtain Google Drive consent token."
            }
        }
        pendingAction = null
    }

    fun triggerDriveAction(action: String) {
        authError = null
        scope.launch {
            when (val st = onRequestDriveAuth()) {
                is DriveAuthState.Authorized -> {
                    val pass = passphrase.takeIf { it.isNotBlank() }
                    if (action == "RESTORE") onRestoreBackup(st.accessToken, pass)
                    else onRunBackup(st.accessToken, pass)
                }
                is DriveAuthState.NeedsConsent -> {
                    pendingAction = action
                    consentLauncher.launch(IntentSenderRequest.Builder(st.intentSender).build())
                }
                is DriveAuthState.Error -> {
                    authError = st.message
                }
            }
        }
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("Google Drive Backup") },
                navigationIcon = { IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Filled.ArrowBack, "Back") } }
            )
        },
        contentWindowInsets = WindowInsets.safeDrawing
    ) { padding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding)
                .verticalScroll(rememberScrollState())
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            Card(shape = RoundedCornerShape(16.dp)) {
                Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text("Encrypted Google Drive Backup", style = MaterialTheme.typography.titleMedium)
                    Text(
                        "Backups are encrypted locally with AES-256-GCM before uploading to your private Google Drive appDataFolder. Older backups are only replaced after verifying the new upload.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Text("Status: ${preferences.lastBackupStatus}", style = MaterialTheme.typography.labelLarge)
                    if (preferences.lastBackupAtMillis > 0L) {
                        Text(
                            "Last backup: ${formatTimeShort(preferences.lastBackupAtMillis)}",
                            style = MaterialTheme.typography.bodySmall
                        )
                    }
                    if (!preferences.lastBackupError.isNullOrBlank()) {
                        Text(preferences.lastBackupError, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall)
                    }
                }
            }

            if (backupProgress != null) {
                LinearProgressIndicator(progress = { backupProgress }, modifier = Modifier.fillMaxWidth())
            }
            if (!authError.isNullOrBlank()) {
                Text(authError!!, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall)
            }

            OutlinedTextField(
                value = passphrase,
                onValueChange = { passphrase = it },
                label = { Text("Optional encryption passphrase") },
                visualTransformation = PasswordVisualTransformation(),
                singleLine = true,
                modifier = Modifier.fillMaxWidth()
            )

            Text("Automatic WorkManager Schedule", style = MaterialTheme.typography.titleSmall)
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                BackupFrequency.entries.forEach { freq ->
                    FilterChip(
                        selected = preferences.backupFrequency == freq,
                        onClick = { onUpdateSettings(freq, preferences.includeBackupAttachments) },
                        label = { Text(freq.label) }
                    )
                }
            }

            ToggleRow("Include attachment metadata", preferences.includeBackupAttachments) {
                onUpdateSettings(preferences.backupFrequency, it)
            }

            Button(
                onClick = { triggerDriveAction("BACKUP") },
                enabled = backupProgress == null,
                modifier = Modifier.fillMaxWidth().height(50.dp).testTag("backup_now_button")
            ) {
                Icon(Icons.Filled.Backup, null)
                Spacer(modifier = Modifier.width(8.dp))
                Text("Back Up Now")
            }

            OutlinedButton(
                onClick = { triggerDriveAction("RESTORE") },
                enabled = backupProgress == null,
                modifier = Modifier.fillMaxWidth().height(50.dp).testTag("restore_backup_button")
            ) {
                Icon(Icons.Filled.Restore, null)
                Spacer(modifier = Modifier.width(8.dp))
                Text("Restore Latest Backup")
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun StorageSettingsScreen(
    cachedMedia: List<LocalMediaEntity>,
    onBack: () -> Unit,
    onClearCache: () -> Unit
) {
    val totalBytes = remember(cachedMedia) { cachedMedia.sumOf { it.fileSize } }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("Storage & Local Cache") },
                navigationIcon = { IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Filled.ArrowBack, "Back") } }
            )
        },
        contentWindowInsets = WindowInsets.safeDrawing
    ) { padding ->
        Column(
            modifier = Modifier.fillMaxSize().padding(padding).padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Card(shape = RoundedCornerShape(16.dp), modifier = Modifier.fillMaxWidth()) {
                Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text("${cachedMedia.size} P2P files cached locally", style = MaterialTheme.typography.titleMedium)
                    Text("Total size: ${formatFileSize(totalBytes)}", style = MaterialTheme.typography.bodyMedium)
                    Text(
                        "All photos, videos, voice notes, and documents are stored locally on your device.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }

            OutlinedButton(
                onClick = onClearCache,
                modifier = Modifier.fillMaxWidth(),
                colors = ButtonDefaults.outlinedButtonColors(contentColor = MaterialTheme.colorScheme.error)
            ) {
                Icon(Icons.Filled.Delete, null)
                Spacer(modifier = Modifier.width(8.dp))
                Text("Clear Local Message & Media Cache")
            }

            LazyColumn(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                items(cachedMedia, key = { it.transferId }) { item ->
                    Card(shape = RoundedCornerShape(12.dp)) {
                        Row(
                            modifier = Modifier.fillMaxWidth().padding(12.dp),
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text(item.fileName, style = MaterialTheme.typography.titleSmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                Text(item.mimeType, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            }
                            Text(formatFileSize(item.fileSize), style = MaterialTheme.typography.labelMedium)
                        }
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun BlockedUsersScreen(
    blockedUsers: List<BlockedUser>,
    onBack: () -> Unit,
    onUnblock: (String) -> Unit
) {
    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("Blocked Users") },
                navigationIcon = { IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Filled.ArrowBack, "Back") } }
            )
        },
        contentWindowInsets = WindowInsets.safeDrawing
    ) { padding ->
        if (blockedUsers.isEmpty()) {
            EmptyStateView(
                title = "No blocked users",
                subtitle = "Users you block from their profile or chat will appear here.",
                modifier = Modifier.padding(padding)
            )
        } else {
            LazyColumn(
                modifier = Modifier.fillMaxSize().padding(padding).padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                items(blockedUsers, key = { it.blockedUid }) { item ->
                    Card(shape = RoundedCornerShape(14.dp)) {
                        Row(
                            modifier = Modifier.fillMaxWidth().padding(14.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            UserAvatar(name = item.displayName, size = 42.dp)
                            Spacer(modifier = Modifier.width(12.dp))
                            Text(item.displayName, style = MaterialTheme.typography.titleMedium, modifier = Modifier.weight(1f))
                            TextButton(onClick = { onUnblock(item.blockedUid) }) {
                                Text("Unblock")
                            }
                        }
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun AboutHelloScreen(onBack: () -> Unit) {
    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("About Hello") },
                navigationIcon = { IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Filled.ArrowBack, "Back") } }
            )
        },
        contentWindowInsets = WindowInsets.safeDrawing
    ) { padding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding)
                .verticalScroll(rememberScrollState())
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            Card(shape = RoundedCornerShape(16.dp)) {
                Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Icon(Icons.Filled.Security, null, tint = MaterialTheme.colorScheme.primary)
                        Spacer(modifier = Modifier.width(8.dp))
                        Text("Zero Cloud File Storage Architecture", style = MaterialTheme.typography.titleMedium)
                    }
                    Text(
                        "• Messages use ECDH (secp256r1) + HKDF-SHA256 + AES-256-GCM end-to-end encryption.\n" +
                            "• Photos, videos, voice notes, and documents transfer peer-to-peer over WebRTC DataChannels.\n" +
                            "• Firestore carries structured chat, group, status, and WebRTC signaling metadata only.\n" +
                            "• Google Drive backups are AES-256-GCM encrypted in your private appDataFolder.",
                        style = MaterialTheme.typography.bodyMedium
                    )
                }
            }

            Card(shape = RoundedCornerShape(16.dp)) {
                Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text("Optional Backend & Console Configuration", style = MaterialTheme.typography.titleMedium)
                    Text(
                        "To unlock full production multi-device delivery outside local Wi-Fi:\n" +
                            "1. Enable Phone Authentication in Firebase Console and verify your SHA-1 / SHA-256 fingerprints.\n" +
                            "2. Deploy a Firebase Cloud Function / backend worker using Admin SDK to dispatch FCM notifications on new messages/calls.\n" +
                            "3. Configure a TURN server alongside Google STUN for symmetric NAT traversal.\n" +
                            "4. Deploy a WebRTC SFU server for multi-participant group video/audio streams.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
        }
    }
}
