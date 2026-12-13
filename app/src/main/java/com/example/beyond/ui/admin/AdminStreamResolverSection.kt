package com.example.beyond.ui.admin

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.ArrowDownward
import androidx.compose.material.icons.rounded.ArrowUpward
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.Edit
import androidx.compose.material.icons.rounded.ExpandLess
import androidx.compose.material.icons.rounded.ExpandMore
import androidx.compose.material.icons.rounded.Language
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.Sync
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import coil.compose.AsyncImage
import com.example.beyond.business.BeyondBusinessViewModel
import com.example.live.data.models.ResolverChannelItem
import com.example.live.data.models.ResolverPlaylistOption
import com.example.live.data.models.ResolverRefreshHistoryItem
import com.example.live.data.models.ResolverServerItem
import com.example.live.data.models.ResolverServerPageInput
import java.util.Locale

private enum class ResolverFilterMode(val label: String) {
    ALL("All"),
    NEEDS_REFRESH("Needs Refresh"),
    FAILED("Failed"),
    WORKING("Working")
}

private data class ServerDraftRow(
    val existingId: String? = null,
    val label: String,
    val pageUrl: String,
    val isEnabled: Boolean = true,
    val autoFallbackEnabled: Boolean = true
)

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun AdminStreamResolverSection(
    businessViewModel: BeyondBusinessViewModel,
    overviewOverride: com.example.live.data.models.ResolverDashboardOverview? = null
) {
    val cs = MaterialTheme.colorScheme
    val liveOverview by businessViewModel.resolverOverview.collectAsState()
    val overview = overviewOverride ?: liveOverview
    val isBusy by businessViewModel.isResolverBusy.collectAsState()
    val statusMsg by businessViewModel.statusMessage.collectAsState()

    var filterMode by rememberSaveable { mutableStateOf(ResolverFilterMode.ALL) }
    var searchQuery by rememberSaveable { mutableStateOf("") }
    var expandedChannelIds by remember { mutableStateOf<Set<String>>(emptySet()) }
    var showFailuresOnlyHistory by rememberSaveable { mutableStateOf(false) }

    var showChannelEditorDialog by remember { mutableStateOf(false) }
    var editingChannel by remember { mutableStateOf<ResolverChannelItem?>(null) }
    var quickAddServerTarget by remember { mutableStateOf<ResolverChannelItem?>(null) }

    LaunchedEffect(overviewOverride == null) {
        if (overviewOverride == null) {
            businessViewModel.loadResolverOverview()
        }
    }

    val filteredChannels = remember(overview.channels, filterMode, searchQuery) {
        val q = searchQuery.trim().lowercase(Locale.US)
        overview.channels.filter { ch ->
            val qMatch = q.isBlank() ||
                ch.name.lowercase(Locale.US).contains(q) ||
                ch.channelKey.lowercase(Locale.US).contains(q)
            val modeMatch = when (filterMode) {
                ResolverFilterMode.ALL -> true
                ResolverFilterMode.NEEDS_REFRESH -> ch.servers.any { it.needsRefresh }
                ResolverFilterMode.FAILED -> ch.servers.any {
                    it.healthStatus.equals("UNAVAILABLE", ignoreCase = true) ||
                        it.healthStatus.equals("HTML_PAGE", ignoreCase = true) ||
                        it.consecutiveFailures > 0
                }
                ResolverFilterMode.WORKING -> ch.servers.any {
                    it.healthStatus.equals("WORKING", ignoreCase = true)
                }
            }
            qMatch && modeMatch
        }
    }

    val displayedHistory = remember(overview.recentHistory, overview.recentFailures, showFailuresOnlyHistory) {
        if (showFailuresOnlyHistory) overview.recentFailures else overview.recentHistory
    }

    LazyColumn(
        modifier = Modifier
            .fillMaxSize()
            .testTag("admin_stream_resolver_section"),
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        // Header + Primary "Add Channel" CTA + Refresh All
        item {
            Surface(
                shape = RoundedCornerShape(18.dp),
                color = Color(0xFF14B8A6).copy(alpha = 0.13f),
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(
                    modifier = Modifier.padding(14.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(10.dp),
                            modifier = Modifier.weight(1f)
                        ) {
                            Box(
                                modifier = Modifier
                                    .size(42.dp)
                                    .clip(RoundedCornerShape(12.dp))
                                    .background(Color(0xFF14B8A6)),
                                contentAlignment = Alignment.Center
                            ) {
                                Icon(Icons.Rounded.Sync, contentDescription = null, tint = Color.White)
                            }
                            Column {
                                Text(
                                    text = "Beyond Sync",
                                    fontWeight = FontWeight.ExtraBold,
                                    fontSize = 16.sp,
                                    color = cs.onSurface
                                )
                                Text(
                                    text = "Add channels & website server pages. Beyond inspects links, extracts headers, and re-syncs silently when users tap Try Again.",
                                    fontSize = 11.5.sp,
                                    color = cs.onSurfaceVariant,
                                    lineHeight = 15.sp
                                )
                            }
                        }
                        if (isBusy) {
                            CircularProgressIndicator(modifier = Modifier.size(20.dp), strokeWidth = 2.dp)
                        }
                    }

                    // Prominent Add Channel button first
                    Button(
                        onClick = {
                            editingChannel = null
                            showChannelEditorDialog = true
                        },
                        enabled = !isBusy,
                        colors = ButtonDefaults.buttonColors(containerColor = Color(0xFF0D9488)),
                        shape = RoundedCornerShape(12.dp),
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(48.dp)
                            .testTag("resolver_add_channel_button")
                    ) {
                        Icon(Icons.Rounded.Add, contentDescription = null, modifier = Modifier.size(20.dp))
                        Spacer(Modifier.width(6.dp))
                        Text("Add Channel & Website Servers", fontWeight = FontWeight.ExtraBold)
                    }

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        OutlinedButton(
                            onClick = { businessViewModel.refreshAllResolverServers() },
                            enabled = !isBusy,
                            modifier = Modifier
                                .weight(1f)
                                .height(44.dp)
                                .testTag("resolver_refresh_all_button")
                        ) {
                            Icon(Icons.Rounded.Refresh, contentDescription = null, modifier = Modifier.size(16.dp))
                            Spacer(Modifier.width(6.dp))
                            Text("Re-Inspect All", fontWeight = FontWeight.Bold, fontSize = 12.5.sp)
                        }
                        OutlinedButton(
                            onClick = { businessViewModel.loadResolverOverview() },
                            enabled = !isBusy,
                            modifier = Modifier
                                .height(44.dp)
                                .testTag("resolver_reload_overview_button")
                        ) {
                            Text("Reload", fontSize = 12.5.sp)
                        }
                    }

                    if (!statusMsg.isNullOrBlank()) {
                        Text(
                            text = statusMsg.orEmpty(),
                            color = cs.primary,
                            fontSize = 12.sp,
                            fontWeight = FontWeight.SemiBold
                        )
                    }
                }
            }
        }

        // Summary Metrics Grid
        item {
            val st = overview.stats
            FlowRow(
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("resolver_stats_grid"),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                ResolverMetricTile("Channels", st.totalChannels.toString(), cs.primary)
                ResolverMetricTile("Server Pages", st.totalServers.toString(), Color(0xFF0EA5E9))
                ResolverMetricTile("Working", st.workingServers.toString(), Color(0xFF22C55E))
                ResolverMetricTile("Failed", st.failedServers.toString(), Color(0xFFEF4444))
                ResolverMetricTile("Needs Sync", st.needingRefresh.toString(), Color(0xFFF59E0B))
                ResolverMetricTile("Active Jobs", st.activeJobsCount.toString(), Color(0xFF8B5CF6))
            }
            if (!st.lastSuccessfulRefreshAt.isNullOrBlank()) {
                Text(
                    text = "Last successful inspection: ${st.lastSuccessfulRefreshAt}",
                    color = cs.onSurfaceVariant,
                    fontSize = 11.5.sp,
                    modifier = Modifier.padding(top = 6.dp)
                )
            }
        }

        // Filter Chips + Search
        item {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(
                    value = searchQuery,
                    onValueChange = { searchQuery = it },
                    placeholder = { Text("Search channels or server links...") },
                    leadingIcon = { Icon(Icons.Rounded.Search, contentDescription = null) },
                    singleLine = true,
                    shape = RoundedCornerShape(14.dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("resolver_search_input")
                )
                Row(
                    modifier = Modifier.horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    ResolverFilterMode.entries.forEach { mode ->
                        FilterChip(
                            selected = filterMode == mode,
                            onClick = { filterMode = mode },
                            label = { Text(mode.label, fontSize = 12.sp) }
                        )
                    }
                }
            }
        }

        // Channels + Server Website Pages Cards
        if (filteredChannels.isEmpty()) {
            item {
                Surface(
                    shape = RoundedCornerShape(14.dp),
                    color = cs.surfaceContainer,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(
                        modifier = Modifier.padding(16.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Text(
                            text = if (overview.channels.isEmpty()) {
                                "No channels in Beyond Sync yet. Tap \"Add Channel & Website Servers\" above to add a channel (like beIN Sports 1) and paste its streaming website pages."
                            } else {
                                "No channels match your active filter."
                            },
                            color = cs.onSurfaceVariant,
                            fontSize = 13.sp
                        )
                    }
                }
            }
        } else {
            items(filteredChannels, key = { it.id }) { ch ->
                val expanded = ch.id in expandedChannelIds || filteredChannels.size <= 3
                ResolverChannelCard(
                    channel = ch,
                    expanded = expanded,
                    isBusy = isBusy,
                    onToggleExpand = {
                        expandedChannelIds = if (ch.id in expandedChannelIds) {
                            expandedChannelIds - ch.id
                        } else {
                            expandedChannelIds + ch.id
                        }
                    },
                    onEditChannel = {
                        editingChannel = ch
                        showChannelEditorDialog = true
                    },
                    onQuickAddServer = { quickAddServerTarget = ch },
                    onDeleteChannel = { businessViewModel.deleteResolverChannel(ch.id, ch.name) },
                    onTestServer = { srv -> businessViewModel.testResolverServer(srv.id) },
                    onRefreshServer = { srv -> businessViewModel.refreshResolverServer(srv.id) },
                    onDeleteServer = { srv -> businessViewModel.deleteResolverServer(srv.id) },
                    onToggleEnabled = { srv, enabled ->
                        businessViewModel.updateResolverServerConfig(srv.id, isEnabled = enabled)
                    },
                    onToggleAutoFallback = { srv, enabled ->
                        businessViewModel.updateResolverServerConfig(srv.id, autoFallbackEnabled = enabled)
                    },
                    onMovePriority = { srv, nextOrder ->
                        businessViewModel.updateResolverServerConfig(srv.id, priorityOrder = nextOrder)
                    }
                )
            }
        }

        // Refresh History & Failures Section
        item {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = "Inspection History (${displayedHistory.size})",
                        fontWeight = FontWeight.ExtraBold,
                        fontSize = 14.5.sp
                    )
                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        FilterChip(
                            selected = !showFailuresOnlyHistory,
                            onClick = { showFailuresOnlyHistory = false },
                            label = { Text("All", fontSize = 11.sp) }
                        )
                        FilterChip(
                            selected = showFailuresOnlyHistory,
                            onClick = { showFailuresOnlyHistory = true },
                            label = { Text("Failures (${overview.recentFailures.size})", fontSize = 11.sp) }
                        )
                    }
                }
            }
        }

        if (displayedHistory.isNotEmpty()) {
            items(displayedHistory.take(25), key = { it.id }) { h ->
                ResolverHistoryRow(item = h)
            }
        }
    }

    if (showChannelEditorDialog) {
        AddOrEditResolverChannelDialog(
            existingChannel = editingChannel,
            playlists = overview.playlists,
            isBusy = isBusy,
            onDismiss = { showChannelEditorDialog = false },
            onSave = { name, logoUrl, categoryName, servers, playlistId, playlistName ->
                businessViewModel.saveResolverChannelWithPages(
                    channelId = editingChannel?.id,
                    name = name,
                    logoUrl = logoUrl,
                    categoryName = categoryName,
                    servers = servers,
                    playlistId = playlistId,
                    playlistName = playlistName
                ) { ok, _ ->
                    if (ok) {
                        showChannelEditorDialog = false
                    }
                }
            }
        )
    }

    quickAddServerTarget?.let { target ->
        QuickAddServerPageDialog(
            channel = target,
            isBusy = isBusy,
            onDismiss = { quickAddServerTarget = null },
            onSave = { label, pageUrl ->
                businessViewModel.addResolverServerPage(
                    channelId = target.id,
                    label = label,
                    pageUrl = pageUrl
                ) { ok, _ ->
                    if (ok) {
                        quickAddServerTarget = null
                    }
                }
            }
        )
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun AddOrEditResolverChannelDialog(
    existingChannel: ResolverChannelItem?,
    playlists: List<ResolverPlaylistOption>,
    isBusy: Boolean,
    onDismiss: () -> Unit,
    onSave: (
        name: String,
        logoUrl: String,
        categoryName: String,
        servers: List<ResolverServerPageInput>,
        playlistId: String?,
        playlistName: String?
    ) -> Unit
) {
    val cs = MaterialTheme.colorScheme
    var channelName by remember(existingChannel?.id) { mutableStateOf(existingChannel?.name.orEmpty()) }
    var logoUrl by remember(existingChannel?.id) { mutableStateOf(existingChannel?.logoUrl.orEmpty()) }
    var categoryName by remember(existingChannel?.id) { mutableStateOf(existingChannel?.categoryName ?: "Sports") }

    // Playlist linkage options: null = Live TV only; "Beyond Streams" or existing playlist ID
    var selectedPlaylistMode by remember(existingChannel?.id) { mutableStateOf("BEYOND_STREAMS") }
    var selectedPlaylistId by remember(existingChannel?.id) { mutableStateOf<String?>(null) }
    var customPlaylistName by remember(existingChannel?.id) { mutableStateOf("Beyond Streams") }

    val serverDrafts = remember(existingChannel?.id) {
        mutableStateListOf<ServerDraftRow>().apply {
            val existing = existingChannel?.servers?.sortedBy { it.priorityOrder }.orEmpty()
            if (existing.isNotEmpty()) {
                existing.forEachIndexed { idx, s ->
                    add(
                        ServerDraftRow(
                            existingId = s.id,
                            label = s.label.ifBlank { "Server ${idx + 1}" },
                            pageUrl = s.streamUrl,
                            isEnabled = s.isEnabled,
                            autoFallbackEnabled = s.autoFallbackEnabled
                        )
                    )
                }
            } else {
                add(ServerDraftRow(label = "Server 1", pageUrl = ""))
            }
        }
    }
    var localError by remember { mutableStateOf<String?>(null) }

    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false)
    ) {
        Surface(
            color = cs.surface,
            shape = RoundedCornerShape(22.dp),
            tonalElevation = 6.dp,
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 20.dp)
                .testTag("resolver_add_channel_dialog")
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(18.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Text(
                    text = if (existingChannel == null) "Add Channel to Beyond Sync" else "Edit ${existingChannel.name}",
                    fontWeight = FontWeight.ExtraBold,
                    fontSize = 17.sp,
                    color = cs.onSurface
                )

                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(max = 460.dp)
                        .verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Text(
                        text = "Paste the streaming website page links for each server (NOT raw .m3u8 links). Beyond inspects the page to extract the stream URL + headers automatically.",
                        fontSize = 11.5.sp,
                        color = cs.onSurfaceVariant,
                        lineHeight = 15.sp
                    )

                    OutlinedTextField(
                        value = channelName,
                        onValueChange = {
                            channelName = it
                            localError = null
                        },
                        label = { Text("Channel Name (e.g. beIN Sports 1)") },
                        singleLine = true,
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("resolver_channel_name_input")
                    )

                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        OutlinedTextField(
                            value = categoryName,
                            onValueChange = { categoryName = it },
                            label = { Text("Category") },
                            singleLine = true,
                            modifier = Modifier.weight(1f)
                        )
                        OutlinedTextField(
                            value = logoUrl,
                            onValueChange = { logoUrl = it },
                            label = { Text("Logo URL (opt.)") },
                            singleLine = true,
                            modifier = Modifier
                                .weight(1f)
                                .testTag("resolver_channel_logo_input")
                        )
                    }

                    // Quick playlist publishing selector
                    Text(
                        text = "Also Publish to Playlist",
                        fontSize = 12.sp,
                        fontWeight = FontWeight.Bold,
                        color = cs.onSurface
                    )
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        FilterChip(
                            selected = selectedPlaylistMode == "BEYOND_STREAMS",
                            onClick = {
                                selectedPlaylistMode = "BEYOND_STREAMS"
                                selectedPlaylistId = null
                            },
                            label = { Text("Beyond Streams", fontSize = 11.sp) }
                        )
                        FilterChip(
                            selected = selectedPlaylistMode == "NONE",
                            onClick = {
                                selectedPlaylistMode = "NONE"
                                selectedPlaylistId = null
                            },
                            label = { Text("Live TV Only", fontSize = 11.sp) }
                        )
                        playlists.take(6).forEach { pl ->
                            FilterChip(
                                selected = selectedPlaylistMode == "EXISTING" && selectedPlaylistId == pl.id,
                                onClick = {
                                    selectedPlaylistMode = "EXISTING"
                                    selectedPlaylistId = pl.id
                                },
                                label = { Text(pl.name, fontSize = 11.sp, maxLines = 1, overflow = TextOverflow.Ellipsis) }
                            )
                        }
                    }
                    if (selectedPlaylistMode == "BEYOND_STREAMS") {
                        OutlinedTextField(
                            value = customPlaylistName,
                            onValueChange = { customPlaylistName = it },
                            label = { Text("Playlist Name") },
                            singleLine = true,
                            modifier = Modifier.fillMaxWidth()
                        )
                    }

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = "Server Website Pages (${serverDrafts.size})",
                            fontWeight = FontWeight.ExtraBold,
                            fontSize = 13.sp,
                            color = Color(0xFF0D9488)
                        )
                        TextButton(
                            onClick = {
                                serverDrafts.add(
                                    ServerDraftRow(
                                        label = "Server ${serverDrafts.size + 1}",
                                        pageUrl = ""
                                    )
                                )
                            },
                            modifier = Modifier.testTag("resolver_dialog_add_server_button")
                        ) {
                            Icon(Icons.Rounded.Add, contentDescription = null, modifier = Modifier.size(16.dp))
                            Spacer(Modifier.width(4.dp))
                            Text("Add Server Page", fontWeight = FontWeight.Bold, fontSize = 12.sp)
                        }
                    }

                    serverDrafts.forEachIndexed { idx, srv ->
                        Surface(
                            shape = RoundedCornerShape(12.dp),
                            color = cs.surfaceContainerHigh,
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Column(
                                modifier = Modifier.padding(10.dp),
                                verticalArrangement = Arrangement.spacedBy(6.dp)
                            ) {
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.SpaceBetween
                                ) {
                                    OutlinedTextField(
                                        value = srv.label,
                                        onValueChange = { nextLabel ->
                                            serverDrafts[idx] = srv.copy(label = nextLabel)
                                        },
                                        label = { Text("Server Label") },
                                        singleLine = true,
                                        modifier = Modifier.weight(1f)
                                    )
                                    if (serverDrafts.size > 1) {
                                        IconButton(
                                            onClick = { serverDrafts.removeAt(idx) }
                                        ) {
                                            Icon(
                                                Icons.Rounded.Close,
                                                contentDescription = "Remove server",
                                                tint = Color(0xFFEF4444)
                                            )
                                        }
                                    }
                                }
                                OutlinedTextField(
                                    value = srv.pageUrl,
                                    onValueChange = { nextUrl ->
                                        serverDrafts[idx] = srv.copy(pageUrl = nextUrl)
                                        localError = null
                                    },
                                    label = { Text("Website Page URL") },
                                    placeholder = { Text("https://alwanlive.stream/?live=1&server=${idx + 1}") },
                                    leadingIcon = {
                                        Icon(Icons.Rounded.Language, contentDescription = null, modifier = Modifier.size(18.dp))
                                    },
                                    singleLine = true,
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .testTag("resolver_server_url_input_$idx")
                                )
                            }
                        }
                    }

                    if (!localError.isNullOrBlank()) {
                        Text(
                            text = localError.orEmpty(),
                            color = Color(0xFFEF4444),
                            fontSize = 12.sp,
                            fontWeight = FontWeight.SemiBold
                        )
                    }
                }

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.End,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    TextButton(onClick = onDismiss) {
                        Text("Cancel")
                    }
                    Spacer(Modifier.width(8.dp))
                    Button(
                        enabled = !isBusy,
                        modifier = Modifier.testTag("resolver_dialog_save_button"),
                        onClick = {
                            val cleanName = channelName.trim()
                            val cleanServers = serverDrafts
                                .filter { it.pageUrl.trim().isNotBlank() }
                                .mapIndexed { idx, s ->
                                    ResolverServerPageInput(
                                        id = s.existingId,
                                        label = s.label.trim().ifBlank { "Server ${idx + 1}" },
                                        pageUrl = s.pageUrl.trim(),
                                        isEnabled = s.isEnabled,
                                        autoFallbackEnabled = s.autoFallbackEnabled
                                    )
                                }
                            if (cleanName.isBlank()) {
                                localError = "Enter a channel name (for example: beIN Sports 1)"
                                return@Button
                            }
                            if (cleanServers.isEmpty()) {
                                localError = "Paste at least 1 streaming website page URL"
                                return@Button
                            }
                            val plId = if (selectedPlaylistMode == "EXISTING") selectedPlaylistId else null
                            val plName = if (selectedPlaylistMode == "BEYOND_STREAMS") customPlaylistName.trim().ifBlank { "Beyond Streams" } else null
                            onSave(cleanName, logoUrl.trim(), categoryName.trim().ifBlank { "Live" }, cleanServers, plId, plName)
                        }
                    ) {
                        Text(if (isBusy) "Inspecting..." else "Inspect & Save", fontWeight = FontWeight.Bold)
                    }
                }
            }
        }
    }
}

@Composable
private fun QuickAddServerPageDialog(
    channel: ResolverChannelItem,
    isBusy: Boolean,
    onDismiss: () -> Unit,
    onSave: (label: String, pageUrl: String) -> Unit
) {
    var label by remember(channel.id) { mutableStateOf("Server ${channel.servers.size + 1}") }
    var pageUrl by remember(channel.id) { mutableStateOf("") }
    var errorText by remember { mutableStateOf<String?>(null) }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Add Server Page · ${channel.name}", fontWeight = FontWeight.Bold, fontSize = 16.sp) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                OutlinedTextField(
                    value = label,
                    onValueChange = { label = it },
                    label = { Text("Server Label") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                OutlinedTextField(
                    value = pageUrl,
                    onValueChange = {
                        pageUrl = it
                        errorText = null
                    },
                    label = { Text("Website Page URL") },
                    placeholder = { Text("https://example.com/?live=1&server=${channel.servers.size + 1}") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                if (!errorText.isNullOrBlank()) {
                    Text(errorText.orEmpty(), color = Color(0xFFEF4444), fontSize = 12.sp)
                }
            }
        },
        confirmButton = {
            Button(
                enabled = !isBusy,
                onClick = {
                    val cleanUrl = pageUrl.trim()
                    if (!cleanUrl.startsWith("http://", ignoreCase = true) &&
                        !cleanUrl.startsWith("https://", ignoreCase = true)
                    ) {
                        errorText = "Enter a valid website URL starting with https:// or http://"
                        return@Button
                    }
                    onSave(label.trim().ifBlank { "Server ${channel.servers.size + 1}" }, cleanUrl)
                }
            ) {
                Text(if (isBusy) "Inspecting..." else "Inspect & Add")
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("Cancel") }
        }
    )
}

@Composable
private fun ResolverMetricTile(label: String, value: String, accent: Color) {
    Surface(
        shape = RoundedCornerShape(14.dp),
        color = MaterialTheme.colorScheme.surfaceContainer,
        modifier = Modifier.padding(vertical = 2.dp)
    ) {
        Column(
            modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp),
            verticalArrangement = Arrangement.spacedBy(2.dp)
        ) {
            Text(
                text = value,
                color = accent,
                fontSize = 18.sp,
                fontWeight = FontWeight.ExtraBold
            )
            Text(
                text = label,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                fontSize = 11.sp,
                fontWeight = FontWeight.Medium
            )
        }
    }
}

@Composable
private fun ResolverChannelCard(
    channel: ResolverChannelItem,
    expanded: Boolean,
    isBusy: Boolean,
    onToggleExpand: () -> Unit,
    onEditChannel: () -> Unit,
    onQuickAddServer: () -> Unit,
    onDeleteChannel: () -> Unit,
    onTestServer: (ResolverServerItem) -> Unit,
    onRefreshServer: (ResolverServerItem) -> Unit,
    onDeleteServer: (ResolverServerItem) -> Unit,
    onToggleEnabled: (ResolverServerItem, Boolean) -> Unit,
    onToggleAutoFallback: (ResolverServerItem, Boolean) -> Unit,
    onMovePriority: (ResolverServerItem, Int) -> Unit
) {
    val cs = MaterialTheme.colorScheme
    val workingCount = channel.servers.count { it.healthStatus.equals("WORKING", ignoreCase = true) }
    val healthTint = when (channel.healthStatus.uppercase(Locale.US)) {
        "WORKING" -> Color(0xFF22C55E)
        "UNSTABLE" -> Color(0xFFF59E0B)
        "UNAVAILABLE", "HTML_PAGE" -> Color(0xFFEF4444)
        else -> cs.onSurfaceVariant
    }

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(16.dp))
            .background(cs.surfaceContainer)
            .padding(14.dp)
            .testTag("resolver_channel_card_${channel.id}"),
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .clickable(onClick = onToggleExpand),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            if (channel.logoUrl.isNotBlank()) {
                AsyncImage(
                    model = channel.logoUrl,
                    contentDescription = channel.name,
                    contentScale = ContentScale.Fit,
                    modifier = Modifier
                        .size(38.dp)
                        .clip(RoundedCornerShape(10.dp))
                )
            }
            Column(modifier = Modifier.weight(1f)) {
                Text(channel.name, fontWeight = FontWeight.Bold, fontSize = 14.5.sp)
                Text(
                    text = "${channel.categoryName} · $workingCount/${channel.servers.size} servers working · ${channel.healthStatus}",
                    color = healthTint,
                    fontSize = 11.5.sp,
                    fontWeight = FontWeight.SemiBold
                )
            }
            IconButton(onClick = onEditChannel, enabled = !isBusy) {
                Icon(Icons.Rounded.Edit, contentDescription = "Edit channel servers", modifier = Modifier.size(18.dp))
            }
            IconButton(onClick = onDeleteChannel, enabled = !isBusy) {
                Icon(
                    Icons.Rounded.DeleteOutline,
                    contentDescription = "Delete channel",
                    tint = Color(0xFFEF4444),
                    modifier = Modifier.size(18.dp)
                )
            }
            Icon(
                imageVector = if (expanded) Icons.Rounded.ExpandLess else Icons.Rounded.ExpandMore,
                contentDescription = "Toggle servers"
            )
        }

        if (expanded) {
            channel.servers.sortedBy { it.priorityOrder }.forEachIndexed { idx, srv ->
                val srvTint = when {
                    srv.needsRefresh -> Color(0xFFF59E0B)
                    srv.healthStatus.equals("WORKING", ignoreCase = true) -> Color(0xFF22C55E)
                    srv.healthStatus.equals("UNAVAILABLE", ignoreCase = true) ||
                        srv.healthStatus.equals("HTML_PAGE", ignoreCase = true) -> Color(0xFFEF4444)
                    else -> cs.onSurfaceVariant
                }
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(12.dp))
                        .background(cs.surfaceContainerHigh)
                        .padding(10.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Row(
                                horizontalArrangement = Arrangement.spacedBy(6.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Text(
                                    text = "#${idx + 1} ${srv.label} · ${srv.sourceKind}",
                                    fontWeight = FontWeight.Bold,
                                    fontSize = 12.5.sp
                                )
                                Text(
                                    text = if (srv.needsRefresh) "NEEDS SYNC" else srv.healthStatus,
                                    color = srvTint,
                                    fontSize = 10.sp,
                                    fontWeight = FontWeight.ExtraBold
                                )
                                if (srv.extractedHeadersCount > 0) {
                                    Text(
                                        text = "${srv.extractedHeadersCount} hdrs",
                                        color = Color(0xFF0EA5E9),
                                        fontSize = 10.sp,
                                        fontWeight = FontWeight.Bold
                                    )
                                }
                                if (srv.consecutiveFailures > 0) {
                                    Text(
                                        text = "${srv.consecutiveFailures} fails",
                                        color = Color(0xFFEF4444),
                                        fontSize = 10.sp,
                                        fontWeight = FontWeight.Bold
                                    )
                                }
                            }
                            Text(
                                text = "Page: ${srv.streamUrl}",
                                color = cs.onSurfaceVariant,
                                fontSize = 11.sp,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                            if (!srv.resolvedUrl.isNullOrBlank()) {
                                Text(
                                    text = "Extracted (${srv.streamType}): ${srv.resolvedUrl}",
                                    color = Color(0xFF14B8A6),
                                    fontSize = 10.5.sp,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                            if (!srv.lastError.isNullOrBlank()) {
                                Text(
                                    text = "Last note: ${srv.lastError}",
                                    color = Color(0xFFEF4444),
                                    fontSize = 10.5.sp,
                                    maxLines = 2,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                        }
                        Switch(
                            checked = srv.isEnabled,
                            onCheckedChange = { onToggleEnabled(srv, it) }
                        )
                    }

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Row(horizontalArrangement = Arrangement.spacedBy(2.dp)) {
                            TextButton(
                                enabled = !isBusy,
                                onClick = { onTestServer(srv) }
                            ) {
                                Icon(Icons.Rounded.PlayArrow, contentDescription = null, modifier = Modifier.size(14.dp))
                                Text("Test", fontSize = 11.sp)
                            }
                            TextButton(
                                enabled = !isBusy,
                                onClick = { onRefreshServer(srv) }
                            ) {
                                Icon(Icons.Rounded.Refresh, contentDescription = null, modifier = Modifier.size(14.dp))
                                Text("Inspect", fontSize = 11.sp)
                            }
                        }
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            FilterChip(
                                selected = srv.autoFallbackEnabled,
                                onClick = { onToggleAutoFallback(srv, !srv.autoFallbackEnabled) },
                                label = { Text("Fallback", fontSize = 10.sp) }
                            )
                            if (idx > 0) {
                                IconButton(
                                    onClick = { onMovePriority(srv, (srv.priorityOrder - 1).coerceAtLeast(0)) }
                                ) {
                                    Icon(Icons.Rounded.ArrowUpward, contentDescription = "Move priority up", modifier = Modifier.size(16.dp))
                                }
                            }
                            if (idx < channel.servers.lastIndex) {
                                IconButton(
                                    onClick = { onMovePriority(srv, srv.priorityOrder + 1) }
                                ) {
                                    Icon(Icons.Rounded.ArrowDownward, contentDescription = "Move priority down", modifier = Modifier.size(16.dp))
                                }
                            }
                            if (channel.servers.size > 1) {
                                IconButton(onClick = { onDeleteServer(srv) }, enabled = !isBusy) {
                                    Icon(
                                        Icons.Rounded.Close,
                                        contentDescription = "Remove server",
                                        tint = Color(0xFFEF4444),
                                        modifier = Modifier.size(16.dp)
                                    )
                                }
                            }
                        }
                    }
                }
            }

            OutlinedButton(
                onClick = onQuickAddServer,
                enabled = !isBusy,
                shape = RoundedCornerShape(10.dp),
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("resolver_add_server_${channel.id}")
            ) {
                Icon(Icons.Rounded.Add, contentDescription = null, modifier = Modifier.size(16.dp))
                Spacer(Modifier.width(6.dp))
                Text("Add Server Website Page", fontSize = 12.sp, fontWeight = FontWeight.Bold)
            }
        }
    }
}

@Composable
private fun ResolverHistoryRow(item: ResolverRefreshHistoryItem) {
    val cs = MaterialTheme.colorScheme
    val isOk = item.outcome.equals("SUCCEEDED", ignoreCase = true) ||
        item.outcome.equals("SUCCESS", ignoreCase = true)
    val tint = if (isOk) Color(0xFF22C55E) else Color(0xFFEF4444)

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(12.dp))
            .background(cs.surfaceContainer)
            .padding(10.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        Surface(
            color = tint.copy(alpha = 0.16f),
            shape = RoundedCornerShape(8.dp)
        ) {
            Text(
                text = item.outcome,
                color = tint,
                fontSize = 10.sp,
                fontWeight = FontWeight.ExtraBold,
                modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp)
            )
        }
        Column(modifier = Modifier.weight(1f)) {
            val meta = listOfNotNull(
                item.triggerType,
                item.adapterName,
                item.httpStatus?.let { "HTTP $it" },
                item.latencyMs?.let { "${it}ms" }
            ).joinToString(" · ")
            Text(meta, fontSize = 11.5.sp, fontWeight = FontWeight.SemiBold, color = cs.onSurface)
            if (!item.errorMessage.isNullOrBlank()) {
                Text(item.errorMessage, fontSize = 11.sp, color = Color(0xFFEF4444), maxLines = 2)
            } else if (!item.resolvedFormat.isNullOrBlank()) {
                Text("Extracted ${item.resolvedFormat}", fontSize = 11.sp, color = Color(0xFF14B8A6))
            }
        }
    }
}
