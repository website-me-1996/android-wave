package com.example.domain.model

/**
 * Operating modes supported by WAVE.
 */
enum class OperatingMode {
    FILTERED_BROWSING,
    NATIVE_ASSISTANT
}

/**
 * UI theme preference.
 */
enum class ThemePreference {
    SYSTEM,
    LIGHT,
    DARK
}

/**
 * User-selectable intensity presets.
 */
enum class FilteringPreset {
    LIGHT,
    BALANCED,
    ADVANCED
}

/**
 * Filtering lifecycle phases for each independent topic wave.
 */
enum class FilteringPhase {
    NORMAL,
    REDUCED,
    LIMITED,
    RECOVERY
}

/**
 * Broad content pattern categories recognized by the local engine.
 */
enum class ContentPatternCategory {
    TOPIC,
    ACHIEVEMENT,
    MEME,
    INCIDENT,
    NEWS,
    TUTORIAL,
    GENERAL
}

/**
 * Fine-grained semantic classification of an incoming post relative to existing waves.
 */
enum class RepetitionClassification {
    EXACT_DUPLICATE,
    SEMANTIC_REPETITION,
    REPEATED_TOPIC,
    REPEATED_CATEGORY,
    NEW_INFORMATION_IN_TOPIC,
    DISTINCT_TOPIC,
    LOW_CONFIDENCE
}

/**
 * Per-topic user override state.
 */
enum class TopicOverride {
    NONE,
    TEMPORARILY_ALLOWED,
    EXCLUDED
}

/**
 * Action decided by the filtering policy for a specific post.
 */
enum class FilterAction {
    ALLOW,
    ALLOW_REPRESENTATIVE,
    COLLAPSE,
    BYPASS_PAUSED,
    BYPASS_OVERRIDDEN,
    ALLOW_ON_ERROR
}

/**
 * Source from which a feed item was acquired.
 */
enum class FeedSourceType {
    LOCAL_DEMO,
    FILTERED_WEB_BROWSER,
    NATIVE_ASSISTANT_SESSION
}

/**
 * Normalized feed post candidate entering the local analysis pipeline.
 * Raw post content is held transiently in memory only and never persisted to disk.
 */
data class FeedPost(
    val id: String,
    val author: String,
    val sourceLabel: String,
    val timestampLabel: String,
    val text: String,
    val ocrText: String = "",
    val imagePerceptualHash: Long? = null,
    val sourceType: FeedSourceType = FeedSourceType.LOCAL_DEMO,
    val isSimulatedDemo: Boolean = false
)

/**
 * Milestone recorded in a topic wave's phase timeline.
 */
data class WaveTimelinePoint(
    val phase: FilteringPhase,
    val timestampMs: Long,
    val description: String
)

/**
 * Independent state tracked for each discovered topic wave.
 */
data class TopicWave(
    val id: String,
    val title: String,
    val category: ContentPatternCategory,
    val phase: FilteringPhase,
    val detectionReason: String,
    val similarPostCount: Int,
    val collapsedCount: Int,
    val firstDetectedAtMs: Long,
    val phaseEnteredAtMs: Long,
    val lastSeenAtMs: Long,
    val lastAllowedAtMs: Long,
    val overrideState: TopicOverride = TopicOverride.NONE,
    val temporaryAllowUntilMs: Long = 0L,
    val customCooldownMinutes: Int? = null,
    val timeline: List<WaveTimelinePoint> = emptyList(),
    val isEnded: Boolean = false
) {
    fun effectiveCooldownMinutes(defaultCooldownMinutes: Int): Int =
        customCooldownMinutes ?: defaultCooldownMinutes
}

/**
 * Output decision from the local filtering engine for one post.
 */
data class PostFilterDecision(
    val postId: String,
    val topicId: String?,
    val topicTitle: String?,
    val action: FilterAction,
    val classification: RepetitionClassification,
    val similarityScore: Float,
    val noveltyScore: Float,
    val phase: FilteringPhase,
    val reason: String
)

/**
 * User-configurable filtering policy parameters persisted locally in DataStore.
 */
data class FilteringConfig(
    val filteringEnabled: Boolean = true,
    val preset: FilteringPreset = FilteringPreset.BALANCED,
    val triggerCountInWindow: Int = 4,
    val rollingWindowSize: Int = 10,
    val reducedDurationMinutes: Int = 10,
    val limitedCooldownMinutes: Int = 30,
    val similarityThreshold: Float = 0.72f,
    val filterTextAndImages: Boolean = true,
    val filterContentPatterns: Boolean = true,
    val floatingHintsEnabled: Boolean = true,
    val lowPowerMode: Boolean = false,
    val preferredMode: OperatingMode = OperatingMode.FILTERED_BROWSING,
    val themePreference: ThemePreference = ThemePreference.SYSTEM,
    val onboardingCompleted: Boolean = false,
    val excludedTopicIds: Set<String> = emptySet()
) {
    companion object {
        fun forPreset(preset: FilteringPreset, current: FilteringConfig = FilteringConfig()): FilteringConfig {
            return when (preset) {
                FilteringPreset.LIGHT -> current.copy(
                    preset = preset,
                    triggerCountInWindow = 5,
                    rollingWindowSize = 10,
                    reducedDurationMinutes = 15,
                    limitedCooldownMinutes = 15,
                    similarityThreshold = 0.78f
                )
                FilteringPreset.BALANCED -> current.copy(
                    preset = preset,
                    triggerCountInWindow = 4,
                    rollingWindowSize = 10,
                    reducedDurationMinutes = 10,
                    limitedCooldownMinutes = 30,
                    similarityThreshold = 0.72f
                )
                FilteringPreset.ADVANCED -> current.copy(
                    preset = preset,
                    triggerCountInWindow = 3,
                    rollingWindowSize = 10,
                    reducedDurationMinutes = 8,
                    limitedCooldownMinutes = 60,
                    similarityThreshold = 0.68f
                )
            }
        }
    }
}

/**
 * Honest status of the on-device AI engine and model assets.
 */
data class LocalEngineStatus(
    val isPreparing: Boolean = false,
    val onnxLiteBundledAvailable: Boolean = false,
    val onnxE5Available: Boolean = false,
    val onnxPaddleOcrAvailable: Boolean = false,
    val onnxRuntimeReady: Boolean = false,
    val activeAnalyzerLabel: String = "التحليل المحلي الذكي (ONNX Runtime)",
    val modelDirectoryPath: String = "",
    val lastAnalysisError: String? = null,
    val performanceConstrained: Boolean = false,
    val isDownloadingFullE5: Boolean = false,
    val downloadProgressPercent: Int = 0,
    val downloadProgressDetail: String? = null,
    val ocrImagesScanned: Int = 0,
    val ocrTextsExtracted: Int = 0,
    val lastOcrLatencyMs: Long = 0L,
    val ocrSelfTestMessage: String? = null
)

/**
 * Channel filters for the Innovative Facebook Reader.
 */
enum class ReaderContentChannel {
    ALL,
    POSTS,
    VIDEOS,
    GROUPS,
    PAGES,
    SAVED
}

/**
 * Classified real Facebook content type extracted from the user's authenticated session.
 */
enum class FacebookItemKind {
    POST,
    VIDEO,
    GROUP,
    PAGE
}

/**
 * Real Facebook feed item extracted live from the user's authenticated WaveWebView session,
 * enriched locally with PaddleOCR text + perceptual hash + WaveFilteringEngine decision.
 */
data class ExtractedFacebookItem(
    val id: String,
    val author: String,
    val groupName: String? = null,
    val timestampLabel: String,
    val text: String,
    val ocrText: String = "",
    val permalinkUrl: String,
    val imageUrl: String? = null,
    val videoDuration: String? = null,
    val isReel: Boolean = false,
    val videoStreamUrl: String? = null,
    val likesLabel: String = "",
    val commentsLabel: String = "",
    val isLiked: Boolean = false,
    val marketIntentLabel: String? = null,
    val marketCategoryLabel: String? = null,
    val kind: FacebookItemKind = FacebookItemKind.POST,
    val decision: PostFilterDecision? = null,
    val extractedAtMs: Long = System.currentTimeMillis()
)

/**
 * Local bookmark saved explicitly by the user inside the Innovative Facebook Reader.
 */
data class SavedReaderBookmark(
    val id: String,
    val author: String,
    val groupName: String? = null,
    val text: String,
    val permalinkUrl: String,
    val imageUrl: String? = null,
    val videoDuration: String? = null,
    val kind: FacebookItemKind = FacebookItemKind.POST,
    val timestampLabel: String = ""
)

/**
 * Lifecycle state of Mode B (Native App Assistant) screen-analysis session.
 */
enum class AssistantSessionState {
    IDLE,
    RUNNING,
    ENDED,
    PERMISSION_DENIED
}

/**
 * State rendered inside the floating overlay indicator (and its in-app preview).
 */
data class FloatingAssistantState(
    val sessionState: AssistantSessionState = AssistantSessionState.IDLE,
    val overlayPermissionGranted: Boolean = false,
    val isAlertExpanded: Boolean = false,
    val detectedTopicId: String? = null,
    val detectedTopicTitle: String? = null,
    val detectedSimilarCount: Int = 0,
    val isPausedTemporarily: Boolean = false,
    val framesAnalyzedInSession: Int = 0,
    val privacyScreenSkipped: Boolean = false
)
