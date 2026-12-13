package com.example.beyond.website

import android.webkit.WebResourceResponse
import com.example.live.data.parsers.PlaylistSourceInspector
import java.io.ByteArrayInputStream
import java.net.URI
import java.util.Locale

object WebsiteAdPopupBlocker {

    private val AD_HOST_MARKERS = setOf(
        "doubleclick.net",
        "googlesyndication.com",
        "googleadservices.com",
        "adservice.google.com",
        "pagead2.googlesyndication.com",
        "adnxs.com",
        "taboola.com",
        "outbrain.com",
        "popads.net",
        "popcash.net",
        "propellerads.com",
        "onclickalgo.com",
        "clickadu.com",
        "exoclick.com",
        "juicyads.com",
        "mgid.com",
        "adsterra.com",
        "highperformanceformat.com",
        "topcreativeformat.com",
        "hilltopads.net",
        "acscdn.com",
        "criteo.com",
        "criteo.net",
        "scorecardresearch.com",
        "quantserve.com",
        "pubmatic.com",
        "rubiconproject.com",
        "openx.net",
        "amazon-adsystem.com",
        "yandex.ru",
        "mc.yandex.ru",
        "adsrvr.org",
        "adroll.com",
        "revcontent.com",
        "zedo.com",
        "trafficjunky.net",
        "bidswitch.net",
        "smartadserver.com",
        "monetag.com",
        "alwingulla.com"
    )

    private val AD_PATH_MARKERS = listOf(
        "/ads/",
        "/adserver",
        "/adsystem",
        "/popunder",
        "/popup.",
        "/pagead/",
        "adsbygoogle",
        "/prebid",
        "/vast.",
        "/vmap.",
        "/banner_ad",
        "/sponsored/"
    )

    private val POPUP_HOST_MARKERS = setOf(
        "popads.net",
        "popcash.net",
        "propellerads.com",
        "onclickalgo.com",
        "clickadu.com",
        "adsterra.com",
        "highperformanceformat.com",
        "topcreativeformat.com",
        "hilltopads.net",
        "acscdn.com",
        "monetag.com",
        "alwingulla.com",
        "go.onclasrv.com",
        "syndication.realsrv.com",
        "a.magsrv.com"
    )

    private val ESSENTIAL_MEDIA_EXTS = listOf(
        ".m3u8",
        ".mpd",
        ".ts",
        ".m4s",
        ".mp4",
        ".webm",
        ".aac",
        ".mp3",
        ".m4a",
        ".vtt",
        ".srt",
        ".key"
    )

    fun validateWebsiteUrl(rawUrl: String): String? {
        val clean = rawUrl.trim()
        if (clean.isBlank()) return "Website URL cannot be empty"
        val uri = runCatching { URI(clean) }.getOrNull() ?: return "Malformed website URL"
        val scheme = uri.scheme?.lowercase(Locale.US).orEmpty()
        val host = uri.host?.lowercase(Locale.US).orEmpty()
        if ((scheme != "http" && scheme != "https") || host.isBlank()) {
            return "Website URL must start with http:// or https://"
        }
        if (!uri.userInfo.isNullOrBlank()) {
            return "URLs with embedded credentials are not allowed"
        }
        if (PlaylistSourceInspector.isPrivateOrLoopbackHost(host)) {
            return "Local or private network URLs are blocked"
        }
        return null
    }

    fun extractHost(rawUrl: String): String {
        return runCatching {
            URI(rawUrl.trim()).host?.lowercase(Locale.US).orEmpty()
        }.getOrDefault("")
    }

    fun isSameOrRelatedHost(candidateHost: String, originHost: String): Boolean {
        val a = candidateHost.trim().lowercase(Locale.US)
        val b = originHost.trim().lowercase(Locale.US)
        if (a.isBlank() || b.isBlank()) return false
        if (a == b) return true
        if (a.endsWith(".$b") || b.endsWith(".$a")) return true
        val rootA = a.split('.').takeLast(2).joinToString(".")
        val rootB = b.split('.').takeLast(2).joinToString(".")
        return rootA.isNotBlank() && rootA == rootB
    }

    fun isEssentialMediaUrl(url: String): Boolean {
        val lower = url.trim().lowercase(Locale.US)
        if (lower.startsWith("blob:")) return true
        val path = runCatching { URI(lower).path.orEmpty() }.getOrDefault(lower)
        if (ESSENTIAL_MEDIA_EXTS.any { ext -> path.endsWith(ext) || lower.contains("$ext?") }) {
            return true
        }
        return lower.contains("/hls/") || lower.contains("/dash/") || lower.contains("playlist.m3u8")
    }

    fun shouldBlockRequest(
        url: String,
        originHost: String,
        adBlockEnabled: Boolean,
        popupBlockEnabled: Boolean
    ): Boolean {
        val clean = url.trim()
        if (clean.isBlank()) return false
        val lower = clean.lowercase(Locale.US)
        val scheme = runCatching { URI(clean).scheme?.lowercase(Locale.US).orEmpty() }.getOrDefault("")
        if (scheme == "javascript" || scheme == "file" || scheme == "content") return true

        val host = extractHost(clean)
        if (host.isNotBlank() && PlaylistSourceInspector.isPrivateOrLoopbackHost(host)) {
            return true
        }

        // Preserve stream manifests, media segments, and player assets
        if (isEssentialMediaUrl(clean) &&
            !POPUP_HOST_MARKERS.any { marker -> host == marker || host.endsWith(".$marker") }
        ) {
            return false
        }

        if (popupBlockEnabled && host.isNotBlank()) {
            if (POPUP_HOST_MARKERS.any { marker -> host == marker || host.endsWith(".$marker") }) {
                return true
            }
            if (lower.contains("popunder") || lower.contains("/pop/") || lower.contains("open_ad=")) {
                return true
            }
        }

        if (adBlockEnabled) {
            if (host.isNotBlank() && AD_HOST_MARKERS.any { marker -> host == marker || host.endsWith(".$marker") }) {
                return true
            }
            // Only apply path heuristics on third-party requests or obvious ad script names
            val path = runCatching { URI(lower).path.orEmpty() }.getOrDefault(lower)
            val isThirdParty = host.isNotBlank() && originHost.isNotBlank() && !isSameOrRelatedHost(host, originHost)
            if (AD_PATH_MARKERS.any { marker -> path.contains(marker) } &&
                (isThirdParty || path.contains("adsbygoogle") || path.contains("/adserver") || path.contains("/popunder"))
            ) {
                return true
            }
        }

        return false
    }

    fun shouldOverrideNavigation(
        targetUrl: String,
        originHost: String,
        isForMainFrame: Boolean,
        isRedirect: Boolean,
        popupBlockEnabled: Boolean
    ): Boolean {
        val clean = targetUrl.trim()
        val uri = runCatching { URI(clean) }.getOrNull() ?: return true
        val scheme = uri.scheme?.lowercase(Locale.US).orEmpty()
        val host = uri.host?.lowercase(Locale.US).orEmpty()
        if ((scheme != "http" && scheme != "https") || host.isBlank()) {
            return true
        }
        if (PlaylistSourceInspector.isPrivateOrLoopbackHost(host)) {
            return true
        }
        if (popupBlockEnabled) {
            if (POPUP_HOST_MARKERS.any { marker -> host == marker || host.endsWith(".$marker") }) {
                return true
            }
            if (isForMainFrame && originHost.isNotBlank() && !isSameOrRelatedHost(host, originHost) && !isRedirect) {
                // Block unexpected off-site popups / redirects in the main frame
                return true
            }
        }
        return false
    }

    fun emptyBlockedResponse(): WebResourceResponse {
        return WebResourceResponse(
            "text/plain",
            "utf-8",
            200,
            "Blocked by Beyond",
            mapOf("Cache-Control" to "no-store"),
            ByteArrayInputStream(ByteArray(0))
        )
    }
}
