package com.example.beyond.ui.admin

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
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
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.LiveTv
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Checkbox
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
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
import com.example.live.data.models.LiveChannel
import com.example.live.ui.LiveViewModel
import java.util.Locale

@Composable
fun PlaylistLiveChannelPickerDialog(
    liveViewModel: LiveViewModel?,
    initialLiveChannels: List<LiveChannel>,
    existingStreamUrls: Set<String>,
    onAddChannels: (List<LiveChannel>) -> Unit,
    onDismiss: () -> Unit
) {
    val cs = MaterialTheme.colorScheme
    var searchQuery by remember { mutableStateOf("") }
    var categoryFilter by remember { mutableStateOf("ALL") }
    var isSearching by remember { mutableStateOf(false) }
    var directoryResults by remember { mutableStateOf<List<LiveChannel>>(emptyList()) }
    val selectedChannels = remember { mutableStateListOf<LiveChannel>() }
    val vmAllChannels by (liveViewModel?.allChannels?.collectAsState() ?: remember { mutableStateOf(emptyList()) })

    LaunchedEffect(searchQuery, liveViewModel) {
        if (liveViewModel != null) {
            isSearching = true
            try {
                directoryResults = liveViewModel.searchAllDirectoryChannelsForAdmin(searchQuery, limit = 120)
            } finally {
                isSearching = false
            }
        }
    }

    val mergedCandidates = remember(directoryResults, vmAllChannels, initialLiveChannels, searchQuery) {
        val q = searchQuery.trim().lowercase(Locale.US)
        val combined = LinkedHashMap<String, LiveChannel>()
        val allSources = sequenceOf(directoryResults, vmAllChannels, initialLiveChannels).flatten()
        for (ch in allSources) {
            val rawUrl = ch.streamUrl.trim()
            if (rawUrl.isBlank()) continue
            val lowerUrl = rawUrl.lowercase(Locale.US)
            val isSupportedScheme = lowerUrl.startsWith("http://") ||
                lowerUrl.startsWith("https://") ||
                lowerUrl.startsWith("rtmp://") ||
                lowerUrl.startsWith("rtsp://")
            if (!isSupportedScheme) continue
            if (ch.playbackStatus.equals("UNSUPPORTED", ignoreCase = true)) continue

            if (q.isNotBlank()) {
                val matchName = ch.name.lowercase(Locale.US).contains(q)
                val matchOrig = ch.originalName.orEmpty().lowercase(Locale.US).contains(q)
                val matchCat = ch.category.lowercase(Locale.US).contains(q)
                val matchRepo = ch.sourceRepo.lowercase(Locale.US).contains(q)
                if (!matchName && !matchOrig && !matchCat && !matchRepo) continue
            }

            val dedupKey = ch.id.ifBlank { lowerUrl }
            if (!combined.containsKey(dedupKey)) {
                combined[dedupKey] = ch
            }
        }
        combined.values.toList()
    }

    val availableCategories = remember(mergedCandidates) {
        mergedCandidates.map { it.category.trim().ifBlank { "General" } }
            .distinct()
            .sorted()
            .take(12)
    }

    val visibleCandidates = remember(mergedCandidates, categoryFilter) {
        if (categoryFilter == "ALL") {
            mergedCandidates
        } else {
            mergedCandidates.filter { it.category.equals(categoryFilter, ignoreCase = true) }
        }
    }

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
                .padding(horizontal = 18.dp, vertical = 24.dp)
                .testTag("live_channel_picker_dialog")
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(18.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    Text(
                        text = "Add Channels from Live TV",
                        color = cs.onSurface,
                        fontWeight = FontWeight.Bold,
                        fontSize = 17.sp
                    )
                    Text(
                        text = "Pick 1, 2, or more existing live channels to include in this playlist",
                        color = cs.onSurfaceVariant,
                        fontSize = 12.sp
                    )
                }

                OutlinedTextField(
                    value = searchQuery,
                    onValueChange = { searchQuery = it },
                    leadingIcon = { Icon(Icons.Rounded.Search, contentDescription = null) },
                    trailingIcon = {
                        if (searchQuery.isNotEmpty()) {
                            IconButton(onClick = { searchQuery = "" }) {
                                Icon(Icons.Rounded.Close, contentDescription = "Clear search")
                            }
                        }
                    },
                    label = { Text("Search live channels or category") },
                    singleLine = true,
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("live_picker_search_input")
                )

                if (availableCategories.isNotEmpty()) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        FilterChip(
                            selected = categoryFilter == "ALL",
                            onClick = { categoryFilter = "ALL" },
                            label = { Text("All (${mergedCandidates.size})", fontSize = 11.sp) }
                        )
                        availableCategories.forEach { cat ->
                            FilterChip(
                                selected = categoryFilter == cat,
                                onClick = { categoryFilter = cat },
                                label = { Text(cat, fontSize = 11.sp) }
                            )
                        }
                    }
                }

                if (isSearching) {
                    LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
                }

                if (selectedChannels.isNotEmpty()) {
                    Surface(
                        color = cs.primary.copy(alpha = 0.14f),
                        shape = RoundedCornerShape(10.dp),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 10.dp, vertical = 6.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Text(
                                text = "Selected: ${selectedChannels.size} channel(s)",
                                color = cs.primary,
                                fontSize = 12.sp,
                                fontWeight = FontWeight.Bold
                            )
                            TextButton(
                                onClick = { selectedChannels.clear() },
                                modifier = Modifier.testTag("live_picker_clear_selection")
                            ) {
                                Text("Clear", fontSize = 12.sp)
                            }
                        }
                    }
                }

                if (visibleCandidates.isEmpty()) {
                    Surface(
                        color = cs.surfaceVariant,
                        shape = RoundedCornerShape(12.dp),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Column(
                            modifier = Modifier.padding(18.dp),
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            Icon(Icons.Rounded.LiveTv, contentDescription = null, tint = cs.primary, modifier = Modifier.size(28.dp))
                            Text(
                                text = if (isSearching) "Searching Live TV directory..." else "No matching live channels found",
                                color = cs.onSurfaceVariant,
                                fontSize = 12.5.sp
                            )
                        }
                    }
                } else {
                    LazyColumn(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(250.dp)
                            .testTag("live_picker_list"),
                        verticalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        items(
                            items = visibleCandidates,
                            key = { it.id.ifBlank { it.streamUrl } }
                        ) { ch ->
                            val isSelected = selectedChannels.any { it.id == ch.id && it.streamUrl == ch.streamUrl }
                            val alreadyInPlaylist = existingStreamUrls.contains(ch.streamUrl.trim().lowercase(Locale.US))
                            val toggleSelection = {
                                if (isSelected) {
                                    selectedChannels.removeAll { it.id == ch.id && it.streamUrl == ch.streamUrl }
                                } else {
                                    selectedChannels.add(ch)
                                }
                            }

                            Surface(
                                color = if (isSelected) cs.primary.copy(alpha = 0.14f) else cs.surfaceVariant,
                                shape = RoundedCornerShape(12.dp),
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clip(RoundedCornerShape(12.dp))
                                    .then(
                                        if (isSelected) {
                                            Modifier.border(1.5.dp, cs.primary, RoundedCornerShape(12.dp))
                                        } else {
                                            Modifier
                                        }
                                    )
                                    .clickable { toggleSelection() }
                                    .testTag("live_picker_channel_${ch.id}")
                            ) {
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(horizontal = 10.dp, vertical = 8.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                                ) {
                                    Box(
                                        modifier = Modifier
                                            .size(38.dp)
                                            .clip(RoundedCornerShape(8.dp))
                                            .background(cs.surface),
                                        contentAlignment = Alignment.Center
                                    ) {
                                        if (!ch.logoUrl.isNullOrBlank()) {
                                            AsyncImage(
                                                model = ch.logoUrl,
                                                contentDescription = ch.name,
                                                contentScale = ContentScale.Crop,
                                                modifier = Modifier.fillMaxSize()
                                            )
                                        } else {
                                            Icon(Icons.Rounded.LiveTv, contentDescription = null, tint = cs.primary, modifier = Modifier.size(18.dp))
                                        }
                                    }

                                    Column(
                                        modifier = Modifier.weight(1f),
                                        verticalArrangement = Arrangement.spacedBy(2.dp)
                                    ) {
                                        Row(
                                            modifier = Modifier.fillMaxWidth(),
                                            verticalAlignment = Alignment.CenterVertically,
                                            horizontalArrangement = Arrangement.spacedBy(6.dp)
                                        ) {
                                            Text(
                                                text = ch.name,
                                                color = cs.onSurface,
                                                fontSize = 13.sp,
                                                fontWeight = FontWeight.SemiBold,
                                                maxLines = 1,
                                                overflow = TextOverflow.Ellipsis,
                                                modifier = Modifier.weight(1f)
                                            )
                                            if (alreadyInPlaylist) {
                                                Surface(
                                                    color = Color(0xFF22C55E).copy(alpha = 0.16f),
                                                    shape = RoundedCornerShape(6.dp)
                                                ) {
                                                    Text(
                                                        text = "In Playlist",
                                                        color = Color(0xFF22C55E),
                                                        fontSize = 9.5.sp,
                                                        fontWeight = FontWeight.Bold,
                                                        modifier = Modifier.padding(horizontal = 5.dp, vertical = 2.dp)
                                                    )
                                                }
                                            }
                                        }
                                        val modeBadge = if (ch.playerType.equals("WEB", ignoreCase = true)) "Web Player" else ch.streamFormat.ifBlank { "HLS" }
                                        Text(
                                            text = "${ch.category} · $modeBadge · ${ch.sourceRepo}",
                                            color = cs.onSurfaceVariant,
                                            fontSize = 11.sp,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                    }

                                    Checkbox(
                                        checked = isSelected,
                                        onCheckedChange = { toggleSelection() }
                                    )
                                }
                            }
                        }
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
                    Spacer(modifier = Modifier.width(8.dp))
                    Button(
                        enabled = selectedChannels.isNotEmpty(),
                        onClick = { onAddChannels(selectedChannels.toList()) },
                        modifier = Modifier
                            .height(46.dp)
                            .testTag("live_picker_confirm_button")
                    ) {
                        Icon(
                            imageVector = if (selectedChannels.isNotEmpty()) Icons.Rounded.CheckCircle else Icons.Rounded.Add,
                            contentDescription = null,
                            modifier = Modifier.size(16.dp)
                        )
                        Spacer(modifier = Modifier.width(6.dp))
                        Text(
                            text = if (selectedChannels.isEmpty()) {
                                "Select Channels"
                            } else {
                                "Add (${selectedChannels.size})"
                            },
                            fontWeight = FontWeight.Bold
                        )
                    }
                }
            }
        }
    }
}

