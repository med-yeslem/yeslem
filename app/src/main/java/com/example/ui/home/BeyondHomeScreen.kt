package com.example.ui.home

import androidx.compose.animation.Crossfade
import androidx.compose.animation.core.tween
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
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.rounded.Extension
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.repeatOnLifecycle
import com.example.data.model.MediaItem
import com.example.data.model.MediaType
import com.example.data.model.StudioBrand
import com.example.data.stremio.model.AddonCatalogFeed
import com.example.performance.LocalAdaptiveRuntimeConfig
import com.example.prefs.AppStrings
import com.example.prefs.LocalAppStrings
import com.example.ui.cast.CastDialog
import com.example.ui.components.BeyondInfinityLoader
import com.example.ui.details.OverflowActionSheet
import com.example.ui.navigation.Screen
import com.example.ui.tv.tvFocusable
import com.google.firebase.auth.FirebaseUser
import kotlinx.coroutines.delay

internal data class HomeCuratedShelf(
    val id: String,
    val title: String,
    val testTag: String,
    val carouselTag: String,
    val items: List<MediaItem>
)

internal data class HomeCuratedShelvesResult(
    val primaryShelves: List<HomeCuratedShelf> = emptyList(),
    val remainingFeeds: List<AddonCatalogFeed> = emptyList()
)

internal fun buildHomeCuratedShelves(
    addonFeeds: List<AddonCatalogFeed>,
    greatMovies: List<MediaItem>,
    strings: AppStrings
): HomeCuratedShelvesResult {
    val allFeedItems = addonFeeds.flatMap { it.items }
    val allPool = (allFeedItems + greatMovies).distinctBy { it.imdbId ?: it.id }
    if (allPool.isEmpty()) {
        return HomeCuratedShelvesResult()
    }

    val popularMoviesFeed = addonFeeds.firstOrNull {
        it.catalogName.equals("popular movies", ignoreCase = true) ||
            (it.catalogId == "top" && it.type.equals("movie", ignoreCase = true))
    }
    val newReleasesFeed = addonFeeds.firstOrNull {
        it.catalogName.equals("new movies", ignoreCase = true) ||
            it.catalogName.equals("new releases", ignoreCase = true) ||
            (it.catalogId == "year" && it.type.equals("movie", ignoreCase = true))
    }

    val moviePool = allPool.filter { it.type == MediaType.MOVIE }.ifEmpty { allPool }

    val popularMovies = (popularMoviesFeed?.items.orEmpty() + moviePool)
        .distinctBy { it.imdbId ?: it.id }
        .take(20)

    val newReleases = (
        newReleasesFeed?.items.orEmpty() +
            allPool.sortedByDescending { it.year.take(4).toIntOrNull() ?: 0 }
        )
        .distinctBy { it.imdbId ?: it.id }
        .take(20)

    val shelves = buildList {
        if (popularMovies.isNotEmpty()) {
            add(
                HomeCuratedShelf(
                    id = "popular_movies",
                    title = strings.popularMovies,
                    testTag = "popular_movies_section",
                    carouselTag = "carousel_popular_movies",
                    items = popularMovies
                )
            )
        }
        if (newReleases.isNotEmpty()) {
            add(
                HomeCuratedShelf(
                    id = "new_releases",
                    title = strings.newReleases,
                    testTag = "new_releases_section",
                    carouselTag = "carousel_new_releases",
                    items = newReleases
                )
            )
        }
    }

    val remainingFeeds = addonFeeds.filter { feed ->
        feed != popularMoviesFeed && feed != newReleasesFeed && feed.items.isNotEmpty()
    }

    return HomeCuratedShelvesResult(
        primaryShelves = shelves,
        remainingFeeds = remainingFeeds
    )
}

@Composable
fun BeyondHomeScreen(
    viewModel: HomeViewModel,
    onNavigate: (Screen) -> Unit,
    onPlayMediaRequested: (MediaItem) -> Unit = { viewModel.quickPlayOrOpenDetails(it) },
    modifier: Modifier = Modifier
) {
    val currentUser by viewModel.currentUser.collectAsState()
    val continueWatching by viewModel.continueWatching.collectAsState()
    val addonFeeds by viewModel.addonFeeds.collectAsState()
    val greatMovies by viewModel.greatMovies.collectAsState()
    val heroItems by viewModel.heroSpotlightItems.collectAsState()
    val studioCounts by viewModel.studioCounts.collectAsState()
    val isLoadingFeeds by viewModel.isLoadingFeeds.collectAsState()

    val overflowMedia by viewModel.overflowMedia.collectAsState()
    val isCastDialogOpen by viewModel.isCastDialogOpen.collectAsState()

    Box(modifier = modifier.fillMaxSize()) {
        BeyondHomeContent(
            currentUser = currentUser,
            continueWatching = continueWatching,
            addonFeeds = addonFeeds,
            greatMovies = greatMovies,
            heroItems = heroItems,
            studioCounts = studioCounts,
            isLoadingFeeds = isLoadingFeeds,
            onProfileClick = { viewModel.openProfile() },
            onSearchClick = { onNavigate(Screen.Search) },
            onPlayMediaRequested = onPlayMediaRequested,
            onMediaClicked = { viewModel.onMediaClicked(it) },
            onOverflowClick = { viewModel.openOverflow(it) },
            onBrandClick = { brand -> viewModel.openStudioBrand(brand) },
            onRefreshFeeds = { viewModel.refreshFeeds() }
        )

        OverflowActionSheet(
            item = overflowMedia,
            onDismiss = { viewModel.dismissOverflow() },
            onRemoveFromContinue = { viewModel.removeFromContinueWatching(it) },
            onViewDetails = {
                viewModel.dismissOverflow()
                viewModel.onMediaClicked(it)
            }
        )

        CastDialog(
            isOpen = isCastDialogOpen,
            onDismiss = { viewModel.dismissCastDialog() }
        )
    }
}

@Composable
internal fun BeyondHomeContent(
    currentUser: FirebaseUser?,
    continueWatching: List<MediaItem>,
    addonFeeds: List<AddonCatalogFeed>,
    greatMovies: List<MediaItem>,
    heroItems: List<MediaItem>,
    studioCounts: Map<String, Int>,
    isLoadingFeeds: Boolean,
    onProfileClick: () -> Unit,
    onSearchClick: () -> Unit,
    onPlayMediaRequested: (MediaItem) -> Unit,
    onMediaClicked: (MediaItem) -> Unit,
    onOverflowClick: (MediaItem) -> Unit,
    onBrandClick: (StudioBrand) -> Unit,
    onRefreshFeeds: () -> Unit,
    modifier: Modifier = Modifier
) {
    val listState = rememberLazyListState()
    val runtimeConfig = LocalAdaptiveRuntimeConfig.current
    val lifecycleOwner = LocalLifecycleOwner.current
    val horizontalPad = if (runtimeConfig.isAndroidTv) 28.dp else 16.dp
    val strings = LocalAppStrings.current

    var heroIndex by remember { mutableIntStateOf(0) }
    LaunchedEffect(heroItems, runtimeConfig.enableAutoHeroRotation, lifecycleOwner) {
        heroIndex = 0
        if (runtimeConfig.enableAutoHeroRotation && heroItems.size > 1) {
            lifecycleOwner.lifecycle.repeatOnLifecycle(Lifecycle.State.STARTED) {
                while (true) {
                    delay(runtimeConfig.heroRotationIntervalMs)
                    heroIndex = (heroIndex + 1) % heroItems.size
                }
            }
        }
    }

    val shelvesResult = remember(addonFeeds, greatMovies, strings) {
        buildHomeCuratedShelves(
            addonFeeds = addonFeeds,
            greatMovies = greatMovies,
            strings = strings
        )
    }

    LazyColumn(
        state = listState,
        modifier = modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background)
            .testTag("beyond_home_screen"),
        contentPadding = PaddingValues(bottom = if (runtimeConfig.isAndroidTv) 36.dp else 28.dp)
    ) {
        item(key = "home_header", contentType = "header") {
            BeyondHeader(
                currentUser = currentUser,
                onProfileClick = onProfileClick
            )
        }

        item(key = "home_search_shelf", contentType = "search") {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = horizontalPad, vertical = 6.dp)
                    .minimumInteractiveComponentSize()
                    .height(48.dp)
                    .clip(RoundedCornerShape(14.dp))
                    .background(MaterialTheme.colorScheme.surface)
                    .tvFocusable(shape = RoundedCornerShape(14.dp), focusScale = 1.015f)
                    .clickable { onSearchClick() }
                    .padding(horizontal = 14.dp)
                    .testTag("home_search_bar"),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Icon(
                    imageVector = Icons.Default.Search,
                    contentDescription = strings.searchTitle,
                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.size(20.dp)
                )
                Spacer(modifier = Modifier.width(10.dp))
                Text(
                    text = strings.homeSearchPlaceholder,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    fontSize = 14.sp
                )
            }
            Spacer(modifier = Modifier.height(10.dp))
        }

        val activeHero = heroItems.getOrNull(heroIndex.coerceIn(0, (heroItems.size - 1).coerceAtLeast(0)))
        if (activeHero != null) {
            item(key = "hero_spotlight_slot", contentType = "hero") {
                Column(modifier = Modifier.fillMaxWidth()) {
                    if (runtimeConfig.enableRichMotion) {
                        Crossfade(
                            targetState = activeHero,
                            animationSpec = tween(220),
                            label = "hero_rotate"
                        ) { hero ->
                            HeroSpotlightBanner(
                                item = hero,
                                onPlayClick = { onPlayMediaRequested(it) },
                                onDetailsClick = { onMediaClicked(it) }
                            )
                        }
                    } else {
                        HeroSpotlightBanner(
                            item = activeHero,
                            onPlayClick = { onPlayMediaRequested(it) },
                            onDetailsClick = { onMediaClicked(it) }
                        )
                    }
                    if (heroItems.size > 1) {
                        Spacer(modifier = Modifier.height(8.dp))
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .testTag("hero_rotation_dots"),
                            horizontalArrangement = Arrangement.Center,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            heroItems.forEachIndexed { idx, _ ->
                                val selected = idx == heroIndex
                                Box(
                                    modifier = Modifier
                                        .padding(horizontal = 3.dp)
                                        .height(5.dp)
                                        .width(if (selected) 18.dp else 6.dp)
                                        .clip(RoundedCornerShape(4.dp))
                                        .background(
                                            if (selected) MaterialTheme.colorScheme.onBackground
                                            else MaterialTheme.colorScheme.outlineVariant
                                        )
                                        .tvFocusable(shape = RoundedCornerShape(4.dp), borderWidth = 1.5.dp, focusScale = 1.15f)
                                        .clickable { heroIndex = idx }
                                )
                            }
                        }
                    }
                    Spacer(modifier = Modifier.height(14.dp))
                }
            }
        }

        if (continueWatching.isNotEmpty()) {
            item(key = "continue_watching_section", contentType = "continue_watching") {
                ContinueWatchingSection(
                    items = continueWatching,
                    onItemClick = { onPlayMediaRequested(it) },
                    onOverflowClick = { onOverflowClick(it) }
                )
                Spacer(modifier = Modifier.height(18.dp))
            }
        }

        if (shelvesResult.primaryShelves.isNotEmpty()) {
            items(
                items = shelvesResult.primaryShelves,
                key = { shelf -> "curated_${shelf.id}" },
                contentType = { "catalog_row" }
            ) { shelf ->
                HomeCuratedShelfSection(
                    shelf = shelf,
                    onItemClick = onMediaClicked
                )
                Spacer(modifier = Modifier.height(18.dp))
            }
        } else if (isLoadingFeeds) {
            item(key = "home_loading", contentType = "loading") {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(320.dp),
                    contentAlignment = Alignment.Center
                ) {
                    BeyondInfinityLoader(
                        subtitle = strings.loadingCatalogs
                    )
                }
            }
        } else {
            item(key = "home_empty_addons", contentType = "empty") {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 24.dp, vertical = 48.dp)
                        .clip(RoundedCornerShape(16.dp))
                        .background(MaterialTheme.colorScheme.surface)
                        .padding(24.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.Center
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Extension,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.onSurface,
                        modifier = Modifier.size(36.dp)
                    )
                    Spacer(modifier = Modifier.height(12.dp))
                    Text(
                        text = strings.noCatalogFeeds,
                        color = MaterialTheme.colorScheme.onSurface,
                        fontSize = 17.sp,
                        fontWeight = FontWeight.Bold
                    )
                    Spacer(modifier = Modifier.height(6.dp))
                    Text(
                        text = strings.connectionBeyondError,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        fontSize = 13.sp,
                        textAlign = TextAlign.Center
                    )
                    Spacer(modifier = Modifier.height(16.dp))
                    Button(
                        onClick = onRefreshFeeds,
                        colors = ButtonDefaults.buttonColors(
                            containerColor = MaterialTheme.colorScheme.primary,
                            contentColor = MaterialTheme.colorScheme.onPrimary
                        )
                    ) {
                        Text(strings.retryLabel, fontWeight = FontWeight.Bold)
                    }
                }
            }
        }

        item(key = "popular_studios_shelves", contentType = "popular_studios") {
            PopularStudiosShelves(
                studioCounts = studioCounts,
                onBrandClick = onBrandClick
            )
            Spacer(modifier = Modifier.height(18.dp))
        }

        if (shelvesResult.remainingFeeds.isNotEmpty()) {
            items(
                items = shelvesResult.remainingFeeds,
                key = { feed -> "${feed.addonId}_${feed.catalogId}_${feed.type}" },
                contentType = { "catalog_row" }
            ) { feed ->
                AddonCatalogSection(
                    feed = feed,
                    onItemClick = onMediaClicked
                )
                Spacer(modifier = Modifier.height(18.dp))
            }
        }
    }
}

@Composable
private fun HomeCuratedShelfSection(
    shelf: HomeCuratedShelf,
    onItemClick: (MediaItem) -> Unit,
    modifier: Modifier = Modifier
) {
    if (shelf.items.isEmpty()) return
    val strings = LocalAppStrings.current
    val runtimeConfig = LocalAdaptiveRuntimeConfig.current
    val horizontalPad = if (runtimeConfig.isAndroidTv) 28.dp else 16.dp

    Column(
        modifier = modifier
            .fillMaxWidth()
            .testTag(shelf.testTag)
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = horizontalPad, vertical = 6.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                text = shelf.title,
                color = MaterialTheme.colorScheme.onBackground,
                fontSize = 19.sp,
                fontWeight = FontWeight.Bold,
                letterSpacing = (-0.3).sp
            )

            Box(
                modifier = Modifier
                    .clip(RoundedCornerShape(6.dp))
                    .background(MaterialTheme.colorScheme.surfaceVariant)
                    .padding(horizontal = 8.dp, vertical = 3.dp)
            ) {
                Text(
                    text = String.format(strings.titlesCountFormat, shelf.items.size),
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    fontSize = 11.sp,
                    fontWeight = FontWeight.Medium
                )
            }
        }

        Spacer(modifier = Modifier.height(6.dp))

        LazyRow(
            contentPadding = PaddingValues(horizontal = horizontalPad),
            horizontalArrangement = Arrangement.spacedBy(12.dp),
            modifier = Modifier
                .fillMaxWidth()
                .testTag(shelf.carouselTag)
        ) {
            items(
                items = shelf.items,
                key = { "${shelf.id}_${it.id}" },
                contentType = { "movie_poster" }
            ) { item ->
                RealMoviePosterCard(
                    item = item,
                    onClick = { onItemClick(item) }
                )
            }
        }
    }
}
