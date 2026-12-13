package com.example.beyond.ui.admin

import android.net.Uri
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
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
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.rounded.QueueMusic
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.AddPhotoAlternate
import androidx.compose.material.icons.rounded.ArrowDownward
import androidx.compose.material.icons.rounded.ArrowUpward
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Delete
import androidx.compose.material.icons.rounded.Edit
import androidx.compose.material.icons.rounded.ErrorOutline
import androidx.compose.material.icons.rounded.ExpandLess
import androidx.compose.material.icons.rounded.ExpandMore
import androidx.compose.material.icons.rounded.Language
import androidx.compose.material.icons.rounded.LiveTv
import androidx.compose.material.icons.rounded.MergeType
import androidx.compose.material.icons.rounded.MusicNote
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Publish
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Save
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.SwapHoriz
import androidx.compose.material.icons.rounded.UploadFile
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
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
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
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
import com.example.beyond.business.ManagedPlaylistChannel
import com.example.beyond.business.PlaylistAdminDetail
import com.example.beyond.business.PlaylistChannelMixer
import com.example.beyond.business.PlaylistImportStatus
import com.example.beyond.business.PlaylistPlayerType
import com.example.beyond.business.PlaylistRejectedEntry
import com.example.live.data.models.LiveChannel
import com.example.live.data.models.LivePlaybackPreferences
import com.example.live.data.parsers.PlaylistImportProcessor
import com.example.live.data.parsers.PlaylistSourceInspector
import com.example.live.player.LiveTvPlayerScreen
import com.example.live.player.LiveWebPlayerScreen
import com.example.live.ui.LiveViewModel
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.util.Locale
import java.util.UUID

private val SuggestedPlaylistCategories = listOf(
    "Sports",
    "International Sports",
    "Arabic Sports",
    "Entertainment",
    "News",
    "Kids",
    "General"
)

@OptIn(ExperimentalLayoutApi::class, ExperimentalFoundationApi::class)
@Composable
fun AdminPlaylistEditorPage(
    businessViewModel: BeyondBusinessViewModel,
    initialDetail: PlaylistAdminDetail?,
    initialName: String = "",
    initialIsBusy: Boolean = false,
    uploadProgress: String? = null,
    autoLaunchM3uPicker: Boolean = false,
    liveViewModel: LiveViewModel? = null,
    initialLiveChannels: List<LiveChannel> = emptyList(),
    onClose: () -> Unit
) {
    val cs = MaterialTheme.colorScheme
    val scope = rememberCoroutineScope()
    val sourceInspector = remember { PlaylistSourceInspector() }

    var testingChannel by remember { mutableStateOf<ManagedPlaylistChannel?>(null) }

    BackHandler(enabled = testingChannel == null) { onClose() }

    val editingPlaylist: ManagedPlaylist? = initialDetail?.playlist
    var name by rememberSaveable(editingPlaylist?.id) {
        mutableStateOf(editingPlaylist?.name ?: initialName)
    }
    var description by rememberSaveable(editingPlaylist?.id) {
        mutableStateOf(editingPlaylist?.description.orEmpty())
    }
    var category by rememberSaveable(editingPlaylist?.id) {
        mutableStateOf(editingPlaylist?.category?.ifBlank { "Sports" } ?: "Sports")
    }
    var existingLogoUrl by rememberSaveable(editingPlaylist?.id) {
        mutableStateOf(editingPlaylist?.logoUrl.orEmpty())
    }
    var pendingLogoUri by remember { mutableStateOf<Uri?>(null) }
    var relayBaseUrl by rememberSaveable(editingPlaylist?.id) {
        mutableStateOf(editingPlaylist?.relayBaseUrl.orEmpty())
    }
    var isActive by rememberSaveable(editingPlaylist?.id) {
        mutableStateOf(editingPlaylist?.isActive ?: true)
    }
    var existingSourceFileUrl by rememberSaveable(editingPlaylist?.id) {
        mutableStateOf(editingPlaylist?.sourceFileUrl.orEmpty())
    }

    val previewChannels = remember(editingPlaylist?.id) {
        mutableStateListOf<ManagedPlaylistChannel>().apply {
            if (initialDetail != null) addAll(initialDetail.channels)
        }
    }
    val rejectedEntries = remember(editingPlaylist?.id) {
        mutableStateListOf<PlaylistRejectedEntry>()
    }
    var importFileName by rememberSaveable(editingPlaylist?.id) { mutableStateOf("") }
    var pendingM3uRawContent by remember { mutableStateOf<String?>(null) }
    var duplicateCount by rememberSaveable(editingPlaylist?.id) { mutableIntStateOf(0) }
    var totalEntriesFound by rememberSaveable(editingPlaylist?.id) { mutableIntStateOf(0) }
    var channelsModifiedOrImported by rememberSaveable(editingPlaylist?.id) {
        mutableStateOf(initialDetail == null)
    }

    var isParsingFile by remember { mutableStateOf(false) }
    var inspectionStatusText by remember { mutableStateOf<String?>(null) }
    var showRejectedPanel by rememberSaveable { mutableStateOf(false) }
    var channelSearchQuery by rememberSaveable { mutableStateOf("") }
    var channelCategoryFilter by rememberSaveable { mutableStateOf("ALL") }
    var editingChannelTarget by remember { mutableStateOf<Pair<Int, ManagedPlaylistChannel>?>(null) }
    var showAddChannelDialog by remember { mutableStateOf(false) }
    var showLiveChannelPickerDialog by remember { mutableStateOf(false) }
    var detectedReviewGroups by remember(editingPlaylist?.id) {
        mutableStateOf<List<com.example.live.data.models.PlaylistImportReviewGroup>>(emptyList())
    }
    var showReviewGroupingDialog by remember { mutableStateOf(false) }

    // Long-press Mix Mode state: admin long-presses a Video channel and an Audio channel, then taps Mix
    val mixSelectedIds = remember(editingPlaylist?.id) { mutableStateListOf<String>() }
    var mixVideoId by remember(editingPlaylist?.id) { mutableStateOf<String?>(null) }
    var mixAudioId by remember(editingPlaylist?.id) { mutableStateOf<String?>(null) }
    var mixMergedName by remember(editingPlaylist?.id) { mutableStateOf("") }

    fun toggleMixSelection(ch: ManagedPlaylistChannel) {
        if (mixSelectedIds.contains(ch.id)) {
            mixSelectedIds.remove(ch.id)
            if (mixSelectedIds.isEmpty()) {
                mixVideoId = null
                mixAudioId = null
                mixMergedName = ""
            } else {
                val remaining = previewChannels.firstOrNull { it.id == mixSelectedIds.first() }
                if (remaining != null && PlaylistChannelMixer.isLikelyAudioChannel(remaining)) {
                    mixAudioId = remaining.id
                    mixVideoId = null
                    mixMergedName = ""
                } else {
                    mixVideoId = remaining?.id
                    mixAudioId = null
                    mixMergedName = remaining?.channelName.orEmpty()
                }
            }
            return
        }

        if (mixSelectedIds.size < 2) {
            mixSelectedIds.add(ch.id)
        } else {
            mixSelectedIds[1] = ch.id
        }

        val first = previewChannels.firstOrNull { it.id == mixSelectedIds.getOrNull(0) }
        val second = previewChannels.firstOrNull { it.id == mixSelectedIds.getOrNull(1) }
        if (first != null && second != null) {
            val (videoCh, audioCh) = PlaylistChannelMixer.assignVideoAndAudio(first, second)
            mixVideoId = videoCh.id
            mixAudioId = audioCh.id
            mixMergedName = videoCh.channelName
        } else if (first != null) {
            if (PlaylistChannelMixer.isLikelyAudioChannel(first)) {
                mixAudioId = first.id
                mixVideoId = null
                mixMergedName = ""
            } else {
                mixVideoId = first.id
                mixAudioId = null
                mixMergedName = first.channelName
            }
        }
    }

    LaunchedEffect(initialDetail?.playlist?.id, initialDetail?.channels?.size) {
        if (initialDetail != null && !channelsModifiedOrImported) {
            previewChannels.clear()
            previewChannels.addAll(initialDetail.channels)
        }
    }

    val m3uFilePicker = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument()
    ) { uri ->
        if (uri == null) return@rememberLauncherForActivityResult
        scope.launch {
            isParsingFile = true
            inspectionStatusText = "Reading playlist file..."
            try {
                val readRes = businessViewModel.repository.readPlaylistFileFromUri(uri)
                readRes.onSuccess { (resolvedName, rawText) ->
                    val defaultCat = category.ifBlank { "General" }
                    val staticPreview = withContext(Dispatchers.Default) {
                        PlaylistImportProcessor.processText(
                            content = rawText,
                            fileName = resolvedName,
                            defaultCategory = defaultCat
                        )
                    }
                    importFileName = resolvedName
                    pendingM3uRawContent = rawText
                    duplicateCount = staticPreview.duplicateCount
                    totalEntriesFound = staticPreview.totalEntriesFound
                    previewChannels.clear()
                    previewChannels.addAll(staticPreview.parsedChannels)
                    rejectedEntries.clear()
                    rejectedEntries.addAll(staticPreview.rejectedEntries)
                    channelsModifiedOrImported = true
                    mixSelectedIds.clear()
                    mixVideoId = null
                    mixAudioId = null
                    if (name.isBlank()) {
                        name = resolvedName.substringBeforeLast('.')
                            .replace('_', ' ')
                            .replace('-', ' ')
                            .trim()
                            .ifBlank { "Beyond Playlist" }
                    }

                    val finalPreview = if (staticPreview.pendingInspectionEntries.isNotEmpty()) {
                        inspectionStatusText = "Inspecting ${staticPreview.pendingInspectionEntries.size} stream / webpage source(s)..."
                        sourceInspector.inspectImportPreview(staticPreview)
                    } else {
                        staticPreview
                    }

                    previewChannels.clear()
                    previewChannels.addAll(finalPreview.parsedChannels)
                    rejectedEntries.clear()
                    rejectedEntries.addAll(finalPreview.rejectedEntries)
                    detectedReviewGroups = finalPreview.groupedCandidates
                    if (finalPreview.groupedCandidates.isNotEmpty()) {
                        showReviewGroupingDialog = true
                    }

                    val directCount = finalPreview.parsedChannels.count {
                        it.resolvedImportStatus == PlaylistImportStatus.DIRECT_STREAM
                    }
                    val webCount = finalPreview.parsedChannels.count {
                        it.resolvedImportStatus == PlaylistImportStatus.SUPPORTED_WEBPAGE
                    }
                    businessViewModel.recordBulkPlaylistImportSummary(
                        playlistId = editingPlaylist?.id,
                        fileName = resolvedName,
                        totalEntries = finalPreview.totalEntriesFound,
                        importedChannels = finalPreview.parsedChannels.size,
                        groupedChannels = finalPreview.groupedCandidates.size,
                        serverVariantsCount = finalPreview.groupedCandidates.sumOf { it.variants.size },
                        duplicateCount = finalPreview.duplicateCount,
                        rejectedCount = finalPreview.rejectedEntries.size
                    )
                    if (finalPreview.parsedChannels.isEmpty()) {
                        businessViewModel.postStatusMessage(
                            "0 playable channels in $resolvedName (${finalPreview.rejectedEntries.size} unsupported/unavailable)"
                        )
                    } else if (finalPreview.groupedCandidates.isNotEmpty()) {
                        businessViewModel.postStatusMessage(
                            "Found ${finalPreview.groupedCandidates.size} multi-server channel group(s) — review before publishing"
                        )
                    } else {
                        businessViewModel.postStatusMessage(
                            "Imported ${finalPreview.parsedChannels.size} channels ($directCount direct, $webCount web player)"
                        )
                    }
                }.onFailure { err ->
                    businessViewModel.postStatusMessage(err.message ?: "Failed to read playlist file")
                }
            } finally {
                inspectionStatusText = null
                isParsingFile = false
            }
        }
    }

    val logoPicker = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.PickVisualMedia()
    ) { uri ->
        if (uri != null) pendingLogoUri = uri
    }

    LaunchedEffect(autoLaunchM3uPicker) {
        if (autoLaunchM3uPicker) {
            m3uFilePicker.launch(
                arrayOf(
                    "audio/x-mpegurl",
                    "application/vnd.apple.mpegurl",
                    "application/x-mpegurl",
                    "text/plain",
                    "*/*"
                )
            )
        }
    }

    val previewCategories = remember(previewChannels.toList()) {
        previewChannels.map { it.category }.distinct().sorted()
    }
    val filteredPreview = remember(previewChannels.toList(), channelSearchQuery, channelCategoryFilter) {
        val q = channelSearchQuery.trim().lowercase(Locale.US)
        previewChannels.mapIndexedNotNull { idx, ch ->
            val catOk = channelCategoryFilter == "ALL" || ch.category.equals(channelCategoryFilter, ignoreCase = true)
            val qOk = q.isBlank() ||
                ch.channelName.lowercase(Locale.US).contains(q) ||
                ch.category.lowercase(Locale.US).contains(q)
            if (catOk && qOk) idx to ch else null
        }
    }

    val directStreamCount = previewChannels.count { it.resolvedImportStatus == PlaylistImportStatus.DIRECT_STREAM }
    val supportedWebCount = previewChannels.count { it.resolvedImportStatus == PlaylistImportStatus.SUPPORTED_WEBPAGE }
    val mixedCount = previewChannels.count { it.isMixedAudioVideo }

    // Fullscreen Test Playback overlay (dispatches to Native Media3 or WebView player)
    testingChannel?.let { testTarget ->
        val testLiveChannel = remember(testTarget, name, existingLogoUrl, relayBaseUrl) {
            testTarget.toLiveChannel(
                playlistName = name.ifBlank { "Playlist Preview" },
                playlistLogoUrl = existingLogoUrl,
                playlistRelayBaseUrl = relayBaseUrl
            )
        }
        BackHandler { testingChannel = null }
        if (testTarget.resolvedPlayerType == PlaylistPlayerType.WEB) {
            LiveWebPlayerScreen(
                channel = testLiveChannel,
                isPreviewMode = true,
                onBack = { testingChannel = null },
                modifier = Modifier.fillMaxSize()
            )
        } else {
            LiveTvPlayerScreen(
                channel = testLiveChannel,
                allChannels = emptyList(),
                preferences = LivePlaybackPreferences(),
                onSelectChannel = {},
                onToggleFavorite = {},
                onBack = { testingChannel = null }
            )
        }
        return
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(cs.background)
            .testTag("admin_playlist_editor_page")
    ) {
        // Editor Header
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .background(cs.surfaceVariant.copy(alpha = 0.55f))
                .padding(horizontal = 12.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            IconButton(
                onClick = onClose,
                modifier = Modifier
                    .minimumInteractiveComponentSize()
                    .testTag("playlist_editor_back_button")
            ) {
                Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back to playlists", tint = cs.onSurface)
            }
            Spacer(modifier = Modifier.width(6.dp))
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = if (editingPlaylist == null) "Create & Upload Playlist" else "Edit Playlist",
                    color = cs.onSurface,
                    fontSize = 16.sp,
                    fontWeight = FontWeight.Bold
                )
                Text(
                    text = "${previewChannels.size} channels ready (${previewChannels.count { it.isActive }} active)",
                    color = cs.onSurfaceVariant,
                    fontSize = 12.sp
                )
            }
        }

        // Sticky Long-Press Video + Audio Mix Action Bar (appears when 1 or 2 channels selected)
        if (mixSelectedIds.isNotEmpty()) {
            val videoCh = previewChannels.firstOrNull { it.id == mixVideoId }
            val audioCh = previewChannels.firstOrNull { it.id == mixAudioId }
            Surface(
                color = cs.primaryContainer.copy(alpha = 0.92f),
                tonalElevation = 6.dp,
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("playlist_mix_action_bar")
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 14.dp, vertical = 10.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            Icon(Icons.Rounded.MergeType, contentDescription = null, tint = cs.primary)
                            Text(
                                text = if (mixSelectedIds.size == 1) {
                                    "1 selected — long-press or tap the 2nd track (Audio/Video)"
                                } else {
                                    "Ready to Mix Video + Audio into 1 Channel"
                                },
                                color = cs.onPrimaryContainer,
                                fontSize = 13.sp,
                                fontWeight = FontWeight.Bold
                            )
                        }
                        IconButton(
                            onClick = {
                                mixSelectedIds.clear()
                                mixVideoId = null
                                mixAudioId = null
                                mixMergedName = ""
                            },
                            modifier = Modifier
                                .minimumInteractiveComponentSize()
                                .testTag("playlist_mix_cancel_button")
                        ) {
                            Icon(Icons.Rounded.Close, contentDescription = "Cancel mixing", tint = cs.onPrimaryContainer)
                        }
                    }

                    if (mixSelectedIds.size == 1) {
                        val single = previewChannels.firstOrNull { it.id == mixSelectedIds.first() }
                        if (single != null) {
                            Text(
                                text = "Selected: ${single.channelName} (${single.streamFormat})",
                                color = cs.onPrimaryContainer,
                                fontSize = 12.sp
                            )
                        }
                    } else if (videoCh != null && audioCh != null) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                                Text(
                                    text = "Video: ${videoCh.channelName}",
                                    color = cs.onPrimaryContainer,
                                    fontSize = 12.sp,
                                    fontWeight = FontWeight.SemiBold,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                                Text(
                                    text = "Audio: ${audioCh.channelName}",
                                    color = cs.primary,
                                    fontSize = 12.sp,
                                    fontWeight = FontWeight.SemiBold,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                            OutlinedButton(
                                onClick = {
                                    val prevV = mixVideoId
                                    mixVideoId = mixAudioId
                                    mixAudioId = prevV
                                    val newVideo = previewChannels.firstOrNull { it.id == mixVideoId }
                                    if (newVideo != null) mixMergedName = newVideo.channelName
                                },
                                modifier = Modifier
                                    .height(44.dp)
                                    .testTag("playlist_mix_swap_button")
                            ) {
                                Icon(Icons.Rounded.SwapHoriz, contentDescription = null, modifier = Modifier.size(16.dp))
                                Spacer(modifier = Modifier.width(4.dp))
                                Text("Swap", fontSize = 12.sp)
                            }
                        }

                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            OutlinedTextField(
                                value = mixMergedName,
                                onValueChange = { mixMergedName = it },
                                label = { Text("Combined Channel Name") },
                                singleLine = true,
                                modifier = Modifier
                                    .weight(1f)
                                    .testTag("playlist_mix_name_input")
                            )
                            Button(
                                onClick = {
                                    val vId = mixVideoId ?: return@Button
                                    val aId = mixAudioId ?: return@Button
                                    val mixed = PlaylistChannelMixer.mixChannelsIntoList(
                                        channels = previewChannels.toList(),
                                        videoChannelId = vId,
                                        audioChannelId = aId,
                                        mergedName = mixMergedName
                                    )
                                    previewChannels.clear()
                                    previewChannels.addAll(mixed)
                                    channelsModifiedOrImported = true
                                    val doneName = mixMergedName.ifBlank { videoCh.channelName }
                                    mixSelectedIds.clear()
                                    mixVideoId = null
                                    mixAudioId = null
                                    mixMergedName = ""
                                    businessViewModel.postStatusMessage("Mixed \"$doneName\" (Video + Audio)")
                                },
                                modifier = Modifier
                                    .height(48.dp)
                                    .testTag("playlist_mix_confirm_button")
                            ) {
                                Icon(Icons.Rounded.MergeType, contentDescription = null, modifier = Modifier.size(18.dp))
                                Spacer(modifier = Modifier.width(6.dp))
                                Text("Mix", fontWeight = FontWeight.Bold)
                            }
                        }
                    }
                }
            }
        }

        LazyColumn(
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth()
                .testTag("playlist_editor_lazy_list"),
            contentPadding = PaddingValues(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            // 1. M3U / M3U8 Upload Box
            item {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(16.dp))
                        .background(cs.surfaceVariant)
                        .border(1.dp, cs.primary.copy(alpha = 0.35f), RoundedCornerShape(16.dp))
                        .padding(14.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Icon(Icons.Rounded.UploadFile, contentDescription = null, tint = cs.primary, modifier = Modifier.size(22.dp))
                        Spacer(modifier = Modifier.width(8.dp))
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = "Playlist File (.m3u / .m3u8)",
                                color = cs.onSurface,
                                fontSize = 14.sp,
                                fontWeight = FontWeight.Bold
                            )
                            Text(
                                text = if (importFileName.isNotBlank()) {
                                    "Loaded: $importFileName"
                                } else if (existingSourceFileUrl.isNotBlank()) {
                                    "Stored source attached — upload a new file to replace"
                                } else {
                                    "Inspects response headers & payloads for HLS, DASH, audio, video, and webpage players"
                                },
                                color = cs.onSurfaceVariant,
                                fontSize = 12.sp
                            )
                        }
                    }

                    Button(
                        onClick = {
                            m3uFilePicker.launch(
                                arrayOf(
                                    "audio/x-mpegurl",
                                    "application/vnd.apple.mpegurl",
                                    "application/x-mpegurl",
                                    "text/plain",
                                    "*/*"
                                )
                            )
                        },
                        enabled = !isParsingFile && !initialIsBusy,
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(48.dp)
                            .testTag("playlist_upload_m3u_button")
                    ) {
                        if (isParsingFile) {
                            CircularProgressIndicator(modifier = Modifier.size(18.dp), strokeWidth = 2.dp, color = cs.onPrimary)
                            Spacer(modifier = Modifier.width(8.dp))
                            Text(inspectionStatusText ?: "Inspecting Playlist...")
                        } else {
                            Icon(Icons.Rounded.UploadFile, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(modifier = Modifier.width(8.dp))
                            Text(if (editingPlaylist == null) "Select .m3u or .m3u8 File" else "Re-upload / Replace .m3u File")
                        }
                    }

                    if (previewChannels.isNotEmpty() || rejectedEntries.isNotEmpty()) {
                        OutlinedButton(
                            enabled = !isParsingFile && !initialIsBusy,
                            onClick = {
                                scope.launch {
                                    isParsingFile = true
                                    inspectionStatusText = "Inspecting ${previewChannels.size} channel sources..."
                                    try {
                                        val updatedChannels = previewChannels.toList().map { ch ->
                                            val outcome = sourceInspector.inspectChannel(ch)
                                            if (outcome.status.isImportable && outcome.recommendedPlayerType != null) {
                                                ch.copy(
                                                    streamFormat = outcome.detectedFormat,
                                                    importStatus = outcome.status.name,
                                                    statusReason = outcome.reason
                                                )
                                            } else {
                                                ch.copy(
                                                    importStatus = outcome.status.name,
                                                    statusReason = outcome.reason
                                                )
                                            }
                                        }
                                        previewChannels.clear()
                                        previewChannels.addAll(updatedChannels)
                                        channelsModifiedOrImported = true
                                        businessViewModel.postStatusMessage(
                                            "Inspected ${updatedChannels.size} sources"
                                        )
                                    } finally {
                                        inspectionStatusText = null
                                        isParsingFile = false
                                    }
                                }
                            },
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(48.dp)
                                .testTag("playlist_reinspect_button")
                        ) {
                            Icon(Icons.Rounded.Refresh, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(modifier = Modifier.width(8.dp))
                            Text("Re-Inspect All Sources")
                        }
                    }
                }
            }

            // 2. Playlist Branding & Metadata
            item {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(16.dp))
                        .background(cs.surfaceVariant)
                        .padding(14.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Text("Playlist Details & Branding", color = cs.onSurface, fontSize = 14.sp, fontWeight = FontWeight.Bold)

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        Box(
                            modifier = Modifier
                                .size(76.dp)
                                .clip(RoundedCornerShape(14.dp))
                                .background(cs.surface)
                                .border(1.dp, cs.outline.copy(alpha = 0.35f), RoundedCornerShape(14.dp))
                                .clickable {
                                    logoPicker.launch(
                                        PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)
                                    )
                                }
                                .testTag("playlist_pick_logo_button"),
                            contentAlignment = Alignment.Center
                        ) {
                            val displayModel: Any? = pendingLogoUri ?: existingLogoUrl.takeIf { it.isNotBlank() }
                            if (displayModel != null) {
                                AsyncImage(
                                    model = displayModel,
                                    contentDescription = "Playlist cover logo",
                                    contentScale = ContentScale.Crop,
                                    modifier = Modifier.fillMaxSize()
                                )
                            } else {
                                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                                    Icon(Icons.Rounded.AddPhotoAlternate, contentDescription = "Pick playlist logo", tint = cs.primary)
                                    Text("Logo", color = cs.onSurfaceVariant, fontSize = 11.sp)
                                }
                            }
                        }

                        Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                            OutlinedButton(
                                onClick = {
                                    logoPicker.launch(
                                        PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)
                                    )
                                },
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .height(48.dp)
                            ) {
                                Icon(Icons.Rounded.AddPhotoAlternate, contentDescription = null, modifier = Modifier.size(18.dp))
                                Spacer(modifier = Modifier.width(6.dp))
                                Text(if (pendingLogoUri != null || existingLogoUrl.isNotBlank()) "Change Logo Image" else "Upload Playlist Logo")
                            }
                            OutlinedTextField(
                                value = existingLogoUrl,
                                onValueChange = { existingLogoUrl = it },
                                label = { Text("Or Paste Logo URL") },
                                singleLine = true,
                                modifier = Modifier.fillMaxWidth()
                            )
                        }
                    }

                    OutlinedTextField(
                        value = name,
                        onValueChange = { name = it },
                        label = { Text("Playlist Name (e.g. Beyond Sports)") },
                        singleLine = true,
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("playlist_editor_name_input")
                    )

                    OutlinedTextField(
                        value = description,
                        onValueChange = { description = it },
                        label = { Text("Description (optional)") },
                        maxLines = 3,
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("playlist_editor_description_input")
                    )

                    OutlinedTextField(
                        value = category,
                        onValueChange = { category = it },
                        label = { Text("Category") },
                        singleLine = true,
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("playlist_editor_category_input")
                    )

                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        SuggestedPlaylistCategories.forEach { catOption ->
                            FilterChip(
                                selected = category.equals(catOption, ignoreCase = true),
                                onClick = { category = catOption },
                                label = { Text(catOption, fontSize = 12.sp) }
                            )
                        }
                    }

                    OutlinedTextField(
                        value = relayBaseUrl,
                        onValueChange = { relayBaseUrl = it },
                        label = { Text("Licensed CDN Relay Base URL (optional)") },
                        singleLine = true,
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("playlist_editor_relay_input")
                    )

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text("Enable Playlist", color = cs.onSurface, fontWeight = FontWeight.SemiBold, fontSize = 14.sp)
                            Text("Controls whether users can access this playlist", color = cs.onSurfaceVariant, fontSize = 12.sp)
                        }
                        Switch(
                            checked = isActive,
                            onCheckedChange = { isActive = it },
                            modifier = Modifier.testTag("playlist_editor_active_switch")
                        )
                    }
                }
            }

            // 3. Detailed Import Diagnostics & Rejected Entries
            if (totalEntriesFound > 0 || rejectedEntries.isNotEmpty() || duplicateCount > 0 || previewChannels.isNotEmpty()) {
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
                            Icon(Icons.Rounded.CheckCircle, contentDescription = null, tint = Color(0xFF22C55E), modifier = Modifier.size(18.dp))
                            Spacer(modifier = Modifier.width(6.dp))
                            Text(
                                text = "Import Summary: ${previewChannels.size} ready · $duplicateCount duplicates · ${rejectedEntries.size} unsupported",
                                color = cs.onSurface,
                                fontWeight = FontWeight.Bold,
                                fontSize = 13.sp
                            )
                        }

                        FlowRow(
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            StatusCountPill("Direct Stream: $directStreamCount", Color(0xFF22C55E))
                            StatusCountPill("Web Player: $supportedWebCount", cs.primary)
                            if (mixedCount > 0) {
                                StatusCountPill("Video+Audio Mixed: $mixedCount", Color(0xFFA855F7))
                            }
                            if (duplicateCount > 0) {
                                StatusCountPill("Duplicates: $duplicateCount", cs.onSurfaceVariant)
                            }
                            if (rejectedEntries.isNotEmpty()) {
                                StatusCountPill("Skipped: ${rejectedEntries.size}", Color(0xFFEF4444))
                            }
                            if (detectedReviewGroups.isNotEmpty()) {
                                StatusCountPill(
                                    label = "Multi-Server Groups: ${detectedReviewGroups.size}",
                                    tint = Color(0xFF14B8A6)
                                )
                            }
                        }

                        if (detectedReviewGroups.isNotEmpty()) {
                            OutlinedButton(
                                onClick = { showReviewGroupingDialog = true },
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .testTag("playlist_open_review_groups_button")
                            ) {
                                Icon(Icons.Rounded.MergeType, contentDescription = null, modifier = Modifier.size(16.dp))
                                Spacer(modifier = Modifier.width(6.dp))
                                Text("Review & Group Multi-Server Channels (${detectedReviewGroups.size})")
                            }
                        }

                        if (rejectedEntries.isNotEmpty()) {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clip(RoundedCornerShape(10.dp))
                                    .background(Color(0xFFEF4444).copy(alpha = 0.14f))
                                    .clickable { showRejectedPanel = !showRejectedPanel }
                                    .padding(10.dp)
                                    .testTag("playlist_toggle_rejected_panel"),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Icon(Icons.Rounded.ErrorOutline, contentDescription = null, tint = Color(0xFFEF4444), modifier = Modifier.size(18.dp))
                                Spacer(modifier = Modifier.width(8.dp))
                                Text(
                                    text = "${rejectedEntries.size} unsupported, invalid, or unavailable entries",
                                    color = cs.onSurface,
                                    fontSize = 12.sp,
                                    fontWeight = FontWeight.SemiBold,
                                    modifier = Modifier.weight(1f)
                                )
                                Icon(
                                    imageVector = if (showRejectedPanel) Icons.Rounded.ExpandLess else Icons.Rounded.ExpandMore,
                                    contentDescription = "Toggle unsupported entries",
                                    tint = cs.onSurface
                                )
                            }

                            if (showRejectedPanel) {
                                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                                    rejectedEntries.take(30).forEach { rej ->
                                        Column(
                                            modifier = Modifier
                                                .fillMaxWidth()
                                                .clip(RoundedCornerShape(8.dp))
                                                .background(cs.surface)
                                                .padding(8.dp),
                                            verticalArrangement = Arrangement.spacedBy(3.dp)
                                        ) {
                                            Row(
                                                modifier = Modifier.fillMaxWidth(),
                                                horizontalArrangement = Arrangement.SpaceBetween,
                                                verticalAlignment = Alignment.CenterVertically
                                            ) {
                                                Text(
                                                    text = "Line ${rej.lineNumber}: ${rej.channelName}",
                                                    color = cs.onSurface,
                                                    fontSize = 12.sp,
                                                    fontWeight = FontWeight.SemiBold,
                                                    modifier = Modifier.weight(1f),
                                                    maxLines = 1,
                                                    overflow = TextOverflow.Ellipsis
                                                )
                                                Surface(
                                                    color = Color(0xFFEF4444).copy(alpha = 0.16f),
                                                    shape = RoundedCornerShape(6.dp)
                                                ) {
                                                    Text(
                                                        text = rej.status.label,
                                                        color = Color(0xFFEF4444),
                                                        fontSize = 10.sp,
                                                        fontWeight = FontWeight.Bold,
                                                        modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp)
                                                    )
                                                }
                                            }
                                            val httpMeta = listOfNotNull(
                                                rej.httpStatus?.let { "HTTP $it" },
                                                rej.contentType.takeIf { it.isNotBlank() }
                                            ).joinToString(" · ")
                                            Text(
                                                text = if (httpMeta.isNotBlank()) "${rej.reason} ($httpMeta)" else rej.reason,
                                                color = Color(0xFFEF4444),
                                                fontSize = 11.sp
                                            )
                                            Text(
                                                text = rej.streamUrl,
                                                color = cs.onSurfaceVariant,
                                                fontSize = 11.sp,
                                                maxLines = 1,
                                                overflow = TextOverflow.Ellipsis
                                            )
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            }

            // 4. Channel Preview, Mix Hint & Add Channel Controls
            item {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(
                        text = "Channel Preview (${filteredPreview.size} shown / ${previewChannels.size} total)",
                        color = cs.onBackground,
                        fontSize = 14.sp,
                        fontWeight = FontWeight.Bold
                    )

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        OutlinedButton(
                            onClick = { showLiveChannelPickerDialog = true },
                            contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp),
                            modifier = Modifier
                                .weight(1f)
                                .height(44.dp)
                                .testTag("playlist_add_from_live_button")
                        ) {
                            Icon(Icons.Rounded.LiveTv, contentDescription = null, modifier = Modifier.size(16.dp))
                            Spacer(modifier = Modifier.width(6.dp))
                            Text("Add from Live TV", fontSize = 12.sp, fontWeight = FontWeight.SemiBold, maxLines = 1)
                        }

                        OutlinedButton(
                            onClick = { showAddChannelDialog = true },
                            contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp),
                            modifier = Modifier
                                .weight(1f)
                                .height(44.dp)
                                .testTag("playlist_add_channel_button")
                        ) {
                            Icon(Icons.Rounded.Add, contentDescription = null, modifier = Modifier.size(16.dp))
                            Spacer(modifier = Modifier.width(6.dp))
                            Text("Add Custom", fontSize = 12.sp, fontWeight = FontWeight.SemiBold, maxLines = 1)
                        }
                    }

                    if (previewChannels.size >= 2) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(10.dp))
                                .background(cs.primary.copy(alpha = 0.09f))
                                .padding(horizontal = 10.dp, vertical = 8.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Icon(Icons.Rounded.MergeType, contentDescription = null, tint = cs.primary, modifier = Modifier.size(18.dp))
                            Text(
                                text = "Long-press a video channel & an audio channel, then tap Mix to combine them into one channel.",
                                color = cs.onSurface,
                                fontSize = 11.5.sp
                            )
                        }
                    }

                    OutlinedTextField(
                        value = channelSearchQuery,
                        onValueChange = { channelSearchQuery = it },
                        leadingIcon = { Icon(Icons.Rounded.Search, contentDescription = null) },
                        label = { Text("Search imported channels") },
                        singleLine = true,
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("playlist_channel_preview_search")
                    )
                    if (previewCategories.isNotEmpty()) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .horizontalScroll(rememberScrollState()),
                            horizontalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            FilterChip(
                                selected = channelCategoryFilter == "ALL",
                                onClick = { channelCategoryFilter = "ALL" },
                                label = { Text("All (${previewChannels.size})") }
                            )
                            previewCategories.forEach { cat ->
                                FilterChip(
                                    selected = channelCategoryFilter == cat,
                                    onClick = { channelCategoryFilter = cat },
                                    label = { Text(cat) }
                                )
                            }
                        }
                    }
                }
            }

            if (filteredPreview.isEmpty()) {
                item {
                    Surface(
                        color = cs.surfaceVariant,
                        shape = RoundedCornerShape(14.dp),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Column(
                            modifier = Modifier.padding(20.dp),
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            Icon(Icons.AutoMirrored.Rounded.QueueMusic, contentDescription = null, tint = cs.primary, modifier = Modifier.size(30.dp))
                            Text(
                                text = if (previewChannels.isEmpty()) {
                                    "Upload a .m3u or .m3u8 file above, or tap Add Channel"
                                } else {
                                    "No channels match your current filter"
                                },
                                color = cs.onSurfaceVariant,
                                fontSize = 13.sp
                            )
                        }
                    }
                }
            } else {
                itemsIndexed(
                    items = filteredPreview,
                    key = { _, pair -> pair.second.id }
                ) { _, (actualIndex, ch) ->
                    val isSelectedForMix = mixSelectedIds.contains(ch.id)
                    val mixRoleLabel = when {
                        ch.id == mixVideoId -> "SELECTED · VIDEO"
                        ch.id == mixAudioId -> "SELECTED · AUDIO"
                        isSelectedForMix -> "SELECTED"
                        else -> null
                    }
                    val statusColor = when (ch.resolvedImportStatus) {
                        PlaylistImportStatus.DIRECT_STREAM -> Color(0xFF22C55E)
                        PlaylistImportStatus.SUPPORTED_WEBPAGE -> cs.primary
                        else -> Color(0xFFF59E0B)
                    }
                    Surface(
                        color = if (isSelectedForMix) cs.primary.copy(alpha = 0.14f) else cs.surfaceVariant,
                        shape = RoundedCornerShape(14.dp),
                        modifier = Modifier
                            .fillMaxWidth()
                            .then(
                                if (isSelectedForMix) {
                                    Modifier.border(2.dp, cs.primary, RoundedCornerShape(14.dp))
                                } else {
                                    Modifier
                                }
                            )
                            .combinedClickable(
                                onLongClick = { toggleMixSelection(ch) },
                                onClick = {
                                    if (mixSelectedIds.isNotEmpty()) {
                                        toggleMixSelection(ch)
                                    }
                                }
                            )
                            .testTag("playlist_preview_channel_$actualIndex")
                    ) {
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(10.dp),
                            verticalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            if (mixRoleLabel != null || ch.isMixedAudioVideo) {
                                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                    mixRoleLabel?.let { role ->
                                        StatusCountPill(role, cs.primary)
                                    }
                                    if (ch.isMixedAudioVideo) {
                                        Surface(
                                            color = Color(0xFFA855F7).copy(alpha = 0.18f),
                                            shape = RoundedCornerShape(999.dp),
                                            modifier = Modifier.testTag("playlist_channel_mixed_badge_$actualIndex")
                                        ) {
                                            Row(
                                                modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp),
                                                verticalAlignment = Alignment.CenterVertically,
                                                horizontalArrangement = Arrangement.spacedBy(4.dp)
                                            ) {
                                                Icon(
                                                    imageVector = Icons.Rounded.MusicNote,
                                                    contentDescription = null,
                                                    tint = Color(0xFFA855F7),
                                                    modifier = Modifier.size(12.dp)
                                                )
                                                Text(
                                                    text = "Video + Audio Mixed",
                                                    color = Color(0xFFA855F7),
                                                    fontSize = 10.sp,
                                                    fontWeight = FontWeight.Bold
                                                )
                                            }
                                        }
                                    }
                                }
                            }

                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(10.dp)
                            ) {
                                Box(
                                    modifier = Modifier
                                        .size(46.dp)
                                        .clip(RoundedCornerShape(10.dp))
                                        .background(cs.surface),
                                    contentAlignment = Alignment.Center
                                ) {
                                    if (ch.logoUrl.isNotBlank()) {
                                        AsyncImage(
                                            model = ch.logoUrl,
                                            contentDescription = ch.channelName,
                                            contentScale = ContentScale.Crop,
                                            modifier = Modifier.fillMaxSize()
                                        )
                                    } else {
                                        Icon(Icons.AutoMirrored.Rounded.QueueMusic, contentDescription = null, tint = cs.primary, modifier = Modifier.size(20.dp))
                                    }
                                }

                                Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                                    Text(
                                        text = "#${actualIndex + 1} ${ch.channelName}",
                                        color = cs.onSurface,
                                        fontSize = 13.sp,
                                        fontWeight = FontWeight.Bold,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                    Text(
                                        text = "${ch.category} · ${ch.streamFormat} · ${ch.resolvedImportStatus.label}",
                                        color = statusColor,
                                        fontSize = 11.sp,
                                        fontWeight = FontWeight.SemiBold,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                    Text(
                                        text = ch.streamUrl,
                                        color = cs.onSurfaceVariant,
                                        fontSize = 11.sp,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                    if (ch.isMixedAudioVideo) {
                                        Text(
                                            text = "Audio: ${ch.audioStreamUrl}",
                                            color = Color(0xFFA855F7),
                                            fontSize = 10.5.sp,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                    }
                                }

                                Switch(
                                    checked = ch.isActive,
                                    onCheckedChange = { checked ->
                                        previewChannels[actualIndex] = ch.copy(isActive = checked)
                                        channelsModifiedOrImported = true
                                    }
                                )
                            }

                            // Player selector + Test Playback + Mix quick-select + Reorder + Edit + Delete
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(6.dp)
                            ) {
                                val nextType = if (ch.resolvedPlayerType == PlaylistPlayerType.NATIVE) {
                                    PlaylistPlayerType.WEB
                                } else {
                                    PlaylistPlayerType.NATIVE
                                }
                                FilterChip(
                                    selected = ch.resolvedPlayerType == PlaylistPlayerType.WEB,
                                    onClick = {
                                        previewChannels[actualIndex] = ch.copy(playerType = nextType.code)
                                        channelsModifiedOrImported = true
                                    },
                                    leadingIcon = {
                                        Icon(
                                            imageVector = if (ch.resolvedPlayerType == PlaylistPlayerType.WEB) {
                                                Icons.Rounded.Language
                                            } else {
                                                Icons.Rounded.LiveTv
                                            },
                                            contentDescription = null,
                                            modifier = Modifier.size(16.dp)
                                        )
                                    },
                                    label = {
                                        Text(
                                            text = ch.resolvedPlayerType.label,
                                            fontSize = 11.sp,
                                            fontWeight = FontWeight.SemiBold
                                        )
                                    },
                                    modifier = Modifier.testTag("playlist_channel_player_toggle_$actualIndex")
                                )

                                OutlinedButton(
                                    onClick = { testingChannel = ch },
                                    contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp),
                                    modifier = Modifier
                                        .height(38.dp)
                                        .testTag("playlist_channel_test_button_$actualIndex")
                                ) {
                                    Icon(Icons.Rounded.PlayArrow, contentDescription = null, modifier = Modifier.size(16.dp))
                                    Spacer(modifier = Modifier.width(4.dp))
                                    Text("Test", fontSize = 12.sp)
                                }

                                Spacer(modifier = Modifier.weight(1f))

                                IconButton(
                                    enabled = actualIndex > 0,
                                    onClick = {
                                        val prev = previewChannels[actualIndex - 1]
                                        previewChannels[actualIndex - 1] = ch
                                        previewChannels[actualIndex] = prev
                                        channelsModifiedOrImported = true
                                    },
                                    modifier = Modifier.minimumInteractiveComponentSize()
                                ) {
                                    Icon(Icons.Rounded.ArrowUpward, contentDescription = "Move channel up")
                                }

                                IconButton(
                                    enabled = actualIndex < previewChannels.lastIndex,
                                    onClick = {
                                        val next = previewChannels[actualIndex + 1]
                                        previewChannels[actualIndex + 1] = ch
                                        previewChannels[actualIndex] = next
                                        channelsModifiedOrImported = true
                                    },
                                    modifier = Modifier.minimumInteractiveComponentSize()
                                ) {
                                    Icon(Icons.Rounded.ArrowDownward, contentDescription = "Move channel down")
                                }

                                IconButton(
                                    onClick = { editingChannelTarget = actualIndex to ch },
                                    modifier = Modifier
                                        .minimumInteractiveComponentSize()
                                        .testTag("playlist_channel_edit_button_$actualIndex")
                                ) {
                                    Icon(Icons.Rounded.Edit, contentDescription = "Edit channel details")
                                }

                                IconButton(
                                    onClick = {
                                        mixSelectedIds.remove(ch.id)
                                        previewChannels.removeAt(actualIndex)
                                        channelsModifiedOrImported = true
                                    },
                                    modifier = Modifier.minimumInteractiveComponentSize()
                                ) {
                                    Icon(Icons.Rounded.Delete, contentDescription = "Remove channel", tint = Color(0xFFEF4444))
                                }
                            }
                        }
                    }
                }
            }
        }

        // Sticky Save Draft & Publish / Update Actions
        Surface(
            color = cs.surfaceVariant,
            tonalElevation = 4.dp,
            modifier = Modifier.fillMaxWidth()
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 14.dp, vertical = 10.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                if (!uploadProgress.isNullOrBlank()) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        CircularProgressIndicator(modifier = Modifier.size(16.dp), strokeWidth = 2.dp)
                        Text(uploadProgress, color = cs.primary, fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
                    }
                }
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    OutlinedButton(
                        enabled = !initialIsBusy && name.isNotBlank(),
                        onClick = {
                            businessViewModel.adminSaveCompletePlaylist(
                                id = editingPlaylist?.id,
                                name = name,
                                description = description,
                                existingLogoUrl = existingLogoUrl,
                                pendingLogoUri = pendingLogoUri,
                                category = category,
                                isActive = isActive,
                                isPublished = false,
                                existingSourceFileUrl = existingSourceFileUrl,
                                pendingM3uFileName = importFileName.takeIf { !pendingM3uRawContent.isNullOrBlank() },
                                pendingM3uRawContent = pendingM3uRawContent,
                                relayBaseUrl = relayBaseUrl,
                                channels = if (channelsModifiedOrImported) previewChannels.toList() else null,
                                onSaved = { onClose() }
                            )
                        },
                        modifier = Modifier
                            .weight(1f)
                            .height(48.dp)
                            .testTag("playlist_save_draft_button")
                    ) {
                        Icon(Icons.Rounded.Save, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(modifier = Modifier.width(6.dp))
                        Text("Save Draft")
                    }

                    Button(
                        enabled = !initialIsBusy && name.isNotBlank() && previewChannels.any { it.isActive },
                        onClick = {
                            businessViewModel.adminSaveCompletePlaylist(
                                id = editingPlaylist?.id,
                                name = name,
                                description = description,
                                existingLogoUrl = existingLogoUrl,
                                pendingLogoUri = pendingLogoUri,
                                category = category,
                                isActive = isActive,
                                isPublished = true,
                                existingSourceFileUrl = existingSourceFileUrl,
                                pendingM3uFileName = importFileName.takeIf { !pendingM3uRawContent.isNullOrBlank() },
                                pendingM3uRawContent = pendingM3uRawContent,
                                relayBaseUrl = relayBaseUrl,
                                channels = if (channelsModifiedOrImported) previewChannels.toList() else null,
                                onSaved = { onClose() }
                            )
                        },
                        modifier = Modifier
                            .weight(1f)
                            .height(48.dp)
                            .testTag("playlist_publish_button")
                    ) {
                        Icon(Icons.Rounded.Publish, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(modifier = Modifier.width(6.dp))
                        Text(if (editingPlaylist?.isPublished == true) "Update Published" else "Publish Playlist")
                    }
                }
            }
        }
    }

    // Edit Channel Dialog (including Separate Audio URL & Unmix button)
    editingChannelTarget?.let { (targetIdx, targetCh) ->
        var editName by remember(targetCh.id) { mutableStateOf(targetCh.channelName) }
        var editCategory by remember(targetCh.id) { mutableStateOf(targetCh.category) }
        var editStreamUrl by remember(targetCh.id) { mutableStateOf(targetCh.streamUrl) }
        var editAudioUrl by remember(targetCh.id) { mutableStateOf(targetCh.audioStreamUrl) }
        var editLogo by remember(targetCh.id) { mutableStateOf(targetCh.logoUrl) }
        var editRelay by remember(targetCh.id) { mutableStateOf(targetCh.relayUrl) }
        var editPlayerType by remember(targetCh.id) { mutableStateOf(targetCh.resolvedPlayerType) }
        var isUploadingChannelLogo by remember(targetCh.id) { mutableStateOf(false) }

        val channelLogoPicker = rememberLauncherForActivityResult(
            contract = ActivityResultContracts.PickVisualMedia()
        ) { uri ->
            if (uri != null) {
                isUploadingChannelLogo = true
                businessViewModel.adminUploadChannelLogo(uri) { result ->
                    isUploadingChannelLogo = false
                    result.onSuccess { uploadedUrl ->
                        editLogo = uploadedUrl
                    }
                }
            }
        }

        AlertDialog(
            onDismissRequest = { editingChannelTarget = null },
            title = { Text("Edit Channel") },
            text = {
                Column(
                    modifier = Modifier.verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    OutlinedTextField(
                        value = editName,
                        onValueChange = { editName = it },
                        label = { Text("Channel Name") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                    OutlinedTextField(
                        value = editCategory,
                        onValueChange = { editCategory = it },
                        label = { Text("Category") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                    OutlinedTextField(
                        value = editStreamUrl,
                        onValueChange = { editStreamUrl = it },
                        label = { Text("Video Stream or Web Player URL") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                    OutlinedTextField(
                        value = editAudioUrl,
                        onValueChange = { editAudioUrl = it },
                        label = { Text("Mixed Audio Stream URL (optional)") },
                        singleLine = true,
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("edit_channel_audio_input")
                    )
                    if (editAudioUrl.isNotBlank()) {
                        TextButton(
                            onClick = { editAudioUrl = "" },
                            contentPadding = PaddingValues(horizontal = 4.dp)
                        ) {
                            Text("Unmix / Clear Separate Audio Track", color = Color(0xFFEF4444), fontSize = 12.sp)
                        }
                    }

                    Text("Player Engine", fontSize = 12.sp, fontWeight = FontWeight.SemiBold, color = cs.onSurfaceVariant)
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        PlaylistPlayerType.entries.forEach { option ->
                            FilterChip(
                                selected = editPlayerType == option,
                                onClick = { editPlayerType = option },
                                label = { Text(option.label, fontSize = 12.sp) }
                            )
                        }
                    }

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        OutlinedButton(
                            enabled = !isUploadingChannelLogo,
                            onClick = {
                                channelLogoPicker.launch(
                                    PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)
                                )
                            },
                            modifier = Modifier.weight(1f)
                        ) {
                            if (isUploadingChannelLogo) {
                                CircularProgressIndicator(modifier = Modifier.size(16.dp), strokeWidth = 2.dp)
                                Spacer(modifier = Modifier.width(6.dp))
                                Text("Uploading...")
                            } else {
                                Icon(Icons.Rounded.AddPhotoAlternate, contentDescription = null, modifier = Modifier.size(16.dp))
                                Spacer(modifier = Modifier.width(6.dp))
                                Text("Upload Logo")
                            }
                        }
                    }

                    OutlinedTextField(
                        value = editLogo,
                        onValueChange = { editLogo = it },
                        label = { Text("Logo URL") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                    OutlinedTextField(
                        value = editRelay,
                        onValueChange = { editRelay = it },
                        label = { Text("Licensed Relay URL (optional)") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                }
            },
            confirmButton = {
                Button(
                    enabled = editName.isNotBlank() && editStreamUrl.isNotBlank() && !isUploadingChannelLogo,
                    onClick = {
                        if (targetIdx in previewChannels.indices) {
                            previewChannels[targetIdx] = targetCh.copy(
                                channelName = editName.trim(),
                                category = editCategory.trim().ifBlank { "General" },
                                streamUrl = editStreamUrl.trim(),
                                audioStreamUrl = editAudioUrl.trim(),
                                logoUrl = editLogo.trim(),
                                relayUrl = editRelay.trim(),
                                playerType = editPlayerType.code
                            )
                            channelsModifiedOrImported = true
                        }
                        editingChannelTarget = null
                    }
                ) {
                    Text("Apply")
                }
            },
            dismissButton = {
                TextButton(onClick = { editingChannelTarget = null }) {
                    Text("Cancel")
                }
            }
        )
    }

    // Add Single Channel Dialog (useful when editing existing playlists or mixing tracks manually)
    if (showAddChannelDialog) {
        var addName by remember { mutableStateOf("") }
        var addCat by remember { mutableStateOf(category.ifBlank { "General" }) }
        var addStreamUrl by remember { mutableStateOf("") }
        var addAudioUrl by remember { mutableStateOf("") }
        var addLogoUrl by remember { mutableStateOf("") }
        var addPlayerType by remember { mutableStateOf(PlaylistPlayerType.NATIVE) }

        AlertDialog(
            onDismissRequest = { showAddChannelDialog = false },
            title = { Text("Add Channel to Playlist") },
            text = {
                Column(
                    modifier = Modifier.verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    OutlinedTextField(
                        value = addName,
                        onValueChange = { addName = it },
                        label = { Text("Channel Name") },
                        singleLine = true,
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("add_channel_name_input")
                    )
                    OutlinedTextField(
                        value = addCat,
                        onValueChange = { addCat = it },
                        label = { Text("Category") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                    OutlinedTextField(
                        value = addStreamUrl,
                        onValueChange = { addStreamUrl = it },
                        label = { Text("Video Stream or Webpage URL") },
                        singleLine = true,
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("add_channel_url_input")
                    )
                    OutlinedTextField(
                        value = addAudioUrl,
                        onValueChange = { addAudioUrl = it },
                        label = { Text("Separate Audio Stream URL (optional)") },
                        singleLine = true,
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("add_channel_audio_input")
                    )
                    OutlinedTextField(
                        value = addLogoUrl,
                        onValueChange = { addLogoUrl = it },
                        label = { Text("Logo URL (optional)") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        PlaylistPlayerType.entries.forEach { option ->
                            FilterChip(
                                selected = addPlayerType == option,
                                onClick = { addPlayerType = option },
                                label = { Text(option.label, fontSize = 12.sp) }
                            )
                        }
                    }
                }
            },
            confirmButton = {
                Button(
                    enabled = addName.isNotBlank() && addStreamUrl.isNotBlank(),
                    onClick = {
                        val fmt = if (addPlayerType == PlaylistPlayerType.WEB) "WEB" else "HLS"
                        val status = if (addPlayerType == PlaylistPlayerType.WEB) {
                            PlaylistImportStatus.SUPPORTED_WEBPAGE.name
                        } else {
                            PlaylistImportStatus.DIRECT_STREAM.name
                        }
                        previewChannels.add(
                            ManagedPlaylistChannel(
                                id = UUID.randomUUID().toString(),
                                playlistId = editingPlaylist?.id.orEmpty(),
                                channelName = addName.trim(),
                                streamUrl = addStreamUrl.trim(),
                                audioStreamUrl = addAudioUrl.trim(),
                                logoUrl = addLogoUrl.trim(),
                                category = addCat.trim().ifBlank { "General" },
                                streamFormat = fmt,
                                playerType = addPlayerType.code,
                                importStatus = status,
                                channelOrder = previewChannels.size,
                                isActive = true
                            )
                        )
                        channelsModifiedOrImported = true
                        showAddChannelDialog = false
                    },
                    modifier = Modifier.testTag("add_channel_confirm_button")
                ) {
                    Text("Add")
                }
            },
            dismissButton = {
                TextButton(onClick = { showAddChannelDialog = false }) {
                    Text("Cancel")
                }
            }
        )
    }

    if (showLiveChannelPickerDialog) {
        val existingUrls = remember(previewChannels.toList()) {
            previewChannels.map { it.streamUrl.trim().lowercase(Locale.US) }.toSet()
        }
        PlaylistLiveChannelPickerDialog(
            liveViewModel = liveViewModel,
            initialLiveChannels = initialLiveChannels,
            existingStreamUrls = existingUrls,
            onAddChannels = { selected ->
                val baseOrder = previewChannels.size
                val existingLower = previewChannels.map { it.streamUrl.trim().lowercase(Locale.US) }.toMutableSet()
                var addedCount = 0
                selected.forEach { liveCh ->
                    val normalizedUrl = liveCh.streamUrl.trim().lowercase(Locale.US)
                    if (normalizedUrl.isNotBlank() && existingLower.add(normalizedUrl)) {
                        previewChannels.add(
                            ManagedPlaylistChannel.fromLiveChannel(
                                channel = liveCh,
                                playlistId = editingPlaylist?.id.orEmpty(),
                                fallbackCategory = category.ifBlank { "General" },
                                channelOrder = baseOrder + addedCount
                            )
                        )
                        addedCount++
                    }
                }
                if (addedCount > 0) {
                    channelsModifiedOrImported = true
                    businessViewModel.postStatusMessage("Added $addedCount channel(s) from Live TV")
                } else {
                    businessViewModel.postStatusMessage("Selected channel(s) already in this playlist")
                }
                showLiveChannelPickerDialog = false
            },
            onDismiss = { showLiveChannelPickerDialog = false }
        )
    }

    if (showReviewGroupingDialog && detectedReviewGroups.isNotEmpty()) {
        var syncToDynamicCms by remember { mutableStateOf(true) }
        var editableGroups by remember(detectedReviewGroups) { mutableStateOf(detectedReviewGroups) }

        AlertDialog(
            onDismissRequest = { showReviewGroupingDialog = false },
            title = {
                Text(
                    text = "Review Multi-Server Groups (${editableGroups.size})",
                    fontWeight = FontWeight.Bold
                )
            },
            text = {
                Column(
                    modifier = Modifier
                        .verticalScroll(rememberScrollState())
                        .testTag("playlist_review_grouping_dialog"),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Text(
                        text = "Detected backup/mirror URLs that appear to belong to the same channel. Confirm which groups to merge into one channel with multiple ordered servers.",
                        color = cs.onSurfaceVariant,
                        fontSize = 12.sp
                    )
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text("Sync Multi-Server to Dynamic CMS", fontWeight = FontWeight.SemiBold, fontSize = 12.5.sp)
                            Text("Enables silent Try Again failover across servers", color = cs.onSurfaceVariant, fontSize = 11.sp)
                        }
                        Switch(checked = syncToDynamicCms, onCheckedChange = { syncToDynamicCms = it })
                    }

                    editableGroups.forEachIndexed { grpIdx, grp ->
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(12.dp))
                                .background(cs.surfaceVariant)
                                .padding(10.dp),
                            verticalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.SpaceBetween
                            ) {
                                Text(
                                    text = "${grp.suggestedChannelName} (${grp.variants.size} servers)",
                                    fontWeight = FontWeight.Bold,
                                    fontSize = 13.sp,
                                    modifier = Modifier.weight(1f)
                                )
                                Switch(
                                    checked = grp.mergeEnabled,
                                    onCheckedChange = { checked ->
                                        editableGroups = editableGroups.toMutableList().also {
                                            it[grpIdx] = grp.copy(mergeEnabled = checked)
                                        }
                                    }
                                )
                            }
                            if (grp.mergeEnabled) {
                                OutlinedTextField(
                                    value = grp.suggestedChannelName,
                                    onValueChange = { nextName ->
                                        editableGroups = editableGroups.toMutableList().also {
                                            it[grpIdx] = grp.copy(suggestedChannelName = nextName)
                                        }
                                    },
                                    label = { Text("Combined Channel Name") },
                                    singleLine = true,
                                    modifier = Modifier.fillMaxWidth()
                                )
                                grp.variants.forEachIndexed { vIdx, variant ->
                                    Row(
                                        modifier = Modifier.fillMaxWidth(),
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                                    ) {
                                        androidx.compose.material3.Checkbox(
                                            checked = variant.selectedForMerge,
                                            onCheckedChange = { checked ->
                                                val updatedVariants = grp.variants.toMutableList().also { list ->
                                                    list[vIdx] = variant.copy(selectedForMerge = checked)
                                                }
                                                editableGroups = editableGroups.toMutableList().also {
                                                    it[grpIdx] = grp.copy(variants = updatedVariants)
                                                }
                                            }
                                        )
                                        Column(modifier = Modifier.weight(1f)) {
                                            Text("${variant.serverLabel} · ${variant.channel.channelName}", fontSize = 11.5.sp, fontWeight = FontWeight.SemiBold)
                                            Text(variant.channel.streamUrl, fontSize = 10.5.sp, color = cs.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            },
            confirmButton = {
                Button(
                    onClick = {
                        val removeIds = HashSet<String>()
                        val renameById = HashMap<String, String>()
                        editableGroups.filter { it.mergeEnabled }.forEach { grp ->
                            val selected = grp.variants.filter { it.selectedForMerge }
                            if (selected.size >= 2) {
                                val primary = selected.first().channel
                                renameById[primary.id] = grp.suggestedChannelName.ifBlank { primary.channelName }
                                selected.drop(1).forEach { removeIds.add(it.channel.id) }
                            }
                        }
                        if (removeIds.isNotEmpty()) {
                            val updated = previewChannels.mapNotNull { ch ->
                                if (ch.id in removeIds) null
                                else {
                                    val newName = renameById[ch.id]
                                    if (newName != null) {
                                        ch.copy(
                                            channelName = newName,
                                            statusReason = "Merged multi-server channel"
                                        )
                                    } else ch
                                }
                            }.mapIndexed { idx, ch -> ch.copy(channelOrder = idx) }
                            previewChannels.clear()
                            previewChannels.addAll(updated)
                            channelsModifiedOrImported = true
                        }
                        detectedReviewGroups = editableGroups
                        if (syncToDynamicCms) {
                            businessViewModel.syncGroupedChannelsToDynamicCms(editableGroups) { chCount, srvCount ->
                                businessViewModel.postStatusMessage(
                                    "Merged $chCount channel(s) ($srvCount servers) & synced to Beyond Sync"
                                )
                            }
                        } else {
                            businessViewModel.postStatusMessage("Applied channel grouping to playlist preview")
                        }
                        showReviewGroupingDialog = false
                    },
                    modifier = Modifier.testTag("playlist_review_confirm_merge_button")
                ) {
                    Text("Apply Grouping")
                }
            },
            dismissButton = {
                TextButton(
                    onClick = {
                        showReviewGroupingDialog = false
                    }
                ) {
                    Text("Keep Separate")
                }
            }
        )
    }
}

@Composable
private fun StatusCountPill(label: String, tint: Color) {
    Surface(
        color = tint.copy(alpha = 0.14f),
        shape = RoundedCornerShape(999.dp)
    ) {
        Text(
            text = label,
            color = tint,
            fontSize = 11.sp,
            fontWeight = FontWeight.SemiBold,
            modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp)
        )
    }
}
