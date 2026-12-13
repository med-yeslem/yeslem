package com.example.beyond.business

import com.example.live.data.api.ArabicSportsCatalog
import com.example.live.data.models.LiveChannel
import org.json.JSONArray
import org.json.JSONObject
import java.net.URLEncoder
import java.util.Locale
import java.util.UUID

enum class PlaylistPlayerType(val code: String, val label: String) {
    NATIVE("NATIVE", "Native Player"),
    WEB("WEB", "Web Player");

    companion object {
        fun fromCode(raw: String?): PlaylistPlayerType {
            return if (raw?.trim()?.equals("WEB", ignoreCase = true) == true) WEB else NATIVE
        }
    }
}

enum class PlaylistImportStatus(val label: String, val isImportable: Boolean) {
    DIRECT_STREAM("Direct stream detected", true),
    SUPPORTED_WEBPAGE("Supported webpage player", true),
    UNSUPPORTED_WEBPAGE("Unsupported webpage", false),
    INVALID_URL("Invalid URL", false),
    UNAVAILABLE("Expired or unavailable source", false),
    UNSUPPORTED_JS("Unsupported JavaScript resource", false),
    UNSUPPORTED_ASSET("Images and unrelated files", false),
    PENDING_INSPECTION("Pending inspection", false);

    companion object {
        fun fromCode(raw: String?): PlaylistImportStatus {
            val clean = raw?.trim()?.uppercase(Locale.US).orEmpty()
            return entries.firstOrNull { it.name == clean } ?: DIRECT_STREAM
        }
    }
}

data class ManagedPlaylist(
    val id: String,
    val name: String,
    val description: String = "",
    val logoUrl: String = "",
    val category: String = "General",
    val isActive: Boolean = true,
    val isPublished: Boolean = false,
    val sourceFileUrl: String = "",
    val relayBaseUrl: String = "",
    val channelCount: Int = 0,
    val createdAt: String = "",
    val updatedAt: String = ""
)

data class ManagedPlaylistChannel(
    val id: String = UUID.randomUUID().toString(),
    val playlistId: String = "",
    val channelName: String,
    val streamUrl: String,
    val audioStreamUrl: String = "",
    val relayUrl: String = "",
    val logoUrl: String = "",
    val category: String = "General",
    val streamFormat: String = "HLS",
    val playerType: String = PlaylistPlayerType.NATIVE.code,
    val importStatus: String = PlaylistImportStatus.DIRECT_STREAM.name,
    val statusReason: String = "",
    val tvgId: String = "",
    val channelOrder: Int = 0,
    val isActive: Boolean = true,
    val referer: String = "",
    val userAgent: String = "",
    val headers: Map<String, String> = emptyMap()
) {
    val resolvedPlayerType: PlaylistPlayerType
        get() = PlaylistPlayerType.fromCode(playerType)

    val resolvedImportStatus: PlaylistImportStatus
        get() = PlaylistImportStatus.fromCode(importStatus)

    val isMixedAudioVideo: Boolean
        get() = audioStreamUrl.isNotBlank()

    fun resolveEffectivePlaybackUrl(playlistRelayBaseUrl: String = ""): String {
        val explicitRelay = relayUrl.trim()
        if (explicitRelay.startsWith("http://", ignoreCase = true) ||
            explicitRelay.startsWith("https://", ignoreCase = true)
        ) {
            return explicitRelay
        }
        val base = playlistRelayBaseUrl.trim()
        if (base.startsWith("http://", ignoreCase = true) ||
            base.startsWith("https://", ignoreCase = true)
        ) {
            val encoded = runCatching { URLEncoder.encode(streamUrl.trim(), "UTF-8") }.getOrDefault(streamUrl.trim())
            return if (base.contains("{url}")) {
                base.replace("{url}", encoded)
            } else {
                val sep = if (base.contains("?")) "&" else "?"
                "${base.trimEnd('/')}${sep}url=$encoded"
            }
        }
        return streamUrl.trim()
    }

    fun toLiveChannel(
        playlistName: String,
        playlistLogoUrl: String = "",
        playlistRelayBaseUrl: String = ""
    ): LiveChannel {
        val resolvedUrl = resolveEffectivePlaybackUrl(playlistRelayBaseUrl)
        val effectiveLogo = logoUrl.trim().ifBlank { playlistLogoUrl.trim() }.ifBlank { null }
        val lowerName = channelName.lowercase(Locale.US)
        val lowerCat = category.lowercase(Locale.US)
        val isSports = lowerCat.contains("sport") || lowerCat.contains("football") ||
            lowerName.contains("sport") || lowerName.contains("bein") ||
            lowerName.contains("ssc") || lowerName.contains("alkass") || lowerName.contains("espn")
        val isFootball = lowerCat.contains("football") || lowerCat.contains("soccer") ||
            lowerName.contains("football") || lowerName.contains("bein") || lowerName.contains("ssc")
        val isArabic = ArabicSportsCatalog.containsArabicScript(channelName) ||
            lowerName.contains("arabic") || lowerName.contains("beinsport") ||
            lowerName.contains("mbc") || lowerName.contains("ssc") || lowerName.contains("alkass")

        return LiveChannel(
            id = "pl_${playlistId.take(8)}_${id.take(12)}",
            providerId = "playlist_$playlistId",
            name = channelName,
            originalName = if (ArabicSportsCatalog.containsArabicScript(channelName)) channelName else null,
            logoUrl = effectiveLogo,
            streamUrl = resolvedUrl,
            audioStreamUrl = audioStreamUrl.trim().ifBlank { null },
            category = category.ifBlank { "General" },
            languageCode = if (isArabic) "ara" else null,
            languageName = if (isArabic) "Arabic" else null,
            streamFormat = streamFormat.ifBlank {
                if (resolvedPlayerType == PlaylistPlayerType.WEB) "WEB" else "HLS"
            },
            sourceRepo = "Playlist: $playlistName",
            playbackStatus = "WORKING",
            isArabic = isArabic,
            tvgId = tvgId.takeIf { it.isNotBlank() },
            isSports = isSports,
            isFootball = isFootball,
            userAgent = userAgent.trim().ifBlank { headers["User-Agent"] },
            referer = referer.trim().ifBlank { headers["Referer"] },
            headers = headers,
            playerType = resolvedPlayerType.code
        )
    }

    companion object {
        fun fromLiveChannel(
            channel: LiveChannel,
            playlistId: String = "",
            fallbackCategory: String = "General",
            channelOrder: Int = 0
        ): ManagedPlaylistChannel {
            val normalizedPlayerType = PlaylistPlayerType.fromCode(channel.playerType).code
            val rawLogo = channel.logoUrl.orEmpty().trim()
            val cleanLogo = if (
                rawLogo.startsWith("http://", ignoreCase = true) ||
                rawLogo.startsWith("https://", ignoreCase = true)
            ) {
                rawLogo
            } else {
                ""
            }
            val cleanFormat = when {
                channel.streamFormat.isNotBlank() -> channel.streamFormat.trim().uppercase(Locale.US)
                normalizedPlayerType == PlaylistPlayerType.WEB.code -> "WEB"
                else -> "HLS"
            }
            val importStatus = if (normalizedPlayerType == PlaylistPlayerType.WEB.code) {
                PlaylistImportStatus.SUPPORTED_WEBPAGE.name
            } else {
                PlaylistImportStatus.DIRECT_STREAM.name
            }
            return ManagedPlaylistChannel(
                id = UUID.randomUUID().toString(),
                playlistId = playlistId,
                channelName = channel.name.trim(),
                streamUrl = channel.streamUrl.trim(),
                audioStreamUrl = channel.audioStreamUrl.orEmpty().trim(),
                logoUrl = cleanLogo,
                category = channel.category.trim().ifBlank { fallbackCategory.ifBlank { "General" } },
                streamFormat = cleanFormat,
                playerType = normalizedPlayerType,
                importStatus = importStatus,
                statusReason = "Added from Live TV (${channel.sourceRepo})",
                tvgId = channel.tvgId.orEmpty().trim(),
                channelOrder = channelOrder,
                isActive = true,
                referer = channel.referer.orEmpty().trim(),
                userAgent = channel.userAgent.orEmpty().trim(),
                headers = channel.headers
            )
        }
    }
}

data class PlaylistRejectedEntry(
    val lineNumber: Int,
    val channelName: String,
    val streamUrl: String,
    val reason: String,
    val status: PlaylistImportStatus = PlaylistImportStatus.UNSUPPORTED_WEBPAGE,
    val contentType: String = "",
    val httpStatus: Int? = null
)

data class PlaylistPendingEntry(
    val lineNumber: Int,
    val channel: ManagedPlaylistChannel
)

data class PlaylistImportPreview(
    val fileName: String = "",
    val rawContent: String = "",
    val parsedChannels: List<ManagedPlaylistChannel> = emptyList(),
    val pendingInspectionEntries: List<PlaylistPendingEntry> = emptyList(),
    val rejectedEntries: List<PlaylistRejectedEntry> = emptyList(),
    val duplicateCount: Int = 0,
    val totalEntriesFound: Int = 0,
    val detectedCategories: List<String> = emptyList(),
    val groupedCandidates: List<com.example.live.data.models.PlaylistImportReviewGroup> = emptyList()
)

data class PlaylistAdminDetail(
    val playlist: ManagedPlaylist,
    val channels: List<ManagedPlaylistChannel>
)

data class PlaylistUploadAssetResult(
    val assetType: String,
    val publicUrl: String = "",
    val storagePath: String = ""
)

data class PlaylistChannelsPage(
    val playlist: ManagedPlaylist? = null,
    val channels: List<ManagedPlaylistChannel> = emptyList(),
    val categories: List<String> = emptyList(),
    val totalCount: Int = 0,
    val hasMore: Boolean = false
)

object PlaylistJsonMapper {

    fun parsePlaylist(obj: JSONObject): ManagedPlaylist {
        return ManagedPlaylist(
            id = obj.optString("id"),
            name = obj.optString("name"),
            description = obj.optString("description", "").takeUnless { it == "null" }.orEmpty(),
            logoUrl = obj.optString("logo_url", "").takeUnless { it == "null" }.orEmpty(),
            category = obj.optString("category", "General").takeUnless { it == "null" || it.isBlank() } ?: "General",
            isActive = obj.optBoolean("is_active", true),
            isPublished = obj.optBoolean("is_published", false),
            sourceFileUrl = obj.optString("source_file_url", "").takeUnless { it == "null" }.orEmpty(),
            relayBaseUrl = obj.optString("relay_base_url", "").takeUnless { it == "null" }.orEmpty(),
            channelCount = obj.optInt("channel_count", 0),
            createdAt = obj.optString("created_at", "").takeUnless { it == "null" }.orEmpty(),
            updatedAt = obj.optString("updated_at", "").takeUnless { it == "null" }.orEmpty()
        )
    }

    fun parsePlaylistList(arr: JSONArray?): List<ManagedPlaylist> {
        if (arr == null) return emptyList()
        return buildList {
            for (i in 0 until arr.length()) {
                arr.optJSONObject(i)?.let { obj ->
                    val pl = parsePlaylist(obj)
                    if (pl.id.isNotBlank() && pl.name.isNotBlank()) add(pl)
                }
            }
        }
    }

    fun serializePlaylistList(playlists: List<ManagedPlaylist>): JSONArray {
        return JSONArray().apply {
            playlists.forEach { pl ->
                put(
                    JSONObject().apply {
                        put("id", pl.id)
                        put("name", pl.name)
                        put("description", pl.description)
                        put("logo_url", pl.logoUrl)
                        put("category", pl.category)
                        put("is_active", pl.isActive)
                        put("is_published", pl.isPublished)
                        put("source_file_url", pl.sourceFileUrl)
                        put("relay_base_url", pl.relayBaseUrl)
                        put("channel_count", pl.channelCount)
                        put("created_at", pl.createdAt)
                        put("updated_at", pl.updatedAt)
                    }
                )
            }
        }
    }

    fun parsePlaylistChannel(obj: JSONObject): ManagedPlaylistChannel {
        val rawPlayerType = obj.optString("player_type", "").ifBlank {
            obj.optString("playerType", "NATIVE")
        }.takeUnless { it == "null" }.orEmpty()
        val normalizedPlayerType = PlaylistPlayerType.fromCode(rawPlayerType).code
        val defaultStatus = if (normalizedPlayerType == PlaylistPlayerType.WEB.code) {
            PlaylistImportStatus.SUPPORTED_WEBPAGE.name
        } else {
            PlaylistImportStatus.DIRECT_STREAM.name
        }
        val importStatus = obj.optString("import_status", "").ifBlank {
            obj.optString("importStatus", defaultStatus)
        }.takeUnless { it == "null" || it.isBlank() } ?: defaultStatus
        val statusReason = obj.optString("status_reason", "").ifBlank {
            obj.optString("statusReason", "")
        }.takeUnless { it == "null" }.orEmpty()

        val audioStreamUrl = obj.optString("audio_stream_url", "").ifBlank {
            obj.optString("audioStreamUrl", "")
        }.takeUnless { it == "null" }.orEmpty()

        val hdrsObj = obj.optJSONObject("headers_json") ?: obj.optJSONObject("headers")
        val hdrsMap = buildMap {
            if (hdrsObj != null) {
                val keys = hdrsObj.keys()
                while (keys.hasNext()) {
                    val k = keys.next()
                    val v = hdrsObj.optString(k)
                    if (v.isNotBlank() && v != "null") put(k, v)
                }
            }
        }
        val parsedReferer = obj.optString("referer", "").takeUnless { it == "null" }.orEmpty()
            .ifBlank { hdrsMap["Referer"].orEmpty() }
        val parsedUa = obj.optString("user_agent", "").takeUnless { it == "null" }.orEmpty()
            .ifBlank { hdrsMap["User-Agent"].orEmpty() }

        return ManagedPlaylistChannel(
            id = obj.optString("id").ifBlank { UUID.randomUUID().toString() },
            playlistId = obj.optString("playlist_id", "").takeUnless { it == "null" }.orEmpty(),
            channelName = obj.optString("channel_name", "").trim(),
            streamUrl = obj.optString("stream_url", "").trim(),
            audioStreamUrl = audioStreamUrl.trim(),
            relayUrl = obj.optString("relay_url", "").takeUnless { it == "null" }.orEmpty(),
            logoUrl = obj.optString("logo_url", "").takeUnless { it == "null" }.orEmpty(),
            category = obj.optString("category", "General").takeUnless { it == "null" || it.isBlank() } ?: "General",
            streamFormat = obj.optString("stream_format", "HLS").takeUnless { it == "null" || it.isBlank() } ?: "HLS",
            playerType = normalizedPlayerType,
            importStatus = importStatus,
            statusReason = statusReason,
            tvgId = obj.optString("tvg_id", "").takeUnless { it == "null" }.orEmpty(),
            channelOrder = obj.optInt("channel_order", 0),
            isActive = obj.optBoolean("is_active", true),
            referer = parsedReferer.trim(),
            userAgent = parsedUa.trim(),
            headers = hdrsMap
        )
    }

    fun parsePlaylistChannelList(arr: JSONArray?): List<ManagedPlaylistChannel> {
        if (arr == null) return emptyList()
        return buildList {
            for (i in 0 until arr.length()) {
                arr.optJSONObject(i)?.let { obj ->
                    val ch = parsePlaylistChannel(obj)
                    if (ch.channelName.isNotBlank() && ch.streamUrl.isNotBlank()) add(ch)
                }
            }
        }.sortedBy { it.channelOrder }
    }

    fun parsePlaylistChannelsPage(json: JSONObject): PlaylistChannelsPage {
        val playlistObj = json.optJSONObject("playlist")
        val playlist = playlistObj?.let { parsePlaylist(it) }
        val channels = parsePlaylistChannelList(json.optJSONArray("channels"))
        val catArr = json.optJSONArray("categories")
        val categories = buildList {
            if (catArr != null) {
                for (i in 0 until catArr.length()) {
                    val cat = catArr.optString(i).trim()
                    if (cat.isNotBlank() && cat != "null") add(cat)
                }
            }
        }
        return PlaylistChannelsPage(
            playlist = playlist,
            channels = channels,
            categories = categories,
            totalCount = json.optInt("totalCount", channels.size),
            hasMore = json.optBoolean("hasMore", false)
        )
    }

    fun serializePlaylistChannelsPage(page: PlaylistChannelsPage): JSONObject {
        return JSONObject().apply {
            page.playlist?.let { pl ->
                put("playlist", serializePlaylistList(listOf(pl)).getJSONObject(0))
            }
            put(
                "channels",
                JSONArray().apply {
                    page.channels.forEach { ch ->
                        put(
                            JSONObject().apply {
                                put("id", ch.id)
                                put("playlist_id", ch.playlistId)
                                put("channel_name", ch.channelName)
                                put("stream_url", ch.streamUrl)
                                put("audio_stream_url", ch.audioStreamUrl)
                                put("relay_url", ch.relayUrl)
                                put("logo_url", ch.logoUrl)
                                put("category", ch.category)
                                put("stream_format", ch.streamFormat)
                                put("player_type", ch.playerType)
                                put("import_status", ch.importStatus)
                                put("status_reason", ch.statusReason)
                                put("tvg_id", ch.tvgId)
                                put("channel_order", ch.channelOrder)
                                put("is_active", ch.isActive)
                                put("referer", ch.referer)
                                put("user_agent", ch.userAgent)
                                if (ch.headers.isNotEmpty()) {
                                    put("headers_json", JSONObject(ch.headers))
                                }
                            }
                        )
                    }
                }
            )
            put("categories", JSONArray(page.categories))
            put("totalCount", page.totalCount)
            put("hasMore", page.hasMore)
        }
    }

    fun serializeSavePlaylistPayload(
        id: String?,
        name: String,
        description: String,
        logoUrl: String,
        category: String,
        isActive: Boolean,
        isPublished: Boolean,
        sourceFileUrl: String,
        relayBaseUrl: String,
        channels: List<ManagedPlaylistChannel>?
    ): JSONObject {
        return JSONObject().apply {
            if (!id.isNullOrBlank()) put("id", id)
            put("name", name.trim())
            put("description", description.trim())
            put("logoUrl", logoUrl.trim())
            put("category", category.trim().ifBlank { "General" })
            put("isActive", isActive)
            put("isPublished", isPublished)
            put("sourceFileUrl", sourceFileUrl.trim())
            put("relayBaseUrl", relayBaseUrl.trim())
            if (channels != null) {
                put(
                    "channels",
                    JSONArray().apply {
                        channels.forEachIndexed { idx, ch ->
                            put(
                                JSONObject().apply {
                                    put("channelName", ch.channelName.trim())
                                    put("streamUrl", ch.streamUrl.trim())
                                    put("audioStreamUrl", ch.audioStreamUrl.trim())
                                    put("relayUrl", ch.relayUrl.trim())
                                    put("logoUrl", ch.logoUrl.trim())
                                    put("category", ch.category.trim().ifBlank { category.ifBlank { "General" } })
                                    put("streamFormat", ch.streamFormat.ifBlank { "HLS" })
                                    put("playerType", ch.resolvedPlayerType.code)
                                    put("importStatus", ch.resolvedImportStatus.name)
                                    put("statusReason", ch.statusReason.trim())
                                    put("tvgId", ch.tvgId.trim())
                                    put("channelOrder", idx)
                                    put("isActive", ch.isActive)
                                }
                            )
                        }
                    }
                )
            }
        }
    }
}

object PlaylistChannelMixer {
    private val audioHints = listOf("audio", "commentary", "voice", "radio", ".aac", ".mp3", ".m4a", ".opus", ".ogg", "صوت", "تعليق")

    fun isLikelyAudioChannel(channel: ManagedPlaylistChannel): Boolean {
        if (channel.streamFormat.equals("AUDIO", ignoreCase = true)) return true
        val combined = "${channel.channelName} ${channel.streamUrl} ${channel.category}".lowercase(Locale.US)
        return audioHints.any { combined.contains(it) }
    }

    /** Returns Pair(videoChannel, audioChannel) using format & naming heuristics. */
    fun assignVideoAndAudio(
        first: ManagedPlaylistChannel,
        second: ManagedPlaylistChannel
    ): Pair<ManagedPlaylistChannel, ManagedPlaylistChannel> {
        val firstIsAudio = isLikelyAudioChannel(first)
        val secondIsAudio = isLikelyAudioChannel(second)
        return when {
            firstIsAudio && !secondIsAudio -> second to first
            else -> first to second
        }
    }

    /**
     * Mixes a separate video channel and audio channel into a single Native Player channel
     * at the video channel's position, removing the standalone audio entry.
     */
    fun mixChannelsIntoList(
        channels: List<ManagedPlaylistChannel>,
        videoChannelId: String,
        audioChannelId: String,
        mergedName: String = ""
    ): List<ManagedPlaylistChannel> {
        if (videoChannelId == audioChannelId) return channels
        val videoCh = channels.firstOrNull { it.id == videoChannelId } ?: return channels
        val audioCh = channels.firstOrNull { it.id == audioChannelId } ?: return channels
        val finalName = mergedName.trim().ifBlank { videoCh.channelName }
        val finalLogo = videoCh.logoUrl.ifBlank { audioCh.logoUrl }
        val mergedChannel = videoCh.copy(
            channelName = finalName,
            streamUrl = videoCh.streamUrl,
            audioStreamUrl = audioCh.streamUrl,
            logoUrl = finalLogo,
            playerType = PlaylistPlayerType.NATIVE.code,
            streamFormat = if (videoCh.streamFormat.equals("AUDIO", ignoreCase = true)) "HLS" else videoCh.streamFormat,
            importStatus = PlaylistImportStatus.DIRECT_STREAM.name,
            statusReason = "Mixed video + audio (${audioCh.channelName})",
            isActive = true
        )
        return buildList {
            channels.forEach { ch ->
                when (ch.id) {
                    videoChannelId -> add(mergedChannel)
                    audioChannelId -> Unit // merged into video channel
                    else -> add(ch)
                }
            }
        }.mapIndexed { idx, item -> item.copy(channelOrder = idx) }
    }
}
