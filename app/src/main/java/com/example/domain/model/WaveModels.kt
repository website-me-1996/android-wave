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
 * Per-post personal feed priority bucket computed strictly on-device.
 */
enum class FeedPriorityBucket {
    BLOCKED_TOPIC,
    BOOSTED_INTEREST,
    FOLDED_WAVE,
    NORMAL
}

/**
 * Built-in bilingual topic definition used by the hybrid semantic + keyword classifier.
 */
data class CatalogTopic(
    val id: String,
    val arabicLabel: String,
    val englishLabel: String,
    val prototypeText: String,
    val keywords: Set<String>
)

/**
 * Rich built-in Arabic/English topic catalog for per-post personal feed control.
 */
object WaveTopicCatalog {
    val all: List<CatalogTopic> = listOf(
        CatalogTopic(
            id = "POLITICS",
            arabicLabel = "سياسة",
            englishLabel = "Politics",
            prototypeText = "سياسة انتخابات برلمان حكومة رئيس وزير حزب معارضة حرب عقوبات دبلوماسية politics elections government parliament president minister war sanctions party",
            keywords = setOf(
                "سياسة", "سياسي", "سياسية", "سياسيه", "انتخابات", "برلمان", "حكومة", "حكومه",
                "رئيس", "وزير", "وزراء", "حزب", "أحزاب", "مظاهرات", "احتجاجات", "حرب", "عقوبات",
                "مجلس الشعب", "مجلس النواب", "قرارات سياسية", "معارضة", "معارضه", "نظام", "دبلوماسية",
                "دبلوماسيه", "سفارة", "تصويت", "استفتاء", "ائتلاف", "جيوسياسي",
                "politics", "political", "elections", "election", "government", "parliament",
                "president", "minister", "war", "sanctions", "party", "senate", "diplomacy", "protest"
            )
        ),
        CatalogTopic(
            id = "ACCIDENTS_CRIME",
            arabicLabel = "حوادث وجرائم",
            englishLabel = "Accidents & Crime",
            prototypeText = "حادث تصادم حريق جريمة قتل سرقة قبض شرطة إسعاف انفجار انهيار ضحايا إصابات نيابة محاكمة accident crash fire murder theft arrest police ambulance crime",
            keywords = setOf(
                "حادث", "حادثة", "حوادث", "تصادم", "حريق", "جريمة", "جريمه", "جرائم", "قتل",
                "مقتل", "سرقة", "سرقه", "قبض", "القبض", "شرطة", "شرطه", "إسعاف", "اسعاف",
                "انفجار", "انهيار", "ضحايا", "إصابات", "اصابات", "مصاب", "مصابين", "نيابة",
                "نيابه", "محاكمة", "محاكمه", "بلطجة", "بلطجه", "خطف", "اختطاف", "سجن", "متهم",
                "accident", "crash", "fire", "murder", "theft", "robbery", "arrest", "police",
                "ambulance", "crime", "explosion", "victims", "injured", "kidnap"
            )
        ),
        CatalogTopic(
            id = "SPORTS",
            arabicLabel = "رياضة",
            englishLabel = "Sports",
            prototypeText = "كرة القدم مباراة ماتش هدف جول دوري بطولة مدرب حكم الاهلي الزمالك صلاح ليفربول ريال مدريد برشلونة منتخب كاس رياضة football match goal league coach player sports",
            keywords = setOf(
                "الاهلي", "الزمالك", "صلاح", "ليفربول", "ريال مدريد", "برشلونة", "برشلونه",
                "مباراة", "مباراه", "ماتش", "هدف", "جول", "دوري", "بطولة", "بطوله", "مدرب",
                "حكم", "كرة القدم", "كره القدم", "رياضة", "رياضه", "منتخب", "كأس", "كاس",
                "ملعب", "شوط", "لاعب", "لاعبين", "نادي", "موسم", "تشكيل", "صفقة", "انتقالات",
                "football", "soccer", "match", "goal", "league", "coach", "player", "sports",
                "championship", "tournament", "stadium", "liverpool", "barcelona", "madrid"
            )
        ),
        CatalogTopic(
            id = "TECH_CODING",
            arabicLabel = "تقنية وبرمجة",
            englishLabel = "Tech & Coding",
            prototypeText = "برمجة تقنية مبرمج مطور كود ذكاء اصطناعي تطبيقات أندرويد خوارزمية سيرفر لابتوب تكنولوجيا هندسة برمجيات programming software developer ai kotlin python android react flutter coding",
            keywords = setOf(
                "برمجة", "برمجه", "تقنية", "تقنيه", "مبرمج", "مبرمجين", "مطور", "مطورين",
                "كود", "أكواد", "ذكاء اصطناعي", "تطبيقات", "أندرويد", "اندرويد", "خوارزمية",
                "خوارزميه", "سيرفر", "لابتوب", "تكنولوجيا", "هندسة برمجيات", "قواعد بيانات",
                "تحديث", "مكتبة", "أوبن سورس", "واجهة برمجية", "أمن سيبراني",
                "programming", "software", "developer", "developers", "ai", "kotlin", "python",
                "android", "react", "flutter", "angular", "coding", "code", "tech", "technology",
                "algorithm", "server", "api", "github", "docker", "cybersecurity"
            )
        ),
        CatalogTopic(
            id = "COMEDY",
            arabicLabel = "كوميديا وميمز",
            englishLabel = "Comedy & Memes",
            prototypeText = "كوميك كوميكس ميم ميمز نكتة ضحك مضحك سخرية ساخر هزار تريقة كوميديا موقف مضحك meme funny joke sarcasm lol comedy humor",
            keywords = setOf(
                "كوميك", "كوميكس", "ميم", "ميمز", "نكتة", "نكته", "نكت", "ضحك", "مضحك",
                "سخرية", "سخريه", "ساخر", "هزار", "تريقة", "تريقه", "كوميديا", "موقف مضحك",
                "بوست ساخر", "لما تصحى", "شكلي وانا", "قفشات", "طرائف",
                "meme", "memes", "funny", "joke", "jokes", "sarcasm", "lol", "lmao", "comedy", "humor", "pov"
            )
        ),
        CatalogTopic(
            id = "LITERATURE_CULTURE",
            arabicLabel = "أدب وثقافة",
            englishLabel = "Literature & Culture",
            prototypeText = "رواية كتاب قراءة أدب شعر قصيدة ثقافة فلسفة تاريخ متحف فن موسيقى سينما مسرح كاتب novel book poetry reading museum culture history literature",
            keywords = setOf(
                "رواية", "روايه", "كتاب", "كتب", "قراءة", "قراءه", "أدب", "ادب", "شعر",
                "قصيدة", "قصيده", "ثقافة", "ثقافه", "فلسفة", "فلسفه", "تاريخ", "متحف",
                "فن", "فنون", "موسيقى", "موسيقي", "سينما", "مسرح", "كاتب", "مؤلف", "معرض الكتاب",
                "novel", "book", "books", "poetry", "poem", "reading", "museum", "culture",
                "history", "literature", "philosophy", "cinema", "theater", "art", "author"
            )
        ),
        CatalogTopic(
            id = "EDUCATION",
            arabicLabel = "تعليم",
            englishLabel = "Education",
            prototypeText = "تعليم كورس دورة شرح درس جامعة امتحان مذاكرة منحة تعلم مدرسة دراسة محاضرة بحث علمي course tutorial university exam study scholarship education",
            keywords = setOf(
                "تعليم", "تعليمي", "كورس", "كورسات", "دورة", "دوره", "شرح", "درس", "دروس",
                "جامعة", "جامعه", "امتحان", "امتحانات", "مذاكرة", "مذاكره", "منحة", "منحه",
                "تعلم", "مدرسة", "مدرسه", "دراسة", "دراسه", "محاضرة", "محاضره", "بحث علمي",
                "تدريب", "منهج", "طالب", "طلاب", "ماجستير", "دكتوراه",
                "course", "courses", "tutorial", "university", "exam", "study", "scholarship",
                "education", "lesson", "lecture", "research", "guide", "learn", "learning"
            )
        ),
        CatalogTopic(
            id = "DRAMA_RUMORS",
            arabicLabel = "جدل وإشاعات",
            englishLabel = "Drama & Rumors",
            prototypeText = "فضيحة إشاعة شائعة جدل ترند خناقة تسريب أزمة شتيمة هجوم بلبلة إثارة جدل scandal rumor controversy drama gossip viral",
            keywords = setOf(
                "فضيحة", "فضيحه", "إشاعة", "اشاعة", "اشاعه", "شائعة", "شائعه", "جدل",
                "ترند", "خناقة", "خناقه", "تسريب", "تسريبات", "أزمة", "ازمه", "شتيمة",
                "شتيمه", "هجوم", "بلبلة", "بلبله", "إثارة جدل", "قصف جبهة", "حرب كلامية",
                "scandal", "rumor", "rumors", "controversy", "drama", "gossip", "leak", "exposed"
            )
        ),
        CatalogTopic(
            id = "ADS_SALES",
            arabicLabel = "إعلانات",
            englishLabel = "Ads & Sales",
            prototypeText = "إعلان خصم عرض خاص للبيع اشتري الآن كود خصم تخفيض شحن مجاني اطلب الآن سعر عروض دعاية ممول sale discount offer buy now price promo ad sponsored",
            keywords = setOf(
                "إعلان", "اعلان", "خصم", "خصومات", "عرض خاص", "للبيع", "اشتري الآن", "اشتري الان",
                "كود خصم", "تخفيض", "تخفيضات", "شحن مجاني", "اطلب الآن", "اطلب الان", "سعر",
                "عروض", "دعاية", "دعايه", "ممول", "توصيل مجاني", "متوفر الآن", "تواصل واتساب",
                "للحجز", "عرض محدود", "تخليص",
                "sale", "discount", "offer", "buy now", "price", "promo", "coupon", "sponsored",
                "free shipping", "order now", "deal", "advertisement", "ad"
            )
        )
    )

    private val byIdMap: Map<String, CatalogTopic> = all.associateBy { it.id }

    fun byId(id: String): CatalogTopic? = byIdMap[id]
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
    val reason: String,
    val priorityBucket: FeedPriorityBucket = FeedPriorityBucket.NORMAL,
    val priorityScore: Float = 0f,
    val matchedCatalogTopicId: String? = null,
    val matchedCatalogTopicLabel: String? = null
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
    val excludedTopicIds: Set<String> = emptySet(),
    val blockedTopicIds: Set<String> = emptySet(),
    val blockedKeywords: Set<String> = emptySet(),
    val preferredTopicIds: Set<String> = emptySet(),
    val preferredKeywords: Set<String> = emptySet(),
    val focusOnlyOnInterests: Boolean = false,
    val topicAffinityScores: Map<String, Float> = emptyMap(),
    val hasCompletedInterestSetup: Boolean = false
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
 * Comment or nested reply extracted from a real Facebook post inside WaveWebView.
 */
data class ExtractedComment(
    val id: String,
    val author: String,
    val text: String,
    val timestampLabel: String = "",
    val replies: List<ExtractedComment> = emptyList()
)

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
    val sharesLabel: String = "",
    val isLiked: Boolean = false,
    val isSponsored: Boolean = false,
    val comments: List<ExtractedComment> = emptyList(),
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

/**
 * Operating mode reported honestly by the local semantic analysis engine.
 */
enum class AnalysisMode(val codeLabel: String, val arabicLabel: String) {
    AI("AI", "ذكاء اصطناعي محلي (ONNX)"),
    HYBRID("HYBRID", "هجين (ONNX + قواعد محلية)"),
    RULES_ONLY("RULES_ONLY", "قواعد محلية اختبارية"),
    UNAVAILABLE("UNAVAILABLE", "غير متاح")
}

/**
 * Official Multilingual E5 input prefix.
 */
enum class E5InputPrefix(val rawPrefix: String) {
    QUERY("query: "),
    PASSAGE("passage: ")
}

/**
 * Live runtime diagnostics and 16KB page-size compatibility telemetry for the local ONNX engine.
 */
data class EngineRuntimeTelemetry(
    val isModelLoaded: Boolean = false,
    val isOrtRuntimeAvailable: Boolean = false,
    val isSemanticAnalysisActive: Boolean = false,
    val analysisMode: AnalysisMode = AnalysisMode.UNAVAILABLE,
    val modelName: String = "Multilingual E5 Small INT8",
    val modelVersion: String = "unloaded",
    val modelFilePath: String = "",
    val modelSizeBytes: Long = 0L,
    val modelSha256: String = "",
    val tokenizerInfo: String = "",
    val maxSeqLength: Int = 256,
    val embeddingDimension: Int = 384,
    val modelLoadTimeMs: Long = 0L,
    val successfulInferences: Long = 0L,
    val failedInferences: Long = 0L,
    val lastInferenceLatencyMs: Long = 0L,
    val averageInferenceLatencyMs: Double = 0.0,
    val lastSuccessfulInferenceAtMs: Long? = null,
    val lastFailureReason: String? = null,
    val systemPageSizeBytes: Long = 0L
)

/**
 * Transparent local analysis output displayed inside the Local AI Lab developer screen.
 */
data class LocalAiLabResult(
    val inputText: String,
    val normalizedText: String,
    val tokenCount: Int,
    val inferenceLatencyMs: Long,
    val embeddingDimensions: Int,
    val analysisMode: AnalysisMode,
    val modelName: String,
    val modelVersion: String,
    val primaryCategoryLabel: String,
    val primarySimilarityScore: Float?,
    val secondaryCategoryLabel: String?,
    val secondarySimilarityScore: Float?,
    val similarityRankings: List<Pair<String, Float>> = emptyList(),
    val discoveredTopics: List<String> = emptyList(),
    val intentLabel: String,
    val isNegatedIntent: Boolean = false,
    val sentimentLabel: String,
    val extractedEntity: String? = null,
    val extractedPurpose: String? = null,
    val painPointTag: String? = null,
    val budgetAmountEgp: Int? = null,
    val topicLocation: String? = null,
    val sourceLocation: String? = null,
    val explicitAudienceLabel: String = "غير محدد",
    val componentAttribution: List<Pair<String, String>> = emptyList(),
    val rejectionReason: String? = null,
    val errorReason: String? = null
)

/**
 * Direct cosine similarity comparison result between two texts in the Local AI Lab.
 */
data class TextPairSimilarityResult(
    val textA: String,
    val textB: String,
    val cosineSimilarity: Float?,
    val latencyMs: Long,
    val analysisMode: AnalysisMode,
    val interpretationArabic: String,
    val errorReason: String? = null
)

/**
 * User-defined custom tracked interest category with semantic seed phrases.
 */
data class CustomInterestCategory(
    val id: String,
    val name: String,
    val seedPhrases: String,
    val createdAtMs: Long = System.currentTimeMillis()
)
