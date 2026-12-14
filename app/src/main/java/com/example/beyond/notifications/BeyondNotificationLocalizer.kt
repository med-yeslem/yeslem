package com.example.beyond.notifications

import android.content.Context
import com.example.prefs.AppLanguage
import com.example.prefs.MediaTextLocalizer
import com.example.prefs.UserPreferencesStore
import kotlinx.coroutines.withTimeoutOrNull

data class LocalizedNotificationChannelSpec(
    val name: String,
    val description: String
)

data class LocalizedNotificationCopy(
    val title: String,
    val body: String
)

/**
 * Translates notification channels, local match/media/download alerts, and incoming remote/FCM
 * notifications into the user's selected Beyond language (including full Arabic support).
 */
object BeyondNotificationLocalizer {

    fun currentLanguage(context: Context): AppLanguage = UserPreferencesStore.currentLanguage(context)

    fun generalChannel(language: AppLanguage): LocalizedNotificationChannelSpec = when (language) {
        AppLanguage.AR -> LocalizedNotificationChannelSpec(
            name = "حساب بيوند والإعلانات",
            description = "تنبيهات الاشتراكات وموافقات بنكيلي والإعلانات العامة"
        )
        AppLanguage.FR -> LocalizedNotificationChannelSpec(
            name = "Compte Beyond et annonces",
            description = "Abonnements, validations Bankily et annonces"
        )
        AppLanguage.EN -> LocalizedNotificationChannelSpec(
            name = "Beyond Account & Announcements",
            description = "Subscriptions, Bankily approvals, and announcements"
        )
    }

    fun footballChannel(language: AppLanguage): LocalizedNotificationChannelSpec = when (language) {
        AppLanguage.AR -> LocalizedNotificationChannelSpec(
            name = "المباريات المباشرة والتشكيلات والملخصات",
            description = "تذكير بداية المباريات، جدول اليوم، التشكيلات، تحديثات الأهداف والنتائج والملخصات"
        )
        AppLanguage.FR -> LocalizedNotificationChannelSpec(
            name = "Matchs en direct, compos et résumés",
            description = "Rappels de coup d'envoi, programme du jour, compos, scores en direct et résumés"
        )
        AppLanguage.EN -> LocalizedNotificationChannelSpec(
            name = "Live Matches, Lineups & Highlights",
            description = "Match kickoff reminders, morning schedule, lineups, live alerts, and highlights"
        )
    }

    fun mediaChannel(language: AppLanguage): LocalizedNotificationChannelSpec = when (language) {
        AppLanguage.AR -> LocalizedNotificationChannelSpec(
            name = "الأفلام والمسلسلات",
            description = "إصدارات الأفلام الجديدة والحلقات الجديدة والترشيحات المخصصة"
        )
        AppLanguage.FR -> LocalizedNotificationChannelSpec(
            name = "Films et séries",
            description = "Nouveaux films, nouveaux épisodes et sélections personnalisées"
        )
        AppLanguage.EN -> LocalizedNotificationChannelSpec(
            name = "Movies & TV Shows",
            description = "New movie releases, new episodes, and tailored picks"
        )
    }

    fun releaseRemindersChannel(language: AppLanguage): LocalizedNotificationChannelSpec = when (language) {
        AppLanguage.AR -> LocalizedNotificationChannelSpec(
            name = "تذكير الإصدارات والحلقات",
            description = "تنبيهات الأفلام القادمة والحلقات الجديدة والمواسم العائدة"
        )
        AppLanguage.FR -> LocalizedNotificationChannelSpec(
            name = "Rappels de sorties et d'épisodes",
            description = "Alertes pour les films à venir, prochains épisodes et saisons."
        )
        AppLanguage.EN -> LocalizedNotificationChannelSpec(
            name = "Release & Episode Reminders",
            description = "Alerts for upcoming movies, next episodes, and returning seasons."
        )
    }

    fun downloadsChannel(language: AppLanguage): LocalizedNotificationChannelSpec = when (language) {
        AppLanguage.AR -> LocalizedNotificationChannelSpec(
            name = "تنزيلات بيوند",
            description = "يعرض تقدم تنزيل الأفلام والحلقات في الخلفية"
        )
        AppLanguage.FR -> LocalizedNotificationChannelSpec(
            name = "Téléchargements Beyond",
            description = "Affiche la progression des téléchargements en arrière-plan"
        )
        AppLanguage.EN -> LocalizedNotificationChannelSpec(
            name = "Beyond Downloads",
            description = "Shows background movie & episode download progress"
        )
    }

    fun playbackChannel(language: AppLanguage): LocalizedNotificationChannelSpec = when (language) {
        AppLanguage.AR -> LocalizedNotificationChannelSpec(
            name = "عناصر التحكم بالتشغيل",
            description = "يعرض أزرار التحكم أثناء مشاهدة الأفلام والمسلسلات والأنمي والبث المباشر"
        )
        AppLanguage.FR -> LocalizedNotificationChannelSpec(
            name = "Contrôles de lecture média",
            description = "Affiche les commandes pendant la lecture de films, séries, animés ou TV en direct"
        )
        AppLanguage.EN -> LocalizedNotificationChannelSpec(
            name = "Media Playback Controls",
            description = "Shows playback controls while watching movies, shows, anime, or live TV"
        )
    }

    fun fallbackTitle(language: AppLanguage): String = when (language) {
        AppLanguage.AR -> "بيوند"
        AppLanguage.FR -> "Beyond"
        AppLanguage.EN -> "Beyond"
    }

    fun fallbackBody(language: AppLanguage): String = when (language) {
        AppLanguage.AR -> "يتوفر تحديث جديد"
        AppLanguage.FR -> "Nouvelle mise à jour disponible"
        AppLanguage.EN -> "New update available"
    }

    fun playbackFallbackArtist(isLive: Boolean, language: AppLanguage): String = when (language) {
        AppLanguage.AR -> if (isLive) "بث مباشر" else "بيوند"
        AppLanguage.FR -> if (isLive) "TV en direct" else "Beyond"
        AppLanguage.EN -> if (isLive) "Live TV" else "Beyond"
    }

    fun downloadConnectingSubtitle(language: AppLanguage): String = when (language) {
        AppLanguage.AR -> "جارٍ الاتصال وتخزين الملف..."
        AppLanguage.FR -> "Connexion et mise en cache..."
        AppLanguage.EN -> "Connecting peers & caching..."
    }

    fun downloadProgressTitle(
        activeCount: Int,
        primaryTitle: String,
        language: AppLanguage
    ): String = when (language) {
        AppLanguage.AR -> if (activeCount <= 1) "جارٍ تنزيل $primaryTitle" else "جارٍ تنزيل $activeCount ملفات · $primaryTitle"
        AppLanguage.FR -> if (activeCount <= 1) "Téléchargement : $primaryTitle" else "Téléchargement ($activeCount) · $primaryTitle"
        AppLanguage.EN -> if (activeCount <= 1) "Downloading $primaryTitle" else "Downloading $activeCount items · $primaryTitle"
    }

    fun downloadInitialTitle(isCancelAction: Boolean, language: AppLanguage): String = when (language) {
        AppLanguage.AR -> if (isCancelAction) "جارٍ إلغاء التنزيلات..." else "جارٍ التحضير للتنزيل..."
        AppLanguage.FR -> if (isCancelAction) "Annulation des téléchargements..." else "Préparation du téléchargement..."
        AppLanguage.EN -> if (isCancelAction) "Canceling downloads..." else "Preparing download..."
    }

    fun downloadInitialSubtitle(isCancelAction: Boolean, language: AppLanguage): String = when (language) {
        AppLanguage.AR -> if (isCancelAction) "جارٍ إيقاف التنزيلات النشطة..." else "جارٍ التنزيل في الخلفية..."
        AppLanguage.FR -> if (isCancelAction) "Arrêt des transferts actifs..." else "Téléchargement en arrière-plan..."
        AppLanguage.EN -> if (isCancelAction) "Stopping active transfers..." else "Downloading in background..."
    }

    fun downloadStatusText(rawSubtitle: String, language: AppLanguage): String {
        val clean = rawSubtitle.trim()
        if (clean.isEmpty() || language == AppLanguage.EN) return rawSubtitle
        return when {
            clean.equals("Connecting peers & caching...", ignoreCase = true) -> downloadConnectingSubtitle(language)
            clean.equals("Starting download...", ignoreCase = true) -> when (language) {
                AppLanguage.AR -> "جارٍ بدء التنزيل..."
                AppLanguage.FR -> "Démarrage du téléchargement..."
                AppLanguage.EN -> clean
            }
            clean.equals("Resuming download...", ignoreCase = true) -> when (language) {
                AppLanguage.AR -> "جارٍ استئناف التنزيل..."
                AppLanguage.FR -> "Reprise du téléchargement..."
                AppLanguage.EN -> clean
            }
            clean.equals("Downloading in background...", ignoreCase = true) -> downloadInitialSubtitle(false, language)
            clean.equals("Paused", ignoreCase = true) -> when (language) {
                AppLanguage.AR -> "متوقف مؤقتاً"
                AppLanguage.FR -> "En pause"
                AppLanguage.EN -> clean
            }
            clean.equals("Download complete", ignoreCase = true) -> when (language) {
                AppLanguage.AR -> "اكتمل التنزيل"
                AppLanguage.FR -> "Téléchargement terminé"
                AppLanguage.EN -> clean
            }
            clean.equals("Download failed", ignoreCase = true) -> when (language) {
                AppLanguage.AR -> "فشل التنزيل"
                AppLanguage.FR -> "Échec du téléchargement"
                AppLanguage.EN -> clean
            }
            clean.equals("Metadata unavailable", ignoreCase = true) -> when (language) {
                AppLanguage.AR -> "بيانات الملف غير متوفرة"
                AppLanguage.FR -> "Métadonnées indisponibles"
                AppLanguage.EN -> clean
            }
            clean.equals("No playable video file", ignoreCase = true) -> when (language) {
                AppLanguage.AR -> "لا يوجد ملف فيديو قابل للتشغيل"
                AppLanguage.FR -> "Aucun fichier vidéo lisible"
                AppLanguage.EN -> clean
            }
            else -> rawSubtitle
        }
    }

    fun downloadCancelAction(language: AppLanguage): String = when (language) {
        AppLanguage.AR -> "إلغاء"
        AppLanguage.FR -> "Annuler"
        AppLanguage.EN -> "Cancel"
    }

    fun downloadCompleteCopy(title: String, language: AppLanguage): LocalizedNotificationCopy = when (language) {
        AppLanguage.AR -> LocalizedNotificationCopy(
            title = "اكتمل التنزيل",
            body = "تم حفظ $title وهو جاهز للمشاهدة دون إنترنت"
        )
        AppLanguage.FR -> LocalizedNotificationCopy(
            title = "Téléchargement terminé",
            body = "$title est enregistré et prêt hors ligne"
        )
        AppLanguage.EN -> LocalizedNotificationCopy(
            title = "Download complete",
            body = "$title is cached & ready offline"
        )
    }

    fun playbackPauseAction(language: AppLanguage): String = when (language) {
        AppLanguage.AR -> "إيقاف مؤقت"
        AppLanguage.FR -> "Pause"
        AppLanguage.EN -> "Pause"
    }

    fun playbackPlayAction(language: AppLanguage): String = when (language) {
        AppLanguage.AR -> "تشغيل"
        AppLanguage.FR -> "Lire"
        AppLanguage.EN -> "Play"
    }

    fun playbackStopAction(language: AppLanguage): String = when (language) {
        AppLanguage.AR -> "إيقاف"
        AppLanguage.FR -> "Arrêter"
        AppLanguage.EN -> "Stop"
    }

    fun playbackDefaultContentText(isLive: Boolean, language: AppLanguage): String = when (language) {
        AppLanguage.AR -> if (isLive) "بث مباشر" else "قيد التشغيل الآن"
        AppLanguage.FR -> if (isLive) "Direct" else "Lecture en cours"
        AppLanguage.EN -> if (isLive) "Live Stream" else "Now Playing"
    }

    fun releaseReminderFallbackTitle(language: AppLanguage): String = when (language) {
        AppLanguage.AR -> "تذكير بيوند"
        AppLanguage.FR -> "Rappel Beyond"
        AppLanguage.EN -> "Beyond Reminder"
    }

    fun releaseReminderTitle(title: String, language: AppLanguage): String {
        val clean = title.trim()
        if (clean.isEmpty()) return releaseReminderFallbackTitle(language)
        return when (language) {
            AppLanguage.AR -> if (MediaTextLocalizer.isMostlyArabic(clean)) clean else "تذكير الإصدار: $clean"
            AppLanguage.FR -> "Rappel : $clean"
            AppLanguage.EN -> clean
        }
    }

    fun defaultReleaseMessage(title: String, mediaType: String, language: AppLanguage): String {
        val isSeries = mediaType.equals("TV_SHOW", ignoreCase = true) ||
            mediaType.equals("ANIME", ignoreCase = true)
        return when (language) {
            AppLanguage.AR -> if (isSeries) {
                "$title · الحلقة القادمة أو الموسم الجديد جاهز للمشاهدة."
            } else {
                "$title · تذكير بموعد إصدار الفيلم القادم."
            }
            AppLanguage.FR -> if (isSeries) {
                "$title · Le prochain épisode ou la nouvelle saison est disponible."
            } else {
                "$title · Rappel de sortie du film à venir."
            }
            AppLanguage.EN -> if (isSeries) {
                "$title · Next episode or new season update is ready to watch."
            } else {
                "$title · Upcoming movie release reminder."
            }
        }
    }

    fun morningScheduleCopy(
        matches: List<Pair<String, String>>,
        totalCount: Int,
        language: AppLanguage
    ): LocalizedNotificationCopy {
        val vsWord = vsSeparator(language)
        val preview = matches.take(2).joinToString(" · ") { (h, a) -> "$h $vsWord $a" }
        val extra = if (totalCount > 2) " (+${totalCount - 2})" else ""
        return when (language) {
            AppLanguage.AR -> LocalizedNotificationCopy(
                title = "جدول مباريات اليوم ($totalCount)",
                body = "$preview$extra"
            )
            AppLanguage.FR -> LocalizedNotificationCopy(
                title = "Programme des matchs du jour ($totalCount)",
                body = "$preview$extra"
            )
            AppLanguage.EN -> LocalizedNotificationCopy(
                title = "Today's Matchday Schedule ($totalCount)",
                body = "$preview$extra"
            )
        }
    }

    fun kickoffReminderCopy(
        homeTeam: String,
        awayTeam: String,
        competitionName: String,
        minutesToKickoff: Long,
        language: AppLanguage
    ): LocalizedNotificationCopy {
        val vsWord = vsSeparator(language)
        return when (language) {
            AppLanguage.AR -> LocalizedNotificationCopy(
                title = "$homeTeam $vsWord $awayTeam",
                body = "$competitionName · تبدأ المباراة بعد $minutesToKickoff دقيقة."
            )
            AppLanguage.FR -> LocalizedNotificationCopy(
                title = "$homeTeam $vsWord $awayTeam",
                body = "$competitionName · Coup d'envoi dans $minutesToKickoff min."
            )
            AppLanguage.EN -> LocalizedNotificationCopy(
                title = "$homeTeam $vsWord $awayTeam",
                body = "$competitionName kicks off in $minutesToKickoff min."
            )
        }
    }

    fun lineupsConfirmedCopy(
        homeTeam: String,
        awayTeam: String,
        competitionName: String,
        language: AppLanguage
    ): LocalizedNotificationCopy {
        val vsWord = vsSeparator(language)
        return when (language) {
            AppLanguage.AR -> LocalizedNotificationCopy(
                title = "التشكيلة الرسمية: $homeTeam $vsWord $awayTeam",
                body = "تم إعلان التشكيلة الأساسية لمباراة $competitionName."
            )
            AppLanguage.FR -> LocalizedNotificationCopy(
                title = "Compos officielles : $homeTeam $vsWord $awayTeam",
                body = "Les titulaires et formations sont confirmés pour $competitionName."
            )
            AppLanguage.EN -> LocalizedNotificationCopy(
                title = "Starting Lineups Confirmed: $homeTeam $vsWord $awayTeam",
                body = "Verified Starting XI & formations are out for $competitionName."
            )
        }
    }

    fun liveStartedCopy(
        homeTeam: String,
        awayTeam: String,
        competitionName: String,
        elapsedMinutes: Int?,
        language: AppLanguage
    ): LocalizedNotificationCopy {
        val vsWord = vsSeparator(language)
        val minSuffix = elapsedMinutes?.let { " ($it')" }.orEmpty()
        return when (language) {
            AppLanguage.AR -> LocalizedNotificationCopy(
                title = "مباشر$minSuffix: $homeTeam $vsWord $awayTeam",
                body = "انطلقت مباراة $competitionName الآن."
            )
            AppLanguage.FR -> LocalizedNotificationCopy(
                title = "EN DIRECT$minSuffix : $homeTeam $vsWord $awayTeam",
                body = "$competitionName vient de commencer."
            )
            AppLanguage.EN -> LocalizedNotificationCopy(
                title = "LIVE$minSuffix: $homeTeam $vsWord $awayTeam",
                body = "$competitionName is underway now."
            )
        }
    }

    fun liveScoreUpdateCopy(
        homeTeam: String,
        awayTeam: String,
        homeScore: Int,
        awayScore: Int,
        competitionName: String,
        elapsedMinutes: Int?,
        isGoalLikely: Boolean,
        language: AppLanguage
    ): LocalizedNotificationCopy {
        val minPrefix = elapsedMinutes?.let { "$it' · " }.orEmpty()
        return when (language) {
            AppLanguage.AR -> LocalizedNotificationCopy(
                title = if (isGoalLikely) {
                    "تحديث النتيجة: $homeTeam $homeScore - $awayScore $awayTeam"
                } else {
                    "$homeTeam $homeScore - $awayScore $awayTeam"
                },
                body = "$minPrefix$competitionName · تحديث مباشر للمباراة"
            )
            AppLanguage.FR -> LocalizedNotificationCopy(
                title = if (isGoalLikely) {
                    "Mise à jour du score : $homeTeam $homeScore - $awayScore $awayTeam"
                } else {
                    "$homeTeam $homeScore - $awayScore $awayTeam"
                },
                body = "$minPrefix$competitionName · Mise à jour en direct"
            )
            AppLanguage.EN -> LocalizedNotificationCopy(
                title = if (isGoalLikely) {
                    "Score Update: $homeTeam $homeScore - $awayScore $awayTeam"
                } else {
                    "$homeTeam $homeScore - $awayScore $awayTeam"
                },
                body = "$minPrefix$competitionName · Live match update"
            )
        }
    }

    fun halftimeCopy(
        homeTeam: String,
        awayTeam: String,
        homeScore: Int?,
        awayScore: Int?,
        competitionName: String,
        language: AppLanguage
    ): LocalizedNotificationCopy {
        val scoreLine = if (homeScore != null && awayScore != null) "$homeScore - $awayScore" else vsSeparator(language)
        return when (language) {
            AppLanguage.AR -> LocalizedNotificationCopy(
                title = "نهاية الشوط الأول: $homeTeam $scoreLine $awayTeam",
                body = "$competitionName · استراحة ما بين الشوطين."
            )
            AppLanguage.FR -> LocalizedNotificationCopy(
                title = "Mi-temps : $homeTeam $scoreLine $awayTeam",
                body = "$competitionName · Pause à la mi-temps."
            )
            AppLanguage.EN -> LocalizedNotificationCopy(
                title = "Half Time: $homeTeam $scoreLine $awayTeam",
                body = "$competitionName · Half-time break."
            )
        }
    }

    fun fullTimeCopy(
        homeTeam: String,
        awayTeam: String,
        homeScore: Int?,
        awayScore: Int?,
        competitionName: String,
        language: AppLanguage
    ): LocalizedNotificationCopy {
        val scoreLine = if (homeScore != null && awayScore != null) {
            "$homeScore - $awayScore"
        } else {
            when (language) {
                AppLanguage.AR -> "انتهت"
                AppLanguage.FR -> "Terminé"
                AppLanguage.EN -> "FT"
            }
        }
        return when (language) {
            AppLanguage.AR -> LocalizedNotificationCopy(
                title = "نهاية المباراة: $homeTeam $scoreLine $awayTeam",
                body = "$competitionName · انتهت المباراة وملخص الأهداف جاهز."
            )
            AppLanguage.FR -> LocalizedNotificationCopy(
                title = "Score final : $homeTeam $scoreLine $awayTeam",
                body = "$competitionName · Résumé et temps forts disponibles."
            )
            AppLanguage.EN -> LocalizedNotificationCopy(
                title = "Full Time: $homeTeam $scoreLine $awayTeam",
                body = "$competitionName · Match summary & highlights ready."
            )
        }
    }

    fun postponedCopy(
        homeTeam: String,
        awayTeam: String,
        competitionName: String,
        language: AppLanguage
    ): LocalizedNotificationCopy {
        val vsWord = vsSeparator(language)
        return when (language) {
            AppLanguage.AR -> LocalizedNotificationCopy(
                title = "تم تأجيل المباراة: $homeTeam $vsWord $awayTeam",
                body = "تأجلت مواجهة $competitionName."
            )
            AppLanguage.FR -> LocalizedNotificationCopy(
                title = "Match reporté : $homeTeam $vsWord $awayTeam",
                body = "La rencontre de $competitionName a été reportée."
            )
            AppLanguage.EN -> LocalizedNotificationCopy(
                title = "Match Postponed: $homeTeam $vsWord $awayTeam",
                body = "$competitionName fixture has been postponed."
            )
        }
    }

    fun vsSeparator(language: AppLanguage): String = if (language == AppLanguage.AR) "ضد" else "vs"

    /**
     * Synchronous deterministic localization for notifications (instant, works offline and in tests).
     */
    fun localizeSync(
        context: Context,
        title: String,
        body: String,
        language: AppLanguage = currentLanguage(context)
    ): LocalizedNotificationCopy {
        if (language == AppLanguage.EN) {
            return LocalizedNotificationCopy(title = title, body = body)
        }
        val cachedTitle = MediaTextLocalizer.getCachedOrNull(context, title, language)
        val cachedBody = MediaTextLocalizer.getCachedOrNull(context, body, language)
        val translatedTitle = translateStructuredLine(title, language)
            ?: cachedTitle
            ?: title
        val translatedBody = translateStructuredLine(body, language)
            ?: cachedBody
            ?: body
        return LocalizedNotificationCopy(title = translatedTitle, body = translatedBody)
    }

    /**
     * Full localization that tries deterministic pattern translation first, then falls back to cached
     * Google Translate (`MediaTextLocalizer`) for dynamic play-by-play or custom admin broadcasts.
     */
    suspend fun localizeAsync(
        context: Context,
        title: String,
        body: String,
        language: AppLanguage = currentLanguage(context),
        timeoutMs: Long = 3500L
    ): LocalizedNotificationCopy {
        if (language == AppLanguage.EN) {
            return LocalizedNotificationCopy(title = title, body = body)
        }
        val structuredTitle = translateStructuredLine(title, language)
        val structuredBody = translateStructuredLine(body, language)

        val resolvedTitle = structuredTitle ?: translateFreeTextWithTimeout(context, title, language, timeoutMs)
        val resolvedBody = structuredBody ?: translateFreeTextWithTimeout(context, body, language, timeoutMs)
        return LocalizedNotificationCopy(title = resolvedTitle, body = resolvedBody)
    }

    private suspend fun translateFreeTextWithTimeout(
        context: Context,
        text: String,
        language: AppLanguage,
        timeoutMs: Long
    ): String {
        val clean = text.trim()
        if (clean.isEmpty()) return ""
        if (language == AppLanguage.AR && MediaTextLocalizer.isMostlyArabic(clean)) return clean
        MediaTextLocalizer.getCachedOrNull(context, clean, language)?.let { return it }
        return withTimeoutOrNull(timeoutMs) {
            MediaTextLocalizer.localizeDescription(context, clean, language)
        }?.takeIf { it.isNotBlank() } ?: clean
    }

    fun needsAsyncTranslation(text: String, language: AppLanguage): Boolean {
        if (language == AppLanguage.EN || text.isBlank()) return false
        if (language == AppLanguage.AR && MediaTextLocalizer.isMostlyArabic(text)) return false
        return translateStructuredLine(text, language) == null
    }

    internal fun translateStructuredLine(raw: String, language: AppLanguage): String? {
        val text = raw.trim()
        if (text.isEmpty() || language == AppLanguage.EN) return null
        if (language == AppLanguage.AR && MediaTextLocalizer.isMostlyArabic(text)) return text

        if (language == AppLanguage.AR) {
            KICKOFF_TITLE_RE.matchEntire(text)?.let { m ->
                return "تبدأ بعد ${m.groupValues[1]} دقيقة: ${m.groupValues[2]} ضد ${m.groupValues[3]}"
            }
            KICKOFF_SUB_RE.matchEntire(text)?.let { m ->
                return "${m.groupValues[1]} تبدأ بعد ${m.groupValues[2]} دقيقة."
            }
            KICKOFF_BODY_RE.matchEntire(text)?.let { m ->
                return "${m.groupValues[1]} · تنطلق قريباً. اضغط لفتح مركز المباراة والبث المباشر."
            }
            MORNING_SCHEDULE_MATCHES_RE.matchEntire(text)?.let { m ->
                return "جدول مباريات اليوم (${m.groupValues[1]} مباريات)"
            }
            MORNING_SCHEDULE_COUNT_RE.matchEntire(text)?.let { m ->
                return "جدول مباريات اليوم (${m.groupValues[1]})"
            }
            LINEUPS_CONFIRMED_RE.matchEntire(text)?.let { m ->
                return "التشكيلة الرسمية: ${m.groupValues[1]} ضد ${m.groupValues[2]}"
            }
            LINEUPS_BODY_RE.matchEntire(text)?.let { m ->
                return "تم إعلان التشكيلة الأساسية والتشكيل لمباراة ${m.groupValues[1]}."
            }
            HIGHLIGHTS_TITLE_RE.matchEntire(text)?.let { m ->
                return "ملخص المباراة: ${m.groupValues[1]}"
            }
            if (text.equals("Official match highlights are ready to watch in Beyond.", ignoreCase = true)) {
                return "ملخص المباراة الرسمي جاهز للمشاهدة في بيوند."
            }
            LIVE_TITLE_RE.matchEntire(text)?.let { m ->
                val minPart = m.groupValues[1].trim()
                val suffix = if (minPart.isNotEmpty()) " $minPart" else ""
                return "مباشر$suffix: ${m.groupValues[2]} ضد ${m.groupValues[3]}"
            }
            LIVE_UNDERWAY_RE.matchEntire(text)?.let { m ->
                return "انطلقت مباراة ${m.groupValues[1]} الآن."
            }
            SCORE_UPDATE_RE.matchEntire(text)?.let { m ->
                return "تحديث النتيجة: ${m.groupValues[1]}"
            }
            HALF_TIME_RE.matchEntire(text)?.let { m ->
                return "نهاية الشوط الأول: ${m.groupValues[1]}"
            }
            FULL_TIME_RE.matchEntire(text)?.let { m ->
                return "نهاية المباراة: ${m.groupValues[1]}"
            }
            FULL_TIME_BODY_RE.matchEntire(text)?.let { m ->
                return "${m.groupValues[1]} · انتهت المباراة وملخص الأهداف جاهز."
            }
            POSTPONED_TITLE_RE.matchEntire(text)?.let { m ->
                return "تم تأجيل المباراة: ${m.groupValues[1]} ضد ${m.groupValues[2]}"
            }
            NEW_EPISODE_RE.matchEntire(text)?.let { m ->
                return "حلقة جديدة: ${m.groupValues[1]}"
            }
            NEW_MOVIE_RE.matchEntire(text)?.let { m ->
                return "فيلم جديد متاح: ${m.groupValues[1]}"
            }
            NOW_STREAMING_RE.matchEntire(text)?.let { m ->
                return "${m.groupValues[1]} متاح الآن للمشاهدة على بيوند."
            }
            if (text.equals("Now available on Beyond. Tap to open.", ignoreCase = true)) {
                return "متاح الآن على بيوند. اضغط للفتح."
            }
            if (text.equals("New update available", ignoreCase = true)) {
                return "يتوفر تحديث جديد"
            }
            if (text.equals("Beyond", ignoreCase = true)) {
                return "بيوند"
            }
            if (text.equals("Download complete", ignoreCase = true)) {
                return "اكتمل التنزيل"
            }
            DOWNLOAD_READY_RE.matchEntire(text)?.let { m ->
                return "تم حفظ ${m.groupValues[1]} وهو جاهز للمشاهدة دون إنترنت"
            }
            RELEASE_TV_RE.matchEntire(text)?.let { m ->
                return "${m.groupValues[1]} · الحلقة القادمة أو الموسم الجديد جاهز للمشاهدة."
            }
            RELEASE_MOVIE_RE.matchEntire(text)?.let { m ->
                return "${m.groupValues[1]} · تذكير بموعد إصدار الفيلم القادم."
            }
            if (text.equals("Goal!", ignoreCase = true) || text.equals("Goal", ignoreCase = true)) {
                return "هدف!"
            }
            if (text.equals("Red Card", ignoreCase = true)) {
                return "بطاقة حمراء"
            }
            if (text.equals("Yellow Card", ignoreCase = true)) {
                return "بطاقة صفراء"
            }
            if (text.equals("Match update", ignoreCase = true)) {
                return "تحديث المباراة"
            }
            if (text.equals("Subscription Approved", ignoreCase = true)) {
                return "تمت الموافقة على الاشتراك"
            }
            if (text.equals("Beyond Premium Activated", ignoreCase = true)) {
                return "تم تفعيل اشتراك بيوند بريميوم"
            }
            if (text.equals("Payment Rejected", ignoreCase = true)) {
                return "تم رفض إيصال الدفع"
            }
        } else if (language == AppLanguage.FR) {
            KICKOFF_TITLE_RE.matchEntire(text)?.let { m ->
                return "Coup d'envoi dans ${m.groupValues[1]} min : ${m.groupValues[2]} vs ${m.groupValues[3]}"
            }
            KICKOFF_SUB_RE.matchEntire(text)?.let { m ->
                return "${m.groupValues[1]} commence dans ${m.groupValues[2]} min."
            }
            MORNING_SCHEDULE_MATCHES_RE.matchEntire(text)?.let { m ->
                return "Programme football du jour (${m.groupValues[1]} matchs)"
            }
            MORNING_SCHEDULE_COUNT_RE.matchEntire(text)?.let { m ->
                return "Programme des matchs du jour (${m.groupValues[1]})"
            }
            LINEUPS_CONFIRMED_RE.matchEntire(text)?.let { m ->
                return "Compos officielles : ${m.groupValues[1]} vs ${m.groupValues[2]}"
            }
            HIGHLIGHTS_TITLE_RE.matchEntire(text)?.let { m ->
                return "Résumé du match : ${m.groupValues[1]}"
            }
            FULL_TIME_RE.matchEntire(text)?.let { m ->
                return "Score final : ${m.groupValues[1]}"
            }
            NEW_EPISODE_RE.matchEntire(text)?.let { m ->
                return "Nouvel épisode : ${m.groupValues[1]}"
            }
            NEW_MOVIE_RE.matchEntire(text)?.let { m ->
                return "Nouveau film disponible : ${m.groupValues[1]}"
            }
        }
        return null
    }

    private val KICKOFF_TITLE_RE = Regex("^Kickoff in (\\d+) min:\\s*(.+?)\\s+vs\\s+(.+)$", RegexOption.IGNORE_CASE)
    private val KICKOFF_SUB_RE = Regex("^(.+?)\\s+kicks off in (\\d+) min\\.?$", RegexOption.IGNORE_CASE)
    private val KICKOFF_BODY_RE = Regex("^(.+?)\\s*·\\s*Starting soon\\. Tap to open match centre & live streams\\.$", RegexOption.IGNORE_CASE)
    private val MORNING_SCHEDULE_MATCHES_RE = Regex("^Today's Football Schedule \\((\\d+) matches\\)$", RegexOption.IGNORE_CASE)
    private val MORNING_SCHEDULE_COUNT_RE = Regex("^Today's Matchday Schedule \\((\\d+)\\)$", RegexOption.IGNORE_CASE)
    private val LINEUPS_CONFIRMED_RE = Regex("^Starting Lineups Confirmed:\\s*(.+?)\\s+vs\\s+(.+)$", RegexOption.IGNORE_CASE)
    private val LINEUPS_BODY_RE = Regex("^Verified Starting XI & formations are out for (.+?)\\.?$", RegexOption.IGNORE_CASE)
    private val HIGHLIGHTS_TITLE_RE = Regex("^Match Highlights:\\s*(.+)$", RegexOption.IGNORE_CASE)
    private val LIVE_TITLE_RE = Regex("^LIVE(\\s*\\([^)]+\\))?:\\s*(.+?)\\s+vs\\s+(.+)$", RegexOption.IGNORE_CASE)
    private val LIVE_UNDERWAY_RE = Regex("^(.+?)\\s+is underway now\\.$", RegexOption.IGNORE_CASE)
    private val SCORE_UPDATE_RE = Regex("^Score Update:\\s*(.+)$", RegexOption.IGNORE_CASE)
    private val HALF_TIME_RE = Regex("^Half Time:\\s*(.+)$", RegexOption.IGNORE_CASE)
    private val FULL_TIME_RE = Regex("^Full Time:\\s*(.+)$", RegexOption.IGNORE_CASE)
    private val FULL_TIME_BODY_RE = Regex("^(.+?)\\s*·\\s*Match summary & highlights ready\\.$", RegexOption.IGNORE_CASE)
    private val POSTPONED_TITLE_RE = Regex("^Match Postponed:\\s*(.+?)\\s+vs\\s+(.+)$", RegexOption.IGNORE_CASE)
    private val NEW_EPISODE_RE = Regex("^New Episode:\\s*(.+)$", RegexOption.IGNORE_CASE)
    private val NEW_MOVIE_RE = Regex("^New Movie Available:\\s*(.+)$", RegexOption.IGNORE_CASE)
    private val NOW_STREAMING_RE = Regex("^(.+?)\\s+is now available to stream on Beyond\\.$", RegexOption.IGNORE_CASE)
    private val DOWNLOAD_READY_RE = Regex("^(.+?)\\s+is cached & ready offline$", RegexOption.IGNORE_CASE)
    private val RELEASE_TV_RE = Regex("^(.+?)\\s*·\\s*Next episode or new season update is ready to watch\\.$", RegexOption.IGNORE_CASE)
    private val RELEASE_MOVIE_RE = Regex("^(.+?)\\s*·\\s*Upcoming movie release reminder\\.$", RegexOption.IGNORE_CASE)
}
