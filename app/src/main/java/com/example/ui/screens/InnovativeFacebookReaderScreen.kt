package com.example.ui.screens

import android.webkit.CookieManager
import android.webkit.WebSettings
import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowForward
import androidx.compose.material.icons.automirrored.outlined.KeyboardArrowLeft
import androidx.compose.material.icons.automirrored.outlined.Logout
import androidx.compose.material.icons.automirrored.outlined.OpenInNew
import androidx.compose.material.icons.automirrored.outlined.Send
import androidx.compose.material.icons.automirrored.outlined.TrendingUp
import androidx.compose.material.icons.filled.Bookmark
import androidx.compose.material.icons.filled.ThumbUp
import androidx.compose.material.icons.outlined.Article
import androidx.compose.material.icons.outlined.AutoAwesome
import androidx.compose.material.icons.outlined.BookmarkBorder
import androidx.compose.material.icons.outlined.ChatBubbleOutline
import androidx.compose.material.icons.outlined.ChromeReaderMode
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.Create
import androidx.compose.material.icons.outlined.DocumentScanner
import androidx.compose.material.icons.outlined.ExpandLess
import androidx.compose.material.icons.outlined.ExpandMore
import androidx.compose.material.icons.outlined.Groups
import androidx.compose.material.icons.outlined.Home
import androidx.compose.material.icons.outlined.Language
import androidx.compose.material.icons.outlined.Lock
import androidx.compose.material.icons.outlined.Login
import androidx.compose.material.icons.outlined.MoreVert
import androidx.compose.material.icons.outlined.Notifications
import androidx.compose.material.icons.outlined.Pause
import androidx.compose.material.icons.outlined.PlayArrow
import androidx.compose.material.icons.outlined.PlayCircle
import androidx.compose.material.icons.outlined.Public
import androidx.compose.material.icons.outlined.Refresh
import androidx.compose.material.icons.outlined.Settings
import androidx.compose.material.icons.outlined.ThumbUp
import androidx.compose.material.icons.outlined.Waves
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil.compose.AsyncImage
import coil.request.ImageRequest
import com.example.domain.model.ExtractedFacebookItem
import com.example.domain.model.FacebookItemKind
import com.example.domain.model.FilterAction
import com.example.domain.model.FilteringPhase
import com.example.domain.model.PostFilterDecision
import com.example.domain.model.ReaderContentChannel
import com.example.domain.model.SavedReaderBookmark
import com.example.domain.model.TopicWave
import com.example.ui.PauseLockPolicy
import com.example.ui.WaveUiState
import com.example.ui.components.CalmStateCard
import com.example.ui.components.WaveWebFilterHooks
import com.example.ui.components.WaveWebUrls
import com.example.ui.components.WaveWebView
import com.example.ui.components.WaveWebViewConfig
import com.example.ui.components.WaveWebViewHelpers
import com.example.ui.components.rememberWaveWebViewState

/**
 * Display entry inside the Innovative Facebook Reader feed.
 */
sealed class ReaderFeedEntry {
    abstract val key: String

    data class SingleItem(
        override val key: String,
        val item: ExtractedFacebookItem
    ) : ReaderFeedEntry()

    data class GroupDigest(
        override val key: String,
        val groupName: String,
        val activeItems: List<ExtractedFacebookItem>,
        val excludedDuplicateCount: Int,
        val topicHighlights: List<String>,
        val latestTimestamp: String,
        val primaryUrl: String
    ) : ReaderFeedEntry()
}

/**
 * Pure-Kotlin helper that filters real extracted Facebook items by channel, respects collapsed waves
 * unless revealed, and clusters multiple posts from the same Facebook group into a calm Group Digest card.
 */
object ReaderFeedOrganizer {

    fun organize(
        items: List<ExtractedFacebookItem>,
        channel: ReaderContentChannel,
        filteringEnabled: Boolean,
        revealedTopicIds: Set<String>
    ): List<ReaderFeedEntry> {
        if (channel == ReaderContentChannel.SAVED) return emptyList()

        val channelFiltered = items.filter { item ->
            when (channel) {
                ReaderContentChannel.ALL -> true
                ReaderContentChannel.POSTS -> item.kind == FacebookItemKind.POST
                ReaderContentChannel.VIDEOS -> item.kind == FacebookItemKind.VIDEO
                ReaderContentChannel.GROUPS -> item.kind == FacebookItemKind.GROUP
                ReaderContentChannel.PAGES -> item.kind == FacebookItemKind.PAGE
                ReaderContentChannel.SAVED -> false
            }
        }

        val entries = mutableListOf<ReaderFeedEntry>()
        val emittedGroups = mutableSetOf<String>()

        for (item in channelFiltered) {
            val isCollapsed = filteringEnabled &&
                item.decision?.action == FilterAction.COLLAPSE &&
                item.decision.topicId !in revealedTopicIds

            if (item.kind == FacebookItemKind.GROUP) {
                val gName = item.groupName?.ifBlank { item.author } ?: item.author
                if (gName in emittedGroups) continue
                val sameGroupAll = channelFiltered.filter {
                    it.kind == FacebookItemKind.GROUP &&
                        (it.groupName?.ifBlank { it.author } ?: it.author) == gName
                }
                if (sameGroupAll.size >= 2) {
                    emittedGroups.add(gName)
                    val collapsedInGroup = sameGroupAll.count {
                        filteringEnabled &&
                            it.decision?.action == FilterAction.COLLAPSE &&
                            it.decision.topicId !in revealedTopicIds
                    }
                    val visibleInGroup = sameGroupAll.filterNot {
                        filteringEnabled &&
                            it.decision?.action == FilterAction.COLLAPSE &&
                            it.decision.topicId !in revealedTopicIds
                    }.ifEmpty { listOf(sameGroupAll.first()) }

                    val highlights = visibleInGroup
                        .map { snippet ->
                            val clean = snippet.text.lineSequence().firstOrNull()?.trim().orEmpty()
                            if (clean.length > 34) clean.take(34) + "…" else clean
                        }
                        .filter { it.isNotBlank() }
                        .distinct()
                        .take(3)

                    entries.add(
                        ReaderFeedEntry.GroupDigest(
                            key = "group_digest_${gName.hashCode()}",
                            groupName = gName,
                            activeItems = visibleInGroup,
                            excludedDuplicateCount = collapsedInGroup,
                            topicHighlights = highlights,
                            latestTimestamp = visibleInGroup.first().timestampLabel,
                            primaryUrl = visibleInGroup.first().permalinkUrl
                        )
                    )
                    continue
                }
            }

            if (!isCollapsed) {
                entries.add(
                    ReaderFeedEntry.SingleItem(
                        key = "reader_${item.id}",
                        item = item
                    )
                )
            }
        }
        return entries
    }
}

/**
 * Primary Root Screen — "قارئ فيسبوك المبتكر" (Innovative Facebook Reader) +
 * Instant-Switch Slim Interactive Facebook Browser with Readability Mode.
 *
 * Mounts ONE shared authenticated [WaveWebView] continuously so switching between the calm
 * native Stitch Reader and the live Interactive Facebook Browser takes 0ms without losing session,
 * while live DOM extraction + local PaddleOCR ONNX enrich real posts purely on-device.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun InnovativeFacebookReaderScreen(
    uiState: WaveUiState,
    isDarkTheme: Boolean,
    onToggleFiltering: (Boolean) -> Unit,
    onSelectChannel: (ReaderContentChannel) -> Unit,
    onToggleBookmark: (ExtractedFacebookItem) -> Unit,
    onRemoveBookmark: (SavedReaderBookmark) -> Unit,
    onDismissDigestBanner: (String) -> Unit,
    onRevealTopicInReader: (String) -> Unit,
    onEvaluateWebPost: (String, String) -> PostFilterDecision,
    onAllowWebTopicTemporarily: (String) -> Unit,
    onExtractedWebFeedItem: (String, String?) -> Unit,
    onClearReaderSessionItems: () -> Unit,
    onLikeReaderItem: (String, Boolean) -> Unit,
    onSetReaderFeedback: (String?) -> Unit,
    onOpenMarketPulse: () -> Unit,
    onOpenSettings: () -> Unit,
    onOpenWaves: () -> Unit,
    onRetryEngineInit: () -> Unit = {},
    onOpenLocalAiPrivacy: () -> Unit = {},
    modifier: Modifier = Modifier
) {
    var showInteractiveBrowser by rememberSaveable { mutableStateOf(false) }
    var showAddressBar by rememberSaveable { mutableStateOf(false) }
    var showOverflowMenu by remember { mutableStateOf(false) }
    var showLogoutConfirmDialog by rememberSaveable { mutableStateOf(false) }
    var commentTargetItem by remember { mutableStateOf<ExtractedFacebookItem?>(null) }

    val webState = rememberWaveWebViewState(initialUrl = WaveWebUrls.FACEBOOK_HOME)
    var urlInput by rememberSaveable { mutableStateOf(WaveWebUrls.FACEBOOK_HOME) }

    LaunchedEffect(webState) {
        webState.setUrlFilter { uri ->
            WaveWebViewHelpers.isAllowedWebScheme(uri.scheme)
        }
    }

    LaunchedEffect(webState.currentUrl) {
        urlInput = webState.currentUrl
    }

    BackHandler(enabled = showInteractiveBrowser && !webState.canGoBack && webState.popupWebView == null) {
        showInteractiveBrowser = false
    }

    val openUrlInInteractiveBrowser: (String) -> Unit = { url ->
        webState.navigateTo(url)
        showInteractiveBrowser = true
    }

    val handleLikeItem: (ExtractedFacebookItem) -> Unit = { item ->
        val nextLiked = !item.isLiked
        onLikeReaderItem(item.id, nextLiked)
        webState.triggerLikeOnPost(item.id) { succeeded ->
            if (succeeded) {
                onSetReaderFeedback(if (nextLiked) "تم تسجيل الإعجاب بالمنشور" else "تم إلغاء الإعجاب")
            } else {
                onSetReaderFeedback("جاري فتح المنشور لتأكيد الإعجاب")
                openUrlInInteractiveBrowser(item.permalinkUrl)
            }
        }
    }

    val handleOpenCommentComposer: (ExtractedFacebookItem) -> Unit = { item ->
        commentTargetItem = item
    }

    val bookmarkedIds = remember(uiState.savedBookmarks) {
        uiState.savedBookmarks.map { it.id }.toSet()
    }

    val activeDigestWave: TopicWave? = remember(
        uiState.waves,
        uiState.dismissedDigestTopicIds,
        uiState.config.filteringEnabled
    ) {
        if (!uiState.config.filteringEnabled) {
            null
        } else {
            uiState.waves.firstOrNull { wave ->
                (wave.phase == FilteringPhase.REDUCED || wave.phase == FilteringPhase.LIMITED) &&
                    wave.collapsedCount > 0 &&
                    wave.id !in uiState.dismissedDigestTopicIds
            }
        }
    }

    val organizedEntries = remember(
        uiState.extractedReaderItems,
        uiState.selectedReaderChannel,
        uiState.config.filteringEnabled,
        uiState.revealedTopicIds
    ) {
        ReaderFeedOrganizer.organize(
            items = uiState.extractedReaderItems,
            channel = uiState.selectedReaderChannel,
            filteringEnabled = uiState.config.filteringEnabled,
            revealedTopicIds = uiState.revealedTopicIds
        )
    }

    Box(
        modifier = modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background)
    ) {
        // Layer 1: Always-mounted Live Interactive Browser (kept alive for instant switching & real DOM extraction)
        Column(
            modifier = Modifier
                .fillMaxSize()
                .alpha(if (showInteractiveBrowser) 1f else 0f)
        ) {
            SlimInteractiveBrowserTopBar(
                currentUrl = webState.currentUrl,
                isFilteringEnabled = uiState.config.filteringEnabled,
                isPauseUnlocked = uiState.isPauseUnlocked,
                pauseLockRemainingMs = uiState.pauseLockRemainingMs,
                isReadabilityEnabled = webState.isReadabilityModeEnabled,
                showOverflowMenu = showOverflowMenu,
                onBackToReader = { showInteractiveBrowser = false },
                onToggleFiltering = { onToggleFiltering(!uiState.config.filteringEnabled) },
                onToggleReadability = { webState.toggleReadabilityMode() },
                onOpenOverflow = { showOverflowMenu = true },
                onDismissOverflow = { showOverflowMenu = false },
                onHome = {
                    showOverflowMenu = false
                    webState.openFacebookHome()
                },
                onCreatePost = {
                    showOverflowMenu = false
                    webState.openFacebookComposer()
                },
                onNotifications = {
                    showOverflowMenu = false
                    webState.openFacebookNotifications()
                },
                onReload = {
                    showOverflowMenu = false
                    webState.reload()
                },
                onMbasicLogin = {
                    showOverflowMenu = false
                    webState.openMbasicLogin()
                },
                onToggleAddressBar = {
                    showOverflowMenu = false
                    showAddressBar = !showAddressBar
                },
                onOpenSettings = {
                    showOverflowMenu = false
                    onOpenSettings()
                },
                onLogout = {
                    showOverflowMenu = false
                    showLogoutConfirmDialog = true
                }
            )

            AnimatedVisibility(visible = showAddressBar && showInteractiveBrowser) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .background(MaterialTheme.colorScheme.surface)
                        .padding(horizontal = 12.dp, vertical = 6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    OutlinedTextField(
                        value = urlInput,
                        onValueChange = { urlInput = it },
                        singleLine = true,
                        shape = RoundedCornerShape(14.dp),
                        textStyle = MaterialTheme.typography.bodySmall,
                        placeholder = { Text(WaveWebUrls.FACEBOOK_HOME) },
                        modifier = Modifier
                            .weight(1f)
                            .testTag("web_url_input")
                    )
                    OutlinedButton(
                        onClick = {
                            webState.navigateTo(urlInput)
                            showAddressBar = false
                        },
                        shape = RoundedCornerShape(12.dp),
                        modifier = Modifier.testTag("web_go_button")
                    ) {
                        Text("انتقال", style = MaterialTheme.typography.labelMedium)
                    }
                }
            }

            WaveWebView(
                state = webState,
                modifier = Modifier
                    .fillMaxWidth()
                    .weight(1f),
                config = WaveWebViewConfig(
                    initialUrl = WaveWebUrls.FACEBOOK_HOME,
                    enableJavaScript = true,
                    persistCookies = true,
                    supportMultipleWindows = true,
                    allowFileChooser = true
                ),
                filterHooks = WaveWebFilterHooks(
                    filteringEnabled = uiState.config.filteringEnabled,
                    onEvaluatePost = onEvaluateWebPost,
                    onAllowTopicTemporarily = onAllowWebTopicTemporarily,
                    onExtractedFeedItem = onExtractedWebFeedItem
                ),
                isDarkTheme = isDarkTheme
            )
        }

        // Layer 2: Stitch Innovative Facebook Reader Surface (Primary Default Screen)
        if (!showInteractiveBrowser) {
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .background(MaterialTheme.colorScheme.background)
            ) {
                ReaderFocusTopHeader(
                    isFilteringEnabled = uiState.config.filteringEnabled,
                    isPauseUnlocked = uiState.isPauseUnlocked,
                    pauseLockRemainingMs = uiState.pauseLockRemainingMs,
                    selectedChannel = uiState.selectedReaderChannel,
                    savedCount = uiState.savedBookmarks.size,
                    onOpenMarketPulse = onOpenMarketPulse,
                    onOpenSettings = onOpenSettings,
                    onSwitchToBrowser = { showInteractiveBrowser = true },
                    onToggleFiltering = { onToggleFiltering(!uiState.config.filteringEnabled) },
                    onSelectChannel = onSelectChannel
                )

                // Calm dismissible feedback banner (Like/Comment confirmation or 30-min lock notice)
                AnimatedVisibility(visible = !uiState.readerFeedbackBanner.isNullOrBlank()) {
                    Surface(
                        color = MaterialTheme.colorScheme.surfaceContainerLow,
                        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.55f)),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 14.dp, vertical = 8.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Text(
                                text = uiState.readerFeedbackBanner.orEmpty(),
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurface,
                                modifier = Modifier.weight(1f)
                            )
                            IconButton(
                                onClick = { onSetReaderFeedback(null) },
                                modifier = Modifier.size(32.dp)
                            ) {
                                Icon(
                                    imageVector = Icons.Outlined.Close,
                                    contentDescription = "إغلاق التنبيه",
                                    modifier = Modifier.size(16.dp)
                                )
                            }
                        }
                    }
                }

                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .weight(1f),
                    contentAlignment = Alignment.TopCenter
                ) {
                    LazyColumn(
                        modifier = Modifier
                            .fillMaxSize()
                            .widthIn(max = 640.dp)
                            .testTag("innovative_reader_feed_list"),
                        contentPadding = PaddingValues(
                            start = 16.dp,
                            end = 16.dp,
                            top = 12.dp,
                            bottom = 24.dp
                        ),
                        verticalArrangement = Arrangement.spacedBy(14.dp)
                    ) {
                        // Semantic AI Unavailable Notice (Reader & historical Room stats remain fully usable)
                        if (!uiState.engineStatus.isPreparing && !uiState.engineTelemetry.isModelLoaded &&
                            uiState.selectedReaderChannel != ReaderContentChannel.SAVED
                        ) {
                            item(key = "semantic_unavailable_banner") {
                                Surface(
                                    shape = RoundedCornerShape(18.dp),
                                    color = MaterialTheme.colorScheme.surface,
                                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.secondary.copy(alpha = 0.55f)),
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .testTag("reader_semantic_unavailable_banner")
                                ) {
                                    Column(
                                        modifier = Modifier.padding(14.dp),
                                        verticalArrangement = Arrangement.spacedBy(8.dp)
                                    ) {
                                        Text(
                                            text = "التحليل الدلالي متوقف — القارئ والإحصائيات السابقة تعمل بشكل طبيعي",
                                            style = MaterialTheme.typography.titleSmall,
                                            fontWeight = FontWeight.SemiBold,
                                            color = MaterialTheme.colorScheme.onSurface
                                        )
                                        Text(
                                            text = uiState.engineTelemetry.lastFailureReason
                                                ?: "نموذج Multilingual E5 Small INT8 غير مثبّت محليًا بعد. لن يتم عرض أي تصنيف دلالي وهمي حتى يتوفر النموذج.",
                                            style = MaterialTheme.typography.bodySmall,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant
                                        )
                                        Row(
                                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                                            modifier = Modifier.fillMaxWidth()
                                        ) {
                                            OutlinedButton(
                                                onClick = onRetryEngineInit,
                                                shape = RoundedCornerShape(12.dp),
                                                modifier = Modifier
                                                    .weight(1f)
                                                    .height(48.dp)
                                                    .testTag("reader_retry_engine_button")
                                            ) {
                                                Text("إعادة المحاولة", style = MaterialTheme.typography.labelMedium)
                                            }
                                            Button(
                                                onClick = onOpenLocalAiPrivacy,
                                                shape = RoundedCornerShape(12.dp),
                                                modifier = Modifier
                                                    .weight(1f)
                                                    .height(48.dp)
                                                    .testTag("reader_setup_model_button")
                                            ) {
                                                Text("إعداد النموذج", style = MaterialTheme.typography.labelMedium)
                                            }
                                        }
                                    }
                                }
                            }
                        }

                        // Active Wave Compact Digest Strip (warm amber border matching Stitch design)
                        if (activeDigestWave != null && uiState.selectedReaderChannel != ReaderContentChannel.SAVED) {
                            item(key = "wave_digest_${activeDigestWave.id}") {
                                WaveDigestStripCard(
                                    wave = activeDigestWave,
                                    defaultCooldownMinutes = uiState.config.limitedCooldownMinutes,
                                    onRevealAll = { onRevealTopicInReader(activeDigestWave.id) },
                                    onContinueQuietly = { onDismissDigestBanner(activeDigestWave.id) },
                                    onOpenWaves = onOpenWaves
                                )
                            }
                        }

                        // Paused quiet status strip
                        if (!uiState.config.filteringEnabled && uiState.selectedReaderChannel != ReaderContentChannel.SAVED) {
                            item(key = "paused_strip") {
                                Surface(
                                    shape = RoundedCornerShape(16.dp),
                                    color = MaterialTheme.colorScheme.surface,
                                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                                    modifier = Modifier.fillMaxWidth()
                                ) {
                                    Row(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .padding(horizontal = 14.dp, vertical = 10.dp),
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.SpaceBetween
                                    ) {
                                        Text(
                                            text = "الفلترة متوقفة مؤقتًا — تظهر جميع المنشورات",
                                            style = MaterialTheme.typography.bodySmall,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                                            modifier = Modifier.weight(1f)
                                        )
                                        TextButton(
                                            onClick = { onToggleFiltering(true) },
                                            modifier = Modifier.testTag("reader_resume_filtering_button")
                                        ) {
                                            Text("تفعيل", style = MaterialTheme.typography.labelMedium)
                                        }
                                    }
                                }
                            }
                        }

                        if (uiState.selectedReaderChannel == ReaderContentChannel.SAVED) {
                            // Local Bookmarks Channel
                            if (uiState.savedBookmarks.isEmpty()) {
                                item(key = "empty_bookmarks") {
                                    CalmStateCard(
                                        icon = Icons.Outlined.BookmarkBorder,
                                        title = "لا توجد عناصر محفوظة بعد",
                                        description = "اضغط على زر «حفظ» في أي منشور أو فيديو داخل القارئ للاحتفاظ به محليًا على جهازك للرجوع إليه لاحقًا."
                                    )
                                }
                            } else {
                                items(
                                    items = uiState.savedBookmarks,
                                    key = { "bookmark_${it.id}" }
                                ) { bookmark ->
                                    SavedBookmarkCard(
                                        bookmark = bookmark,
                                        onOpenInFacebook = { openUrlInInteractiveBrowser(bookmark.permalinkUrl) },
                                        onRemove = { onRemoveBookmark(bookmark) }
                                    )
                                }
                            }
                        } else if (!webState.isLoggedIn && uiState.extractedReaderItems.isEmpty()) {
                            // Real Facebook Login Required State (Zero fake data!)
                            item(key = "login_prompt_card") {
                                FacebookSignInCard(
                                    onOpenInteractiveLogin = {
                                        webState.navigateTo(WaveWebUrls.FACEBOOK_LOGIN)
                                        showInteractiveBrowser = true
                                    },
                                    onOpenMbasicLogin = {
                                        webState.openMbasicLogin()
                                        showInteractiveBrowser = true
                                    }
                                )
                            }
                        } else if (organizedEntries.isEmpty()) {
                            // Logged in (or channel empty) — waiting for live DOM extraction or channel has no matches yet
                            item(key = "extracting_or_empty_channel") {
                                CalmStateCard(
                                    icon = Icons.Outlined.Waves,
                                    title = if (uiState.extractedReaderItems.isEmpty()) {
                                        "جاري تهيئة خلاصة القارئ المبتكر"
                                    } else {
                                        "لا توجد عناصر في هذا التصنيف بعد"
                                    },
                                    description = if (uiState.extractedReaderItems.isEmpty()) {
                                        "يقوم موجة باستخلاص منشوراتك الحقيقية من فيسبوك وتحليلها محليًا عبر ONNX وPaddleOCR. يمكنك التمرير داخل المتصفح التفاعلي أو التحديث لتحميل المزيد."
                                    } else {
                                        "حمّل منشورات إضافية من صفحتك أو انتقل إلى تصنيف «الكل» لمشاهدة أحدث ما تم استخلاصه."
                                    },
                                    actionLabel = if (uiState.extractedReaderItems.isEmpty()) {
                                        "فتح المتصفح التفاعلي"
                                    } else {
                                        "تحميل المزيد"
                                    },
                                    onAction = {
                                        if (uiState.extractedReaderItems.isEmpty()) {
                                            showInteractiveBrowser = true
                                        } else {
                                            webState.scrollForMorePosts()
                                        }
                                    }
                                )
                            }
                        } else {
                            items(
                                items = organizedEntries,
                                key = { it.key }
                            ) { entry ->
                                when (entry) {
                                    is ReaderFeedEntry.GroupDigest -> {
                                        StitchGroupDigestCard(
                                            digest = entry,
                                            onOpenGroup = { openUrlInInteractiveBrowser(entry.primaryUrl) },
                                            onLikeItem = handleLikeItem,
                                            onCommentItem = handleOpenCommentComposer
                                        )
                                    }
                                    is ReaderFeedEntry.SingleItem -> {
                                        val item = entry.item
                                        val isSaved = item.id in bookmarkedIds
                                        when (item.kind) {
                                            FacebookItemKind.VIDEO -> StitchVideoCard(
                                                item = item,
                                                isBookmarked = isSaved,
                                                onToggleBookmark = { onToggleBookmark(item) },
                                                onLike = { handleLikeItem(item) },
                                                onComment = { handleOpenCommentComposer(item) },
                                                onWatchInFacebook = { openUrlInInteractiveBrowser(item.permalinkUrl) }
                                            )
                                            FacebookItemKind.PAGE -> StitchPageHighlightCard(
                                                item = item,
                                                isBookmarked = isSaved,
                                                onToggleBookmark = { onToggleBookmark(item) },
                                                onLike = { handleLikeItem(item) },
                                                onComment = { handleOpenCommentComposer(item) },
                                                onOpenInFacebook = { openUrlInInteractiveBrowser(item.permalinkUrl) }
                                            )
                                            FacebookItemKind.POST,
                                            FacebookItemKind.GROUP -> StitchPostCard(
                                                item = item,
                                                isBookmarked = isSaved,
                                                onToggleBookmark = { onToggleBookmark(item) },
                                                onLike = { handleLikeItem(item) },
                                                onComment = { handleOpenCommentComposer(item) },
                                                onOpenInFacebook = { openUrlInInteractiveBrowser(item.permalinkUrl) }
                                            )
                                        }
                                    }
                                }
                            }

                            // Calm Load More & Open Browser Footer
                            item(key = "reader_load_more_footer") {
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .navigationBarsPadding()
                                        .padding(top = 4.dp),
                                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                                ) {
                                    Button(
                                        onClick = { webState.scrollForMorePosts() },
                                        shape = RoundedCornerShape(16.dp),
                                        colors = ButtonDefaults.buttonColors(
                                            containerColor = MaterialTheme.colorScheme.primary,
                                            contentColor = MaterialTheme.colorScheme.onPrimary
                                        ),
                                        modifier = Modifier
                                            .weight(1f)
                                            .height(48.dp)
                                            .testTag("reader_load_more_button")
                                    ) {
                                        Icon(
                                            imageVector = Icons.Outlined.Refresh,
                                            contentDescription = null,
                                            modifier = Modifier.size(18.dp)
                                        )
                                        Spacer(modifier = Modifier.width(6.dp))
                                        Text(
                                            text = "تحميل المزيد من فيسبوك",
                                            style = MaterialTheme.typography.labelLarge
                                        )
                                    }
                                    OutlinedButton(
                                        onClick = { showInteractiveBrowser = true },
                                        shape = RoundedCornerShape(16.dp),
                                        modifier = Modifier
                                            .height(48.dp)
                                            .testTag("reader_footer_open_browser_button")
                                    ) {
                                        Icon(
                                            imageVector = Icons.Outlined.Public,
                                            contentDescription = null,
                                            modifier = Modifier.size(18.dp)
                                        )
                                        Spacer(modifier = Modifier.width(6.dp))
                                        Text("المتصفح", style = MaterialTheme.typography.labelLarge)
                                    }
                                }
                            }
                        }

                        item(key = "bottom_nav_inset_spacer") {
                            Spacer(modifier = Modifier.navigationBarsPadding())
                        }
                    }
                }
            }
        }
    }

    if (showLogoutConfirmDialog) {
        AlertDialog(
            onDismissRequest = { showLogoutConfirmDialog = false },
            title = {
                Text(
                    text = "مسح جلسة فيسبوك وتسجيل الخروج",
                    style = MaterialTheme.typography.titleLarge
                )
            },
            text = {
                Text(
                    text = "سيتم مسح ملفات تعريف الارتباط وبيانات جلسة المتصفح المحلية والعودة إلى صفحة تسجيل الدخول.",
                    style = MaterialTheme.typography.bodyMedium
                )
            },
            confirmButton = {
                Button(
                    onClick = {
                        showLogoutConfirmDialog = false
                        onClearReaderSessionItems()
                        webState.clearSession()
                    },
                    modifier = Modifier.testTag("confirm_fb_logout_button")
                ) {
                    Text("تسجيل الخروج")
                }
            },
            dismissButton = {
                TextButton(onClick = { showLogoutConfirmDialog = false }) {
                    Text("إلغاء")
                }
            }
        )
    }

    commentTargetItem?.let { target ->
        ReaderCommentBottomSheet(
            item = target,
            onDismiss = { commentTargetItem = null },
            onSubmitComment = { commentText ->
                commentTargetItem = null
                webState.triggerCommentOnPost(target.id, commentText) { submitted ->
                    if (submitted) {
                        onSetReaderFeedback("تم إرسال تعليقك على المنشور بنجاح")
                    } else {
                        onSetReaderFeedback("تم فتح خانة التعليقات للمنشور لإتمام الإرسال")
                        openUrlInInteractiveBrowser(target.permalinkUrl)
                    }
                }
            },
            onOpenPostComments = {
                commentTargetItem = null
                openUrlInInteractiveBrowser(target.permalinkUrl)
            }
        )
    }
}

@Composable
private fun ReaderFocusTopHeader(
    isFilteringEnabled: Boolean,
    isPauseUnlocked: Boolean,
    pauseLockRemainingMs: Long,
    selectedChannel: ReaderContentChannel,
    savedCount: Int,
    onOpenMarketPulse: () -> Unit,
    onOpenSettings: () -> Unit,
    onSwitchToBrowser: () -> Unit,
    onToggleFiltering: () -> Unit,
    onSelectChannel: (ReaderContentChannel) -> Unit
) {
    Surface(
        color = MaterialTheme.colorScheme.surface,
        tonalElevation = 1.dp,
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .statusBarsPadding()
                .padding(top = 8.dp, bottom = 10.dp)
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 14.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    Surface(
                        shape = CircleShape,
                        color = MaterialTheme.colorScheme.surfaceContainerHigh,
                        modifier = Modifier
                            .size(40.dp)
                            .clip(CircleShape)
                            .clickable(onClick = onOpenSettings)
                            .testTag("reader_settings_button")
                    ) {
                        Box(contentAlignment = Alignment.Center) {
                            Icon(
                                imageVector = Icons.Outlined.Settings,
                                contentDescription = "الإعدادات",
                                tint = MaterialTheme.colorScheme.onSurface,
                                modifier = Modifier.size(19.dp)
                            )
                        }
                    }

                    Surface(
                        shape = CircleShape,
                        color = MaterialTheme.colorScheme.primary.copy(alpha = 0.12f),
                        modifier = Modifier
                            .size(40.dp)
                            .clip(CircleShape)
                            .clickable(onClick = onOpenMarketPulse)
                            .testTag("reader_market_pulse_button")
                    ) {
                        Box(contentAlignment = Alignment.Center) {
                            Icon(
                                imageVector = Icons.AutoMirrored.Outlined.TrendingUp,
                                contentDescription = "نبض السوق والإحصائيات الذكية",
                                tint = MaterialTheme.colorScheme.primary,
                                modifier = Modifier.size(19.dp)
                            )
                        }
                    }

                    Surface(
                        shape = CircleShape,
                        color = MaterialTheme.colorScheme.surfaceContainerHigh,
                        modifier = Modifier
                            .size(40.dp)
                            .clip(CircleShape)
                            .clickable(onClick = onSwitchToBrowser)
                            .testTag("reader_switch_to_browser_button")
                    ) {
                        Box(contentAlignment = Alignment.Center) {
                            Icon(
                                imageVector = Icons.Outlined.Public,
                                contentDescription = "فتح متصفح فيسبوك التفاعلي",
                                tint = MaterialTheme.colorScheme.primary,
                                modifier = Modifier.size(19.dp)
                            )
                        }
                    }
                }

                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(5.dp),
                    modifier = Modifier.weight(1f, fill = false)
                ) {
                    Icon(
                        imageVector = Icons.Outlined.Waves,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.size(20.dp)
                    )
                    Text(
                        text = "موجة",
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.Bold,
                        color = MaterialTheme.colorScheme.onSurface,
                        maxLines = 1
                    )
                }

                // 30-Minute Locked Pause / Resume Pill Button
                val isLocked = isFilteringEnabled && !isPauseUnlocked
                Surface(
                    shape = RoundedCornerShape(50),
                    color = when {
                        isLocked -> MaterialTheme.colorScheme.surfaceContainerHigh
                        isFilteringEnabled -> MaterialTheme.colorScheme.secondary.copy(alpha = 0.12f)
                        else -> MaterialTheme.colorScheme.primary.copy(alpha = 0.14f)
                    },
                    border = BorderStroke(
                        1.dp,
                        when {
                            isLocked -> MaterialTheme.colorScheme.outlineVariant
                            isFilteringEnabled -> MaterialTheme.colorScheme.secondary.copy(alpha = 0.45f)
                            else -> MaterialTheme.colorScheme.primary.copy(alpha = 0.45f)
                        }
                    ),
                    modifier = Modifier
                        .height(40.dp)
                        .clip(RoundedCornerShape(50))
                        .clickable(onClick = onToggleFiltering)
                        .testTag("reader_pause_filtering_button")
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = if (isLocked) 10.dp else 11.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        Icon(
                            imageVector = when {
                                isLocked -> Icons.Outlined.Lock
                                isFilteringEnabled -> Icons.Outlined.Pause
                                else -> Icons.Outlined.PlayArrow
                            },
                            contentDescription = when {
                                isLocked -> "زر الإيقاف مقفل لمدة 30 دقيقة"
                                isFilteringEnabled -> "إيقاف الفلترة مؤقتًا"
                                else -> "استئناف الفلترة"
                            },
                            tint = when {
                                isLocked -> MaterialTheme.colorScheme.onSurfaceVariant
                                isFilteringEnabled -> MaterialTheme.colorScheme.secondary
                                else -> MaterialTheme.colorScheme.primary
                            },
                            modifier = Modifier.size(17.dp)
                        )
                        if (isLocked) {
                            Text(
                                text = PauseLockPolicy.formatRemainingArabic(pauseLockRemainingMs),
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                maxLines = 1
                            )
                        }
                    }
                }
            }

            Spacer(modifier = Modifier.height(10.dp))

            // Horizontal Content-Type Channel Pills matching Stitch design
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState())
                    .padding(horizontal = 14.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                ReaderContentChannel.entries.forEach { channel ->
                    val selected = selectedChannel == channel
                    val label = when (channel) {
                        ReaderContentChannel.ALL -> "الكل"
                        ReaderContentChannel.POSTS -> "البوستات"
                        ReaderContentChannel.VIDEOS -> "الفيديوهات"
                        ReaderContentChannel.GROUPS -> "الجروبات"
                        ReaderContentChannel.PAGES -> "الصفحات"
                        ReaderContentChannel.SAVED -> if (savedCount > 0) "المحفوظات ($savedCount)" else "المحفوظات"
                    }
                    Surface(
                        shape = RoundedCornerShape(50),
                        color = if (selected) {
                            MaterialTheme.colorScheme.primary
                        } else {
                            MaterialTheme.colorScheme.surfaceContainerHigh
                        },
                        border = if (selected) null else BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                        modifier = Modifier
                            .clip(RoundedCornerShape(50))
                            .clickable { onSelectChannel(channel) }
                            .testTag("reader_channel_${channel.name.lowercase()}")
                    ) {
                        Text(
                            text = label,
                            style = MaterialTheme.typography.labelLarge,
                            fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
                            color = if (selected) {
                                MaterialTheme.colorScheme.onPrimary
                            } else {
                                MaterialTheme.colorScheme.onSurfaceVariant
                            },
                            modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp)
                        )
                    }
                }
            }
        }
    }
    HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.55f), thickness = 0.5.dp)
}

@Composable
private fun SlimInteractiveBrowserTopBar(
    currentUrl: String,
    isFilteringEnabled: Boolean,
    isPauseUnlocked: Boolean,
    pauseLockRemainingMs: Long,
    isReadabilityEnabled: Boolean,
    showOverflowMenu: Boolean,
    onBackToReader: () -> Unit,
    onToggleFiltering: () -> Unit,
    onToggleReadability: () -> Unit,
    onOpenOverflow: () -> Unit,
    onDismissOverflow: () -> Unit,
    onHome: () -> Unit,
    onCreatePost: () -> Unit,
    onNotifications: () -> Unit,
    onReload: () -> Unit,
    onMbasicLogin: () -> Unit,
    onToggleAddressBar: () -> Unit,
    onOpenSettings: () -> Unit,
    onLogout: () -> Unit
) {
    val hostDisplay = remember(currentUrl) {
        try {
            android.net.Uri.parse(currentUrl).host ?: "m.facebook.com"
        } catch (_: Throwable) {
            "m.facebook.com"
        }
    }

    Surface(
        color = MaterialTheme.colorScheme.surface,
        tonalElevation = 1.dp,
        modifier = Modifier.fillMaxWidth()
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .statusBarsPadding()
                .padding(horizontal = 8.dp, vertical = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            IconButton(
                onClick = onBackToReader,
                modifier = Modifier.testTag("browser_back_to_reader_button")
            ) {
                Icon(
                    imageVector = Icons.AutoMirrored.Outlined.ArrowForward,
                    contentDescription = "العودة إلى القارئ المبتكر",
                    tint = MaterialTheme.colorScheme.onSurface
                )
            }

            // Compact Stitch URL + Wave Active Status Pill
            Surface(
                shape = RoundedCornerShape(50),
                color = MaterialTheme.colorScheme.surfaceContainerLow,
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                modifier = Modifier
                    .weight(1f)
                    .clickable(onClick = onToggleAddressBar)
            ) {
                Row(
                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 7.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Text(
                        text = hostDisplay,
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f)
                    )
                    Spacer(modifier = Modifier.width(6.dp))
                    Surface(
                        shape = RoundedCornerShape(50),
                        color = if (isFilteringEnabled) {
                            MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.25f)
                        } else {
                            MaterialTheme.colorScheme.surfaceVariant
                        }
                    ) {
                        Text(
                            text = if (isFilteringEnabled) "موجة نشطة" else "متوقفة",
                            style = MaterialTheme.typography.labelSmall,
                            fontWeight = FontWeight.Bold,
                            color = if (isFilteringEnabled) {
                                MaterialTheme.colorScheme.primary
                            } else {
                                MaterialTheme.colorScheme.onSurfaceVariant
                            },
                            modifier = Modifier.padding(horizontal = 8.dp, vertical = 2.dp)
                        )
                    }
                }
            }

            // Readability Mode Toggle Button (وضع القراءة الواضحة)
            IconButton(
                onClick = onToggleReadability,
                modifier = Modifier.testTag("browser_readability_toggle_button")
            ) {
                Surface(
                    shape = CircleShape,
                    color = if (isReadabilityEnabled) {
                        MaterialTheme.colorScheme.primary
                    } else {
                        Color.Transparent
                    },
                    modifier = Modifier.size(34.dp)
                ) {
                    Box(contentAlignment = Alignment.Center) {
                        Icon(
                            imageVector = Icons.Outlined.ChromeReaderMode,
                            contentDescription = if (isReadabilityEnabled) {
                                "إيقاف وضع القراءة الواضحة"
                            } else {
                                "تفعيل وضع القراءة الواضحة"
                            },
                            tint = if (isReadabilityEnabled) {
                                MaterialTheme.colorScheme.onPrimary
                            } else {
                                MaterialTheme.colorScheme.onSurfaceVariant
                            },
                            modifier = Modifier.size(19.dp)
                        )
                    }
                }
            }

            // 30-Minute Locked Pause / Resume Filtering Icon
            val isBrowserPauseLocked = isFilteringEnabled && !isPauseUnlocked
            IconButton(
                onClick = onToggleFiltering,
                modifier = Modifier.testTag("browser_pause_toggle_button")
            ) {
                Icon(
                    imageVector = when {
                        isBrowserPauseLocked -> Icons.Outlined.Lock
                        isFilteringEnabled -> Icons.Outlined.Pause
                        else -> Icons.Outlined.PlayArrow
                    },
                    contentDescription = when {
                        isBrowserPauseLocked -> "زر الإيقاف مقفل (${PauseLockPolicy.formatRemainingArabic(pauseLockRemainingMs)})"
                        isFilteringEnabled -> "إيقاف الفلترة مؤقتًا"
                        else -> "استئناف الفلترة"
                    },
                    tint = if (isBrowserPauseLocked) {
                        MaterialTheme.colorScheme.onSurfaceVariant
                    } else {
                        MaterialTheme.colorScheme.secondary
                    }
                )
            }

            // Overflow Menu for secondary tools (keeps top bar ultra-slim and distraction-free)
            Box {
                IconButton(
                    onClick = onOpenOverflow,
                    modifier = Modifier.testTag("browser_overflow_menu_button")
                ) {
                    Icon(
                        imageVector = Icons.Outlined.MoreVert,
                        contentDescription = "المزيد من الأدوات",
                        tint = MaterialTheme.colorScheme.onSurface
                    )
                }
                DropdownMenu(
                    expanded = showOverflowMenu,
                    onDismissRequest = onDismissOverflow
                ) {
                    DropdownMenuItem(
                        text = { Text("الرئيسية في فيسبوك") },
                        leadingIcon = { Icon(Icons.Outlined.Home, contentDescription = null) },
                        onClick = onHome
                    )
                    DropdownMenuItem(
                        text = { Text("إنشاء منشور") },
                        leadingIcon = { Icon(Icons.Outlined.Create, contentDescription = null) },
                        onClick = onCreatePost
                    )
                    DropdownMenuItem(
                        text = { Text("الإشعارات") },
                        leadingIcon = { Icon(Icons.Outlined.Notifications, contentDescription = null) },
                        onClick = onNotifications
                    )
                    DropdownMenuItem(
                        text = { Text("تحديث الصفحة") },
                        leadingIcon = { Icon(Icons.Outlined.Refresh, contentDescription = null) },
                        onClick = onReload
                    )
                    DropdownMenuItem(
                        text = { Text("دخول سريع (mbasic)") },
                        leadingIcon = { Icon(Icons.Outlined.Login, contentDescription = null) },
                        onClick = onMbasicLogin
                    )
                    DropdownMenuItem(
                        text = { Text("شريط العنوان") },
                        leadingIcon = { Icon(Icons.Outlined.Language, contentDescription = null) },
                        onClick = onToggleAddressBar
                    )
                    DropdownMenuItem(
                        text = { Text("الإعدادات والموجات") },
                        leadingIcon = { Icon(Icons.Outlined.Settings, contentDescription = null) },
                        onClick = onOpenSettings
                    )
                    HorizontalDivider()
                    DropdownMenuItem(
                        text = { Text("تسجيل الخروج ومسح الجلسة") },
                        leadingIcon = { Icon(Icons.AutoMirrored.Outlined.Logout, contentDescription = null) },
                        onClick = onLogout
                    )
                }
            }
        }
    }
    HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.55f), thickness = 0.5.dp)
}

@Composable
private fun WaveDigestStripCard(
    wave: TopicWave,
    defaultCooldownMinutes: Int,
    onRevealAll: () -> Unit,
    onContinueQuietly: () -> Unit,
    onOpenWaves: () -> Unit
) {
    Card(
        shape = RoundedCornerShape(18.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        border = BorderStroke(1.5.dp, MaterialTheme.colorScheme.secondary.copy(alpha = 0.65f)),
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onOpenWaves)
            .testTag("reader_wave_digest_strip")
    ) {
        Column(
            modifier = Modifier.padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Row(
                verticalAlignment = Alignment.Top,
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Icon(
                    imageVector = Icons.Outlined.AutoAwesome,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.secondary,
                    modifier = Modifier
                        .padding(top = 2.dp)
                        .size(20.dp)
                )
                Text(
                    text = "تم ضغط ${wave.collapsedCount} منشورًا متشابهًا عن ${wave.title}",
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.Bold,
                    color = MaterialTheme.colorScheme.onSurface,
                    modifier = Modifier.weight(1f)
                )
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Text(
                    text = "وضع القراءة الهادئة • منشور كل ${wave.effectiveCooldownMinutes(defaultCooldownMinutes)}د",
                    style = MaterialTheme.typography.labelSmall.copy(fontFeatureSettings = "tnum"),
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.weight(1f)
                )

                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    Surface(
                        shape = RoundedCornerShape(50),
                        color = MaterialTheme.colorScheme.surface,
                        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                        modifier = Modifier
                            .clip(RoundedCornerShape(50))
                            .clickable(onClick = onRevealAll)
                            .testTag("reader_digest_reveal_all")
                    ) {
                        Text(
                            text = "عرض الكل",
                            style = MaterialTheme.typography.labelSmall,
                            fontWeight = FontWeight.SemiBold,
                            color = MaterialTheme.colorScheme.onSurface,
                            modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp)
                        )
                    }
                    Surface(
                        shape = RoundedCornerShape(50),
                        color = MaterialTheme.colorScheme.primary,
                        modifier = Modifier
                            .clip(RoundedCornerShape(50))
                            .clickable(onClick = onContinueQuietly)
                            .testTag("reader_digest_continue")
                    ) {
                        Text(
                            text = "استمرار",
                            style = MaterialTheme.typography.labelSmall,
                            fontWeight = FontWeight.Bold,
                            color = MaterialTheme.colorScheme.onPrimary,
                            modifier = Modifier.padding(horizontal = 14.dp, vertical = 6.dp)
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun FacebookSignInCard(
    onOpenInteractiveLogin: () -> Unit,
    onOpenMbasicLogin: () -> Unit
) {
    Card(
        shape = RoundedCornerShape(22.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
        modifier = Modifier
            .fillMaxWidth()
            .testTag("reader_login_prompt_card")
    ) {
        Column(
            modifier = Modifier.padding(20.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Surface(
                    shape = RoundedCornerShape(14.dp),
                    color = MaterialTheme.colorScheme.primary.copy(alpha = 0.12f),
                    modifier = Modifier.size(44.dp)
                ) {
                    Box(contentAlignment = Alignment.Center) {
                        Icon(
                            imageVector = Icons.Outlined.Waves,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.size(24.dp)
                        )
                    }
                }
                Column {
                    Text(
                        text = "ابدأ بقراءة فيسبوك بهدوء",
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.Bold,
                        color = MaterialTheme.colorScheme.onSurface
                    )
                    Text(
                        text = "تحليل دلالي محلي 100% على جهازك دون خوادم خارجية",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }

            Text(
                text = "سجّل الدخول إلى حسابك في فيسبوك داخل المتصفح التفاعلي، وسيقوم «قارئ فيسبوك المبتكر» بتنظيم البوستات والفيديوهات ونقاشات الجروبات الحقيقية تلقائيًا مع تقليل التكرار المزعج.",
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )

            Button(
                onClick = onOpenInteractiveLogin,
                shape = RoundedCornerShape(14.dp),
                colors = ButtonDefaults.buttonColors(
                    containerColor = MaterialTheme.colorScheme.primary,
                    contentColor = MaterialTheme.colorScheme.onPrimary
                ),
                modifier = Modifier
                    .fillMaxWidth()
                    .height(50.dp)
                    .testTag("reader_sign_in_facebook_button")
            ) {
                Icon(Icons.Outlined.Login, contentDescription = null, modifier = Modifier.size(18.dp))
                Spacer(modifier = Modifier.width(8.dp))
                Text("تسجيل الدخول إلى فيسبوك", style = MaterialTheme.typography.titleSmall)
            }

            OutlinedButton(
                onClick = onOpenMbasicLogin,
                shape = RoundedCornerShape(14.dp),
                modifier = Modifier
                    .fillMaxWidth()
                    .height(46.dp)
                    .testTag("reader_sign_in_mbasic_button")
            ) {
                Text("دخول سريع وخفيف (mbasic)", style = MaterialTheme.typography.labelLarge)
            }
        }
    }
}

@Composable
private fun StitchVideoCard(
    item: ExtractedFacebookItem,
    isBookmarked: Boolean,
    onToggleBookmark: () -> Unit,
    onLike: () -> Unit,
    onComment: () -> Unit,
    onWatchInFacebook: () -> Unit
) {
    val context = LocalContext.current
    val cookieHeader = remember(item.imageUrl) {
        try {
            CookieManager.getInstance().getCookie(item.imageUrl ?: WaveWebUrls.FACEBOOK_HOME)
        } catch (_: Throwable) {
            null
        }
    }
    val userAgent = remember {
        WaveWebViewHelpers.deriveCleanMobileUserAgent(
            try { WebSettings.getDefaultUserAgent(context) } catch (_: Throwable) { null }
        )
    }

    Card(
        shape = RoundedCornerShape(22.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.85f)),
        modifier = Modifier
            .fillMaxWidth()
            .testTag("reader_video_card_${item.id}")
    ) {
        Column {
            // Editorial Video / Reel Poster Frame (tap to watch cleanly without autoplay trap)
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .aspectRatio(if (item.isReel) 4f / 4.6f else 16f / 9f)
                    .background(MaterialTheme.colorScheme.surfaceContainerHigh)
                    .clickable(onClick = onWatchInFacebook)
            ) {
                if (!item.imageUrl.isNullOrBlank()) {
                    val req = remember(item.imageUrl, cookieHeader) {
                        ImageRequest.Builder(context)
                            .data(item.imageUrl)
                            .apply {
                                if (!cookieHeader.isNullOrBlank()) addHeader("Cookie", cookieHeader)
                                addHeader("User-Agent", userAgent)
                            }
                            .crossfade(true)
                            .build()
                    }
                    AsyncImage(
                        model = req,
                        contentDescription = "صورة معاينة الفيديو",
                        contentScale = ContentScale.Crop,
                        modifier = Modifier.fillMaxSize()
                    )
                }

                // Bottom editorial scrim for crisp contrast on duration & play badge
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .background(
                            Brush.verticalGradient(
                                colors = listOf(
                                    Color.Black.copy(alpha = 0.14f),
                                    Color.Transparent,
                                    Color.Black.copy(alpha = 0.58f)
                                )
                            )
                        )
                )

                // Centered Frosted Play Button
                Surface(
                    shape = CircleShape,
                    color = Color(0xCC0F1713),
                    border = BorderStroke(1.5.dp, Color.White.copy(alpha = 0.6f)),
                    modifier = Modifier
                        .align(Alignment.Center)
                        .size(56.dp)
                ) {
                    Box(contentAlignment = Alignment.Center) {
                        Icon(
                            imageVector = Icons.Outlined.PlayArrow,
                            contentDescription = "تشغيل الفيديو",
                            tint = Color.White,
                            modifier = Modifier.size(30.dp)
                        )
                    }
                }

                // Top-Start Video / Reel Pill
                Surface(
                    shape = RoundedCornerShape(50),
                    color = MaterialTheme.colorScheme.surface.copy(alpha = 0.94f),
                    modifier = Modifier
                        .align(Alignment.TopStart)
                        .padding(12.dp)
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(5.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Outlined.PlayCircle,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.size(15.dp)
                        )
                        Text(
                            text = "${if (item.isReel) "ريلز" else "فيديو"} • ${item.groupName ?: item.author}",
                            style = MaterialTheme.typography.labelSmall,
                            fontWeight = FontWeight.Bold,
                            color = MaterialTheme.colorScheme.onSurface,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }

                // Bottom-End Tabular Duration Pill
                Surface(
                    shape = RoundedCornerShape(8.dp),
                    color = Color(0xDD141816),
                    modifier = Modifier
                        .align(Alignment.BottomEnd)
                        .padding(12.dp)
                ) {
                    Text(
                        text = item.videoDuration ?: if (item.isReel) "ريلز" else "فيديو",
                        style = MaterialTheme.typography.labelSmall.copy(fontFeatureSettings = "tnum"),
                        color = Color.White,
                        fontWeight = FontWeight.Bold,
                        modifier = Modifier.padding(horizontal = 9.dp, vertical = 4.dp)
                    )
                }
            }

            Column(
                modifier = Modifier.padding(horizontal = 16.dp, vertical = 14.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Text(
                        text = "${item.author} • ${item.timestampLabel}",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f)
                    )
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        ReaderStatusChip(
                            isNewInfo = item.decision?.action == FilterAction.ALLOW_REPRESENTATIVE,
                            semanticHint = item.marketCategoryLabel
                        )
                        IconButton(
                            onClick = onToggleBookmark,
                            modifier = Modifier.size(34.dp)
                        ) {
                            Icon(
                                imageVector = if (isBookmarked) Icons.Filled.Bookmark else Icons.Outlined.BookmarkBorder,
                                contentDescription = if (isBookmarked) "إزالة من المحفوظات" else "حفظ الفيديو",
                                tint = if (isBookmarked) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.size(18.dp)
                            )
                        }
                    }
                }

                val lines = item.text.lineSequence().map { it.trim() }.filter { it.isNotEmpty() }.toList()
                Text(
                    text = lines.firstOrNull() ?: item.text,
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Bold,
                    color = MaterialTheme.colorScheme.onSurface,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.clickable(onClick = onWatchInFacebook)
                )
                if (lines.size > 1) {
                    Text(
                        text = lines.drop(1).joinToString(" "),
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 3,
                        overflow = TextOverflow.Ellipsis
                    )
                }

                ReaderLikeCommentBar(
                    isLiked = item.isLiked,
                    likesLabel = item.likesLabel,
                    commentsLabel = item.commentsLabel,
                    onLike = onLike,
                    onComment = onComment
                )
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun StitchGroupDigestCard(
    digest: ReaderFeedEntry.GroupDigest,
    onOpenGroup: () -> Unit,
    onLikeItem: (ExtractedFacebookItem) -> Unit,
    onCommentItem: (ExtractedFacebookItem) -> Unit
) {
    var expandedDiscussions by rememberSaveable(digest.key) { mutableStateOf(false) }

    Card(
        shape = RoundedCornerShape(22.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.28f)),
        modifier = Modifier
            .fillMaxWidth()
            .testTag("reader_group_digest_card")
    ) {
        Column(modifier = Modifier.fillMaxWidth()) {
            // Refined Emerald Header Band identifying the Group clearly
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(MaterialTheme.colorScheme.primary.copy(alpha = 0.08f))
                    .clickable(onClick = onOpenGroup)
                    .padding(horizontal = 16.dp, vertical = 14.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                    modifier = Modifier.weight(1f)
                ) {
                    Surface(
                        shape = RoundedCornerShape(12.dp),
                        color = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.size(42.dp)
                    ) {
                        Box(contentAlignment = Alignment.Center) {
                            Icon(
                                imageVector = Icons.Outlined.Groups,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.onPrimary,
                                modifier = Modifier.size(22.dp)
                            )
                        }
                    }
                    Column {
                        Text(
                            text = digest.groupName,
                            style = MaterialTheme.typography.titleSmall,
                            fontWeight = FontWeight.Bold,
                            color = MaterialTheme.colorScheme.onSurface,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        Text(
                            text = "مجموعة • ${digest.activeItems.size} نقاشات نشطة • ${digest.latestTimestamp}",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }

                Surface(
                    shape = RoundedCornerShape(50),
                    color = MaterialTheme.colorScheme.surface,
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.3f))
                ) {
                    Text(
                        text = "ملخص جروب",
                        style = MaterialTheme.typography.labelSmall,
                        fontWeight = FontWeight.SemiBold,
                        color = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp)
                    )
                }
            }

            Column(
                modifier = Modifier.padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Text(
                    text = if (digest.excludedDuplicateCount > 0) {
                        "أبرز موضوعات النقاش بعد استبعاد ${digest.excludedDuplicateCount} منشورات مكررة:"
                    } else {
                        "أبرز موضوعات النقاش النشطة في هذه المجموعة:"
                    },
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurface
                )

                if (digest.topicHighlights.isNotEmpty()) {
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        digest.topicHighlights.forEach { snippet ->
                            Surface(
                                shape = RoundedCornerShape(10.dp),
                                color = MaterialTheme.colorScheme.surfaceContainerLow,
                                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.65f))
                            ) {
                                Text(
                                    text = snippet,
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurface,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp)
                                )
                            }
                        }
                    }
                }

                // Expandable inline preview of discussions with Like & Comment actions
                AnimatedVisibility(visible = expandedDiscussions) {
                    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.45f))
                        digest.activeItems.take(4).forEach { discussion ->
                            Surface(
                                shape = RoundedCornerShape(14.dp),
                                color = MaterialTheme.colorScheme.surfaceContainerLow,
                                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f))
                            ) {
                                Column(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(12.dp),
                                    verticalArrangement = Arrangement.spacedBy(8.dp)
                                ) {
                                    Row(
                                        modifier = Modifier.fillMaxWidth(),
                                        horizontalArrangement = Arrangement.SpaceBetween,
                                        verticalAlignment = Alignment.CenterVertically
                                    ) {
                                        Text(
                                            text = discussion.author,
                                            style = MaterialTheme.typography.labelLarge,
                                            color = MaterialTheme.colorScheme.onSurface,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis,
                                            modifier = Modifier.weight(1f)
                                        )
                                        Text(
                                            text = discussion.timestampLabel,
                                            style = MaterialTheme.typography.labelSmall,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant
                                        )
                                    }
                                    Text(
                                        text = discussion.text,
                                        style = MaterialTheme.typography.bodyMedium,
                                        color = MaterialTheme.colorScheme.onSurface,
                                        maxLines = 4,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                    ReaderLikeCommentBar(
                                        isLiked = discussion.isLiked,
                                        likesLabel = discussion.likesLabel,
                                        commentsLabel = discussion.commentsLabel,
                                        onLike = { onLikeItem(discussion) },
                                        onComment = { onCommentItem(discussion) }
                                    )
                                }
                            }
                        }
                    }
                }

                HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.45f))

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    TextButton(
                        onClick = { expandedDiscussions = !expandedDiscussions },
                        contentPadding = PaddingValues(horizontal = 6.dp, vertical = 4.dp),
                        modifier = Modifier.testTag("group_digest_expand_${digest.key}")
                    ) {
                        Icon(
                            imageVector = if (expandedDiscussions) Icons.Outlined.ExpandLess else Icons.Outlined.ExpandMore,
                            contentDescription = null,
                            modifier = Modifier.size(18.dp)
                        )
                        Spacer(modifier = Modifier.width(4.dp))
                        Text(
                            text = if (expandedDiscussions) "إخفاء النقاشات" else "عرض النقاشات هنا (${digest.activeItems.size})",
                            style = MaterialTheme.typography.labelMedium,
                            fontWeight = FontWeight.SemiBold
                        )
                    }

                    TextButton(
                        onClick = onOpenGroup,
                        contentPadding = PaddingValues(horizontal = 6.dp, vertical = 4.dp)
                    ) {
                        Text(
                            text = "فتح المجموعة",
                            style = MaterialTheme.typography.labelMedium,
                            fontWeight = FontWeight.Bold,
                            color = MaterialTheme.colorScheme.primary
                        )
                        Icon(
                            imageVector = Icons.AutoMirrored.Outlined.KeyboardArrowLeft,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.size(18.dp)
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun StitchPostCard(
    item: ExtractedFacebookItem,
    isBookmarked: Boolean,
    onToggleBookmark: () -> Unit,
    onLike: () -> Unit,
    onComment: () -> Unit,
    onOpenInFacebook: () -> Unit
) {
    val context = LocalContext.current
    val cookieHeader = remember(item.imageUrl) {
        try {
            CookieManager.getInstance().getCookie(item.imageUrl ?: WaveWebUrls.FACEBOOK_HOME)
        } catch (_: Throwable) {
            null
        }
    }
    val userAgent = remember {
        WaveWebViewHelpers.deriveCleanMobileUserAgent(
            try { WebSettings.getDefaultUserAgent(context) } catch (_: Throwable) { null }
        )
    }

    Card(
        shape = RoundedCornerShape(22.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.85f)),
        modifier = Modifier
            .fillMaxWidth()
            .testTag("reader_post_card_${item.id}")
    ) {
        Column(
            modifier = Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                    modifier = Modifier
                        .weight(1f)
                        .clickable(onClick = onOpenInFacebook)
                ) {
                    Box(
                        modifier = Modifier
                            .size(42.dp)
                            .clip(CircleShape)
                            .background(MaterialTheme.colorScheme.primary.copy(alpha = 0.14f)),
                        contentAlignment = Alignment.Center
                    ) {
                        Text(
                            text = item.author.firstOrNull()?.toString() ?: "م",
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.Bold,
                            color = MaterialTheme.colorScheme.primary
                        )
                    }
                    Column {
                        Text(
                            text = item.author,
                            style = MaterialTheme.typography.titleSmall,
                            fontWeight = FontWeight.Bold,
                            color = MaterialTheme.colorScheme.onSurface,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        Text(
                            text = "${if (item.groupName != null) item.groupName else "بوست"} • ${item.timestampLabel}",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    ReaderStatusChip(
                        isNewInfo = item.decision?.action == FilterAction.ALLOW_REPRESENTATIVE,
                        semanticHint = item.marketIntentLabel ?: item.marketCategoryLabel
                    )
                    IconButton(
                        onClick = onToggleBookmark,
                        modifier = Modifier.size(34.dp)
                    ) {
                        Icon(
                            imageVector = if (isBookmarked) Icons.Filled.Bookmark else Icons.Outlined.BookmarkBorder,
                            contentDescription = if (isBookmarked) "إزالة من المحفوظات" else "حفظ المنشور",
                            tint = if (isBookmarked) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.size(18.dp)
                        )
                    }
                }
            }

            Text(
                text = item.text,
                style = MaterialTheme.typography.bodyLarge.copy(lineHeight = 27.sp),
                color = MaterialTheme.colorScheme.onSurface
            )

            if (item.ocrText.isNotBlank()) {
                Surface(
                    shape = RoundedCornerShape(10.dp),
                    color = MaterialTheme.colorScheme.surfaceContainerLow
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Outlined.DocumentScanner,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.size(14.dp)
                        )
                        Text(
                            text = "نص الصورة (PaddleOCR محلي): ${item.ocrText.take(90)}",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }
            }

            if (!item.imageUrl.isNullOrBlank()) {
                val req = remember(item.imageUrl, cookieHeader) {
                    ImageRequest.Builder(context)
                        .data(item.imageUrl)
                        .apply {
                            if (!cookieHeader.isNullOrBlank()) addHeader("Cookie", cookieHeader)
                            addHeader("User-Agent", userAgent)
                        }
                        .crossfade(true)
                        .build()
                }
                AsyncImage(
                    model = req,
                    contentDescription = "صورة المنشور",
                    contentScale = ContentScale.Crop,
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(225.dp)
                        .clip(RoundedCornerShape(16.dp))
                        .background(MaterialTheme.colorScheme.surfaceContainerHigh)
                        .clickable(onClick = onOpenInFacebook)
                )
            }

            ReaderLikeCommentBar(
                isLiked = item.isLiked,
                likesLabel = item.likesLabel,
                commentsLabel = item.commentsLabel,
                onLike = onLike,
                onComment = onComment
            )
        }
    }
}

@Composable
private fun StitchPageHighlightCard(
    item: ExtractedFacebookItem,
    isBookmarked: Boolean,
    onToggleBookmark: () -> Unit,
    onLike: () -> Unit,
    onComment: () -> Unit,
    onOpenInFacebook: () -> Unit
) {
    Card(
        shape = RoundedCornerShape(22.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.85f)),
        modifier = Modifier
            .fillMaxWidth()
            .testTag("reader_page_card_${item.id}")
    ) {
        Column(
            modifier = Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(11.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                    modifier = Modifier
                        .weight(1f)
                        .clickable(onClick = onOpenInFacebook)
                ) {
                    Surface(
                        shape = RoundedCornerShape(12.dp),
                        color = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.size(40.dp)
                    ) {
                        Box(contentAlignment = Alignment.Center) {
                            Icon(
                                imageVector = Icons.Outlined.Article,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.onPrimary,
                                modifier = Modifier.size(20.dp)
                            )
                        }
                    }
                    Column {
                        Text(
                            text = item.author,
                            style = MaterialTheme.typography.titleSmall,
                            fontWeight = FontWeight.Bold,
                            color = MaterialTheme.colorScheme.onSurface,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        Text(
                            text = "صفحة • ${item.timestampLabel}",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    Surface(
                        shape = RoundedCornerShape(50),
                        color = MaterialTheme.colorScheme.primary.copy(alpha = 0.12f)
                    ) {
                        Text(
                            text = item.marketCategoryLabel ?: "صفحة",
                            style = MaterialTheme.typography.labelSmall,
                            fontWeight = FontWeight.SemiBold,
                            color = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp)
                        )
                    }
                    IconButton(
                        onClick = onToggleBookmark,
                        modifier = Modifier.size(34.dp)
                    ) {
                        Icon(
                            imageVector = if (isBookmarked) Icons.Filled.Bookmark else Icons.Outlined.BookmarkBorder,
                            contentDescription = if (isBookmarked) "إزالة من المحفوظات" else "حفظ المنشور",
                            tint = if (isBookmarked) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.size(18.dp)
                        )
                    }
                }
            }

            Text(
                text = item.text,
                style = MaterialTheme.typography.bodyLarge.copy(lineHeight = 26.sp),
                color = MaterialTheme.colorScheme.onSurface
            )

            ReaderLikeCommentBar(
                isLiked = item.isLiked,
                likesLabel = item.likesLabel,
                commentsLabel = item.commentsLabel,
                onLike = onLike,
                onComment = onComment
            )
        }
    }
}

@Composable
private fun SavedBookmarkCard(
    bookmark: SavedReaderBookmark,
    onOpenInFacebook: () -> Unit,
    onRemove: () -> Unit
) {
    Card(
        shape = RoundedCornerShape(20.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(
            modifier = Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = bookmark.author,
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.Bold,
                        color = MaterialTheme.colorScheme.onSurface
                    )
                    Text(
                        text = buildString {
                            append(
                                when (bookmark.kind) {
                                    FacebookItemKind.VIDEO -> "فيديو محفوظ"
                                    FacebookItemKind.GROUP -> bookmark.groupName ?: "نقاش جروب"
                                    FacebookItemKind.PAGE -> "صفحة محفوظة"
                                    FacebookItemKind.POST -> "منشور محفوظ"
                                }
                            )
                            if (bookmark.timestampLabel.isNotBlank()) {
                                append(" • ")
                                append(bookmark.timestampLabel)
                            }
                        },
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                IconButton(onClick = onRemove) {
                    Icon(
                        imageVector = Icons.Filled.Bookmark,
                        contentDescription = "إزالة من المحفوظات",
                        tint = MaterialTheme.colorScheme.primary
                    )
                }
            }

            Text(
                text = bookmark.text,
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurface,
                maxLines = 5,
                overflow = TextOverflow.Ellipsis
            )

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.End
            ) {
                TextButton(onClick = onOpenInFacebook) {
                    Text("فتح في فيسبوك", style = MaterialTheme.typography.labelLarge)
                    Spacer(modifier = Modifier.width(4.dp))
                    Icon(
                        imageVector = Icons.AutoMirrored.Outlined.OpenInNew,
                        contentDescription = null,
                        modifier = Modifier.size(16.dp)
                    )
                }
            }
        }
    }
}

@Composable
private fun ReaderStatusChip(
    isNewInfo: Boolean,
    semanticHint: String? = null
) {
    val label = when {
        isNewInfo -> "معلومات جديدة"
        !semanticHint.isNullOrBlank() && semanticHint != "نقاش أو توقع" && semanticHint != "موضوعات عامة" -> semanticHint
        else -> "تصفح طبيعي"
    }
    Surface(
        shape = RoundedCornerShape(50),
        color = if (isNewInfo || !semanticHint.isNullOrBlank()) {
            MaterialTheme.colorScheme.primary.copy(alpha = 0.12f)
        } else {
            MaterialTheme.colorScheme.surfaceContainerHigh
        }
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.labelSmall,
            fontWeight = FontWeight.SemiBold,
            color = if (isNewInfo || !semanticHint.isNullOrBlank()) {
                MaterialTheme.colorScheme.primary
            } else {
                MaterialTheme.colorScheme.onSurfaceVariant
            },
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp)
        )
    }
}

/**
 * Clean, distraction-free Like & Comment ONLY interaction bar inside the Innovative Reader.
 * Removes Share buttons and noisy reaction trays completely.
 */
@Composable
private fun ReaderLikeCommentBar(
    isLiked: Boolean,
    likesLabel: String,
    commentsLabel: String,
    onLike: () -> Unit,
    onComment: () -> Unit
) {
    HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.45f))
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        Surface(
            shape = RoundedCornerShape(12.dp),
            color = if (isLiked) {
                MaterialTheme.colorScheme.primary.copy(alpha = 0.14f)
            } else {
                MaterialTheme.colorScheme.surfaceContainerLow
            },
            border = BorderStroke(
                1.dp,
                if (isLiked) MaterialTheme.colorScheme.primary.copy(alpha = 0.45f)
                else MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f)
            ),
            modifier = Modifier
                .weight(1f)
                .height(44.dp)
                .clip(RoundedCornerShape(12.dp))
                .clickable(onClick = onLike)
                .testTag("reader_like_button")
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.Center,
                modifier = Modifier.fillMaxSize()
            ) {
                Icon(
                    imageVector = if (isLiked) Icons.Filled.ThumbUp else Icons.Outlined.ThumbUp,
                    contentDescription = if (isLiked) "تم الإعجاب" else "إعجاب",
                    tint = if (isLiked) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.size(18.dp)
                )
                Spacer(modifier = Modifier.width(6.dp))
                Text(
                    text = buildString {
                        append(if (isLiked) "أعجبني" else "إعجاب")
                        if (likesLabel.isNotBlank()) {
                            append(" (")
                            append(likesLabel)
                            append(")")
                        }
                    },
                    style = MaterialTheme.typography.labelLarge,
                    color = if (isLiked) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface
                )
            }
        }

        Surface(
            shape = RoundedCornerShape(12.dp),
            color = MaterialTheme.colorScheme.surfaceContainerLow,
            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f)),
            modifier = Modifier
                .weight(1f)
                .height(44.dp)
                .clip(RoundedCornerShape(12.dp))
                .clickable(onClick = onComment)
                .testTag("reader_comment_button")
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.Center,
                modifier = Modifier.fillMaxSize()
            ) {
                Icon(
                    imageVector = Icons.Outlined.ChatBubbleOutline,
                    contentDescription = "تعليق",
                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.size(18.dp)
                )
                Spacer(modifier = Modifier.width(6.dp))
                Text(
                    text = buildString {
                        append("تعليق")
                        if (commentsLabel.isNotBlank()) {
                            append(" (")
                            append(commentsLabel)
                            append(")")
                        }
                    },
                    style = MaterialTheme.typography.labelLarge,
                    color = MaterialTheme.colorScheme.onSurface
                )
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun ReaderCommentBottomSheet(
    item: ExtractedFacebookItem,
    onDismiss: () -> Unit,
    onSubmitComment: (String) -> Unit,
    onOpenPostComments: () -> Unit
) {
    var commentText by rememberSaveable(item.id) { mutableStateOf("") }

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        containerColor = MaterialTheme.colorScheme.surface
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .navigationBarsPadding()
                .padding(horizontal = 20.dp, vertical = 12.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Text(
                text = "إضافة تعليق على منشور ${item.author}",
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.Bold
            )
            Surface(
                shape = RoundedCornerShape(12.dp),
                color = MaterialTheme.colorScheme.surfaceContainerLow,
                modifier = Modifier.fillMaxWidth()
            ) {
                Text(
                    text = item.text,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 3,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.padding(12.dp)
                )
            }
            OutlinedTextField(
                value = commentText,
                onValueChange = { commentText = it },
                placeholder = { Text("اكتب تعليقك هنا...") },
                minLines = 2,
                maxLines = 5,
                shape = RoundedCornerShape(14.dp),
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("reader_comment_input")
            )
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Button(
                    onClick = { onSubmitComment(commentText.trim()) },
                    enabled = commentText.trim().isNotEmpty(),
                    shape = RoundedCornerShape(14.dp),
                    modifier = Modifier
                        .weight(1f)
                        .height(48.dp)
                        .testTag("reader_comment_submit_button")
                ) {
                    Icon(
                        imageVector = Icons.AutoMirrored.Outlined.Send,
                        contentDescription = null,
                        modifier = Modifier.size(18.dp)
                    )
                    Spacer(modifier = Modifier.width(6.dp))
                    Text("إرسال التعليق")
                }
                OutlinedButton(
                    onClick = onOpenPostComments,
                    shape = RoundedCornerShape(14.dp),
                    modifier = Modifier.height(48.dp)
                ) {
                    Text("فتح التعليقات")
                }
            }
            Spacer(modifier = Modifier.height(8.dp))
        }
    }
}
