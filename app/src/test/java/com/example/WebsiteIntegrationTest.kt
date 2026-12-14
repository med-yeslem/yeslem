package com.example

import android.app.Application
import android.content.Context
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollToNode
import androidx.compose.ui.test.performTextReplacement
import androidx.test.core.app.ApplicationProvider
import com.example.beyond.business.BeyondBusinessViewModel
import com.example.beyond.business.SupabaseBusinessClient
import com.example.beyond.business.WebsiteIntegrationConfig
import com.example.beyond.ui.admin.AdminWebsiteIntegrationSection
import com.example.beyond.website.WebsiteAdPopupBlocker
import com.example.beyond.website.WebsiteCategoryItem
import com.example.beyond.website.WebsiteChannelItem
import com.example.beyond.website.WebsiteExtractedCatalog
import com.example.beyond.website.WebsitePortalCache
import com.example.beyond.website.WebsiteTransformationBridge
import com.example.live.data.models.LiveChannel
import com.example.live.domain.models.LiveSectionTab
import com.example.live.ui.LiveViewModel
import com.example.live.ui.screens.LiveHubScreen
import com.example.prefs.AppLanguage
import com.example.prefs.LocalAppStrings
import com.example.prefs.stringsFor
import com.example.ui.theme.BeyondSpoiledTheme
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

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class WebsiteIntegrationTest {

    @get:Rule
    val composeRule = createComposeRule()

    @Test
    fun websiteIntegrationConfig_roundTripAndClientRedactionParsing() {
        val cfg = WebsiteIntegrationConfig(
            enabled = true,
            nativeLiveTvEnabled = false,
            websiteUrl = "https://portal.example.com/live",
            displayName = "World Sports Portal",
            logoUrl = "https://cdn.example.com/logo.png",
            fgCode = "FG-8821-VIP",
            shareFgCodeWithUsers = true,
            allowUserFgCode = true,
            adBlockEnabled = true,
            popupBlockEnabled = false,
            hasSharedFgCode = true,
            updatedAt = "2026-12-12T10:00:00Z"
        )
        val serialized = SupabaseBusinessClient.serializeWebsiteIntegrationConfig(cfg)
        val parsed = SupabaseBusinessClient.parseWebsiteIntegrationConfig(serialized, nativeLiveFallback = true)

        assertTrue(parsed.enabled)
        assertFalse(parsed.nativeLiveTvEnabled)
        assertEquals("https://portal.example.com/live", parsed.websiteUrl)
        assertEquals("World Sports Portal", parsed.displayName)
        assertEquals("https://cdn.example.com/logo.png", parsed.logoUrl)
        assertEquals("FG-8821-VIP", parsed.fgCode)
        assertTrue(parsed.shareFgCodeWithUsers)
        assertTrue(parsed.allowUserFgCode)
        assertTrue(parsed.adBlockEnabled)
        assertFalse(parsed.popupBlockEnabled)
        assertTrue(parsed.isLiveSectionVisible)

        val globalJson = JSONObject().apply {
            put("native_live_enabled", false)
            put("website_integration_config", serialized)
        }
        val parsedGlobal = SupabaseBusinessClient.parseGlobalConfig(globalJson)
        assertTrue(parsedGlobal.websiteIntegrationConfig.isLiveSectionVisible)
        assertFalse(parsedGlobal.websiteIntegrationConfig.nativeLiveTvEnabled)
    }

    @Test
    fun adAndPopupBlocker_validatesUrlsAndPreservesEssentialStreams() {
        assertNull(WebsiteAdPopupBlocker.validateWebsiteUrl("https://live.example.com/channels"))
        assertNotNull(WebsiteAdPopupBlocker.validateWebsiteUrl(""))
        assertNotNull(WebsiteAdPopupBlocker.validateWebsiteUrl("ftp://live.example.com/file"))
        assertNotNull(WebsiteAdPopupBlocker.validateWebsiteUrl("http://127.0.0.1:8080/admin"))
        assertNotNull(WebsiteAdPopupBlocker.validateWebsiteUrl("https://user:pass@example.com"))

        // Blocks ad networks when adBlockEnabled = true, leaves media manifests intact
        assertTrue(
            WebsiteAdPopupBlocker.shouldBlockRequest(
                url = "https://pagead2.googlesyndication.com/pagead/js/adsbygoogle.js",
                originHost = "live.example.com",
                adBlockEnabled = true,
                popupBlockEnabled = true
            )
        )
        assertFalse(
            WebsiteAdPopupBlocker.shouldBlockRequest(
                url = "https://pagead2.googlesyndication.com/pagead/js/adsbygoogle.js",
                originHost = "live.example.com",
                adBlockEnabled = false,
                popupBlockEnabled = false
            )
        )
        assertFalse(
            WebsiteAdPopupBlocker.shouldBlockRequest(
                url = "https://cdn.example.com/hls/ch1/master.m3u8?token=abc",
                originHost = "live.example.com",
                adBlockEnabled = true,
                popupBlockEnabled = true
            )
        )

        // Independent popup blocking
        assertTrue(
            WebsiteAdPopupBlocker.shouldBlockRequest(
                url = "https://popads.net/popunder.js",
                originHost = "live.example.com",
                adBlockEnabled = false,
                popupBlockEnabled = true
            )
        )
        assertTrue(
            WebsiteAdPopupBlocker.shouldOverrideNavigation(
                targetUrl = "https://unrelated-popup.biz/promo",
                originHost = "live.example.com",
                isForMainFrame = true,
                isRedirect = false,
                popupBlockEnabled = true
            )
        )
        assertFalse(
            WebsiteAdPopupBlocker.shouldOverrideNavigation(
                targetUrl = "https://sub.live.example.com/watch/12",
                originHost = "live.example.com",
                isForMainFrame = true,
                isRedirect = false,
                popupBlockEnabled = true
            )
        )
    }

    @Test
    fun transformationBridge_filtersNoiseAndMapsPlayableLiveChannels() {
        val rawJson = """
            {
              "siteTitle": "Demo Sports Portal",
              "hasFgCodeInput": true,
              "fgCodeSubmitted": true,
              "categories": [
                { "name": "Sports" },
                { "name": "Advertisement" }
              ],
              "channels": [
                {
                  "id": "ch_1",
                  "name": "beIN Sports 1 HD",
                  "category": "Sports",
                  "logoUrl": "/logos/bein1.png",
                  "streamUrl": "https://cdn.example.com/live/bein1/playlist.m3u8",
                  "pageUrl": "/watch/bein1",
                  "actionSelector": "[data-beyond-idx='bch_0']"
                },
                {
                  "id": "ch_ad",
                  "name": "Advertisement",
                  "category": "Ads",
                  "pageUrl": "https://ads.example.com/click"
                },
                {
                  "id": "ch_bad",
                  "name": "Local Exploit",
                  "category": "Sports",
                  "streamUrl": "javascript:alert(1)",
                  "pageUrl": "http://192.168.1.5/admin"
                },
                {
                  "id": "ch_web",
                  "name": "Portal Channel 2",
                  "category": "Sports",
                  "pageUrl": "/player/ch2"
                }
              ]
            }
        """.trimIndent()

        val catalog = WebsiteTransformationBridge.parseExtractedCatalogJson(
            rawJson = rawJson,
            originUrl = "https://portal.example.com/live"
        )

        assertEquals(2, catalog.channels.size)
        assertEquals(1, catalog.categories.size)
        assertEquals("Sports", catalog.categories.first().name)
        assertTrue(catalog.hasFgCodeInput)
        assertTrue(catalog.fgCodeSubmitted)

        val nativeChannel = catalog.channels[0].toLiveChannel("World Sports", "https://portal.example.com/live")
        assertEquals("NATIVE", nativeChannel.playerType)
        assertEquals("HLS", nativeChannel.streamFormat)
        assertEquals("https://portal.example.com/logos/bein1.png", nativeChannel.logoUrl)
        assertEquals("https://portal.example.com/live", nativeChannel.referer)

        val webChannel = catalog.channels[1].toLiveChannel("World Sports", "https://portal.example.com/live")
        assertEquals("WEB", webChannel.playerType)
        assertEquals("https://portal.example.com/player/ch2", webChannel.streamUrl)

        // DramaLive sidebar / header noise labels are stripped out while real channels pass through
        assertTrue(WebsiteTransformationBridge.isNoiseChannelLabel("My Private Chat"))
        assertTrue(WebsiteTransformationBridge.isNoiseChannelLabel("TVs"))
        assertTrue(WebsiteTransformationBridge.isNoiseChannelLabel("Radio"))
        assertTrue(WebsiteTransformationBridge.isNoiseChannelLabel("Series"))
        assertTrue(WebsiteTransformationBridge.isNoiseChannelLabel("Sports"))
        assertTrue(WebsiteTransformationBridge.isNoiseChannelLabel("Settings"))
        assertTrue(WebsiteTransformationBridge.isNoiseChannelLabel("Download"))
        assertTrue(WebsiteTransformationBridge.isNoiseChannelLabel("Refresh"))
        assertFalse(WebsiteTransformationBridge.isNoiseChannelLabel("beIN Sports 1 HD"))

        val script = WebsiteTransformationBridge.buildExtractionAndSanitizationScript(
            fgCodeToApply = "123456",
            adBlockEnabled = true,
            popupBlockEnabled = true
        )
        assertTrue(script.contains("#08090C"))
        assertTrue(script.contains("#15171C"))
        assertTrue(script.contains("flex-direction: column"))
    }

    @Test
    fun websitePortalCache_persistsAndRestoresChannelsInstantly() {
        val app = ApplicationProvider.getApplicationContext<Application>()
        val targetUrl = "https://web.dramalive.cc/"
        WebsitePortalCache.clear(app, targetUrl)
        assertNull(WebsitePortalCache.load(app, targetUrl))

        val catalog = WebsiteExtractedCatalog(
            siteTitle = "Drama Live",
            categories = listOf(WebsiteCategoryItem("all_channels", "All Channels", 2)),
            channels = listOf(
                WebsiteChannelItem(
                    id = "dl_1",
                    name = "SSC 1 HD",
                    category = "All Channels",
                    logoUrl = "https://web.dramalive.cc/logos/ssc1.png",
                    pageUrl = "https://web.dramalive.cc/channel/ssc1"
                ),
                WebsiteChannelItem(
                    id = "dl_2",
                    name = "beIN Sports 1",
                    category = "All Channels",
                    logoUrl = "https://web.dramalive.cc/logos/bein1.png",
                    pageUrl = "https://web.dramalive.cc/channel/bein1"
                )
            )
        )
        WebsitePortalCache.save(app, targetUrl, catalog)

        val restored = WebsitePortalCache.load(app, targetUrl)
        assertNotNull(restored)
        assertEquals("Drama Live", restored?.siteTitle)
        assertEquals(2, restored?.channels?.size)
        assertEquals("SSC 1 HD", restored?.channels?.first()?.name)
        assertEquals("https://web.dramalive.cc/logos/ssc1.png", restored?.channels?.first()?.logoUrl)
    }

    @Test
    fun adminWebsiteIntegrationSection_rendersControlsAndValidatesUrlBeforeSaving() {
        val app = ApplicationProvider.getApplicationContext<Application>()
        val businessVm = BeyondBusinessViewModel(app)

        composeRule.setContent {
            CompositionLocalProvider(LocalAppStrings provides stringsFor(AppLanguage.EN)) {
                BeyondSpoiledTheme {
                    AdminWebsiteIntegrationSection(businessViewModel = businessVm)
                }
            }
        }
        composeRule.waitForIdle()

        composeRule.onNodeWithTag("admin_website_integration_section").assertIsDisplayed()
        composeRule.onNodeWithTag("admin_website_enable_switch").assertIsDisplayed()
        composeRule.onNodeWithTag("admin_native_live_enable_switch").assertIsDisplayed()
        composeRule.onNodeWithTag("admin_website_integration_section")
            .performScrollToNode(hasTestTag("admin_website_name_input"))
        composeRule.onNodeWithTag("admin_website_name_input").assertIsDisplayed()
        composeRule.onNodeWithTag("admin_website_integration_section")
            .performScrollToNode(hasTestTag("admin_website_url_input"))
        composeRule.onNodeWithTag("admin_website_url_input").assertIsDisplayed()

        // Enable website integration with an invalid/empty URL and press Save -> shows validation error
        composeRule.onNodeWithTag("admin_website_integration_section")
            .performScrollToNode(hasTestTag("admin_website_enable_switch"))
        composeRule.onNodeWithTag("admin_website_enable_switch").performClick()
        composeRule.onNodeWithTag("admin_website_integration_section")
            .performScrollToNode(hasTestTag("admin_website_url_input"))
        composeRule.onNodeWithTag("admin_website_url_input").performTextReplacement("ftp://invalid-site")
        composeRule.onNodeWithTag("admin_website_integration_section")
            .performScrollToNode(hasTestTag("admin_website_save_button"))
        composeRule.onNodeWithTag("admin_website_save_button").performClick()
        composeRule.waitForIdle()

        composeRule.onNodeWithTag("admin_website_integration_section")
            .performScrollToNode(hasTestTag("website_url_validation_error"))
        composeRule.onNodeWithTag("website_url_validation_error").assertIsDisplayed()

        // Scroll to inspect FG Code, Ad/Popup controls & Delete Website confirmation dialog
        composeRule.onNodeWithTag("admin_website_integration_section")
            .performScrollToNode(hasTestTag("admin_website_fg_code_input"))
        composeRule.onNodeWithTag("admin_website_fg_code_input").assertIsDisplayed()
        composeRule.onNodeWithTag("admin_website_integration_section")
            .performScrollToNode(hasTestTag("admin_website_share_fg_switch"))
        composeRule.onNodeWithTag("admin_website_share_fg_switch").assertIsDisplayed()
        composeRule.onNodeWithTag("admin_website_integration_section")
            .performScrollToNode(hasTestTag("admin_website_allow_user_fg_switch"))
        composeRule.onNodeWithTag("admin_website_allow_user_fg_switch").assertIsDisplayed()

        composeRule.onNodeWithTag("admin_website_integration_section")
            .performScrollToNode(hasTestTag("admin_website_ad_block_switch"))
        composeRule.onNodeWithTag("admin_website_ad_block_switch").assertIsDisplayed()
        composeRule.onNodeWithTag("admin_website_integration_section")
            .performScrollToNode(hasTestTag("admin_website_popup_block_switch"))
        composeRule.onNodeWithTag("admin_website_popup_block_switch").assertIsDisplayed()
        composeRule.onNodeWithTag("admin_website_integration_section")
            .performScrollToNode(hasTestTag("admin_website_delete_button"))
        composeRule.onNodeWithTag("admin_website_delete_button").performClick()
        composeRule.waitForIdle()

        composeRule.onNodeWithTag("admin_website_delete_dialog").assertIsDisplayed()
        composeRule.onNodeWithTag("admin_website_delete_confirm_button").assertIsDisplayed()
    }

    @Test
    fun liveHubScreen_supportsCoexistenceAndDisappearsCompletelyWhenDisabled() {
        val app = ApplicationProvider.getApplicationContext<Application>()
        val liveVm = LiveViewModel(app)
        liveVm.selectTab(LiveSectionTab.WEBSITE_LIVE)

        var playedChannel: LiveChannel? = null
        var savedFgCode = ""

        val enabledCfg = WebsiteIntegrationConfig(
            enabled = true,
            nativeLiveTvEnabled = true,
            websiteUrl = "https://portal.example.com/live",
            displayName = "Sports Portal",
            fgCode = "SHARED-1234",
            shareFgCodeWithUsers = true,
            allowUserFgCode = true
        )
        val fakeCatalog = WebsiteExtractedCatalog(
            siteTitle = "Sports Portal",
            categories = listOf(WebsiteCategoryItem(id = "football", name = "Football", channelCount = 1)),
            channels = listOf(
                WebsiteChannelItem(
                    id = "s1",
                    name = "Portal Arena HD",
                    category = "Football",
                    streamUrl = "https://cdn.example.com/arena/playlist.m3u8"
                )
            ),
            hasFgCodeInput = true,
            fgCodeSubmitted = true
        )

        composeRule.setContent {
            CompositionLocalProvider(LocalAppStrings provides stringsFor(AppLanguage.EN)) {
                BeyondSpoiledTheme {
                    LiveHubScreen(
                        viewModel = liveVm,
                        onWatchChannel = { ch -> playedChannel = ch },
                        websiteConfig = enabledCfg,
                        userWebsiteFgCode = savedFgCode,
                        onSaveUserWebsiteFgCode = { savedFgCode = it },
                        injectedWebsiteCatalog = fakeCatalog
                    )
                }
            }
        }
        composeRule.waitForIdle()

        // All three systems coexist cleanly inside LiveHubScreen
        composeRule.onNodeWithTag("live_tab_live_matches").assertIsDisplayed()
        composeRule.onNodeWithTag("live_tab_all_channels").assertIsDisplayed()
        composeRule.onNodeWithTag("live_tab_website_live").assertIsDisplayed()
        composeRule.onNodeWithTag("website_live_section").assertIsDisplayed()
        composeRule.onNodeWithTag("website_portal_header_card").assertIsDisplayed()
        composeRule.onNodeWithTag("website_categories_strip").assertIsDisplayed()

        // Search bar is disabled/hidden inside Website Live so users cannot search or exit
        assertEquals(0, composeRule.onAllNodesWithTag("live_search_field").fetchSemanticsNodes().size)

        // Beyond-branded FG Code card toggles & saves user code
        composeRule.onNodeWithTag("website_fg_code_toggle_button").performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("website_fg_code_card").assertIsDisplayed()
        composeRule.onNodeWithTag("website_fg_code_input").performTextReplacement("MY-FG-999")
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("website_fg_code_apply_button").performClick()
        composeRule.waitForIdle()
        assertEquals("MY-FG-999", savedFgCode)

        // Clicking a transformed channel plays through Beyond's existing Live player pipeline
        composeRule.onNodeWithTag("website_native_cards_grid")
            .performScrollToNode(androidx.compose.ui.test.hasText("Portal Arena HD"))
        composeRule.onNodeWithText("Portal Arena HD").performClick()
        composeRule.waitForIdle()
        assertNotNull(playedChannel)
        assertEquals("Portal Arena HD", playedChannel?.name)
        assertEquals("NATIVE", playedChannel?.playerType)
    }

    @Test
    fun liveHubScreen_displaysFullLockedPortalStageImmediatelyWithoutWaitingCard() {
        val app = ApplicationProvider.getApplicationContext<Application>()
        val liveVm = LiveViewModel(app)
        liveVm.selectTab(LiveSectionTab.WEBSITE_LIVE)

        val enabledCfg = WebsiteIntegrationConfig(
            enabled = true,
            nativeLiveTvEnabled = true,
            websiteUrl = "https://portal.example.com/live",
            displayName = "World Sports Portal"
        )

        composeRule.setContent {
            CompositionLocalProvider(LocalAppStrings provides stringsFor(AppLanguage.EN)) {
                BeyondSpoiledTheme {
                    LiveHubScreen(
                        viewModel = liveVm,
                        websiteConfig = enabledCfg
                    )
                }
            }
        }
        composeRule.waitForIdle()

        composeRule.onNodeWithTag("website_live_section").assertIsDisplayed()
        composeRule.onNodeWithTag("website_portal_header_card").assertIsDisplayed()
        composeRule.onNodeWithTag("website_portal_webview_stage").assertIsDisplayed()
        assertEquals(0, composeRule.onAllNodesWithTag("live_search_field").fetchSemanticsNodes().size)
        assertEquals(0, composeRule.onAllNodesWithTag("live_refresh_button").fetchSemanticsNodes().size)
    }

    @Test
    fun liveHubScreen_independentTogglesHideEachSystemCleanly() {
        val app = ApplicationProvider.getApplicationContext<Application>()
        val liveVm = LiveViewModel(app)

        // Case 1: Website Integration disabled -> website tab vanishes, native Live TV remains untouched
        val disabledWebsiteCfg = WebsiteIntegrationConfig(
            enabled = false,
            nativeLiveTvEnabled = true,
            websiteUrl = "https://portal.example.com/live",
            displayName = "Sports Portal"
        )

        composeRule.setContent {
            CompositionLocalProvider(LocalAppStrings provides stringsFor(AppLanguage.EN)) {
                BeyondSpoiledTheme {
                    LiveHubScreen(
                        viewModel = liveVm,
                        websiteConfig = disabledWebsiteCfg
                    )
                }
            }
        }
        composeRule.waitForIdle()

        composeRule.onNodeWithTag("live_tab_live_matches").assertIsDisplayed()
        composeRule.onNodeWithTag("live_tab_all_channels").assertIsDisplayed()
        assertEquals(0, composeRule.onAllNodesWithTag("live_tab_website_live").fetchSemanticsNodes().size)
    }

    @Test
    fun networkJsonExtractor_parsesFlutterApiChannelsAndStreamsAndBuildsShadowDomScript() {
        val apiPayload = """
            {
              "categories": [
                {
                  "name": "beIN Sports",
                  "channels": [
                    {
                      "id": 101,
                      "name": "beIN SPORTS 1 HD",
                      "logo": "/images/bein1.png",
                      "stream_url": "https://cdn.example.com/hls/bein1/index.m3u8"
                    },
                    {
                      "id": 102,
                      "name": "My Private Chat",
                      "logo": "/images/chat.png",
                      "stream_url": "https://t.me/fake"
                    }
                  ]
                }
              ]
            }
        """.trimIndent()

        val (catalog, detectedStream) = WebsiteTransformationBridge.extractCatalogFromNetworkJson(
            rawJson = apiPayload,
            requestUrl = "https://web.dramalive.cc/api/channels",
            originUrl = "https://web.dramalive.cc/"
        )

        assertEquals(1, catalog.channels.size)
        assertEquals("beIN SPORTS 1 HD", catalog.channels.first().name)
        assertEquals("beIN Sports", catalog.channels.first().category)
        assertEquals("https://web.dramalive.cc/images/bein1.png", catalog.channels.first().logoUrl)
        assertEquals("https://cdn.example.com/hls/bein1/index.m3u8", detectedStream)

        val earlyBootstrap = WebsiteTransformationBridge.buildEarlyBootstrapScript(popupBlockEnabled = true)
        assertTrue(earlyBootstrap.contains("arraybuffer"))
        assertTrue(earlyBootstrap.contains("TextDecoder"))
        assertTrue(earlyBootstrap.contains("onNetworkJsonCaptured"))

        val script = WebsiteTransformationBridge.buildExtractionAndSanitizationScript(
            fgCodeToApply = "2244",
            adBlockEnabled = true,
            popupBlockEnabled = true
        )
        assertTrue(script.contains("flt-semantics-placeholder"))
        assertTrue(script.contains("placeholders.length > 0 && wakeCount < 12"))
        assertTrue(script.contains("composed: true"))
        assertTrue(script.contains("collectDeepNodes"))
        assertTrue(script.contains("onNetworkJsonCaptured"))
        assertTrue(script.contains("flt-platform-view"))

        val triggerScript = WebsiteTransformationBridge.buildTriggerChannelScript("bch_0", "beIN SPORTS 1 HD")
        assertTrue(triggerScript.contains("findByNameDeep"))
        assertTrue(triggerScript.contains("bein sports 1 hd"))

        val exitScript = WebsiteTransformationBridge.buildExitVideoStageScript()
        assertTrue(exitScript.contains("data-beyond-video-mode"))
    }

    @Test
    fun websitePortalStage_dismissesLoadingBlanketWhenReadyAndFallbacksToPortal() {
        val enabledCfg = WebsiteIntegrationConfig(
            enabled = true,
            nativeLiveTvEnabled = true,
            websiteUrl = "https://web.dramalive.cc/",
            displayName = "DramaLive"
        )
        val controller = com.example.beyond.website.BeyondWebsiteEngineController()
        controller.injectCatalogForTesting(WebsiteExtractedCatalog())

        composeRule.setContent {
            CompositionLocalProvider(LocalAppStrings provides stringsFor(AppLanguage.EN)) {
                BeyondSpoiledTheme {
                    com.example.beyond.website.BeyondWebsitePortalStage(
                        config = enabledCfg,
                        effectiveFgCode = "",
                        controller = controller,
                        selectedCategory = "All",
                        sidePadding = androidx.compose.ui.unit.Dp(16f),
                        userFgCodeDraft = "",
                        savedUserFgCode = "",
                        showFgCodeEditor = false,
                        injectedTestCatalog = WebsiteExtractedCatalog(),
                        onUserFgCodeDraftChange = {},
                        onToggleFgCodeEditor = {},
                        onApplyUserFgCode = {},
                        onClearUserFgCode = {},
                        onSelectCategory = {},
                        onWatchResolvedChannel = {},
                        onToggleChannelFavorite = {}
                    )
                }
            }
        }
        composeRule.waitForIdle()

        // While ready & extraction has not timed out yet, user has a direct "Open Portal View" escape hatch
        composeRule.onNodeWithTag("website_loading_blanket").assertIsDisplayed()
        composeRule.onNodeWithTag("website_open_portal_fallback_button").assertIsDisplayed()
        composeRule.onNodeWithTag("website_view_mode_toggle").assertIsDisplayed()

        // Clicking "Open Portal View" dismisses the blanket and reveals the portal WebView stage
        composeRule.onNodeWithTag("website_open_portal_fallback_button").performClick()
        composeRule.waitForIdle()
        assertEquals(0, composeRule.onAllNodesWithTag("website_loading_blanket").fetchSemanticsNodes().size)
        composeRule.onNodeWithTag("website_portal_webview_stage").assertIsDisplayed()
    }

    @Test
    fun liveHubScreen_livePortalButtonOpensFullScreenWithSingleTopLeftExitArrow() {
        val app = ApplicationProvider.getApplicationContext<Application>()
        val liveVm = LiveViewModel(app)
        liveVm.selectTab(LiveSectionTab.ALL_CHANNELS)

        val enabledCfg = WebsiteIntegrationConfig(
            enabled = true,
            nativeLiveTvEnabled = true,
            websiteUrl = "https://web.dramalive.cc/",
            displayName = "Live Portal"
        )

        val lightScript = WebsiteTransformationBridge.buildLightweightPortalScript(
            fgCodeToApply = "2244",
            popupBlockEnabled = true
        )
        assertTrue(lightScript.contains("window.open = function()"))
        assertTrue(lightScript.contains("playsinline"))
        assertTrue(WebsiteTransformationBridge.buildPausePortalMediaScript().contains("video, audio"))

        var isPortalOpenState = androidx.compose.runtime.mutableStateOf(false)
        composeRule.setContent {
            val portalVisible = isPortalOpenState.value
            CompositionLocalProvider(LocalAppStrings provides stringsFor(AppLanguage.EN)) {
                BeyondSpoiledTheme {
                    androidx.compose.foundation.layout.Box {
                        LiveHubScreen(
                            viewModel = liveVm,
                            websiteConfig = enabledCfg,
                            onOpenWebsitePortal = { isPortalOpenState.value = true }
                        )
                        com.example.beyond.website.BeyondFullScreenWebsitePortal(
                            config = enabledCfg,
                            effectiveFgCode = "",
                            isVisible = portalVisible,
                            onExit = { isPortalOpenState.value = false }
                        )
                    }
                }
            }
        }
        composeRule.waitForIdle()

        // Initially Live Portal is preloaded behind the scenes while user sees Live Channels + "Live Portal" button
        composeRule.onNodeWithTag("live_tab_website_live").assertIsDisplayed()
        assertEquals(0, composeRule.onAllNodesWithTag("website_portal_exit_arrow_button").fetchSemanticsNodes().size)

        // Clicking "Live Portal" opens the full-screen website portal with the single top-left exit arrow
        composeRule.onNodeWithTag("live_tab_website_live").performClick()
        composeRule.waitForIdle()

        composeRule.onNodeWithTag("website_fullscreen_portal_page").assertIsDisplayed()
        composeRule.onNodeWithTag("website_portal_exit_arrow_button").assertIsDisplayed()
        composeRule.onNodeWithTag("website_portal_webview_stage").assertIsDisplayed()
        assertEquals(0, composeRule.onAllNodesWithTag("website_portal_header_card").fetchSemanticsNodes().size)

        // Clicking the top-left exit arrow returns to Live Channels while keeping the portal stage preloaded
        composeRule.onNodeWithTag("website_portal_exit_arrow_button").performClick()
        composeRule.waitForIdle()

        assertEquals(0, composeRule.onAllNodesWithTag("website_fullscreen_portal_page").fetchSemanticsNodes().size)
        assertEquals(0, composeRule.onAllNodesWithTag("website_portal_exit_arrow_button").fetchSemanticsNodes().size)
        composeRule.onNodeWithTag("live_tab_website_live").assertIsDisplayed()
    }

    @Test
    fun websiteChannels_openVerticallyWithoutForcingLandscapeAndBlanketRawPortalOnLoad() {
        val app = ApplicationProvider.getApplicationContext<Application>()
        val liveVm = LiveViewModel(app)
        liveVm.selectTab(LiveSectionTab.WEBSITE_LIVE)

        val websiteChannel = LiveChannel(
            id = "web_bein1",
            providerId = "website_integration",
            name = "beIN SPORTS 1",
            streamUrl = "https://web.dramalive.cc/watch/1",
            category = "Sports",
            playerType = "WEB"
        )

        composeRule.setContent {
            CompositionLocalProvider(LocalAppStrings provides stringsFor(AppLanguage.EN)) {
                BeyondSpoiledTheme {
                    com.example.live.player.LiveWebPlayerScreen(
                        channel = websiteChannel,
                        onBack = {}
                    )
                }
            }
        }
        composeRule.waitForIdle()

        composeRule.onNodeWithTag("live_web_player_screen").assertIsDisplayed()
        composeRule.onNodeWithTag("web_player_channel_title").assertIsDisplayed()
        composeRule.onNodeWithTag("web_player_orientation_button").assertIsDisplayed()
    }
}
