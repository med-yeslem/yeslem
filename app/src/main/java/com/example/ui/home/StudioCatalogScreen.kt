package com.example.ui.home

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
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
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.Movie
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material3.Button
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.data.model.MediaItem
import com.example.data.model.MediaType
import com.example.data.model.StudioBrand
import com.example.data.model.StudioBrandKind
import com.example.performance.LocalAdaptiveRuntimeConfig
import com.example.prefs.LocalAppStrings
import com.example.ui.components.BeyondInfinityLoader

enum class StudioTypeFilter {
    ALL,
    MOVIES,
    SERIES
}

@Composable
fun StudioCatalogScreen(
    brand: StudioBrand,
    items: List<MediaItem>,
    isLoading: Boolean,
    onItemClick: (MediaItem) -> Unit,
    onRefresh: () -> Unit,
    onBack: () -> Unit,
    modifier: Modifier = Modifier
) {
    BackHandler { onBack() }

    val cs = MaterialTheme.colorScheme
    val strings = LocalAppStrings.current
    val runtimeConfig = LocalAdaptiveRuntimeConfig.current
    var activeFilter by rememberSaveable(brand.id) { mutableStateOf(StudioTypeFilter.ALL) }

    val movieCount = remember(items) {
        items.count { it.type != MediaType.TV_SHOW }
    }
    val seriesCount = remember(items) {
        items.count { it.type == MediaType.TV_SHOW }
    }

    val filteredItems = remember(items, activeFilter) {
        when (activeFilter) {
            StudioTypeFilter.ALL -> items
            StudioTypeFilter.MOVIES -> items.filter { it.type != MediaType.TV_SHOW }
            StudioTypeFilter.SERIES -> items.filter { it.type == MediaType.TV_SHOW }
        }
    }

    Column(
        modifier = modifier
            .fillMaxSize()
            .background(cs.background)
            .statusBarsPadding()
            .testTag("studio_catalog_screen")
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 10.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            IconButton(
                onClick = onBack,
                modifier = Modifier
                    .minimumInteractiveComponentSize()
                    .testTag("studio_catalog_back_button")
            ) {
                Icon(
                    imageVector = Icons.AutoMirrored.Rounded.ArrowBack,
                    contentDescription = strings.backLabel,
                    tint = cs.onBackground
                )
            }

            Surface(
                color = StudioLogoCardBackground,
                shape = RoundedCornerShape(6.dp),
                border = null,
                modifier = Modifier.size(width = 76.dp, height = 42.dp)
            ) {
                Image(
                    painter = painterResource(id = brand.logoRes),
                    contentDescription = brand.name,
                    contentScale = ContentScale.Fit,
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(horizontal = 8.dp, vertical = 6.dp)
                )
            }

            Column(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(1.dp)
            ) {
                Text(
                    text = brand.name,
                    color = cs.onBackground,
                    fontSize = 18.sp,
                    fontWeight = FontWeight.Bold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                val kindLabel = if (brand.kind == StudioBrandKind.NETWORK) {
                    strings.studioNetworkSubtitle
                } else {
                    strings.studioCompanySubtitle
                }
                val subtitleText = if (items.isNotEmpty()) {
                    "$kindLabel · ${String.format(strings.titlesCountFormat, items.size)}"
                } else {
                    kindLabel
                }
                Text(
                    text = subtitleText,
                    color = cs.onSurfaceVariant,
                    fontSize = 12.sp,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }

            IconButton(
                onClick = onRefresh,
                modifier = Modifier
                    .minimumInteractiveComponentSize()
                    .testTag("studio_catalog_refresh_button")
            ) {
                Icon(
                    imageVector = Icons.Rounded.Refresh,
                    contentDescription = strings.retryLabel,
                    tint = cs.onBackground
                )
            }
        }

        if (isLoading && items.isNotEmpty()) {
            LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
        }

        Row(
            modifier = Modifier
                .fillMaxWidth()
                .horizontalScroll(rememberScrollState())
                .padding(horizontal = 16.dp, vertical = 6.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            FilterChip(
                selected = activeFilter == StudioTypeFilter.ALL,
                onClick = { activeFilter = StudioTypeFilter.ALL },
                label = { Text("${strings.studioAllFilter} (${items.size})") },
                modifier = Modifier.testTag("studio_filter_all")
            )
            FilterChip(
                selected = activeFilter == StudioTypeFilter.MOVIES,
                onClick = { activeFilter = StudioTypeFilter.MOVIES },
                label = { Text("${strings.navMovies} ($movieCount)") },
                modifier = Modifier.testTag("studio_filter_movies")
            )
            FilterChip(
                selected = activeFilter == StudioTypeFilter.SERIES,
                onClick = { activeFilter = StudioTypeFilter.SERIES },
                label = { Text("${strings.tabShows} ($seriesCount)") },
                modifier = Modifier.testTag("studio_filter_series")
            )
        }

        when {
            isLoading && items.isEmpty() -> {
                Box(
                    modifier = Modifier.fillMaxSize(),
                    contentAlignment = Alignment.Center
                ) {
                    BeyondInfinityLoader(subtitle = strings.loadingCatalogs)
                }
            }

            filteredItems.isEmpty() -> {
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(24.dp),
                    contentAlignment = Alignment.Center
                ) {
                    Surface(
                        color = cs.surface,
                        shape = RoundedCornerShape(18.dp),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Column(
                            modifier = Modifier.padding(24.dp),
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.Movie,
                                contentDescription = null,
                                tint = cs.primary,
                                modifier = Modifier.size(34.dp)
                            )
                            Text(
                                text = strings.studioEmptyMessage,
                                color = cs.onSurfaceVariant,
                                fontSize = 13.5.sp,
                                textAlign = TextAlign.Center
                            )
                            Button(
                                onClick = onRefresh,
                                modifier = Modifier.testTag("studio_catalog_retry_button")
                            ) {
                                Text(strings.retryLabel, fontWeight = FontWeight.Bold)
                            }
                        }
                    }
                }
            }

            else -> {
                val minCell = if (runtimeConfig.isAndroidTv) 136.dp else 110.dp
                LazyVerticalGrid(
                    columns = GridCells.Adaptive(minSize = minCell),
                    contentPadding = PaddingValues(
                        start = 16.dp,
                        end = 16.dp,
                        top = 10.dp,
                        bottom = 28.dp
                    ),
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                    verticalArrangement = Arrangement.spacedBy(16.dp),
                    modifier = Modifier
                        .fillMaxSize()
                        .testTag("studio_catalog_grid")
                ) {
                    items(
                        items = filteredItems,
                        key = { "${it.type}_${it.id}" }
                    ) { item ->
                        RealMoviePosterCard(
                            item = item,
                            onClick = { onItemClick(item) }
                        )
                    }
                }
            }
        }
    }
}
