package com.example.engine.market

import com.example.domain.model.AnalysisMode
import com.example.domain.model.CustomInterestCategory
import com.example.domain.model.DailyBrowsingPoint
import com.example.domain.model.DiscoveredClusterStatus
import com.example.domain.model.DiscoveredTopicCluster
import com.example.domain.model.E5InputPrefix
import com.example.domain.model.GrowingInterestItem
import com.example.domain.model.LocalAiLabResult
import com.example.domain.model.LocationFilterScope
import com.example.domain.model.MarketIntent
import com.example.domain.model.MarketOpportunityItem
import com.example.domain.model.MarketPostAnalysis
import com.example.domain.model.MarketPulseFilter
import com.example.domain.model.MarketPulseSnapshot
import com.example.domain.model.MarketSentiment
import com.example.domain.model.TextPairSimilarityResult
import com.example.engine.ArabicTextNormalizer
import com.example.engine.SemanticEmbedder
import com.example.engine.cosineSimilarity
import com.example.engine.l2Normalize
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Locale
import kotlin.math.min
import kotlin.math.roundToInt

/**
 * Modular Local Market Intelligence Engine ("نبض السوق") running 100% on-device on top of
 * [SemanticEmbedder] (Wave Lite ONNX / Multilingual E5 Small INT8).
 *
 * Responsibilities:
 * 1. Hierarchical Topic Classification (main categories + sub-topics + user custom categories).
 * 2. Dynamic Topic Discovery via Incremental Cosine Clustering for emerging uncategorized posts.
 * 3. Multi-horizon Trend Growth & Demand-vs-Supply Market Opportunity scoring.
 */
class MarketIntelligenceEngine(
    private val embedderProvider: () -> SemanticEmbedder
) {

    data class BuiltInCategorySpec(
        val id: String,
        val arabicLabel: String,
        val seedText: String
    )

    companion object {
        const val CATEGORY_DISCOVERED = "emerging_discovered"
        const val CATEGORY_GENERAL = "general_misc"

        private const val CATEGORY_MATCH_THRESHOLD = 0.34f
        private const val CLUSTER_MERGE_THRESHOLD = 0.56f
        private const val MAX_IN_MEMORY_EMERGING = 24

        val builtInCategories: List<BuiltInCategorySpec> = listOf(
            BuiltInCategorySpec(
                id = "tech_devices",
                arabicLabel = "التقنية والأجهزة",
                seedText = "لابتوب مستعمل كمبيوتر موبايل اندرويد ايفون برمجه تطبيقات ذكاء اصطناعي محلي onnx llm بدون نت"
            ),
            BuiltInCategorySpec(
                id = "education_courses",
                arabicLabel = "التعليم والدورات",
                seedText = "كورس برمجه للاطفال تعليم البرمجه دورات تدريبيه اكاديميه جامعه مذاكره لغه انجليزيه"
            ),
            BuiltInCategorySpec(
                id = "remote_work_jobs",
                arabicLabel = "العمل الحر والوظائف",
                seedText = "العمل من المنزل شغل ريموت فريلانس توظيف مطلوب مبرمج مطلوب مصمم فرصه عمل سيره ذاتيه"
            ),
            BuiltInCategorySpec(
                id = "real_estate",
                arabicLabel = "العقارات والسكن",
                seedText = "شقه ايجار تمليك عقار التجمع الشيخ زايد اكتوبر المعادي كمبوند سكن استثمار عقاري"
            ),
            BuiltInCategorySpec(
                id = "economy_prices",
                arabicLabel = "الاقتصاد والأسعار",
                seedText = "سعر الدولار الذهب البنوك فائده تضخم ارتفاع الاسعار مصاريف ميزانيه ادخار"
            ),
            BuiltInCategorySpec(
                id = "energy_home",
                arabicLabel = "الطاقة البديلة والمنزل",
                seedText = "طاقه شمسيه طاقه بديله انفرتر بطاريات انقطاع الكهرباء صيانه تكييف اجهزه منزليه"
            ),
            BuiltInCategorySpec(
                id = "cars_transport",
                arabicLabel = "السيارات والمواصلات",
                seedText = "عربيه مستعمله سياره كسر زيرو قطع غيار صيانه سيارات بنزين مرور"
            ),
            BuiltInCategorySpec(
                id = "health_family",
                arabicLabel = "الصحة والأسرة",
                seedText = "دكتور عياده تغذيه اطفال حضانه مدرسه تربيه صحه ادويه رياضه جيم"
            )
        )
    }

    /**
     * Lightweight record abstraction used by pure-Kotlin analytics scoring (backed by Room entities).
     */
    data class StoredInsightRecord(
        val fingerprintHash: Long,
        val analyzedAtMs: Long,
        val dayKey: String,
        val categoryId: String,
        val categoryLabel: String,
        val subTopicLabel: String,
        val intent: MarketIntent,
        val sentiment: MarketSentiment,
        val painPointTag: String?,
        val extractedEntity: String?,
        val extractedPurpose: String?,
        val budgetAmountEgp: Int?,
        val topicLocation: String?,
        val sourceLocation: String?,
        val explicitAudienceCue: com.example.domain.model.ExplicitAudienceCue?,
        val wasFiltered: Boolean,
        val discoveredClusterId: String?
    )

    data class EmergingClusterSnapshot(
        val clusterId: String,
        val suggestedTitle: String,
        val centroid: FloatArray,
        val sampleKeywords: List<String>,
        val uniquePostCount: Int,
        val demandPostCount: Int,
        val status: DiscoveredClusterStatus,
        val firstSeenAtMs: Long,
        val lastSeenAtMs: Long
    )

    data class PostEvaluationBundle(
        val analysis: MarketPostAnalysis,
        val updatedCluster: EmergingClusterSnapshot?,
        val postEmbedding: FloatArray,
        val similarityRankings: List<Pair<String, Float>> = emptyList(),
        val inferenceLatencyMs: Long = 0L,
        val tokenCount: Int = 0
    )

    private var cachedBuiltInVectors: List<Pair<BuiltInCategorySpec, FloatArray>>? = null
    private var cachedBuiltInModelVersion: String? = null
    private val emergingClusters = LinkedHashMap<String, EmergingClusterSnapshot>()

    fun activeModelVersion(): String = embedderProvider().modelVersion

    fun isSemanticModelLoaded(): Boolean = embedderProvider().isOnnxModelLoaded

    @Synchronized
    fun hydrateEmergingClusters(clusters: List<EmergingClusterSnapshot>) {
        emergingClusters.clear()
        clusters.take(MAX_IN_MEMORY_EMERGING).forEach { emergingClusters[it.clusterId] = it }
    }

    @Synchronized
    fun clearInMemoryState() {
        emergingClusters.clear()
        cachedBuiltInVectors = null
        cachedBuiltInModelVersion = null
    }

    /**
     * Runs the complete local Market Intelligence pipeline on one unique post.
     *
     * Strict transparency rules:
     * - Uses E5 "passage: " prefix for posts and "query: " prefix for category prototypes.
     * - When embedder returns [AnalysisMode.UNAVAILABLE] (model not loaded or inference failed),
     *   NO fake semantic classification or cluster mutation occurs.
     * - Separates raw Cosine Similarity from calibrated confidence claims.
     * - Supports [useCache] = false for Ablation Testing.
     */
    @Synchronized
    fun analyzePost(
        rawPostText: String,
        ocrText: String = "",
        groupOrSourceName: String? = null,
        customCategories: List<CustomInterestCategory> = emptyList(),
        nowMs: Long = System.currentTimeMillis(),
        useCache: Boolean = true,
        includeKeywordOverlapBonus: Boolean = false
    ): PostEvaluationBundle {
        val combined = buildString {
            append(rawPostText.trim())
            if (ocrText.isNotBlank()) {
                if (isNotEmpty()) append(' ')
                append(ocrText.trim())
            }
        }
        val normalized = ArabicTextNormalizer.normalizeWithFranco(combined)
        val fingerprint = ArabicTextNormalizer.contentFingerprint(normalized.ifBlank { combined })

        val extraction = MarketIntentAndEntityAnalyzer.analyze(
            rawPostText = rawPostText,
            ocrText = ocrText,
            groupOrSourceName = groupOrSourceName
        )

        val embedder = embedderProvider()
        val vectorInfo = embedder.analyze(normalized.ifBlank { combined }, E5InputPrefix.PASSAGE)
        val postEmbedding = vectorInfo.embedding

        // STRICT UNAVAILABLE GUARD: never fabricate semantic AI results or corrupt clusters!
        if (vectorInfo.analysisMode == AnalysisMode.UNAVAILABLE || postEmbedding.isEmpty()) {
            val reason = vectorInfo.failureReason
                ?: "التحليل الدلالي متوقف لعدم توفر نموذج Multilingual E5 Small INT8"
            val unavailableAnalysis = MarketPostAnalysis(
                fingerprintHash = fingerprint,
                categoryId = CATEGORY_GENERAL,
                categoryLabel = "غير مصنّف (التحليل الدلالي متوقف)",
                subTopicLabel = extraction.extractedEntity ?: "بانتظار النموذج الدلالي",
                intent = extraction.intent,
                sentiment = extraction.sentiment,
                painPointTag = extraction.painPointTag,
                extractedEntity = extraction.extractedEntity,
                extractedPurpose = extraction.extractedPurpose,
                budgetAmountEgp = extraction.budgetAmountEgp,
                topicLocation = extraction.topicLocation,
                sourceLocation = extraction.sourceLocation,
                explicitAudienceCue = extraction.explicitAudienceCue,
                categoryConfidence = 0f,
                similarityScore = 0f,
                secondaryCategoryLabel = null,
                secondarySimilarityScore = null,
                discoveredClusterId = null,
                discoveredKeywords = emptyList(),
                analysisMode = AnalysisMode.UNAVAILABLE,
                modelVersion = "unavailable",
                embeddingDim = 0,
                isNegatedIntent = extraction.isNegatedIntent,
                isSarcastic = extraction.isSarcastic,
                rejectionReason = reason
            )
            return PostEvaluationBundle(
                analysis = unavailableAnalysis,
                updatedCluster = null,
                postEmbedding = FloatArray(0),
                similarityRankings = emptyList(),
                inferenceLatencyMs = vectorInfo.inferenceLatencyMs,
                tokenCount = vectorInfo.tokenCount
            )
        }

        // 1. Hierarchical Semantic Topic Classification (Custom Categories + Built-In Categories)
        data class CandidateRank(
            val id: String,
            val label: String,
            val rawCosine: Float,
            val effectiveScore: Float
        )

        val ranked = ArrayList<CandidateRank>(customCategories.size + builtInCategories.size)
        val applyKeywordBonus = includeKeywordOverlapBonus || !vectorInfo.isFromOnnxModel

        for (custom in customCategories) {
            val seed = ArabicTextNormalizer.normalizeWithFranco("${custom.name} ${custom.seedPhrases}")
            if (seed.isBlank()) continue
            val customVec = embedder.analyze(seed, E5InputPrefix.QUERY).embedding
            if (customVec.isEmpty()) continue
            val rawCosine = cosineSimilarity(postEmbedding, customVec)
            val bonus = if (applyKeywordBonus) keywordOverlapBonus(normalized, seed) else 0f
            ranked.add(
                CandidateRank(
                    id = custom.id,
                    label = custom.name,
                    rawCosine = rawCosine,
                    effectiveScore = rawCosine + bonus
                )
            )
        }

        val builtInVecs = ensureBuiltInVectors(embedder, useCache = useCache)
        for ((spec, vec) in builtInVecs) {
            if (vec.isEmpty()) continue
            val rawCosine = cosineSimilarity(postEmbedding, vec)
            val bonus = if (applyKeywordBonus) keywordOverlapBonus(normalized, spec.seedText) else 0f
            ranked.add(
                CandidateRank(
                    id = spec.id,
                    label = spec.arabicLabel,
                    rawCosine = rawCosine,
                    effectiveScore = rawCosine + bonus
                )
            )
        }

        ranked.sortByDescending { it.effectiveScore }
        val top = ranked.firstOrNull()
        val second = ranked.getOrNull(1)

        val effectiveThreshold = if (vectorInfo.isFromOnnxModel) 0.55f else CATEGORY_MATCH_THRESHOLD
        var bestCategoryId = CATEGORY_GENERAL
        var bestCategoryLabel = "موضوعات عامة"
        var bestRawSimilarity = top?.rawCosine ?: 0f
        var bestEffectiveScore = top?.effectiveScore ?: 0f
        var rejectionReason: String? = null

        if (top != null && top.effectiveScore >= effectiveThreshold) {
            bestCategoryId = top.id
            bestCategoryLabel = top.label
        } else {
            rejectionReason = "درجة التشابه الدلالي (${"%.2f".format(Locale.US, bestRawSimilarity)}) أقل من العتبة المحافظة ($effectiveThreshold) — تم الامتناع عن فرض تصنيف غير مؤكد"
        }

        val secondaryLabel = second?.takeIf { it.effectiveScore >= effectiveThreshold * 0.85f }?.label
        val secondaryScore = second?.takeIf { it.effectiveScore >= effectiveThreshold * 0.85f }?.rawCosine

        // 2. Dynamic Topic Discovery (Incremental Cosine Clustering)
        var discoveredCluster: EmergingClusterSnapshot? = null
        val distinctiveTokens = extractDistinctiveKeywords(vectorInfo.tokens)

        val isOfflineAiNiche = extraction.extractedEntity == "أدوات ذكاء اصطناعي محلية"
        val shouldTryDiscovery = (bestEffectiveScore < effectiveThreshold && distinctiveTokens.size >= 2) ||
            isOfflineAiNiche

        if (shouldTryDiscovery) {
            discoveredCluster = assignOrCreateEmergingCluster(
                embedding = postEmbedding,
                keywords = distinctiveTokens,
                entityHint = extraction.extractedEntity,
                isDemand = extraction.intent.isDemandSignal,
                nowMs = nowMs
            )
            if (bestEffectiveScore < effectiveThreshold) {
                bestCategoryId = CATEGORY_DISCOVERED
                bestCategoryLabel = discoveredCluster.suggestedTitle
            }
        }

        // 3. Build crisp Arabic Sub-Topic label combining entity + purpose when available
        val subTopic = buildSubTopicLabel(
            categoryLabel = bestCategoryLabel,
            entity = extraction.extractedEntity,
            purpose = extraction.extractedPurpose,
            fallbackTitle = discoveredCluster?.suggestedTitle ?: vectorInfo.suggestedArabicTitle
        )

        val resolvedMode = when {
            vectorInfo.isFromOnnxModel -> AnalysisMode.HYBRID
            else -> AnalysisMode.RULES_ONLY
        }

        val analysis = MarketPostAnalysis(
            fingerprintHash = fingerprint,
            categoryId = bestCategoryId,
            categoryLabel = bestCategoryLabel,
            subTopicLabel = subTopic,
            intent = extraction.intent,
            sentiment = extraction.sentiment,
            painPointTag = extraction.painPointTag,
            extractedEntity = extraction.extractedEntity,
            extractedPurpose = extraction.extractedPurpose,
            budgetAmountEgp = extraction.budgetAmountEgp,
            topicLocation = extraction.topicLocation,
            sourceLocation = extraction.sourceLocation,
            explicitAudienceCue = extraction.explicitAudienceCue,
            categoryConfidence = bestEffectiveScore.coerceIn(0f, 1f),
            similarityScore = bestRawSimilarity.coerceIn(-1f, 1f),
            secondaryCategoryLabel = secondaryLabel,
            secondarySimilarityScore = secondaryScore?.coerceIn(-1f, 1f),
            discoveredClusterId = discoveredCluster?.clusterId,
            discoveredKeywords = distinctiveTokens,
            analysisMode = resolvedMode,
            modelVersion = vectorInfo.modelVersion,
            embeddingDim = postEmbedding.size,
            isNegatedIntent = extraction.isNegatedIntent,
            isSarcastic = extraction.isSarcastic,
            rejectionReason = rejectionReason
        )

        val topRankings = ranked.take(5).map { it.label to it.rawCosine }
        return PostEvaluationBundle(
            analysis = analysis,
            updatedCluster = discoveredCluster,
            postEmbedding = postEmbedding,
            similarityRankings = topRankings,
            inferenceLatencyMs = vectorInfo.inferenceLatencyMs,
            tokenCount = vectorInfo.tokenCount
        )
    }

    /**
     * Runs the exact production pipeline transparently for "مختبر الذكاء الاصطناعي المحلي — Local AI Lab".
     * Never writes personal test text to disk or logs.
     */
    @Synchronized
    fun analyzeForLocalAiLab(
        rawPostText: String,
        sourceName: String? = null,
        customCategories: List<CustomInterestCategory> = emptyList(),
        useCache: Boolean = false
    ): LocalAiLabResult {
        val embedder = embedderProvider()
        val telemetry = embedder.runtimeTelemetry()
        val normalized = ArabicTextNormalizer.normalizeWithFranco(rawPostText)
        val bundle = analyzePost(
            rawPostText = rawPostText,
            groupOrSourceName = sourceName,
            customCategories = customCategories,
            useCache = useCache
        )
        val a = bundle.analysis
        val isUnavailable = a.analysisMode == AnalysisMode.UNAVAILABLE

        val attribution = listOf(
            "التضمين الدلالي والتصنيف" to when (a.analysisMode) {
                AnalysisMode.AI, AnalysisMode.HYBRID -> "ONNX Multilingual E5 (Cosine Similarity — غير معاير كاحتمال)"
                AnalysisMode.RULES_ONLY -> "محرك قواعد اختباري (ليس ONNX)"
                AnalysisMode.UNAVAILABLE -> "متوقف — نموذج Multilingual E5 غير محمّل"
            },
            "تحليل النية والنفي والسخرية" to "قواعد لغوية محلية (عربي فصيح + مصري + فرانكو)",
            "استخراج الكيان والغرض والميزانية" to "محلل كيانات وأنماط أسعار محلي",
            "الموقع الجغرافي (طلب ومصدر)" to "قاموس محافظات ومدن محلي ثنائي النطاق",
            "الشريحة السياقية" to if (a.explicitAudienceCue != null) {
                "إشارة نصية صريحة داخل المنشور"
            } else {
                "غير محدد (لا توجد إشارة نصية صريحة)"
            }
        )

        return LocalAiLabResult(
            inputText = rawPostText,
            normalizedText = normalized,
            tokenCount = bundle.tokenCount,
            inferenceLatencyMs = bundle.inferenceLatencyMs,
            embeddingDimensions = a.embeddingDim,
            analysisMode = a.analysisMode,
            modelName = telemetry.modelName,
            modelVersion = a.modelVersion,
            primaryCategoryLabel = a.categoryLabel,
            primarySimilarityScore = if (isUnavailable) null else a.similarityScore,
            secondaryCategoryLabel = if (isUnavailable) null else a.secondaryCategoryLabel,
            secondarySimilarityScore = if (isUnavailable) null else a.secondarySimilarityScore,
            similarityRankings = if (isUnavailable) emptyList() else bundle.similarityRankings,
            discoveredTopics = if (isUnavailable) emptyList() else buildList {
                if (a.discoveredClusterId != null) add(a.subTopicLabel)
                addAll(a.discoveredKeywords.take(4))
            }.distinct(),
            intentLabel = a.intent.arabicLabel,
            isNegatedIntent = a.isNegatedIntent,
            sentimentLabel = a.sentiment.arabicLabel + if (a.isSarcastic) " (مؤشر سخرية)" else "",
            extractedEntity = a.extractedEntity,
            extractedPurpose = a.extractedPurpose,
            painPointTag = a.painPointTag,
            budgetAmountEgp = a.budgetAmountEgp,
            topicLocation = a.topicLocation,
            sourceLocation = a.sourceLocation,
            explicitAudienceLabel = a.explicitAudienceCue?.arabicLabel ?: "غير محدد",
            componentAttribution = attribution,
            rejectionReason = a.rejectionReason,
            errorReason = if (isUnavailable) a.rejectionReason else null
        )
    }

    /**
     * Compares two texts directly via the active production embedder's Cosine Similarity.
     */
    @Synchronized
    fun compareTwoTexts(textA: String, textB: String): TextPairSimilarityResult {
        val embedder = embedderProvider()
        val normA = ArabicTextNormalizer.normalizeWithFranco(textA)
        val normB = ArabicTextNormalizer.normalizeWithFranco(textB)
        val startNs = System.nanoTime()
        val vecA = embedder.analyze(normA.ifBlank { textA }, E5InputPrefix.PASSAGE)
        val vecB = embedder.analyze(normB.ifBlank { textB }, E5InputPrefix.PASSAGE)
        val elapsedMs = ((System.nanoTime() - startNs) / 1_000_000L).coerceAtLeast(0L)

        if (vecA.analysisMode == AnalysisMode.UNAVAILABLE ||
            vecB.analysisMode == AnalysisMode.UNAVAILABLE ||
            vecA.embedding.isEmpty() ||
            vecB.embedding.isEmpty()
        ) {
            val err = vecA.failureReason ?: vecB.failureReason
                ?: "التحليل الدلالي متوقف لعدم توفر نموذج Multilingual E5 Small INT8"
            return TextPairSimilarityResult(
                textA = textA,
                textB = textB,
                cosineSimilarity = null,
                latencyMs = elapsedMs,
                analysisMode = AnalysisMode.UNAVAILABLE,
                interpretationArabic = "تعذر حساب التشابه الدلالي — النموذج غير محمّل",
                errorReason = err
            )
        }

        val sim = cosineSimilarity(vecA.embedding, vecB.embedding)
        val interpretation = when {
            sim >= 0.85f -> "تشابه دلالي مرتفع جدًا (نفس المعنى أو إعادة صياغة قريبة)"
            sim >= 0.72f -> "تشابه دلالي واضح (نفس الموضوع العام)"
            sim >= 0.55f -> "ارتباط دلالي متوسط (تقاطع جزئي في السياق)"
            else -> "موضوعان مختلفان دلاليًا"
        }
        return TextPairSimilarityResult(
            textA = textA,
            textB = textB,
            cosineSimilarity = sim,
            latencyMs = elapsedMs,
            analysisMode = if (vecA.isFromOnnxModel) AnalysisMode.AI else AnalysisMode.RULES_ONLY,
            interpretationArabic = interpretation,
            errorReason = null
        )
    }

    /**
     * Retrospectively re-classifies a stored semantic embedding against current custom
     * and built-in categories without ever needing raw post text.
     * Enforces strict dimension & model availability checks.
     */
    @Synchronized
    fun reclassifyEmbedding(
        embedding: FloatArray,
        customCategories: List<CustomInterestCategory>,
        fallbackCategoryId: String,
        fallbackCategoryLabel: String
    ): Pair<String, String> {
        if (embedding.isEmpty()) return fallbackCategoryId to fallbackCategoryLabel
        val embedder = embedderProvider()
        val builtInVecs = ensureBuiltInVectors(embedder, useCache = true)
        val samplePrototype = builtInVecs.firstOrNull()?.second
        if (samplePrototype == null || samplePrototype.isEmpty() || samplePrototype.size != embedding.size) {
            return fallbackCategoryId to fallbackCategoryLabel
        }

        val threshold = if (embedder.isOnnxModelLoaded) 0.55f else CATEGORY_MATCH_THRESHOLD
        var bestCategoryId = fallbackCategoryId
        var bestCategoryLabel = fallbackCategoryLabel
        var bestScore = threshold

        for (custom in customCategories) {
            val seed = ArabicTextNormalizer.normalizeWithFranco("${custom.name} ${custom.seedPhrases}")
            if (seed.isBlank()) continue
            val customVec = embedder.analyze(seed, E5InputPrefix.QUERY).embedding
            if (customVec.size != embedding.size) continue
            val sim = cosineSimilarity(embedding, customVec) + 0.06f
            if (sim > bestScore) {
                bestScore = sim
                bestCategoryId = custom.id
                bestCategoryLabel = custom.name
            }
        }

        for ((spec, vec) in builtInVecs) {
            if (vec.size != embedding.size) continue
            val sim = cosineSimilarity(embedding, vec)
            if (sim > bestScore) {
                bestScore = sim
                bestCategoryId = spec.id
                bestCategoryLabel = spec.arabicLabel
            }
        }

        return bestCategoryId to bestCategoryLabel
    }

    /**
     * Pure-Kotlin Market Intelligence aggregator computing:
     * - Unique deduplicated counts
     * - Fastest Growing Interests (current window vs. prior window)
     * - Potential Market Opportunities (Demand vs. Supply gap + growth + budgets + recurring needs)
     * - 7-day native chart series
     */
    fun computeMarketPulseSnapshot(
        records: List<StoredInsightRecord>,
        discoveredClusters: List<DiscoveredTopicCluster>,
        dailyBrowsingMap: Map<String, Pair<Int, Int>>,
        filter: MarketPulseFilter,
        nowMs: Long = System.currentTimeMillis()
    ): MarketPulseSnapshot {
        val horizonMs = filter.horizon.days * 86_400_000L
        val currentStartMs = nowMs - horizonMs
        val previousStartMs = currentStartMs - horizonMs

        val allLocations = records
            .flatMap { listOfNotNull(it.topicLocation, it.sourceLocation) }
            .distinct()
            .sorted()

        fun matchesFilters(rec: StoredInsightRecord): Boolean {
            if (filter.selectedIntent != null && rec.intent != filter.selectedIntent) return false
            if (filter.selectedAudienceCue != null && rec.explicitAudienceCue != filter.selectedAudienceCue) return false
            if (filter.selectedLocation != null) {
                val target = filter.selectedLocation
                val locMatch = when (filter.locationScope) {
                    LocationFilterScope.ALL_LOCATIONS -> rec.topicLocation == target || rec.sourceLocation == target
                    LocationFilterScope.TOPIC_LOCATION_ONLY -> rec.topicLocation == target
                    LocationFilterScope.SOURCE_LOCATION_ONLY -> rec.sourceLocation == target
                }
                if (!locMatch) return false
            }
            return true
        }

        val currentRecords = records.filter { it.analyzedAtMs >= currentStartMs && matchesFilters(it) }
        val previousRecords = records.filter { it.analyzedAtMs in previousStartMs until currentStartMs && matchesFilters(it) }

        val uniqueCount = currentRecords.size
        val totalDemand = currentRecords.count { it.intent.isDemandSignal }
        val totalSupply = currentRecords.count { it.intent.isSupplySignal }

        // Intent distribution
        val intentDist = currentRecords.groupingBy { it.intent }.eachCount()

        // Top pain points
        val topPainPoints = currentRecords
            .mapNotNull { it.painPointTag }
            .groupingBy { it }
            .eachCount()
            .entries
            .sortedByDescending { it.value }
            .take(6)
            .map { it.key to it.value }

        // Growing Interests: group by subTopicLabel (or categoryLabel) and compare share vs previous period
        val currentByTopic = currentRecords.groupBy { it.subTopicLabel.ifBlank { it.categoryLabel } }
        val previousByTopic = previousRecords.groupBy { it.subTopicLabel.ifBlank { it.categoryLabel } }
        val prevTotal = previousRecords.size.coerceAtLeast(1)
        val currTotal = currentRecords.size.coerceAtLeast(1)

        val growingInterests = currentByTopic.entries
            .map { (topicLabel, items) ->
                val prevItems = previousByTopic[topicLabel].orEmpty()
                val currShare = items.size.toFloat() / currTotal.toFloat()
                val prevShare = prevItems.size.toFloat() / prevTotal.toFloat()
                val growthPct = when {
                    prevItems.isEmpty() -> (items.size * 18).coerceIn(18, 95)
                    else -> (((currShare - prevShare) / prevShare.coerceAtLeast(0.01f)) * 100f)
                        .roundToInt()
                        .coerceIn(-80, 250)
                }
                val representative = items.first()
                GrowingInterestItem(
                    categoryId = representative.categoryId,
                    label = topicLabel,
                    subTopicHighlight = representative.categoryLabel.takeIf { it != topicLabel },
                    currentCount = items.size,
                    previousCount = prevItems.size,
                    growthPercent = growthPct,
                    demandCount = items.count { it.intent.isDemandSignal },
                    shareRatio = currShare
                )
            }
            .sortedWith(compareByDescending<GrowingInterestItem> { it.growthPercent }.thenByDescending { it.currentCount })
            .take(6)

        // Market Opportunities: Demand vs. Supply gap per Sub-Topic
        val opportunities = currentByTopic.entries
            .mapNotNull { (topicLabel, items) ->
                val demandItems = items.filter { it.intent.isDemandSignal }
                val supplyItems = items.filter { it.intent.isSupplySignal }
                if (demandItems.isEmpty()) return@mapNotNull null

                val demandCount = demandItems.size
                val supplyCount = supplyItems.size
                // Must have genuine demand pressure or clear gap over supply
                if (demandCount < 1) return@mapNotNull null

                val prevItems = previousByTopic[topicLabel].orEmpty()
                val growthPct = if (prevItems.isEmpty()) {
                    (demandCount * 16).coerceIn(15, 92)
                } else {
                    (((items.size - prevItems.size).toFloat() / prevItems.size.toFloat()) * 100f)
                        .roundToInt()
                        .coerceIn(-40, 200)
                }

                // Prefer explicit topicLocation; fall back to sourceLocation; else "عام / متعدد المناطق"
                val topLocations = demandItems
                    .mapNotNull { it.topicLocation ?: it.sourceLocation }
                    .groupingBy { it }
                    .eachCount()
                    .entries
                    .sortedByDescending { it.value }
                    .take(2)
                    .map { it.key }
                val geoScope = if (topLocations.isEmpty()) {
                    "متعدد المناطق"
                } else {
                    topLocations.joinToString(" و")
                }

                val budgets = demandItems.mapNotNull { it.budgetAmountEgp }
                val avgBudget = if (budgets.isNotEmpty()) budgets.average().roundToInt() else null

                val recurringNeeds = buildList {
                    demandItems.mapNotNull { it.painPointTag }
                        .groupingBy { it }.eachCount()
                        .entries.sortedByDescending { it.value }
                        .take(2)
                        .forEach { add(it.key) }
                    demandItems.mapNotNull { it.extractedPurpose }
                        .groupingBy { it }.eachCount()
                        .entries.sortedByDescending { it.value }
                        .take(2)
                        .forEach { purpose ->
                            val label = "مطلوب لغرض: $purpose"
                            if (label !in this) add(label)
                        }
                    if (avgBudget != null) {
                        add("متوسط الميزانية المرصودة: ${formatNumberArabic(avgBudget)} جنيه")
                    }
                }.ifEmpty { listOf("تكرار واضح لمنشورات البحث والطلب دون عروض كافية") }

                val gapRatio = (demandCount + 1f) / (supplyCount + 1f)
                val painBonus = demandItems.count { it.painPointTag != null } * 0.45f
                val growthBonus = (growthPct.coerceAtLeast(0) / 100f) * 1.2f
                val score = (demandCount * 1.5f) + (gapRatio * 2.0f) + painBonus + growthBonus

                MarketOpportunityItem(
                    id = "opp_${topicLabel.hashCode()}",
                    title = topicLabel,
                    categoryLabel = items.first().categoryLabel,
                    geographicScope = geoScope,
                    demandPostCount = demandCount,
                    supplyOfferCount = supplyCount,
                    growthPercent = growthPct,
                    averageBudgetEgp = avgBudget,
                    recurringNeeds = recurringNeeds.take(4),
                    opportunityScore = score
                )
            }
            .sortedByDescending { it.opportunityScore }
            .take(5)

        // Weekly Browsing Points (last 7 calendar days)
        val weeklyPoints = buildLast7DaysSeries(dailyBrowsingMap, records, nowMs)

        // Filter candidate emerging clusters (only coherent clusters with >= 2 unique posts)
        val candidateClusters = discoveredClusters
            .filter { it.status == DiscoveredClusterStatus.CANDIDATE && it.uniquePostCount >= 2 }
            .sortedByDescending { it.uniquePostCount }
            .take(4)

        return MarketPulseSnapshot(
            uniquePostsCount = uniqueCount,
            totalDemandPosts = totalDemand,
            totalSupplyPosts = totalSupply,
            opportunitiesCount = opportunities.size,
            growingInterests = growingInterests,
            topOpportunities = opportunities,
            discoveredClusters = candidateClusters,
            weeklyBrowsingPoints = weeklyPoints,
            availableLocations = allLocations,
            intentDistribution = intentDist,
            topPainPoints = topPainPoints
        )
    }

    private fun ensureBuiltInVectors(
        embedder: SemanticEmbedder,
        useCache: Boolean = true
    ): List<Pair<BuiltInCategorySpec, FloatArray>> {
        val activeVersion = embedder.modelVersion
        val cached = cachedBuiltInVectors
        if (useCache && cached != null && cachedBuiltInModelVersion == activeVersion) {
            return cached
        }
        val computed = builtInCategories.map { spec ->
            spec to embedder.analyze(spec.seedText, E5InputPrefix.QUERY).embedding
        }
        if (useCache && computed.all { it.second.isNotEmpty() }) {
            cachedBuiltInVectors = computed
            cachedBuiltInModelVersion = activeVersion
        }
        return computed
    }

    private fun keywordOverlapBonus(normalizedPost: String, normalizedSeed: String): Float {
        if (normalizedPost.isBlank() || normalizedSeed.isBlank()) return 0f
        val postTokens = ArabicTextNormalizer.tokenize(normalizedPost).toSet()
        val seedTokens = ArabicTextNormalizer.tokenize(normalizedSeed).toSet()
        if (postTokens.isEmpty() || seedTokens.isEmpty()) return 0f
        val overlap = postTokens.count { it in seedTokens }
        return (overlap * 0.14f).coerceAtMost(0.45f)
    }

    private fun assignOrCreateEmergingCluster(
        embedding: FloatArray,
        keywords: List<String>,
        entityHint: String?,
        isDemand: Boolean,
        nowMs: Long
    ): EmergingClusterSnapshot {
        var bestCluster: EmergingClusterSnapshot? = null
        var bestSim = 0f

        for (cluster in emergingClusters.values) {
            if (cluster.status == DiscoveredClusterStatus.DISMISSED) continue
            val sim = cosineSimilarity(embedding, cluster.centroid)
            val entityBoost = when {
                entityHint != null && cluster.suggestedTitle == entityHint -> 0.58f
                entityHint != null && cluster.suggestedTitle.contains(entityHint) -> 0.45f
                else -> 0f
            }
            val kwOverlap = keywords.count { it in cluster.sampleKeywords }
            val kwBoost = (kwOverlap * 0.14f).coerceAtMost(0.30f)
            val totalSim = sim + entityBoost + kwBoost
            if (totalSim > bestSim) {
                bestSim = totalSim
                bestCluster = cluster
            }
        }

        if (bestCluster != null && bestSim >= CLUSTER_MERGE_THRESHOLD) {
            val updatedCentroid = blendCentroid(bestCluster.centroid, embedding)
            val mergedKeywords = (bestCluster.sampleKeywords + keywords).distinct().take(6)
            val updated = bestCluster.copy(
                centroid = updatedCentroid,
                sampleKeywords = mergedKeywords,
                uniquePostCount = bestCluster.uniquePostCount + 1,
                demandPostCount = bestCluster.demandPostCount + if (isDemand) 1 else 0,
                lastSeenAtMs = nowMs
            )
            emergingClusters[updated.clusterId] = updated
            return updated
        }

        if (emergingClusters.size >= MAX_IN_MEMORY_EMERGING) {
            val oldestKey = emergingClusters.values.minByOrNull { it.lastSeenAtMs }?.clusterId
            if (oldestKey != null) emergingClusters.remove(oldestKey)
        }

        val title = entityHint ?: buildClusterTitleFromKeywords(keywords)
        val newId = "cluster_${title.hashCode().toUInt().toString(16)}"
        val existingSameId = emergingClusters[newId]
        if (existingSameId != null) {
            val merged = existingSameId.copy(
                centroid = blendCentroid(existingSameId.centroid, embedding),
                sampleKeywords = (existingSameId.sampleKeywords + keywords).distinct().take(6),
                uniquePostCount = existingSameId.uniquePostCount + 1,
                demandPostCount = existingSameId.demandPostCount + if (isDemand) 1 else 0,
                lastSeenAtMs = nowMs
            )
            emergingClusters[newId] = merged
            return merged
        }
        val created = EmergingClusterSnapshot(
            clusterId = newId,
            suggestedTitle = title,
            centroid = embedding.copyOf(),
            sampleKeywords = keywords.take(5),
            uniquePostCount = 1,
            demandPostCount = if (isDemand) 1 else 0,
            status = DiscoveredClusterStatus.CANDIDATE,
            firstSeenAtMs = nowMs,
            lastSeenAtMs = nowMs
        )
        emergingClusters[newId] = created
        return created
    }

    private fun blendCentroid(existing: FloatArray, incoming: FloatArray): FloatArray {
        val alpha = 0.25f
        val len = min(existing.size, incoming.size)
        val out = existing.copyOf()
        for (i in 0 until len) {
            out[i] = existing[i] * (1f - alpha) + incoming[i] * alpha
        }
        return l2Normalize(out)
    }

    private fun extractDistinctiveKeywords(tokens: List<String>): List<String> =
        tokens.asSequence()
            .filter { it.length >= 3 }
            .distinct()
            .take(6)
            .toList()

    private fun buildClusterTitleFromKeywords(keywords: List<String>): String {
        val top = keywords.take(3).joinToString(" ")
        return if (top.isBlank()) "اهتمام ناشئ جديد" else "اهتمام ناشئ: $top"
    }

    private fun buildSubTopicLabel(
        categoryLabel: String,
        entity: String?,
        purpose: String?,
        fallbackTitle: String
    ): String {
        return when {
            entity != null && purpose != null && !entity.contains(purpose) -> "$entity — $purpose"
            entity != null -> entity
            fallbackTitle.isNotBlank() && fallbackTitle != "موضوع عام" -> fallbackTitle
            else -> categoryLabel
        }
    }

    private fun buildLast7DaysSeries(
        dailyBrowsingMap: Map<String, Pair<Int, Int>>,
        records: List<StoredInsightRecord>,
        nowMs: Long
    ): List<DailyBrowsingPoint> {
        val dayKeyFormat = SimpleDateFormat("yyyy-MM-dd", Locale.US)
        val recordsByDay = records.groupBy { it.dayKey }
        val cal = Calendar.getInstance()
        cal.timeInMillis = nowMs
        // Build oldest -> newest (6 days ago .. today)
        return (6 downTo 0).map { daysAgo ->
            val c = Calendar.getInstance().apply {
                timeInMillis = nowMs
                add(Calendar.DAY_OF_YEAR, -daysAgo)
            }
            val key = dayKeyFormat.format(c.time)
            val fromStats = dailyBrowsingMap[key]
            val fromRecords = recordsByDay[key].orEmpty()
            val browsed = maxOf(fromStats?.first ?: 0, fromRecords.size)
            val filtered = maxOf(fromStats?.second ?: 0, fromRecords.count { it.wasFiltered })
            DailyBrowsingPoint(
                dayKey = key,
                dayLabelArabic = arabicShortDayName(c.get(Calendar.DAY_OF_WEEK)),
                browsedCount = browsed,
                filteredCount = filtered
            )
        }
    }

    private fun arabicShortDayName(dayOfWeek: Int): String = when (dayOfWeek) {
        Calendar.SATURDAY -> "سبت"
        Calendar.SUNDAY -> "أحد"
        Calendar.MONDAY -> "إثنين"
        Calendar.TUESDAY -> "ثلاثاء"
        Calendar.WEDNESDAY -> "أربعاء"
        Calendar.THURSDAY -> "خميس"
        Calendar.FRIDAY -> "جمعة"
        else -> "يوم"
    }

    private fun formatNumberArabic(value: Int): String =
        String.format(Locale.US, "%,d", value)
}
