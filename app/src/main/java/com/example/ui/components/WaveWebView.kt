package com.example.ui.components

import android.annotation.SuppressLint
import android.content.Intent
import android.graphics.Bitmap
import android.net.Uri
import android.os.Message
import android.view.MotionEvent
import android.view.ViewGroup
import android.webkit.CookieManager
import android.webkit.JavascriptInterface
import android.webkit.RenderProcessGoneDetail
import android.webkit.ValueCallback
import android.webkit.WebChromeClient
import android.webkit.WebResourceError
import android.webkit.WebResourceRequest
import android.webkit.WebSettings
import android.webkit.WebStorage
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.ime
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.windowInsetsBottomHeight
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.Lock
import androidx.compose.material.icons.outlined.Public
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.example.domain.model.PostFilterDecision
import com.example.engine.WaveFilteringEngine
import org.json.JSONObject

/**
 * Canonical mobile Facebook URLs used across WaveWebView.
 */
object WaveWebUrls {
    const val FACEBOOK_HOME = "https://m.facebook.com/"
    const val FACEBOOK_LOGIN = "https://m.facebook.com/login/"
    const val FACEBOOK_MBASIC_LOGIN = "https://mbasic.facebook.com/login/"
    const val FACEBOOK_NOTIFICATIONS = "https://m.facebook.com/notifications.php"
    const val FACEBOOK_COMPOSER = "https://m.facebook.com/composer/mbasic/"
}

/**
 * Pure-Kotlin helper utilities for URL sanitization, clean mobile Chrome User-Agent derivation,
 * and Facebook cookie session detection (`c_user`).
 */
object WaveWebViewHelpers {

    const val FALLBACK_MOBILE_CHROME_UA =
        "Mozilla/5.0 (Linux; Android 14; Pixel 8) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/131.0.6778.135 Mobile Safari/537.36"

    private val wvTokenRegex = Regex(";\\s*wv(?=\\))", RegexOption.IGNORE_CASE)
    private val versionTokenRegex = Regex("Version/\\d+(?:\\.\\d+)*\\s*", RegexOption.IGNORE_CASE)

    private val explicitSchemeRegex = Regex("^([a-zA-Z][a-zA-Z0-9+.-]*):(.*)$")
    private val knownColonSchemes = setOf(
        "http", "https", "javascript", "file", "data", "intent",
        "fb", "fb-messenger", "market", "mailto", "tel", "sms", "about", "blob"
    )

    fun extractExplicitScheme(raw: String): String? {
        val trimmed = raw.trim()
        if (trimmed.isEmpty()) return null
        val match = explicitSchemeRegex.matchEntire(trimmed) ?: return null
        val candidate = match.groupValues[1].lowercase()
        val rest = match.groupValues[2]
        return if (rest.startsWith("//") || candidate in knownColonSchemes) {
            candidate
        } else {
            null
        }
    }

    fun sanitizeUrl(raw: String, fallbackUrl: String = WaveWebUrls.FACEBOOK_HOME): String {
        val trimmed = raw.trim()
        if (trimmed.isEmpty()) return fallbackUrl
        val lower = trimmed.lowercase()
        return when {
            lower.startsWith("https://") || lower.startsWith("http://") -> trimmed
            lower.startsWith("javascript:") || lower.startsWith("file:") || lower.startsWith("data:") -> fallbackUrl
            else -> "https://$trimmed"
        }
    }

    fun isAllowedWebScheme(scheme: String?): Boolean {
        val normalized = scheme?.lowercase().orEmpty()
        return normalized == "http" || normalized == "https"
    }

    fun deriveCleanMobileUserAgent(systemDefaultUa: String?): String {
        if (systemDefaultUa.isNullOrBlank()) return FALLBACK_MOBILE_CHROME_UA
        var cleaned = wvTokenRegex.replace(systemDefaultUa, "")
        cleaned = versionTokenRegex.replace(cleaned, "")
        cleaned = cleaned.replace(Regex("\\s{2,}"), " ").trim()
        return if (cleaned.contains("Chrome/", ignoreCase = true) && cleaned.contains("Mobile", ignoreCase = true)) {
            cleaned
        } else {
            FALLBACK_MOBILE_CHROME_UA
        }
    }

    fun hasFacebookSessionCookie(cookieHeader: String?): Boolean {
        if (cookieHeader.isNullOrBlank()) return false
        return cookieHeader.split(';').any { part ->
            val trimmed = part.trim()
            trimmed.startsWith("c_user=") && trimmed.length > "c_user=".length
        }
    }
}

/**
 * Reusable configuration for [WaveWebView].
 */
data class WaveWebViewConfig(
    val initialUrl: String = WaveWebUrls.FACEBOOK_HOME,
    val enableJavaScript: Boolean = true,
    val persistCookies: Boolean = true,
    val supportMultipleWindows: Boolean = true,
    val allowFileChooser: Boolean = true
)

/**
 * Optional local semantic filtering & live DOM extraction hooks attached to [WaveWebView].
 */
data class WaveWebFilterHooks(
    val filteringEnabled: Boolean,
    val onEvaluatePost: (postId: String, textSnippet: String) -> PostFilterDecision,
    val onAllowTopicTemporarily: (topicId: String) -> Unit,
    val onExtractedFeedItem: ((itemJson: String, imageDataUrl: String?) -> Unit)? = null,
    val onPassiveEngagement: ((topicId: String?, postText: String, delta: Float) -> Unit)? = null
)

/**
 * Independent state & imperative controller for [WaveWebView].
 */
@Stable
class WaveWebViewState(initialUrl: String) {
    var currentUrl by mutableStateOf(initialUrl)
        internal set
    var pageTitle by mutableStateOf("")
        internal set
    var loadProgress by mutableIntStateOf(0)
        internal set
    var isLoading by mutableStateOf(true)
        internal set
    var canGoBack by mutableStateOf(false)
        internal set
    var canGoForward by mutableStateOf(false)
        internal set
    var isLoggedIn by mutableStateOf(false)
        internal set
    var isReadabilityModeEnabled by mutableStateOf(false)
        internal set
    var errorMessage by mutableStateOf<String?>(null)
        internal set
    var popupWebView by mutableStateOf<WebView?>(null)
        internal set

    internal var webView: WebView? = null
    private var urlFilterCallback: ((Uri) -> Boolean)? = null
    private var stringUrlFilterCallback: ((String) -> Boolean)? = null

    fun setUrlFilter(callback: ((Uri) -> Boolean)?) {
        urlFilterCallback = callback
        stringUrlFilterCallback = null
    }

    internal fun setRawUrlFilter(callback: ((String) -> Boolean)?) {
        stringUrlFilterCallback = callback
    }

    internal fun isUrlAllowed(uri: Uri): Boolean {
        if (!WaveWebViewHelpers.isAllowedWebScheme(uri.scheme)) {
            return false
        }
        val strFilter = stringUrlFilterCallback
        if (strFilter != null && !strFilter(uri.toString())) {
            return false
        }
        val callback = urlFilterCallback ?: return true
        return try {
            callback(uri)
        } catch (_: Throwable) {
            true
        }
    }

    internal fun isUrlStringAllowed(url: String): Boolean {
        val explicitScheme = WaveWebViewHelpers.extractExplicitScheme(url)
        if (explicitScheme != null && !WaveWebViewHelpers.isAllowedWebScheme(explicitScheme)) {
            return false
        }
        val normalized = WaveWebViewHelpers.sanitizeUrl(url)
        val strFilter = stringUrlFilterCallback
        if (strFilter != null && !strFilter(normalized)) {
            return false
        }
        val callback = urlFilterCallback ?: return true
        val parsedUri = try {
            Uri.parse(normalized)
        } catch (_: Throwable) {
            null
        }
        return if (parsedUri != null) {
            try {
                callback(parsedUri)
            } catch (_: Throwable) {
                true
            }
        } else {
            true
        }
    }

    fun navigateTo(url: String): Boolean {
        val trimmed = url.trim()
        if (trimmed.isEmpty()) return false
        val explicitScheme = WaveWebViewHelpers.extractExplicitScheme(trimmed)
        if (explicitScheme != null && !WaveWebViewHelpers.isAllowedWebScheme(explicitScheme)) {
            return false
        }
        val sanitized = WaveWebViewHelpers.sanitizeUrl(trimmed)
        if (!isUrlStringAllowed(sanitized)) {
            return false
        }
        errorMessage = null
        currentUrl = sanitized
        webView?.loadUrl(sanitized)
        return true
    }

    fun loadUrl(url: String) {
        navigateTo(url)
    }

    fun reload() {
        errorMessage = null
        webView?.reload()
    }

    fun goBack() {
        val view = webView ?: return
        if (view.canGoBack()) {
            view.goBack()
        }
    }

    fun goForward() {
        val view = webView ?: return
        if (view.canGoForward()) {
            view.goForward()
        }
    }

    fun openFacebookHome() {
        navigateTo(WaveWebUrls.FACEBOOK_HOME)
    }

    fun openFacebookNotifications() {
        navigateTo(WaveWebUrls.FACEBOOK_NOTIFICATIONS)
    }

    fun openMbasicLogin() {
        navigateTo(WaveWebUrls.FACEBOOK_MBASIC_LOGIN)
    }

    fun openFacebookComposer() {
        errorMessage = null
        val view = webView ?: run {
            navigateTo(WaveWebUrls.FACEBOOK_COMPOSER)
            return
        }
        view.evaluateJavascript(OPEN_FACEBOOK_COMPOSER_JS) { result ->
            if (result != "true") {
                navigateTo(WaveWebUrls.FACEBOOK_COMPOSER)
            }
        }
    }

    /**
     * Toggles Readability Mode (وضع القراءة الواضحة) on the active Facebook page,
     * applying clean editorial typography and hiding non-essential chrome without touching login/forms.
     */
    fun toggleReadabilityMode() {
        setReadabilityMode(!isReadabilityModeEnabled)
    }

    fun setReadabilityMode(enabled: Boolean) {
        isReadabilityModeEnabled = enabled
        applyReadabilityModeToWebView(enabled)
    }

    internal fun applyReadabilityModeToWebView(enabled: Boolean) {
        webView?.evaluateJavascript(
            "if (window.__waveSetReadabilityMode) { window.__waveSetReadabilityMode($enabled); }",
            null
        )
    }

    /**
     * Scrolls the live authenticated Facebook page forward gently to trigger loading additional
     * real posts for the Innovative Reader.
     */
    fun scrollForMorePosts() {
        webView?.evaluateJavascript(
            """
            (function() {
              try {
                window.scrollBy({ top: Math.max(window.innerHeight * 1.4, 900), behavior: 'smooth' });
                setTimeout(function() {
                  if (window.__waveTriggerRescan) { window.__waveTriggerRescan(); }
                }, 850);
              } catch (e) {}
            })();
            """.trimIndent(),
            null
        )
    }

    fun triggerDomRescan() {
        webView?.evaluateJavascript(
            "if (window.__waveTriggerRescan) { window.__waveTriggerRescan(); }",
            null
        )
    }

    fun syncFilteringEnabled(enabled: Boolean) {
        webView?.evaluateJavascript(
            "if (window.__waveSetFilteringEnabled) { window.__waveSetFilteringEnabled($enabled); }",
            null
        )
    }

    /**
     * Triggers a real authenticated Like action on the matching DOM post inside Facebook mobile web.
     */
    fun triggerLikeOnPost(
        postId: String,
        permalinkUrl: String = "",
        onResult: (Boolean) -> Unit
    ) {
        val view = webView ?: run {
            onResult(false)
            return
        }
        val escapedId = JSONObject.quote(postId)
        val escapedUrl = JSONObject.quote(permalinkUrl)
        view.evaluateJavascript(
            "window.__waveLikePost ? window.__waveLikePost($escapedId, $escapedUrl) : false"
        ) { raw ->
            onResult(raw == "true")
        }
    }

    /**
     * Attempts to submit a real authenticated comment or nested reply directly onto the matching DOM post.
     * Returns true if submitted inline, or false if Facebook requires manual confirmation in the browser.
     */
    fun triggerCommentOnPost(
        postId: String,
        commentText: String,
        permalinkUrl: String = "",
        parentCommentId: String? = null,
        onResult: (Boolean) -> Unit
    ) {
        val view = webView ?: run {
            onResult(false)
            return
        }
        val escapedId = JSONObject.quote(postId)
        val escapedUrl = JSONObject.quote(permalinkUrl)
        val escapedParentId = JSONObject.quote(parentCommentId.orEmpty())
        val escapedComment = JSONObject.quote(commentText)
        view.evaluateJavascript(
            "window.__waveSubmitComment ? window.__waveSubmitComment($escapedId, $escapedUrl, $escapedParentId, $escapedComment) : false"
        ) { raw ->
            onResult(raw == "true")
        }
    }

    fun dismissError() {
        errorMessage = null
    }

    fun refreshLoginSessionState() {
        isLoggedIn = try {
            val cm = CookieManager.getInstance()
            WaveWebViewHelpers.hasFacebookSessionCookie(cm.getCookie("https://m.facebook.com")) ||
                WaveWebViewHelpers.hasFacebookSessionCookie(cm.getCookie("https://mbasic.facebook.com")) ||
                WaveWebViewHelpers.hasFacebookSessionCookie(cm.getCookie("https://www.facebook.com"))
        } catch (_: Throwable) {
            false
        }
    }

    fun clearSession(onComplete: () -> Unit = {}) {
        closePopup()
        try {
            val cookieManager = CookieManager.getInstance()
            cookieManager.removeAllCookies {
                cookieManager.flush()
                try {
                    WebStorage.getInstance().deleteAllData()
                } catch (_: Throwable) {
                }
                webView?.apply {
                    clearCache(true)
                    clearFormData()
                    clearHistory()
                }
                isLoggedIn = false
                navigateTo(WaveWebUrls.FACEBOOK_LOGIN)
                onComplete()
            }
        } catch (_: Throwable) {
            isLoggedIn = false
            navigateTo(WaveWebUrls.FACEBOOK_LOGIN)
            onComplete()
        }
    }

    fun clearSessionAndLogout(onComplete: () -> Unit = {}) {
        clearSession(onComplete)
    }

    internal fun attachPopupWebView(popup: WebView) {
        closePopup()
        popupWebView = popup
    }

    fun closePopup() {
        val current = popupWebView
        popupWebView = null
        if (current != null) {
            try {
                (current.parent as? ViewGroup)?.removeView(current)
                current.stopLoading()
                current.destroy()
            } catch (_: Throwable) {
            }
        }
        refreshLoginSessionState()
    }

    internal fun flushCookiesQuietly() {
        try {
            CookieManager.getInstance().flush()
        } catch (_: Throwable) {
        }
    }
}

@Composable
fun rememberWaveWebViewState(
    initialUrl: String = WaveWebUrls.FACEBOOK_HOME
): WaveWebViewState {
    return remember(initialUrl) { WaveWebViewState(initialUrl) }
}

/**
 * Reusable Compose WebView component configured for reliable interactive Facebook login,
 * Readability Mode, live real-feed extraction + local PaddleOCR bridge, and zero-jank IME handling.
 */
@SuppressLint("SetJavaScriptEnabled", "ClickableViewAccessibility")
@Composable
fun WaveWebView(
    state: WaveWebViewState,
    modifier: Modifier = Modifier,
    config: WaveWebViewConfig = WaveWebViewConfig(),
    filterHooks: WaveWebFilterHooks? = null,
    isDarkTheme: Boolean = false
) {
    var pendingFileChooserCallback by remember { mutableStateOf<ValueCallback<Array<Uri>>?>(null) }
    var webViewRecreateKey by remember { mutableIntStateOf(0) }
    val surfaceColorArgb = MaterialTheme.colorScheme.surface.toArgb()

    val latestFilterHooks = remember { mutableStateOf(filterHooks) }
    latestFilterHooks.value = filterHooks

    val latestDarkTheme = remember { mutableStateOf(isDarkTheme) }
    latestDarkTheme.value = isDarkTheme

    val photoPickerLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.PickMultipleVisualMedia(maxItems = 5)
    ) { uris ->
        val callback = pendingFileChooserCallback
        pendingFileChooserCallback = null
        callback?.onReceiveValue(if (uris.isNotEmpty()) uris.toTypedArray() else null)
    }

    BackHandler(enabled = state.popupWebView != null || state.canGoBack) {
        if (state.popupWebView != null) {
            state.closePopup()
        } else {
            state.goBack()
        }
    }

    val filteringEnabled = filterHooks?.filteringEnabled ?: false
    LaunchedEffect(filteringEnabled, state.webView) {
        if (filterHooks != null) {
            state.syncFilteringEnabled(filteringEnabled)
        }
    }

    val latestRuleSignature by WaveFilteringEngine.latestRuleSignatureFlow.collectAsState()
    LaunchedEffect(latestRuleSignature, state.webView) {
        if (filterHooks != null && latestRuleSignature != 0) {
            state.webView?.evaluateJavascript(
                "if (window.__waveResetAndRescan) { window.__waveResetAndRescan(); }",
                null
            )
        }
    }

    LaunchedEffect(state.isReadabilityModeEnabled, isDarkTheme, state.webView) {
        state.webView?.evaluateJavascript(
            "if (window.__waveSetThemeDark) { window.__waveSetThemeDark($isDarkTheme); }" +
                "if (window.__waveSetObserverThemeDark) { window.__waveSetObserverThemeDark($isDarkTheme); }",
            null
        )
        state.applyReadabilityModeToWebView(state.isReadabilityModeEnabled)
    }

    DisposableEffect(state) {
        onDispose {
            pendingFileChooserCallback?.onReceiveValue(null)
            pendingFileChooserCallback = null
            state.flushCookiesQuietly()
            state.closePopup()
        }
    }

    Box(modifier = modifier.fillMaxSize()) {
        Column(modifier = Modifier.fillMaxSize()) {
            if (state.isLoading && state.loadProgress in 1..99) {
                LinearProgressIndicator(
                    progress = { state.loadProgress / 100f },
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(3.dp),
                    color = MaterialTheme.colorScheme.primary
                )
            }

            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .weight(1f)
            ) {
                key(webViewRecreateKey) {
                    AndroidView(
                        modifier = Modifier
                            .fillMaxSize()
                            .testTag("wave_reusable_webview"),
                        factory = { ctx ->
                            WebView(ctx).apply {
                                layoutParams = ViewGroup.LayoutParams(
                                    ViewGroup.LayoutParams.MATCH_PARENT,
                                    ViewGroup.LayoutParams.MATCH_PARENT
                                )
                                setBackgroundColor(surfaceColorArgb)
                                configureInteractiveWebView(
                                    webView = this,
                                    config = config
                                )

                                setOnTouchListener { v, event ->
                                    when (event.action) {
                                        MotionEvent.ACTION_DOWN, MotionEvent.ACTION_UP -> {
                                            if (!v.hasFocus()) {
                                                v.requestFocus()
                                                v.requestFocusFromTouch()
                                            }
                                        }
                                    }
                                    false
                                }

                                addJavascriptInterface(
                                    WaveLocalDomBridge(
                                        hooksProvider = { latestFilterHooks.value }
                                    ),
                                    "WaveLocalBridge"
                                )

                                webChromeClient = object : WebChromeClient() {
                                    override fun onProgressChanged(view: WebView?, newProgress: Int) {
                                        state.loadProgress = newProgress
                                        state.isLoading = newProgress < 100
                                    }

                                    override fun onReceivedTitle(view: WebView?, title: String?) {
                                        if (!title.isNullOrBlank()) {
                                            state.pageTitle = title
                                        }
                                    }

                                    override fun onCreateWindow(
                                        view: WebView?,
                                        isDialog: Boolean,
                                        isUserGesture: Boolean,
                                        resultMsg: Message?
                                    ): Boolean {
                                        if (!config.supportMultipleWindows || view == null || resultMsg == null) {
                                            return false
                                        }
                                        val transport = resultMsg.obj as? WebView.WebViewTransport ?: return false
                                        val popup = WebView(view.context).apply {
                                            layoutParams = ViewGroup.LayoutParams(
                                                ViewGroup.LayoutParams.MATCH_PARENT,
                                                ViewGroup.LayoutParams.MATCH_PARENT
                                            )
                                            setBackgroundColor(surfaceColorArgb)
                                            configureInteractiveWebView(this, config)
                                            setOnTouchListener { v, event ->
                                                if ((event.action == MotionEvent.ACTION_DOWN || event.action == MotionEvent.ACTION_UP) && !v.hasFocus()) {
                                                    v.requestFocus()
                                                    v.requestFocusFromTouch()
                                                }
                                                false
                                            }
                                            webViewClient = createSafeFacebookWebViewClient(
                                                isUrlAllowed = { uri -> state.isUrlAllowed(uri) },
                                                onPageStarted = { _, _ -> },
                                                onPageFinished = { _, _ ->
                                                    state.flushCookiesQuietly()
                                                    state.refreshLoginSessionState()
                                                },
                                                onMainFrameError = { _ -> },
                                                onRenderProcessGoneCallback = { _, _ ->
                                                    state.closePopup()
                                                    true
                                                }
                                            )
                                            webChromeClient = object : WebChromeClient() {
                                                override fun onCloseWindow(window: WebView?) {
                                                    state.closePopup()
                                                }
                                            }
                                        }
                                        state.attachPopupWebView(popup)
                                        transport.webView = popup
                                        resultMsg.sendToTarget()
                                        return true
                                    }

                                    override fun onShowFileChooser(
                                        webView: WebView?,
                                        filePathCallback: ValueCallback<Array<Uri>>?,
                                        fileChooserParams: FileChooserParams?
                                    ): Boolean {
                                        if (!config.allowFileChooser) return false
                                        pendingFileChooserCallback?.onReceiveValue(null)
                                        pendingFileChooserCallback = filePathCallback
                                        return try {
                                            photoPickerLauncher.launch(
                                                PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageAndVideo)
                                            )
                                            true
                                        } catch (_: Throwable) {
                                            pendingFileChooserCallback?.onReceiveValue(null)
                                            pendingFileChooserCallback = null
                                            false
                                        }
                                    }
                                }

                                webViewClient = createSafeFacebookWebViewClient(
                                    isUrlAllowed = { uri -> state.isUrlAllowed(uri) },
                                    onPageStarted = { view, url ->
                                        state.isLoading = true
                                        state.errorMessage = null
                                        if (!url.isNullOrBlank()) {
                                            state.currentUrl = url
                                        }
                                        state.canGoBack = view?.canGoBack() == true
                                        state.canGoForward = view?.canGoForward() == true
                                    },
                                    onPageFinished = { view, url ->
                                        state.isLoading = false
                                        state.canGoBack = view?.canGoBack() == true
                                        state.canGoForward = view?.canGoForward() == true
                                        if (!url.isNullOrBlank()) {
                                            state.currentUrl = url
                                        }
                                        state.flushCookiesQuietly()
                                        state.refreshLoginSessionState()

                                        view?.evaluateJavascript(WAVE_READABILITY_MODE_JS, null)
                                        view?.evaluateJavascript(
                                            "if (window.__waveSetThemeDark) { window.__waveSetThemeDark(${latestDarkTheme.value}); }",
                                            null
                                        )
                                        view?.evaluateJavascript(
                                            "if (window.__waveSetReadabilityMode) { window.__waveSetReadabilityMode(${state.isReadabilityModeEnabled}); }",
                                            null
                                        )

                                        val hooks = latestFilterHooks.value
                                        if (hooks != null) {
                                            view?.evaluateJavascript(WAVE_DOM_OBSERVER_JS, null)
                                            view?.evaluateJavascript(
                                                "if (window.__waveSetObserverThemeDark) { window.__waveSetObserverThemeDark(${latestDarkTheme.value}); }",
                                                null
                                            )
                                            view?.evaluateJavascript(
                                                "if (window.__waveSetFilteringEnabled) { window.__waveSetFilteringEnabled(${hooks.filteringEnabled}); }",
                                                null
                                            )
                                        }
                                    },
                                    onMainFrameError = { desc ->
                                        state.isLoading = false
                                        state.errorMessage = desc
                                    },
                                    onRenderProcessGoneCallback = { crashedView, _ ->
                                        try {
                                            (crashedView?.parent as? ViewGroup)?.removeView(crashedView)
                                            crashedView?.destroy()
                                        } catch (_: Throwable) {
                                        }
                                        if (state.webView === crashedView) {
                                            state.webView = null
                                        }
                                        state.isLoading = true
                                        state.errorMessage = null
                                        webViewRecreateKey++
                                        true
                                    }
                                )

                                state.webView = this
                                state.refreshLoginSessionState()
                                loadUrl(WaveWebViewHelpers.sanitizeUrl(state.currentUrl, config.initialUrl))
                            }
                        },
                        update = { view ->
                            state.webView = view
                            view.setBackgroundColor(surfaceColorArgb)
                        }
                    )
                }

                if (state.errorMessage != null) {
                    Box(
                        modifier = Modifier
                            .fillMaxSize()
                            .background(MaterialTheme.colorScheme.background)
                            .padding(24.dp)
                            .testTag("webview_offline_overlay"),
                        contentAlignment = Alignment.Center
                    ) {
                        Column(
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.spacedBy(12.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Outlined.Public,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.primary,
                                modifier = Modifier.size(40.dp)
                            )
                            Text(
                                text = "تعذّر تحميل الصفحة — تحقق من الاتصال بالإنترنت",
                                style = MaterialTheme.typography.titleMedium,
                                color = MaterialTheme.colorScheme.onBackground,
                                textAlign = TextAlign.Center
                            )
                            Button(
                                onClick = {
                                    state.dismissError()
                                    if (state.webView == null) {
                                        webViewRecreateKey++
                                    } else {
                                        state.reload()
                                    }
                                },
                                shape = RoundedCornerShape(14.dp),
                                colors = ButtonDefaults.buttonColors(
                                    containerColor = MaterialTheme.colorScheme.primary,
                                    contentColor = MaterialTheme.colorScheme.onPrimary
                                ),
                                modifier = Modifier.testTag("webview_retry_button")
                            ) {
                                Text(
                                    text = "أعد المحاولة",
                                    style = MaterialTheme.typography.labelLarge
                                )
                            }
                        }
                    }
                }
            }

            // Isolated IME bottom spacer avoids recomposing headers/toolbars during keyboard animation
            Spacer(modifier = Modifier.windowInsetsBottomHeight(WindowInsets.ime))
        }

        val activePopup = state.popupWebView
        if (activePopup != null) {
            Dialog(
                onDismissRequest = { state.closePopup() },
                properties = DialogProperties(
                    usePlatformDefaultWidth = false,
                    dismissOnBackPress = true,
                    dismissOnClickOutside = false
                )
            ) {
                Surface(
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(12.dp)
                        .imePadding(),
                    shape = RoundedCornerShape(22.dp),
                    color = MaterialTheme.colorScheme.surface,
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)
                ) {
                    Column(modifier = Modifier.fillMaxSize()) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .background(MaterialTheme.colorScheme.surface)
                                .padding(horizontal = 14.dp, vertical = 8.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                                modifier = Modifier.weight(1f)
                            ) {
                                Icon(
                                    imageVector = Icons.Outlined.Lock,
                                    contentDescription = null,
                                    tint = MaterialTheme.colorScheme.primary
                                )
                                Text(
                                    text = "نافذة التحقق وتسجيل الدخول",
                                    style = MaterialTheme.typography.titleSmall,
                                    color = MaterialTheme.colorScheme.onSurface,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                            IconButton(
                                onClick = { state.closePopup() },
                                modifier = Modifier.testTag("webview_popup_close_button")
                            ) {
                                Icon(
                                    imageVector = Icons.Outlined.Close,
                                    contentDescription = "إغلاق نافذة التحقق"
                                )
                            }
                        }

                        AndroidView(
                            modifier = Modifier
                                .fillMaxWidth()
                                .weight(1f),
                            factory = { activePopup }
                        )
                    }
                }
            }
        }
    }
}

@SuppressLint("SetJavaScriptEnabled")
private fun configureInteractiveWebView(
    webView: WebView,
    config: WaveWebViewConfig
) {
    webView.isFocusable = true
    webView.isFocusableInTouchMode = true

    val cookieManager = CookieManager.getInstance()
    cookieManager.setAcceptCookie(config.persistCookies)
    cookieManager.setAcceptThirdPartyCookies(webView, config.persistCookies)

    val cleanUa = WaveWebViewHelpers.deriveCleanMobileUserAgent(
        try {
            WebSettings.getDefaultUserAgent(webView.context)
        } catch (_: Throwable) {
            null
        }
    )

    webView.settings.apply {
        javaScriptEnabled = config.enableJavaScript
        domStorageEnabled = true
        javaScriptCanOpenWindowsAutomatically = config.supportMultipleWindows
        setSupportMultipleWindows(config.supportMultipleWindows)
        mixedContentMode = WebSettings.MIXED_CONTENT_COMPATIBILITY_MODE
        mediaPlaybackRequiresUserGesture = false
        useWideViewPort = true
        loadWithOverviewMode = true
        setSupportZoom(true)
        builtInZoomControls = true
        displayZoomControls = false
        cacheMode = WebSettings.LOAD_DEFAULT
        userAgentString = cleanUa
        allowFileAccess = false
        allowContentAccess = true
    }
}

private fun createSafeFacebookWebViewClient(
    isUrlAllowed: (Uri) -> Boolean,
    onPageStarted: (WebView?, String?) -> Unit,
    onPageFinished: (WebView?, String?) -> Unit,
    onMainFrameError: (String?) -> Unit,
    onRenderProcessGoneCallback: (WebView?, RenderProcessGoneDetail?) -> Boolean = { _, _ -> true }
): WebViewClient {
    return object : WebViewClient() {
        override fun shouldOverrideUrlLoading(
            view: WebView?,
            request: WebResourceRequest?
        ): Boolean {
            val uri = request?.url ?: return false
            val scheme = uri.scheme?.lowercase().orEmpty()
            if (WaveWebViewHelpers.isAllowedWebScheme(scheme)) {
                return !isUrlAllowed(uri)
            }
            if (scheme == "intent") {
                try {
                    val parsed = Intent.parseUri(uri.toString(), Intent.URI_INTENT_SCHEME)
                    val fallback = parsed.getStringExtra("browser_fallback_url")
                    if (!fallback.isNullOrBlank()) {
                        val fallbackUri = Uri.parse(fallback)
                        if (WaveWebViewHelpers.isAllowedWebScheme(fallbackUri.scheme) && isUrlAllowed(fallbackUri)) {
                            view?.loadUrl(fallback)
                        }
                    }
                } catch (_: Throwable) {
                }
                return true
            }
            return true
        }

        override fun onPageStarted(view: WebView?, url: String?, favicon: Bitmap?) {
            super.onPageStarted(view, url, favicon)
            onPageStarted(view, url)
        }

        override fun onPageFinished(view: WebView?, url: String?) {
            super.onPageFinished(view, url)
            onPageFinished(view, url)
        }

        override fun onReceivedError(
            view: WebView?,
            request: WebResourceRequest?,
            error: WebResourceError?
        ) {
            super.onReceivedError(view, request, error)
            if (request?.isForMainFrame == true) {
                onMainFrameError(error?.description?.toString() ?: "خطأ في الاتصال")
            }
        }

        override fun onRenderProcessGone(
            view: WebView?,
            detail: RenderProcessGoneDetail?
        ): Boolean {
            return onRenderProcessGoneCallback(view, detail)
        }
    }
}

private class WaveLocalDomBridge(
    private val hooksProvider: () -> WaveWebFilterHooks?
) {
    @JavascriptInterface
    fun analyzeSnippet(postId: String, textSnippet: String): String {
        val hooks = hooksProvider()
        if (hooks == null || !hooks.filteringEnabled) {
            return JSONObject().put("action", "ALLOW").toString()
        }
        val decision = hooks.onEvaluatePost(postId, textSnippet.take(800))
        return JSONObject()
            .put("action", decision.action.name)
            .put("priorityBucket", decision.priorityBucket.name)
            .put("topicId", decision.topicId ?: "")
            .put("topicTitle", decision.topicTitle ?: decision.matchedCatalogTopicLabel ?: "موضوع متكرر")
            .put("matchedCatalogTopicId", decision.matchedCatalogTopicId ?: "")
            .put("matchedCatalogTopicLabel", decision.matchedCatalogTopicLabel ?: "")
            .put("reason", decision.reason)
            .toString()
    }

    @JavascriptInterface
    fun reportVisiblePost(itemJson: String, imageDataUrl: String?) {
        hooksProvider()?.onExtractedFeedItem?.invoke(
            itemJson,
            imageDataUrl?.takeIf { it.isNotBlank() }
        )
    }

    @JavascriptInterface
    fun allowTopic(topicId: String) {
        hooksProvider()?.onAllowTopicTemporarily?.invoke(topicId)
    }

    @JavascriptInterface
    fun recordEngagement(topicId: String, postText: String, delta: Float) {
        hooksProvider()?.onPassiveEngagement?.invoke(
            topicId.takeIf { it.isNotBlank() },
            postText.take(500),
            delta
        )
    }
}

private const val OPEN_FACEBOOK_COMPOSER_JS = """
(function() {
  try {
    var selectors = [
      'div[role="button"][aria-label*="What\'s on your mind"]',
      'div[role="button"][aria-label*="بم تفكر"]',
      'div[role="button"][aria-label*="إنشاء منشور"]',
      'div[role="button"][aria-label*="Create a post"]',
      'a[href*="/composer/"]',
      'button[name="view_composer"]'
    ];
    for (var i = 0; i < selectors.length; i++) {
      var el = document.querySelector(selectors[i]);
      if (el) {
        el.click();
        return true;
      }
    }
  } catch (e) {}
  return false;
})();
"""

/**
 * Clean reversible Readability Mode (وضع القراءة الواضحة) stylesheet & DOM enhancer.
 * Enhances Arabic readability, card calmness, and hides non-essential promos/stories/reels clutter
 * while strictly skipping login, checkpoint, composer, dialogs, and messaging screens.
 */
private const val WAVE_READABILITY_MODE_JS = """
(function() {
  if (window.__waveReadabilityAttached) return;
  window.__waveReadabilityAttached = true;
  window.__waveDarkTheme = false;

  function isProtectedPath() {
    var p = (window.location.pathname || '').toLowerCase();
    return p.indexOf('/login') !== -1 ||
           p.indexOf('/checkpoint') !== -1 ||
           p.indexOf('/two_step') !== -1 ||
           p.indexOf('/two_factor') !== -1 ||
           p.indexOf('/recover') !== -1 ||
           p.indexOf('/composer') !== -1 ||
           p.indexOf('/messages') !== -1 ||
           p.indexOf('/reg') !== -1;
  }

  function buildCss(isDark) {
    var bg = isDark ? '#101412' : '#F7FAF5';
    var card = isDark ? '#1D201E' : '#FFFFFF';
    var text = isDark ? '#E0E3DF' : '#191C1A';
    var border = isDark ? '#3F4943' : '#BFC9C1';
    return [
      'html.wave-readability-on, html.wave-readability-on body { background: ' + bg + ' !important; color: ' + text + ' !important; }',
      'html.wave-readability-on article, html.wave-readability-on div[role="article"] {',
      '  background: ' + card + ' !important;',
      '  color: ' + text + ' !important;',
      '  border: 1px solid ' + border + ' !important;',
      '  border-radius: 16px !important;',
      '  margin: 10px 8px !important;',
      '  padding: 12px 14px !important;',
      '  box-shadow: none !important;',
      '  line-height: 1.7 !important;',
      '  font-size: 15.5px !important;',
      '}',
      'html.wave-readability-on article p, html.wave-readability-on div[role="article"] span[dir="auto"] {',
      '  line-height: 1.72 !important;',
      '  letter-spacing: 0 !important;',
      '}',
      'html.wave-readability-on [aria-label*="Stories"], html.wave-readability-on [aria-label*="القصص"],',
      'html.wave-readability-on [aria-label*="Reels"], html.wave-readability-on [aria-label*="ريلز"],',
      'html.wave-readability-on [data-sigil*="m-stories"], html.wave-readability-on [data-sigil*="story-tray"],',
      'html.wave-readability-on [data-sigil*="pymk"], html.wave-readability-on [data-sigil*="app-banner"],',
      'html.wave-readability-on div[data-mcomponent="MContainer"][aria-label*="Open app"],',
      'html.wave-readability-on div[data-mcomponent="MContainer"][aria-label*="فتح التطبيق"] {',
      '  display: none !important;',
      '}'
    ].join('\n');
  }

  function applyStyle(enabled) {
    var existing = document.getElementById('wave-readability-style');
    if (!enabled || isProtectedPath()) {
      document.documentElement.classList.remove('wave-readability-on');
      if (existing) existing.remove();
      return;
    }
    if (!existing) {
      existing = document.createElement('style');
      existing.id = 'wave-readability-style';
      (document.head || document.documentElement).appendChild(existing);
    }
    existing.textContent = buildCss(!!window.__waveDarkTheme);
    document.documentElement.classList.add('wave-readability-on');
  }

  window.__waveSetThemeDark = function(isDark) {
    window.__waveDarkTheme = !!isDark;
    if (document.documentElement.classList.contains('wave-readability-on')) {
      applyStyle(true);
    }
  };

  window.__waveSetReadabilityMode = function(enabled) {
    applyStyle(!!enabled);
  };
})();
"""

/**
 * Interaction-safe non-destructive DOM observer & real feed extractor for Facebook mobile web.
 * - Extracts structured real posts, videos, group posts, and page items + visible image data URLs
 *   for the local PaddleOCR processor and Innovative Facebook Reader.
 * - Collapses repetitive posts cleanly with the Stitch warm-amber bordered Wave card.
 * - Never interferes with login, 2FA, notifications, messages, composer, or open dialogs.
 */
internal const val WAVE_DOM_OBSERVER_JS = """
(function() {
  if (window.__waveObserverAttached) return;
  window.__waveObserverAttached = true;
  window.__waveFilteringEnabled = true;
  window.__waveUserRevealedIds = window.__waveUserRevealedIds || {};

  function isExcludedPage() {
    var path = (window.location.pathname || '').toLowerCase();
    var search = (window.location.search || '').toLowerCase();
    if (path.indexOf('/login') !== -1 ||
        path.indexOf('/checkpoint') !== -1 ||
        path.indexOf('/two_step') !== -1 ||
        path.indexOf('/two_factor') !== -1 ||
        path.indexOf('/recover') !== -1 ||
        path.indexOf('/notifications') !== -1 ||
        path.indexOf('/composer') !== -1 ||
        path.indexOf('/messages') !== -1 ||
        path.indexOf('/messenger') !== -1 ||
        path.indexOf('/t/') !== -1 ||
        path.indexOf('/settings') !== -1 ||
        path.indexOf('/reg') !== -1 ||
        path.indexOf('/stories') !== -1 ||
        path.indexOf('/story.php') !== -1 ||
        path.indexOf('/permalink') !== -1 ||
        path.indexOf('/posts/') !== -1 ||
        path.indexOf('/photo') !== -1 ||
        path.indexOf('/comment') !== -1 ||
        path.indexOf('/ufi/') !== -1) {
      return true;
    }
    if (search.indexOf('story_fbid=') !== -1 ||
        search.indexOf('comment_id=') !== -1 ||
        search.indexOf('reply_comment_id=') !== -1 ||
        search.indexOf('fbid=') !== -1) {
      return true;
    }
    return false;
  }

  function clearAllOverlays() {
    revealTopic(null);
    var pills = document.querySelectorAll('.wave-boost-pill');
    for (var i = 0; i < pills.length; i++) {
      pills[i].remove();
    }
  }

  function isInteractiveProtectedElement(el) {
    if (!el) return true;
    if (el.closest('form, [role="dialog"], [aria-modal="true"], [data-sigil*="composer"], [data-sigil*="notification"]')) {
      return true;
    }
    if (el.querySelector('textarea, input[type="text"], input[type="email"], input[type="password"], [contenteditable="true"]')) {
      return true;
    }
    var active = document.activeElement;
    if (active && el.contains(active)) {
      return true;
    }
    return false;
  }

  function revealElement(el, markUserRevealed) {
    if (!el) return;
    var orig = el.getAttribute('data-wave-orig-display');
    el.style.display = (orig !== null) ? orig : '';
    var origVis = el.getAttribute('data-wave-orig-visibility');
    if (origVis !== null) {
      el.style.visibility = origVis;
    }
    el.removeAttribute('data-wave-collapsed');
    var bannerId = el.getAttribute('data-wave-banner-id');
    if (bannerId) {
      var banner = document.getElementById(bannerId);
      if (banner) banner.remove();
    }
    if (markUserRevealed) {
      el.setAttribute('data-wave-user-revealed', '1');
      var pid = el.getAttribute('data-wave-post-id');
      if (pid) {
        window.__waveUserRevealedIds[pid] = true;
      }
    }
  }

  function revealTopic(topicId) {
    var nodes = document.querySelectorAll('[data-wave-collapsed="1"]');
    nodes.forEach(function(el) {
      if (!topicId || el.getAttribute('data-wave-topic-id') === topicId) {
        revealElement(el, false);
      }
    });
  }

  var batchTimer = null;
  var MAX_POSTS_PER_TICK = 2;

  function isDarkUi() {
    if (window.__waveDarkTheme === true) return true;
    try {
      if (window.matchMedia && window.matchMedia('(prefers-color-scheme: dark)').matches) {
        return true;
      }
      var targets = [document.body, document.documentElement];
      for (var i = 0; i < targets.length; i++) {
        var el = targets[i];
        if (!el || !window.getComputedStyle) continue;
        var bg = window.getComputedStyle(el).backgroundColor || '';
        var m = bg.match(/rgba?\(\s*(\d+)\s*,\s*(\d+)\s*,\s*(\d+)(?:\s*,\s*([\d.]+))?\s*\)/i);
        if (m) {
          var alpha = (m[4] !== undefined) ? parseFloat(m[4]) : 1;
          if (alpha > 0.1) {
            var lum = 0.299 * parseInt(m[1], 10) + 0.587 * parseInt(m[2], 10) + 0.114 * parseInt(m[3], 10);
            return lum < 115;
          }
        }
      }
    } catch (e) {}
    return false;
  }

  function applyBannerTheme(banner, titleEl, showBtn, allowBtn) {
    var dark = isDarkUi();
    if (banner) {
      banner.style.background = dark ? '#1B2420' : '#F7FAF5';
      banner.style.border = dark ? '1px solid #2E3D35' : '1px solid #BFC9C1';
      banner.style.color = dark ? '#E3ECE6' : '#191C1A';
    }
    if (titleEl) {
      titleEl.style.color = dark ? '#E3ECE6' : '#191C1A';
    }
    if (showBtn) {
      showBtn.style.background = dark ? '#131B17' : '#FFFFFF';
      showBtn.style.border = dark ? '1px solid #86D9A5' : '1px solid #005439';
      showBtn.style.color = dark ? '#86D9A5' : '#005439';
    }
    if (allowBtn) {
      allowBtn.style.color = dark ? '#E6B87A' : '#904D00';
    }
  }

  function applyBoostPillTheme(pill) {
    if (!pill) return;
    var dark = isDarkUi();
    pill.style.background = dark ? 'rgba(134,217,165,0.14)' : 'rgba(0,84,57,0.10)';
    pill.style.color = dark ? '#86D9A5' : '#005439';
    pill.style.border = dark ? '1px solid rgba(134,217,165,0.32)' : '1px solid rgba(0,84,57,0.22)';
  }

  window.__waveSetObserverThemeDark = function(isDark) {
    window.__waveDarkTheme = !!isDark;
    var banners = document.querySelectorAll('.wave-banner');
    for (var i = 0; i < banners.length; i++) {
      var b = banners[i];
      applyBannerTheme(
        b,
        b.querySelector('.wave-banner-title'),
        b.querySelector('.wave-banner-show-btn'),
        b.querySelector('.wave-banner-allow-btn')
      );
    }
    var pills = document.querySelectorAll('.wave-boost-pill');
    for (var j = 0; j < pills.length; j++) {
      applyBoostPillTheme(pills[j]);
    }
  };

  window.__waveSetFilteringEnabled = function(enabled) {
    window.__waveFilteringEnabled = !!enabled;
    if (batchTimer) {
      clearTimeout(batchTimer);
      batchTimer = null;
    }
    if (!enabled) {
      clearAllOverlays();
    } else {
      scanArticles();
    }
  };

  window.__waveResetAndRescan = function() {
    if (batchTimer) {
      clearTimeout(batchTimer);
      batchTimer = null;
    }
    clearAllOverlays();
    var checked = document.querySelectorAll('[data-wave-checked]');
    for (var i = 0; i < checked.length; i++) {
      checked[i].removeAttribute('data-wave-checked');
    }
    if (window.__waveFilteringEnabled) {
      scanArticles();
    }
  };

  window.__waveTriggerRescan = function() {
    scanArticles();
  };

  function hashString(str) {
    var h = 2166136261;
    for (var i = 0; i < str.length; i++) {
      h ^= str.charCodeAt(i);
      h += (h << 1) + (h << 4) + (h << 7) + (h << 8) + (h << 24);
    }
    return (h >>> 0).toString(16);
  }

  function captureVisibleImageDataUrl(imgEl) {
    if (!imgEl || !imgEl.complete) return '';
    try {
      var nw = imgEl.naturalWidth || 0;
      var nh = imgEl.naturalHeight || 0;
      if (nw < 120 || nh < 80) return '';
      var maxDim = 380;
      var scale = Math.min(1, maxDim / Math.max(nw, nh));
      var w = Math.max(64, Math.round(nw * scale));
      var h = Math.max(48, Math.round(nh * scale));
      var canvas = document.createElement('canvas');
      canvas.width = w;
      canvas.height = h;
      var ctx = canvas.getContext('2d');
      if (!ctx) return '';
      ctx.drawImage(imgEl, 0, 0, w, h);
      return canvas.toDataURL('image/jpeg', 0.65) || '';
    } catch (e) {
      return '';
    }
  }

  function cleanFbText(str) {
    if (!str) return '';
    return String(str)
      .replace(/[\uE000-\uF8FF]/g, '')
      .replace(/[\u200B-\u200F\u202A-\u202E\uFEFF]/g, '')
      .replace(/\r/g, '')
      .replace(/[ \t\u00A0]+/g, ' ')
      .replace(/\n{3,}/g, '\n\n')
      .trim();
  }

  function stripArabicDiacritics(str) {
    if (!str) return '';
    return String(str).replace(/[\u064B-\u065F\u0670]/g, '');
  }

  function normalizePermalinkKey(url) {
    if (!url) return '';
    try {
      var u = new URL(url, window.location.origin);
      var story = u.searchParams.get('story_fbid') || u.searchParams.get('fbid') || u.searchParams.get('v') || '';
      if (story) return story;
      return u.pathname.replace(/\/+$/, '');
    } catch (e) {
      return String(url).split('?')[0].replace(/\/+$/, '');
    }
  }

  function isCommentOrReplyContainer(el) {
    if (!el) return true;
    // Nested inside another article => comment or reply, NEVER a top-level feed post
    if (el.parentElement && el.parentElement.closest('article, div[role="article"]')) {
      return true;
    }
    var selfAria = (el.getAttribute && el.getAttribute('aria-label')) || '';
    if (/تعليق|Comment|رد\s+من|Reply\s+by/i.test(selfAria)) {
      return true;
    }
    var selfSigil = (el.getAttribute && el.getAttribute('data-sigil')) || '';
    if (/comment|ufi/i.test(selfSigil)) {
      return true;
    }
    var ancestor = el.closest('[aria-label*="تعليق"], [aria-label*="Comment"], [aria-label*="رد"], [aria-label*="Reply"], [data-sigil*="comment"], [data-sigil*="ufi"]');
    if (ancestor) {
      return true;
    }
    if (el.closest('ul')) {
      return true;
    }
    var rawStart = cleanFbText((el.innerText || '').substring(0, 140));
    if (/^(?:تعليق\s+باسم|Comment\s+as|اكتب\s+تعليق|Write\s+a\s+comment)/i.test(rawStart)) {
      return true;
    }
    return false;
  }

  function isInsideCommentSubtree(node, rootEl) {
    if (!node || node === rootEl) return false;
    var cur = node;
    while (cur && cur !== rootEl) {
      if (cur.tagName === 'UL' || cur.tagName === 'FORM') return true;
      var aria = (cur.getAttribute && cur.getAttribute('aria-label')) || '';
      var sigil = (cur.getAttribute && cur.getAttribute('data-sigil')) || '';
      if (cur.getAttribute && cur.getAttribute('role') === 'article') return true;
      if (/تعليق|Comment|رد\s+من|Reply\s+by/i.test(aria) && cur !== node) return true;
      if (/comment|ufi/i.test(sigil) && cur !== node) return true;
      cur = cur.parentElement;
    }
    return false;
  }

  function findPostElement(postId, permalinkUrl) {
    if (postId) {
      var direct = document.querySelector('[data-wave-post-id="' + postId.replace(/"/g, '\\"') + '"]');
      if (direct) return direct;
    }
    var targetKey = normalizePermalinkKey(permalinkUrl);
    if (targetKey && targetKey.length >= 4) {
      var allPosts = document.querySelectorAll('[data-wave-post-id]');
      for (var i = 0; i < allPosts.length; i++) {
        var el = allPosts[i];
        var storedUrl = el.getAttribute('data-wave-permalink') || '';
        if (storedUrl && normalizePermalinkKey(storedUrl) === targetKey) {
          return el;
        }
        var links = el.querySelectorAll('a[href]');
        for (var j = 0; j < links.length; j++) {
          if (normalizePermalinkKey(links[j].href) === targetKey) {
            return el;
          }
        }
      }
    }
    return null;
  }

  window.__waveLikePost = function(postId, permalinkUrl) {
    try {
      var el = findPostElement(postId, permalinkUrl);
      if (!el) return false;
      var likeSelectors = [
        '[role="button"][aria-label*="أعجبني"]',
        '[role="button"][aria-label*="إلغاء الإعجاب"]',
        '[role="button"][aria-label*="Like"]',
        '[role="button"][aria-label*="Unlike"]',
        '[role="button"][aria-label*="Remove Like"]',
        'a[aria-label*="أعجبني"]',
        'a[aria-label*="Like"]',
        'button[aria-label*="أعجبني"]',
        'button[aria-label*="Like"]',
        'a[href*="/a/like.php"]',
        'a[data-sigil*="like"]'
      ];
      for (var i = 0; i < likeSelectors.length; i++) {
        var candidates = el.querySelectorAll(likeSelectors[i]);
        for (var c = 0; c < candidates.length; c++) {
          if (!isInsideCommentSubtree(candidates[c], el)) {
            candidates[c].click();
            return true;
          }
        }
      }
      var allButtons = el.querySelectorAll('a, button, div[role="button"], span[role="button"]');
      for (var j = 0; j < allButtons.length; j++) {
        var btn = allButtons[j];
        if (isInsideCommentSubtree(btn, el)) continue;
        var txt = cleanFbText(btn.innerText || '');
        if (txt === 'أعجبني' || txt === 'Like' || txt === 'أحببته' || txt === 'إلغاء الإعجاب') {
          btn.click();
          return true;
        }
      }
    } catch (e) {}
    return false;
  };

  window.__waveSubmitComment = function(postId, permalinkUrl, parentCommentId, commentText) {
    try {
      var el = findPostElement(postId, permalinkUrl);
      if (!el || !commentText) return false;

      var scopeEl = el;
      if (parentCommentId) {
        var commentNode = el.querySelector('[data-wave-comment-id="' + String(parentCommentId).replace(/"/g, '\\"') + '"]');
        if (commentNode) {
          scopeEl = commentNode;
          var replyBtns = commentNode.querySelectorAll('a, button, div[role="button"], span[role="button"]');
          for (var r = 0; r < replyBtns.length; r++) {
            var rTxt = cleanFbText(replyBtns[r].innerText || '');
            var rAria = cleanFbText(replyBtns[r].getAttribute('aria-label') || '');
            if (rTxt === 'رد' || rTxt === 'Reply' || /^(?:رد|Reply)\b/i.test(rAria)) {
              replyBtns[r].click();
              break;
            }
          }
        }
      }

      var input = scopeEl.querySelector('textarea, input[type="text"], div[contenteditable="true"][role="textbox"]')
        || el.querySelector('textarea, input[type="text"], div[contenteditable="true"][role="textbox"]');

      if (!input) {
        var commentBtn = el.querySelector('[role="button"][aria-label*="تعليق"], [role="button"][aria-label*="Comment"], a[href*="#footer_action_list"], [data-sigil*="comment-button"]');
        if (commentBtn) {
          commentBtn.click();
          input = el.querySelector('textarea, input[type="text"], div[contenteditable="true"][role="textbox"]');
        }
      }

      if (!input) return false;

      input.focus();
      if (input.isContentEditable) {
        input.innerText = commentText;
      } else {
        var nativeSetter = Object.getOwnPropertyDescriptor(
          input.tagName === 'TEXTAREA' ? window.HTMLTextAreaElement.prototype : window.HTMLInputElement.prototype,
          'value'
        );
        if (nativeSetter && nativeSetter.set) {
          nativeSetter.set.call(input, commentText);
        } else {
          input.value = commentText;
        }
      }
      input.dispatchEvent(new Event('input', { bubbles: true }));
      input.dispatchEvent(new Event('change', { bubbles: true }));

      var submitContainer = input.closest('form') || scopeEl || el;
      var submitBtn = submitContainer.querySelector('button[type="submit"], input[type="submit"], [role="button"][aria-label*="إرسال"], [role="button"][aria-label*="Send"], [role="button"][aria-label*="نشر"], [role="button"][aria-label*="تعليق"], [role="button"][aria-label*="Post comment"]');
      if (submitBtn) {
        submitBtn.click();
        setTimeout(scanArticles, 900);
        return true;
      }

      var enterEv = new KeyboardEvent('keydown', { key: 'Enter', code: 'Enter', keyCode: 13, which: 13, bubbles: true });
      input.dispatchEvent(enterEv);
      setTimeout(scanArticles, 900);
      return true;
    } catch (e) {}
    return false;
  };

  function isNoiseLine(line, author, groupName, timestampLabel) {
    if (!line) return true;
    var trimmed = cleanFbText(line);
    if (!trimmed) return true;
    if (trimmed === author || trimmed === groupName || trimmed === timestampLabel) return true;

    var noDiacritics = stripArabicDiacritics(trimmed).toLowerCase();
    if (noDiacritics === 'ممول' || noDiacritics === 'اعلان ممول' || noDiacritics === 'sponsored') return true;
    if (/^(?:عرض\s+المزيد|عرض\s+أقل|see\s+more|see\s+less|تعرف\s+على\s+المزيد|learn\s+more|اقرأ\s+المزيد|read\s+more)$/i.test(noDiacritics)) return true;
    if (/^(?:تعليق\s+باسم|comment\s+as|اكتب\s+تعليق|write\s+a\s+comment)/i.test(noDiacritics)) return true;
    if (/^(?:أعجبني|اعجبني|إعجاب|اعجاب|تعليق|تعليقات|مشاركة|مشاركات|إرسال|ارسال|رد|متابعة|انضمام|عرض\s+الكل|عرض\s+التعليقات|like|comment|comments|share|shares|send|reply|follow|join)$/i.test(noDiacritics)) return true;
    if (/^(?:[\d.,\s]+[KkMmألف]?)$/.test(trimmed)) return true;
    if (/^(?:[\d.,]+[KkMmألف]?\s*(?:إعجاب|اعجاب|تعليق|تعليقات|مشاركة|مشاركات|مشاهدة|like|likes|comment|comments|share|shares|views?))$/i.test(noDiacritics)) return true;
    if (/^[·•|.,\-–—\s]+$/.test(trimmed)) return true;
    if (author && trimmed.indexOf(author) === 0 && timestampLabel && trimmed.indexOf(timestampLabel) !== -1 && trimmed.length <= author.length + timestampLabel.length + 12) return true;
    return false;
  }

  function extractTimestamp(text) {
    var cleaned = cleanFbText(text);
    var m = cleaned.match(/(منذ\s+[^\n·•|]{2,18}|\b\d+\s*(?:دقيقة|دقائق|ساعة|ساعات|يوم|أيام|أسبوع|شهر|د|س|ي|أ|ش)\b|\b\d+\s*[mhdw]\b|الآن|أمس|Just\s+now|Yesterday)/i);
    return m ? cleanFbText(m[1]) : '';
  }

  function extractCommentItem(commentEl, prefix, idx) {
    var raw = cleanFbText(commentEl.innerText || '');
    if (raw.length < 2) return null;

    var cId = commentEl.getAttribute('data-wave-comment-id') || ('cmt_' + hashString(prefix + '_' + raw.substring(0, 120) + '_' + idx));
    commentEl.setAttribute('data-wave-comment-id', cId);

    var authorNode = commentEl.querySelector('a[role="link"] span, a[role="link"], strong, h3, h4');
    var author = cleanFbText(authorNode ? authorNode.innerText : '');
    if (!author || author.length > 48) {
      var firstLine = raw.split('\n')[0] || '';
      author = cleanFbText(firstLine).substring(0, 48);
    }
    if (!author) author = 'مستخدم';

    // Clone to remove nested reply nodes when reading this comment's own text
    var clone = commentEl.cloneNode(true);
    var nested = clone.querySelectorAll('ul, article, div[role="article"], form');
    for (var n = 0; n < nested.length; n++) {
      if (nested[n] !== clone) nested[n].remove();
    }
    var ownRaw = cleanFbText(clone.innerText || raw);
    var ts = extractTimestamp(ownRaw);

    var lines = ownRaw.split('\n').map(cleanFbText).filter(function(l) {
      if (isNoiseLine(l, author, '', ts)) return false;
      if (l === 'عرض الردود' || l === 'إخفاء الردود' || /^عرض\s+\d+\s+رد/i.test(l) || /^view\s+\d+\s+repl/i.test(l)) return false;
      return true;
    });
    var text = lines.join('\n').trim();
    if (text.length > 420) text = text.substring(0, 420);
    if (!text) return null;

    return {
      id: cId,
      author: author,
      text: text,
      timestampLabel: ts,
      replies: []
    };
  }

  function extractNestedComments(el, postId) {
    var result = [];
    var seenIds = {};
    try {
      var candidates = el.querySelectorAll(
        'div[role="article"][aria-label*="تعليق"], div[role="article"][aria-label*="Comment"], li[data-sigil*="comment"], div[data-sigil="comment"]'
      );
      for (var i = 0; i < candidates.length && result.length < 25; i++) {
        var node = candidates[i];
        // Skip nested replies in top-level pass
        var parentComment = node.parentElement && node.parentElement.closest(
          'div[role="article"][aria-label*="تعليق"], div[role="article"][aria-label*="Comment"], li[data-sigil*="comment"], div[data-sigil="comment"]'
        );
        if (parentComment && el.contains(parentComment)) continue;

        var parsed = extractCommentItem(node, postId + '_c', i);
        if (!parsed || seenIds[parsed.id]) continue;
        seenIds[parsed.id] = true;

        var replyNodes = node.querySelectorAll(
          'ul li, div[role="article"][aria-label*="رد"], div[role="article"][aria-label*="Reply"], div[role="article"][aria-label*="تعليق"], div[role="article"][aria-label*="Comment"]'
        );
        var replies = [];
        for (var r = 0; r < replyNodes.length && replies.length < 10; r++) {
          var rNode = replyNodes[r];
          if (rNode === node) continue;
          var rParsed = extractCommentItem(rNode, parsed.id + '_r', r);
          if (!rParsed || rParsed.id === parsed.id || seenIds[rParsed.id]) continue;
          seenIds[rParsed.id] = true;
          replies.push(rParsed);
        }
        parsed.replies = replies;
        result.push(parsed);
      }
    } catch (e) {}
    return result;
  }

  function extractBackgroundImageUrl(node) {
    try {
      var styledNodes = node.querySelectorAll('[style*="background-image"]');
      for (var i = 0; i < styledNodes.length; i++) {
        var bg = styledNodes[i].style.backgroundImage || '';
        var m = bg.match(/url\(["']?(https?:\/\/[^"')]+)["']?\)/i);
        if (m && m[1]) return m[1];
      }
    } catch (e) {}
    return '';
  }

  function extractStructuredItem(el, postId, rawText) {
    var cleanRaw = cleanFbText(rawText);

    // Build a comment-stripped clone so comment/reply text NEVER leaks into bodyText
    var ownClone = el.cloneNode(true);
    var stripNodes = ownClone.querySelectorAll('ul, [aria-label*="تعليق"], [aria-label*="Comment"], [aria-label*="رد"], [aria-label*="Reply"], [data-sigil*="comment"], [data-sigil*="ufi"], form');
    for (var s = 0; s < stripNodes.length; s++) {
      if (stripNodes[s] !== ownClone) stripNodes[s].remove();
    }
    var ownText = cleanFbText(ownClone.innerText || cleanRaw);
    var lines = ownText.split('\n').map(cleanFbText).filter(function(s) { return s.length > 0; });

    var headerLink = el.querySelector('h3 a, h4 a, strong a, header a[href], a[role="link"] strong');
    var author = cleanFbText(headerLink && headerLink.innerText ? headerLink.innerText : '') || (lines[0] || 'منشور فيسبوك');
    author = author.replace(/\s*[·•]\s*(?:متابعة|Follow).*$/i, '').trim();
    if (author.length > 56) author = author.substring(0, 56);

    var groupLinks = el.querySelectorAll('a[href*="/groups/"]');
    var groupName = '';
    for (var g = 0; g < groupLinks.length; g++) {
      if (isInsideCommentSubtree(groupLinks[g], el)) continue;
      var candidateG = cleanFbText(groupLinks[g].innerText || '');
      if (candidateG.length >= 2 && candidateG.length <= 72 && candidateG !== author) {
        groupName = candidateG;
        break;
      }
    }

    var permalinkAnchor = el.querySelector('a[href*="/reel/"], a[href*="/reels/"], a[href*="/watch/"], a[href*="/videos/"], a[href*="/story.php"], a[href*="/posts/"], a[href*="/permalink/"], a[href*="/photo"]');
    var permalinkUrl = (permalinkAnchor && permalinkAnchor.href) ? permalinkAnchor.href : window.location.href;
    el.setAttribute('data-wave-permalink', permalinkUrl);

    // Sponsored / Ad detection (Arabic with/without diacritics + English)
    var headerSample = stripArabicDiacritics(lines.slice(0, 6).join(' ')).toLowerCase();
    var sponsoredNode = el.querySelector('a[href*="/ads/about"], a[aria-label*="Sponsored"], a[aria-label*="ممول"], span[aria-label*="Sponsored"], span[aria-label*="ممول"]');
    var isSponsored = !!(sponsoredNode || /\b(?:sponsored|ممول|إعلان\s+ممول|اعلان\s+ممول)\b/i.test(headerSample));

    var videoEl = el.querySelector('video');
    var isReel = !!(
      el.querySelector('a[href*="/reel/"], a[href*="/reels/"], [aria-label*="Reel"], [aria-label*="ريلز"]') ||
      (permalinkUrl && (permalinkUrl.indexOf('/reel/') !== -1 || permalinkUrl.indexOf('/reels/') !== -1))
    );
    var hasVideo = !!(
      videoEl ||
      isReel ||
      el.querySelector('a[href*="/watch/"], a[href*="/videos/"], [data-sigil*="inlineVideo"], [data-store*="videoID"], [aria-label*="Play"], [aria-label*="تشغيل"], [aria-label*="فيديو"], [aria-label*="Video"]')
    );
    var durationMatch = ownText.match(/\b(\d{1,2}:\d{2}(?::\d{2})?)\b/);
    var videoDuration = hasVideo ? (durationMatch ? durationMatch[1] : (isReel ? 'ريلز' : 'فيديو')) : '';
    var videoStreamUrl = (videoEl && (videoEl.currentSrc || videoEl.src)) ? (videoEl.currentSrc || videoEl.src) : '';

    var imgCandidates = Array.prototype.slice.call(el.querySelectorAll('img'));
    var bestImg = null;
    var bestArea = 0;
    for (var k = 0; k < imgCandidates.length; k++) {
      var im = imgCandidates[k];
      if (isInsideCommentSubtree(im, el)) continue;
      var w = im.naturalWidth || im.clientWidth || 0;
      var h = im.naturalHeight || im.clientHeight || 0;
      var area = w * h;
      if (w >= 110 && h >= 80 && area > bestArea && im.src && im.src.indexOf('http') === 0) {
        bestImg = im;
        bestArea = area;
      }
    }
    var posterUrl = (videoEl && videoEl.poster && videoEl.poster.indexOf('http') === 0) ? videoEl.poster : '';
    var imageUrl = bestImg ? bestImg.src : (posterUrl || extractBackgroundImageUrl(el));
    var imageDataUrl = bestImg ? captureVisibleImageDataUrl(bestImg) : '';

    var timestampLabel = extractTimestamp(lines.slice(0, 6).join(' ')) || extractTimestamp(ownText) || 'الآن';

    var normRawForCounts = stripArabicDiacritics(cleanRaw);
    var likesMatch = normRawForCounts.match(/(\d+(?:[.,]\d+)?[KkMmألف]*)\s*(?:إعجاب|اعجاب|أعجبني|اعجبني|Like|تفاعل)/i);
    var commentsMatch = normRawForCounts.match(/(\d+(?:[.,]\d+)?[KkMmألف]*)\s*(?:تعليق|تعليقات|Comment)/i);
    var sharesMatch = normRawForCounts.match(/(\d+(?:[.,]\d+)?[KkMmألف]*)\s*(?:مشاركة|مشاركات|Share)/i);

    // Check active liked state on post's own Like button
    var isLiked = false;
    var likeBtns = el.querySelectorAll('[role="button"][aria-pressed], a[data-sigil*="like"], [aria-label*="إلغاء الإعجاب"], [aria-label*="Remove Like"], [aria-label*="Unlike"]');
    for (var lb = 0; lb < likeBtns.length; lb++) {
      var lNode = likeBtns[lb];
      if (isInsideCommentSubtree(lNode, el)) continue;
      var lAria = cleanFbText(lNode.getAttribute('aria-label') || '');
      if (lNode.getAttribute('aria-pressed') === 'true' && /أعجبني|إعجاب|Like/i.test(lAria)) {
        isLiked = true;
        break;
      }
      if (/إلغاء الإعجاب|Remove Like|Unlike/i.test(lAria)) {
        isLiked = true;
        break;
      }
    }

    var bodyLines = lines.filter(function(l) {
      return !isNoiseLine(l, author, groupName, timestampLabel);
    });
    // Remove leading duplicate author/group/time header lines
    while (bodyLines.length > 0 && (bodyLines[0] === author || bodyLines[0] === timestampLabel || bodyLines[0] === groupName)) {
      bodyLines.shift();
    }
    var bodyText = bodyLines.join('\n').trim();
    if (bodyText.length > 900) bodyText = bodyText.substring(0, 900);

    var extractedComments = extractNestedComments(el, postId);
    var commentsLabel = commentsMatch ? commentsMatch[1] : (extractedComments.length > 0 ? String(extractedComments.length) : '');

    var kind = 'POST';
    if (hasVideo) {
      kind = 'VIDEO';
    } else if (groupName.length > 0 || (permalinkUrl && permalinkUrl.indexOf('/groups/') !== -1) || el.querySelector('a[href*="/groups/"]')) {
      kind = 'GROUP';
      if (!groupName) groupName = author;
    } else if (el.querySelector('a[href*="/pages/"], [aria-label*="Verified"], [aria-label*="موثق"]')) {
      kind = 'PAGE';
    }

    var itemObj = {
      id: postId,
      author: author,
      groupName: groupName,
      timestampLabel: timestampLabel,
      text: bodyText,
      permalinkUrl: permalinkUrl,
      imageUrl: imageUrl,
      videoDuration: videoDuration,
      isReel: isReel,
      videoStreamUrl: videoStreamUrl,
      likesLabel: likesMatch ? likesMatch[1] : '',
      commentsLabel: commentsLabel,
      sharesLabel: sharesMatch ? sharesMatch[1] : '',
      isLiked: isLiked,
      isSponsored: isSponsored,
      comments: extractedComments,
      kind: kind
    };
    return { itemJson: JSON.stringify(itemObj), imageDataUrl: imageDataUrl, itemObj: itemObj };
  }

  function isRealTopLevelFeedPost(el, rawText, isSponsoredHint) {
    if (isCommentOrReplyContainer(el)) return false;

    var hasLike = false;
    var hasComment = false;
    var hasShare = false;
    var hasReply = false;

    var actionNodes = el.querySelectorAll('a, button, div[role="button"], span[role="button"]');
    for (var i = 0; i < actionNodes.length; i++) {
      var node = actionNodes[i];
      if (isInsideCommentSubtree(node, el)) continue;
      var txt = stripArabicDiacritics(cleanFbText(node.innerText || '')).toLowerCase();
      var aria = stripArabicDiacritics(cleanFbText(node.getAttribute('aria-label') || '')).toLowerCase();
      var href = (node.getAttribute('href') || '').toLowerCase();

      if (txt === 'اعجبني' || txt === 'أعجبني' || txt === 'like' || txt === 'اعجاب' || aria.indexOf('اعجبني') !== -1 || aria.indexOf('أعجبني') !== -1 || aria.indexOf('like') !== -1 || href.indexOf('/a/like.php') !== -1) {
        hasLike = true;
      }
      if (txt === 'تعليق' || txt === 'comment' || aria.indexOf('تعليق') !== -1 || aria.indexOf('comment') !== -1) {
        hasComment = true;
      }
      if (txt === 'مشاركة' || txt === 'مشاركه' || txt === 'share' || aria.indexOf('مشاركة') !== -1 || aria.indexOf('مشاركه') !== -1 || aria.indexOf('share') !== -1 || href.indexOf('/sharer') !== -1) {
        hasShare = true;
      }
      if (txt === 'رد' || txt === 'reply' || /^رد\b|^reply\b/.test(aria)) {
        hasReply = true;
      }
    }

    // Comments have Like + Reply and NEVER Share
    if (hasReply && !hasShare) return false;

    // Sponsored / Ad cards are valid top-level feed posts even if action labels differ
    if (isSponsoredHint) return true;
    var normHead = stripArabicDiacritics(cleanFbText((rawText || '').substring(0, 220))).toLowerCase();
    if (el.querySelector('a[href*="/ads/about"], a[aria-label*="Sponsored"], a[aria-label*="ممول"]') ||
        /\b(?:sponsored|ممول|اعلان\s+ممول)\b/.test(normHead)) {
      return true;
    }

    // Real feed posts carry a post action bar (Like + Comment + Share)
    return hasLike && hasComment && hasShare;
  }

  function injectBoostBadge(el) {
    if (!el || el.querySelector('.wave-boost-pill')) return;
    var pill = document.createElement('div');
    pill.className = 'wave-boost-pill';
    pill.setAttribute('dir', 'rtl');
    pill.style.cssText = 'display:inline-flex;align-items:center;gap:4px;margin:6px 12px 2px 12px;padding:3px 10px;border-radius:999px;font-family:sans-serif;font-size:11.5px;font-weight:700;pointer-events:none;';
    applyBoostPillTheme(pill);
    pill.innerText = '✨ من اهتماماتك';
    if (el.firstChild) {
      el.insertBefore(pill, el.firstChild);
    } else {
      el.appendChild(pill);
    }
  }

  function renderCollapsedWaveBanner(el, postId, res) {
    if (el.getAttribute('data-wave-user-revealed') === '1' || (window.__waveUserRevealedIds && window.__waveUserRevealedIds[postId])) {
      return;
    }
    var origDisplay = el.style.display || '';
    var origVisibility = el.style.visibility || '';
    var bannerId = 'wave_banner_' + postId;
    el.setAttribute('data-wave-orig-display', origDisplay);
    el.setAttribute('data-wave-orig-visibility', origVisibility);
    el.setAttribute('data-wave-collapsed', '1');
    el.setAttribute('data-wave-topic-id', res.topicId || '');
    el.setAttribute('data-wave-banner-id', bannerId);
    el.style.display = 'none';

    var existingBanner = document.getElementById(bannerId);
    if (existingBanner) existingBanner.remove();

    var isTopicOrFocusBlock = res.priorityBucket === 'BLOCKED_TOPIC' ||
      (res.reason && (res.reason.indexOf('أُخفي منشور') !== -1 || res.reason.indexOf('اهتماماتي فقط') !== -1));
    var topicLabel = res.matchedCatalogTopicLabel || res.topicTitle || 'موضوع محظور';

    var banner = document.createElement('div');
    banner.id = bannerId;
    banner.className = 'wave-banner';
    banner.setAttribute('dir', 'rtl');
    banner.style.cssText = 'margin:8px 10px;padding:12px 14px;border-radius:14px;font-family:sans-serif;font-size:13px;line-height:1.5;display:flex;align-items:center;justify-content:space-between;gap:10px;flex-wrap:wrap;';

    var textCol = document.createElement('div');
    textCol.style.cssText = 'flex:1;min-width:160px;';

    var titleEl = document.createElement('div');
    titleEl.className = 'wave-banner-title';
    titleEl.style.cssText = 'font-weight:700;font-size:12.5px;';
    titleEl.innerText = isTopicOrFocusBlock
      ? (res.reason || ('أُخفي منشور (' + topicLabel + ') — باقي منشورات الكاتب ظاهرة'))
      : ('تم تقليل منشور متشابه عن ' + topicLabel);
    textCol.appendChild(titleEl);
    banner.appendChild(textCol);

    var row = document.createElement('div');
    row.style.cssText = 'display:flex;gap:6px;flex-wrap:wrap;align-items:center;';

    var showBtn = document.createElement('button');
    showBtn.type = 'button';
    showBtn.className = 'wave-banner-show-btn';
    showBtn.innerText = 'عرض المنشور';
    showBtn.style.cssText = 'padding:6px 12px;border-radius:999px;font-size:12px;font-weight:700;cursor:pointer;';
    showBtn.onclick = function(ev) {
      ev.preventDefault();
      ev.stopPropagation();
      revealElement(el, true);
    };
    row.appendChild(showBtn);

    var allowBtn = null;
    if (!isTopicOrFocusBlock && res.topicId) {
      allowBtn = document.createElement('button');
      allowBtn.type = 'button';
      allowBtn.className = 'wave-banner-allow-btn';
      allowBtn.innerText = 'السماح مؤقتًا';
      allowBtn.style.cssText = 'padding:6px 10px;border-radius:999px;border:none;background:transparent;font-size:11.5px;font-weight:600;cursor:pointer;';
      allowBtn.onclick = function(ev) {
        ev.preventDefault();
        ev.stopPropagation();
        if (window.WaveLocalBridge && window.WaveLocalBridge.allowTopic) {
          window.WaveLocalBridge.allowTopic(res.topicId);
        }
        revealTopic(res.topicId);
      };
      row.appendChild(allowBtn);
    }

    applyBannerTheme(banner, titleEl, showBtn, allowBtn);
    banner.appendChild(row);
    if (el.parentNode) {
      el.parentNode.insertBefore(banner, el);
    }
  }

  function computeStablePostId(el, text, hasMediaVideo) {
    var existingId = el.getAttribute('data-wave-post-id');
    if (existingId) return existingId;
    var permalinkAnchor = el.querySelector('a[href*="/reel/"], a[href*="/reels/"], a[href*="/watch/"], a[href*="/videos/"], a[href*="/story.php"], a[href*="/posts/"], a[href*="/permalink/"], a[href*="/photo"]');
    var permalinkKey = (permalinkAnchor && permalinkAnchor.href) ? normalizePermalinkKey(permalinkAnchor.href) : '';
    var cleanFallback = el.getAttribute('data-wave-clean-text') || text || '';
    var seedStr = (permalinkKey && permalinkKey.length >= 6)
      ? ('url_' + permalinkKey)
      : (cleanFallback.substring(0, 180) + '_' + text.length + '_' + (hasMediaVideo ? 'vid' : 'txt'));
    var postId = 'fb_' + hashString(seedStr);
    el.setAttribute('data-wave-post-id', postId);
    return postId;
  }

  function scanArticles() {
    if (!window.WaveLocalBridge) return;
    if (isExcludedPage()) {
      if (batchTimer) {
        clearTimeout(batchTimer);
        batchTimer = null;
      }
      clearAllOverlays();
      return;
    }

    var candidates = document.querySelectorAll('article, div[role="article"], div[data-tracking-duration-id]');
    var processedThisTick = 0;
    var hasMore = false;

    for (var i = 0; i < candidates.length; i++) {
      var el = candidates[i];
      if (el.getAttribute('data-wave-user-revealed') === '1') continue;
      if (el.getAttribute('data-wave-checked') === '1') continue;
      if (isInteractiveProtectedElement(el)) continue;

      var text = cleanFbText(el.innerText || '');
      var hasMediaVideo = !!(el.querySelector('video, a[href*="/reel/"], a[href*="/watch/"], a[href*="/videos/"]'));
      if (text.length < 24 && !hasMediaVideo) continue;

      if (!isRealTopLevelFeedPost(el, text, false)) continue;

      if (processedThisTick >= MAX_POSTS_PER_TICK) {
        hasMore = true;
        break;
      }
      processedThisTick++;

      // Stable virtualization-safe postId (never includes DOM index)
      var postId = computeStablePostId(el, text, hasMediaVideo);
      if (window.__waveUserRevealedIds && window.__waveUserRevealedIds[postId]) {
        el.setAttribute('data-wave-user-revealed', '1');
        el.setAttribute('data-wave-checked', '1');
        continue;
      }
      el.setAttribute('data-wave-checked', '1');

      var extracted = null;
      try {
        extracted = extractStructuredItem(el, postId, text);
        if (window.WaveLocalBridge.reportVisiblePost) {
          window.WaveLocalBridge.reportVisiblePost(extracted.itemJson, extracted.imageDataUrl);
        }
      } catch (e) {}

      if (!window.__waveFilteringEnabled) continue;

      // Send ONLY clean post body text (never raw comments, author headers, or UI chrome)
      var cleanBody = (extracted && extracted.itemObj && extracted.itemObj.text) ? extracted.itemObj.text : '';
      var isSponsored = !!(extracted && extracted.itemObj && extracted.itemObj.isSponsored);
      var snippetForEngine = isSponsored ? (cleanBody + '\nممول sponsored') : cleanBody;
      if (!snippetForEngine || snippetForEngine.trim().length < 10) continue;

      el.setAttribute('data-wave-clean-text', cleanBody.substring(0, 420));

      try {
        var resJson = window.WaveLocalBridge.analyzeSnippet(postId, snippetForEngine);
        var res = JSON.parse(resJson);
        if (res.matchedCatalogTopicId) {
          el.setAttribute('data-wave-catalog-topic-id', res.matchedCatalogTopicId);
        }
        if (res.action === 'COLLAPSE') {
          renderCollapsedWaveBanner(el, postId, res);
        } else if (res.priorityBucket === 'BOOSTED_INTEREST') {
          injectBoostBadge(el);
        }
      } catch (e) {}
    }

    if (hasMore && !batchTimer) {
      batchTimer = setTimeout(function() {
        batchTimer = null;
        scanArticles();
      }, 40);
    }
  }

  // Strictly passive listener: learns user topic affinity from real Facebook Like/Comment taps (zero automation)
  if (!window.__wavePassiveListenerAttached) {
    window.__wavePassiveListenerAttached = true;
    document.addEventListener('click', function(ev) {
      try {
        if (!window.WaveLocalBridge || !window.WaveLocalBridge.recordEngagement) return;
        var target = ev.target;
        if (!target || !target.closest) return;
        if (target.closest('.wave-banner')) return;
        var postEl = target.closest('[data-wave-post-id]');
        if (!postEl) return;
        var actionBtn = target.closest('a, button, div[role="button"], span[role="button"]');
        if (!actionBtn || isInsideCommentSubtree(actionBtn, postEl)) return;
        var txt = stripArabicDiacritics(cleanFbText(actionBtn.innerText || '')).toLowerCase();
        var aria = stripArabicDiacritics(cleanFbText(actionBtn.getAttribute('aria-label') || '')).toLowerCase();
        var isLike = txt === 'اعجبني' || txt === 'أعجبني' || txt === 'like' || aria.indexOf('اعجبني') !== -1 || aria.indexOf('أعجبني') !== -1 || aria.indexOf('like') !== -1;
        var isComment = txt === 'تعليق' || txt === 'comment' || aria.indexOf('تعليق') !== -1 || aria.indexOf('comment') !== -1;
        if (!isLike && !isComment) return;
        var topicId = postEl.getAttribute('data-wave-catalog-topic-id') || '';
        var cleanText = postEl.getAttribute('data-wave-clean-text') || '';
        window.WaveLocalBridge.recordEngagement(topicId, cleanText, isComment ? 0.20 : 0.15);
      } catch (e) {}
    }, { capture: false, passive: true });
  }

  scanArticles();
  var timer = null;
  var observer = new MutationObserver(function() {
    if (timer) clearTimeout(timer);
    timer = setTimeout(scanArticles, 650);
  });
  if (document.body) {
    observer.observe(document.body, { childList: true, subtree: true });
  }
})();
"""
