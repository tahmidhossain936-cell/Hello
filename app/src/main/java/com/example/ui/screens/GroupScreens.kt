package com.example.ui.screens

import androidx.compose.foundation.Image
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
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
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.ExitToApp
import androidx.compose.material.icons.filled.Block
import androidx.compose.material.icons.filled.Call
import androidx.compose.material.icons.filled.Chat
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.GroupAdd
import androidx.compose.material.icons.filled.PersonAdd
import androidx.compose.material.icons.filled.QrCode
import androidx.compose.material.icons.filled.Report
import androidx.compose.material.icons.filled.Shield
import androidx.compose.material.icons.filled.Videocam
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.AssistChip
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.InputChip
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
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.unit.dp
import com.example.data.model.Group
import com.example.data.model.GroupMember
import com.example.data.model.UserProfile
import com.example.ui.components.UserAvatar
import com.example.ui.components.formatTimeShort
import com.example.ui.components.rememberQrBitmap

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun CreateGroupScreen(
    searchResults: List<UserProfile>,
    onSearchUsers: (String) -> Unit,
    onBack: () -> Unit,
    onCreateGroup: (name: String, description: String, members: List<UserProfile>) -> Unit,
    onJoinByInviteCode: (String) -> Unit
) {
    var selectedTab by remember { mutableIntStateOf(0) }
    var groupName by remember { mutableStateOf("") }
    var description by remember { mutableStateOf("") }
    var userQuery by remember { mutableStateOf("") }
    var selectedMembers by remember { mutableStateOf<List<UserProfile>>(emptyList()) }
    var inviteCodeInput by remember { mutableStateOf("") }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("New Group") },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back")
                    }
                }
            )
        },
        contentWindowInsets = WindowInsets.safeDrawing
    ) { padding ->
        Column(modifier = Modifier.fillMaxSize().padding(padding)) {
            TabRow(selectedTabIndex = selectedTab) {
                Tab(selected = selectedTab == 0, onClick = { selectedTab = 0 }, text = { Text("Create Group") })
                Tab(selected = selectedTab == 1, onClick = { selectedTab = 1 }, text = { Text("Join by Invite") })
            }

            if (selectedTab == 1) {
                Column(
                    modifier = Modifier.fillMaxSize().padding(20.dp),
                    verticalArrangement = Arrangement.spacedBy(16.dp)
                ) {
                    Text(
                        "Enter a Hello Group invitation code shared by an admin or member.",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    OutlinedTextField(
                        value = inviteCodeInput,
                        onValueChange = { inviteCodeInput = it.uppercase() },
                        label = { Text("Invite Code") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                    Button(
                        onClick = { onJoinByInviteCode(inviteCodeInput) },
                        enabled = inviteCodeInput.trim().length >= 6,
                        modifier = Modifier.fillMaxWidth().height(50.dp)
                    ) {
                        Text("Join Group")
                    }
                }
            } else {
                Column(
                    modifier = Modifier.fillMaxSize().padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    OutlinedTextField(
                        value = groupName,
                        onValueChange = { if (it.length <= 80) groupName = it },
                        label = { Text("Group Name") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth().testTag("group_name_input")
                    )
                    OutlinedTextField(
                        value = description,
                        onValueChange = { if (it.length <= 300) description = it },
                        label = { Text("Description (optional)") },
                        maxLines = 2,
                        modifier = Modifier.fillMaxWidth()
                    )
                    if (selectedMembers.isNotEmpty()) {
                        FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            selectedMembers.forEach { member ->
                                InputChip(
                                    selected = true,
                                    onClick = { selectedMembers = selectedMembers.filter { it.uid != member.uid } },
                                    label = { Text(member.displayName) }
                                )
                            }
                        }
                    }
                    OutlinedTextField(
                        value = userQuery,
                        onValueChange = {
                            userQuery = it
                            onSearchUsers(it)
                        },
                        label = { Text("Add registered members (@username)") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                    LazyColumn(modifier = Modifier.weight(1f)) {
                        items(searchResults, key = { it.uid }) { user ->
                            val isSelected = selectedMembers.any { it.uid == user.uid }
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clickable {
                                        selectedMembers = if (isSelected) {
                                            selectedMembers.filter { it.uid != user.uid }
                                        } else {
                                            selectedMembers + user
                                        }
                                    }
                                    .padding(vertical = 10.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                UserAvatar(name = user.displayName, photoThumbBase64 = user.photoThumb, size = 40.dp)
                                Spacer(modifier = Modifier.width(12.dp))
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(user.displayName, style = MaterialTheme.typography.titleSmall)
                                    Text("@${user.username}", style = MaterialTheme.typography.bodySmall)
                                }
                                if (isSelected) {
                                    Icon(Icons.Filled.Check, contentDescription = "Selected", tint = MaterialTheme.colorScheme.primary)
                                }
                            }
                        }
                    }
                    Button(
                        onClick = { onCreateGroup(groupName, description, selectedMembers) },
                        enabled = groupName.isNotBlank(),
                        modifier = Modifier.fillMaxWidth().height(52.dp).testTag("create_group_submit_button"),
                        shape = RoundedCornerShape(16.dp)
                    ) {
                        Icon(Icons.Filled.GroupAdd, contentDescription = null)
                        Spacer(modifier = Modifier.width(8.dp))
                        Text("Create Group (${selectedMembers.size + 1} members)")
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun GroupInfoScreen(
    myUid: String,
    group: Group?,
    members: List<GroupMember>,
    onBack: () -> Unit,
    onOpenMembers: () -> Unit,
    onStartGroupAudioCall: () -> Unit,
    onStartGroupVideoCall: () -> Unit,
    onUpdateSettings: (name: String, desc: String, adminOnlyMsg: Boolean, adminOnlyEdit: Boolean, allowInvites: Boolean) -> Unit,
    onLeaveGroup: () -> Unit,
    onDeleteGroup: () -> Unit
) {
    val clipboard = LocalClipboardManager.current
    var showQr by remember { mutableStateOf(false) }

    if (group == null) {
        Scaffold(topBar = { TopAppBar(title = { Text("Group Info") }, navigationIcon = { IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Filled.ArrowBack, null) } }) }) { p ->
            Column(modifier = Modifier.padding(p).padding(24.dp)) { Text("Loading group...") }
        }
        return
    }

    val isAdmin = myUid in group.adminUids
    val canEditInfo = isAdmin || !group.adminOnlyEditInfo
    var name by remember(group.name) { mutableStateOf(group.name) }
    var desc by remember(group.description) { mutableStateOf(group.description) }
    var adminOnlyMsg by remember(group.adminOnlyMessaging) { mutableStateOf(group.adminOnlyMessaging) }
    var adminOnlyEdit by remember(group.adminOnlyEditInfo) { mutableStateOf(group.adminOnlyEditInfo) }
    var allowInvites by remember(group.allowMemberInvites) { mutableStateOf(group.allowMemberInvites) }

    if (showQr) {
        val qrBmp = rememberQrBitmap("hello://join/${group.inviteCode}")
        AlertDialog(
            onDismissRequest = { showQr = false },
            title = { Text("Group QR Invite") },
            text = {
                Column(horizontalAlignment = Alignment.CenterHorizontally, modifier = Modifier.fillMaxWidth()) {
                    if (qrBmp != null) {
                        Image(bitmap = qrBmp, contentDescription = "Group QR code", modifier = Modifier.size(220.dp))
                    }
                    Spacer(modifier = Modifier.height(10.dp))
                    Text("Invite Code: ${group.inviteCode}", style = MaterialTheme.typography.titleMedium)
                }
            },
            confirmButton = { TextButton(onClick = { showQr = false }) { Text("Close") } }
        )
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("Group Info") },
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
                .verticalScroll(rememberScrollState())
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                UserAvatar(name = group.name, size = 64.dp, isGroup = true)
                Spacer(modifier = Modifier.width(14.dp))
                Column(modifier = Modifier.weight(1f)) {
                    Text(group.name, style = MaterialTheme.typography.headlineSmall)
                    Text("${group.memberUids.size} members", style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }

            Row(horizontalArrangement = Arrangement.spacedBy(10.dp), modifier = Modifier.fillMaxWidth()) {
                OutlinedButton(onClick = onStartGroupAudioCall, modifier = Modifier.weight(1f)) {
                    Icon(Icons.Filled.Call, null, modifier = Modifier.size(18.dp))
                    Spacer(modifier = Modifier.width(6.dp))
                    Text("Audio")
                }
                OutlinedButton(onClick = onStartGroupVideoCall, modifier = Modifier.weight(1f)) {
                    Icon(Icons.Filled.Videocam, null, modifier = Modifier.size(18.dp))
                    Spacer(modifier = Modifier.width(6.dp))
                    Text("Video")
                }
                OutlinedButton(onClick = onOpenMembers, modifier = Modifier.weight(1f)) {
                    Text("Members (${members.size})")
                }
            }

            Card(shape = RoundedCornerShape(16.dp)) {
                Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text("Invite Link & QR", style = MaterialTheme.typography.titleSmall)
                    Text("Code: ${group.inviteCode}", style = MaterialTheme.typography.bodyMedium)
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        AssistChip(
                            onClick = { clipboard.setText(AnnotatedString(group.inviteCode)) },
                            label = { Text("Copy Code") },
                            leadingIcon = { Icon(Icons.Filled.ContentCopy, null, modifier = Modifier.size(16.dp)) }
                        )
                        AssistChip(
                            onClick = { showQr = true },
                            label = { Text("Show QR Code") },
                            leadingIcon = { Icon(Icons.Filled.QrCode, null, modifier = Modifier.size(16.dp)) }
                        )
                    }
                }
            }

            OutlinedTextField(
                value = name,
                onValueChange = { name = it },
                enabled = canEditInfo,
                label = { Text("Group Name") },
                modifier = Modifier.fillMaxWidth()
            )
            OutlinedTextField(
                value = desc,
                onValueChange = { desc = it },
                enabled = canEditInfo,
                label = { Text("Group Description") },
                modifier = Modifier.fillMaxWidth()
            )

            if (isAdmin) {
                HorizontalDivider()
                Text("Group Permissions", style = MaterialTheme.typography.titleSmall)
                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                    Text("Only admins can send messages")
                    Switch(checked = adminOnlyMsg, onCheckedChange = { adminOnlyMsg = it })
                }
                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                    Text("Only admins can edit group info")
                    Switch(checked = adminOnlyEdit, onCheckedChange = { adminOnlyEdit = it })
                }
                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                    Text("Members can invite others")
                    Switch(checked = allowInvites, onCheckedChange = { allowInvites = it })
                }
            }

            if (canEditInfo) {
                Button(
                    onClick = { onUpdateSettings(name, desc, adminOnlyMsg, adminOnlyEdit, allowInvites) },
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text("Save Group Settings")
                }
            }

            HorizontalDivider()
            OutlinedButton(
                onClick = onLeaveGroup,
                modifier = Modifier.fillMaxWidth(),
                colors = ButtonDefaults.outlinedButtonColors(contentColor = MaterialTheme.colorScheme.error)
            ) {
                Icon(Icons.AutoMirrored.Filled.ExitToApp, null)
                Spacer(modifier = Modifier.width(8.dp))
                Text("Leave Group")
            }

            if (isAdmin) {
                OutlinedButton(
                    onClick = onDeleteGroup,
                    modifier = Modifier.fillMaxWidth(),
                    colors = ButtonDefaults.outlinedButtonColors(contentColor = MaterialTheme.colorScheme.error)
                ) {
                    Icon(Icons.Filled.Delete, null)
                    Spacer(modifier = Modifier.width(8.dp))
                    Text("Delete Group")
                }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun GroupMembersScreen(
    myUid: String,
    group: Group?,
    members: List<GroupMember>,
    searchResults: List<UserProfile>,
    onSearchUsers: (String) -> Unit,
    onAddMember: (UserProfile) -> Unit,
    onToggleAdmin: (uid: String, makeAdmin: Boolean) -> Unit,
    onRemoveMember: (uid: String) -> Unit,
    onBack: () -> Unit
) {
    val isAdmin = group != null && myUid in group.adminUids
    val canInvite = isAdmin || (group?.allowMemberInvites == true)
    var query by remember { mutableStateOf("") }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("Group Members (${members.size})") },
                navigationIcon = {
                    IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Filled.ArrowBack, "Back") }
                }
            )
        },
        contentWindowInsets = WindowInsets.safeDrawing
    ) { padding ->
        Column(modifier = Modifier.fillMaxSize().padding(padding).padding(16.dp)) {
            if (canInvite) {
                OutlinedTextField(
                    value = query,
                    onValueChange = {
                        query = it
                        onSearchUsers(it)
                    },
                    label = { Text("Add registered user by @username") },
                    leadingIcon = { Icon(Icons.Filled.PersonAdd, null) },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                if (query.isNotBlank()) {
                    searchResults.filter { r -> members.none { it.uid == r.uid } }.forEach { candidate ->
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable {
                                    onAddMember(candidate)
                                    query = ""
                                    onSearchUsers("")
                                }
                                .padding(vertical = 8.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            UserAvatar(name = candidate.displayName, size = 36.dp)
                            Spacer(modifier = Modifier.width(10.dp))
                            Text("${candidate.displayName} (@${candidate.username})", modifier = Modifier.weight(1f))
                            TextButton(onClick = { onAddMember(candidate) }) { Text("Add") }
                        }
                    }
                }
                Spacer(modifier = Modifier.height(8.dp))
            }

            LazyColumn(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                items(members, key = { it.uid }) { member ->
                    val memberIsAdmin = member.role == "ADMIN"
                    Card(shape = RoundedCornerShape(14.dp)) {
                        Row(
                            modifier = Modifier.fillMaxWidth().padding(12.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            UserAvatar(name = member.displayName, size = 42.dp)
                            Spacer(modifier = Modifier.width(12.dp))
                            Column(modifier = Modifier.weight(1f)) {
                                Text(member.displayName, style = MaterialTheme.typography.titleSmall)
                                Text("@${member.username} • ${member.role}", style = MaterialTheme.typography.bodySmall)
                            }
                            if (isAdmin && member.uid != myUid) {
                                TextButton(onClick = { onToggleAdmin(member.uid, !memberIsAdmin) }) {
                                    Text(if (memberIsAdmin) "Demote" else "Promote")
                                }
                                IconButton(onClick = { onRemoveMember(member.uid) }) {
                                    Icon(Icons.Filled.Delete, contentDescription = "Remove member", tint = MaterialTheme.colorScheme.error)
                                }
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
fun UserProfileScreen(
    profile: UserProfile?,
    isBlocked: Boolean,
    onBack: () -> Unit,
    onMessageClick: () -> Unit,
    onAudioCall: () -> Unit,
    onVideoCall: () -> Unit,
    onToggleBlock: () -> Unit,
    onReport: (reason: String, details: String) -> Unit
) {
    var showReport by remember { mutableStateOf(false) }

    if (showReport) {
        var reason by remember { mutableStateOf("") }
        var details by remember { mutableStateOf("") }
        AlertDialog(
            onDismissRequest = { showReport = false },
            title = { Text("Report ${profile?.displayName ?: "User"}") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(value = reason, onValueChange = { reason = it }, label = { Text("Reason") })
                    OutlinedTextField(value = details, onValueChange = { details = it }, label = { Text("Details") })
                }
            },
            confirmButton = {
                TextButton(
                    onClick = { onReport(reason, details); showReport = false },
                    enabled = reason.trim().length >= 3
                ) { Text("Submit") }
            },
            dismissButton = { TextButton(onClick = { showReport = false }) { Text("Cancel") } }
        )
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("Profile") },
                navigationIcon = { IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Filled.ArrowBack, "Back") } }
            )
        },
        contentWindowInsets = WindowInsets.safeDrawing
    ) { padding ->
        if (profile == null) {
            Column(modifier = Modifier.padding(padding).padding(24.dp)) {
                Text("User profile unavailable.")
            }
            return@Scaffold
        }
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding)
                .verticalScroll(rememberScrollState())
                .padding(24.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(16.dp)
        ) {
            UserAvatar(
                name = profile.displayName,
                photoThumbBase64 = profile.photoThumb,
                size = 96.dp,
                showOnlineDot = true,
                online = profile.online
            )
            Text(profile.displayName, style = MaterialTheme.typography.headlineSmall)
            Text("@${profile.username}", style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.primary)
            Text(
                text = if (profile.online) "Online now" else "Last seen ${formatTimeShort(profile.lastSeen?.toDate()?.time ?: 0L)}",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )

            Row(horizontalArrangement = Arrangement.spacedBy(10.dp), modifier = Modifier.fillMaxWidth()) {
                Button(onClick = onMessageClick, modifier = Modifier.weight(1f)) {
                    Icon(Icons.Filled.Chat, null, modifier = Modifier.size(18.dp))
                    Spacer(modifier = Modifier.width(6.dp))
                    Text("Message")
                }
                OutlinedButton(onClick = onAudioCall, modifier = Modifier.weight(1f)) {
                    Icon(Icons.Filled.Call, null, modifier = Modifier.size(18.dp))
                    Spacer(modifier = Modifier.width(6.dp))
                    Text("Audio")
                }
                OutlinedButton(onClick = onVideoCall, modifier = Modifier.weight(1f)) {
                    Icon(Icons.Filled.Videocam, null, modifier = Modifier.size(18.dp))
                    Spacer(modifier = Modifier.width(6.dp))
                    Text("Video")
                }
            }

            Card(modifier = Modifier.fillMaxWidth(), shape = RoundedCornerShape(16.dp)) {
                Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text("About", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.primary)
                    Text(profile.about, style = MaterialTheme.typography.bodyLarge)
                }
            }

            Card(modifier = Modifier.fillMaxWidth(), shape = RoundedCornerShape(16.dp)) {
                Row(modifier = Modifier.padding(16.dp), verticalAlignment = Alignment.CenterVertically) {
                    Icon(Icons.Filled.Shield, null, tint = MaterialTheme.colorScheme.primary)
                    Spacer(modifier = Modifier.width(12.dp))
                    Column {
                        Text("End-to-End Encryption Key", style = MaterialTheme.typography.labelMedium)
                        Text(
                            profile.publicIdentityKey.take(32) + "...",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
            }

            OutlinedButton(
                onClick = onToggleBlock,
                modifier = Modifier.fillMaxWidth(),
                colors = ButtonDefaults.outlinedButtonColors(contentColor = MaterialTheme.colorScheme.error)
            ) {
                Icon(Icons.Filled.Block, null)
                Spacer(modifier = Modifier.width(8.dp))
                Text(if (isBlocked) "Unblock User" else "Block User")
            }

            OutlinedButton(
                onClick = { showReport = true },
                modifier = Modifier.fillMaxWidth(),
                colors = ButtonDefaults.outlinedButtonColors(contentColor = MaterialTheme.colorScheme.error)
            ) {
                Icon(Icons.Filled.Report, null)
                Spacer(modifier = Modifier.width(8.dp))
                Text("Report User")
            }
        }
    }
}
