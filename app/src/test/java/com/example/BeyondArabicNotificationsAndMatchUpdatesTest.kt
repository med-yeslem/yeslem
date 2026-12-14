package com.example

import android.Manifest
import android.app.Application
import android.app.Notification
import android.app.NotificationManager
import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.example.beyond.business.BeyondBusinessRepository
import com.example.beyond.business.NotificationHistoryEntry
import com.example.beyond.business.NotificationPreferences
import com.example.beyond.business.SupabaseBusinessClient
import com.example.beyond.business.UserFollowEntry
import com.example.beyond.notifications.BeyondFirebaseMessagingService
import com.example.beyond.notifications.BeyondNotificationSyncWorker
import com.example.beyond.notifications.BeyondRemoteNotificationDispatcher
import com.example.data.download.DownloadForegroundService
import com.example.live.data.database.CachedFixtureEntity
import com.example.live.data.database.CachedFootballPayloadEntity
import com.example.live.data.database.LiveDatabase
import com.example.live.data.models.CompetitionCategory
import com.example.live.data.models.MatchStatus
import com.example.prefs.AppLanguage
import com.example.prefs.UserPreferencesStore
import com.example.reminders.ReleaseReminderManager
import kotlinx.coroutines.runBlocking
import org.json.JSONArray
import org.json.JSONObject
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows
import org.robolectric.annotation.Config
import java.text.SimpleDateFormat
import java.time.Instant
import java.util.Calendar
import java.util.Date
import java.util.Locale
import java.util.concurrent.TimeUnit

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class BeyondArabicNotificationsAndMatchUpdatesTest {

    private lateinit var context: Context
    private lateinit var nm: NotificationManager

    @Before
    fun setUp() {
        context = ApplicationProvider.getApplicationContext()
        Shadows.shadowOf(context.applicationContext as Application)
            .grantPermissions(Manifest.permission.POST_NOTIFICATIONS)
        nm = context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        nm.cancelAll()
        clearNotificationPrefs()
        UserPreferencesStore(context).setAppLanguage(AppLanguage.EN)
    }

    @After
    fun tearDown() {
        nm.cancelAll()
        clearNotificationPrefs()
        UserPreferencesStore(context).setAppLanguage(AppLanguage.EN)
        BeyondFirebaseMessagingService.refreshAllLocalizedChannels(context)
    }

    private fun clearNotificationPrefs() {
        listOf(
            "beyond_notification_dispatch_state",
            "beyond_remote_notif_dispatcher",
            "beyond_business_snapshot"
        ).forEach { name ->
            context.getSharedPreferences(name, Context.MODE_PRIVATE).edit().clear().commit()
        }
    }

    private fun containsArabic(text: CharSequence?): Boolean {
        if (text == null) return false
        return text.any { ch -> ch in '\u0600'..'\u06FF' || ch in '\u0750'..'\u077F' }
    }

    @Test
    fun `match update notification preferences are enabled by default in model and parser`() {
        val modelDefaults = NotificationPreferences()
        assertTrue(modelDefaults.pushEnabled)
        assertTrue(modelDefaults.matchReminders)
        assertTrue(modelDefaults.morningSchedule)
        assertTrue(modelDefaults.lineupAlerts)
        assertTrue(modelDefaults.highlightsAlerts)
        assertTrue(modelDefaults.liveGoalsCards)
        assertTrue(modelDefaults.liveHalftimeFulltime)

        val parsedDefaults = SupabaseBusinessClient.parseNotificationPreferences(JSONObject("{}"))
        assertTrue(parsedDefaults.liveGoalsCards)
        assertTrue(parsedDefaults.liveHalftimeFulltime)
    }

    @Test
    fun `switching language to Arabic translates all 6 Android notification channels and resets cleanly`() {
        val prefsStore = UserPreferencesStore(context)
        prefsStore.setAppLanguage(AppLanguage.AR)
        BeyondFirebaseMessagingService.refreshAllLocalizedChannels(context)

        val channelIds = listOf(
            "beyond_general_alerts",
            "beyond_football_alerts",
            "beyond_media_alerts",
            ReleaseReminderManager.CHANNEL_ID,
            DownloadForegroundService.CHANNEL_ID,
            "beyond_media_playback"
        )
        channelIds.forEach { id ->
            val ch = nm.getNotificationChannel(id)
            assertNotNull("Missing notification channel $id", ch)
            assertTrue("Channel name for $id should be Arabic: ${ch?.name}", containsArabic(ch?.name))
            assertTrue("Channel description for $id should be Arabic: ${ch?.description}", containsArabic(ch?.description))
        }

        prefsStore.setAppLanguage(AppLanguage.EN)
        BeyondFirebaseMessagingService.refreshAllLocalizedChannels(context)
        channelIds.forEach { id ->
            val ch = nm.getNotificationChannel(id)
            assertNotNull(ch)
            assertFalse("Channel name for $id should reset to English: ${ch?.name}", containsArabic(ch?.name))
        }
    }

    @Test
    fun `match updates worker emits Arabic notifications for morning digest, kickoff, lineups, live start, goals, half time, full time and postponed`() = runBlocking {
        UserPreferencesStore(context).setAppLanguage(AppLanguage.AR)
        BeyondBusinessRepository.persistNotificationSnapshot(
            prefs = context.getSharedPreferences("beyond_business_snapshot", Context.MODE_PRIVATE),
            notifPrefs = NotificationPreferences(
                pushEnabled = true,
                matchReminders = true,
                morningSchedule = true,
                morningHourLocal = 9,
                lineupAlerts = true,
                highlightsAlerts = true,
                liveGoalsCards = true,
                liveHalftimeFulltime = true,
                dailyCap = 20
            ),
            follows = listOf(
                UserFollowEntry(
                    id = "follow_madrid",
                    followType = "TEAM",
                    entityId = "real_madrid",
                    entityName = "Real Madrid"
                )
            )
        )

        val db = Room.inMemoryDatabaseBuilder(context, LiveDatabase::class.java)
            .allowMainThreadQueries()
            .build()
        val shadowNm = Shadows.shadowOf(nm)

        try {
            val morningCal = Calendar.getInstance().apply {
                set(Calendar.HOUR_OF_DAY, 9)
                set(Calendar.MINUTE, 15)
                set(Calendar.SECOND, 0)
            }
            val morningMs = morningCal.timeInMillis
            val morningSec = morningMs / 1000L
            val todayKey = SimpleDateFormat("yyyy-MM-dd", Locale.US).format(Date(morningMs))

            val upcomingKickoffSec = morningSec + 25L * 60L
            val postponedMatch = CachedFixtureEntity(
                id = "espn_esp.1_pst1",
                dateKey = todayKey,
                competitionId = 140,
                competitionName = "LaLiga",
                competitionLogoUrl = null,
                competitionCountry = "Spain",
                competitionCategory = CompetitionCategory.LA_LIGA.name,
                homeTeamId = 541,
                homeTeamName = "Real Madrid",
                homeTeamLogoUrl = null,
                awayTeamId = 543,
                awayTeamName = "Real Betis",
                awayTeamLogoUrl = null,
                kickoffEpochSeconds = upcomingKickoffSec + 7200L,
                status = MatchStatus.POSTPONED.name,
                statusShort = "PST",
                elapsedMinutes = null,
                homeScore = null,
                awayScore = null,
                venueName = "Santiago Bernabeu",
                fetchedAtMs = morningMs,
                leagueSlug = "esp.1"
            )
            val upcomingMatch = CachedFixtureEntity(
                id = "espn_esp.1_9001",
                dateKey = todayKey,
                competitionId = 140,
                competitionName = "LaLiga",
                competitionLogoUrl = null,
                competitionCountry = "Spain",
                competitionCategory = CompetitionCategory.LA_LIGA.name,
                homeTeamId = 541,
                homeTeamName = "Real Madrid",
                homeTeamLogoUrl = null,
                awayTeamId = 529,
                awayTeamName = "Barcelona",
                awayTeamLogoUrl = null,
                kickoffEpochSeconds = upcomingKickoffSec,
                status = MatchStatus.UPCOMING.name,
                statusShort = "NS",
                elapsedMinutes = null,
                homeScore = null,
                awayScore = null,
                venueName = "Santiago Bernabeu",
                fetchedAtMs = morningMs,
                leagueSlug = "esp.1"
            )

            // Seed confirmed 11-player lineup in Room summary payload
            val rosterJson = JSONObject().apply {
                put(
                    "rosters",
                    JSONArray().put(
                        JSONObject().put(
                            "roster",
                            JSONArray().apply {
                                repeat(11) { idx -> put(JSONObject().put("displayName", "Player $idx")) }
                            }
                        )
                    )
                )
            }
            db.footballCacheDao().upsertPayload(
                CachedFootballPayloadEntity(
                    cacheKey = "summary_esp.1_9001",
                    payloadType = "SUMMARY",
                    jsonPayload = rosterJson.toString(),
                    lastSyncedAt = null,
                    fetchedAtMs = morningMs,
                    expiresAtMs = morningMs + 3_600_000L
                )
            )
            db.fixtureDao().upsertFixtures(listOf(upcomingMatch, postponedMatch))

            val firstCount = BeyondNotificationSyncWorker.evaluateAndDispatch(
                context = context,
                nowMs = morningMs,
                database = db,
                refreshFromNetwork = false
            )
            // Morning schedule + Kickoff reminder + Lineups confirmed + Postponed = 4
            assertEquals(4, firstCount)

            // Kickoff starts (LIVE 0-0)
            val liveZeroZero = upcomingMatch.copy(
                status = MatchStatus.LIVE.name,
                statusShort = "1'",
                elapsedMinutes = 1,
                homeScore = 0,
                awayScore = 0
            )
            db.fixtureDao().upsertFixtures(listOf(liveZeroZero))
            val liveStartCount = BeyondNotificationSyncWorker.evaluateAndDispatch(
                context = context,
                nowMs = morningMs + 26L * 60_000L,
                database = db,
                refreshFromNetwork = false
            )
            assertEquals(1, liveStartCount)

            // Goal scored -> 1-0
            val liveGoal = liveZeroZero.copy(
                statusShort = "34'",
                elapsedMinutes = 34,
                homeScore = 1,
                awayScore = 0
            )
            db.fixtureDao().upsertFixtures(listOf(liveGoal))
            val goalCount = BeyondNotificationSyncWorker.evaluateAndDispatch(
                context = context,
                nowMs = morningMs + 60L * 60_000L,
                database = db,
                refreshFromNetwork = false
            )
            assertEquals(1, goalCount)

            // Half Time -> HT
            val halfTime = liveGoal.copy(
                statusShort = "HT",
                elapsedMinutes = 45
            )
            db.fixtureDao().upsertFixtures(listOf(halfTime))
            val htCount = BeyondNotificationSyncWorker.evaluateAndDispatch(
                context = context,
                nowMs = morningMs + 75L * 60_000L,
                database = db,
                refreshFromNetwork = false
            )
            assertEquals(1, htCount)

            // Full Time -> FINISHED 2-1
            val fullTime = halfTime.copy(
                status = MatchStatus.FINISHED.name,
                statusShort = "FT",
                elapsedMinutes = 90,
                homeScore = 2,
                awayScore = 1
            )
            db.fixtureDao().upsertFixtures(listOf(fullTime))
            val ftCount = BeyondNotificationSyncWorker.evaluateAndDispatch(
                context = context,
                nowMs = morningMs + 135L * 60_000L,
                database = db,
                refreshFromNetwork = false
            )
            assertEquals(1, ftCount)

            val allPosted = shadowNm.allNotifications
            assertEquals(8, allPosted.size)
            val titlesAndBodies = allPosted.map { notif ->
                val title = notif.extras.getCharSequence(Notification.EXTRA_TITLE)?.toString().orEmpty()
                val text = notif.extras.getCharSequence(Notification.EXTRA_TEXT)?.toString().orEmpty()
                title to text
            }
            titlesAndBodies.forEach { (title, text) ->
                assertTrue("Notification title missing Arabic: $title", containsArabic(title))
                assertTrue("Notification body missing Arabic: $text", containsArabic(text))
            }
            assertTrue(titlesAndBodies.any { it.first.contains("جدول مباريات اليوم") })
            assertTrue(titlesAndBodies.any { it.first.contains("التشكيلة الرسمية") })
            assertTrue(titlesAndBodies.any { it.second.contains("تبدأ المباراة بعد") })
            assertTrue(titlesAndBodies.any { it.first.contains("مباشر") })
            assertTrue(titlesAndBodies.any { it.first.contains("تحديث النتيجة") && it.first.contains("1 - 0") })
            assertTrue(titlesAndBodies.any { it.first.contains("نهاية الشوط الأول") })
            assertTrue(titlesAndBodies.any { it.first.contains("نهاية المباراة") && it.first.contains("2 - 1") })
            assertTrue(titlesAndBodies.any { it.first.contains("تم تأجيل المباراة") })
        } finally {
            db.close()
        }
    }

    @Test
    fun `Arabic mode localizes remote catchup pushes, release reminders, and downloads notifications`() {
        UserPreferencesStore(context).setAppLanguage(AppLanguage.AR)
        val shadowNm = Shadows.shadowOf(nm)

        val nowMs = System.currentTimeMillis()
        val recentIso = Instant.ofEpochMilli(nowMs - TimeUnit.MINUTES.toMillis(2)).toString()
        val entries = listOf(
            NotificationHistoryEntry(
                id = "ar_rem_1",
                categoryKey = "match_reminders",
                title = "Kickoff in 30 min: Arsenal vs Chelsea",
                body = "Premier League · Starting soon. Tap to open match centre & live streams.",
                deepLinkType = "MATCH",
                deepLinkId = "match_ars_che",
                status = "IN_APP_QUEUED",
                sentAt = recentIso
            ),
            NotificationHistoryEntry(
                id = "ar_ep_1",
                categoryKey = "new_tv_shows",
                title = "New Episode: Severance",
                body = "S02E05 is now available to stream on Beyond.",
                deepLinkType = "TV_SHOW",
                deepLinkId = "tv_sev",
                status = "IN_APP_QUEUED",
                sentAt = recentIso
            )
        )
        val dispatched = BeyondRemoteNotificationDispatcher.dispatchUnseenRemoteNotifications(
            context = context,
            entries = entries,
            nowMs = nowMs
        )
        assertEquals(2, dispatched)

        ReleaseReminderManager.dispatchNotificationAndConsume(
            context = context,
            mediaId = "movie_123",
            title = "Dune: Part Two",
            message = "",
            mediaType = "MOVIE"
        )

        val progressNotif = DownloadForegroundService.buildProgressNotification(
            context = context,
            title = com.example.beyond.notifications.BeyondNotificationLocalizer.downloadProgressTitle(
                activeCount = 1,
                primaryTitle = "Dune: Part Two",
                language = AppLanguage.AR
            ),
            subtitle = "Downloading in background...",
            percent = 45,
            indeterminate = false
        )
        assertTrue(containsArabic(progressNotif.extras.getCharSequence(Notification.EXTRA_TITLE)))
        assertTrue(containsArabic(progressNotif.extras.getCharSequence(Notification.EXTRA_TEXT)))
        assertTrue(containsArabic(progressNotif.actions?.firstOrNull()?.title))

        DownloadForegroundService.postCompletedNotification(context, "Dune: Part Two")

        val posted = shadowNm.allNotifications
        assertEquals(4, posted.size)
        posted.forEach { n ->
            val title = n.extras.getCharSequence(Notification.EXTRA_TITLE)?.toString().orEmpty()
            val body = n.extras.getCharSequence(Notification.EXTRA_TEXT)?.toString().orEmpty()
            assertTrue("Expected Arabic title: $title", containsArabic(title))
            assertTrue("Expected Arabic body: $body", containsArabic(body))
        }
    }
}
