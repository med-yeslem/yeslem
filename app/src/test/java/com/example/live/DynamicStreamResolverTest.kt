package com.example.live

import android.app.Application
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performScrollToNode
import androidx.compose.ui.test.performTextReplacement
import androidx.test.core.app.ApplicationProvider
import com.example.beyond.business.BeyondBusinessViewModel
import com.example.beyond.business.CmsChannelSourceConfig
import com.example.beyond.business.CmsLiveChannelsState
import com.example.beyond.business.CmsPublishedChannelConfig
import com.example.beyond.business.PlaylistJsonMapper
import com.example.beyond.business.SupabaseBusinessClient
import com.example.beyond.ui.admin.AdminStreamResolverSection
import com.example.live.data.api.DynamicStreamResolverRepository
import com.example.live.data.api.LiveStreamResolver
import com.example.live.data.api.SupabaseRestClient
import com.example.live.data.database.LiveCredentialVault
import com.example.live.data.database.LiveDatabase
import com.example.live.data.models.LiveChannel
import com.example.live.data.models.LivePlaybackPreferences
import com.example.live.data.models.ResolverChannelItem
import com.example.live.data.models.ResolverDashboardOverview
import com.example.live.data.models.ResolverRefreshHistoryItem
import com.example.live.data.models.ResolverServerItem
import com.example.live.data.models.ResolverStatsSummary
import com.example.live.data.parsers.PlaylistImportProcessor
import com.example.live.data.repositories.IptvRepository
import com.example.prefs.AppLanguage
import com.example.prefs.LocalAppStrings
import com.example.prefs.stringsFor
import com.example.ui.theme.BeyondSpoiledTheme
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.runBlocking
import okhttp3.Interceptor
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.util.concurrent.atomic.AtomicInteger

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], qualifiers = "w411dp-h891dp")
class DynamicStreamResolverTest {

    @get:Rule
    val composeRule = createComposeRule()

    @Test
    fun `CmsChannelSourceConfig picks valid shared resolved URL and merges headers while falling back when expired`() {
        val now = 1_700_000_000_000L
        val validSource = CmsChannelSourceConfig(
            id = "srv-1",
            channelId = "ch-1",
            label = "Server 1",
            streamUrl = "https://origin.example.com/?live=1&server=1",
            resolvedUrl = "https://cdn.example.com/live/bein1.m3u8?token=fresh",
            resolvedAudioUrl = "https://cdn.example.com/live/bein1-audio.m3u8",
            headers = mapOf("Referer" to "https://origin.example.com/"),
            resolvedHeaders = mapOf("User-Agent" to "Beyond/3.0", "X-Mirror" to "edge-2"),
            resolvedExpiresAtMs = now + 120_000L,
            needsRefresh = false
        )

        assertEquals("https://cdn.example.com/live/bein1.m3u8?token=fresh", validSource.effectiveStreamUrl(now))
        assertEquals("https://cdn.example.com/live/bein1-audio.m3u8", validSource.effectiveAudioUrl(now))
        val hdrs = validSource.effectiveHeaders()
        assertEquals("https://origin.example.com/", hdrs["Referer"])
        assertEquals("Beyond/3.0", hdrs["User-Agent"])
        assertEquals("edge-2", hdrs["X-Mirror"])

        val expiredSource = validSource.copy(resolvedExpiresAtMs = now + 5_000L)
        assertEquals("https://origin.example.com/?live=1&server=1", expiredSource.effectiveStreamUrl(now))

        val flaggedSource = validSource.copy(needsRefresh = true)
        assertEquals("https://origin.example.com/?live=1&server=1", flaggedSource.effectiveStreamUrl(now))
    }

    @Test
    fun `M3U importer parses EXTVLCOPT headers and groups multi-server variants for admin review`() {
        val m3u = """
            #EXTM3U
            #EXTINF:-1 group-title="Arabic Sports" tvg-logo="https://cdn.example.com/bein1.png",BEIN SPORTS 1 Server 1
            #EXTVLCOPT:http-referrer=https://alwanlive.stream/
            #EXTVLCOPT:http-user-agent=CustomUA/1.0
            https://alwanlive.stream/live1_s1.m3u8
            #EXTINF:-1 group-title="Arabic Sports",BEIN SPORTS 1 Server 2
            https://alwanlive.stream/live1_s2.m3u8
            #EXTINF:-1 group-title="Arabic Sports",BEIN SPORTS 1 [Backup]
            https://alwanlive.stream/live1_backup.m3u8
            #EXTINF:-1 group-title="Arabic Sports",Al Kass One
            https://cdn.example.com/alkass1.m3u8
        """.trimIndent()

        val preview = PlaylistImportProcessor.processText(m3u, fileName = "sports.m3u")
        assertEquals(4, preview.parsedChannels.size)
        assertEquals(0, preview.duplicateCount)
        assertTrue(preview.parsedChannels.first().statusReason.contains("Referer: https://alwanlive.stream/"))

        assertEquals(1, preview.groupedCandidates.size)
        val group = preview.groupedCandidates.first()
        assertEquals("BEIN SPORTS 1", group.suggestedChannelName)
        assertEquals(3, group.variants.size)
        assertEquals("https://cdn.example.com/bein1.png", group.logoUrl)
    }

    @Test
    fun `M3U importer groups query-param multi-server channels with identical display name`() {
        val m3u = """
            #EXTM3U
            #EXTINF:-1,BEIN SPORTS 1
            https://edge.example.com/live.m3u8?live=1&server=1
            #EXTINF:-1,BEIN SPORTS 1
            https://edge.example.com/live.m3u8?live=1&server=2
        """.trimIndent()

        val preview = PlaylistImportProcessor.processText(m3u, fileName = "bein.m3u")
        assertEquals(2, preview.parsedChannels.size)
        assertEquals(1, preview.groupedCandidates.size)
        assertEquals("Server 1", preview.groupedCandidates[0].variants[0].serverLabel)
        assertEquals("Server 2", preview.groupedCandidates[0].variants[1].serverLabel)
    }

    @Test
    fun `DynamicStreamResolverRepository parses admin overview JSON accurately`() {
        val json = JSONObject().apply {
            put(
                "stats",
                JSONObject().apply {
                    put("totalChannels", 4)
                    put("totalServers", 12)
                    put("workingServers", 9)
                    put("failedServers", 2)
                    put("needingRefresh", 1)
                    put("activeJobsCount", 1)
                    put("lastSuccessfulRefreshAt", "2026-12-11T14:00:00Z")
                }
            )
            put(
                "channels",
                JSONArray().put(
                    JSONObject().apply {
                        put("id", "ch-bein1")
                        put("channel_key", "bein_sports_1")
                        put("name", "BEIN SPORTS 1")
                        put("health_status", "WORKING")
                        put(
                            "servers",
                            JSONArray()
                                .put(
                                    JSONObject().apply {
                                        put("id", "srv-2")
                                        put("channel_id", "ch-bein1")
                                        put("label", "Server 2")
                                        put("stream_url", "https://alwanlive.stream/?live=1&server=2")
                                        put("priority_order", 1)
                                        put("health_status", "WORKING")
                                        put("auto_fallback_enabled", true)
                                        put(
                                            "resolved_playback",
                                            JSONObject().apply {
                                                put("resolved_url", "https://cdn.example.com/s2.m3u8")
                                                put("expires_at", "2026-12-11T18:00:00Z")
                                            }
                                        )
                                    }
                                )
                                .put(
                                    JSONObject().apply {
                                        put("id", "srv-1")
                                        put("channel_id", "ch-bein1")
                                        put("label", "Server 1")
                                        put("stream_url", "https://alwanlive.stream/?live=1&server=1")
                                        put("priority_order", 0)
                                        put("health_status", "UNAVAILABLE")
                                        put("consecutive_failures", 2)
                                        put("needs_refresh", true)
                                        put("last_error", "Token expired (HTTP 403)")
                                    }
                                )
                        )
                    }
                )
            )
            put(
                "playlists",
                JSONArray().put(
                    JSONObject().apply {
                        put("id", "pl-1")
                        put("name", "Beyond Streams")
                        put("category", "Sports")
                        put("channel_count", 1)
                        put("is_published", true)
                    }
                )
            )
            put(
                "recentFailures",
                JSONArray().put(
                    JSONObject().apply {
                        put("id", "hist-1")
                        put("server_id", "srv-1")
                        put("channel_id", "ch-bein1")
                        put("trigger_type", "USER_RETRY")
                        put("adapter_name", "HTML_EMBED")
                        put("outcome", "FAILED")
                        put("http_status", 403)
                        put("error_message", "Access denied")
                    }
                )
            )
        }

        val overview = DynamicStreamResolverRepository.parseOverview(json)
        assertEquals(4, overview.stats.totalChannels)
        assertEquals(12, overview.stats.totalServers)
        assertEquals(9, overview.stats.workingServers)
        assertEquals(1, overview.stats.activeJobsCount)
        assertEquals(1, overview.channels.size)
        // Sorted by priority_order ascending
        assertEquals("srv-1", overview.channels[0].servers[0].id)
        assertTrue(overview.channels[0].servers[0].needsRefresh)
        assertEquals(2, overview.channels[0].servers[0].consecutiveFailures)
        assertEquals("https://cdn.example.com/s2.m3u8", overview.channels[0].servers[1].resolvedUrl)
        assertEquals(1, overview.recentFailures.size)
        assertEquals(403, overview.recentFailures[0].httpStatus)
        assertEquals(1, overview.playlists.size)
        assertEquals("Beyond Streams", overview.playlists[0].name)
    }

    @Test
    fun `PlaylistJsonMapper preserves extracted headers_json and Referer into LiveChannel`() {
        val plJson = JSONObject().apply {
            put("id", "pl-row-1")
            put("playlist_id", "pl-beyond")
            put("channel_name", "beIN Sports 1")
            put("stream_url", "https://cdn.example.com/live/bein1.m3u8?token=fresh")
            put("stream_format", "HLS")
            put("player_type", "NATIVE")
            put("tvg_id", "bein_sports_1")
            put("referer", "https://player.example.com/embed/1")
            put("user_agent", "BeyondAgent/2.0")
            put(
                "headers_json",
                JSONObject().apply {
                    put("Referer", "https://player.example.com/embed/1")
                    put("Origin", "https://player.example.com")
                    put("User-Agent", "BeyondAgent/2.0")
                    put("Authorization", "Bearer stream-token")
                }
            )
        }
        val parsed = PlaylistJsonMapper.parsePlaylistChannel(plJson)
        val live = parsed.toLiveChannel("Beyond Streams")
        assertEquals("https://player.example.com/embed/1", live.referer)
        assertEquals("BeyondAgent/2.0", live.userAgent)
        assertEquals("https://player.example.com", live.headers["Origin"])
        assertEquals("Bearer stream-token", live.headers["Authorization"])
    }

    @Test
    fun `recoverPlaybackOnTryAgain coalesces concurrent calls and preserves cache on failed probe`() = runBlocking {
        val context = ApplicationProvider.getApplicationContext<Application>()
        val db = LiveDatabase.getInstance(context)
        val vault = LiveCredentialVault(context)
        val iptvRepo = IptvRepository(
            context = context,
            providerDao = db.providerDao(),
            channelDao = db.channelDao(),
            mappingDao = db.mappingDao(),
            credentialVault = vault,
            supabaseClient = SupabaseRestClient(vault),
            epgDao = db.epgProgrammeDao()
        )

        val server2Hits = AtomicInteger(0)
        val allowServer2ToSucceed = AtomicInteger(1)
        val interceptor = Interceptor { chain ->
            val url = chain.request().url.toString()
            when {
                url.contains("srv2.m3u8") && allowServer2ToSucceed.get() == 1 -> {
                    server2Hits.incrementAndGet()
                    Thread.sleep(60)
                    Response.Builder()
                        .request(chain.request())
                        .protocol(Protocol.HTTP_1_1)
                        .code(200)
                        .message("OK")
                        .header("Content-Type", "application/vnd.apple.mpegurl")
                        .body("#EXTM3U\n#EXT-X-VERSION:3\n#EXTINF:6.0,\nseg0.ts\n".toResponseBody("application/vnd.apple.mpegurl".toMediaType()))
                        .build()
                }
                else -> {
                    Response.Builder()
                        .request(chain.request())
                        .protocol(Protocol.HTTP_1_1)
                        .code(404)
                        .message("Not Found")
                        .body("expired".toResponseBody("text/plain".toMediaType()))
                        .build()
                }
            }
        }
        val okClient = OkHttpClient.Builder().addInterceptor(interceptor).build()
        val resolverRepo = DynamicStreamResolverRepository(
            businessClient = SupabaseBusinessClient(vault, okClient),
            iptvRepository = iptvRepo,
            streamResolver = LiveStreamResolver(okClient)
        )

        val channel = LiveChannel(
            id = "cms_ch-bein-test",
            providerId = IptvRepository.CMS_PROVIDER_ID,
            name = "BEIN SPORTS 1",
            streamUrl = "https://edge.example.com/srv1.m3u8",
            category = "Sports",
            streamFormat = "HLS",
            sourceRepo = "Beyond Cloud"
        )
        val cmsState = CmsLiveChannelsState(
            publishedChannels = listOf(
                CmsPublishedChannelConfig(
                    id = "ch-bein-test",
                    name = "BEIN SPORTS 1",
                    slug = "bein_1",
                    sources = listOf(
                        CmsChannelSourceConfig(
                            id = "srv-1",
                            channelId = "ch-bein-test",
                            label = "Server 1",
                            streamUrl = "https://edge.example.com/srv1.m3u8",
                            priorityOrder = 0
                        ),
                        CmsChannelSourceConfig(
                            id = "srv-2",
                            channelId = "ch-bein-test",
                            label = "Server 2",
                            streamUrl = "https://edge.example.com/srv2.m3u8",
                            priorityOrder = 1
                        )
                    )
                )
            )
        )

        // Fire two concurrent Try Again calls; expect coalescing to probe Server 2 only once
        val results = listOf(
            async {
                resolverRepo.recoverPlaybackOnTryAgain(
                    channel = channel,
                    failedStreamUrl = "https://edge.example.com/srv1.m3u8",
                    failureReason = "403 Forbidden",
                    cmsState = cmsState,
                    preferences = LivePlaybackPreferences()
                )
            },
            async {
                resolverRepo.recoverPlaybackOnTryAgain(
                    channel = channel,
                    failedStreamUrl = "https://edge.example.com/srv1.m3u8",
                    failureReason = "403 Forbidden",
                    cmsState = cmsState,
                    preferences = LivePlaybackPreferences()
                )
            }
        ).awaitAll()

        val first = results[0]
        val second = results[1]
        assertNotNull(first)
        assertNotNull(second)
        assertEquals("https://edge.example.com/srv2.m3u8", first!!.streamUrl)
        assertEquals("https://edge.example.com/srv2.m3u8", second!!.streamUrl)
        assertEquals(1, server2Hits.get())
        assertTrue(first.coalesced || second.coalesced)

        // Now simulate temporary upstream outage on a subsequent probe: cached valid URL stays intact!
        allowServer2ToSucceed.set(0)
        val failedRecovery = resolverRepo.recoverPlaybackOnTryAgain(
            channel = channel,
            failedStreamUrl = "https://edge.example.com/srv1.m3u8",
            failureReason = "502 Bad Gateway",
            cmsState = cmsState,
            preferences = LivePlaybackPreferences()
        )
        assertNull(failedRecovery)
        val cachedAfterFailure = resolverRepo.getCachedOrPrimaryConfig(channel, cmsState)
        assertEquals("https://edge.example.com/srv2.m3u8", cachedAfterFailure.streamUrl)
    }

    @Test
    fun `AdminStreamResolverSection displays stats summary and multi-server channel cards`() {
        val app = ApplicationProvider.getApplicationContext<Application>()
        val vm = BeyondBusinessViewModel(app)
        val sampleOverview = ResolverDashboardOverview(
            stats = ResolverStatsSummary(
                totalChannels = 2,
                totalServers = 5,
                workingServers = 4,
                failedServers = 1,
                needingRefresh = 1,
                activeJobsCount = 0,
                lastSuccessfulRefreshAt = "2026-12-11T15:00:00Z"
            ),
            channels = listOf(
                ResolverChannelItem(
                    id = "ch-1",
                    channelKey = "bein_1",
                    name = "BEIN SPORTS 1",
                    healthStatus = "WORKING",
                    servers = listOf(
                        ResolverServerItem(
                            id = "srv-1",
                            channelId = "ch-1",
                            label = "Server 1",
                            streamUrl = "https://alwanlive.stream/?live=1&server=1",
                            resolvedUrl = "https://cdn.example.com/bein1.m3u8",
                            healthStatus = "WORKING",
                            priorityOrder = 0
                        ),
                        ResolverServerItem(
                            id = "srv-2",
                            channelId = "ch-1",
                            label = "Server 2",
                            streamUrl = "https://alwanlive.stream/?live=1&server=2",
                            healthStatus = "UNAVAILABLE",
                            consecutiveFailures = 2,
                            needsRefresh = true,
                            lastError = "HTTP 403",
                            priorityOrder = 1
                        )
                    )
                )
            ),
            recentHistory = listOf(
                ResolverRefreshHistoryItem(
                    id = "h1",
                    serverId = "srv-1",
                    channelId = "ch-1",
                    triggerType = "USER_RETRY",
                    adapterName = "HTML_EMBED",
                    outcome = "SUCCESS",
                    httpStatus = 200,
                    latencyMs = 142,
                    resolvedFormat = "HLS"
                )
            )
        )

        composeRule.setContent {
            BeyondSpoiledTheme {
                CompositionLocalProvider(LocalAppStrings provides stringsFor(AppLanguage.EN)) {
                    AdminStreamResolverSection(
                        businessViewModel = vm,
                        overviewOverride = sampleOverview
                    )
                }
            }
        }

        composeRule.waitForIdle()
        composeRule.onNodeWithTag("admin_stream_resolver_section").assertIsDisplayed()
        composeRule.onNodeWithTag("resolver_add_channel_button").assertIsDisplayed()
        composeRule.onNodeWithTag("resolver_refresh_all_button").assertIsDisplayed()
        composeRule.onNodeWithTag("resolver_stats_grid").assertIsDisplayed()
        composeRule.onNodeWithTag("resolver_search_input").assertIsDisplayed()
        composeRule.onNodeWithText("BEIN SPORTS 1").assertIsDisplayed()
        composeRule.onNodeWithTag("resolver_channel_card_ch-1").assertIsDisplayed()
        composeRule.onNodeWithTag("admin_stream_resolver_section")
            .performScrollToNode(hasTestTag("resolver_add_server_ch-1"))
        composeRule.onNodeWithTag("resolver_add_server_ch-1").assertIsDisplayed()

        // Tap "Add Channel & Website Servers" and verify multi-server webpage dialog opens cleanly
        composeRule.onNodeWithTag("admin_stream_resolver_section").performScrollToNode(hasTestTag("resolver_add_channel_button"))
        composeRule.onNodeWithTag("resolver_add_channel_button").performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("resolver_add_channel_dialog").assertIsDisplayed()
        composeRule.onNodeWithTag("resolver_channel_name_input").performScrollTo().performTextReplacement("beIN Sports 2")
        composeRule.onNodeWithTag("resolver_server_url_input_0").performScrollTo().performTextReplacement("https://alwanlive.stream/?live=2&server=1")
        composeRule.onNodeWithTag("resolver_dialog_add_server_button").performScrollTo().performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("resolver_server_url_input_1").performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithTag("resolver_dialog_save_button").assertIsDisplayed()
    }
}
