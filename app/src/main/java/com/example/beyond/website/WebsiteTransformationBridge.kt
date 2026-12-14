package com.example.beyond.website

import com.example.live.data.api.ArabicSportsCatalog
import com.example.live.data.models.LiveChannel
import com.example.live.data.parsers.PlaylistSourceInspector
import org.json.JSONArray
import org.json.JSONObject
import java.net.URI
import java.util.Locale

data class WebsiteCategoryItem(
    val id: String,
    val name: String,
    val channelCount: Int = 0
)

data class WebsiteChannelItem(
    val id: String,
    val name: String,
    val category: String = "Live Channels",
    val logoUrl: String = "",
    val streamUrl: String = "",
    val pageUrl: String = "",
    val headers: Map<String, String> = emptyMap(),
    val isLive: Boolean = true,
    val actionSelector: String = "",
    val preferWebPlayer: Boolean = false
) {
    fun toLiveChannel(
        portalName: String = "",
        originUrl: String = ""
    ): LiveChannel {
        val candidateStream = streamUrl.trim().ifBlank { pageUrl.trim() }
        val lower = candidateStream.lowercase(Locale.US)
        val isDirectMedia = !preferWebPlayer && (
            lower.contains(".m3u8") ||
                lower.contains(".mpd") ||
                lower.contains(".mp4") ||
                lower.contains(".ts") ||
                lower.contains(".aac") ||
                lower.startsWith("rtmp://") ||
                lower.startsWith("rtsp://")
            )
        val detectedFormat = when {
            !isDirectMedia -> "WEB"
            lower.contains(".mpd") || lower.contains("/dash/") -> "DASH"
            lower.contains(".mp4") -> "MP4"
            lower.contains(".ts") -> "TS"
            lower.contains(".aac") -> "AUDIO"
            else -> "HLS"
        }
        val effectiveHeaders = buildMap {
            putAll(headers)
            if (!containsKey("Referer") && originUrl.isNotBlank()) {
                put("Referer", originUrl)
            }
        }
        return LiveChannel(
            id = "web_${id.ifBlank { name.lowercase(Locale.US).replace(Regex("[^a-z0-9]+"), "_") }}",
            providerId = "website_integration",
            name = name,
            logoUrl = logoUrl.takeIf { it.isNotBlank() },
            streamUrl = candidateStream,
            category = category.ifBlank { "Live Channels" },
            streamFormat = detectedFormat,
            sourceRepo = portalName.ifBlank { "Website Live" },
            playbackStatus = ArabicSportsCatalog.STATUS_WORKING,
            isSports = category.contains("sport", ignoreCase = true) ||
                category.contains("football", ignoreCase = true) ||
                name.contains("sport", ignoreCase = true),
            isFootball = category.contains("football", ignoreCase = true) ||
                name.contains("football", ignoreCase = true) ||
                name.contains("soccer", ignoreCase = true),
            userAgent = effectiveHeaders["User-Agent"],
            referer = effectiveHeaders["Referer"],
            headers = effectiveHeaders,
            playerType = if (isDirectMedia) "NATIVE" else "WEB"
        )
    }
}

enum class WebsiteEnginePhase {
    IDLE,
    LOADING,
    FG_CODE_REQUIRED,
    READY,
    RESOLVING_CHANNEL,
    ERROR
}

enum class WebsitePortalViewMode {
    PORTAL,
    BEYOND_CARDS
}

data class WebsiteExtractedCatalog(
    val siteTitle: String = "",
    val categories: List<WebsiteCategoryItem> = emptyList(),
    val channels: List<WebsiteChannelItem> = emptyList(),
    val hasFgCodeInput: Boolean = false,
    val fgCodeSubmitted: Boolean = false,
    val isVideoStageActive: Boolean = false,
    val statusMessage: String = ""
)

object WebsiteTransformationBridge {

    private val UI_NOISE_EXACT = setOf(
        "home",
        "menu",
        "search",
        "refresh",
        "reload",
        "download",
        "download app",
        "install app",
        "login",
        "log in",
        "sign in",
        "register",
        "sign up",
        "privacy",
        "privacy policy",
        "terms",
        "terms of service",
        "cookie policy",
        "cookies",
        "advertisement",
        "sponsored",
        "join telegram",
        "telegram",
        "whatsapp",
        "facebook",
        "twitter",
        "instagram",
        "contact",
        "contact us",
        "about",
        "about us",
        "dmca",
        "faq",
        "close",
        "skip ad",
        "my private chat",
        "private chat",
        "chat",
        "tvs",
        "radio",
        "series",
        "sports",
        "settings",
        "setting",
        "enable accessibility",
        "accessibility"
    )

    private val STREAM_URL_FIELDS = listOf(
        "stream_url", "streamurl", "stream", "hls_url", "hls", "m3u8", "mpd",
        "video_url", "play_url", "playback_url", "file", "source", "src", "url", "link"
    )
    private val NAME_FIELDS = listOf(
        "name", "title", "channel_name", "channelname", "label", "server_name", "servername"
    )
    private val LOGO_FIELDS = listOf(
        "logo", "logo_url", "logourl", "image", "image_url", "img", "icon", "poster", "thumb", "thumbnail", "avatar"
    )
    private val CATEGORY_FIELDS = listOf(
        "category", "category_name", "categoryname", "group", "group_title", "section", "genre"
    )

    fun resolveAbsoluteHttpUrl(raw: String?, baseOriginUrl: String): String {
        val clean = raw?.trim().orEmpty()
        if (clean.isBlank()) return ""
        val lower = clean.lowercase(Locale.US)
        if (lower.startsWith("javascript:") ||
            lower.startsWith("data:") ||
            lower.startsWith("file:") ||
            lower.startsWith("intent:") ||
            lower.startsWith("mailto:") ||
            lower.startsWith("tel:")
        ) {
            return ""
        }
        val resolved = runCatching {
            val baseUri = URI(baseOriginUrl)
            if (clean.startsWith("//")) {
                URI("${baseUri.scheme ?: "https"}:$clean")
            } else {
                baseUri.resolve(clean)
            }
        }.getOrNull() ?: return ""
        val scheme = resolved.scheme?.lowercase(Locale.US).orEmpty()
        val host = resolved.host?.lowercase(Locale.US).orEmpty()
        if ((scheme != "http" && scheme != "https") || host.isBlank()) return ""
        if (PlaylistSourceInspector.isPrivateOrLoopbackHost(host)) return ""
        return resolved.toString()
    }

    fun isNoiseChannelLabel(label: String): Boolean {
        val clean = label.trim().lowercase(Locale.US)
        if (clean.length < 2 || clean.length > 90) return true
        return UI_NOISE_EXACT.contains(clean) ||
            clean.startsWith("ad ") ||
            clean.contains("advertisement") ||
            clean.contains("click here to download") ||
            clean.contains("install our app") ||
            clean.contains("enable accessibility")
    }

    /**
     * Parses arbitrary JSON payloads intercepted from SPA / Flutter Web fetch & XHR calls
     * (such as channel catalogs, server lists, or stream playback endpoints) into clean
     * WebsiteExtractedCatalog + optional detected direct media stream URL.
     */
    fun extractCatalogFromNetworkJson(
        rawJson: String,
        requestUrl: String,
        originUrl: String
    ): Pair<WebsiteExtractedCatalog, String?> {
        val trimmed = rawJson.trim()
        if (trimmed.isBlank() || (trimmed[0] != '{' && trimmed[0] != '[')) {
            return WebsiteExtractedCatalog() to null
        }

        val channels = mutableListOf<WebsiteChannelItem>()
        val categories = linkedSetOf<String>()
        var detectedStream: String? = null
        val seenKeys = mutableSetOf<String>()

        fun optFirstString(obj: JSONObject, keys: List<String>): String {
            for (k in keys) {
                if (obj.has(k) && !obj.isNull(k)) {
                    val v = obj.optString(k).trim()
                    if (v.isNotBlank() && !v.equals("null", ignoreCase = true)) return v
                }
            }
            return ""
        }

        fun looksPlayableMedia(url: String): Boolean {
            val low = url.lowercase(Locale.US)
            return low.contains(".m3u8") ||
                low.contains(".mpd") ||
                low.contains(".mp4") ||
                low.contains(".ts") ||
                low.contains(".aac") ||
                low.startsWith("rtmp://") ||
                low.startsWith("rtsp://")
        }

        fun walk(node: Any?, inheritedCategory: String, depth: Int) {
            if (node == null || depth > 6 || channels.size >= 400) return
            when (node) {
                is JSONArray -> {
                    for (i in 0 until node.length()) {
                        walk(node.opt(i), inheritedCategory, depth + 1)
                    }
                }
                is JSONObject -> {
                    val rawCat = optFirstString(node, CATEGORY_FIELDS)
                    val nextCategory = rawCat.takeIf { it.isNotBlank() && !isNoiseChannelLabel(it) }
                        ?: inheritedCategory

                    // Check direct media URL fields at any node
                    val rawStream = optFirstString(node, STREAM_URL_FIELDS)
                    val absStream = if (rawStream.isNotBlank()) resolveAbsoluteHttpUrl(rawStream, originUrl) else ""
                    if (absStream.isNotBlank() && looksPlayableMedia(absStream) && detectedStream == null) {
                        detectedStream = absStream
                    }

                    val name = optFirstString(node, NAME_FIELDS)
                    val rawLogo = optFirstString(node, LOGO_FIELDS)
                    val absLogo = if (rawLogo.isNotBlank()) resolveAbsoluteHttpUrl(rawLogo, originUrl) else ""

                    val hasChildArray = run {
                        var found = false
                        val it = node.keys()
                        while (it.hasNext()) {
                            if (node.opt(it.next()) is JSONArray) {
                                found = true
                                break
                            }
                        }
                        found
                    }

                    if (name.isNotBlank() && !isNoiseChannelLabel(name)) {
                        val isLikelyChannelObject = absStream.isNotBlank() ||
                            absLogo.isNotBlank() ||
                            !hasChildArray
                        if (isLikelyChannelObject && (absStream.isNotBlank() || absLogo.isNotBlank() || depth >= 1)) {
                            val cat = nextCategory.ifBlank { "Live Channels" }
                            val dedup = "${name.lowercase(Locale.US)}|${cat.lowercase(Locale.US)}"
                            if (seenKeys.add(dedup)) {
                                categories.add(cat)
                                val id = optFirstString(node, listOf("id", "channel_id", "slug"))
                                    .ifBlank { "net_ch_${channels.size}_${name.hashCode()}" }
                                val rawPage = optFirstString(node, listOf("page_url", "web_url", "href"))
                                val absPage = if (rawPage.isNotBlank()) resolveAbsoluteHttpUrl(rawPage, originUrl) else ""
                                channels.add(
                                    WebsiteChannelItem(
                                        id = id,
                                        name = name,
                                        category = cat,
                                        logoUrl = absLogo,
                                        streamUrl = absStream,
                                        pageUrl = absPage.ifBlank { originUrl },
                                        isLive = true
                                    )
                                )
                            }
                        } else if (hasChildArray) {
                            categories.add(name)
                        }
                    }

                    val effectiveChildCat = when {
                        name.isNotBlank() && !isNoiseChannelLabel(name) && hasChildArray -> name
                        else -> nextCategory
                    }
                    val keys = node.keys()
                    while (keys.hasNext()) {
                        val k = keys.next()
                        val child = node.opt(k)
                        if (child is JSONObject || child is JSONArray) {
                            walk(child, effectiveChildCat, depth + 1)
                        }
                    }
                }
            }
        }

        runCatching {
            val parsed: Any = if (trimmed[0] == '[') JSONArray(trimmed) else JSONObject(trimmed)
            walk(parsed, "Live Channels", 0)
        }

        val catItems = categories.map { cat ->
            WebsiteCategoryItem(
                id = cat.lowercase(Locale.US).replace(Regex("[^a-z0-9]+"), "_").trim('_'),
                name = cat,
                channelCount = channels.count { it.category.equals(cat, ignoreCase = true) }
            )
        }

        val catalog = if (channels.isNotEmpty()) {
            WebsiteExtractedCatalog(
                siteTitle = "",
                categories = catItems,
                channels = channels
            )
        } else {
            WebsiteExtractedCatalog()
        }
        return catalog to detectedStream
    }

    fun parseExtractedCatalogJson(
        rawJson: String,
        originUrl: String
    ): WebsiteExtractedCatalog {
        val root = runCatching { JSONObject(rawJson) }.getOrNull()
            ?: return WebsiteExtractedCatalog()

        val siteTitle = root.optString("siteTitle").takeIf { it != "null" }.orEmpty().trim()
        val hasFgCodeInput = root.optBoolean("hasFgCodeInput", false)
        val fgCodeSubmitted = root.optBoolean("fgCodeSubmitted", false)
        val isVideoStageActive = root.optBoolean("isVideoStageActive", false)

        val rawChannels = root.optJSONArray("channels") ?: JSONArray()
        val seenKeys = mutableSetOf<String>()
        val channels = buildList {
            for (i in 0 until rawChannels.length()) {
                val obj = rawChannels.optJSONObject(i) ?: continue
                val name = obj.optString("name").trim()
                if (isNoiseChannelLabel(name)) continue

                val category = obj.optString("category").trim().ifBlank { "Live Channels" }
                val rawStream = obj.optString("streamUrl").trim()
                val rawPage = obj.optString("pageUrl").trim()
                val resolvedStream = if (rawStream.isNotBlank()) resolveAbsoluteHttpUrl(rawStream, originUrl) else ""
                val resolvedPage = if (rawPage.isNotBlank()) resolveAbsoluteHttpUrl(rawPage, originUrl) else ""
                val actionSelector = obj.optString("actionSelector").trim()

                if (resolvedStream.isBlank() && resolvedPage.isBlank() && actionSelector.isBlank()) continue

                val dedupKey = "${name.lowercase(Locale.US)}|${category.lowercase(Locale.US)}"
                if (!seenKeys.add(dedupKey)) continue

                val resolvedLogo = resolveAbsoluteHttpUrl(obj.optString("logoUrl"), originUrl)
                val headersObj = obj.optJSONObject("headers")
                val headersMap = buildMap<String, String> {
                    if (headersObj != null) {
                        val keys = headersObj.keys()
                        while (keys.hasNext()) {
                            val k = keys.next()
                            val v = headersObj.optString(k).trim()
                            if (v.isNotBlank()) put(k, v)
                        }
                    }
                }
                val id = obj.optString("id").trim().ifBlank { "site_ch_${i}_${name.hashCode()}" }
                add(
                    WebsiteChannelItem(
                        id = id,
                        name = name,
                        category = category,
                        logoUrl = resolvedLogo,
                        streamUrl = resolvedStream,
                        pageUrl = resolvedPage.ifBlank { originUrl },
                        headers = headersMap,
                        isLive = obj.optBoolean("isLive", true),
                        actionSelector = actionSelector,
                        preferWebPlayer = obj.optBoolean("preferWebPlayer", false)
                    )
                )
            }
        }

        val catCounts = linkedMapOf<String, Int>()
        val rawCategories = root.optJSONArray("categories") ?: JSONArray()
        for (i in 0 until rawCategories.length()) {
            val catObj = rawCategories.optJSONObject(i)
            val catName = catObj?.optString("name")?.trim()
                ?: rawCategories.optString(i).trim()
            if (catName.isNotBlank() && !isNoiseChannelLabel(catName)) {
                catCounts.putIfAbsent(catName, 0)
            }
        }
        channels.forEach { ch ->
            catCounts[ch.category] = (catCounts[ch.category] ?: 0) + 1
        }
        val categories = catCounts.entries
            .filter { it.value > 0 || rawCategories.length() > 0 }
            .map { (name, count) ->
                WebsiteCategoryItem(
                    id = name.lowercase(Locale.US).replace(Regex("[^a-z0-9]+"), "_").trim('_'),
                    name = name,
                    channelCount = count
                )
            }

        return WebsiteExtractedCatalog(
            siteTitle = siteTitle,
            categories = categories,
            channels = channels,
            hasFgCodeInput = hasFgCodeInput,
            fgCodeSubmitted = fgCodeSubmitted,
            isVideoStageActive = isVideoStageActive
        )
    }

    fun parseResolvedStreamJson(
        rawJson: String,
        originUrl: String
    ): Pair<String, Map<String, String>>? {
        val obj = runCatching { JSONObject(rawJson) }.getOrNull() ?: return null
        val url = resolveAbsoluteHttpUrl(obj.optString("streamUrl"), originUrl)
        if (url.isBlank()) return null
        val headersObj = obj.optJSONObject("headers")
        val headers = buildMap<String, String> {
            if (headersObj != null) {
                val keys = headersObj.keys()
                while (keys.hasNext()) {
                    val k = keys.next()
                    val v = headersObj.optString(k).trim()
                    if (v.isNotBlank()) put(k, v)
                }
            }
        }
        return url to headers
    }

    /**
     * Persistent Beyond Black / Gray / White Skin & Flutter Web / SPA Extraction Engine:
     * - Traverses both Light DOM & Shadow DOM (including Flutter Web <flutter-view> / <flt-glass-pane>).
     * - Automatically enables Flutter Semantics (flt-semantics-placeholder) to inspect every UI label & textbox.
     * - Sniffs fetch() & XHR JSON/media payloads so channels, logos, categories & streams extract even inside CanvasKit.
     * - Strips 3-line menus, sidebars (My Private Chat, TVs, Radio, Series, Sports, Settings), Download, Search, and Refresh.
     * - Protects <video>, <flt-platform-view>, and player <iframe> layers so videos always stay visible & playable.
     */
    private fun buildNetworkHookJs(popupBlockEnabled: Boolean): String {
        val blockPopupsLiteral = if (popupBlockEnabled) "true" else "false"
        return """
            if ($blockPopupsLiteral && !window.__beyondPopupPatched) {
              window.__beyondPopupPatched = true;
              window.open = function() { return null; };
            }
            if (!window.__beyondNetHooked) {
              window.__beyondNetHooked = true;
              var scheduleScan = function(ms) {
                setTimeout(function() { if (window.__beyondRunScan) window.__beyondRunScan(); }, ms || 120);
              };
              var emitStreamIfMedia = function(u) {
                if (!u || typeof u !== 'string') return;
                var low = u.toLowerCase();
                if (low.indexOf('.m3u8') >= 0 || low.indexOf('.mpd') >= 0 ||
                    (low.indexOf('.mp4') >= 0 && low.indexOf('ad') < 0) ||
                    low.indexOf('.ts?') >= 0 || low.endsWith('.ts')) {
                  if (window.BeyondWebsiteBridge && window.BeyondWebsiteBridge.onStreamDetected) {
                    window.BeyondWebsiteBridge.onStreamDetected(JSON.stringify({
                      streamUrl: u,
                      headers: { Referer: location.href }
                    }));
                  }
                }
              };
              var forwardJsonPayload = function(urlStr, text) {
                if (!text || text.length < 2 || text.length > 524288) return;
                var c0 = text.trim().charAt(0);
                if (c0 !== '{' && c0 !== '[') return;
                if (window.BeyondWebsiteBridge && window.BeyondWebsiteBridge.onNetworkJsonCaptured) {
                  window.BeyondWebsiteBridge.onNetworkJsonCaptured(String(urlStr || ''), text);
                }
              };
              if (window.history) {
                var origPush = history.pushState;
                var origReplace = history.replaceState;
                history.pushState = function() {
                  var r = origPush.apply(this, arguments);
                  scheduleScan(120);
                  scheduleScan(550);
                  return r;
                };
                history.replaceState = function() {
                  var r = origReplace.apply(this, arguments);
                  scheduleScan(120);
                  return r;
                };
              }
              window.addEventListener('popstate', function() { scheduleScan(120); });
              window.addEventListener('hashchange', function() { scheduleScan(120); });
              if (window.fetch) {
                var origFetch = window.fetch;
                window.fetch = function(input) {
                  var urlStr = '';
                  try {
                    urlStr = typeof input === 'string' ? input : (input && input.url ? input.url : '');
                    emitStreamIfMedia(urlStr);
                  } catch (_) {}
                  return origFetch.apply(this, arguments).then(function(resp) {
                    try {
                      var ct = (resp.headers && resp.headers.get ? (resp.headers.get('content-type') || '') : '').toLowerCase();
                      if (ct.indexOf('json') >= 0 || ct.indexOf('text') >= 0 || ct === '') {
                        resp.clone().text().then(function(bodyTxt) {
                          forwardJsonPayload(urlStr, bodyTxt);
                        }).catch(function() {});
                      }
                    } catch (_) {}
                    scheduleScan(260);
                    return resp;
                  });
                };
              }
              if (window.XMLHttpRequest) {
                var origOpen = XMLHttpRequest.prototype.open;
                XMLHttpRequest.prototype.open = function(method, url) {
                  this.__beyondUrl = String(url || '');
                  try { emitStreamIfMedia(this.__beyondUrl); } catch (_) {}
                  this.addEventListener('load', function() {
                    try {
                      var rt = this.responseType || '';
                      if ((!rt || rt === 'text') && this.responseText) {
                        forwardJsonPayload(this.__beyondUrl, this.responseText);
                      } else if (rt === 'json' && this.response) {
                        forwardJsonPayload(this.__beyondUrl, JSON.stringify(this.response));
                      } else if (rt === 'arraybuffer' && this.response && typeof TextDecoder !== 'undefined') {
                        var decoded = new TextDecoder('utf-8').decode(new Uint8Array(this.response));
                        forwardJsonPayload(this.__beyondUrl, decoded);
                      } else if (rt === 'blob' && this.response && this.response.text) {
                        var blobUrlRef = this.__beyondUrl;
                        this.response.text().then(function(blobTxt) {
                          forwardJsonPayload(blobUrlRef, blobTxt);
                        }).catch(function() {});
                      }
                    } catch (_) {}
                  });
                  this.addEventListener('loadend', function() { scheduleScan(260); });
                  return origOpen.apply(this, arguments);
                };
              }
            }
        """.trimIndent()
    }

    fun buildPausePortalMediaScript(): String {
        return """
            (function() {
              try {
                var pauseInRoot = function(root) {
                  var r = root || document;
                  if (r.querySelectorAll) {
                    r.querySelectorAll('video, audio').forEach(function(m) {
                      try { m.pause(); } catch (_) {}
                    });
                    r.querySelectorAll('*').forEach(function(el) {
                      if (el.shadowRoot) pauseInRoot(el.shadowRoot);
                    });
                  }
                };
                pauseInRoot(document);
              } catch (_) {}
            })();
        """.trimIndent()
    }

    fun buildLightweightPortalScript(
        fgCodeToApply: String?,
        popupBlockEnabled: Boolean
    ): String {
        val escapedFg = JSONObject.quote(fgCodeToApply.orEmpty())
        val blockPopupsLiteral = if (popupBlockEnabled) "true" else "false"
        return """
            (function() {
              try {
                if ($blockPopupsLiteral && !window.__beyondPopupPatched) {
                  window.__beyondPopupPatched = true;
                  window.open = function() { return null; };
                }

                // Allow embedded player iframes & HTML5 video smooth inline/fullscreen playback
                var prepMedia = function(root) {
                  var r = root || document;
                  if (!r.querySelectorAll) return;
                  r.querySelectorAll('iframe').forEach(function(ifr) {
                    if (!ifr.hasAttribute('allowfullscreen')) ifr.setAttribute('allowfullscreen', 'true');
                  });
                  r.querySelectorAll('video').forEach(function(v) {
                    if (!v.hasAttribute('playsinline')) v.setAttribute('playsinline', '');
                  });
                  r.querySelectorAll('*').forEach(function(el) {
                    if (el.shadowRoot) prepMedia(el.shadowRoot);
                  });
                };
                prepMedia(document);

                // Optional one-shot FG Code auto-fill if admin/user configured a code
                var fgCode = $escapedFg;
                if (fgCode && window.__beyondLastFgCode !== fgCode) {
                  var inputs = document.querySelectorAll('input, textarea');
                  for (var i = 0; i < inputs.length; i++) {
                    var inp = inputs[i];
                    var t = (inp.type || 'text').toLowerCase();
                    if (t === 'hidden' || t === 'submit' || t === 'checkbox' || t === 'radio' || t === 'search') continue;
                    var hint = ((inp.name || '') + ' ' + (inp.id || '') + ' ' + (inp.placeholder || '') + ' ' + (inp.getAttribute('aria-label') || '')).toLowerCase();
                    if (hint.indexOf('fg') >= 0 || hint.indexOf('code') >= 0 || hint.indexOf('pin') >= 0 || inputs.length === 1) {
                      window.__beyondLastFgCode = fgCode;
                      var proto = inp.tagName && inp.tagName.toLowerCase() === 'textarea'
                        ? window.HTMLTextAreaElement.prototype
                        : window.HTMLInputElement.prototype;
                      var setter = Object.getOwnPropertyDescriptor(proto, 'value');
                      if (setter && setter.set) {
                        setter.set.call(inp, fgCode);
                      } else {
                        inp.value = fgCode;
                      }
                      inp.dispatchEvent(new Event('input', { bubbles: true }));
                      inp.dispatchEvent(new Event('change', { bubbles: true }));
                      var form = inp.closest ? inp.closest('form') : null;
                      var btn = form ? form.querySelector('button[type="submit"], button, input[type="submit"]') : null;
                      if (btn) btn.click();
                      else if (form) form.submit();
                      break;
                    }
                  }
                }
              } catch (_) {}
            })();
        """.trimIndent()
    }

    fun buildEarlyBootstrapScript(popupBlockEnabled: Boolean): String {
        val netHook = buildNetworkHookJs(popupBlockEnabled)
        return """
            (function() {
              try {
                $netHook
              } catch (_) {}
            })();
        """.trimIndent()
    }

    fun buildExtractionAndSanitizationScript(
        fgCodeToApply: String?,
        adBlockEnabled: Boolean,
        popupBlockEnabled: Boolean
    ): String {
        val escapedFg = JSONObject.quote(fgCodeToApply.orEmpty())
        val blockAdsLiteral = if (adBlockEnabled) "true" else "false"
        val blockPopupsLiteral = if (popupBlockEnabled) "true" else "false"
        val netHook = buildNetworkHookJs(popupBlockEnabled)
        return """
            (function() {
              try {
                window.__beyondCfg = {
                  blockAds: $blockAdsLiteral,
                  blockPopups: $blockPopupsLiteral,
                  fgToApply: $escapedFg
                };
                window.__beyondElementMap = window.__beyondElementMap || {};
                window.__beyondCoordMap = window.__beyondCoordMap || {};

                $netHook

                // Deep Shadow DOM + document selector helper (needed for Flutter Web <flt-glass-pane>)
                var collectDeepNodes = function(selector, rootNode, outList) {
                  var root = rootNode || document;
                  var out = outList || [];
                  try {
                    if (root.querySelectorAll) {
                      var matched = root.querySelectorAll(selector);
                      for (var i = 0; i < matched.length; i++) out.push(matched[i]);
                    }
                    var allEls = root.querySelectorAll ? root.querySelectorAll('*') : [];
                    for (var j = 0; j < allEls.length; j++) {
                      var el = allEls[j];
                      if (el.shadowRoot) {
                        collectDeepNodes(selector, el.shadowRoot, out);
                      }
                    }
                  } catch (_) {}
                  return out;
                };

                // Pure Beyond Black / Gray / White Skin CSS (never paints over <video>, <canvas>, or <flt-platform-view>)
                var buildCssText = function() {
                  return [
                    '*, *::before, *::after {',
                    '  box-sizing: border-box !important;',
                    '}',
                    'html, body, #app, #root, main, .app, .layout, .container, .wrapper, .page {',
                    '  background-color: #08090C !important;',
                    '  background-image: none !important;',
                    '  color: #FFFFFF !important;',
                    '  overflow-x: hidden !important;',
                    '  max-width: 100vw !important;',
                    '  font-family: -apple-system, BlinkMacSystemFont, "Segoe UI", Roboto, sans-serif !important;',
                    '}',
                    'flutter-view, flt-glass-pane, flt-scene-host, flt-platform-view, canvas, video, iframe {',
                    '  background: transparent !important;',
                    '  background-image: none !important;',
                    '}',
                    'header, footer, nav, aside, [role="banner"], [role="navigation"], [role="search"],',
                    '.navbar, .topbar, .app-bar, .appbar, .header, .footer, .sidebar, .sidenav, .drawer,',
                    '[class*="sidebar"], [class*="drawer"], [class*="sidenav"], [class*="hamburger"],',
                    'input[type="search"], form[role="search"], .search-bar, .search-box, .search-wrapper,',
                    '.cookie-banner, .cookie-consent, [class*="download"], [class*="telegram"], [data-beyond-hidden="1"] {',
                    '  display: none !important;',
                    '  visibility: hidden !important;',
                    '  pointer-events: none !important;',
                    '}',
                    '[data-beyond-fg-box="1"] {',
                    '  background: #15171C !important;',
                    '  border: 1px solid #2A2E37 !important;',
                    '  border-radius: 18px !important;',
                    '  padding: 22px 18px !important;',
                    '  margin: 24px 16px !important;',
                    '}',
                    '[data-beyond-fg-input="1"] {',
                    '  background: #1E2128 !important;',
                    '  color: #FFFFFF !important;',
                    '  border: 1px solid #353A45 !important;',
                    '  border-radius: 12px !important;',
                    '  padding: 13px 14px !important;',
                    '  font-size: 15px !important;',
                    '  width: 100% !important;',
                    '}',
                    '[data-beyond-fg-submit="1"] {',
                    '  background: #FFFFFF !important;',
                    '  color: #08090C !important;',
                    '  border-radius: 12px !important;',
                    '  font-weight: 700 !important;',
                    '}',
                    '[data-beyond-grid="1"] {',
                    '  display: flex !important;',
                    '  flex-direction: column !important;',
                    '  flex-wrap: nowrap !important;',
                    '  gap: 10px !important;',
                    '  width: 100% !important;',
                    '  padding: 10px 14px 28px 14px !important;',
                    '  background: #08090C !important;',
                    '}',
                    '[data-beyond-card="1"] {',
                    '  display: flex !important;',
                    '  flex-direction: row !important;',
                    '  align-items: center !important;',
                    '  justify-content: flex-start !important;',
                    '  gap: 14px !important;',
                    '  background: #15171C !important;',
                    '  color: #FFFFFF !important;',
                    '  border: 1px solid #2A2E37 !important;',
                    '  border-radius: 14px !important;',
                    '  padding: 11px 14px !important;',
                    '  width: 100% !important;',
                    '}',
                    '[data-beyond-card="1"] img {',
                    '  width: 46px !important;',
                    '  height: 46px !important;',
                    '  object-fit: contain !important;',
                    '  border-radius: 10px !important;',
                    '  background: #1E2128 !important;',
                    '  padding: 4px !important;',
                    '}',
                    'video {',
                    '  visibility: visible !important;',
                    '  opacity: 1 !important;',
                    '}',
                    '[data-beyond-video-target="1"] {',
                    '  visibility: visible !important;',
                    '  opacity: 1 !important;',
                    '  display: block !important;',
                    '}',
                    'body[data-beyond-video-mode="1"] {',
                    '  background: #000000 !important;',
                    '  overflow: hidden !important;',
                    '}',
                    '[data-beyond-video-target="1"] {',
                    '  position: fixed !important;',
                    '  top: 0 !important;',
                    '  left: 0 !important;',
                    '  right: 0 !important;',
                    '  bottom: 0 !important;',
                    '  width: 100vw !important;',
                    '  height: 100vh !important;',
                    '  max-width: 100vw !important;',
                    '  max-height: 100vh !important;',
                    '  margin: 0 !important;',
                    '  padding: 0 !important;',
                    '  border: none !important;',
                    '  background: #000000 !important;',
                    '  z-index: 2147483000 !important;',
                    '  object-fit: contain !important;',
                    '}'
                  ].join('\n');
                };

                var ensureBeyondCss = function() {
                  var css = buildCssText();
                  var styleId = 'beyond-redesign-layer-css';
                  var styleEl = document.getElementById(styleId);
                  if (!styleEl) {
                    styleEl = document.createElement('style');
                    styleEl.id = styleId;
                    (document.head || document.documentElement).appendChild(styleEl);
                  }
                  if (styleEl.textContent !== css) styleEl.textContent = css;

                  // Also ensure Shadow Roots keep video visible and chrome stripped
                  collectDeepNodes('flutter-view, flt-glass-pane, flt-platform-view').forEach(function(host) {
                    if (host.shadowRoot && !host.shadowRoot.getElementById(styleId)) {
                      var s = document.createElement('style');
                      s.id = styleId;
                      s.textContent = 'video, iframe { visibility: visible !important; opacity: 1 !important; width: 100% !important; height: 100% !important; object-fit: contain !important; background: #000 !important; }';
                      host.shadowRoot.appendChild(s);
                    }
                  });
                };

                var UNWANTED_CONTROL_LABELS = [
                  'my private chat', 'private chat', 'chat', 'tvs', 'radio', 'series',
                  'sports', 'settings', 'setting', 'download', 'download app', 'apk',
                  'search', 'refresh', 'reload', 'menu', 'open menu', 'drawer',
                  'enable accessibility', 'accessibility'
                ];

                var isProtectedVideoTree = function(el) {
                  if (!el || !el.tagName) return false;
                  var tag = el.tagName.toLowerCase();
                  if (tag === 'video' || tag === 'iframe' || tag === 'canvas' ||
                      tag === 'flutter-view' || tag === 'flt-glass-pane' ||
                      tag === 'flt-scene-host' || tag === 'flt-platform-view' ||
                      el.getAttribute('data-beyond-video-target') === '1') {
                    return true;
                  }
                  if (el.querySelector && el.querySelector('video, iframe, flt-platform-view, flutter-view, flt-glass-pane')) {
                    return true;
                  }
                  return false;
                };

                var hideUnwantedChrome = function(isVideoActive, isFlutter) {
                  document.querySelectorAll('a[target="_blank"]').forEach(function(a) {
                    a.removeAttribute('target');
                  });

                  // Only strip inline background wallpapers on standard HTML pages when NOT rendering Flutter/video layer
                  if (!isVideoActive && !isFlutter) {
                    document.querySelectorAll('[style*="background"]').forEach(function(el) {
                      if (el.tagName && el.tagName.toLowerCase() === 'img') return;
                      if (isProtectedVideoTree(el)) return;
                      try {
                        el.style.setProperty('background-image', 'none', 'important');
                        if (el.getAttribute('data-beyond-card') !== '1' &&
                            el.getAttribute('data-beyond-fg-box') !== '1' &&
                            el.getAttribute('data-beyond-fg-input') !== '1' &&
                            el.getAttribute('data-beyond-fg-submit') !== '1') {
                          el.style.setProperty('background-color', '#08090C', 'important');
                        }
                      } catch (_) {}
                    });
                  }

                  document.querySelectorAll('img').forEach(function(img) {
                    if (img.closest('[data-beyond-card="1"]')) return;
                    var r = img.getBoundingClientRect ? img.getBoundingClientRect() : null;
                    var cls = ((img.className || '') + ' ' + (img.id || '') + ' ' + (img.alt || '')).toLowerCase();
                    if ((r && r.width > window.innerWidth * 0.72 && r.height > window.innerHeight * 0.45) ||
                        cls.indexOf('backdrop') >= 0 || cls.indexOf('wallpaper') >= 0 || cls.indexOf('bg-') >= 0) {
                      img.setAttribute('data-beyond-hidden', '1');
                    }
                  });

                  document.querySelectorAll('button, a, [role="button"], li, .nav-item, .menu-item').forEach(function(el) {
                    if (el.getAttribute('data-beyond-fg-submit') === '1') return;
                    if (el.getAttribute('data-beyond-card') === '1') return;
                    if (isProtectedVideoTree(el)) return;

                    var aria = ((el.getAttribute('aria-label') || '') + ' ' + (el.getAttribute('title') || '') + ' ' + (el.className || '') + ' ' + (el.id || '')).toLowerCase();
                    var txt = (el.innerText || el.textContent || '').replace(/\s+/g, ' ').trim().toLowerCase();
                    var href = (el.getAttribute('href') || '').toLowerCase();

                    if (href.indexOf('t.me/') >= 0 || href.indexOf('whatsapp.com') >= 0 ||
                        href.indexOf('.apk') >= 0 || href.indexOf('play.google.com') >= 0 ||
                        href.indexOf('apps.apple.com') >= 0) {
                      el.setAttribute('data-beyond-hidden', '1');
                      return;
                    }

                    var hasHamburgerIcon = false;
                    var svg = el.querySelector('svg');
                    if (svg && !txt) {
                      var lines = svg.querySelectorAll('path, line, rect').length;
                      if (lines >= 2 && lines <= 4) hasHamburgerIcon = true;
                    }
                    if (aria.indexOf('menu') >= 0 || aria.indexOf('drawer') >= 0 || aria.indexOf('sidebar') >= 0 ||
                        aria.indexOf('hamburger') >= 0 || aria.indexOf('search') >= 0 || aria.indexOf('refresh') >= 0 ||
                        aria.indexOf('reload') >= 0 || aria.indexOf('download') >= 0 || aria.indexOf('setting') >= 0 ||
                        hasHamburgerIcon || txt === '≡' || txt === '☰') {
                      el.setAttribute('data-beyond-hidden', '1');
                      return;
                    }

                    for (var u = 0; u < UNWANTED_CONTROL_LABELS.length; u++) {
                      if (txt === UNWANTED_CONTROL_LABELS[u]) {
                        el.setAttribute('data-beyond-hidden', '1');
                        return;
                      }
                    }
                  });
                };

                var runObservationAndRedesign = function() {
                  var cfg = window.__beyondCfg || {};
                  var isFlutter = Boolean(
                    collectDeepNodes('flutter-view, flt-glass-pane, flt-scene-host').length ||
                    window.flutterCanvasKit ||
                    window._flutter
                  );

                  // Automatically activate Flutter Semantics once flt-semantics-placeholder mounts
                  var semNodes = collectDeepNodes('flt-semantics');
                  if (isFlutter && semNodes.length === 0) {
                    var placeholders = collectDeepNodes('flt-semantics-placeholder, [aria-label="Enable accessibility"]');
                    var now = Date.now();
                    var wakeCount = window.__beyondSemWakeCount || 0;
                    if (placeholders.length > 0 && wakeCount < 12 && (!window.__beyondSemWokenAt || now - window.__beyondSemWokenAt > 750)) {
                      window.__beyondSemWokenAt = now;
                      window.__beyondSemWakeCount = wakeCount + 1;
                      var ph = placeholders[0];
                      try { ph.focus(); } catch (_) {}
                      try { ph.click(); } catch (_) {}
                      try {
                        ph.dispatchEvent(new MouseEvent('click', { bubbles: true, composed: true, cancelable: true, view: window }));
                      } catch (_) {}
                      try {
                        ph.dispatchEvent(new PointerEvent('pointerdown', { bubbles: true, composed: true, cancelable: true }));
                        ph.dispatchEvent(new PointerEvent('pointerup', { bubbles: true, composed: true, cancelable: true }));
                      } catch (_) {}
                    }
                  }

                  // Inspect <video> & player <iframe> across Light DOM and Shadow DOM FIRST so video is never covered
                  var videos = collectDeepNodes('video');
                  var activeVideo = null;
                  for (var vi = 0; vi < videos.length; vi++) {
                    var v = videos[vi];
                    var vr = v.getBoundingClientRect ? v.getBoundingClientRect() : null;
                    var vSrc = (v.currentSrc || v.src || '').trim();
                    if (!vSrc) {
                      var vs = v.querySelector ? v.querySelector('source[src]') : null;
                      if (vs) vSrc = (vs.getAttribute('src') || '').trim();
                    }
                    if (vSrc && (vSrc.indexOf('.m3u8') >= 0 || vSrc.indexOf('.mpd') >= 0 || vSrc.indexOf('.mp4') >= 0 || vSrc.indexOf('.ts') >= 0)) {
                      if (window.BeyondWebsiteBridge && window.BeyondWebsiteBridge.onStreamDetected) {
                        window.BeyondWebsiteBridge.onStreamDetected(JSON.stringify({ streamUrl: vSrc, headers: { Referer: location.href } }));
                      }
                    }
                    var isVisibleVideo = Boolean(
                      vSrc ||
                      v.readyState > 0 ||
                      !v.paused ||
                      (vr && vr.width >= 150 && vr.height >= 90)
                    );
                    if (isVisibleVideo && !activeVideo) {
                      activeVideo = v;
                    }
                  }
                  if (activeVideo && activeVideo.paused) {
                    try { activeVideo.play().catch(function() {}); } catch (_) {}
                  }

                  var playerIframe = null;
                  if (!activeVideo) {
                    var iframes = collectDeepNodes('iframe[src]');
                    for (var k = 0; k < iframes.length; k++) {
                      var ifr = iframes[k];
                      var isrc = (ifr.getAttribute('src') || '').toLowerCase();
                      if (!isrc || isrc.indexOf('ads') >= 0 || isrc.indexOf('doubleclick') >= 0 || isrc.indexOf('pop') >= 0) continue;
                      var ir = ifr.getBoundingClientRect ? ifr.getBoundingClientRect() : null;
                      var looksPlayer = isrc.indexOf('embed') >= 0 || isrc.indexOf('player') >= 0 ||
                        isrc.indexOf('stream') >= 0 || isrc.indexOf('live') >= 0 ||
                        isrc.indexOf('hls') >= 0 || isrc.indexOf('watch') >= 0 ||
                        isrc.indexOf('.m3u8') >= 0 ||
                        (ir && ir.width >= 200 && ir.height >= 120);
                      if (looksPlayer) {
                        playerIframe = ifr;
                        break;
                      }
                    }
                  }

                  var videoTarget = activeVideo || playerIframe;
                  var isVideoStage = Boolean(videoTarget);

                  ensureBeyondCss();
                  hideUnwantedChrome(isVideoStage, isFlutter);

                  if (cfg.blockAds) {
                    var adSelectors = [
                      'ins.adsbygoogle', '[id*="ad-"]', '[id*="ads"]', '[class*="ad-banner"]',
                      '[class*="ads-"]', '[class*="popup"]', '[class*="popunder"]',
                      'iframe[src*="doubleclick"]', 'iframe[src*="ads"]', 'iframe[src*="adsterra"]',
                      'iframe[src*="pop"]', 'iframe[src*="propeller"]'
                    ];
                    collectDeepNodes(adSelectors.join(',')).forEach(function(el) {
                      if (isProtectedVideoTree(el)) return;
                      el.setAttribute('data-beyond-hidden', '1');
                    });
                  }

                  // Detect FG Code screen (supports both standard HTML inputs & Flutter Semantic textboxes)
                  var fgSubmitted = Boolean(window.__beyondFgAlreadySubmitted);
                  var fgInput = null;
                  var rawInputs = collectDeepNodes('input, textarea');
                  var visibleInputs = rawInputs.filter(function(inp) {
                    var t = (inp.type || 'text').toLowerCase();
                    return t !== 'hidden' && t !== 'submit' && t !== 'checkbox' && t !== 'radio' && t !== 'search';
                  });
                  for (var i = 0; i < visibleInputs.length; i++) {
                    var inp = visibleInputs[i];
                    var hint = ((inp.name || '') + ' ' + (inp.id || '') + ' ' + (inp.placeholder || '') + ' ' + (inp.getAttribute('aria-label') || '')).toLowerCase();
                    if (hint.indexOf('fg') >= 0 || hint.indexOf('code') >= 0 || hint.indexOf('pin') >= 0 ||
                        hint.indexOf('token') >= 0 || hint.indexOf('key') >= 0 || visibleInputs.length === 1) {
                      fgInput = inp;
                      break;
                    }
                  }

                  var semTextbox = null;
                  if (!fgInput && isFlutter) {
                    var semBoxes = collectDeepNodes('flt-semantics[role="textbox"], [contenteditable="true"]');
                    if (semBoxes.length > 0) semTextbox = semBoxes[0];
                  }

                  var hasAnyFgField = Boolean(fgInput || semTextbox);

                  if (hasAnyFgField) {
                    if (fgInput) {
                      fgInput.setAttribute('data-beyond-fg-input', '1');
                      var formBox = fgInput.closest ? (fgInput.closest('form, .card, .box, section, main > div') || fgInput.parentElement) : null;
                      if (formBox && formBox.tagName && formBox.tagName.toLowerCase() !== 'body') {
                        formBox.setAttribute('data-beyond-fg-box', '1');
                        var formSubmit = formBox.querySelector('button[type="submit"], button, input[type="submit"]');
                        if (formSubmit) formSubmit.setAttribute('data-beyond-fg-submit', '1');
                      }
                    }

                    if (cfg.fgToApply && window.__beyondLastFgCode !== cfg.fgToApply) {
                      if (!fgInput && semTextbox) {
                        // Clicking Flutter semantic textbox mounts its real <input> element
                        try { semTextbox.focus(); } catch (_) {}
                        try { semTextbox.click(); } catch (_) {}
                        try {
                          semTextbox.dispatchEvent(new MouseEvent('click', { bubbles: true, composed: true, cancelable: true, view: window }));
                        } catch (_) {}
                        setTimeout(function() { if (window.__beyondRunScan) window.__beyondRunScan(); }, 180);
                      } else if (fgInput) {
                        window.__beyondLastFgCode = cfg.fgToApply;
                        try { fgInput.focus(); } catch (_) {}
                        var proto = fgInput.tagName && fgInput.tagName.toLowerCase() === 'textarea'
                          ? window.HTMLTextAreaElement.prototype
                          : window.HTMLInputElement.prototype;
                        var setter = Object.getOwnPropertyDescriptor(proto, 'value');
                        if (setter && setter.set) {
                          setter.set.call(fgInput, cfg.fgToApply);
                        } else {
                          fgInput.value = cfg.fgToApply;
                        }
                        fgInput.dispatchEvent(new Event('input', { bubbles: true }));
                        fgInput.dispatchEvent(new Event('change', { bubbles: true }));
                        fgInput.dispatchEvent(new KeyboardEvent('keydown', { key: 'Enter', code: 'Enter', keyCode: 13, bubbles: true }));
                        fgInput.dispatchEvent(new KeyboardEvent('keyup', { key: 'Enter', code: 'Enter', keyCode: 13, bubbles: true }));

                        var form = fgInput.closest ? fgInput.closest('form') : null;
                        var submitBtn = form ? form.querySelector('button[type="submit"], button, input[type="submit"]') : null;
                        if (!submitBtn && fgInput.parentElement) {
                          submitBtn = fgInput.parentElement.querySelector('button, input[type="submit"]');
                        }
                        if (!submitBtn && isFlutter) {
                          var semBtns = collectDeepNodes('flt-semantics[role="button"]');
                          for (var sb = 0; sb < semBtns.length; sb++) {
                            var sLbl = (semBtns[sb].getAttribute('aria-label') || semBtns[sb].innerText || '').trim().toLowerCase();
                            if (sLbl === 'go' || sLbl === 'ok' || sLbl === 'enter' || sLbl === 'login' || sLbl === 'submit' || sLbl === 'continue' || sLbl === 'verify' || sLbl.indexOf('next') >= 0) {
                              submitBtn = semBtns[sb];
                              break;
                            }
                          }
                          if (!submitBtn && semBtns.length === 1) submitBtn = semBtns[0];
                        }
                        if (submitBtn) {
                          try { submitBtn.click(); } catch (_) {}
                          try {
                            submitBtn.dispatchEvent(new MouseEvent('click', { bubbles: true, composed: true, cancelable: true, view: window }));
                          } catch (_) {}
                          fgSubmitted = true;
                          window.__beyondFgAlreadySubmitted = true;
                        } else if (form) {
                          form.submit();
                          fgSubmitted = true;
                          window.__beyondFgAlreadySubmitted = true;
                        }
                      }
                    }
                  }

                  // Collect categories from tabs / category buttons / Flutter semantic tabs
                  var categoriesSet = new Set();
                  collectDeepNodes('[data-category], [data-group], .category-tab, .cat-btn, [role="tab"], flt-semantics[role="tab"]').forEach(function(el) {
                    if (el.getAttribute('data-beyond-hidden') === '1') return;
                    if (el.closest && el.closest('header, footer, nav, aside, [class*="drawer"], [class*="sidebar"]')) return;
                    var txt = (el.getAttribute('data-category') || el.getAttribute('data-group') || el.getAttribute('aria-label') || el.innerText || '').replace(/\s+/g, ' ').trim();
                    var low = txt.toLowerCase();
                    if (txt && txt.length >= 2 && txt.length <= 42 && UNWANTED_CONTROL_LABELS.indexOf(low) < 0) {
                      categoriesSet.add(txt);
                    }
                  });

                  // Observe ALL channel / server / category / episode items (Light DOM + Flutter Semantics)
                  var channels = [];
                  var seenNodes = new Set();
                  var parentCounts = new Map();
                  var idxCounter = 0;

                  var allCandidates = collectDeepNodes(
                    '[data-stream], [data-src], [data-channel], [data-url], .channel-card, .channel-item, .tv-card, ' +
                    'a[href], button, [role="button"], [onclick], article, .card, .item, li, flt-semantics'
                  );

                  allCandidates.forEach(function(el) {
                    if (seenNodes.has(el)) return;
                    if (el.getAttribute('data-beyond-hidden') === '1') return;
                    if (el.getAttribute('data-beyond-fg-submit') === '1') return;
                    if (el.tagName && el.tagName.toLowerCase() === 'flt-semantics-placeholder') return;
                    if (el.closest && el.closest('header, footer, nav, aside, [role="navigation"], [role="banner"], [role="search"], form, [class*="drawer"], [class*="sidebar"], [data-beyond-hidden="1"]')) return;

                    var tag = el.tagName ? el.tagName.toLowerCase() : '';
                    var isFlutterSem = tag === 'flt-semantics';
                    if (isFlutterSem) {
                      var semRole = (el.getAttribute('role') || '').toLowerCase();
                      var hasLabel = Boolean((el.getAttribute('aria-label') || el.innerText || '').trim());
                      if (!hasLabel) return;
                      if (semRole === 'textbox' || semRole === 'heading' || semRole === 'tab') return;
                      var isInteractiveSem = semRole === 'button' || semRole === 'link' ||
                        semRole === 'menuitem' || semRole === 'listitem' || semRole === 'option' ||
                        el.hasAttribute('tabindex') || el.hasAttribute('onclick');
                      if (!isInteractiveSem) return;
                      // Avoid parent wrapper flt-semantics containing sub-buttons
                      if (el.querySelector && el.querySelector('flt-semantics[role="button"]') && semRole !== 'button') return;
                    }

                    var rect = el.getBoundingClientRect ? el.getBoundingClientRect() : null;
                    if (!isFlutterSem && rect && rect.width === 0 && rect.height === 0) return;

                    var hasImg = Boolean(el.querySelector && el.querySelector('img'));
                    var streamAttr = (el.getAttribute('data-stream') || el.getAttribute('data-src') || el.getAttribute('data-url') || '').trim();
                    var href = (tag === 'a') ? (el.getAttribute('href') || '') : '';
                    if (!href && el.querySelector) {
                      var anchor = el.querySelector('a[href]');
                      if (anchor) href = anchor.getAttribute('href') || '';
                    }
                    var lowerHref = href.toLowerCase();
                    if (lowerHref.indexOf('javascript:') === 0 || lowerHref === '#' ||
                        lowerHref.indexOf('t.me/') >= 0 || lowerHref.indexOf('whatsapp') >= 0 ||
                        lowerHref.indexOf('login') >= 0 || lowerHref.indexOf('privacy') >= 0 ||
                        lowerHref.indexOf('terms') >= 0 || lowerHref.indexOf('.apk') >= 0) {
                      if (!streamAttr && !el.getAttribute('onclick')) return;
                    }

                    var isCardLike = isFlutterSem || hasImg || Boolean(streamAttr) ||
                      lowerHref.indexOf('channel') >= 0 || lowerHref.indexOf('live') >= 0 ||
                      lowerHref.indexOf('watch') >= 0 || lowerHref.indexOf('play') >= 0 ||
                      lowerHref.indexOf('stream') >= 0 || lowerHref.indexOf('tv') >= 0 ||
                      lowerHref.indexOf('server') >= 0 || lowerHref.indexOf('episode') >= 0 ||
                      lowerHref.indexOf('match') >= 0 ||
                      el.hasAttribute('data-channel') || el.hasAttribute('onclick');
                    if (!isCardLike) return;

                    var text = (el.getAttribute('data-name') || el.getAttribute('data-title') || el.getAttribute('aria-label') || el.getAttribute('title') || el.innerText || el.textContent || '').replace(/\s+/g, ' ').trim();
                    if (!text && el.querySelector) {
                      var imgAlt = el.querySelector('img');
                      if (imgAlt) text = (imgAlt.getAttribute('alt') || imgAlt.getAttribute('title') || '').trim();
                    }
                    if (!text || text.length < 2 || text.length > 85) return;

                    var lowTxt = text.toLowerCase();
                    // Skip DramaLive sidebar / top-bar / FG-form chrome
                    for (var u = 0; u < UNWANTED_CONTROL_LABELS.length; u++) {
                      if (lowTxt === UNWANTED_CONTROL_LABELS[u]) return;
                    }
                    if (hasAnyFgField && (lowTxt === 'go' || lowTxt === 'ok' || lowTxt === 'enter' || lowTxt === 'submit' || lowTxt === 'login' || lowTxt === 'continue' || lowTxt === 'verify')) {
                      return;
                    }

                    seenNodes.add(el);
                    var cat = (el.getAttribute('data-category') || el.getAttribute('data-group') || '').trim();
                    if (!cat && el.closest) {
                      var sec = el.closest('section, [data-section]');
                      var heading = sec ? sec.querySelector('h1,h2,h3,h4') : null;
                      cat = heading ? (heading.innerText || '').replace(/\s+/g, ' ').trim() : 'Live Channels';
                    }
                    if (!cat || cat.length > 48) cat = 'Live Channels';

                    var img = el.querySelector ? el.querySelector('img') : null;
                    var logoUrl = img ? (img.getAttribute('data-src') || img.getAttribute('src') || '').trim() : '';
                    var absPageUrl = '';
                    if (tag === 'a') {
                      absPageUrl = el.href || '';
                    } else if (el.querySelector) {
                      var aEl = el.querySelector('a[href]');
                      if (aEl) absPageUrl = aEl.href || '';
                    }

                    var token = 'bch_' + (idxCounter++);
                    var selectorStr = isFlutterSem ? token : '[data-beyond-idx="' + token + '"]';
                    window.__beyondElementMap[token] = el;
                    window.__beyondElementMap[selectorStr] = el;
                    if (rect && rect.width > 0 && rect.height > 0) {
                      var center = { cx: rect.left + rect.width / 2, cy: rect.top + rect.height / 2 };
                      window.__beyondCoordMap[token] = center;
                      window.__beyondCoordMap[selectorStr] = center;
                    }

                    if (!isFlutterSem) {
                      el.setAttribute('data-beyond-idx', token);
                      el.setAttribute('data-beyond-card', '1');
                      if (el.parentElement) {
                        parentCounts.set(el.parentElement, (parentCounts.get(el.parentElement) || 0) + 1);
                      }
                    }

                    channels.push({
                      id: token,
                      name: text,
                      category: cat,
                      logoUrl: logoUrl,
                      streamUrl: streamAttr,
                      pageUrl: absPageUrl,
                      actionSelector: selectorStr,
                      isLive: true
                    });
                  });

                  parentCounts.forEach(function(cnt, parentEl) {
                    if (cnt >= 1 && parentEl && parentEl.tagName && parentEl.tagName.toLowerCase() !== 'body') {
                      parentEl.setAttribute('data-beyond-grid', '1');
                    }
                  });

                  if (isVideoStage && videoTarget) {
                    document.body.setAttribute('data-beyond-video-mode', '1');
                    if (videoTarget.tagName && videoTarget.tagName.toLowerCase() !== 'flt-platform-view') {
                      videoTarget.setAttribute('data-beyond-video-target', '1');
                    }
                  } else {
                    document.body.removeAttribute('data-beyond-video-mode');
                    collectDeepNodes('[data-beyond-video-target="1"]').forEach(function(el) {
                      el.removeAttribute('data-beyond-video-target');
                    });
                  }

                  var catsOut = Array.from(categoriesSet).map(function(c) { return { name: c }; });
                  var payload = {
                    siteTitle: document.title || '',
                    categories: catsOut,
                    channels: channels,
                    hasFgCodeInput: hasAnyFgField,
                    fgCodeSubmitted: fgSubmitted,
                    isVideoStageActive: isVideoStage
                  };

                  if (window.BeyondWebsiteBridge && window.BeyondWebsiteBridge.onCatalogExtracted) {
                    window.BeyondWebsiteBridge.onCatalogExtracted(JSON.stringify(payload));
                  }
                };

                var scheduleThrottledScan = (function() {
                  var scanTimer = null;
                  return function(ms) {
                    if (scanTimer) clearTimeout(scanTimer);
                    scanTimer = setTimeout(function() {
                      if (window.__beyondRunScan) window.__beyondRunScan();
                    }, ms || 260);
                  };
                })();

                var attachShadowObservers = function() {
                  try {
                    var els = document.querySelectorAll('*');
                    for (var i = 0; i < els.length; i++) {
                      var sr = els[i].shadowRoot;
                      if (sr && !sr.__beyondShadowObserved) {
                        sr.__beyondShadowObserved = true;
                        new MutationObserver(function() {
                          scheduleThrottledScan(200);
                        }).observe(sr, { childList: true, subtree: true, attributes: true });
                      }
                    }
                  } catch (_) {}
                };

                window.__beyondRunScan = function() {
                  runObservationAndRedesign();
                  attachShadowObservers();
                };
                window.__beyondRunScan();

                if (!window.__beyondMutationObserver && document.documentElement) {
                  window.__beyondMutationObserver = new MutationObserver(function() {
                    scheduleThrottledScan(260);
                  });
                  window.__beyondMutationObserver.observe(document.documentElement, {
                    childList: true,
                    subtree: true
                  });
                }

                if (!window.__beyondHeartbeat) {
                  window.__beyondHeartbeat = setInterval(function() {
                    if (document.visibilityState === 'visible' && window.__beyondRunScan) {
                      window.__beyondRunScan();
                    }
                  }, 1100);
                }
              } catch (e) {
                if (window.BeyondWebsiteBridge && window.BeyondWebsiteBridge.onEngineError) {
                  window.BeyondWebsiteBridge.onEngineError(String(e && e.message ? e.message : e));
                }
              }
            })();
        """.trimIndent()
    }

    fun buildTriggerChannelScript(selector: String, channelName: String = ""): String {
        val quoted = JSONObject.quote(selector)
        val quotedName = JSONObject.quote(channelName.trim().lowercase(Locale.US))
        return """
            (function() {
              try {
                var sel = $quoted;
                var targetName = $quotedName;
                var findDeep = function(s, root) {
                  var r = root || document;
                  try {
                    if (r.querySelector && s && s.charAt(0) === '[') {
                      var m = r.querySelector(s);
                      if (m) return m;
                    }
                    var els = r.querySelectorAll ? r.querySelectorAll('*') : [];
                    for (var i = 0; i < els.length; i++) {
                      if (els[i].shadowRoot) {
                        var found = findDeep(s, els[i].shadowRoot);
                        if (found) return found;
                      }
                    }
                  } catch (_) {}
                  return null;
                };
                var findByNameDeep = function(label, root) {
                  if (!label) return null;
                  var r = root || document;
                  try {
                    var candidates = r.querySelectorAll ? r.querySelectorAll('flt-semantics, a, button, [role="button"], .card, .item, li') : [];
                    for (var i = 0; i < candidates.length; i++) {
                      var c = candidates[i];
                      var t = (c.getAttribute('aria-label') || c.getAttribute('title') || c.innerText || c.textContent || '').replace(/\s+/g, ' ').trim().toLowerCase();
                      if (t === label || (t.indexOf(label) >= 0 && t.length <= label.length + 12)) {
                        return c;
                      }
                    }
                    var els = r.querySelectorAll ? r.querySelectorAll('*') : [];
                    for (var j = 0; j < els.length; j++) {
                      if (els[j].shadowRoot) {
                        var nested = findByNameDeep(label, els[j].shadowRoot);
                        if (nested) return nested;
                      }
                    }
                  } catch (_) {}
                  return null;
                };
                var el = (window.__beyondElementMap && window.__beyondElementMap[sel]) || findDeep(sel, document);
                if (!el && targetName) {
                  el = findByNameDeep(targetName, document);
                }
                var coords = window.__beyondCoordMap ? window.__beyondCoordMap[sel] : null;
                if (el) {
                  try { el.focus(); } catch (_) {}
                  try { el.click(); } catch (_) {}
                } else if (coords) {
                  var target = document.querySelector('flutter-view, flt-glass-pane, canvas') || document.body;
                  var opts = { bubbles: true, cancelable: true, view: window, clientX: coords.cx, clientY: coords.cy };
                  try { target.dispatchEvent(new PointerEvent('pointerdown', opts)); } catch (_) {}
                  try { target.dispatchEvent(new PointerEvent('pointerup', opts)); } catch (_) {}
                  try { target.dispatchEvent(new MouseEvent('click', opts)); } catch (_) {}
                }
                setTimeout(function() {
                  if (window.__beyondRunScan) window.__beyondRunScan();
                }, 480);
              } catch (_) {}
            })();
        """.trimIndent()
    }

    fun buildExitVideoStageScript(): String {
        return """
            (function() {
              try {
                var stopInRoot = function(root) {
                  var r = root || document;
                  if (r.querySelectorAll) {
                    r.querySelectorAll('video').forEach(function(v) {
                      try { v.pause(); v.removeAttribute('src'); v.load(); } catch (_) {}
                      v.removeAttribute('data-beyond-video-target');
                    });
                    r.querySelectorAll('iframe[data-beyond-video-target="1"]').forEach(function(ifr) {
                      ifr.removeAttribute('data-beyond-video-target');
                    });
                    r.querySelectorAll('*').forEach(function(el) {
                      if (el.shadowRoot) stopInRoot(el.shadowRoot);
                    });
                  }
                };
                stopInRoot(document);
                document.body.removeAttribute('data-beyond-video-mode');
                setTimeout(function() {
                  if (window.__beyondRunScan) window.__beyondRunScan();
                }, 200);
              } catch (_) {}
            })();
        """.trimIndent()
    }
}
