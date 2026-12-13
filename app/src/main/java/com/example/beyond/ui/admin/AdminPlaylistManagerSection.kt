package com.example.beyond.ui.admin

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.PlaylistPlay
import androidx.compose.material.icons.automirrored.rounded.QueueMusic
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Delete
import androidx.compose.material.icons.rounded.Edit
import androidx.compose.material.icons.rounded.Publish
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.UploadFile
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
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
import coil.compose.AsyncImage
import com.example.beyond.business.BeyondBusinessViewModel
import com.example.beyond.business.ManagedPlaylist
import com.example.live.ui.LiveViewModel
import java.util.Locale

@Composable
fun AdminPlaylistManagerSection(
    businessViewModel: BeyondBusinessViewModel,
    liveViewModel: LiveViewModel? = null
) {
    val cs = MaterialTheme.colorScheme
    val playlists by businessViewModel.adminPlaylists.collectAsState()
    val selectedDetail by businessViewModel.selectedAdminPlaylistDetail.collectAsState()
    val isBusy by businessViewModel.isAdminBusy.collectAsState()
    val uploadProgress by businessViewModel.playlistUploadProgress.collectAsState()

    var editorMode by rememberSaveable { mutableStateOf(false) }
    var editorAutoPickM3u by rememberSaveable { mutableStateOf(false) }
    var searchQuery by rememberSaveable { mutableStateOf("") }
    var deleteConfirmTarget by remember { mutableStateOf<ManagedPlaylist?>(null) }

    LaunchedEffect(Unit) {
        businessViewModel.adminLoadPlaylists()
    }

    LaunchedEffect(selectedDetail?.playlist?.id) {
        if (selectedDetail != null) {
            editorMode = true
        }
    }

    if (editorMode) {
        AdminPlaylistEditorPage(
            businessViewModel = businessViewModel,
            initialDetail = selectedDetail,
            initialIsBusy = isBusy,
            uploadProgress = uploadProgress,
            autoLaunchM3uPicker = editorAutoPickM3u,
            liveViewModel = liveViewModel,
            onClose = {
                editorMode = false
                editorAutoPickM3u = false
                businessViewModel.adminClearSelectedPlaylistDetail()
            }
        )
        return
    }

    val filteredPlaylists = remember(playlists, searchQuery) {
        val q = searchQuery.trim().lowercase(Locale.US)
        if (q.isBlank()) {
            playlists
        } else {
            playlists.filter {
                it.name.lowercase(Locale.US).contains(q) ||
                    it.category.lowercase(Locale.US).contains(q) ||
                    it.description.lowercase(Locale.US).contains(q)
            }
        }
    }

    val publishedCount = remember(playlists) { playlists.count { it.isPublished && it.isActive } }
    val totalChannelsCount = remember(playlists) { playlists.sumOf { it.channelCount } }

    LazyColumn(
        modifier = Modifier
            .fillMaxSize()
            .testTag("admin_playlist_manager_section"),
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        // Overview & Upload Hero Card
        item {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(16.dp))
                    .background(cs.surfaceVariant)
                    .padding(14.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(Icons.AutoMirrored.Rounded.PlaylistPlay, contentDescription = null, tint = Color(0xFF0EA5E9), modifier = Modifier.size(24.dp))
                    Spacer(modifier = Modifier.width(8.dp))
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = "Beyond Playlist Manager",
                            color = cs.onSurface,
                            fontSize = 15.sp,
                            fontWeight = FontWeight.Bold
                        )
                        Text(
                            text = "${playlists.size} playlists · $publishedCount published · $totalChannelsCount active channels",
                            color = cs.onSurfaceVariant,
                            fontSize = 12.sp
                        )
                    }
                }

                Button(
                    onClick = {
                        businessViewModel.adminClearSelectedPlaylistDetail()
                        editorAutoPickM3u = false
                        editorMode = true
                    },
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(48.dp)
                        .testTag("admin_upload_playlist_button")
                ) {
                    Icon(Icons.Rounded.Add, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(modifier = Modifier.width(8.dp))
                    Text("Upload New M3U / M3U8 Playlist", fontWeight = FontWeight.Bold)
                }

                if (isBusy) {
                    LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
                }
            }
        }

        // Search Bar
        item {
            OutlinedTextField(
                value = searchQuery,
                onValueChange = { searchQuery = it },
                leadingIcon = { Icon(Icons.Rounded.Search, contentDescription = null) },
                label = { Text("Search playlists by name or category") },
                singleLine = true,
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("admin_playlist_search_input")
            )
        }

        if (filteredPlaylists.isEmpty()) {
            item {
                Surface(
                    color = cs.surfaceVariant,
                    shape = RoundedCornerShape(16.dp),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(
                        modifier = Modifier.padding(24.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Icon(Icons.AutoMirrored.Rounded.QueueMusic, contentDescription = null, tint = cs.primary, modifier = Modifier.size(34.dp))
                        Text(
                            text = if (playlists.isEmpty()) {
                                "No playlists created yet"
                            } else {
                                "No playlists match \"$searchQuery\""
                            },
                            color = cs.onSurface,
                            fontWeight = FontWeight.Bold,
                            fontSize = 14.sp
                        )
                        Text(
                            text = "Upload an M3U or M3U8 playlist, add custom branding & logo, preview channels, and publish to Live TV.",
                            color = cs.onSurfaceVariant,
                            fontSize = 12.sp
                        )
                    }
                }
            }
        } else {
            items(
                items = filteredPlaylists,
                key = { it.id }
            ) { pl ->
                Surface(
                    color = cs.surfaceVariant,
                    shape = RoundedCornerShape(16.dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(16.dp))
                        .clickable {
                            editorAutoPickM3u = false
                            businessViewModel.adminOpenPlaylistDetail(pl.id)
                        }
                        .testTag("admin_playlist_card_${pl.id}")
                ) {
                    Column(
                        modifier = Modifier.padding(14.dp),
                        verticalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(12.dp)
                        ) {
                            Box(
                                modifier = Modifier
                                    .size(64.dp)
                                    .clip(RoundedCornerShape(12.dp))
                                    .background(cs.surface),
                                contentAlignment = Alignment.Center
                            ) {
                                if (pl.logoUrl.isNotBlank()) {
                                    AsyncImage(
                                        model = pl.logoUrl,
                                        contentDescription = pl.name,
                                        contentScale = ContentScale.Crop,
                                        modifier = Modifier.fillMaxSize()
                                    )
                                } else {
                                    Icon(Icons.AutoMirrored.Rounded.QueueMusic, contentDescription = null, tint = cs.primary, modifier = Modifier.size(28.dp))
                                }
                            }

                            Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                                Text(
                                    text = pl.name,
                                    color = cs.onSurface,
                                    fontSize = 15.sp,
                                    fontWeight = FontWeight.Bold,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                                Text(
                                    text = "${pl.category} · ${pl.channelCount} channels",
                                    color = cs.primary,
                                    fontSize = 12.sp,
                                    fontWeight = FontWeight.SemiBold
                                )
                                if (pl.description.isNotBlank()) {
                                    Text(
                                        text = pl.description,
                                        color = cs.onSurfaceVariant,
                                        fontSize = 11.sp,
                                        maxLines = 2,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                }
                            }

                            Switch(
                                checked = pl.isActive,
                                onCheckedChange = { checked ->
                                    businessViewModel.adminTogglePlaylistState(
                                        playlistId = pl.id,
                                        isActive = checked
                                    )
                                },
                                modifier = Modifier.testTag("admin_playlist_active_switch_${pl.id}")
                            )
                        }

                        // Status badges
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            val pubColor = if (pl.isPublished) Color(0xFF22C55E) else Color(0xFFF59E0B)
                            Surface(
                                color = pubColor.copy(alpha = 0.16f),
                                shape = RoundedCornerShape(8.dp)
                            ) {
                                Text(
                                    text = if (pl.isPublished) "PUBLISHED" else "DRAFT",
                                    color = pubColor,
                                    fontSize = 10.sp,
                                    fontWeight = FontWeight.Bold,
                                    modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp)
                                )
                            }
                            val activeColor = if (pl.isActive) Color(0xFF0EA5E9) else Color(0xFFEF4444)
                            Surface(
                                color = activeColor.copy(alpha = 0.16f),
                                shape = RoundedCornerShape(8.dp)
                            ) {
                                Text(
                                    text = if (pl.isActive) "ACTIVE" else "DISABLED",
                                    color = activeColor,
                                    fontSize = 10.sp,
                                    fontWeight = FontWeight.Bold,
                                    modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp)
                                )
                            }
                        }

                        // Action Buttons Row
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            OutlinedButton(
                                onClick = {
                                    editorAutoPickM3u = false
                                    businessViewModel.adminOpenPlaylistDetail(pl.id)
                                },
                                modifier = Modifier
                                    .weight(1f)
                                    .height(48.dp)
                                    .testTag("admin_playlist_edit_button_${pl.id}")
                            ) {
                                Icon(Icons.Rounded.Edit, contentDescription = null, modifier = Modifier.size(16.dp))
                                Spacer(modifier = Modifier.width(4.dp))
                                Text("Edit", fontSize = 12.sp)
                            }

                            OutlinedButton(
                                onClick = {
                                    editorAutoPickM3u = true
                                    businessViewModel.adminOpenPlaylistDetail(pl.id)
                                },
                                modifier = Modifier
                                    .weight(1f)
                                    .height(48.dp)
                                    .testTag("admin_playlist_replace_button_${pl.id}")
                            ) {
                                Icon(Icons.Rounded.UploadFile, contentDescription = null, modifier = Modifier.size(16.dp))
                                Spacer(modifier = Modifier.width(4.dp))
                                Text("Replace", fontSize = 12.sp)
                            }

                            Button(
                                onClick = {
                                    businessViewModel.adminTogglePlaylistState(
                                        playlistId = pl.id,
                                        isPublished = !pl.isPublished
                                    )
                                },
                                modifier = Modifier
                                    .weight(1f)
                                    .height(48.dp)
                                    .testTag("admin_playlist_publish_button_${pl.id}")
                            ) {
                                Icon(Icons.Rounded.Publish, contentDescription = null, modifier = Modifier.size(16.dp))
                                Spacer(modifier = Modifier.width(4.dp))
                                Text(if (pl.isPublished) "Unpublish" else "Publish", fontSize = 12.sp)
                            }

                            OutlinedButton(
                                onClick = { deleteConfirmTarget = pl },
                                modifier = Modifier
                                    .height(48.dp)
                                    .testTag("admin_playlist_delete_button_${pl.id}")
                            ) {
                                Icon(Icons.Rounded.Delete, contentDescription = "Delete ${pl.name}", tint = Color(0xFFEF4444), modifier = Modifier.size(18.dp))
                            }
                        }
                    }
                }
            }
        }
    }

    deleteConfirmTarget?.let { target ->
        AlertDialog(
            onDismissRequest = { deleteConfirmTarget = null },
            title = { Text("Delete Playlist") },
            text = { Text("Remove \"${target.name}\" and all ${target.channelCount} of its channels from Beyond?") },
            confirmButton = {
                Button(
                    onClick = {
                        businessViewModel.adminDeletePlaylist(target.id, target.name)
                        deleteConfirmTarget = null
                    }
                ) {
                    Text("Delete")
                }
            },
            dismissButton = {
                TextButton(onClick = { deleteConfirmTarget = null }) {
                    Text("Cancel")
                }
            }
        )
    }
}
