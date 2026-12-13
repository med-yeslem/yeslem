package com.example

import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollToNode
import com.example.data.model.MediaItem
import com.example.data.model.MediaType
import com.example.data.model.StudioBrand
import com.example.data.model.StudioBrandsCatalog
import com.example.data.repository.StudioCatalogRepository
import com.example.data.stremio.model.AddonCatalogFeed
import com.example.prefs.AppLanguage
import com.example.prefs.LocalAppStrings
import com.example.prefs.stringsFor
import com.example.ui.home.BeyondHomeContent
import com.example.ui.home.PopularStudiosShelves
import com.example.ui.home.StudioCatalogScreen
import com.example.ui.home.buildHomeCuratedShelves
import com.example.ui.theme.BeyondSpoiledTheme
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], qualifiers = "w411dp-h891dp")
class StudioCatalogTest {

    @get:Rule
    val composeRule = createComposeRule()

    @Test
    fun `all 12 brands include at least 15 verified titles and netflix plus apple tv each have 15+ movies`() {
        assertEquals(7, StudioBrandsCatalog.popularNetworks.size)
        assertEquals(5, StudioBrandsCatalog.popularCompanies.size)

        StudioBrandsCatalog.allBrands.forEach { brand ->
            assertTrue(
                "${brand.name} should have at least 15 curated titles, got ${brand.curatedCatalog.size}",
                brand.curatedCatalog.size >= 15
            )
            brand.curatedCatalog.forEach { seed ->
                assertTrue(
                    "Invalid IMDb id ${seed.imdbId} in ${brand.name}",
                    seed.imdbId.startsWith("tt")
                )
            }
        }

        val netflix = StudioBrandsCatalog.findById("netflix")!!
        val netflixMovies = netflix.curatedCatalog.count { it.mediaType == MediaType.MOVIE }
        assertTrue("Netflix should have >= 15 movies, got $netflixMovies", netflixMovies >= 15)

        val appleTv = StudioBrandsCatalog.findById("apple_tv")!!
        val appleTvMovies = appleTv.curatedCatalog.count { it.mediaType == MediaType.MOVIE }
        assertTrue("Apple TV+ should have >= 15 movies, got $appleTvMovies", appleTvMovies >= 15)
    }

    @Test
    fun `popular networks and popular companies render ringless cards and trigger brand click`() {
        var clickedBrand: StudioBrand? = null
        composeRule.setContent {
            BeyondSpoiledTheme {
                CompositionLocalProvider(LocalAppStrings provides stringsFor(AppLanguage.EN)) {
                    PopularStudiosShelves(
                        studioCounts = mapOf("netflix" to 26, "apple_tv" to 28, "a24" to 18),
                        onBrandClick = { clickedBrand = it }
                    )
                }
            }
        }

        composeRule.onNodeWithText("Popular Networks").assertIsDisplayed()
        composeRule.onNodeWithText("Popular Companies").assertIsDisplayed()

        composeRule.onNodeWithTag("studio_card_netflix").assertIsDisplayed()
        composeRule.onNodeWithTag("studio_card_apple_tv").assertIsDisplayed()
        composeRule.onNodeWithTag("popular_networks_carousel")
            .performScrollToNode(hasTestTag("studio_card_disney_plus"))
        composeRule.onNodeWithTag("studio_card_disney_plus").assertIsDisplayed()

        composeRule.onNodeWithTag("studio_card_marvel_studios").assertIsDisplayed()
        composeRule.onNodeWithTag("popular_companies_carousel")
            .performScrollToNode(hasTestTag("studio_card_a24"))
        composeRule.onNodeWithTag("studio_card_a24").assertIsDisplayed()
        composeRule.onNodeWithTag("studio_card_a24").performClick()

        assertEquals("a24", clickedBrand?.id)
    }

    @Test
    fun `studio repository detects brand titles from library pool and exposes 15+ items per brand`() = runBlocking {
        val sampleSparqlJson = """
            {
              "results": {
                "bindings": [
                  {
                    "imdb": {"type": "literal", "value": "tt6710474"},
                    "title": {"type": "literal", "value": "Everything Everywhere All at Once"},
                    "year": {"type": "literal", "value": "2022"},
                    "seriesFlag": {"type": "literal", "value": "false"}
                  },
                  {
                    "imdb": {"type": "literal", "value": "tt8772296"},
                    "title": {"type": "literal", "value": "Euphoria"},
                    "year": {"type": "literal", "value": "2019"},
                    "seriesFlag": {"type": "literal", "value": "true"}
                  }
                ]
              }
            }
        """.trimIndent()

        val a24 = StudioBrandsCatalog.findById("a24")!!
        val parsed = StudioCatalogRepository.parseWikidataSparqlResults(sampleSparqlJson, a24)
        assertEquals(2, parsed.size)
        assertEquals(MediaType.MOVIE, parsed[0].type)
        assertEquals("https://images.metahub.space/poster/medium/tt6710474/img", parsed[0].posterUrl)
        assertEquals(MediaType.TV_SHOW, parsed[1].type)

        val repo = StudioCatalogRepository()
        val mixedPool = listOf(
            MediaItem(
                id = "tt4574334",
                imdbId = "tt4574334",
                title = "Stranger Things",
                type = MediaType.TV_SHOW,
                provider = "Cinemeta",
                rating = "8.7"
            ),
            MediaItem(
                id = "tt11280740",
                imdbId = "tt11280740",
                title = "Severance",
                type = MediaType.TV_SHOW,
                provider = "Cinemeta",
                rating = "8.7"
            ),
            MediaItem(
                id = "tt4154796",
                imdbId = "tt4154796",
                title = "Avengers: Endgame",
                type = MediaType.MOVIE,
                provider = "Cinemeta",
                rating = "8.4"
            ),
            MediaItem(
                id = "tt4925292",
                imdbId = "tt4925292",
                title = "Lady Bird",
                type = MediaType.MOVIE,
                provider = "Cinemeta",
                rating = "7.4"
            )
        )

        val organized = repo.organizeLoadedItemsByBrand(mixedPool)
        StudioBrandsCatalog.allBrands.forEach { brand ->
            val items = organized[brand.id].orEmpty()
            assertTrue("${brand.name} organized list should have >= 15 titles", items.size >= 15)
        }
        assertEquals("8.7", organized["netflix"]?.first { it.imdbId == "tt4574334" }?.rating)
        assertEquals("8.7", organized["apple_tv"]?.first { it.imdbId == "tt11280740" }?.rating)
    }

    @Test
    fun `home screen orders Continue Watching, Popular Movies, New Releases without Famous Movies or Recent Uploads`() {
        val strings = stringsFor(AppLanguage.EN)
        val movies = (1..8).map { i ->
            MediaItem(
                id = "m_$i",
                imdbId = "tt000000$i",
                title = "Movie $i",
                type = MediaType.MOVIE,
                year = "${2018 + i}",
                rating = "${7.0 + i * 0.2}",
                provider = "Cinemeta"
            )
        }
        val feeds = listOf(
            AddonCatalogFeed(
                addonId = "cinemeta",
                addonName = "Cinemeta",
                catalogId = "top",
                catalogName = "Popular Movies",
                type = "movie",
                items = movies
            ),
            AddonCatalogFeed(
                addonId = "cinemeta",
                addonName = "Cinemeta",
                catalogId = "year",
                catalogName = "New Movies",
                type = "movie",
                items = movies.reversed()
            )
        )

        val curated = buildHomeCuratedShelves(
            addonFeeds = feeds,
            greatMovies = movies,
            strings = strings
        )
        assertEquals(
            listOf("popular_movies", "new_releases"),
            curated.primaryShelves.map { it.id }
        )

        val continueList = listOf(
            MediaItem(
                id = "cw_1",
                imdbId = "tt11280740",
                title = "Severance",
                type = MediaType.TV_SHOW,
                progressFraction = 0.4f
            )
        )

        composeRule.setContent {
            BeyondSpoiledTheme {
                CompositionLocalProvider(LocalAppStrings provides strings) {
                    BeyondHomeContent(
                        currentUser = null,
                        continueWatching = continueList,
                        addonFeeds = feeds,
                        greatMovies = movies,
                        heroItems = listOf(movies.first()),
                        studioCounts = mapOf("netflix" to 26, "apple_tv" to 28),
                        isLoadingFeeds = false,
                        onProfileClick = {},
                        onSearchClick = {},
                        onPlayMediaRequested = {},
                        onMediaClicked = {},
                        onOverflowClick = {},
                        onBrandClick = {},
                        onRefreshFeeds = {}
                    )
                }
            }
        }

        val homeList = composeRule.onNodeWithTag("beyond_home_screen")
        homeList.performScrollToNode(hasTestTag("hero_spotlight_banner"))
        composeRule.onNodeWithTag("hero_spotlight_banner").assertIsDisplayed()

        homeList.performScrollToNode(hasTestTag("heading_continue_watching"))
        composeRule.onNodeWithText("Continue Watching").assertIsDisplayed()

        composeRule.onAllNodesWithTag("famous_movies_section").assertCountEquals(0)
        composeRule.onAllNodesWithTag("recent_uploads_section").assertCountEquals(0)

        homeList.performScrollToNode(hasTestTag("popular_movies_section"))
        composeRule.onNodeWithText("Popular Movies").assertIsDisplayed()

        homeList.performScrollToNode(hasTestTag("new_releases_section"))
        composeRule.onNodeWithText("New Releases").assertIsDisplayed()

        homeList.performScrollToNode(hasTestTag("popular_networks_section"))
        composeRule.onNodeWithText("Popular Networks").assertIsDisplayed()

        homeList.performScrollToNode(hasTestTag("popular_companies_section"))
        composeRule.onNodeWithText("Popular Companies").assertIsDisplayed()
    }

    @Test
    fun `studio catalog screen filters movies and tv shows and triggers item click`() {
        val netflix = StudioBrandsCatalog.findById("netflix")!!
        val items = listOf(
            MediaItem(
                id = "m1",
                imdbId = "tt1",
                title = "Glass Onion",
                type = MediaType.MOVIE,
                provider = "Netflix"
            ),
            MediaItem(
                id = "s1",
                imdbId = "tt2",
                title = "Dark",
                type = MediaType.TV_SHOW,
                provider = "Netflix"
            )
        )

        var selectedItem: MediaItem? = null
        composeRule.setContent {
            BeyondSpoiledTheme {
                CompositionLocalProvider(LocalAppStrings provides stringsFor(AppLanguage.EN)) {
                    StudioCatalogScreen(
                        brand = netflix,
                        items = items,
                        isLoading = false,
                        onItemClick = { selectedItem = it },
                        onRefresh = {},
                        onBack = {}
                    )
                }
            }
        }

        composeRule.onNodeWithTag("studio_catalog_screen").assertIsDisplayed()
        composeRule.onNodeWithTag("movie_card_m1").assertIsDisplayed()
        composeRule.onNodeWithTag("movie_card_s1").assertIsDisplayed()

        composeRule.onNodeWithTag("studio_filter_movies").performClick()
        composeRule.onNodeWithTag("movie_card_m1").assertIsDisplayed()
        composeRule.onAllNodesWithTag("movie_card_s1").assertCountEquals(0)

        composeRule.onNodeWithTag("studio_filter_series").performClick()
        composeRule.onNodeWithTag("movie_card_s1").assertIsDisplayed()
        composeRule.onAllNodesWithTag("movie_card_m1").assertCountEquals(0)

        composeRule.onNodeWithTag("movie_card_s1").performClick()
        assertEquals("Dark", selectedItem?.title)
    }
}
