package com.example

import android.app.Application
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.longClick
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollToIndex
import androidx.compose.ui.test.performScrollToNode
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.performTouchInput
import androidx.test.core.app.ApplicationProvider
import com.example.beyond.business.BeyondBusinessViewModel
import com.example.beyond.business.ManagedPlaylist
import com.example.beyond.business.ManagedPlaylistChannel
import com.example.beyond.business.PlaylistAdminDetail
import com.example.beyond.business.PlaylistChannelMixer
import com.example.beyond.business.PlaylistChannelsPage
import com.example.beyond.business.PlaylistImportStatus
import com.example.beyond.business.PlaylistJsonMapper
import com.example.beyond.business.PlaylistPlayerType
import com.example.beyond.ui.admin.AdminPlaylistEditorPage
import com.example.live.data.models.LiveChannel
import com.example.live.data.parsers.PlaylistImportProcessor
import com.example.live.data.parsers.PlaylistSourceInspector
import com.example.live.domain.models.LiveSectionTab
import com.example.live.player.LiveWebPlayerScreen
import com.example.live.ui.LiveViewModel
import com.example.live.ui.screens.LiveHubScreen
import com.example.prefs.AppLanguage
import com.example.prefs.LocalAppStrings
import com.example.prefs.stringsFor
import com.example.ui.profile.ProfileScreen
import com.example.ui.theme.BeyondSpoiledTheme
import org.json.JSONArray
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], qualifiers = "w411dp-h891dp")
class PlaylistManagerTest {

    @get:Rule
    val composeRule = createComposeRule()

    @Test
    fun `playlist import processor supports direct streams official embeds and queues html or js for response inspection`() {
        val rawM3u = """
            #EXTM3U
            #EXTINF:-1 tvg-id="bein1" tvg-name="beIN 1" tvg-logo="https://cdn.example.com/bein1.png" group-title="Sports",beIN SPORTS 1 HD
            https://streams.example.com/live/bein1.m3u8
            #EXTINF:-1 tvg-id="bein1_dup" tvg-logo="https://cdn.example.com/bein1.png" group-title="Sports",beIN SPORTS 1 HD
            https://streams.example.com/live/bein1.m3u8/
            #EXTINF:-1 tvg-id="dash1" group-title="International Sports",Global Sports DASH
            https://streams.example.com/dash/manifest.mpd
            #EXTINF:-1 group-title="Web",Web Player Page
            https://example.com/embed/player.html
            #EXTINF:-1 group-title="Scripts",JS Asset
            https://example.com/assets/player.js
            #EXTINF:-1 group-title="Images",Logo Asset
            https://example.com/assets/banner.png
            #EXTINF:-1 group-title="WebHost",YouTube Page
            https://www.youtube.com/watch?v=12345
        """.trimIndent()

        val preview = PlaylistImportProcessor.processText(rawM3u, fileName = "beyond_sports.m3u")

        assertEquals(7, preview.totalEntriesFound)
        // Two direct streams (.m3u8, .mpd) + 1 official embed (youtube.com)
        assertEquals(3, preview.parsedChannels.size)
        assertEquals(1, preview.duplicateCount)
        // .html and .js go to live HTTP inspection instead of blanket rejection
        assertEquals(2, preview.pendingInspectionEntries.size)
        // Only static image asset is statically rejected
        assertEquals(1, preview.rejectedEntries.size)
        assertEquals(PlaylistImportStatus.UNSUPPORTED_ASSET, preview.rejectedEntries.first().status)

        val first = preview.parsedChannels[0]
        assertEquals("beIN SPORTS 1 HD", first.channelName)
        assertEquals("Sports", first.category)
        assertEquals("HLS", first.streamFormat)
        assertEquals(PlaylistPlayerType.NATIVE, first.resolvedPlayerType)
        assertEquals("https://cdn.example.com/bein1.png", first.logoUrl)
        assertEquals("bein1", first.tvgId)

        val second = preview.parsedChannels[1]
        assertEquals("Global Sports DASH", second.channelName)
        assertEquals("DASH", second.streamFormat)
        assertEquals(PlaylistPlayerType.NATIVE, second.resolvedPlayerType)

        val third = preview.parsedChannels[2]
        assertEquals("YouTube Page", third.channelName)
        assertEquals(PlaylistPlayerType.WEB, third.resolvedPlayerType)
        assertEquals(PlaylistImportStatus.SUPPORTED_WEBPAGE, third.resolvedImportStatus)

        assertTrue(preview.pendingInspectionEntries.any { it.channel.streamUrl.endsWith(".html") })
        assertTrue(preview.pendingInspectionEntries.any { it.channel.streamUrl.endsWith(".js") })
    }

    @Test
    fun `source inspector classifies html direct hls dash web players unsupported pages js assets and errors accurately`() {
        // 1. .html URL that returns an actual #EXTM3U HLS playlist
        val htmlServingHls = PlaylistSourceInspector.classifyHttpPayload(
            url = "https://cdn.example.com/stream.html",
            httpStatus = 200,
            contentTypeHeader = "application/vnd.apple.mpegurl",
            bodyHead = "#EXTM3U\n#EXT-X-VERSION:3\n#EXTINF:6.0,\nseg0.ts".toByteArray()
        )
        assertEquals(PlaylistImportStatus.DIRECT_STREAM, htmlServingHls.status)
        assertEquals(PlaylistPlayerType.NATIVE, htmlServingHls.recommendedPlayerType)
        assertEquals("HLS", htmlServingHls.detectedFormat)

        // 2. HTML page containing an embedded <video> or <iframe> player
        val supportedWebPage = PlaylistSourceInspector.classifyHttpPayload(
            url = "https://sports.example.com/live/ch1.html",
            httpStatus = 200,
            contentTypeHeader = "text/html; charset=utf-8",
            bodyHead = "<!doctype html><html><body><div id='player'><video controls src='stream.m3u8'></video></div></body></html>".toByteArray()
        )
        assertEquals(PlaylistImportStatus.SUPPORTED_WEBPAGE, supportedWebPage.status)
        assertEquals(PlaylistPlayerType.WEB, supportedWebPage.recommendedPlayerType)

        // 3. Plain article HTML page with no video player
        val plainHtml = PlaylistSourceInspector.classifyHttpPayload(
            url = "https://news.example.com/about.html",
            httpStatus = 200,
            contentTypeHeader = "text/html",
            bodyHead = "<!doctype html><html><body><h1>About Us</h1><p>Welcome to our site.</p></body></html>".toByteArray()
        )
        assertEquals(PlaylistImportStatus.UNSUPPORTED_WEBPAGE, plainHtml.status)
        assertNull(plainHtml.recommendedPlayerType)

        // 4. Webpage blocked behind login / password wall
        val loginWall = PlaylistSourceInspector.classifyHttpPayload(
            url = "https://private.example.com/watch.html",
            httpStatus = 200,
            contentTypeHeader = "text/html",
            bodyHead = "<html><body><form><input type=\"password\" name=\"pw\"/></form></body></html>".toByteArray()
        )
        assertEquals(PlaylistImportStatus.UNSUPPORTED_WEBPAGE, loginWall.status)

        // 5. JavaScript resource
        val jsAsset = PlaylistSourceInspector.classifyHttpPayload(
            url = "https://cdn.example.com/player.js",
            httpStatus = 200,
            contentTypeHeader = "application/javascript",
            bodyHead = "function initPlayer() { console.log('hi'); }".toByteArray()
        )
        assertEquals(PlaylistImportStatus.UNSUPPORTED_JS, jsAsset.status)

        // 6. Image asset
        val pngAsset = PlaylistSourceInspector.classifyHttpPayload(
            url = "https://cdn.example.com/logo.png",
            httpStatus = 200,
            contentTypeHeader = "image/png",
            bodyHead = byteArrayOf(0x89.toByte(), 0x50, 0x4E, 0x47)
        )
        assertEquals(PlaylistImportStatus.UNSUPPORTED_ASSET, pngAsset.status)

        // 7. Expired or unavailable HTTP status
        val notFound = PlaylistSourceInspector.classifyHttpPayload(
            url = "https://cdn.example.com/expired.m3u8",
            httpStatus = 404,
            contentTypeHeader = "text/plain",
            bodyHead = "Not Found".toByteArray()
        )
        assertEquals(PlaylistImportStatus.UNAVAILABLE, notFound.status)

        // 8. Private IP / localhost SSRF protection
        assertTrue(PlaylistSourceInspector.isPrivateOrLoopbackHost("127.0.0.1"))
        assertTrue(PlaylistSourceInspector.isPrivateOrLoopbackHost("192.168.1.50"))
        assertFalse(PlaylistSourceInspector.isPrivateOrLoopbackHost("streams.example.com"))
    }

    @Test
    fun `playlist channel relay resolution and playerType conversion to LiveChannel work cleanly`() {
        val chDirect = ManagedPlaylistChannel(
            id = "ch-1",
            playlistId = "pl-1",
            channelName = "Beyond Sports 1",
            streamUrl = "https://cdn.example.com/live/bs1.m3u8",
            category = "Sports",
            streamFormat = "HLS",
            playerType = PlaylistPlayerType.NATIVE.code
        )
        assertEquals(
            "https://cdn.example.com/live/bs1.m3u8",
            chDirect.resolveEffectivePlaybackUrl("")
        )
        assertEquals(
            "https://relay.example.com/stream?url=https%3A%2F%2Fcdn.example.com%2Flive%2Fbs1.m3u8",
            chDirect.resolveEffectivePlaybackUrl("https://relay.example.com/stream?url={url}")
        )

        val liveNative = chDirect.toLiveChannel(
            playlistName = "Beyond Sports",
            playlistLogoUrl = "https://cdn.example.com/playlist_logo.png",
            playlistRelayBaseUrl = ""
        )
        assertEquals("Beyond Sports 1", liveNative.name)
        assertEquals("https://cdn.example.com/playlist_logo.png", liveNative.logoUrl)
        assertEquals("NATIVE", liveNative.playerType)
        assertTrue(liveNative.isPlayableInApp)
        assertTrue(liveNative.isSports)

        val chWeb = ManagedPlaylistChannel(
            id = "ch-web",
            playlistId = "pl-1",
            channelName = "Web Broadcast HD",
            streamUrl = "https://player.example.com/live/web.html",
            category = "Sports",
            streamFormat = "WEB",
            playerType = PlaylistPlayerType.WEB.code,
            importStatus = PlaylistImportStatus.SUPPORTED_WEBPAGE.name
        )
        val liveWeb = chWeb.toLiveChannel(playlistName = "Beyond Sports")
        assertEquals("WEB", liveWeb.playerType)
        assertEquals("WEB", liveWeb.streamFormat)
    }

    @Test
    fun `playlist json mapper round trips playerType and importStatus accurately`() {
        val playlist = ManagedPlaylist(
            id = "pl-101",
            name = "Beyond Entertainment",
            description = "Curated family & cinema channels",
            logoUrl = "https://cdn.example.com/ent.png",
            category = "Entertainment",
            isActive = true,
            isPublished = true,
            channelCount = 24
        )
        val channel = ManagedPlaylistChannel(
            id = "ch-201",
            playlistId = "pl-101",
            channelName = "Web Stage Live",
            streamUrl = "https://cdn.example.com/stage.html",
            category = "Movies",
            streamFormat = "WEB",
            playerType = PlaylistPlayerType.WEB.code,
            importStatus = PlaylistImportStatus.SUPPORTED_WEBPAGE.name,
            statusReason = "Supported webpage player detected",
            channelOrder = 0
        )
        val page = PlaylistChannelsPage(
            playlist = playlist,
            channels = listOf(channel),
            categories = listOf("Movies", "Drama"),
            totalCount = 24,
            hasMore = true
        )

        val serialized = PlaylistJsonMapper.serializePlaylistChannelsPage(page)
        val parsed = PlaylistJsonMapper.parsePlaylistChannelsPage(serialized)

        assertEquals("pl-101", parsed.playlist?.id)
        assertEquals("Beyond Entertainment", parsed.playlist?.name)
        assertEquals(1, parsed.channels.size)
        assertEquals("Web Stage Live", parsed.channels.first().channelName)
        assertEquals("WEB", parsed.channels.first().playerType)
        assertEquals(PlaylistImportStatus.SUPPORTED_WEBPAGE, parsed.channels.first().resolvedImportStatus)
        assertEquals(listOf("Movies", "Drama"), parsed.categories)
        assertEquals(24, parsed.totalCount)
        assertTrue(parsed.hasMore)

        val savePayload = PlaylistJsonMapper.serializeSavePlaylistPayload(
            id = null,
            name = "International News",
            description = "Live global news",
            logoUrl = "",
            category = "News",
            isActive = true,
            isPublished = false,
            sourceFileUrl = "playlist-files/sources/news.m3u",
            relayBaseUrl = "",
            channels = listOf(channel)
        )
        assertEquals("International News", savePayload.getString("name"))
        assertFalse(savePayload.getBoolean("isPublished"))
        val savedChannels: JSONArray = savePayload.getJSONArray("channels")
        assertEquals(1, savedChannels.length())
        assertEquals("WEB", savedChannels.getJSONObject(0).getString("playerType"))
        assertEquals("SUPPORTED_WEBPAGE", savedChannels.getJSONObject(0).getString("importStatus"))
    }

    @Test
    fun `live web player screen renders controls and rejects invalid urls safely`() {
        val validWebChannel = LiveChannel(
            id = "pl_1_web",
            providerId = "playlist_1",
            name = "Alwan Sports Web",
            streamUrl = "https://streams.example.com/embed/live1.html",
            category = "Sports",
            streamFormat = "WEB",
            sourceRepo = "Playlist: Beyond Sports",
            playbackStatus = "WORKING",
            isArabic = false,
            playerType = "WEB"
        )

        composeRule.setContent {
            BeyondSpoiledTheme {
                LiveWebPlayerScreen(
                    channel = validWebChannel,
                    isPreviewMode = true,
                    onBack = {}
                )
            }
        }

        composeRule.onNodeWithTag("live_web_player_screen").assertIsDisplayed()
        composeRule.onNodeWithTag("web_player_back_button").assertIsDisplayed()
        composeRule.onNodeWithTag("web_player_reload_button").assertIsDisplayed()
        composeRule.onNodeWithTag("web_player_orientation_button").assertIsDisplayed()
        composeRule.onNodeWithTag("web_player_badge").assertIsDisplayed()
        composeRule.onNodeWithTag("web_player_channel_title").assertIsDisplayed()
    }

    @Test
    fun `live web player screen displays error panel for blocked local urls`() {
        val localBlockedChannel = LiveChannel(
            id = "pl_1_bad",
            providerId = "playlist_1",
            name = "Blocked Local",
            streamUrl = "http://127.0.0.1:8080/stream.html",
            category = "Test",
            streamFormat = "WEB",
            sourceRepo = "Playlist: Test",
            playbackStatus = "WORKING",
            isArabic = false,
            playerType = "WEB"
        )

        composeRule.setContent {
            BeyondSpoiledTheme {
                LiveWebPlayerScreen(
                    channel = localBlockedChannel,
                    onBack = {}
                )
            }
        }

        composeRule.onNodeWithTag("web_player_error_panel").assertIsDisplayed()
        composeRule.onNodeWithText("Web Player Error").assertIsDisplayed()
    }

    @Test
    fun `admin playlist editor supports toggling player type and launching web test playback`() {
        val app = ApplicationProvider.getApplicationContext<Application>()
        val vm = BeyondBusinessViewModel(app)
        val detail = PlaylistAdminDetail(
            playlist = ManagedPlaylist(
                id = "pl-edit-1",
                name = "Beyond Sports",
                description = "Top sports package",
                category = "Sports",
                isActive = true,
                isPublished = false,
                channelCount = 2
            ),
            channels = listOf(
                ManagedPlaylistChannel(
                    id = "c1",
                    playlistId = "pl-edit-1",
                    channelName = "Beyond Sports 1",
                    streamUrl = "https://streams.example.com/bs1.m3u8",
                    category = "Football",
                    playerType = PlaylistPlayerType.NATIVE.code,
                    importStatus = PlaylistImportStatus.DIRECT_STREAM.name,
                    channelOrder = 0
                ),
                ManagedPlaylistChannel(
                    id = "c2",
                    playlistId = "pl-edit-1",
                    channelName = "Beyond News Web",
                    streamUrl = "https://streams.example.com/news.html",
                    category = "News",
                    playerType = PlaylistPlayerType.WEB.code,
                    importStatus = PlaylistImportStatus.SUPPORTED_WEBPAGE.name,
                    channelOrder = 1
                )
            )
        )

        composeRule.setContent {
            BeyondSpoiledTheme {
                CompositionLocalProvider(LocalAppStrings provides stringsFor(AppLanguage.EN)) {
                    AdminPlaylistEditorPage(
                        businessViewModel = vm,
                        initialDetail = detail,
                        onClose = {}
                    )
                }
            }
        }

        composeRule.onNodeWithTag("admin_playlist_editor_page").assertIsDisplayed()
        composeRule.onNodeWithTag("playlist_upload_m3u_button").assertIsDisplayed()
        composeRule.onNodeWithTag("playlist_save_draft_button").assertIsDisplayed()
        composeRule.onNodeWithTag("playlist_publish_button").assertIsDisplayed()

        composeRule.onNodeWithTag("playlist_editor_lazy_list")
            .performScrollToNode(hasTestTag("playlist_preview_channel_0"))
        composeRule.onNodeWithText("#1 Beyond Sports 1").assertIsDisplayed()
        composeRule.onNodeWithTag("playlist_channel_player_toggle_0").assertIsDisplayed()
        composeRule.onNodeWithTag("playlist_channel_test_button_0").assertIsDisplayed()

        // Toggle channel 0 from Native Player to Web Player and launch Test preview
        composeRule.onNodeWithTag("playlist_channel_player_toggle_0").performClick()
        composeRule.onNodeWithTag("playlist_channel_test_button_0").performClick()

        composeRule.onNodeWithTag("live_web_player_screen").assertIsDisplayed()
        composeRule.onNodeWithTag("web_player_back_button").performClick()
        composeRule.onNodeWithTag("admin_playlist_editor_page").assertIsDisplayed()

        // Filter search still works cleanly
        composeRule.onNodeWithTag("playlist_editor_lazy_list")
            .performScrollToNode(hasTestTag("playlist_channel_preview_search"))
        composeRule.onNodeWithTag("playlist_channel_preview_search").performTextInput("News")
        composeRule.onNodeWithTag("playlist_editor_lazy_list")
            .performScrollToNode(hasTestTag("playlist_preview_channel_1"))
        composeRule.onNodeWithText("#2 Beyond News Web").assertIsDisplayed()
    }

    @Test
    fun `live hub renders branded published playlists and opens playlist detail`() {
        val app = ApplicationProvider.getApplicationContext<Application>()
        val liveVm = LiveViewModel(app)
        val playlists = listOf(
            ManagedPlaylist(
                id = "pub-sports",
                name = "Beyond Sports",
                description = "Live football & sports",
                category = "Sports",
                isActive = true,
                isPublished = true,
                channelCount = 18
            ),
            ManagedPlaylist(
                id = "pub-news",
                name = "International News",
                description = "World news networks",
                category = "News",
                isActive = true,
                isPublished = true,
                channelCount = 12
            )
        )
        liveVm.applyPublicPlaylists(playlists)
        liveVm.selectTab(LiveSectionTab.ALL_CHANNELS)

        composeRule.setContent {
            BeyondSpoiledTheme {
                CompositionLocalProvider(LocalAppStrings provides stringsFor(AppLanguage.EN)) {
                    LiveHubScreen(viewModel = liveVm)
                }
            }
        }

        composeRule.onNodeWithTag("live_playlists_section_title").assertIsDisplayed()
        composeRule.onNodeWithTag("live_playlist_card_pub-sports").assertIsDisplayed()
        composeRule.onNodeWithTag("live_playlist_card_pub-news").assertIsDisplayed()

        composeRule.onNodeWithTag("live_playlist_card_pub-sports").performClick()
        composeRule.onNodeWithTag("live_opened_playlist_header").assertIsDisplayed()
        composeRule.onNodeWithTag("live_opened_playlist_search").assertIsDisplayed()
    }

    @Test
    fun `playlist channel mixer combines video and audio channels into one and preserves audioStreamUrl in json and LiveChannel`() {
        val rawM3u = """
            #EXTM3U
            #EXTINF:-1 group-title="Sports",beIN Video Feed
            https://cdn.example.com/live/video.m3u8
            #EXTINF:-1 group-title="Sports",beIN Arabic Commentary Audio
            https://cdn.example.com/live/audio_ar.aac
        """.trimIndent()
        val preview = PlaylistImportProcessor.processText(rawM3u)
        assertEquals(2, preview.parsedChannels.size)
        assertEquals("AUDIO", preview.parsedChannels[1].streamFormat)

        val (videoCh, audioCh) = PlaylistChannelMixer.assignVideoAndAudio(
            preview.parsedChannels[1],
            preview.parsedChannels[0]
        )
        assertEquals("beIN Video Feed", videoCh.channelName)
        assertEquals("beIN Arabic Commentary Audio", audioCh.channelName)

        val mixed = PlaylistChannelMixer.mixChannelsIntoList(
            channels = preview.parsedChannels,
            videoChannelId = videoCh.id,
            audioChannelId = audioCh.id,
            mergedName = "beIN Sports 1 (Mixed)"
        )
        assertEquals(1, mixed.size)
        val combined = mixed.first()
        assertEquals("beIN Sports 1 (Mixed)", combined.channelName)
        assertEquals("https://cdn.example.com/live/video.m3u8", combined.streamUrl)
        assertEquals("https://cdn.example.com/live/audio_ar.aac", combined.audioStreamUrl)
        assertTrue(combined.isMixedAudioVideo)

        val liveCh = combined.toLiveChannel("Sports")
        assertEquals("https://cdn.example.com/live/audio_ar.aac", liveCh.audioStreamUrl)

        val page = PlaylistChannelsPage(channels = listOf(combined))
        val roundTripped = PlaylistJsonMapper.parsePlaylistChannelsPage(
            PlaylistJsonMapper.serializePlaylistChannelsPage(page)
        )
        assertEquals("https://cdn.example.com/live/audio_ar.aac", roundTripped.channels.first().audioStreamUrl)
    }

    @Test
    fun `admin playlist editor long press video and audio channels mixes them into one when editing published playlist`() {
        val app = ApplicationProvider.getApplicationContext<Application>()
        val vm = BeyondBusinessViewModel(app)
        val detail = PlaylistAdminDetail(
            playlist = ManagedPlaylist(
                id = "pl-mix-edit",
                name = "Published Match Feed",
                category = "Sports",
                isActive = true,
                isPublished = true,
                channelCount = 2
            ),
            channels = listOf(
                ManagedPlaylistChannel(
                    id = "v1",
                    playlistId = "pl-mix-edit",
                    channelName = "Stadium Camera Video",
                    streamUrl = "https://streams.example.com/cam/video.m3u8",
                    category = "Sports",
                    streamFormat = "HLS",
                    channelOrder = 0
                ),
                ManagedPlaylistChannel(
                    id = "a1",
                    playlistId = "pl-mix-edit",
                    channelName = "English Audio Track",
                    streamUrl = "https://streams.example.com/cam/audio.aac",
                    category = "Sports",
                    streamFormat = "AUDIO",
                    channelOrder = 1
                )
            )
        )

        composeRule.setContent {
            BeyondSpoiledTheme {
                CompositionLocalProvider(LocalAppStrings provides stringsFor(AppLanguage.EN)) {
                    AdminPlaylistEditorPage(
                        businessViewModel = vm,
                        initialDetail = detail,
                        onClose = {}
                    )
                }
            }
        }

        // Published existing playlist shows Update Published button cleanly
        composeRule.onNodeWithText("Update Published").assertIsDisplayed()

        // Long-press Video channel, then long-press Audio channel
        composeRule.onNodeWithTag("playlist_editor_lazy_list")
            .performScrollToNode(hasTestTag("playlist_preview_channel_0"))
        composeRule.onNodeWithTag("playlist_preview_channel_0")
            .performTouchInput { longClick() }
        composeRule.onNodeWithTag("playlist_mix_action_bar").assertIsDisplayed()

        composeRule.onNodeWithTag("playlist_editor_lazy_list")
            .performScrollToNode(hasTestTag("playlist_preview_channel_1"))
        composeRule.onNodeWithTag("playlist_preview_channel_1")
            .performTouchInput { longClick() }

        composeRule.onNodeWithTag("playlist_mix_swap_button").assertIsDisplayed()
        composeRule.onNodeWithTag("playlist_mix_confirm_button").assertIsDisplayed()
        composeRule.onNodeWithTag("playlist_mix_confirm_button").performClick()

        composeRule.onNodeWithTag("playlist_editor_lazy_list")
            .performScrollToIndex(4)
        composeRule.onNodeWithTag("playlist_channel_mixed_badge_0", useUnmergedTree = true).assertIsDisplayed()
        composeRule.onNodeWithText("Video + Audio Mixed", useUnmergedTree = true).assertIsDisplayed()
    }

    @Test
    fun `admin playlist editor can add multiple existing Live TV channels into an existing playlist`() {
        val sampleLive = listOf(
            LiveChannel(
                id = "live-1",
                providerId = "iptv-org",
                name = "Alwan Sport 1",
                streamUrl = "https://alwanlive.stream/?live=1&server=1",
                category = "Sports",
                streamFormat = "WEB",
                sourceRepo = "Alwan Sports",
                playbackStatus = "WORKING",
                playerType = "WEB"
            ),
            LiveChannel(
                id = "live-2",
                providerId = "iptv-org",
                name = "SSC 1 HD",
                logoUrl = "https://cdn.example.com/ssc1.png",
                streamUrl = "https://streams.example.com/ssc1/index.m3u8",
                audioStreamUrl = "https://streams.example.com/ssc1/ar.aac",
                category = "Arabic Sports",
                streamFormat = "HLS",
                sourceRepo = "Arabic Sports",
                playbackStatus = "WORKING",
                playerType = "NATIVE"
            ),
            LiveChannel(
                id = "live-3",
                providerId = "iptv-org",
                name = "Al Jazeera Live",
                streamUrl = "https://streams.example.com/aljazeera.m3u8",
                category = "News",
                streamFormat = "HLS",
                sourceRepo = "Public TV Directory",
                playbackStatus = "WORKING",
                playerType = "NATIVE"
            )
        )

        val converted = ManagedPlaylistChannel.fromLiveChannel(
            channel = sampleLive[1],
            playlistId = "pl-existing",
            channelOrder = 5
        )
        assertEquals("SSC 1 HD", converted.channelName)
        assertEquals("https://streams.example.com/ssc1/ar.aac", converted.audioStreamUrl)
        assertEquals("NATIVE", converted.playerType)

        val convertedWeb = ManagedPlaylistChannel.fromLiveChannel(
            channel = sampleLive[0],
            playlistId = "pl-existing",
            channelOrder = 6
        )
        assertEquals("WEB", convertedWeb.playerType)
        assertEquals(PlaylistImportStatus.SUPPORTED_WEBPAGE, convertedWeb.resolvedImportStatus)

        val app = ApplicationProvider.getApplicationContext<Application>()
        val vm = BeyondBusinessViewModel(app)
        val detail = PlaylistAdminDetail(
            playlist = ManagedPlaylist(
                id = "pl-existing",
                name = "Matchday Mix",
                category = "Sports",
                isActive = true,
                isPublished = true,
                channelCount = 1
            ),
            channels = listOf(
                ManagedPlaylistChannel(
                    id = "orig-1",
                    playlistId = "pl-existing",
                    channelName = "beIN Sports 1",
                    streamUrl = "https://streams.example.com/bein1.m3u8",
                    category = "Sports",
                    streamFormat = "HLS",
                    channelOrder = 0
                )
            )
        )

        composeRule.setContent {
            BeyondSpoiledTheme {
                CompositionLocalProvider(LocalAppStrings provides stringsFor(AppLanguage.EN)) {
                    AdminPlaylistEditorPage(
                        businessViewModel = vm,
                        initialDetail = detail,
                        initialLiveChannels = sampleLive,
                        onClose = {}
                    )
                }
            }
        }

        composeRule.onNodeWithTag("playlist_editor_lazy_list")
            .performScrollToNode(hasTestTag("playlist_add_from_live_button"))
        composeRule.onNodeWithTag("playlist_add_from_live_button").performClick()

        composeRule.onNodeWithTag("live_channel_picker_dialog").assertIsDisplayed()
        composeRule.onNodeWithTag("live_picker_channel_live-1").performClick()
        composeRule.onNodeWithTag("live_picker_channel_live-2").performClick()
        composeRule.onNodeWithText("Selected: 2 channel(s)").assertIsDisplayed()
        composeRule.onNodeWithTag("live_picker_confirm_button").performClick()

        composeRule.onNodeWithText("Channel Preview (3 shown / 3 total)").assertIsDisplayed()
        composeRule.onNodeWithTag("playlist_editor_lazy_list")
            .performScrollToNode(hasTestTag("playlist_preview_channel_2"))
        composeRule.onNodeWithTag("playlist_preview_channel_2").assertIsDisplayed()
    }

    @Test
    fun `profile screen displays Apple sign in button alongside Google and triggers callback`() {
        var appleClicked = false
        composeRule.setContent {
            BeyondSpoiledTheme {
                CompositionLocalProvider(LocalAppStrings provides stringsFor(AppLanguage.EN)) {
                    ProfileScreen(
                        currentUser = null,
                        onBack = {},
                        onAppleSignInClick = { appleClicked = true }
                    )
                }
            }
        }

        composeRule.onNodeWithTag("sign_in_with_google_button").assertIsDisplayed()
        composeRule.onNodeWithTag("sign_in_with_apple_button").assertIsDisplayed()
        composeRule.onNodeWithText("Sign in with Apple").assertIsDisplayed()
        composeRule.onNodeWithTag("sign_in_with_apple_button").performClick()
        assertTrue(appleClicked)
    }
}
