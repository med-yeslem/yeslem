package com.example.live.data.api

import com.example.beyond.business.CmsLiveChannelsState
import com.example.beyond.business.SupabaseBusinessClient
import com.example.live.data.models.LiveChannel
import com.example.live.data.models.LivePlaybackPreferences
import com.example.live.data.models.ResolverCategoryOption
import com.example.live.data.models.ResolverChannelItem
import com.example.live.data.models.ResolverDashboardOverview
import com.example.live.data.models.ResolverOperationResult
import com.example.live.data.models.ResolverPlaylistOption
import com.example.live.data.models.ResolverRefreshHistoryItem
import com.example.live.data.models.ResolverRefreshJobItem
import com.example.live.data.models.ResolverServerItem
import com.example.live.data.models.ResolverStatsSummary
import com.example.live.data.models.ResolvedPlaybackConfig
import com.example.live.data.repositories.IptvRepository
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.util.Locale
import java.util.concurrent.ConcurrentHashMap

/**
 * Coordinates dynamic playback resolution, concurrent request coalescing, automatic priority
 * server fallback, and silent "Try Again" recovery backed by Supabase + local Media3 probes.
 */
class DynamicStreamResolverRepository(
    private val businessClient: SupabaseBusinessClient,
    private val iptvRepository: IptvRepository,
    private val streamResolver: LiveStreamResolver
) {
    private val inFlightMutex = Mutex()
    private val inFlightRecoveries = ConcurrentHashMap<String, CompletableDeferred<ResolvedPlaybackConfig?>>()
    private val cachedValidPlaybacks = ConcurrentHashMap<String, ResolvedPlaybackConfig>()

    private val _overview = MutableStateFlow(ResolverDashboardOverview())
    val overview: StateFlow<ResolverDashboardOverview> = _overview.asStateFlow()

    /**
     * Returns an immediately usable playback config (using shared resolved URL if unexpired,
     * otherwise returning the configured channel/server URL so Media3 stays fast).
     */
    fun getCachedOrPrimaryConfig(
        channel: LiveChannel,
        cmsState: CmsLiveChannelsState,
        nowMs: Long = System.currentTimeMillis()
    ): ResolvedPlaybackConfig {
        cachedValidPlaybacks[channel.id]?.let { cached ->
            if (cached.expiresAtMs <= 0L || cached.expiresAtMs > nowMs + 15_000L) {
                return cached
            }
        }
        val cmsMatch = findCmsChannel(channel, cmsState)
        val firstValidSrc = cmsMatch?.sources?.firstOrNull { src ->
            src.isEnabled && src.resolvedUrl?.isNotBlank() == true &&
                (src.resolvedExpiresAtMs <= 0L || src.resolvedExpiresAtMs > nowMs + 15_000L) &&
                !src.needsRefresh
        }
        if (firstValidSrc != null) {
            val hdrs = firstValidSrc.effectiveHeaders()
            return ResolvedPlaybackConfig(
                channelId = channel.id,
                serverId = firstValidSrc.id,
                streamUrl = firstValidSrc.effectiveStreamUrl(nowMs),
                audioStreamUrl = firstValidSrc.effectiveAudioUrl(nowMs) ?: channel.audioStreamUrl,
                streamFormat = firstValidSrc.streamType,
                playerType = if (firstValidSrc.streamType.equals("WEB", ignoreCase = true)) "WEB" else "NATIVE",
                headers = hdrs,
                userAgent = hdrs["User-Agent"] ?: firstValidSrc.userAgent ?: channel.userAgent,
                referer = hdrs["Referer"] ?: firstValidSrc.referer ?: channel.referer,
                expiresAtMs = firstValidSrc.resolvedExpiresAtMs,
                fromServer = true
            )
        }
        return ResolvedPlaybackConfig(
            channelId = channel.id,
            streamUrl = channel.streamUrl,
            audioStreamUrl = channel.audioStreamUrl,
            streamFormat = channel.streamFormat,
            playerType = channel.playerType,
            headers = channel.headers,
            userAgent = channel.userAgent,
            referer = channel.referer,
            fromServer = false
        )
    }

    /**
     * Triggered silently when the user taps "Try Again" (or auto-recovery needs fresh tokens).
     * Concurrent callers for the same channel coalesce onto a single in-flight recovery.
     */
    suspend fun recoverPlaybackOnTryAgain(
        channel: LiveChannel,
        failedStreamUrl: String,
        failureReason: String,
        cmsState: CmsLiveChannelsState,
        preferences: LivePlaybackPreferences,
        onGlobalCmsRefreshRequested: () -> Unit = {}
    ): ResolvedPlaybackConfig? {
        val key = "${channel.id}|${channel.name.trim().lowercase(Locale.US)}"
        var isOwner = false
        val deferred = inFlightMutex.withLock {
            val existing = inFlightRecoveries[key]
            if (existing != null && !existing.isCompleted) {
                existing
            } else {
                isOwner = true
                CompletableDeferred<ResolvedPlaybackConfig?>().also {
                    inFlightRecoveries[key] = it
                }
            }
        }

        if (!isOwner) {
            return deferred.await()?.copy(coalesced = true)
        }

        return try {
            val result = performRecovery(
                channel = channel,
                failedStreamUrl = failedStreamUrl,
                failureReason = failureReason,
                cmsState = cmsState,
                preferences = preferences,
                onGlobalCmsRefreshRequested = onGlobalCmsRefreshRequested
            )
            if (result != null) {
                cachedValidPlaybacks[channel.id] = result
            }
            deferred.complete(result)
            result
        } catch (t: Throwable) {
            deferred.complete(null)
            null
        } finally {
            inFlightMutex.withLock {
                inFlightRecoveries.remove(key, deferred)
            }
        }
    }

    private suspend fun performRecovery(
        channel: LiveChannel,
        failedStreamUrl: String,
        failureReason: String,
        cmsState: CmsLiveChannelsState,
        preferences: LivePlaybackPreferences,
        onGlobalCmsRefreshRequested: () -> Unit
    ): ResolvedPlaybackConfig? = withContext(Dispatchers.IO) {
        val cmsChannel = findCmsChannel(channel, cmsState)

        // 1. If backend is configured, attempt shared global refresh on Supabase (works for both CMS & Managed Playlist channels)
        if (businessClient.isConfigured() && (cmsChannel != null || channel.providerId.startsWith("playlist_") || channel.providerId == IptvRepository.CMS_PROVIDER_ID)) {
            val failedServerId = cmsChannel?.sources?.firstOrNull {
                it.streamUrl.trim() == failedStreamUrl.trim() ||
                    it.resolvedUrl?.trim() == failedStreamUrl.trim()
            }?.id

            val payload = JSONObject().apply {
                if (cmsChannel != null) {
                    put("channelId", cmsChannel.id)
                    put("channelKey", cmsChannel.slug)
                } else if (!channel.tvgId.isNullOrBlank()) {
                    put("channelKey", channel.tvgId)
                }
                put("channelName", channel.name)
                if (!failedServerId.isNullOrBlank()) put("failedServerId", failedServerId)
                put("failedStreamUrl", failedStreamUrl)
                put("reason", failureReason.take(180))
                put("forceRefresh", true)
            }

            val remoteRes = businessClient.invokeClientApi(
                action = "refresh_channel_playback",
                payload = payload,
                requireUserToken = false,
                attachOptionalUserToken = true
            ).getOrNull()

            if (remoteRes?.optBoolean("ok", false) == true) {
                val pb = remoteRes.optJSONObject("playback")
                val resolvedUrl = pb?.optString("resolvedUrl")?.trim().orEmpty()
                if (resolvedUrl.isNotBlank()) {
                    val hdrsObj = pb?.optJSONObject("headers")
                    val hdrs = buildMap {
                        if (hdrsObj != null) {
                            val keys = hdrsObj.keys()
                            while (keys.hasNext()) {
                                val k = keys.next()
                                val v = hdrsObj.optString(k)
                                if (v.isNotBlank() && v != "null") put(k, v)
                            }
                        }
                    }
                    val audioUrl = pb?.optString("resolvedAudioUrl")?.takeIf { it.isNotBlank() && it != "null" }
                    val fmt = pb?.optString("streamFormat", channel.streamFormat)?.ifBlank { channel.streamFormat } ?: channel.streamFormat
                    val pType = pb?.optString("playerType", channel.playerType)?.ifBlank { channel.playerType } ?: channel.playerType
                    val expMs = SupabaseBusinessClient.parseIsoEpochMs(pb?.optString("expiresAt"))

                    iptvRepository.markSourceWorking(resolvedUrl)
                    onGlobalCmsRefreshRequested()

                    return@withContext ResolvedPlaybackConfig(
                        channelId = channel.id,
                        serverId = remoteRes.optString("activeServerId").takeIf { it.isNotBlank() && it != "null" },
                        streamUrl = resolvedUrl,
                        audioStreamUrl = audioUrl,
                        streamFormat = fmt,
                        playerType = pType,
                        headers = hdrs,
                        userAgent = hdrs["User-Agent"] ?: channel.userAgent,
                        referer = hdrs["Referer"] ?: channel.referer,
                        expiresAtMs = expMs,
                        fromServer = true,
                        coalesced = pb?.optBoolean("coalesced", false) == true
                    )
                }
            }
        }

        // 2. Local dynamic inspection & multi-server priority fallback (for local M3U / playlists / offline fallback)
        iptvRepository.markSourceFailed(failedStreamUrl, failureReason)

        val candidates = buildList {
            if (cmsChannel != null) {
                cmsChannel.sources
                    .filter { it.isEnabled && it.streamUrl.trim() != failedStreamUrl.trim() }
                    .sortedBy { it.priorityOrder }
                    .forEach { src ->
                        add(
                            CandidateProbe(
                                serverId = src.id,
                                url = src.streamUrl,
                                audioUrl = src.audioUrl,
                                userAgent = src.userAgent ?: channel.userAgent,
                                referer = src.referer ?: channel.referer,
                                headers = src.headers
                            )
                        )
                    }
            }
            iptvRepository.getAlternateSourcesForChannel(channel)
                .filter {
                    it.streamUrl.trim() != failedStreamUrl.trim() &&
                        it.sourceType != "OFFICIAL_LINK" &&
                        it.sourceType != "UNSUPPORTED"
                }
                .forEach { src ->
                    add(
                        CandidateProbe(
                            serverId = src.sourceId,
                            url = src.streamUrl,
                            audioUrl = src.audioStreamUrl,
                            userAgent = src.userAgent ?: channel.userAgent,
                            referer = src.referer ?: channel.referer,
                            headers = channel.headers
                        )
                    )
                }
            // Retry original stream last in case temporary header/redirect token refreshed on origin
            add(
                CandidateProbe(
                    serverId = null,
                    url = failedStreamUrl,
                    audioUrl = channel.audioStreamUrl,
                    userAgent = channel.userAgent,
                    referer = channel.referer,
                    headers = channel.headers
                )
            )
        }.distinctBy { it.url.trim() }

        val defaultUa = preferences.defaultUserAgent.ifBlank { LivePlaybackPreferences.DEFAULT_LIVE_USER_AGENT }
        for (cand in candidates) {
            val resolved = streamResolver.resolveForPlayback(
                streamUrl = cand.url,
                audioStreamUrl = cand.audioUrl,
                userAgent = cand.userAgent?.ifBlank { null } ?: defaultUa,
                referer = cand.referer,
                headers = cand.headers
            )
            when (resolved) {
                is ResolvedLivePlayback.Single -> {
                    val (url, ua, ref, extraHdrs, fmt) = when (val p = resolved.primary) {
                        is LiveStreamResolveResult.PlayableHls -> Tuple5(p.manifestUrl, p.userAgent, p.referer, p.headers, "HLS")
                        is LiveStreamResolveResult.PlayableDash -> Tuple5(p.manifestUrl, p.userAgent, p.referer, p.headers, "DASH")
                        is LiveStreamResolveResult.PlayableDirect -> Tuple5(p.mediaUrl, p.userAgent, p.referer, p.headers, "DIRECT")
                        else -> null
                    } ?: continue
                    iptvRepository.markSourceWorking(cand.url)
                    return@withContext ResolvedPlaybackConfig(
                        channelId = channel.id,
                        serverId = cand.serverId,
                        streamUrl = url,
                        audioStreamUrl = cand.audioUrl,
                        streamFormat = fmt,
                        playerType = "NATIVE",
                        headers = extraHdrs,
                        userAgent = ua,
                        referer = ref,
                        fromServer = false
                    )
                }
                is ResolvedLivePlayback.SplitHlsAudioVideo -> {
                    iptvRepository.markSourceWorking(cand.url)
                    return@withContext ResolvedPlaybackConfig(
                        channelId = channel.id,
                        serverId = cand.serverId,
                        streamUrl = resolved.video.manifestUrl,
                        audioStreamUrl = resolved.audio.manifestUrl,
                        streamFormat = "HLS",
                        playerType = "NATIVE",
                        headers = resolved.video.headers,
                        userAgent = resolved.video.userAgent,
                        referer = resolved.video.referer,
                        fromServer = false
                    )
                }
                is ResolvedLivePlayback.Failed -> continue
            }
        }
        null
    }

    // =========================================================================
    // Admin Sync & Stream Resolver Management API Calls
    // =========================================================================

    suspend fun fetchAdminOverview(): Result<ResolverDashboardOverview> {
        return businessClient.invokeAdminApi("resolver_get_overview").map { json ->
            parseOverview(json.optJSONObject("overview")).also {
                _overview.value = it
            }
        }
    }

    suspend fun refreshAdminServer(serverId: String): Result<ResolverOperationResult> {
        return businessClient.invokeAdminApi(
            "resolver_refresh_server",
            JSONObject().put("serverId", serverId)
        ).map { json ->
            json.optJSONObject("overview")?.let { _overview.value = parseOverview(it) }
            val outcome = json.optJSONObject("outcome")
            val ok = json.optBoolean("ok", false)
            val pb = outcome?.optJSONObject("resolvedPlayback")
            ResolverOperationResult(
                ok = ok,
                message = if (ok) {
                    "Refreshed (${pb?.optString("stream_format", "HLS")})"
                } else {
                    outcome?.optString("error").orEmpty().ifBlank { "Refresh failed" }
                },
                streamFormat = pb?.optString("stream_format").orEmpty(),
                resolvedUrl = pb?.optString("resolved_url").orEmpty(),
                httpStatus = pb?.optInt("http_status"),
                latencyMs = pb?.optInt("latency_ms")
            )
        }
    }

    suspend fun refreshAllAdminServers(): Result<ResolverOperationResult> {
        return businessClient.invokeAdminApi("resolver_refresh_all").map { json ->
            json.optJSONObject("overview")?.let { _overview.value = parseOverview(it) }
            val total = json.optInt("total", 0)
            val succeeded = json.optInt("succeeded", 0)
            val failed = json.optInt("failed", 0)
            ResolverOperationResult(
                ok = true,
                message = "Checked $total servers: $succeeded working, $failed unreachable"
            )
        }
    }

    suspend fun testAdminServer(serverId: String): Result<ResolverOperationResult> {
        return businessClient.invokeAdminApi(
            "resolver_test_server",
            JSONObject().put("serverId", serverId)
        ).map { json ->
            val r = json.optJSONObject("result")
            val ok = r?.optBoolean("ok", false) == true
            ResolverOperationResult(
                ok = ok,
                message = if (ok) {
                    "OK · ${r?.optString("streamFormat")} (${r?.optInt("latencyMs")}ms)"
                } else {
                    r?.optString("failureReason").orEmpty().ifBlank { "Test failed" }
                },
                streamFormat = r?.optString("streamFormat").orEmpty(),
                resolvedUrl = r?.optString("resolvedUrl").orEmpty(),
                httpStatus = r?.optInt("httpStatus"),
                latencyMs = r?.optInt("latencyMs")
            )
        }
    }

    suspend fun updateAdminServerConfig(
        serverId: String,
        priorityOrder: Int? = null,
        isEnabled: Boolean? = null,
        autoFallbackEnabled: Boolean? = null
    ): Result<ResolverDashboardOverview> {
        val payload = JSONObject().put("serverId", serverId).apply {
            if (priorityOrder != null) put("priorityOrder", priorityOrder)
            if (isEnabled != null) put("isEnabled", isEnabled)
            if (autoFallbackEnabled != null) put("autoFallbackEnabled", autoFallbackEnabled)
        }
        return businessClient.invokeAdminApi("resolver_update_server_config", payload).map { json ->
            parseOverview(json.optJSONObject("overview")).also {
                _overview.value = it
            }
        }
    }

    suspend fun recordPlaylistImportSummary(
        playlistId: String?,
        fileName: String,
        totalEntries: Int,
        importedChannels: Int,
        groupedChannels: Int,
        serverVariantsCount: Int,
        duplicateCount: Int,
        rejectedCount: Int
    ): Result<Unit> {
        val payload = JSONObject().apply {
            if (!playlistId.isNullOrBlank()) put("playlistId", playlistId)
            put("fileName", fileName)
            put("totalEntries", totalEntries)
            put("importedChannels", importedChannels)
            put("groupedChannels", groupedChannels)
            put("serverVariantsCount", serverVariantsCount)
            put("duplicateCount", duplicateCount)
            put("rejectedCount", rejectedCount)
        }
        return businessClient.invokeAdminApi("resolver_record_playlist_import", payload).map { }
    }

    private fun findCmsChannel(channel: LiveChannel, cmsState: CmsLiveChannelsState) =
        cmsState.publishedChannels.firstOrNull { c ->
            "cms_${c.id}" == channel.id ||
                c.id == channel.id ||
                (!channel.tvgId.isNullOrBlank() && c.slug.equals(channel.tvgId, ignoreCase = true)) ||
                c.name.equals(channel.name, ignoreCase = true)
        }

    private data class CandidateProbe(
        val serverId: String?,
        val url: String,
        val audioUrl: String?,
        val userAgent: String?,
        val referer: String?,
        val headers: Map<String, String>
    )

    private data class Tuple5<A, B, C, D, E>(val a: A, val b: B, val c: C, val d: D, val e: E)

    companion object {
        fun parseOverview(root: JSONObject?): ResolverDashboardOverview {
            if (root == null) return ResolverDashboardOverview()
            val statsObj = root.optJSONObject("stats")
            val stats = ResolverStatsSummary(
                totalChannels = statsObj?.optInt("totalChannels", 0) ?: 0,
                totalServers = statsObj?.optInt("totalServers", 0) ?: 0,
                workingServers = statsObj?.optInt("workingServers", 0) ?: 0,
                failedServers = statsObj?.optInt("failedServers", 0) ?: 0,
                needingRefresh = statsObj?.optInt("needingRefresh", 0) ?: 0,
                activeJobsCount = statsObj?.optInt("activeJobsCount", 0) ?: 0,
                lastSuccessfulRefreshAt = statsObj?.optString("lastSuccessfulRefreshAt")
                    ?.takeIf { it.isNotBlank() && it != "null" }
            )

            val chArr = root.optJSONArray("channels")
            val channels = buildList {
                if (chArr != null) {
                    for (i in 0 until chArr.length()) {
                        val o = chArr.optJSONObject(i) ?: continue
                        val srvArr = o.optJSONArray("servers")
                        val servers = buildList {
                            if (srvArr != null) {
                                for (j in 0 until srvArr.length()) {
                                    val s = srvArr.optJSONObject(j) ?: continue
                                    val pb = s.optJSONObject("resolved_playback")
                                    val pbHeadersObj = pb?.optJSONObject("headers_json")
                                    add(
                                        ResolverServerItem(
                                            id = s.optString("id"),
                                            channelId = s.optString("channel_id"),
                                            label = s.optString("label", "Server ${j + 1}").ifBlank { "Server ${j + 1}" },
                                            streamUrl = s.optString("stream_url"),
                                            resolvedUrl = pb?.optString("resolved_url")?.takeIf { it.isNotBlank() && it != "null" },
                                            streamType = pb?.optString("stream_format")?.takeIf { it.isNotBlank() && it != "null" }
                                                ?: s.optString("stream_type", "HLS"),
                                            sourceKind = s.optString("source_kind", "WEBPAGE").ifBlank { "WEBPAGE" },
                                            referer = s.optString("referer", "").takeUnless { it == "null" }.orEmpty(),
                                            userAgent = s.optString("user_agent", "").takeUnless { it == "null" }.orEmpty(),
                                            extractedHeadersCount = pbHeadersObj?.length() ?: 0,
                                            priorityOrder = s.optInt("priority_order", j),
                                            isEnabled = s.optBoolean("is_enabled", true),
                                            autoFallbackEnabled = s.optBoolean("auto_fallback_enabled", true),
                                            healthStatus = s.optString("health_status", "UNVERIFIED"),
                                            consecutiveFailures = s.optInt("consecutive_failures", 0),
                                            needsRefresh = s.optBoolean("needs_refresh", false),
                                            lastSuccessAt = s.optString("last_success_at").takeIf { it.isNotBlank() && it != "null" },
                                            lastFailureAt = s.optString("last_failure_at").takeIf { it.isNotBlank() && it != "null" },
                                            lastError = s.optString("last_error").takeIf { it.isNotBlank() && it != "null" },
                                            expiresAt = pb?.optString("expires_at")?.takeIf { it.isNotBlank() && it != "null" },
                                            retryLimit = s.optInt("retry_limit", 3)
                                        )
                                    )
                                }
                            }
                        }.sortedBy { it.priorityOrder }
                        add(
                            ResolverChannelItem(
                                id = o.optString("id"),
                                channelKey = o.optString("channel_key"),
                                name = o.optString("name"),
                                logoUrl = o.optString("logo_url", "").takeUnless { it == "null" }.orEmpty(),
                                categoryName = o.optString("category_name", "Live").takeUnless { it == "null" || it.isBlank() } ?: "Live",
                                isPublished = o.optBoolean("is_published", true),
                                isEnabled = o.optBoolean("is_enabled", true),
                                healthStatus = o.optString("health_status", "UNVERIFIED"),
                                servers = servers
                            )
                        )
                    }
                }
            }

            fun parseHistory(arr: JSONArray?): List<ResolverRefreshHistoryItem> {
                if (arr == null) return emptyList()
                return buildList {
                    for (i in 0 until arr.length()) {
                        val h = arr.optJSONObject(i) ?: continue
                        add(
                            ResolverRefreshHistoryItem(
                                id = h.optString("id"),
                                serverId = h.optString("server_id"),
                                channelId = h.optString("channel_id"),
                                triggerType = h.optString("trigger_type", "USER_RETRY"),
                                adapterName = h.optString("adapter_name", "AUTO"),
                                outcome = h.optString("outcome", "FAILED"),
                                httpStatus = if (h.has("http_status") && !h.isNull("http_status")) h.optInt("http_status") else null,
                                latencyMs = if (h.has("latency_ms") && !h.isNull("latency_ms")) h.optInt("latency_ms") else null,
                                resolvedFormat = h.optString("resolved_format").takeIf { it.isNotBlank() && it != "null" },
                                errorMessage = h.optString("error_message").takeIf { it.isNotBlank() && it != "null" },
                                createdAt = h.optString("created_at")
                            )
                        )
                    }
                }
            }

            val jobsArr = root.optJSONArray("activeJobs")
            val jobs = buildList {
                if (jobsArr != null) {
                    for (i in 0 until jobsArr.length()) {
                        val j = jobsArr.optJSONObject(i) ?: continue
                        add(
                            ResolverRefreshJobItem(
                                id = j.optString("id"),
                                serverId = j.optString("server_id"),
                                channelId = j.optString("channel_id"),
                                status = j.optString("status", "RUNNING"),
                                triggerType = j.optString("trigger_type", "USER_RETRY"),
                                waiterCount = j.optInt("waiter_count", 1),
                                createdAt = j.optString("created_at")
                            )
                        )
                    }
                }
            }

            val playlistsArr = root.optJSONArray("playlists")
            val playlists = buildList {
                if (playlistsArr != null) {
                    for (i in 0 until playlistsArr.length()) {
                        val pl = playlistsArr.optJSONObject(i) ?: continue
                        val id = pl.optString("id").trim()
                        val name = pl.optString("name").trim()
                        if (id.isNotBlank() && name.isNotBlank()) {
                            add(
                                ResolverPlaylistOption(
                                    id = id,
                                    name = name,
                                    category = pl.optString("category", "General").ifBlank { "General" },
                                    channelCount = pl.optInt("channel_count", 0),
                                    isPublished = pl.optBoolean("is_published", true)
                                )
                            )
                        }
                    }
                }
            }

            val catArr = root.optJSONArray("categories")
            val categories = buildList {
                if (catArr != null) {
                    for (i in 0 until catArr.length()) {
                        val c = catArr.optJSONObject(i) ?: continue
                        val id = c.optString("id").trim()
                        val name = c.optString("name").trim()
                        if (id.isNotBlank() && name.isNotBlank()) {
                            add(
                                ResolverCategoryOption(
                                    id = id,
                                    name = name,
                                    slug = c.optString("slug")
                                )
                            )
                        }
                    }
                }
            }

            return ResolverDashboardOverview(
                stats = stats,
                channels = channels,
                activeJobs = jobs,
                recentHistory = parseHistory(root.optJSONArray("recentHistory")),
                recentFailures = parseHistory(root.optJSONArray("recentFailures")),
                playlists = playlists,
                categories = categories
            )
        }
    }
}
