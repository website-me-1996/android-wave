package com.example.domain.model

/**
 * 8 distinct market & user intents extracted locally from Arabic/Egyptian/Franco/English posts.
 * Separates real market demand from supply/ads and general discussion.
 */
enum class MarketIntent(
    val arabicLabel: String,
    val isDemandSignal: Boolean = false,
    val isSupplySignal: Boolean = false
) {
    PURCHASE_INTENT("نية شراء", isDemandSignal = true),
    PRODUCT_SEARCH("البحث عن منتج", isDemandSignal = true),
    SERVICE_SEARCH("البحث عن خدمة", isDemandSignal = true),
    COMPLAINT("شكوى ومشكلة", isDemandSignal = true),
    JOB_HIRING("طلب توظيف أو عمل", isDemandSignal = false),
    POSITIVE_EXPERIENCE("تجربة إيجابية", isDemandSignal = false),
    SELL_OFFER("عرض للبيع أو خدمة", isSupplySignal = true),
    DISCUSSION_NEWS("نقاش أو توقع", isDemandSignal = false)
}

/**
 * Sentiment polarity extracted locally.
 */
enum class MarketSentiment(val arabicLabel: String) {
    POSITIVE("إيجابي"),
    NEUTRAL("محايد"),
    COMPLAINT("شكوى")
}

/**
 * Horizon filter for Market Pulse analytics (7 / 30 / 90 days).
 */
enum class MarketTimeHorizon(val days: Int, val arabicLabel: String) {
    WEEK_7(7, "7 أيام"),
    MONTH_30(30, "30 يومًا"),
    QUARTER_90(90, "90 يومًا")
}

/**
 * Explicit contextual audience cue (ONLY populated when direct textual cues exist;
 * never guessed blindly from a generic topic).
 */
enum class ExplicitAudienceCue(val arabicLabel: String) {
    PARENTS_KIDS("أولياء أمور وأطفال"),
    STUDENTS("طلاب جامعات ومدارس"),
    DEVELOPERS_TECH("مطورون وتقنيون"),
    JOB_SEEKERS("باحثون عن عمل"),
    BUSINESS_OWNERS("أصحاب مشاريع وأعمال")
}

/**
 * User-defined custom tracked interest category with semantic seed phrases.
 */
data class CustomInterestCategory(
    val id: String,
    val name: String,
    val seedPhrases: String,
    val createdAtMs: Long = System.currentTimeMillis()
)

/**
 * Structured multi-dimensional extraction produced locally for a single unique post.
 * Never persists raw post text or author identity.
 */
data class MarketPostAnalysis(
    val fingerprintHash: Long,
    val categoryId: String,
    val categoryLabel: String,
    val subTopicLabel: String,
    val intent: MarketIntent,
    val sentiment: MarketSentiment,
    val painPointTag: String? = null,
    val extractedEntity: String? = null,
    val extractedPurpose: String? = null,
    val budgetAmountEgp: Int? = null,
    val topicLocation: String? = null,
    val sourceLocation: String? = null,
    val explicitAudienceCue: ExplicitAudienceCue? = null,
    val categoryConfidence: Float = 0f,
    val similarityScore: Float = categoryConfidence,
    val secondaryCategoryLabel: String? = null,
    val secondarySimilarityScore: Float? = null,
    val discoveredClusterId: String? = null,
    val discoveredKeywords: List<String> = emptyList(),
    val analysisMode: AnalysisMode = AnalysisMode.HYBRID,
    val modelVersion: String = "unknown",
    val embeddingDim: Int = 384,
    val isNegatedIntent: Boolean = false,
    val isSarcastic: Boolean = false,
    val rejectionReason: String? = null
)

/**
 * Status of an automatically discovered emerging topic cluster.
 */
enum class DiscoveredClusterStatus {
    CANDIDATE,
    PROMOTED,
    DISMISSED
}

/**
 * Emerging semantic cluster surfaced by Incremental Clustering for user review/promotion.
 */
data class DiscoveredTopicCluster(
    val clusterId: String,
    val suggestedTitle: String,
    val sampleKeywords: List<String>,
    val uniquePostCount: Int,
    val demandPostCount: Int,
    val status: DiscoveredClusterStatus,
    val lastSeenAtMs: Long
)

/**
 * Interest growth row comparing current period share vs. previous period share.
 */
data class GrowingInterestItem(
    val categoryId: String,
    val label: String,
    val subTopicHighlight: String?,
    val currentCount: Int,
    val previousCount: Int,
    val growthPercent: Int,
    val demandCount: Int,
    val shareRatio: Float
)

/**
 * Ranked potential commercial/market opportunity computed from Demand vs. Supply gap,
 * growth momentum, recurring pain points, budgets, and geographic concentration.
 */
data class MarketOpportunityItem(
    val id: String,
    val title: String,
    val categoryLabel: String,
    val geographicScope: String,
    val demandPostCount: Int,
    val supplyOfferCount: Int,
    val growthPercent: Int,
    val averageBudgetEgp: Int?,
    val recurringNeeds: List<String>,
    val opportunityScore: Float
)

/**
 * Daily unique browsed vs. filtered summary for native Compose weekly chart.
 */
data class DailyBrowsingPoint(
    val dayKey: String,
    val dayLabelArabic: String,
    val browsedCount: Int,
    val filteredCount: Int
)

/**
 * Geographic filter mode distinguishing requested post location vs. group/source location.
 */
enum class LocationFilterScope(val arabicLabel: String) {
    ALL_LOCATIONS("كل النطاقات"),
    TOPIC_LOCATION_ONLY("موقع الطلب فقط"),
    SOURCE_LOCATION_ONLY("موقع الجروب فقط")
}

/**
 * Filter parameters driving Market Pulse screen queries.
 */
data class MarketPulseFilter(
    val horizon: MarketTimeHorizon = MarketTimeHorizon.MONTH_30,
    val selectedLocation: String? = null,
    val locationScope: LocationFilterScope = LocationFilterScope.ALL_LOCATIONS,
    val selectedIntent: MarketIntent? = null,
    val selectedAudienceCue: ExplicitAudienceCue? = null
)

/**
 * Complete snapshot rendered by the "نبض السوق" (Market Pulse) screen.
 */
data class MarketPulseSnapshot(
    val uniquePostsCount: Int = 0,
    val totalDemandPosts: Int = 0,
    val totalSupplyPosts: Int = 0,
    val opportunitiesCount: Int = 0,
    val growingInterests: List<GrowingInterestItem> = emptyList(),
    val topOpportunities: List<MarketOpportunityItem> = emptyList(),
    val discoveredClusters: List<DiscoveredTopicCluster> = emptyList(),
    val weeklyBrowsingPoints: List<DailyBrowsingPoint> = emptyList(),
    val availableLocations: List<String> = emptyList(),
    val intentDistribution: Map<MarketIntent, Int> = emptyMap(),
    val topPainPoints: List<Pair<String, Int>> = emptyList()
)

/**
 * Live diagnostic summary of the local Room semantic database shown in Privacy & Local AI Settings.
 */
data class LocalDatabaseStats(
    val uniqueRecordsCount: Int = 0,
    val storedVectorsCount: Int = 0,
    val discoveredClustersCount: Int = 0,
    val dailyStatsCount: Int = 0,
    val oldestRecordMs: Long? = null,
    val newestRecordMs: Long? = null,
    val databaseSizeBytes: Long = 0L,
    val retentionDays: Int = 180
)

