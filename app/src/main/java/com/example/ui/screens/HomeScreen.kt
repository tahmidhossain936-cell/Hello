package com.example.ui.screens

import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.combinedClickable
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
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Archive
import androidx.compose.material.icons.filled.Call
import androidx.compose.material.icons.filled.Chat
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.GroupAdd
import androidx.compose.material.icons.filled.NotificationsOff
import androidx.compose.material.icons.filled.PushPin
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.Update
import androidx.compose.material.icons.outlined.Call
import androidx.compose.material.icons.outlined.Chat
import androidx.compose.material.icons.outlined.Settings
import androidx.compose.material.icons.outlined.Update
import androidx.compose.material3.Badge
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FloatingActionButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SmallFloatingActionButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.R
import com.example.core.firestore.UiState
import com.example.data.model.ChatListItem
import com.example.data.model.P2PTransfer
import com.example.data.model.TransferStatus
import com.example.data.model.UserProfile
import com.example.ui.components.EmptyStateView
import com.example.ui.components.UserAvatar
import com.example.ui.components.formatFileSize
import com.example.ui.components.formatTimeShort

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun HomeScaffold(
    selectedTab: Int,
    onSelectTab: (Int) -> Unit,
    chatsContent: @Composable (PaddingValues) -> Unit,
    updatesContent: @Composable (PaddingValues) -> Unit,
    callsContent: @Composable (PaddingValues) -> Unit,
    settingsContent: @Composable (PaddingValues) -> Unit
) {
    Scaffold(
        contentWindowInsets = WindowInsets.safeDrawing,
        bottomBar = {
            NavigationBar(windowInsets = WindowInsets.navigationBars) {
                NavigationBarItem(
                    selected = selectedTab == 0,
                    onClick = { onSelectTab(0) },
                    icon = {
                        Icon(
                            if (selectedTab == 0) Icons.Filled.Chat else Icons.Outlined.Chat,
                            contentDescription = "Chats"
                        )
                    },
                    label = { Text("Chats") },
                    modifier = Modifier.testTag("nav_tab_chats")
                )
                NavigationBarItem(
                    selected = selectedTab == 1,
                    onClick = { onSelectTab(1) },
                    icon = {
                        Icon(
                            if (selectedTab == 1) Icons.Filled.Update else Icons.Outlined.Update,
                            contentDescription = "Updates"
                        )
                    },
                    label = { Text("Updates") },
                    modifier = Modifier.testTag("nav_tab_updates")
                )
                NavigationBarItem(
                    selected = selectedTab == 2,
                    onClick = { onSelectTab(2) },
                    icon = {
                        Icon(
                            if (selectedTab == 2) Icons.Filled.Call else Icons.Outlined.Call,
                            contentDescription = "Calls"
                        )
                    },
                    label = { Text("Calls") },
                    modifier = Modifier.testTag("nav_tab_calls")
                )
                NavigationBarItem(
                    selected = selectedTab == 3,
                    onClick = { onSelectTab(3) },
                    icon = {
                        Icon(
                            if (selectedTab == 3) Icons.Filled.Settings else Icons.Outlined.Settings,
                            contentDescription = "Settings"
                        )
                    },
                    label = { Text("Settings") },
                    modifier = Modifier.testTag("nav_tab_settings")
                )
            }
        }
    ) { padding ->
        when (selectedTab) {
            0 -> chatsContent(padding)
            1 -> updatesContent(padding)
            2 -> callsContent(padding)
            else -> settingsContent(padding)
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class, ExperimentalFoundationApi::class)
@Composable
fun ChatsTabContent(
    modifier: Modifier = Modifier,
    myUid: String,
    chatsState: UiState<List<ChatListItem>>,
    userSearchResults: List<UserProfile>,
    isSearchingUsers: Boolean,
    userSearchError: String?,
    incomingTransfers: List<P2PTransfer>,
    onSearchUsers: (String) -> Unit,
    onOpenUserChat: (UserProfile) -> Unit,
    onOpenChatItem: (ChatListItem) -> Unit,
    onCreateGroupClick: () -> Unit,
    onTogglePin: (ChatListItem) -> Unit,
    onToggleArchive: (ChatListItem) -> Unit,
    onToggleMute: (ChatListItem) -> Unit,
    onAcceptTransfer: (P2PTransfer) -> Unit
) {
    var searchMode by rememberSaveable { mutableStateOf(false) }
    var searchQuery by rememberSaveable { mutableStateOf("") }
    var filterMode by rememberSaveable { mutableIntStateOf(0) } // 0=All, 1=Unread, 2=Archived

    val pendingTransfers = remember(incomingTransfers, myUid) {
        incomingTransfers.filter { it.receiverId == myUid && it.status == TransferStatus.OFFERED.name }
    }

    Box(modifier = modifier.fillMaxSize()) {
        Column(modifier = Modifier.fillMaxSize()) {
            TopAppBar(
                title = {
                    if (searchMode) {
                        OutlinedTextField(
                            value = searchQuery,
                            onValueChange = {
                                searchQuery = it
                                onSearchUsers(it)
                            },
                            placeholder = { Text("Search chats, @username, or +phone") },
                            singleLine = true,
                            modifier = Modifier
                                .fillMaxWidth()
                                .testTag("home_search_input")
                        )
                    } else {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Image(
                                painter = painterResource(id = R.drawable.ic_hello_logo),
                                contentDescription = "Hello logo",
                                modifier = Modifier
                                    .size(34.dp)
                                    .clip(RoundedCornerShape(9.dp)),
                                contentScale = ContentScale.Crop
                            )
                            Spacer(modifier = Modifier.width(10.dp))
                            Text(
                                text = "Hello",
                                style = MaterialTheme.typography.headlineMedium,
                                fontWeight = FontWeight.Bold
                            )
                        }
                    }
                },
                actions = {
                    IconButton(
                        onClick = {
                            searchMode = !searchMode
                            if (!searchMode) {
                                searchQuery = ""
                                onSearchUsers("")
                            }
                        },
                        modifier = Modifier.testTag("home_search_button")
                    ) {
                        Icon(
                            if (searchMode) Icons.Filled.Close else Icons.Filled.Search,
                            contentDescription = "Search users and chats"
                        )
                    }
                    IconButton(
                        onClick = onCreateGroupClick,
                        modifier = Modifier.testTag("new_group_topbar_button")
                    ) {
                        Icon(Icons.Filled.GroupAdd, contentDescription = "New group")
                    }
                }
            )

            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 4.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                FilterChip(selected = filterMode == 0, onClick = { filterMode = 0 }, label = { Text("All") })
                FilterChip(selected = filterMode == 1, onClick = { filterMode = 1 }, label = { Text("Unread") })
                FilterChip(selected = filterMode == 2, onClick = { filterMode = 2 }, label = { Text("Archived") })
            }

            if (pendingTransfers.isNotEmpty()) {
                val first = pendingTransfers.first()
                Card(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp, vertical = 6.dp),
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.primaryContainer)
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(12.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = "Incoming P2P File: ${first.fileName}",
                                style = MaterialTheme.typography.labelLarge
                            )
                            Text(
                                text = "${formatFileSize(first.fileSize)} • Direct device-to-device",
                                style = MaterialTheme.typography.bodySmall
                            )
                        }
                        TextButton(onClick = { onAcceptTransfer(first) }) {
                            Text("Accept")
                        }
                    }
                }
            }

            if (searchQuery.isNotBlank()) {
                Text(
                    text = "Registered Hello Users",
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.padding(horizontal = 16.dp, vertical = 6.dp)
                )
                if (isSearchingUsers) {
                    Box(modifier = Modifier.fillMaxWidth().padding(12.dp), contentAlignment = Alignment.Center) {
                        CircularProgressIndicator(modifier = Modifier.size(22.dp))
                    }
                } else if (!userSearchError.isNullOrBlank()) {
                    Text(
                        text = userSearchError,
                        color = MaterialTheme.colorScheme.error,
                        style = MaterialTheme.typography.bodySmall,
                        modifier = Modifier.padding(horizontal = 16.dp)
                    )
                } else if (userSearchResults.isEmpty()) {
                    Text(
                        text = "No registered users matching \"$searchQuery\"",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(horizontal = 16.dp, vertical = 4.dp)
                    )
                } else {
                    userSearchResults.forEach { user ->
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .combinedClickable(onClick = { onOpenUserChat(user) })
                                .padding(horizontal = 16.dp, vertical = 10.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            UserAvatar(
                                name = user.displayName,
                                photoThumbBase64 = user.photoThumb,
                                showOnlineDot = true,
                                online = user.online
                            )
                            Spacer(modifier = Modifier.width(12.dp))
                            Column(modifier = Modifier.weight(1f)) {
                                Text(user.displayName, style = MaterialTheme.typography.titleMedium)
                                Text(
                                    "@${user.username} • ${user.about}",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                            TextButton(onClick = { onOpenUserChat(user) }) { Text("Chat") }
                        }
                    }
                }
            }

            when (chatsState) {
                is UiState.Loading -> {
                    Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                        CircularProgressIndicator()
                    }
                }
                is UiState.Error -> {
                    EmptyStateView(
                        title = "Unable to load chats",
                        subtitle = chatsState.message
                    )
                }
                is UiState.Success -> {
                    val items = chatsState.data.filter { item ->
                        val matchesQuery = searchQuery.isBlank() ||
                            item.title.contains(searchQuery, ignoreCase = true) ||
                            item.subtitle.contains(searchQuery, ignoreCase = true)
                        val matchesFilter = when (filterMode) {
                            1 -> !item.archived && item.unreadCount > 0L
                            2 -> item.archived
                            else -> !item.archived
                        }
                        matchesQuery && matchesFilter
                    }

                    if (items.isEmpty()) {
                        EmptyStateView(
                            title = "No conversations yet. Start a new chat.",
                            subtitle = "Search for a registered user by @username or phone number to start an encrypted conversation.",
                            modifier = Modifier.weight(1f),
                            illustration = {
                                Image(
                                    painter = painterResource(id = R.drawable.img_empty_chats_1796384677079),
                                    contentDescription = "No conversations illustration",
                                    modifier = Modifier
                                        .size(180.dp)
                                        .clip(RoundedCornerShape(20.dp)),
                                    contentScale = ContentScale.Crop
                                )
                            }
                        )
                    } else {
                        LazyColumn(
                            modifier = Modifier.fillMaxSize(),
                            contentPadding = PaddingValues(bottom = 96.dp)
                        ) {
                            items(items, key = { it.chatId }) { item ->
                                var menuExpanded by remember { mutableStateOf(false) }
                                Box {
                                    Row(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .combinedClickable(
                                                onClick = { onOpenChatItem(item) },
                                                onLongClick = { menuExpanded = true }
                                            )
                                            .padding(horizontal = 16.dp, vertical = 12.dp)
                                            .testTag("chat_item_${item.chatId}"),
                                        verticalAlignment = Alignment.CenterVertically
                                    ) {
                                        UserAvatar(
                                            name = item.title,
                                            photoThumbBase64 = item.photoThumb,
                                            size = 52.dp,
                                            showOnlineDot = !item.isGroup,
                                            online = item.online,
                                            isGroup = item.isGroup
                                        )
                                        Spacer(modifier = Modifier.width(14.dp))
                                        Column(modifier = Modifier.weight(1f)) {
                                            Row(
                                                modifier = Modifier.fillMaxWidth(),
                                                horizontalArrangement = Arrangement.SpaceBetween,
                                                verticalAlignment = Alignment.CenterVertically
                                            ) {
                                                Text(
                                                    text = item.title,
                                                    style = MaterialTheme.typography.titleMedium,
                                                    maxLines = 1,
                                                    overflow = TextOverflow.Ellipsis,
                                                    modifier = Modifier.weight(1f)
                                                )
                                                Text(
                                                    text = formatTimeShort(item.lastMessageAtMillis),
                                                    style = MaterialTheme.typography.labelSmall,
                                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                                )
                                            }
                                            Spacer(modifier = Modifier.height(4.dp))
                                            Row(
                                                modifier = Modifier.fillMaxWidth(),
                                                verticalAlignment = Alignment.CenterVertically
                                            ) {
                                                Text(
                                                    text = item.subtitle,
                                                    style = MaterialTheme.typography.bodyMedium,
                                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                                    maxLines = 1,
                                                    overflow = TextOverflow.Ellipsis,
                                                    modifier = Modifier.weight(1f)
                                                )
                                                if (item.pinned) {
                                                    Icon(
                                                        Icons.Filled.PushPin,
                                                        contentDescription = "Pinned",
                                                        modifier = Modifier.size(16.dp).padding(start = 4.dp),
                                                        tint = MaterialTheme.colorScheme.primary
                                                    )
                                                }
                                                if (item.muted) {
                                                    Icon(
                                                        Icons.Filled.NotificationsOff,
                                                        contentDescription = "Muted",
                                                        modifier = Modifier.size(16.dp).padding(start = 4.dp),
                                                        tint = MaterialTheme.colorScheme.onSurfaceVariant
                                                    )
                                                }
                                                if (item.unreadCount > 0) {
                                                    Spacer(modifier = Modifier.width(6.dp))
                                                    Badge { Text(item.unreadCount.toString()) }
                                                }
                                            }
                                        }
                                    }

                                    DropdownMenu(
                                        expanded = menuExpanded,
                                        onDismissRequest = { menuExpanded = false }
                                    ) {
                                        DropdownMenuItem(
                                            text = { Text(if (item.pinned) "Unpin chat" else "Pin chat") },
                                            leadingIcon = { Icon(Icons.Filled.PushPin, contentDescription = null) },
                                            onClick = { menuExpanded = false; onTogglePin(item) }
                                        )
                                        DropdownMenuItem(
                                            text = { Text(if (item.muted) "Unmute notifications" else "Mute notifications") },
                                            leadingIcon = { Icon(Icons.Filled.NotificationsOff, contentDescription = null) },
                                            onClick = { menuExpanded = false; onToggleMute(item) }
                                        )
                                        DropdownMenuItem(
                                            text = { Text(if (item.archived) "Unarchive chat" else "Archive chat") },
                                            leadingIcon = { Icon(Icons.Filled.Archive, contentDescription = null) },
                                            onClick = { menuExpanded = false; onToggleArchive(item) }
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }

        Column(
            modifier = Modifier
                .align(Alignment.BottomEnd)
                .padding(16.dp),
            horizontalAlignment = Alignment.End,
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            SmallFloatingActionButton(
                onClick = onCreateGroupClick,
                containerColor = MaterialTheme.colorScheme.secondaryContainer,
                modifier = Modifier.testTag("fab_new_group")
            ) {
                Icon(Icons.Filled.GroupAdd, contentDescription = "New group")
            }
            FloatingActionButton(
                onClick = { searchMode = true },
                modifier = Modifier.testTag("fab_new_chat")
            ) {
                Icon(Icons.Filled.Add, contentDescription = "New chat")
            }
        }
    }
}
