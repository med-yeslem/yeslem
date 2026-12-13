package com.example.live.data.parsers

import com.example.BeyondApplication
import com.example.beyond.business.ManagedPlaylistChannel
import com.example.beyond.business.PlaylistImportPreview
import com.example.beyond.business.PlaylistImportStatus
import com.example.beyond.business.PlaylistPendingEntry
import com.example.beyond.business.PlaylistPlayerType
import com.example.beyond.business.PlaylistRejectedEntry
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import java.net.InetAddress
import java.net.URI
import java.util.Locale

data class SourceInspectionOutcome(
    val url: String,
    val status: PlaylistImportStatus,
    val recommendedPlayerType: PlaylistPlayerType?,
    val detectedFormat: String,
    val reason: String,
    val contentType: String = "",
    val httpStatus: Int? = null
)

/**
 * Safely inspects playlist URLs by checking real HTTP status, Content-Type, and payload signatures
 * (up to 128 KB) rather than rejecting URLs merely because of their extension (such as .html).
 *
 * Security & policy safeguards:
 * - Never executes downloaded JavaScript.
 * - Never spoofs domains/origins or attempts to bypass login, CAPTCHA, DRM, or signed URLs.
 * - Blocks local/private network IP addresses before making outbound HTTP requests.
 */
class PlaylistSourceInspector(
    private val httpClient: OkHttpClient = BeyondApplication.httpClient(
        connectTimeoutSec = 6L,
        readTimeoutSec = 8L
    )
) {
    companion object {
        private const val MAX_INSPECT_BYTES = 128 * 1024L

        private val playerMarkerRegex = Regex(
            """(<video[\s>]|<source[\s>]|<iframe[\s>]|property\s*=\s*["']og:video|jwplayer|videojs|video\.js|hls\.min\.js|hls\.js|plyr|clappr|shaka-player|dash\.all|dplayer|artplayer|flowplayer|\.m3u8|\.mpd)""",
            RegexOption.IGNORE_CASE
        )

        private val iframeTagRegex = Regex(
            """<iframe[^>]+src\s*=\s*["']([^"']+)["']""",
            RegexOption.IGNORE_CASE
        )

        private val accessWallRegex = Regex(
            """(<input[^>]+type\s*=\s*["']password["']|sign\s+in\s+to\s+(?:watch|continue)|log\s*in\s+required|please\s+log\s*in|captcha|cf-challenge|access\s+denied|geo-?blocked|not\s+available\s+in\s+your\s+(?:country|region))""",
            RegexOption.IGNORE_CASE
        )

        private val officialEmbedHosts = setOf(
            "youtube.com", "www.youtube.com", "m.youtube.com", "youtu.be",
            "youtube-nocookie.com", "www.youtube-nocookie.com",
            "player.vimeo.com", "vimeo.com",
            "player.twitch.tv", "twitch.tv", "www.twitch.tv",
            "dailymotion.com", "www.dailymotion.com", "geo.dailymotion.com"
        )

        internal fun isPrivateOrLoopbackHost(host: String): Boolean {
            val clean = host.trim().lowercase(Locale.US)
            if (clean.isBlank()) return true
            if (clean == "localhost" || clean == "127.0.0.1" || clean == "::1" || clean == "0.0.0.0") {
                return true
            }
            if (clean.startsWith("10.") || clean.startsWith("192.168.") || clean.startsWith("169.254.")) {
                return true
            }
            val match172 = Regex("""^172\.(\d{1,3})\.""").find(clean)
            if (match172 != null) {
                val second = match172.groupValues[1].toIntOrNull() ?: 0
                if (second in 16..31) return true
            }
            return false
        }

        internal fun classifyHttpPayload(
            url: String,
            httpStatus: Int,
            contentTypeHeader: String,
            bodyHead: ByteArray
        ): SourceInspectionOutcome {
            val contentType = contentTypeHeader.substringBefore(';').trim().lowercase(Locale.US)
            if (httpStatus == 401 || httpStatus == 403) {
                return SourceInspectionOutcome(
                    url = url,
                    status = PlaylistImportStatus.UNAVAILABLE,
                    recommendedPlayerType = null,
                    detectedFormat = "UNKNOWN",
                    reason = "Access restricted or expired token (HTTP $httpStatus)",
                    contentType = contentType,
                    httpStatus = httpStatus
                )
            }
            if (httpStatus == 404 || httpStatus == 410 || httpStatus >= 500 || httpStatus !in 200..299) {
                return SourceInspectionOutcome(
                    url = url,
                    status = PlaylistImportStatus.UNAVAILABLE,
                    recommendedPlayerType = null,
                    detectedFormat = "UNKNOWN",
                    reason = "Expired or unavailable source (HTTP $httpStatus)",
                    contentType = contentType,
                    httpStatus = httpStatus
                )
            }

            val textHead = bodyHead.toString(Charsets.UTF_8)
            val trimmedHead = textHead.trimStart()
            val lowerHead = trimmedHead.lowercase(Locale.US)
            val lowerPath = runCatching { URI(url).path?.lowercase(Locale.US).orEmpty() }.getOrDefault("")

            // 1. Direct HLS manifest (#EXTM3U) regardless of extension (.html, .php, etc.) or Content-Type
            if (trimmedHead.startsWith("#EXTM3U", ignoreCase = true) ||
                contentType.contains("mpegurl")
            ) {
                return SourceInspectionOutcome(
                    url = url,
                    status = PlaylistImportStatus.DIRECT_STREAM,
                    recommendedPlayerType = PlaylistPlayerType.NATIVE,
                    detectedFormat = "HLS",
                    reason = "Direct HLS stream detected (#EXTM3U)",
                    contentType = contentType,
                    httpStatus = httpStatus
                )
            }

            // 2. Direct MPEG-DASH MPD manifest
            if (contentType.contains("dash+xml") ||
                (lowerHead.contains("<mpd") && (lowerHead.contains("period") || lowerHead.contains("adaptation")))
            ) {
                return SourceInspectionOutcome(
                    url = url,
                    status = PlaylistImportStatus.DIRECT_STREAM,
                    recommendedPlayerType = PlaylistPlayerType.NATIVE,
                    detectedFormat = "DASH",
                    reason = "Direct MPEG-DASH stream detected (<MPD>)",
                    contentType = contentType,
                    httpStatus = httpStatus
                )
            }

            // 3. Direct video/audio binary stream
            if (contentType.startsWith("video/") ||
                contentType.startsWith("audio/") ||
                looksLikeBinaryVideo(bodyHead)
            ) {
                val fmt = when {
                    contentType.startsWith("audio/") ||
                        lowerPath.endsWith(".aac") || lowerPath.endsWith(".mp3") ||
                        lowerPath.endsWith(".m4a") || lowerPath.endsWith(".opus") || lowerPath.endsWith(".ogg") -> "AUDIO"
                    lowerPath.endsWith(".mp4") || contentType.contains("mp4") -> "MP4"
                    else -> "TS"
                }
                return SourceInspectionOutcome(
                    url = url,
                    status = PlaylistImportStatus.DIRECT_STREAM,
                    recommendedPlayerType = PlaylistPlayerType.NATIVE,
                    detectedFormat = fmt,
                    reason = "Direct ${if (fmt == "AUDIO") "audio" else "video"} stream detected (${contentType.ifBlank { fmt }})",
                    contentType = contentType,
                    httpStatus = httpStatus
                )
            }

            // 4. JavaScript resource check
            val isJsContentType = contentType.contains("javascript") || contentType.contains("ecmascript")
            if (isJsContentType || (lowerPath.endsWith(".js") && !lowerHead.contains("<html") && !lowerHead.contains("<!doctype"))) {
                return SourceInspectionOutcome(
                    url = url,
                    status = PlaylistImportStatus.UNSUPPORTED_JS,
                    recommendedPlayerType = null,
                    detectedFormat = "JS",
                    reason = "Unsupported JavaScript resource (${contentType.ifBlank { ".js" }})",
                    contentType = contentType,
                    httpStatus = httpStatus
                )
            }

            // 5. Image, stylesheet, JSON, or unrelated non-playable asset
            if (contentType.startsWith("image/") ||
                contentType == "text/css" ||
                contentType == "application/json" ||
                contentType == "application/pdf" ||
                contentType.startsWith("font/")
            ) {
                return SourceInspectionOutcome(
                    url = url,
                    status = PlaylistImportStatus.UNSUPPORTED_ASSET,
                    recommendedPlayerType = null,
                    detectedFormat = "ASSET",
                    reason = "Images and unrelated files ($contentType)",
                    contentType = contentType,
                    httpStatus = httpStatus
                )
            }

            // 6. Webpage inspection (HTML / XHTML / PHP / extensionless player page)
            val isHtml = contentType.contains("text/html") ||
                contentType.contains("application/xhtml") ||
                lowerHead.startsWith("<!doctype") ||
                lowerHead.startsWith("<html") ||
                lowerHead.contains("<body") ||
                lowerHead.contains("<head")

            if (isHtml) {
                if (accessWallRegex.containsMatchIn(textHead)) {
                    return SourceInspectionOutcome(
                        url = url,
                        status = PlaylistImportStatus.UNSUPPORTED_WEBPAGE,
                        recommendedPlayerType = null,
                        detectedFormat = "HTML",
                        reason = "Unsupported webpage: login wall, access verification, or regional block",
                        contentType = contentType,
                        httpStatus = httpStatus
                    )
                }

                val uriHost = runCatching { URI(url).host?.lowercase(Locale.US).orEmpty() }.getOrDefault("")
                val isOfficialHost = officialEmbedHosts.any { uriHost == it || uriHost.endsWith(".$it") }
                val hasPlayerMarker = playerMarkerRegex.containsMatchIn(textHead)
                val hasVideoIframe = iframeTagRegex.findAll(textHead).any { match ->
                    val src = match.groupValues.getOrNull(1)?.lowercase(Locale.US).orEmpty()
                    src.isNotBlank() &&
                        !src.contains("googletagmanager") &&
                        !src.contains("doubleclick") &&
                        !src.contains("googlesyndication") &&
                        !src.contains("facebook.com/tr")
                }

                return if (hasPlayerMarker || hasVideoIframe || isOfficialHost) {
                    SourceInspectionOutcome(
                        url = url,
                        status = PlaylistImportStatus.SUPPORTED_WEBPAGE,
                        recommendedPlayerType = PlaylistPlayerType.WEB,
                        detectedFormat = "WEB",
                        reason = if (isOfficialHost) {
                            "Official embedded web player detected"
                        } else {
                            "Supported webpage player detected (<video>/<iframe>/player markup)"
                        },
                        contentType = contentType,
                        httpStatus = httpStatus
                    )
                } else {
                    SourceInspectionOutcome(
                        url = url,
                        status = PlaylistImportStatus.UNSUPPORTED_WEBPAGE,
                        recommendedPlayerType = null,
                        detectedFormat = "HTML",
                        reason = "Unsupported webpage source: no embedded video player detected",
                        contentType = contentType,
                        httpStatus = httpStatus
                    )
                }
            }

            return SourceInspectionOutcome(
                url = url,
                status = PlaylistImportStatus.UNSUPPORTED_ASSET,
                recommendedPlayerType = null,
                detectedFormat = "UNKNOWN",
                reason = "Unrecognized non-video response (${contentType.ifBlank { "unknown" }})",
                contentType = contentType,
                httpStatus = httpStatus
            )
        }

        private fun looksLikeBinaryVideo(bytes: ByteArray): Boolean {
            if (bytes.size < 4) return false
            val prefix = bytes.take(32).toByteArray().toString(Charsets.UTF_8).trimStart().lowercase(Locale.US)
            if (prefix.startsWith("<!doctype") || prefix.startsWith("<html") || prefix.startsWith("{")) {
                return false
            }
            if (bytes[0] == 0x47.toByte()) {
                return bytes.size < 189 || bytes[188] == 0x47.toByte() || bytes.size < 376
            }
            if (bytes.size >= 8) {
                val box = String(bytes, 4, 4, Charsets.US_ASCII)
                if (box == "ftyp" || box == "moof" || box == "moov" || box == "styp" || box == "mdat") {
                    return true
                }
            }
            if (bytes[0] == 0x46.toByte() && bytes[1] == 0x4C.toByte() && bytes[2] == 0x56.toByte()) return true
            return false
        }
    }

    suspend fun inspectUrl(rawUrl: String): SourceInspectionOutcome = withContext(Dispatchers.IO) {
        val trimmed = rawUrl.trim()
        val lower = trimmed.lowercase(Locale.US)
        if (lower.startsWith("rtmp://") || lower.startsWith("rtsp://")) {
            return@withContext SourceInspectionOutcome(
                url = trimmed,
                status = PlaylistImportStatus.DIRECT_STREAM,
                recommendedPlayerType = PlaylistPlayerType.NATIVE,
                detectedFormat = if (lower.startsWith("rtmp://")) "RTMP" else "RTSP",
                reason = "Direct live streaming protocol"
            )
        }

        val uri = runCatching { URI(trimmed) }.getOrNull()
        val scheme = uri?.scheme?.lowercase(Locale.US).orEmpty()
        val host = uri?.host?.lowercase(Locale.US).orEmpty()
        if ((scheme != "http" && scheme != "https") || host.isBlank()) {
            return@withContext SourceInspectionOutcome(
                url = trimmed,
                status = PlaylistImportStatus.INVALID_URL,
                recommendedPlayerType = null,
                detectedFormat = "INVALID",
                reason = "Invalid or unsupported URL"
            )
        }

        if (isPrivateOrLoopbackHost(host)) {
            return@withContext SourceInspectionOutcome(
                url = trimmed,
                status = PlaylistImportStatus.INVALID_URL,
                recommendedPlayerType = null,
                detectedFormat = "INVALID",
                reason = "Local or private network URLs cannot be imported"
            )
        }

        // Also resolve DNS cleanly to verify not pointing to loopback/link-local
        val resolvedLoopback = runCatching {
            val addr = InetAddress.getByName(host)
            addr.isLoopbackAddress || addr.isSiteLocalAddress || addr.isLinkLocalAddress
        }.getOrDefault(false)
        if (resolvedLoopback) {
            return@withContext SourceInspectionOutcome(
                url = trimmed,
                status = PlaylistImportStatus.INVALID_URL,
                recommendedPlayerType = null,
                detectedFormat = "INVALID",
                reason = "Local or private network target blocked"
            )
        }

        runCatching {
            val req = Request.Builder()
                .url(trimmed)
                .header("Accept", "*/*")
                .get()
                .build()

            httpClient.newCall(req).execute().use { resp ->
                val contentType = resp.header("Content-Type").orEmpty()
                val status = resp.code
                val headBytes = resp.body?.source()?.let { src ->
                    src.request(MAX_INSPECT_BYTES)
                    val len = minOf(src.buffer.size, MAX_INSPECT_BYTES).toInt()
                    src.buffer.snapshot(len).toByteArray()
                } ?: ByteArray(0)

                classifyHttpPayload(
                    url = resp.request.url.toString(),
                    httpStatus = status,
                    contentTypeHeader = contentType,
                    bodyHead = headBytes
                )
            }
        }.getOrElse { err ->
            SourceInspectionOutcome(
                url = trimmed,
                status = PlaylistImportStatus.UNAVAILABLE,
                recommendedPlayerType = null,
                detectedFormat = "UNAVAILABLE",
                reason = err.message ?: "Expired or unavailable source"
            )
        }
    }

    suspend fun inspectImportPreview(preview: PlaylistImportPreview): PlaylistImportPreview = withContext(Dispatchers.IO) {
        if (preview.pendingInspectionEntries.isEmpty()) return@withContext preview

        val semaphore = Semaphore(5)
        val outcomes = coroutineScope {
            preview.pendingInspectionEntries.map { pending ->
                async {
                    semaphore.withPermit {
                        pending to inspectUrl(pending.channel.streamUrl)
                    }
                }
            }.awaitAll()
        }

        val accepted = preview.parsedChannels.toMutableList()
        val rejected = preview.rejectedEntries.toMutableList()

        outcomes.forEach { (pending, outcome) ->
            if (outcome.status.isImportable && outcome.recommendedPlayerType != null) {
                accepted.add(
                    pending.channel.copy(
                        streamFormat = outcome.detectedFormat,
                        playerType = outcome.recommendedPlayerType.code,
                        importStatus = outcome.status.name,
                        statusReason = outcome.reason,
                        channelOrder = accepted.size
                    )
                )
            } else {
                rejected.add(
                    PlaylistRejectedEntry(
                        lineNumber = pending.lineNumber,
                        channelName = pending.channel.channelName,
                        streamUrl = pending.channel.streamUrl,
                        reason = outcome.reason,
                        status = outcome.status,
                        contentType = outcome.contentType,
                        httpStatus = outcome.httpStatus
                    )
                )
            }
        }

        val reordered = accepted.mapIndexed { idx, ch -> ch.copy(channelOrder = idx) }
        preview.copy(
            parsedChannels = reordered,
            pendingInspectionEntries = emptyList(),
            rejectedEntries = rejected.sortedBy { it.lineNumber },
            detectedCategories = reordered.map { it.category }.distinct().sorted(),
            groupedCandidates = PlaylistImportProcessor.detectServerGroupCandidates(reordered)
        )
    }

    suspend fun inspectChannel(channel: ManagedPlaylistChannel): SourceInspectionOutcome {
        return inspectUrl(channel.streamUrl)
    }
}
