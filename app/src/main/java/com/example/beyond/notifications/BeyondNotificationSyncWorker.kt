package com.example.beyond.notifications

import android.content.Context
import android.os.Build
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.ExistingWorkPolicy
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import com.example.beyond.business.BeyondBusinessRepository
import com.example.beyond.business.NotificationPreferences
import com.example.beyond.business.UserFollowEntry
import com.example.live.data.api.LivescoreFootballProvider
import com.example.live.data.api.SupabaseRestClient
import com.example.live.data.database.CachedFixtureEntity
import com.example.live.data.database.LiveCredentialVault
import com.example.live.data.database.LiveDatabase
import com.example.live.data.models.CompetitionCategory
import com.example.live.data.models.MatchDateFilter
import com.example.live.data.models.MatchStatus
import com.example.live.data.repositories.FootballRepository
import com.example.prefs.AppLanguage
import com.example.reminders.ReleaseReminderManager
import com.example.reminders.ReleaseReminderStore
import kotlinx.coroutines.flow.first
import org.json.JSONObject
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale
import java.util.concurrent.TimeUnit

class BeyondNotificationSyncWorker(
    appContext: Context,
    params: WorkerParameters
) : CoroutineWorker(appContext, params) {

    override suspend fun doWork(): Result {
        return try {
            evaluateAndDispatch(applicationContext)
            Result.success()
        } catch (_: Throwable) {
            Result.success()
        }
    }

    companion object {
        private const val PERIODIC_WORK_NAME = "beyond_heads_up_notif_sync_periodic"
        private const val IMMEDIATE_WORK_NAME = "beyond_heads_up_notif_sync_now"
        private const val CONNECTED_WORK_NAME = "beyond_heads_up_notif_sync_connected"
        private const val PREFS_NAME = "beyond_notification_dispatch_state"
        private const val KEY_DAY_DATE = "dispatch_day_key"
        private const val KEY_DAY_COUNT = "dispatch_day_count"
        private const val KEY_SENT_KEYS = "sent_notification_keys"
        private const val KEY_LAST_SCORE_PREFIX = "last_score_"

        fun schedulePeriodic(context: Context) {
            if (Build.FINGERPRINT.equals("robolectric", ignoreCase = true)) return
            try {
                val constraints = Constraints.Builder()
                    .setRequiredNetworkType(NetworkType.CONNECTED)
                    .build()
                val req = PeriodicWorkRequestBuilder<BeyondNotificationSyncWorker>(15, TimeUnit.MINUTES)
                    .setConstraints(constraints)
                    .build()
                WorkManager.getInstance(context.applicationContext).enqueueUniquePeriodicWork(
                    PERIODIC_WORK_NAME,
                    ExistingPeriodicWorkPolicy.KEEP,
                    req
                )
            } catch (_: Throwable) {
            }
        }

        fun enqueueWhenConnected(context: Context) {
            if (Build.FINGERPRINT.equals("robolectric", ignoreCase = true)) return
            try {
                val constraints = Constraints.Builder()
                    .setRequiredNetworkType(NetworkType.CONNECTED)
                    .build()
                val req = OneTimeWorkRequestBuilder<BeyondNotificationSyncWorker>()
                    .setConstraints(constraints)
                    .build()
                WorkManager.getInstance(context.applicationContext).enqueueUniqueWork(
                    CONNECTED_WORK_NAME,
                    ExistingWorkPolicy.KEEP,
                    req
                )
            } catch (_: Throwable) {
            }
        }

        fun enqueueImmediate(context: Context) {
            if (Build.FINGERPRINT.equals("robolectric", ignoreCase = true)) return
            try {
                val req = OneTimeWorkRequestBuilder<BeyondNotificationSyncWorker>().build()
                WorkManager.getInstance(context.applicationContext).enqueueUniqueWork(
                    IMMEDIATE_WORK_NAME,
                    ExistingWorkPolicy.REPLACE,
                    req
                )
            } catch (_: Throwable) {
            }
        }

        suspend fun evaluateAndDispatch(
            context: Context,
            nowMs: Long = System.currentTimeMillis(),
            database: LiveDatabase? = null,
            refreshFromNetwork: Boolean = !Build.FINGERPRINT.equals("robolectric", ignoreCase = true)
        ): Int {
            val appCtx = context.applicationContext
            val language = BeyondNotificationLocalizer.currentLanguage(appCtx)
            BeyondFirebaseMessagingService.ensureNotificationChannels(appCtx)

            val remoteDispatched = runCatching {
                BeyondBusinessRepository(appCtx).syncPendingRemoteNotifications()
            }.getOrDefault(0)

            val prefs = BeyondBusinessRepository.cachedNotificationPreferences(appCtx)
            if (!prefs.pushEnabled) return remoteDispatched
            if (isInQuietHours(prefs, nowMs)) return remoteDispatched

            val db = database ?: LiveDatabase.getInstance(appCtx)
            val vault = LiveCredentialVault(appCtx)

            if (refreshFromNetwork) {
                runCatching {
                    val supabaseClient = SupabaseRestClient(vault)
                    val footballRepo = FootballRepository(
                        fixtureDao = db.fixtureDao(),
                        footballCacheDao = db.footballCacheDao(),
                        credentialVault = vault,
                        provider = LivescoreFootballProvider(),
                        supabaseClient = supabaseClient
                    )
                    footballRepo.refreshFixturesForDate(MatchDateFilter.TODAY, forceRefresh = false)
                    footballRepo.refreshLiveFixtures(forceRefresh = false)
                }
            }

            val dispatchPrefs = appCtx.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            val todayKey = formatDayKey(nowMs)
            val storedDay = dispatchPrefs.getString(KEY_DAY_DATE, null)
            var sentToday = if (storedDay == todayKey) dispatchPrefs.getInt(KEY_DAY_COUNT, 0) else 0
            val sentKeys = (dispatchPrefs.getStringSet(KEY_SENT_KEYS, emptySet()) ?: emptySet()).toMutableSet()
            val prefEditor = dispatchPrefs.edit()
            var dispatched = remoteDispatched
            val dailyCap = prefs.dailyCap.coerceAtLeast(1)

            fun canSend(eventKey: String): Boolean {
                return sentToday < dailyCap && !sentKeys.contains(eventKey)
            }

            fun recordSent(eventKey: String) {
                sentKeys.add(eventKey)
                sentToday += 1
                dispatched += 1
            }

            // 1. Due Release Reminders (Movies / TV Shows / Anime)
            val dueReminders = ReleaseReminderStore.loadIfNeeded(appCtx)
                .filter { it.scheduledAtMs <= nowMs }
            dueReminders.forEach { reminder ->
                val isTvOrAnime = reminder.mediaType.equals("TV_SHOW", ignoreCase = true) ||
                    reminder.mediaType.equals("ANIME", ignoreCase = true)
                val categoryAllowed = if (isTvOrAnime) prefs.newTvShows else prefs.newMovies
                val key = "release:${reminder.mediaId}"
                if (categoryAllowed && canSend(key)) {
                    ReleaseReminderManager.dispatchNotificationAndConsume(
                        context = appCtx,
                        mediaId = reminder.mediaId,
                        title = reminder.title,
                        message = reminder.message,
                        mediaType = reminder.mediaType
                    )
                    recordSent(key)
                }
            }

            // 2. Starred & Followed Football Alerts
            val starredComps = runCatching { vault.favoriteCompetitionsFlow.first() }.getOrDefault(emptySet())
            val starredTeams = runCatching { vault.favoriteTeamsFlow.first() }.getOrDefault(emptySet())
            val follows = BeyondBusinessRepository.cachedFollows(appCtx)

            val yesterdayKey = formatDayKey(nowMs - TimeUnit.DAYS.toMillis(1))
            val tomorrowKey = formatDayKey(nowMs + TimeUnit.DAYS.toMillis(1))
            val fixtures = runCatching {
                db.fixtureDao().getFixturesInDateRange(yesterdayKey, tomorrowKey)
            }.getOrDefault(emptyList())

            val relevantFixtures = fixtures.filter { f ->
                isFixtureRelevantForAlerts(f, starredComps, starredTeams, follows)
            }

            val nowSec = nowMs / 1000L
            val leadWindowSec = prefs.reminderMinutesBefore.coerceIn(10, 180) * 60L

            // 2a. Morning schedule briefing for today's relevant matches
            if (prefs.morningSchedule) {
                val cal = Calendar.getInstance().apply { timeInMillis = nowMs }
                val curHour = cal.get(Calendar.HOUR_OF_DAY)
                val todayFixtures = relevantFixtures.filter {
                    it.dateKey == todayKey && it.status == MatchStatus.UPCOMING.name
                }
                val morningKey = "morning:$todayKey"
                if (todayFixtures.isNotEmpty() &&
                    curHour in prefs.morningHourLocal..(prefs.morningHourLocal + 2).coerceAtMost(23) &&
                    canSend(morningKey)
                ) {
                    val copy = BeyondNotificationLocalizer.morningScheduleCopy(
                        matches = todayFixtures.map { it.homeTeamName to it.awayTeamName },
                        totalCount = todayFixtures.size,
                        language = language
                    )
                    BeyondFirebaseMessagingService.showNotification(
                        context = appCtx,
                        title = copy.title,
                        body = copy.body,
                        deepLinkType = "LIVE_MATCHES",
                        deepLinkTargetId = todayKey,
                        category = "morning_schedule",
                        notificationKey = morningKey
                    )
                    recordSent(morningKey)
                }
            }

            // 2b. Per-match kickoff, lineups, live start, goals/score updates, half-time, full-time & postponed alerts
            for (fixture in relevantFixtures) {
                if (sentToday >= dailyCap) break
                val kickoffSec = fixture.kickoffEpochSeconds
                val diffSec = kickoffSec - nowSec

                when (fixture.status) {
                    MatchStatus.UPCOMING.name -> {
                        if (prefs.matchReminders && kickoffSec > 0L && diffSec in 0L..leadWindowSec) {
                            val key = "kickoff:${fixture.id}"
                            if (canSend(key)) {
                                val mins = ((diffSec + 59L) / 60L).coerceAtLeast(1L)
                                val copy = BeyondNotificationLocalizer.kickoffReminderCopy(
                                    homeTeam = fixture.homeTeamName,
                                    awayTeam = fixture.awayTeamName,
                                    competitionName = fixture.competitionName,
                                    minutesToKickoff = mins,
                                    language = language
                                )
                                BeyondFirebaseMessagingService.showNotification(
                                    context = appCtx,
                                    title = copy.title,
                                    body = copy.body,
                                    deepLinkType = "MATCH",
                                    deepLinkTargetId = fixture.id,
                                    category = "match_reminders",
                                    notificationKey = key
                                )
                                recordSent(key)
                            }
                        }

                        if (prefs.lineupAlerts && kickoffSec > 0L && diffSec in -900L..TimeUnit.MINUTES.toSeconds(90)) {
                            val lineupKey = "lineups:${fixture.id}"
                            if (canSend(lineupKey) && hasCachedConfirmedLineups(db, fixture)) {
                                val copy = BeyondNotificationLocalizer.lineupsConfirmedCopy(
                                    homeTeam = fixture.homeTeamName,
                                    awayTeam = fixture.awayTeamName,
                                    competitionName = fixture.competitionName,
                                    language = language
                                )
                                BeyondFirebaseMessagingService.showNotification(
                                    context = appCtx,
                                    title = copy.title,
                                    body = copy.body,
                                    deepLinkType = "MATCH_LINEUPS",
                                    deepLinkTargetId = fixture.id,
                                    category = "lineups",
                                    notificationKey = lineupKey
                                )
                                recordSent(lineupKey)
                            }
                        }
                    }

                    MatchStatus.LIVE.name -> {
                        if (prefs.liveHalftimeFulltime || prefs.matchReminders) {
                            val liveKey = "live_start:${fixture.id}"
                            if (canSend(liveKey)) {
                                val copy = BeyondNotificationLocalizer.liveStartedCopy(
                                    homeTeam = fixture.homeTeamName,
                                    awayTeam = fixture.awayTeamName,
                                    competitionName = fixture.competitionName,
                                    elapsedMinutes = fixture.elapsedMinutes,
                                    language = language
                                )
                                BeyondFirebaseMessagingService.showNotification(
                                    context = appCtx,
                                    title = copy.title,
                                    body = copy.body,
                                    deepLinkType = "MATCH",
                                    deepLinkTargetId = fixture.id,
                                    category = "live_events",
                                    notificationKey = liveKey
                                )
                                recordSent(liveKey)
                            }
                        }

                        if (prefs.liveHalftimeFulltime && fixture.statusShort.equals("HT", ignoreCase = true)) {
                            val htKey = "ht:${fixture.id}"
                            if (canSend(htKey)) {
                                val copy = BeyondNotificationLocalizer.halftimeCopy(
                                    homeTeam = fixture.homeTeamName,
                                    awayTeam = fixture.awayTeamName,
                                    homeScore = fixture.homeScore,
                                    awayScore = fixture.awayScore,
                                    competitionName = fixture.competitionName,
                                    language = language
                                )
                                BeyondFirebaseMessagingService.showNotification(
                                    context = appCtx,
                                    title = copy.title,
                                    body = copy.body,
                                    deepLinkType = "MATCH",
                                    deepLinkTargetId = fixture.id,
                                    category = "live_events",
                                    notificationKey = htKey
                                )
                                recordSent(htKey)
                            }
                        }

                        if (prefs.liveGoalsCards && fixture.homeScore != null && fixture.awayScore != null) {
                            val scoreStr = "${fixture.homeScore}-${fixture.awayScore}"
                            val scorePrefKey = "$KEY_LAST_SCORE_PREFIX${fixture.id}"
                            val prevScore = dispatchPrefs.getString(scorePrefKey, null)
                            val scoreKey = "live_score:${fixture.id}:$scoreStr"
                            val scoreChanged = prevScore != null && prevScore != scoreStr
                            val nonZeroFirstObservation = prevScore == null && (fixture.homeScore + fixture.awayScore) > 0
                            if ((scoreChanged || nonZeroFirstObservation) && canSend(scoreKey)) {
                                val copy = BeyondNotificationLocalizer.liveScoreUpdateCopy(
                                    homeTeam = fixture.homeTeamName,
                                    awayTeam = fixture.awayTeamName,
                                    homeScore = fixture.homeScore,
                                    awayScore = fixture.awayScore,
                                    competitionName = fixture.competitionName,
                                    elapsedMinutes = fixture.elapsedMinutes,
                                    isGoalLikely = true,
                                    language = language
                                )
                                BeyondFirebaseMessagingService.showNotification(
                                    context = appCtx,
                                    title = copy.title,
                                    body = copy.body,
                                    deepLinkType = "MATCH",
                                    deepLinkTargetId = fixture.id,
                                    category = "live_events",
                                    notificationKey = scoreKey
                                )
                                recordSent(scoreKey)
                            }
                            prefEditor.putString(scorePrefKey, scoreStr)
                        }
                    }

                    MatchStatus.FINISHED.name -> {
                        val isRecentFinish = kickoffSec <= 0L || (nowSec - kickoffSec) in 0L..TimeUnit.HOURS.toSeconds(6)
                        if (isRecentFinish && (prefs.liveHalftimeFulltime || prefs.highlightsAlerts)) {
                            val ftKey = "ft:${fixture.id}"
                            if (canSend(ftKey)) {
                                val copy = BeyondNotificationLocalizer.fullTimeCopy(
                                    homeTeam = fixture.homeTeamName,
                                    awayTeam = fixture.awayTeamName,
                                    homeScore = fixture.homeScore,
                                    awayScore = fixture.awayScore,
                                    competitionName = fixture.competitionName,
                                    language = language
                                )
                                BeyondFirebaseMessagingService.showNotification(
                                    context = appCtx,
                                    title = copy.title,
                                    body = copy.body,
                                    deepLinkType = "MATCH",
                                    deepLinkTargetId = fixture.id,
                                    category = "highlights",
                                    notificationKey = ftKey
                                )
                                recordSent(ftKey)
                            }
                        }
                    }

                    MatchStatus.POSTPONED.name -> {
                        val isRelevantWindow = fixture.dateKey == todayKey || fixture.dateKey == tomorrowKey
                        if (isRelevantWindow && (prefs.matchReminders || prefs.liveHalftimeFulltime)) {
                            val pstKey = "postponed:${fixture.id}"
                            if (canSend(pstKey)) {
                                val copy = BeyondNotificationLocalizer.postponedCopy(
                                    homeTeam = fixture.homeTeamName,
                                    awayTeam = fixture.awayTeamName,
                                    competitionName = fixture.competitionName,
                                    language = language
                                )
                                BeyondFirebaseMessagingService.showNotification(
                                    context = appCtx,
                                    title = copy.title,
                                    body = copy.body,
                                    deepLinkType = "MATCH",
                                    deepLinkTargetId = fixture.id,
                                    category = "live_events",
                                    notificationKey = pstKey
                                )
                                recordSent(pstKey)
                            }
                        }
                    }
                }
            }

            // Cap stored keys to prevent unbounded growth
            val trimmedKeys = if (sentKeys.size > 250) {
                sentKeys.toList().takeLast(200).toSet()
            } else {
                sentKeys
            }

            prefEditor
                .putString(KEY_DAY_DATE, todayKey)
                .putInt(KEY_DAY_COUNT, sentToday)
                .putStringSet(KEY_SENT_KEYS, trimmedKeys)
                .apply()

            return dispatched
        }

        private suspend fun hasCachedConfirmedLineups(
            db: LiveDatabase,
            fixture: CachedFixtureEntity
        ): Boolean {
            val slug = fixture.leagueSlug?.trim()?.takeIf { it.isNotBlank() } ?: return false
            val rawEventId = LivescoreFootballProvider.extractRawEventId(fixture.id)
            val cached = runCatching {
                db.footballCacheDao().getPayload("summary_${slug}_$rawEventId")
            }.getOrNull() ?: return false
            val payload = cached.jsonPayload
            if (payload.isBlank()) return false
            return runCatching {
                val root = JSONObject(payload)
                val rosters = root.optJSONArray("rosters") ?: return@runCatching false
                for (i in 0 until rosters.length()) {
                    val rosterArr = rosters.optJSONObject(i)?.optJSONArray("roster")
                    if (rosterArr != null && rosterArr.length() >= 11) {
                        return@runCatching true
                    }
                }
                false
            }.getOrDefault(false)
        }

        internal fun isFixtureRelevantForAlerts(
            fixture: CachedFixtureEntity,
            starredComps: Set<CompetitionCategory>,
            starredTeams: Set<String>,
            follows: List<UserFollowEntry>
        ): Boolean {
            val followedMatch = follows.any {
                it.followType.equals("MATCH", ignoreCase = true) && it.entityId == fixture.id
            }
            if (followedMatch) return true

            val followedTeam = follows.any { f ->
                f.followType.equals("TEAM", ignoreCase = true) &&
                    (FootballRepository.teamMatchesStar(fixture.homeTeamName, f.entityName) ||
                        FootballRepository.teamMatchesStar(fixture.awayTeamName, f.entityName))
            }
            if (followedTeam) return true

            val starredTeam = starredTeams.any { star ->
                FootballRepository.teamMatchesStar(fixture.homeTeamName, star) ||
                    FootballRepository.teamMatchesStar(fixture.awayTeamName, star)
            }
            if (starredTeam) return true

            val cat = runCatching { CompetitionCategory.valueOf(fixture.competitionCategory) }
                .getOrNull() ?: CompetitionCategory.fromLeague(
                    fixture.competitionId,
                    fixture.competitionName,
                    fixture.competitionCountry
                )
            if (starredComps.contains(cat)) return true

            return follows.any { f ->
                f.followType.equals("COMPETITION", ignoreCase = true) &&
                    (f.entityId.equals(cat.name, ignoreCase = true) ||
                        fixture.competitionName.contains(f.entityName, ignoreCase = true))
            }
        }

        internal fun isInQuietHours(prefs: NotificationPreferences, nowMs: Long): Boolean {
            if (!prefs.quietHoursEnabled) return false
            val cal = Calendar.getInstance().apply { timeInMillis = nowMs }
            val hour = cal.get(Calendar.HOUR_OF_DAY)
            val start = prefs.quietStartHour.coerceIn(0, 23)
            val end = prefs.quietEndHour.coerceIn(0, 23)
            return if (start <= end) {
                hour in start..end
            } else {
                hour >= start || hour <= end
            }
        }

        private fun formatDayKey(epochMs: Long): String {
            return SimpleDateFormat("yyyy-MM-dd", Locale.US).format(Date(epochMs))
        }
    }
}
