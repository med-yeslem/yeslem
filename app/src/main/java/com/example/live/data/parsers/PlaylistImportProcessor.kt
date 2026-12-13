package com.example.live.data.parsers

import com.example.beyond.business.ManagedPlaylistChannel
import com.example.beyond.business.PlaylistImportPreview
import com.example.beyond.business.PlaylistImportStatus
import com.example.beyond.business.PlaylistPendingEntry
import com.example.beyond.business.PlaylistPlayerType
import com.example.beyond.business.PlaylistRejectedEntry
import com.example.live.data.api.ArabicSportsCatalog
import com.example.live.data.models.PlaylistImportReviewGroup
import com.example.live.data.models.PlaylistServerVariantCandidate
import java.io.BufferedReader
import java.io.InputStream
import java.io.InputStreamReader
import java.net.URI
import java.util.Locale
import java.util.UUID

object PlaylistImportProcessor {

    private val attrRegex = Regex("""([a-zA-Z0-9_-]+)="([^"]*)"""")

    private val obviousAssetExtensions = listOf(
        ".css", ".json", ".png", ".jpg", ".jpeg", ".webp", ".svg", ".gif", ".ico", ".pdf"
    )

    private val directStreamExtensions = listOf(
        ".m3u8", ".mpd", ".ts", ".mp4", ".m4s", ".flv", ".aac", ".mp3", ".m4a", ".opus", ".ogg"
    )

    private val officialEmbedHosts = setOf(
        "youtube.com", "www.youtube.com", "m.youtube.com", "youtu.be",
        "youtube-nocookie.com", "www.youtube-nocookie.com",
        "twitch.tv", "www.twitch.tv", "player.twitch.tv",
        "dailymotion.com", "www.dailymotion.com", "geo.dailymotion.com",
        "vimeo.com", "www.vimeo.com", "player.vimeo.com"
    )

    fun parseStream(
        inputStream: InputStream,
        fileName: String = "playlist.m3u",
        defaultCategory: String = "General"
    ): PlaylistImportPreview {
        val text = BufferedReader(InputStreamReader(inputStream, Charsets.UTF_8)).readText()
        return processText(content = text, fileName = fileName, defaultCategory = defaultCategory)
    }

    fun processText(
        content: String,
        fileName: String = "playlist.m3u",
        defaultCategory: String = "General"
    ): PlaylistImportPreview {
        val parsed = mutableListOf<ManagedPlaylistChannel>()
        val pendingInspection = mutableListOf<PlaylistPendingEntry>()
        val rejected = mutableListOf<PlaylistRejectedEntry>()
        val seenUrls = HashSet<String>()
        var duplicateCount = 0
        var totalEntriesFound = 0

        var pendingName: String? = null
        var pendingTvgName: String? = null
        var pendingTvgId: String? = null
        var pendingLogo: String? = null
        var pendingGroup: String? = null
        var pendingReferer: String? = null
        var pendingUserAgent: String? = null

        val lines = content.lineSequence().toList()
        lines.forEachIndexed { idx, rawLine ->
            val lineNumber = idx + 1
            val line = rawLine.trim()
            if (line.isEmpty()) return@forEachIndexed

            when {
                line.startsWith("#EXTM3U", ignoreCase = true) -> Unit
                line.startsWith("#EXTINF:", ignoreCase = true) -> {
                    pendingName = null
                    pendingTvgName = null
                    pendingTvgId = null
                    pendingLogo = null
                    pendingGroup = null
                    pendingReferer = null
                    pendingUserAgent = null

                    val commaIndex = findMetadataCommaIndex(line)
                    val metaPart = if (commaIndex >= 0) line.substring(0, commaIndex) else line
                    val titlePart = if (commaIndex >= 0) line.substring(commaIndex + 1).trim() else ""

                    val attrs = mutableMapOf<String, String>()
                    attrRegex.findAll(metaPart).forEach { m ->
                        attrs[m.groupValues[1].lowercase(Locale.US)] = m.groupValues[2].trim()
                    }
                    pendingTvgId = attrs["tvg-id"]?.takeIf { it.isNotBlank() }
                    pendingLogo = attrs["tvg-logo"]?.takeIf { it.isNotBlank() }
                    pendingGroup = attrs["group-title"]?.takeIf { it.isNotBlank() }
                    pendingTvgName = attrs["tvg-name"]?.takeIf { it.isNotBlank() }
                    pendingName = titlePart.takeIf { it.isNotBlank() } ?: pendingTvgName
                }
                line.startsWith("#EXTVLCOPT:", ignoreCase = true) -> {
                    val opt = line.substringAfter(':').trim()
                    val eqIdx = opt.indexOf('=')
                    if (eqIdx > 0) {
                        val k = opt.substring(0, eqIdx).trim().lowercase(Locale.US)
                        val v = opt.substring(eqIdx + 1).trim()
                        when (k) {
                            "http-referrer", "http-referer" -> if (v.isNotBlank()) pendingReferer = v
                            "http-user-agent" -> if (v.isNotBlank()) pendingUserAgent = v
                        }
                    }
                }
                line.startsWith("#EXTGRP:", ignoreCase = true) -> {
                    val grp = line.substringAfter(':').trim()
                    if (grp.isNotBlank()) pendingGroup = grp
                }
                line.startsWith("#") -> Unit
                else -> {
                    totalEntriesFound++
                    val pipeIdx = line.indexOf('|')
                    val cleanUrl = (if (pipeIdx >= 0) line.substring(0, pipeIdx) else line).trim()
                    if (pipeIdx >= 0) {
                        val pipePart = line.substring(pipeIdx + 1)
                        pipePart.split('&').forEach { kv ->
                            val eq = kv.indexOf('=')
                            if (eq > 0) {
                                val k = kv.substring(0, eq).trim().lowercase(Locale.US)
                                val v = kv.substring(eq + 1).trim()
                                when (k) {
                                    "referer", "referrer" -> if (pendingReferer.isNullOrBlank() && v.isNotBlank()) pendingReferer = v
                                    "user-agent", "useragent" -> if (pendingUserAgent.isNullOrBlank() && v.isNotBlank()) pendingUserAgent = v
                                }
                            }
                        }
                    }
                    val candidateName = (pendingName ?: pendingTvgName ?: "Channel ${totalEntriesFound}").trim()

                    val explicitGroup = pendingGroup?.trim()?.takeIf {
                        it.isNotBlank() && !it.equals("Undefined", ignoreCase = true)
                    }
                    val resolvedCategory = explicitGroup ?: ArabicSportsCatalog.inferChannelCategory(
                        name = candidateName,
                        rawCategory = defaultCategory.ifBlank { "General" },
                        isSports = M3uParser.looksLikeSports(defaultCategory, candidateName),
                        isFootball = M3uParser.looksLikeFootball(defaultCategory, candidateName)
                    ).ifBlank { defaultCategory.ifBlank { "General" } }

                    val headerNote = buildList {
                        if (!pendingReferer.isNullOrBlank()) add("Referer: $pendingReferer")
                        if (!pendingUserAgent.isNullOrBlank()) add("UA attached")
                    }.joinToString(" · ")

                    val normalizedUrl = normalizeStreamUrl(cleanUrl)
                    if (!seenUrls.add(normalizedUrl)) {
                        duplicateCount++
                    } else {
                        val classification = validateStaticUrlCandidate(cleanUrl)
                        val reasonWithHeaders = if (headerNote.isNotBlank()) {
                            "${classification.reason} ($headerNote)"
                        } else {
                            classification.reason
                        }
                        when {
                            classification.needsHttpInspection -> {
                                val candidateChannel = ManagedPlaylistChannel(
                                    id = UUID.randomUUID().toString(),
                                    channelName = candidateName,
                                    streamUrl = cleanUrl,
                                    logoUrl = sanitizeLogoUrl(pendingLogo),
                                    category = resolvedCategory,
                                    streamFormat = classification.format,
                                    playerType = classification.recommendedPlayerType?.code ?: PlaylistPlayerType.WEB.code,
                                    importStatus = PlaylistImportStatus.PENDING_INSPECTION.name,
                                    statusReason = reasonWithHeaders,
                                    tvgId = pendingTvgId.orEmpty(),
                                    channelOrder = parsed.size + pendingInspection.size,
                                    isActive = true
                                )
                                pendingInspection.add(
                                    PlaylistPendingEntry(
                                        lineNumber = lineNumber,
                                        channel = candidateChannel
                                    )
                                )
                            }
                            !classification.isValid -> {
                                rejected.add(
                                    PlaylistRejectedEntry(
                                        lineNumber = lineNumber,
                                        channelName = candidateName,
                                        streamUrl = cleanUrl,
                                        reason = reasonWithHeaders,
                                        status = classification.status
                                    )
                                )
                            }
                            else -> {
                                parsed.add(
                                    ManagedPlaylistChannel(
                                        id = UUID.randomUUID().toString(),
                                        channelName = candidateName,
                                        streamUrl = cleanUrl,
                                        logoUrl = sanitizeLogoUrl(pendingLogo),
                                        category = resolvedCategory,
                                        streamFormat = classification.format,
                                        playerType = classification.recommendedPlayerType?.code ?: PlaylistPlayerType.NATIVE.code,
                                        importStatus = classification.status.name,
                                        statusReason = reasonWithHeaders,
                                        tvgId = pendingTvgId.orEmpty(),
                                        channelOrder = parsed.size,
                                        isActive = true
                                    )
                                )
                            }
                        }
                    }

                    pendingName = null
                    pendingTvgName = null
                    pendingTvgId = null
                    pendingLogo = null
                    pendingGroup = null
                    pendingReferer = null
                    pendingUserAgent = null
                }
            }
        }

        val categories = (parsed.map { it.category } + pendingInspection.map { it.channel.category })
            .distinct()
            .sorted()
        val groupedCandidates = detectServerGroupCandidates(parsed)
        return PlaylistImportPreview(
            fileName = fileName,
            rawContent = content,
            parsedChannels = parsed,
            pendingInspectionEntries = pendingInspection,
            rejectedEntries = rejected,
            duplicateCount = duplicateCount,
            totalEntriesFound = totalEntriesFound,
            detectedCategories = categories,
            groupedCandidates = groupedCandidates
        )
    }

    private val trailingVariantSuffixRegex = Regex(
        """(?:\s*[-–|:]?\s*(?:\[(?:backup|server\s*\d*|srv\s*\d*|mirror\s*\d*|hd|fhd|sd|uhd|4k|main|primary|vip)\]|\((?:backup|server\s*\d*|srv\s*\d*|mirror\s*\d*|hd|fhd|sd|uhd|4k|1080p|720p|main|primary)\)|(?:server|srv|mirror|source|link|bk|backup)\s*#?\d*|#\d+|\b(?:fhd|uhd|4k|hd|sd|1080p|720p)\b))+$""",
        RegexOption.IGNORE_CASE
    )
    private val serverParamRegex = Regex("""[?&]server=([^&]+)""", RegexOption.IGNORE_CASE)
    private val liveGroupParamRegex = Regex("""[?&](?:live|channel|ch|stream)=([^&]+)""", RegexOption.IGNORE_CASE)

    fun normalizeChannelGroupBase(rawName: String): String {
        var clean = rawName.trim()
        repeat(3) {
            val next = clean.replace(trailingVariantSuffixRegex, "").trim()
            if (next.isBlank() || next == clean) return@repeat
            clean = next
        }
        return clean.replace(Regex("""\s+"""), " ")
            .trim(' ', '-', '_', '|', ':')
            .lowercase(Locale.US)
    }

    fun detectServerGroupCandidates(channels: List<ManagedPlaylistChannel>): List<PlaylistImportReviewGroup> {
        if (channels.size < 2) return emptyList()
        val bucketed = LinkedHashMap<String, MutableList<ManagedPlaylistChannel>>()
        channels.forEach { ch ->
            val urlKey = runCatching {
                val uri = URI(ch.streamUrl.trim())
                val host = uri.host?.lowercase(Locale.US).orEmpty()
                val path = uri.path.orEmpty()
                val q = uri.rawQuery.orEmpty()
                val liveMatch = liveGroupParamRegex.find(ch.streamUrl)
                val srvMatch = serverParamRegex.find(ch.streamUrl)
                if (host.isNotBlank() && liveMatch != null && srvMatch != null) {
                    "url:$host$path?live=${liveMatch.groupValues[1].lowercase(Locale.US)}"
                } else {
                    null
                }
            }.getOrNull()

            val normName = normalizeChannelGroupBase(ch.channelName)
            val groupKey = urlKey ?: if (normName.isNotBlank()) "name:$normName" else "id:${ch.id}"
            bucketed.getOrPut(groupKey) { mutableListOf() }.add(ch)
        }

        return bucketed.entries.mapNotNull { (key, list) ->
            if (list.size < 2) return@mapNotNull null
            val first = list.first()
            val cleanBase = first.channelName
                .replace(trailingVariantSuffixRegex, "")
                .trim(' ', '-', '_', '|', ':')
                .ifBlank { first.channelName }

            val variants = list.mapIndexed { idx, variant ->
                val srvNum = serverParamRegex.find(variant.streamUrl)?.groupValues?.getOrNull(1)
                val extractedLabel = when {
                    !srvNum.isNullOrBlank() -> "Server $srvNum"
                    variant.channelName.contains("backup", ignoreCase = true) -> "Backup ${idx + 1}"
                    else -> "Server ${idx + 1}"
                }
                PlaylistServerVariantCandidate(
                    channel = variant,
                    serverLabel = extractedLabel,
                    priorityOrder = idx,
                    selectedForMerge = true
                )
            }
            PlaylistImportReviewGroup(
                normalizedBaseName = key,
                suggestedChannelName = cleanBase,
                category = first.category.ifBlank { "General" },
                logoUrl = list.firstOrNull { it.logoUrl.isNotBlank() }?.logoUrl.orEmpty(),
                variants = variants,
                mergeEnabled = true
            )
        }
    }

    data class StreamValidationResult(
        val isValid: Boolean,
        val needsHttpInspection: Boolean = false,
        val status: PlaylistImportStatus = PlaylistImportStatus.DIRECT_STREAM,
        val recommendedPlayerType: PlaylistPlayerType? = PlaylistPlayerType.NATIVE,
        val format: String = "HLS",
        val reason: String = ""
    )

    fun validateStaticUrlCandidate(rawUrl: String): StreamValidationResult {
        val trimmed = rawUrl.trim()
        if (trimmed.isBlank()) {
            return StreamValidationResult(
                isValid = false,
                status = PlaylistImportStatus.INVALID_URL,
                recommendedPlayerType = null,
                format = "INVALID",
                reason = "Empty stream URL"
            )
        }
        val lower = trimmed.lowercase(Locale.US)
        if (lower.startsWith("official://")) {
            return StreamValidationResult(
                isValid = false,
                status = PlaylistImportStatus.UNSUPPORTED_WEBPAGE,
                recommendedPlayerType = null,
                format = "OFFICIAL",
                reason = "Metadata-only official:// link without playable stream"
            )
        }
        if (lower.startsWith("rtmp://") || lower.startsWith("rtsp://")) {
            return StreamValidationResult(
                isValid = true,
                status = PlaylistImportStatus.DIRECT_STREAM,
                recommendedPlayerType = PlaylistPlayerType.NATIVE,
                format = if (lower.startsWith("rtmp://")) "RTMP" else "RTSP",
                reason = "Direct live streaming protocol"
            )
        }
        if (!lower.startsWith("http://") && !lower.startsWith("https://")) {
            return StreamValidationResult(
                isValid = false,
                status = PlaylistImportStatus.INVALID_URL,
                recommendedPlayerType = null,
                format = "INVALID",
                reason = "Unsupported protocol scheme"
            )
        }

        val uri = runCatching { URI(trimmed) }.getOrNull()
        val host = uri?.host?.lowercase(Locale.US).orEmpty()
        if (uri == null || host.isBlank()) {
            return StreamValidationResult(
                isValid = false,
                status = PlaylistImportStatus.INVALID_URL,
                recommendedPlayerType = null,
                format = "INVALID",
                reason = "Malformed URL or missing host"
            )
        }
        if (PlaylistSourceInspector.isPrivateOrLoopbackHost(host)) {
            return StreamValidationResult(
                isValid = false,
                status = PlaylistImportStatus.INVALID_URL,
                recommendedPlayerType = null,
                format = "INVALID",
                reason = "Local or private network URL is not allowed"
            )
        }

        val path = uri.path?.lowercase(Locale.US).orEmpty()
        if (obviousAssetExtensions.any { path.endsWith(it) }) {
            return StreamValidationResult(
                isValid = false,
                status = PlaylistImportStatus.UNSUPPORTED_ASSET,
                recommendedPlayerType = null,
                format = "ASSET",
                reason = "Image, stylesheet, JSON, or static document is not a stream"
            )
        }

        if (directStreamExtensions.any { path.endsWith(it) } ||
            lower.contains("format=mpd") ||
            lower.contains("/dash/")
        ) {
            val fmt = when {
                path.endsWith(".mpd") || lower.contains("format=mpd") || lower.contains("/dash/") -> "DASH"
                path.endsWith(".ts") -> "TS"
                path.endsWith(".mp4") || path.endsWith(".m4s") -> "MP4"
                path.endsWith(".aac") || path.endsWith(".mp3") || path.endsWith(".m4a") ||
                    path.endsWith(".opus") || path.endsWith(".ogg") -> "AUDIO"
                else -> "HLS"
            }
            return StreamValidationResult(
                isValid = true,
                status = PlaylistImportStatus.DIRECT_STREAM,
                recommendedPlayerType = PlaylistPlayerType.NATIVE,
                format = fmt,
                reason = "Direct $fmt stream detected"
            )
        }

        if (officialEmbedHosts.any { host == it || host.endsWith(".$it") }) {
            return StreamValidationResult(
                isValid = true,
                status = PlaylistImportStatus.SUPPORTED_WEBPAGE,
                recommendedPlayerType = PlaylistPlayerType.WEB,
                format = "WEB",
                reason = "Official embedded web player detected"
            )
        }

        if (path.endsWith(".js") || path.endsWith(".mjs")) {
            return StreamValidationResult(
                isValid = false,
                needsHttpInspection = true,
                status = PlaylistImportStatus.PENDING_INSPECTION,
                recommendedPlayerType = null,
                format = "JS",
                reason = "Verifying HTTP Content-Type (.js resource)"
            )
        }

        // Do NOT reject .html, .htm, .php, .asp, .aspx, .jsp, or extensionless URLs by extension alone!
        // Queue them for live HTTP response & Content-Type inspection.
        return StreamValidationResult(
            isValid = false,
            needsHttpInspection = true,
            status = PlaylistImportStatus.PENDING_INSPECTION,
            recommendedPlayerType = PlaylistPlayerType.WEB,
            format = "WEB",
            reason = "Inspecting webpage / stream response..."
        )
    }

    private fun normalizeStreamUrl(url: String): String {
        return url.trim().trimEnd('/').lowercase(Locale.US)
    }

    private fun sanitizeLogoUrl(raw: String?): String {
        val clean = raw?.trim().orEmpty()
        return if (clean.startsWith("http://", ignoreCase = true) || clean.startsWith("https://", ignoreCase = true)) {
            clean
        } else {
            ""
        }
    }

    private fun findMetadataCommaIndex(line: String): Int {
        var inQuotes = false
        for (i in line.indices) {
            val ch = line[i]
            if (ch == '"') inQuotes = !inQuotes
            else if (ch == ',' && !inQuotes) return i
        }
        return -1
    }
}
