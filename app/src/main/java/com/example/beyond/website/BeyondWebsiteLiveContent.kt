package com.example.beyond.website

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.displayCutoutPadding
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowRight
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.Clear
import androidx.compose.material.icons.rounded.Key
import androidx.compose.material.icons.rounded.LiveTv
import androidx.compose.material.icons.rounded.Public
import androidx.compose.material.icons.rounded.ViewAgenda
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.zIndex
import coil.compose.AsyncImage
import com.example.beyond.business.WebsiteIntegrationConfig
import com.example.live.data.models.LiveChannel
import com.example.live.ui.components.LiveEmptySetupCard
import com.example.ui.components.BeyondInfinityLoader
import java.util.Locale

private val BeyondObsidianBg = Color(0xFF08090C)
private val BeyondCardSurface = Color(0xFF15171C)
private val BeyondElevatedSurface = Color(0xFF1E2128)
private val BeyondBorderGray = Color(0xFF2A2E37)
private val BeyondMutedGray = Color(0xFF9CA3AF)

/**
 * Full-screen website portal host that stays pre-loaded & cached in memory behind the app when closed,
 * and opens instantaneously full-page when clicked, with a single top-left exit arrow button.
 */
@Composable
fun BeyondFullScreenWebsitePortal(
    config: WebsiteIntegrationConfig,
    effectiveFgCode: String,
    isVisible: Boolean,
    isActiveLifecycleHost: Boolean = true,
    controller: BeyondWebsiteEngineController = rememberWebsiteEngineController(),
    onExit: () -> Unit,
    modifier: Modifier = Modifier
) {
    BackHandler(enabled = isVisible) {
        when {
            controller.hasCustomFullscreen -> controller.dismissCustomFullscreen()
            controller.canGoBack -> controller.goBack()
            else -> onExit()
        }
    }

    val stageModifier = if (isVisible) {
        modifier
            .fillMaxSize()
            .zIndex(25f)
            .background(BeyondObsidianBg)
            .pointerInput(Unit) {
                awaitPointerEventScope {
                    while (true) {
                        val event = awaitPointerEvent(PointerEventPass.Final)
                        event.changes.forEach { it.consume() }
                    }
                }
            }
            .testTag("website_fullscreen_portal_page")
    } else {
        modifier
            .fillMaxSize()
            .zIndex(-10f)
    }

    Box(modifier = stageModifier) {
        BeyondWebsiteEngineHost(
            config = config,
            effectiveFgCode = effectiveFgCode,
            controller = controller,
            directPortalMode = true,
            isPortalVisible = isVisible,
            isActiveLifecycleHost = isActiveLifecycleHost,
            modifier = Modifier
                .fillMaxSize()
                .statusBarsPadding()
                .navigationBarsPadding()
        )

        if (isVisible) {
            if (controller.phase == WebsiteEnginePhase.ERROR) {
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .background(BeyondObsidianBg)
                        .padding(24.dp)
                        .testTag("website_fullscreen_error_card"),
                    contentAlignment = Alignment.Center
                ) {
                    LiveEmptySetupCard(
                        title = "${config.effectiveDisplayName()} Unavailable",
                        message = controller.errorMessage ?: "Unable to connect right now.",
                        actionLabel = "Reconnect",
                        onActionClick = { controller.refresh() }
                    )
                }
            }

            // Single top-left arrow button to leave the full-screen portal
            Surface(
                shape = CircleShape,
                color = Color(0xD90D0F14),
                border = BorderStroke(1.dp, Color.White.copy(alpha = 0.24f)),
                shadowElevation = 6.dp,
                modifier = Modifier
                    .align(Alignment.TopStart)
                    .statusBarsPadding()
                    .displayCutoutPadding()
                    .padding(start = 12.dp, top = 12.dp)
                    .size(48.dp)
                    .clip(CircleShape)
                    .clickable(onClick = onExit)
                    .testTag("website_portal_exit_arrow_button")
            ) {
                Box(contentAlignment = Alignment.Center) {
                    Icon(
                        imageVector = Icons.AutoMirrored.Rounded.ArrowBack,
                        contentDescription = "Exit Live Portal",
                        tint = Color.White,
                        modifier = Modifier.size(22.dp)
                    )
                }
            }
        }
    }
}

@Composable
fun BeyondWebsitePortalStage(
    config: WebsiteIntegrationConfig,
    effectiveFgCode: String,
    controller: BeyondWebsiteEngineController,
    selectedCategory: String,
    sidePadding: Dp,
    userFgCodeDraft: String,
    savedUserFgCode: String,
    showFgCodeEditor: Boolean,
    injectedTestCatalog: WebsiteExtractedCatalog? = null,
    onUserFgCodeDraftChange: (String) -> Unit,
    onToggleFgCodeEditor: (Boolean) -> Unit,
    onApplyUserFgCode: (String) -> Unit,
    onClearUserFgCode: () -> Unit,
    onSelectCategory: (String) -> Unit,
    onWatchResolvedChannel: (LiveChannel) -> Unit,
    onToggleChannelFavorite: (LiveChannel) -> Unit,
    modifier: Modifier = Modifier
) {
    val catalog = controller.catalog

    Column(
        modifier = modifier
            .fillMaxSize()
            .background(BeyondObsidianBg)
            .testTag("website_live_section"),
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        // Minimal Beyond Black/Gray/White Header (no Refresh, no Search, no Download)
        WebsitePortalHeaderCard(
            config = config,
            channelCount = catalog.channels.size,
            isReady = controller.phase == WebsiteEnginePhase.READY,
            canGoBack = controller.canGoBack,
            viewMode = controller.viewMode,
            hasUserFgOption = config.allowUserFgCode,
            hasActiveFgCode = savedUserFgCode.isNotBlank() || (config.shareFgCodeWithUsers && config.fgCode.isNotBlank()),
            onBackInPortal = { controller.goBack() },
            onToggleViewMode = {
                val nextMode = if (controller.viewMode == WebsitePortalViewMode.PORTAL) {
                    WebsitePortalViewMode.BEYOND_CARDS
                } else {
                    WebsitePortalViewMode.PORTAL
                }
                controller.userPinnedPortalMode = nextMode == WebsitePortalViewMode.PORTAL
                controller.viewMode = nextMode
            },
            onToggleFgCode = { onToggleFgCodeEditor(!showFgCodeEditor) },
            modifier = Modifier.padding(horizontal = sidePadding)
        )

        // Optional Beyond FG Code prompt card in Black/Gray/White colors
        val shouldShowFgCard = config.allowUserFgCode && (
            showFgCodeEditor ||
                (controller.phase == WebsiteEnginePhase.FG_CODE_REQUIRED && savedUserFgCode.isBlank()) ||
                (savedUserFgCode.isBlank() && catalog.hasFgCodeInput && (!config.shareFgCodeWithUsers || config.fgCode.isBlank()))
            )
        if (shouldShowFgCard) {
            WebsiteUserFgCodeCard(
                draftCode = userFgCodeDraft,
                activeSavedCode = savedUserFgCode,
                hasSharedAdminCode = config.shareFgCodeWithUsers && config.fgCode.isNotBlank(),
                onDraftChange = onUserFgCodeDraftChange,
                onApply = { onApplyUserFgCode(userFgCodeDraft) },
                onClear = onClearUserFgCode,
                modifier = Modifier.padding(horizontal = sidePadding)
            )
        }

        if (controller.phase == WebsiteEnginePhase.RESOLVING_CHANNEL) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = sidePadding)
                    .clip(RoundedCornerShape(12.dp))
                    .background(BeyondCardSurface)
                    .padding(horizontal = 14.dp, vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                CircularProgressIndicator(
                    modifier = Modifier.size(16.dp),
                    strokeWidth = 2.dp,
                    color = Color.White
                )
                Text(
                    text = "Opening channel...",
                    color = Color.White,
                    fontSize = 12.5.sp,
                    fontWeight = FontWeight.Medium
                )
            }
        }

        Box(
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth()
        ) {
            BeyondWebsiteEngineHost(
                config = config,
                effectiveFgCode = effectiveFgCode,
                controller = controller,
                injectedTestCatalog = injectedTestCatalog,
                onWatchResolvedChannel = onWatchResolvedChannel,
                modifier = Modifier.fillMaxSize()
            )

            val showCardsOverlay = controller.viewMode == WebsitePortalViewMode.BEYOND_CARDS &&
                catalog.channels.isNotEmpty() &&
                !catalog.isVideoStageActive
            val showFgBlanket = controller.viewMode == WebsitePortalViewMode.BEYOND_CARDS &&
                catalog.channels.isEmpty() &&
                !catalog.isVideoStageActive &&
                (controller.phase == WebsiteEnginePhase.FG_CODE_REQUIRED || catalog.hasFgCodeInput)
            val showLoadingBlanket = controller.viewMode == WebsitePortalViewMode.BEYOND_CARDS &&
                catalog.channels.isEmpty() &&
                !catalog.isVideoStageActive &&
                !showFgBlanket &&
                controller.phase != WebsiteEnginePhase.ERROR &&
                !controller.extractionSettledEmpty

            when {
                controller.phase == WebsiteEnginePhase.ERROR -> {
                    Box(
                        modifier = Modifier
                            .fillMaxSize()
                            .background(BeyondObsidianBg)
                            .padding(16.dp),
                        contentAlignment = Alignment.Center
                    ) {
                        LiveEmptySetupCard(
                            title = "${config.effectiveDisplayName()} Unavailable",
                            message = controller.errorMessage ?: "Unable to connect right now.",
                            actionLabel = "Reconnect",
                            onActionClick = { controller.refresh() }
                        )
                    }
                }
                showCardsOverlay -> {
                    WebsiteNativeCatalogOverlay(
                        config = config,
                        catalog = catalog,
                        selectedCategory = selectedCategory,
                        sidePadding = sidePadding,
                        onSelectCategory = onSelectCategory,
                        onClickChannel = { ch -> controller.triggerChannelRequest = ch },
                        modifier = Modifier
                            .fillMaxSize()
                            .background(BeyondObsidianBg)
                    )
                }
                showFgBlanket -> {
                    Box(
                        modifier = Modifier
                            .fillMaxSize()
                            .background(BeyondObsidianBg)
                            .padding(horizontal = sidePadding, vertical = 20.dp)
                            .testTag("website_fg_stage_blanket"),
                        contentAlignment = Alignment.Center
                    ) {
                        Column(
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.spacedBy(12.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.Key,
                                contentDescription = null,
                                tint = Color.White,
                                modifier = Modifier.size(32.dp)
                            )
                            Text(
                                text = config.effectiveDisplayName(),
                                color = Color.White,
                                fontSize = 18.sp,
                                fontWeight = FontWeight.Bold
                            )
                            Text(
                                text = if (effectiveFgCode.isNotBlank()) {
                                    "Unlocking channels with active FG Code..."
                                } else if (config.allowUserFgCode) {
                                    "Enter your FG Code above to load channels."
                                } else {
                                    "Waiting for configured FG access code."
                                },
                                color = BeyondMutedGray,
                                fontSize = 13.sp
                            )
                        }
                    }
                }
                showLoadingBlanket -> {
                    Box(
                        modifier = Modifier
                            .fillMaxSize()
                            .background(BeyondObsidianBg)
                            .testTag("website_loading_blanket"),
                        contentAlignment = Alignment.Center
                    ) {
                        Column(
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.spacedBy(16.dp)
                        ) {
                            BeyondInfinityLoader(subtitle = "Loading ${config.effectiveDisplayName()}...")
                            if (controller.phase == WebsiteEnginePhase.READY) {
                                OutlinedButton(
                                    onClick = {
                                        controller.userPinnedPortalMode = true
                                        controller.viewMode = WebsitePortalViewMode.PORTAL
                                    },
                                    border = BorderStroke(1.dp, BeyondBorderGray),
                                    colors = ButtonDefaults.outlinedButtonColors(
                                        containerColor = BeyondCardSurface,
                                        contentColor = Color.White
                                    ),
                                    modifier = Modifier.testTag("website_open_portal_fallback_button")
                                ) {
                                    Icon(
                                        imageVector = Icons.Rounded.Public,
                                        contentDescription = null,
                                        modifier = Modifier.size(16.dp)
                                    )
                                    Spacer(modifier = Modifier.width(6.dp))
                                    Text(
                                        text = "Open Portal View",
                                        fontSize = 13.sp,
                                        fontWeight = FontWeight.SemiBold
                                    )
                                }
                            }
                        }
                    }
                }
            }

            if (catalog.isVideoStageActive) {
                Surface(
                    shape = RoundedCornerShape(999.dp),
                    color = BeyondCardSurface.copy(alpha = 0.92f),
                    border = BorderStroke(1.dp, BeyondBorderGray),
                    modifier = Modifier
                        .align(Alignment.TopStart)
                        .padding(14.dp)
                        .clickable { controller.exitVideoStage() }
                        .testTag("website_video_back_button")
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        Icon(
                            imageVector = Icons.AutoMirrored.Rounded.ArrowBack,
                            contentDescription = "Back to channels",
                            tint = Color.White,
                            modifier = Modifier.size(16.dp)
                        )
                        Text(
                            text = "Channels",
                            color = Color.White,
                            fontSize = 12.sp,
                            fontWeight = FontWeight.SemiBold
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun WebsiteNativeCatalogOverlay(
    config: WebsiteIntegrationConfig,
    catalog: WebsiteExtractedCatalog,
    selectedCategory: String,
    sidePadding: Dp,
    onSelectCategory: (String) -> Unit,
    onClickChannel: (WebsiteChannelItem) -> Unit,
    modifier: Modifier = Modifier
) {
    val filteredChannels = remember(catalog.channels, selectedCategory) {
        catalog.channels.filter { ch ->
            selectedCategory.equals("All", ignoreCase = true) ||
                ch.category.equals(selectedCategory, ignoreCase = true)
        }
    }

    LazyColumn(
        modifier = modifier.testTag("website_native_cards_grid"),
        contentPadding = PaddingValues(top = 4.dp, bottom = 28.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        if (catalog.categories.isNotEmpty()) {
            item(key = "website_categories_strip") {
                val allCategoryNames = listOf("All") + catalog.categories.map { it.name }.distinct()
                LazyRow(
                    contentPadding = PaddingValues(horizontal = sidePadding),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("website_categories_strip")
                ) {
                    items(
                        items = allCategoryNames,
                        key = { "web_cat_${it.lowercase(Locale.US)}" }
                    ) { catName ->
                        val isSelected = selectedCategory.equals(catName, ignoreCase = true)
                        FilterChip(
                            selected = isSelected,
                            onClick = { onSelectCategory(catName) },
                            label = {
                                Text(
                                    text = catName,
                                    fontSize = 12.5.sp,
                                    fontWeight = if (isSelected) FontWeight.Bold else FontWeight.Medium,
                                    maxLines = 1
                                )
                            },
                            leadingIcon = if (isSelected) {
                                {
                                    Icon(
                                        imageVector = Icons.Rounded.Check,
                                        contentDescription = null,
                                        modifier = Modifier.size(16.dp)
                                    )
                                }
                            } else null,
                            colors = FilterChipDefaults.filterChipColors(
                                selectedContainerColor = Color.White,
                                selectedLabelColor = BeyondObsidianBg,
                                selectedLeadingIconColor = BeyondObsidianBg,
                                containerColor = BeyondCardSurface,
                                labelColor = Color.White
                            ),
                            border = FilterChipDefaults.filterChipBorder(
                                enabled = true,
                                selected = isSelected,
                                borderColor = BeyondBorderGray,
                                selectedBorderColor = Color.White
                            ),
                            modifier = Modifier.testTag(
                                "website_category_chip_${catName.lowercase(Locale.US).replace(Regex("[^a-z0-9]+"), "_").trim('_')}"
                            )
                        )
                    }
                }
            }
        }

        // Vertical 1-by-1 Beyond Channel Rows (extracted logo + clean white name, zero background wallpaper)
        items(
            items = filteredChannels,
            key = { ch -> "web_ch_row_${ch.id}" },
            contentType = { "website_vertical_channel" }
        ) { siteChannel ->
            WebsiteVerticalChannelRow(
                channel = siteChannel,
                portalName = config.effectiveDisplayName(),
                onClick = { onClickChannel(siteChannel) },
                modifier = Modifier.padding(horizontal = sidePadding)
            )
        }
    }
}

@Composable
private fun WebsiteVerticalChannelRow(
    channel: WebsiteChannelItem,
    portalName: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    Surface(
        shape = RoundedCornerShape(14.dp),
        color = BeyondCardSurface,
        border = BorderStroke(1.dp, BeyondBorderGray),
        modifier = modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(14.dp))
            .clickable(onClick = onClick)
            .testTag("website_vertical_channel_${channel.id}")
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 14.dp, vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            Box(
                modifier = Modifier
                    .size(48.dp)
                    .clip(RoundedCornerShape(10.dp))
                    .background(BeyondElevatedSurface),
                contentAlignment = Alignment.Center
            ) {
                if (channel.logoUrl.isNotBlank()) {
                    AsyncImage(
                        model = channel.logoUrl,
                        contentDescription = channel.name,
                        contentScale = ContentScale.Fit,
                        modifier = Modifier
                            .size(40.dp)
                            .clip(RoundedCornerShape(8.dp))
                    )
                } else {
                    Icon(
                        imageVector = Icons.Rounded.LiveTv,
                        contentDescription = channel.name,
                        tint = BeyondMutedGray,
                        modifier = Modifier.size(22.dp)
                    )
                }
            }

            Column(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(2.dp)
            ) {
                Text(
                    text = channel.name,
                    color = Color.White,
                    fontSize = 15.sp,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )
                val sub = channel.category.ifBlank { portalName }
                if (sub.isNotBlank()) {
                    Text(
                        text = sub,
                        color = BeyondMutedGray,
                        fontSize = 12.sp,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }

            Icon(
                imageVector = Icons.AutoMirrored.Rounded.KeyboardArrowRight,
                contentDescription = null,
                tint = BeyondMutedGray,
                modifier = Modifier.size(20.dp)
            )
        }
    }
}

@Composable
private fun WebsitePortalHeaderCard(
    config: WebsiteIntegrationConfig,
    channelCount: Int,
    isReady: Boolean,
    canGoBack: Boolean,
    viewMode: WebsitePortalViewMode,
    hasUserFgOption: Boolean,
    hasActiveFgCode: Boolean,
    onBackInPortal: () -> Unit,
    onToggleViewMode: () -> Unit,
    onToggleFgCode: () -> Unit,
    modifier: Modifier = Modifier
) {
    Surface(
        shape = RoundedCornerShape(14.dp),
        color = BeyondCardSurface,
        border = BorderStroke(1.dp, BeyondBorderGray),
        modifier = modifier
            .fillMaxWidth()
            .testTag("website_portal_header_card")
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 12.dp, vertical = 9.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            if (canGoBack) {
                IconButton(
                    onClick = onBackInPortal,
                    modifier = Modifier
                        .minimumInteractiveComponentSize()
                        .testTag("website_portal_back_button")
                ) {
                    Icon(
                        imageVector = Icons.AutoMirrored.Rounded.ArrowBack,
                        contentDescription = "Back",
                        tint = Color.White
                    )
                }
            }

            Box(
                modifier = Modifier
                    .size(38.dp)
                    .clip(RoundedCornerShape(10.dp))
                    .background(BeyondElevatedSurface),
                contentAlignment = Alignment.Center
            ) {
                if (config.logoUrl.isNotBlank()) {
                    AsyncImage(
                        model = config.logoUrl,
                        contentDescription = config.effectiveDisplayName(),
                        contentScale = ContentScale.Fit,
                        modifier = Modifier.size(32.dp)
                    )
                } else {
                    Icon(
                        imageVector = Icons.Rounded.Public,
                        contentDescription = config.effectiveDisplayName(),
                        tint = Color.White,
                        modifier = Modifier.size(20.dp)
                    )
                }
            }

            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = config.effectiveDisplayName(),
                    color = Color.White,
                    fontSize = 14.5.sp,
                    fontWeight = FontWeight.Bold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                val statusSub = when {
                    channelCount > 0 -> "$channelCount channels"
                    hasActiveFgCode -> "FG Code active"
                    else -> "Live Channels"
                }
                Text(
                    text = statusSub,
                    color = BeyondMutedGray,
                    fontSize = 11.5.sp,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }

            if (channelCount > 0 || viewMode == WebsitePortalViewMode.PORTAL || isReady) {
                OutlinedButton(
                    onClick = onToggleViewMode,
                    border = BorderStroke(1.dp, BeyondBorderGray),
                    colors = ButtonDefaults.outlinedButtonColors(
                        containerColor = BeyondElevatedSurface,
                        contentColor = Color.White
                    ),
                    contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp),
                    modifier = Modifier
                        .height(34.dp)
                        .testTag("website_view_mode_toggle")
                ) {
                    Icon(
                        imageVector = if (viewMode == WebsitePortalViewMode.BEYOND_CARDS) {
                            Icons.Rounded.Public
                        } else {
                            Icons.Rounded.ViewAgenda
                        },
                        contentDescription = null,
                        modifier = Modifier.size(14.dp)
                    )
                    Spacer(modifier = Modifier.width(5.dp))
                    Text(
                        text = if (viewMode == WebsitePortalViewMode.BEYOND_CARDS) "Portal" else "List",
                        fontSize = 11.sp,
                        fontWeight = FontWeight.SemiBold
                    )
                }
            }

            if (hasUserFgOption) {
                OutlinedButton(
                    onClick = onToggleFgCode,
                    border = BorderStroke(1.dp, BeyondBorderGray),
                    colors = ButtonDefaults.outlinedButtonColors(
                        containerColor = BeyondElevatedSurface,
                        contentColor = Color.White
                    ),
                    contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp),
                    modifier = Modifier
                        .height(34.dp)
                        .testTag("website_fg_code_toggle_button")
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Key,
                        contentDescription = null,
                        modifier = Modifier.size(14.dp)
                    )
                    Spacer(modifier = Modifier.width(4.dp))
                    Text("FG Code", fontSize = 11.sp, fontWeight = FontWeight.SemiBold)
                }
            }
        }
    }
}

@Composable
private fun WebsiteUserFgCodeCard(
    draftCode: String,
    activeSavedCode: String,
    hasSharedAdminCode: Boolean,
    onDraftChange: (String) -> Unit,
    onApply: () -> Unit,
    onClear: () -> Unit,
    modifier: Modifier = Modifier
) {
    Surface(
        shape = RoundedCornerShape(16.dp),
        color = BeyondCardSurface,
        border = BorderStroke(1.dp, BeyondBorderGray),
        modifier = modifier
            .fillMaxWidth()
            .testTag("website_fg_code_card")
    ) {
        Column(
            modifier = Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Icon(
                    imageVector = Icons.Rounded.Key,
                    contentDescription = null,
                    tint = Color.White,
                    modifier = Modifier.size(18.dp)
                )
                Text(
                    text = "Enter FG Code",
                    color = Color.White,
                    fontSize = 14.5.sp,
                    fontWeight = FontWeight.Bold
                )
            }

            Text(
                text = if (hasSharedAdminCode && activeSavedCode.isBlank()) {
                    "A shared FG Code is active. You can enter a personal FG Code below."
                } else {
                    "Enter your FG Code to load channels."
                },
                color = BeyondMutedGray,
                fontSize = 12.sp
            )

            OutlinedTextField(
                value = draftCode,
                onValueChange = onDraftChange,
                label = { Text("FG Code") },
                singleLine = true,
                colors = OutlinedTextFieldDefaults.colors(
                    focusedContainerColor = BeyondElevatedSurface,
                    unfocusedContainerColor = BeyondElevatedSurface,
                    focusedTextColor = Color.White,
                    unfocusedTextColor = Color.White,
                    focusedBorderColor = Color.White,
                    unfocusedBorderColor = BeyondBorderGray,
                    focusedLabelColor = Color.White,
                    unfocusedLabelColor = BeyondMutedGray,
                    cursorColor = Color.White
                ),
                trailingIcon = if (draftCode.isNotBlank()) {
                    {
                        IconButton(onClick = { onDraftChange("") }) {
                            Icon(
                                Icons.Rounded.Clear,
                                contentDescription = "Clear FG input",
                                tint = BeyondMutedGray
                            )
                        }
                    }
                } else null,
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("website_fg_code_input")
            )

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                if (activeSavedCode.isNotBlank()) {
                    OutlinedButton(
                        onClick = onClear,
                        border = BorderStroke(1.dp, BeyondBorderGray),
                        colors = ButtonDefaults.outlinedButtonColors(contentColor = Color.White),
                        modifier = Modifier
                            .weight(1f)
                            .height(44.dp)
                            .testTag("website_fg_code_clear_button")
                    ) {
                        Text("Reset")
                    }
                }
                Button(
                    onClick = onApply,
                    enabled = draftCode.isNotBlank(),
                    colors = ButtonDefaults.buttonColors(
                        containerColor = Color.White,
                        contentColor = BeyondObsidianBg,
                        disabledContainerColor = BeyondElevatedSurface,
                        disabledContentColor = BeyondMutedGray
                    ),
                    modifier = Modifier
                        .weight(1f)
                        .height(44.dp)
                        .testTag("website_fg_code_apply_button")
                ) {
                    Text("Apply FG Code", fontWeight = FontWeight.Bold)
                }
            }
        }
    }
}
