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
import androidx.compose.foundation.layout.windowInsetsBottomHeight
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.Lock
import androidx.compose.material.icons.outlined.Public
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
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.example.domain.model.PostFilterDecision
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
    val onExtractedFeedItem: ((itemJson: String, imageDataUrl: String?) -> Unit)? = null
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
    fun triggerLikeOnPost(postId: String, onResult: (Boolean) -> Unit) {
        val view = webView ?: run {
            onResult(false)
            return
        }
        val escapedId = JSONObject.quote(postId)
        view.evaluateJavascript(
            "window.__waveLikePost ? window.__waveLikePost($escapedId) : false"
        ) { raw ->
            onResult(raw == "true")
        }
    }

    /**
     * Attempts to submit a real authenticated comment directly onto the matching DOM post.
     * Returns true if submitted inline, or false if the caller should open the post's focused comment view.
     */
    fun triggerCommentOnPost(postId: String, commentText: String, onResult: (Boolean) -> Unit) {
        val view = webView ?: run {
            onResult(false)
            return
        }
        val escapedId = JSONObject.quote(postId)
        val escapedComment = JSONObject.quote(commentText)
        view.evaluateJavascript(
            "window.__waveSubmitComment ? window.__waveSubmitComment($escapedId, $escapedComment) : false"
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

    LaunchedEffect(state.isReadabilityModeEnabled, isDarkTheme, state.webView) {
        state.webView?.evaluateJavascript(
            "if (window.__waveSetThemeDark) { window.__waveSetThemeDark($isDarkTheme); }",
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

            if (state.errorMessage != null) {
                Box(modifier = Modifier.padding(14.dp)) {
                    CalmStateCard(
                        icon = Icons.Outlined.Public,
                        title = "تعذر تحميل الصفحة",
                        description = "تحقق من اتصال الإنترنت ثم أعد المحاولة. يمكنك أيضًا تجربة صفحة الدخول السريع (mbasic) من القائمة.",
                        actionLabel = "إعادة المحاولة",
                        onAction = {
                            state.dismissError()
                            state.reload()
                        }
                    )
                }
            }

            AndroidView(
                modifier = Modifier
                    .fillMaxWidth()
                    .weight(1f)
                    .testTag("wave_reusable_webview"),
                factory = { ctx ->
                    WebView(ctx).apply {
                        layoutParams = ViewGroup.LayoutParams(
                            ViewGroup.LayoutParams.MATCH_PARENT,
                            ViewGroup.LayoutParams.MATCH_PARENT
                        )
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
                                        onMainFrameError = { _ -> }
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
                                        "if (window.__waveSetFilteringEnabled) { window.__waveSetFilteringEnabled(${hooks.filteringEnabled}); }",
                                        null
                                    )
                                }
                            },
                            onMainFrameError = { desc ->
                                state.isLoading = false
                                state.errorMessage = desc
                            }
                        )

                        state.webView = this
                        state.refreshLoginSessionState()
                        loadUrl(WaveWebViewHelpers.sanitizeUrl(state.currentUrl, config.initialUrl))
                    }
                },
                update = { view ->
                    state.webView = view
                }
            )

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
    onMainFrameError: (String?) -> Unit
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
            .put("topicId", decision.topicId ?: "")
            .put("topicTitle", decision.topicTitle ?: "موضوع متكرر")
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
private const val WAVE_DOM_OBSERVER_JS = """
(function() {
  if (window.__waveObserverAttached) return;
  window.__waveObserverAttached = true;
  window.__waveFilteringEnabled = true;

  function isExcludedPage() {
    var path = (window.location.pathname || '').toLowerCase();
    return path.indexOf('/login') !== -1 ||
           path.indexOf('/checkpoint') !== -1 ||
           path.indexOf('/two_step') !== -1 ||
           path.indexOf('/two_factor') !== -1 ||
           path.indexOf('/recover') !== -1 ||
           path.indexOf('/notifications') !== -1 ||
           path.indexOf('/composer') !== -1 ||
           path.indexOf('/messages') !== -1 ||
           path.indexOf('/settings') !== -1 ||
           path.indexOf('/reg') !== -1;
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

  function revealElement(el) {
    if (!el) return;
    var orig = el.getAttribute('data-wave-orig-display');
    el.style.display = (orig !== null) ? orig : '';
    el.removeAttribute('data-wave-collapsed');
    var bannerId = el.getAttribute('data-wave-banner-id');
    if (bannerId) {
      var banner = document.getElementById(bannerId);
      if (banner) banner.remove();
    }
  }

  function revealTopic(topicId) {
    var nodes = document.querySelectorAll('[data-wave-collapsed="1"]');
    nodes.forEach(function(el) {
      if (!topicId || el.getAttribute('data-wave-topic-id') === topicId) {
        revealElement(el);
      }
    });
  }

  window.__waveSetFilteringEnabled = function(enabled) {
    window.__waveFilteringEnabled = !!enabled;
    if (!enabled) {
      revealTopic(null);
    } else {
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

  window.__waveLikePost = function(postId) {
    try {
      var el = document.querySelector('[data-wave-post-id="' + postId + '"]');
      if (!el) return false;
      var likeSelectors = [
        '[role="button"][aria-label*="أعجبني"]',
        '[role="button"][aria-label*="Like"]',
        'a[aria-label*="أعجبني"]',
        'a[aria-label*="Like"]',
        'button[aria-label*="أعجبني"]',
        'button[aria-label*="Like"]',
        'a[href*="/a/like.php"]',
        'a[data-sigil*="like"]'
      ];
      for (var i = 0; i < likeSelectors.length; i++) {
        var btn = el.querySelector(likeSelectors[i]);
        if (btn) {
          btn.click();
          return true;
        }
      }
      var allButtons = el.querySelectorAll('a, button, div[role="button"], span[role="button"]');
      for (var j = 0; j < allButtons.length; j++) {
        var txt = (allButtons[j].innerText || '').trim();
        if (txt === 'أعجبني' || txt === 'Like' || txt === 'أحببته') {
          allButtons[j].click();
          return true;
        }
      }
    } catch (e) {}
    return false;
  };

  window.__waveSubmitComment = function(postId, commentText) {
    try {
      var el = document.querySelector('[data-wave-post-id="' + postId + '"]');
      if (!el || !commentText) return false;
      var input = el.querySelector('textarea, input[type="text"], div[contenteditable="true"][role="textbox"]');
      if (!input) {
        var commentBtn = el.querySelector('[aria-label*="تعليق"], [aria-label*="Comment"], a[href*="#footer_action_list"]');
        if (commentBtn) commentBtn.click();
        return false;
      }
      input.focus();
      if (input.isContentEditable) {
        input.innerText = commentText;
      } else {
        input.value = commentText;
      }
      input.dispatchEvent(new Event('input', { bubbles: true }));
      var submitBtn = el.querySelector('button[type="submit"], input[type="submit"], [aria-label*="إرسال"], [aria-label*="Send"], [aria-label*="نشر"]');
      if (submitBtn) {
        submitBtn.click();
        return true;
      }
    } catch (e) {}
    return false;
  };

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
    var lines = rawText.split('\n').map(function(s) { return s.trim(); }).filter(function(s) { return s.length > 0; });
    var headerLink = el.querySelector('h3 a, h4 a, strong a, header a[href], a[role="link"] strong');
    var author = (headerLink && headerLink.innerText ? headerLink.innerText.trim() : '') || (lines[0] || 'منشور فيسبوك');
    if (author.length > 56) author = author.substring(0, 56);

    var groupLinks = el.querySelectorAll('a[href*="/groups/"]');
    var groupName = '';
    for (var g = 0; g < groupLinks.length; g++) {
      var candidateG = (groupLinks[g].innerText || '').trim();
      if (candidateG.length >= 2 && candidateG.length <= 72 && candidateG !== author) {
        groupName = candidateG;
        break;
      }
    }

    var permalinkAnchor = el.querySelector('a[href*="/reel/"], a[href*="/reels/"], a[href*="/watch/"], a[href*="/videos/"], a[href*="/story.php"], a[href*="/posts/"], a[href*="/permalink/"], a[href*="/photo"]');
    var permalinkUrl = (permalinkAnchor && permalinkAnchor.href) ? permalinkAnchor.href : window.location.href;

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
    var durationMatch = rawText.match(/\b(\d{1,2}:\d{2}(?::\d{2})?)\b/);
    var videoDuration = hasVideo ? (durationMatch ? durationMatch[1] : (isReel ? 'ريلز' : 'فيديو')) : '';
    var videoStreamUrl = (videoEl && (videoEl.currentSrc || videoEl.src)) ? (videoEl.currentSrc || videoEl.src) : '';

    var imgCandidates = Array.prototype.slice.call(el.querySelectorAll('img'));
    var bestImg = null;
    var bestArea = 0;
    for (var k = 0; k < imgCandidates.length; k++) {
      var im = imgCandidates[k];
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

    var timeMatch = rawText.match(/(منذ\s+[^\n·•]{2,18}|\b\d+\s*[mhd]\b|\b\d+\s*(?:د|س|ي)\b)/i);
    var timestampLabel = timeMatch ? timeMatch[1].trim() : 'الآن';

    var likesMatch = rawText.match(/(\d+(?:[.,]\d+)?[KkMmألف]*)\s*(?:إعجاب|أعجبني|Like|تفاعل)/i);
    var commentsMatch = rawText.match(/(\d+(?:[.,]\d+)?[KkMmألف]*)\s*(?:تعليق|تعليقات|Comment)/i);

    var bodyLines = lines.filter(function(l) {
      if (l === author || l === groupName || l === timestampLabel) return false;
      if (l === 'أعجبني' || l === 'تعليق' || l === 'مشاركة' || l === 'Like' || l === 'Comment' || l === 'Share' || l === 'متابعة' || l === 'Follow') return false;
      return l.length > 2;
    });
    var bodyText = bodyLines.join('\n').trim();
    if (bodyText.length < 10 && !hasVideo) bodyText = rawText;
    if (bodyText.length > 750) bodyText = bodyText.substring(0, 750);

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
      commentsLabel: commentsMatch ? commentsMatch[1] : '',
      kind: kind
    };
    return { itemJson: JSON.stringify(itemObj), imageDataUrl: imageDataUrl };
  }

  function scanArticles() {
    if (!window.WaveLocalBridge) return;
    if (isExcludedPage()) return;

    var candidates = document.querySelectorAll('article, div[role="article"], div[data-tracking-duration-id]');
    candidates.forEach(function(el, idx) {
      if (el.getAttribute('data-wave-checked') === '1') return;
      if (isInteractiveProtectedElement(el)) return;

      var text = (el.innerText || '').trim();
      var hasMediaVideo = !!(el.querySelector('video, a[href*="/reel/"], a[href*="/watch/"], a[href*="/videos/"]'));
      if (text.length < 24 && !hasMediaVideo) return;

      el.setAttribute('data-wave-checked', '1');
      var seedStr = (text.substring(0, 180) || '') + '_' + (hasMediaVideo ? 'vid' : 'txt') + '_' + idx;
      var postId = 'fb_' + hashString(seedStr);
      el.setAttribute('data-wave-post-id', postId);

      try {
        var extracted = extractStructuredItem(el, postId, text);
        if (window.WaveLocalBridge.reportVisiblePost) {
          window.WaveLocalBridge.reportVisiblePost(extracted.itemJson, extracted.imageDataUrl);
        }
      } catch (e) {}

      if (!window.__waveFilteringEnabled) return;

      try {
        var resJson = window.WaveLocalBridge.analyzeSnippet(postId, text);
        var res = JSON.parse(resJson);
        if (res.action === 'COLLAPSE') {
          var origDisplay = el.style.display || '';
          var bannerId = 'wave_banner_' + postId + '_' + idx;
          el.setAttribute('data-wave-orig-display', origDisplay);
          el.setAttribute('data-wave-collapsed', '1');
          el.setAttribute('data-wave-topic-id', res.topicId || '');
          el.setAttribute('data-wave-banner-id', bannerId);
          el.style.display = 'none';

          var banner = document.createElement('div');
          banner.id = bannerId;
          banner.setAttribute('dir', 'rtl');
          banner.style.cssText = 'margin:10px 8px;padding:14px 16px;border-radius:16px;background:#FFFFFF;color:#191C1A;border:1.5px solid #904D00;font-family:sans-serif;font-size:13.5px;line-height:1.55;box-shadow:0 2px 10px rgba(0,0,0,0.04);';

          var titleEl = document.createElement('div');
          titleEl.style.cssText = 'font-weight:700;margin-bottom:4px;color:#191C1A;';
          titleEl.innerText = 'تم تقليل منشور متشابه عن ' + (res.topicTitle || 'موضوع متكرر');
          banner.appendChild(titleEl);

          var subEl = document.createElement('div');
          subEl.style.cssText = 'font-size:12px;color:#3F4943;margin-bottom:10px;';
          subEl.innerText = 'تم الاحتفاظ بالمنشور الأحدث إفادة وتطبيق وضع القراءة الهادئة.';
          banner.appendChild(subEl);

          var row = document.createElement('div');
          row.style.cssText = 'display:flex;gap:8px;flex-wrap:wrap;';

          var keepBtn = document.createElement('button');
          keepBtn.type = 'button';
          keepBtn.innerText = 'استمرار الفلترة';
          keepBtn.style.cssText = 'padding:7px 14px;border-radius:999px;border:none;background:#005439;color:#FFFFFF;font-size:12px;font-weight:700;';
          keepBtn.onclick = function(ev) {
            ev.preventDefault();
            ev.stopPropagation();
            banner.style.opacity = '0.72';
          };

          var showBtn = document.createElement('button');
          showBtn.type = 'button';
          showBtn.innerText = 'عرض الكل';
          showBtn.style.cssText = 'padding:7px 14px;border-radius:999px;border:1px solid #BFC9C1;background:#FFFFFF;color:#191C1A;font-size:12px;font-weight:600;';
          showBtn.onclick = function(ev) {
            ev.preventDefault();
            ev.stopPropagation();
            revealElement(el);
          };

          var allowBtn = document.createElement('button');
          allowBtn.type = 'button';
          allowBtn.innerText = 'السماح مؤقتًا';
          allowBtn.style.cssText = 'padding:7px 10px;border-radius:999px;border:none;background:transparent;color:#904D00;font-size:12px;font-weight:600;';
          allowBtn.onclick = function(ev) {
            ev.preventDefault();
            ev.stopPropagation();
            if (res.topicId && window.WaveLocalBridge && window.WaveLocalBridge.allowTopic) {
              window.WaveLocalBridge.allowTopic(res.topicId);
            }
            revealTopic(res.topicId);
          };

          row.appendChild(keepBtn);
          row.appendChild(showBtn);
          row.appendChild(allowBtn);
          banner.appendChild(row);

          if (el.parentNode) {
            el.parentNode.insertBefore(banner, el);
          }
        }
      } catch (e) {}
    });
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
