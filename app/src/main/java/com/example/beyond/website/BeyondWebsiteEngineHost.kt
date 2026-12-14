package com.example.beyond.website

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Bitmap
import android.graphics.Color as AndroidColor
import android.os.Build
import android.view.MotionEvent
import android.view.View
import android.view.ViewConfiguration
import android.view.ViewGroup
import android.webkit.CookieManager
import android.webkit.JavascriptInterface
import android.webkit.WebChromeClient
import android.webkit.WebResourceError
import android.webkit.WebResourceRequest
import android.webkit.WebResourceResponse
import android.webkit.WebSettings
import android.webkit.WebView
import android.webkit.WebViewClient
import android.widget.FrameLayout
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import com.example.beyond.business.WebsiteIntegrationConfig
import com.example.live.data.models.LiveChannel
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlin.math.abs

private const val MOBILE_CHROME_USER_AGENT =
    "Mozilla/5.0 (Linux; Android 14; Pixel 8) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/126.0.0.0 Mobile Safari/537.36"

/**
 * Custom WebView that prevents outer HorizontalPager containers from hijacking vertical scrolling
 * inside the portal while preserving smooth hardware-accelerated momentum flings.
 */
private class BeyondPortalWebView(context: Context) : WebView(context) {
    private val touchSlop = ViewConfiguration.get(context).scaledTouchSlop
    private var downX = 0f
    private var downY = 0f

    override fun dispatchTouchEvent(ev: MotionEvent): Boolean {
        when (ev.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                downX = ev.x
                downY = ev.y
                parent?.requestDisallowInterceptTouchEvent(true)
            }
            MotionEvent.ACTION_MOVE -> {
                val dx = abs(ev.x - downX)
                val dy = abs(ev.y - downY)
                // Always lock parent swipe during vertical scroll or mild diagonal scroll
                if (dy >= dx * 0.5f || dy > touchSlop) {
                    parent?.requestDisallowInterceptTouchEvent(true)
                }
            }
            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                parent?.requestDisallowInterceptTouchEvent(false)
            }
        }
        return super.dispatchTouchEvent(ev)
    }

    override fun onTouchEvent(event: MotionEvent): Boolean {
        if (event.actionMasked == MotionEvent.ACTION_DOWN || event.actionMasked == MotionEvent.ACTION_MOVE) {
            parent?.requestDisallowInterceptTouchEvent(true)
        }
        return super.onTouchEvent(event)
    }
}

@Stable
class BeyondWebsiteEngineController {
    var phase by mutableStateOf(WebsiteEnginePhase.IDLE)
        internal set
    var catalog by mutableStateOf(WebsiteExtractedCatalog())
        internal set
    internal var networkCatalog by mutableStateOf(WebsiteExtractedCatalog())
    var errorMessage by mutableStateOf<String?>(null)
        internal set
    var loadProgress by mutableIntStateOf(0)
        internal set
    var canGoBack by mutableStateOf(false)
        internal set
    var viewMode by mutableStateOf(WebsitePortalViewMode.BEYOND_CARDS)
    var extractionSettledEmpty by mutableStateOf(false)
        internal set
    var userPinnedPortalMode by mutableStateOf(false)
    var hasCustomFullscreen by mutableStateOf(false)
        internal set
    var latestDetectedStreamUrl by mutableStateOf<String?>(null)
        internal set
    var latestDetectedHeaders by mutableStateOf<Map<String, String>>(emptyMap())
        internal set
    internal var reloadToken by mutableIntStateOf(0)
    internal var backToken by mutableIntStateOf(0)
    internal var exitVideoStageToken by mutableIntStateOf(0)
    internal var dismissCustomFullscreenToken by mutableIntStateOf(0)
    internal var pendingFgCodeApply by mutableStateOf<String?>(null)
    internal var triggerChannelRequest by mutableStateOf<WebsiteChannelItem?>(null)

    fun refresh() {
        errorMessage = null
        extractionSettledEmpty = false
        phase = WebsiteEnginePhase.LOADING
        reloadToken++
    }

    fun dismissCustomFullscreen() {
        dismissCustomFullscreenToken++
    }

    fun goBack() {
        if (hasCustomFullscreen) {
            dismissCustomFullscreen()
        } else if (catalog.isVideoStageActive) {
            exitVideoStage()
        } else {
            backToken++
        }
    }

    fun exitVideoStage() {
        catalog = catalog.copy(isVideoStageActive = false)
        userPinnedPortalMode = false
        viewMode = WebsitePortalViewMode.BEYOND_CARDS
        exitVideoStageToken++
    }

    fun applyFgCode(fgCode: String) {
        val clean = fgCode.trim()
        if (clean.isBlank()) return
        pendingFgCodeApply = clean
    }

    internal fun applyExtractedDomCatalog(dom: WebsiteExtractedCatalog) {
        val merged = mergePortalCatalogs(dom, networkCatalog)
        catalog = merged
        errorMessage = null
        if (merged.channels.isNotEmpty() || (merged.hasFgCodeInput && !merged.fgCodeSubmitted)) {
            extractionSettledEmpty = false
        }
        phase = if (merged.hasFgCodeInput && !merged.fgCodeSubmitted && merged.channels.isEmpty()) {
            WebsiteEnginePhase.FG_CODE_REQUIRED
        } else {
            WebsiteEnginePhase.READY
        }
        if (merged.isVideoStageActive) {
            viewMode = WebsitePortalViewMode.PORTAL
        } else if (merged.channels.isNotEmpty() && !userPinnedPortalMode) {
            viewMode = WebsitePortalViewMode.BEYOND_CARDS
        }
    }

    internal fun applyNetworkCatalog(net: WebsiteExtractedCatalog) {
        if (net.channels.isEmpty()) return
        val combinedNet = if (networkCatalog.channels.isEmpty()) {
            net
        } else {
            mergePortalCatalogs(net, networkCatalog)
        }
        networkCatalog = combinedNet
        val merged = mergePortalCatalogs(catalog.copy(channels = emptyList(), categories = emptyList()), combinedNet)
            .let { if (catalog.channels.isNotEmpty()) mergePortalCatalogs(catalog, combinedNet) else it }
        catalog = merged.copy(
            siteTitle = catalog.siteTitle.ifBlank { net.siteTitle },
            hasFgCodeInput = catalog.hasFgCodeInput,
            fgCodeSubmitted = catalog.fgCodeSubmitted,
            isVideoStageActive = catalog.isVideoStageActive
        )
        extractionSettledEmpty = false
        errorMessage = null
        phase = WebsiteEnginePhase.READY
        if (!catalog.isVideoStageActive && !userPinnedPortalMode) {
            viewMode = WebsitePortalViewMode.BEYOND_CARDS
        }
    }

    fun injectCatalogForTesting(extracted: WebsiteExtractedCatalog) {
        catalog = extracted
        errorMessage = null
        viewMode = WebsitePortalViewMode.BEYOND_CARDS
        phase = if (extracted.hasFgCodeInput && !extracted.fgCodeSubmitted && extracted.channels.isEmpty()) {
            WebsiteEnginePhase.FG_CODE_REQUIRED
        } else {
            WebsiteEnginePhase.READY
        }
    }
}

private fun mergePortalCatalogs(
    primary: WebsiteExtractedCatalog,
    secondary: WebsiteExtractedCatalog
): WebsiteExtractedCatalog {
    if (primary.channels.isEmpty() && secondary.channels.isEmpty()) {
        return primary
    }
    if (primary.channels.isEmpty()) {
        return primary.copy(
            siteTitle = primary.siteTitle.ifBlank { secondary.siteTitle },
            categories = secondary.categories,
            channels = secondary.channels
        )
    }
    if (secondary.channels.isEmpty()) {
        return primary
    }

    val secondaryByName = secondary.channels.associateBy {
        it.name.trim().lowercase(java.util.Locale.US)
    }
    val seenNames = mutableSetOf<String>()
    val mergedChannels = buildList {
        primary.channels.forEach { ch ->
            val key = ch.name.trim().lowercase(java.util.Locale.US)
            seenNames.add(key)
            val match = secondaryByName[key]
            if (match != null) {
                add(
                    ch.copy(
                        logoUrl = ch.logoUrl.ifBlank { match.logoUrl },
                        streamUrl = ch.streamUrl.ifBlank { match.streamUrl },
                        category = if (ch.category == "Live Channels" && match.category.isNotBlank()) match.category else ch.category
                    )
                )
            } else {
                add(ch)
            }
        }
        secondary.channels.forEach { ch ->
            val key = ch.name.trim().lowercase(java.util.Locale.US)
            if (seenNames.add(key)) {
                add(ch)
            }
        }
    }
    val cats = mergedChannels.groupBy { it.category }.entries.map { (cat, list) ->
        WebsiteCategoryItem(
            id = cat.lowercase(java.util.Locale.US).replace(Regex("[^a-z0-9]+"), "_").trim('_'),
            name = cat,
            channelCount = list.size
        )
    }
    return primary.copy(
        siteTitle = primary.siteTitle.ifBlank { secondary.siteTitle },
        categories = cats,
        channels = mergedChannels
    )
}

@Composable
fun rememberWebsiteEngineController(): BeyondWebsiteEngineController {
    return remember { BeyondWebsiteEngineController() }
}

@SuppressLint("SetJavaScriptEnabled", "JavascriptInterface")
@Composable
fun BeyondWebsiteEngineHost(
    config: WebsiteIntegrationConfig,
    effectiveFgCode: String,
    controller: BeyondWebsiteEngineController,
    injectedTestCatalog: WebsiteExtractedCatalog? = null,
    onWatchResolvedChannel: (LiveChannel) -> Unit = {},
    directPortalMode: Boolean = false,
    isPortalVisible: Boolean = true,
    isActiveLifecycleHost: Boolean = true,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val coroutineScope = rememberCoroutineScope()
    val urlError = remember(config.websiteUrl) {
        if (!config.isLiveSectionVisible) null
        else WebsiteAdPopupBlocker.validateWebsiteUrl(config.websiteUrl)
    }
    val originHost = remember(config.websiteUrl) {
        WebsiteAdPopupBlocker.extractHost(config.websiteUrl)
    }
    val isRobolectric = remember {
        Build.FINGERPRINT.equals("robolectric", ignoreCase = true)
    }

    // Load cached channels instantly on open so UI renders immediately without lag
    LaunchedEffect(config.websiteUrl, injectedTestCatalog) {
        if (injectedTestCatalog != null) {
            controller.injectCatalogForTesting(injectedTestCatalog)
        } else if (config.isLiveSectionVisible && urlError == null && controller.catalog.channels.isEmpty()) {
            val cached = WebsitePortalCache.load(context, config.websiteUrl)
            if (cached != null && cached.channels.isNotEmpty()) {
                controller.catalog = cached
                controller.phase = WebsiteEnginePhase.READY
            }
        }
    }

    LaunchedEffect(config.websiteUrl, urlError, config.enabled) {
        if (!config.isLiveSectionVisible) {
            controller.phase = WebsiteEnginePhase.IDLE
            controller.errorMessage = null
            controller.canGoBack = false
            return@LaunchedEffect
        }
        if (urlError != null) {
            controller.phase = WebsiteEnginePhase.ERROR
            controller.errorMessage = urlError
            return@LaunchedEffect
        }
        if (injectedTestCatalog == null && controller.catalog.channels.isEmpty()) {
            controller.extractionSettledEmpty = false
            controller.phase = WebsiteEnginePhase.LOADING
        }
    }

    // Never trap the user on an infinite loading screen if a site stalls or renders CanvasKit without HTML channels
    LaunchedEffect(
        controller.phase,
        controller.catalog.channels.isEmpty(),
        controller.catalog.hasFgCodeInput,
        controller.catalog.isVideoStageActive,
        config.websiteUrl,
        injectedTestCatalog,
        directPortalMode
    ) {
        if (isRobolectric || injectedTestCatalog != null || !config.isLiveSectionVisible || urlError != null) {
            return@LaunchedEffect
        }
        if (controller.phase == WebsiteEnginePhase.LOADING && controller.catalog.channels.isEmpty()) {
            delay(10_000L)
            if (controller.phase == WebsiteEnginePhase.LOADING) {
                controller.phase = WebsiteEnginePhase.READY
            }
        } else if (!directPortalMode &&
            controller.phase == WebsiteEnginePhase.READY &&
            controller.catalog.channels.isEmpty() &&
            !controller.catalog.hasFgCodeInput &&
            !controller.catalog.isVideoStageActive &&
            !controller.extractionSettledEmpty
        ) {
            delay(2_800L)
            if (controller.catalog.channels.isEmpty() &&
                !controller.catalog.hasFgCodeInput &&
                !controller.catalog.isVideoStageActive
            ) {
                controller.extractionSettledEmpty = true
                if (!controller.userPinnedPortalMode) {
                    controller.viewMode = WebsitePortalViewMode.PORTAL
                }
            }
        }
    }

    var webViewRef by remember { mutableStateOf<WebView?>(null) }
    var lastHandledBackToken by remember { mutableIntStateOf(0) }
    var lastHandledReloadToken by remember { mutableIntStateOf(0) }
    var lastHandledExitVideoToken by remember { mutableIntStateOf(0) }
    var lastHandledDismissFullscreenToken by remember { mutableIntStateOf(0) }
    var loadedRootUrl by remember { mutableStateOf("") }
    var hasInitialLoadSettled by remember { mutableStateOf(false) }
    var previousPortalVisibility by remember { mutableStateOf(isPortalVisible) }
    var customFullscreenView by remember { mutableStateOf<View?>(null) }
    var customViewCallback by remember { mutableStateOf<WebChromeClient.CustomViewCallback?>(null) }
    var fullscreenContainerRef by remember { mutableStateOf<FrameLayout?>(null) }

    LaunchedEffect(controller.dismissCustomFullscreenToken) {
        if (controller.dismissCustomFullscreenToken > lastHandledDismissFullscreenToken) {
            lastHandledDismissFullscreenToken = controller.dismissCustomFullscreenToken
            fullscreenContainerRef?.apply {
                removeAllViews()
                visibility = View.GONE
            }
            runCatching { customViewCallback?.onCustomViewHidden() }
            customFullscreenView = null
            customViewCallback = null
            controller.hasCustomFullscreen = false
        }
    }

    LaunchedEffect(isPortalVisible, isActiveLifecycleHost, hasInitialLoadSettled, webViewRef) {
        val wv = webViewRef ?: return@LaunchedEffect
        wv.visibility = if (isPortalVisible) View.VISIBLE else View.INVISIBLE
        if (isPortalVisible) {
            runCatching {
                wv.onResume()
                wv.resumeTimers()
            }
            if (controller.phase == WebsiteEnginePhase.ERROR && urlError == null) {
                controller.refresh()
            }
        } else {
            if (previousPortalVisibility) {
                fullscreenContainerRef?.apply {
                    removeAllViews()
                    visibility = View.GONE
                }
                runCatching { customViewCallback?.onCustomViewHidden() }
                customFullscreenView = null
                customViewCallback = null
                controller.hasCustomFullscreen = false
                if (!isRobolectric) {
                    wv.evaluateJavascript(WebsiteTransformationBridge.buildPausePortalMediaScript(), null)
                }
                runCatching { CookieManager.getInstance().flush() }
            }
            if (hasInitialLoadSettled && !isActiveLifecycleHost) {
                runCatching { wv.onPause() }
            } else {
                runCatching {
                    wv.onResume()
                    wv.resumeTimers()
                }
            }
        }
        previousPortalVisibility = isPortalVisible
    }

    LaunchedEffect(controller.backToken, webViewRef) {
        if (controller.backToken > lastHandledBackToken) {
            lastHandledBackToken = controller.backToken
            val wv = webViewRef
            if (wv != null && wv.canGoBack()) {
                wv.goBack()
                controller.canGoBack = wv.canGoBack()
            }
        }
    }

    LaunchedEffect(controller.exitVideoStageToken, webViewRef) {
        if (controller.exitVideoStageToken > lastHandledExitVideoToken) {
            lastHandledExitVideoToken = controller.exitVideoStageToken
            val wv = webViewRef
            if (wv != null && !isRobolectric) {
                wv.evaluateJavascript(WebsiteTransformationBridge.buildExitVideoStageScript(), null)
                if (wv.canGoBack()) {
                    wv.goBack()
                    controller.canGoBack = wv.canGoBack()
                }
            }
            controller.catalog = controller.catalog.copy(isVideoStageActive = false)
            controller.viewMode = WebsitePortalViewMode.BEYOND_CARDS
        }
    }

    LaunchedEffect(controller.reloadToken, webViewRef, config.websiteUrl) {
        if (controller.reloadToken > lastHandledReloadToken) {
            lastHandledReloadToken = controller.reloadToken
            val wv = webViewRef
            if (wv != null && urlError == null) {
                if (wv.url.isNullOrBlank() || wv.url == "about:blank") {
                    wv.loadUrl(config.websiteUrl)
                } else {
                    wv.reload()
                }
            }
        }
    }

    LaunchedEffect(controller.triggerChannelRequest, webViewRef, config.websiteUrl) {
        val ch = controller.triggerChannelRequest ?: return@LaunchedEffect
        controller.triggerChannelRequest = null

        val direct = ch.streamUrl.trim()
        val directIsMedia = WebsiteAdPopupBlocker.isEssentialMediaUrl(direct)
        if (direct.isNotBlank() && directIsMedia) {
            onWatchResolvedChannel(
                ch.copy(headers = ch.headers.ifEmpty { controller.latestDetectedHeaders })
                    .toLiveChannel(config.effectiveDisplayName(), config.websiteUrl)
            )
            return@LaunchedEffect
        }

        controller.latestDetectedStreamUrl = null
        controller.phase = WebsiteEnginePhase.RESOLVING_CHANNEL

        val wv = webViewRef
        if (wv != null && !isRobolectric) {
            if (ch.actionSelector.isNotBlank() || ch.name.isNotBlank()) {
                wv.evaluateJavascript(
                    WebsiteTransformationBridge.buildTriggerChannelScript(ch.actionSelector, ch.name),
                    null
                )
            } else if (ch.pageUrl.isNotBlank() && WebsiteAdPopupBlocker.validateWebsiteUrl(ch.pageUrl) == null) {
                wv.loadUrl(ch.pageUrl)
            }
            var waitedMs = 0L
            while (waitedMs < 2800L &&
                controller.latestDetectedStreamUrl.isNullOrBlank() &&
                !controller.catalog.isVideoStageActive
            ) {
                delay(150L)
                waitedMs += 150L
            }
        }

        val captured = controller.latestDetectedStreamUrl?.takeIf { it.isNotBlank() }
        controller.phase = WebsiteEnginePhase.READY

        if (!captured.isNullOrBlank()) {
            onWatchResolvedChannel(
                ch.copy(
                    streamUrl = captured,
                    headers = controller.latestDetectedHeaders,
                    preferWebPlayer = false
                ).toLiveChannel(config.effectiveDisplayName(), config.websiteUrl)
            )
        } else if (controller.catalog.isVideoStageActive) {
            controller.viewMode = WebsitePortalViewMode.PORTAL
        } else if (isRobolectric || wv == null ||
            (ch.pageUrl.isNotBlank() && !ch.pageUrl.equals(config.websiteUrl, ignoreCase = true))
        ) {
            onWatchResolvedChannel(
                ch.copy(
                    streamUrl = ch.streamUrl.ifBlank { ch.pageUrl.ifBlank { config.websiteUrl } },
                    preferWebPlayer = !WebsiteAdPopupBlocker.isEssentialMediaUrl(ch.streamUrl)
                ).toLiveChannel(config.effectiveDisplayName(), config.websiteUrl)
            )
        }
    }

    LaunchedEffect(effectiveFgCode, controller.pendingFgCodeApply, webViewRef, config.adBlockEnabled, config.popupBlockEnabled, directPortalMode) {
        val codeToApply = (controller.pendingFgCodeApply ?: effectiveFgCode).trim()
        val wv = webViewRef ?: return@LaunchedEffect
        if (!isRobolectric && config.isLiveSectionVisible && urlError == null) {
            val script = if (directPortalMode) {
                WebsiteTransformationBridge.buildLightweightPortalScript(
                    fgCodeToApply = codeToApply.takeIf { it.isNotBlank() },
                    popupBlockEnabled = config.popupBlockEnabled
                )
            } else {
                WebsiteTransformationBridge.buildExtractionAndSanitizationScript(
                    fgCodeToApply = codeToApply.takeIf { it.isNotBlank() },
                    adBlockEnabled = config.adBlockEnabled,
                    popupBlockEnabled = config.popupBlockEnabled
                )
            }
            wv.evaluateJavascript(script, null)
            controller.pendingFgCodeApply = null
        }
    }

    DisposableEffect(Unit) {
        onDispose {
            runCatching { customViewCallback?.onCustomViewHidden() }
            customFullscreenView = null
            customViewCallback = null
            webViewRef?.let { wv ->
                runCatching {
                    CookieManager.getInstance().flush()
                    wv.stopLoading()
                    wv.removeJavascriptInterface("BeyondWebsiteBridge")
                    wv.loadUrl("about:blank")
                    wv.onPause()
                    wv.removeAllViews()
                    wv.destroy()
                }
            }
            webViewRef = null
        }
    }

    Box(
        modifier = modifier
            .fillMaxSize()
            .background(Color(0xFF08090C))
            .testTag("website_portal_webview_stage")
    ) {
        if (!isRobolectric && config.isLiveSectionVisible && urlError == null && injectedTestCatalog == null) {
            AndroidView(
                factory = { ctx ->
                    BeyondPortalWebView(ctx).apply {
                        setBackgroundColor(AndroidColor.parseColor("#08090C"))
                        setLayerType(View.LAYER_TYPE_HARDWARE, null)
                        isVerticalScrollBarEnabled = true
                        isHorizontalScrollBarEnabled = false
                        overScrollMode = View.OVER_SCROLL_IF_CONTENT_SCROLLS
                        layoutParams = ViewGroup.LayoutParams(
                            ViewGroup.LayoutParams.MATCH_PARENT,
                            ViewGroup.LayoutParams.MATCH_PARENT
                        )
                        runCatching {
                            CookieManager.getInstance().setAcceptCookie(true)
                            CookieManager.getInstance().setAcceptThirdPartyCookies(this, true)
                        }
                        settings.apply {
                            javaScriptEnabled = true
                            domStorageEnabled = true
                            databaseEnabled = true
                            cacheMode = WebSettings.LOAD_DEFAULT
                            mediaPlaybackRequiresUserGesture = false
                            useWideViewPort = true
                            loadWithOverviewMode = true
                            builtInZoomControls = false
                            displayZoomControls = false
                            userAgentString = MOBILE_CHROME_USER_AGENT
                            allowFileAccess = false
                            allowContentAccess = false
                            mixedContentMode = WebSettings.MIXED_CONTENT_COMPATIBILITY_MODE
                            setSupportMultipleWindows(!config.popupBlockEnabled)
                            javaScriptCanOpenWindowsAutomatically = !config.popupBlockEnabled
                        }

                        visibility = if (isPortalVisible) View.VISIBLE else View.INVISIBLE

                        fun injectBeyondSkin(targetWebView: WebView?) {
                            val fg = (controller.pendingFgCodeApply ?: effectiveFgCode).takeIf { it.isNotBlank() }
                            val script = if (directPortalMode) {
                                WebsiteTransformationBridge.buildLightweightPortalScript(
                                    fgCodeToApply = fg,
                                    popupBlockEnabled = config.popupBlockEnabled
                                )
                            } else {
                                WebsiteTransformationBridge.buildExtractionAndSanitizationScript(
                                    fgCodeToApply = fg,
                                    adBlockEnabled = config.adBlockEnabled,
                                    popupBlockEnabled = config.popupBlockEnabled
                                )
                            }
                            targetWebView?.evaluateJavascript(script, null)
                        }

                        val bridge = object {
                            @JavascriptInterface
                            fun onCatalogExtracted(rawJson: String) {
                                val parsed = WebsiteTransformationBridge.parseExtractedCatalogJson(rawJson, config.websiteUrl)
                                coroutineScope.launch {
                                    if (parsed.channels.isNotEmpty() || !parsed.hasFgCodeInput) {
                                        controller.applyExtractedDomCatalog(parsed)
                                    } else {
                                        controller.catalog = controller.catalog.copy(
                                            hasFgCodeInput = parsed.hasFgCodeInput,
                                            fgCodeSubmitted = parsed.fgCodeSubmitted,
                                            isVideoStageActive = parsed.isVideoStageActive
                                        )
                                        controller.errorMessage = null
                                        if (controller.catalog.channels.isEmpty() &&
                                            parsed.hasFgCodeInput && !parsed.fgCodeSubmitted
                                        ) {
                                            controller.phase = WebsiteEnginePhase.FG_CODE_REQUIRED
                                        } else {
                                            controller.phase = WebsiteEnginePhase.READY
                                        }
                                    }
                                    if (controller.catalog.channels.isNotEmpty()) {
                                        WebsitePortalCache.save(ctx.applicationContext, config.websiteUrl, controller.catalog)
                                    }
                                }
                            }

                            @JavascriptInterface
                            fun onNetworkJsonCaptured(requestUrl: String, rawJson: String) {
                                val (netCatalog, netStream) = WebsiteTransformationBridge.extractCatalogFromNetworkJson(
                                    rawJson = rawJson,
                                    requestUrl = requestUrl,
                                    originUrl = config.websiteUrl
                                )
                                coroutineScope.launch {
                                    if (!netStream.isNullOrBlank()) {
                                        controller.latestDetectedStreamUrl = netStream
                                        if (!controller.latestDetectedHeaders.containsKey("Referer")) {
                                            controller.latestDetectedHeaders = mapOf("Referer" to config.websiteUrl)
                                        }
                                    }
                                    if (netCatalog.channels.isNotEmpty()) {
                                        controller.applyNetworkCatalog(netCatalog)
                                        WebsitePortalCache.save(ctx.applicationContext, config.websiteUrl, controller.catalog)
                                    }
                                }
                            }

                            @JavascriptInterface
                            fun onStreamDetected(rawJson: String) {
                                val resolved = WebsiteTransformationBridge.parseResolvedStreamJson(rawJson, config.websiteUrl)
                                    ?: return
                                coroutineScope.launch {
                                    controller.latestDetectedStreamUrl = resolved.first
                                    if (resolved.second.isNotEmpty()) {
                                        controller.latestDetectedHeaders = resolved.second
                                    }
                                }
                            }

                            @JavascriptInterface
                            fun onEngineError(msg: String) {
                                coroutineScope.launch {
                                    if (controller.phase == WebsiteEnginePhase.LOADING) {
                                        controller.phase = WebsiteEnginePhase.READY
                                    }
                                }
                            }
                        }
                        addJavascriptInterface(bridge, "BeyondWebsiteBridge")

                        webChromeClient = object : WebChromeClient() {
                            override fun onProgressChanged(view: WebView?, newProgress: Int) {
                                controller.loadProgress = newProgress
                                if (newProgress >= 15 && !directPortalMode) {
                                    view?.evaluateJavascript(
                                        WebsiteTransformationBridge.buildEarlyBootstrapScript(config.popupBlockEnabled),
                                        null
                                    )
                                }
                                if (newProgress >= 55) {
                                    injectBeyondSkin(view)
                                }
                                if (newProgress >= 85 && controller.phase == WebsiteEnginePhase.LOADING) {
                                    controller.phase = WebsiteEnginePhase.READY
                                }
                            }

                            override fun onCreateWindow(
                                view: WebView?,
                                isDialog: Boolean,
                                isUserGesture: Boolean,
                                resultMsg: android.os.Message?
                            ): Boolean = false

                            override fun onShowCustomView(view: View?, callback: CustomViewCallback?) {
                                val container = fullscreenContainerRef
                                if (view == null || container == null) {
                                    callback?.onCustomViewHidden()
                                    return
                                }
                                if (customFullscreenView != null) {
                                    callback?.onCustomViewHidden()
                                    return
                                }
                                container.removeAllViews()
                                container.addView(
                                    view,
                                    FrameLayout.LayoutParams(
                                        ViewGroup.LayoutParams.MATCH_PARENT,
                                        ViewGroup.LayoutParams.MATCH_PARENT
                                    )
                                )
                                container.visibility = View.VISIBLE
                                customFullscreenView = view
                                customViewCallback = callback
                                controller.hasCustomFullscreen = true
                            }

                            override fun onHideCustomView() {
                                fullscreenContainerRef?.apply {
                                    removeAllViews()
                                    visibility = View.GONE
                                }
                                runCatching { customViewCallback?.onCustomViewHidden() }
                                customFullscreenView = null
                                customViewCallback = null
                                controller.hasCustomFullscreen = false
                            }
                        }

                        webViewClient = object : WebViewClient() {
                            override fun shouldInterceptRequest(
                                view: WebView?,
                                request: WebResourceRequest?
                            ): WebResourceResponse? {
                                val target = request?.url?.toString().orEmpty()
                                if (target.isBlank()) return super.shouldInterceptRequest(view, request)

                                if (WebsiteAdPopupBlocker.shouldBlockRequest(
                                        url = target,
                                        originHost = originHost,
                                        adBlockEnabled = config.adBlockEnabled,
                                        popupBlockEnabled = config.popupBlockEnabled
                                    )
                                ) {
                                    return WebsiteAdPopupBlocker.emptyBlockedResponse()
                                }

                                if (WebsiteAdPopupBlocker.isEssentialMediaUrl(target) &&
                                    (target.contains(".m3u8", ignoreCase = true) ||
                                        target.contains(".mpd", ignoreCase = true) ||
                                        target.contains(".mp4", ignoreCase = true))
                                ) {
                                    val headers = request?.requestHeaders.orEmpty()
                                        .filterKeys {
                                            it.equals("Referer", true) ||
                                                it.equals("Origin", true) ||
                                                it.equals("User-Agent", true)
                                        }
                                        .toMutableMap()
                                    if (!headers.containsKey("Referer")) {
                                        headers["Referer"] = config.websiteUrl
                                    }
                                    coroutineScope.launch {
                                        controller.latestDetectedStreamUrl = target
                                        controller.latestDetectedHeaders = headers
                                    }
                                }
                                return super.shouldInterceptRequest(view, request)
                            }

                            override fun shouldOverrideUrlLoading(
                                view: WebView?,
                                request: WebResourceRequest?
                            ): Boolean {
                                val targetUrl = request?.url?.toString().orEmpty()
                                return WebsiteAdPopupBlocker.shouldOverrideNavigation(
                                    targetUrl = targetUrl,
                                    originHost = originHost,
                                    isForMainFrame = request?.isForMainFrame == true,
                                    isRedirect = request?.isRedirect == true,
                                    popupBlockEnabled = config.popupBlockEnabled
                                )
                            }

                            override fun onPageStarted(view: WebView?, url: String?, favicon: Bitmap?) {
                                controller.errorMessage = null
                                controller.loadProgress = 12
                                controller.canGoBack = view?.canGoBack() == true
                                if (controller.catalog.channels.isEmpty()) {
                                    controller.extractionSettledEmpty = false
                                }
                                if (controller.phase != WebsiteEnginePhase.RESOLVING_CHANNEL) {
                                    controller.phase = WebsiteEnginePhase.LOADING
                                }
                                if (!directPortalMode) {
                                    view?.evaluateJavascript(
                                        WebsiteTransformationBridge.buildEarlyBootstrapScript(config.popupBlockEnabled),
                                        null
                                    )
                                }
                            }

                            override fun onPageCommitVisible(view: WebView?, url: String?) {
                                injectBeyondSkin(view)
                            }

                            override fun onPageFinished(view: WebView?, url: String?) {
                                controller.loadProgress = 100
                                controller.canGoBack = view?.canGoBack() == true
                                hasInitialLoadSettled = true
                                if (controller.phase == WebsiteEnginePhase.LOADING) {
                                    controller.phase = WebsiteEnginePhase.READY
                                }
                                runCatching { CookieManager.getInstance().flush() }
                                injectBeyondSkin(view)
                                if (!directPortalMode) {
                                    coroutineScope.launch {
                                        delay(900L)
                                        injectBeyondSkin(view)
                                    }
                                }
                            }

                            override fun onReceivedError(
                                view: WebView?,
                                request: WebResourceRequest?,
                                error: WebResourceError?
                            ) {
                                if (request?.isForMainFrame == true) {
                                    controller.phase = WebsiteEnginePhase.ERROR
                                    controller.errorMessage = error?.description?.toString()?.ifBlank { null }
                                        ?: "Unable to load configured website"
                                }
                            }
                        }

                        webViewRef = this
                        loadedRootUrl = config.websiteUrl
                        loadUrl(config.websiteUrl)
                    }
                },
                update = { wv ->
                    wv.visibility = if (isPortalVisible) View.VISIBLE else View.INVISIBLE
                    wv.settings.setSupportMultipleWindows(!config.popupBlockEnabled)
                    wv.settings.javaScriptCanOpenWindowsAutomatically = !config.popupBlockEnabled
                    if (loadedRootUrl != config.websiteUrl && config.websiteUrl.isNotBlank()) {
                        hasInitialLoadSettled = false
                        loadedRootUrl = config.websiteUrl
                        wv.loadUrl(config.websiteUrl)
                    }
                },
                modifier = Modifier.fillMaxSize()
            )

            AndroidView(
                factory = { ctx ->
                    FrameLayout(ctx).apply {
                        setBackgroundColor(AndroidColor.BLACK)
                        visibility = View.GONE
                        fullscreenContainerRef = this
                    }
                },
                modifier = Modifier.fillMaxSize()
            )
        }

        if (isPortalVisible && controller.phase == WebsiteEnginePhase.LOADING && controller.loadProgress in 1..95) {
            LinearProgressIndicator(
                progress = { (controller.loadProgress / 100f).coerceIn(0.05f, 1f) },
                color = Color.White,
                trackColor = Color(0xFF2A2E37),
                modifier = Modifier
                    .fillMaxWidth()
                    .height(2.5.dp)
                    .align(Alignment.TopCenter)
            )
        }
    }
}
