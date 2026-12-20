package com.example.engine

import com.example.domain.model.AnalysisMode
import com.example.domain.model.CatalogTopic
import com.example.domain.model.ContentPatternCategory
import com.example.domain.model.E5InputPrefix
import com.example.domain.model.EngineRuntimeTelemetry
import com.example.domain.model.FeedPost
import com.example.domain.model.FeedPriorityBucket
import com.example.domain.model.FilterAction
import com.example.domain.model.FilteringConfig
import com.example.domain.model.FilteringPhase
import com.example.domain.model.PostFilterDecision
import com.example.domain.model.RepetitionClassification
import com.example.domain.model.TopicOverride
import com.example.domain.model.TopicWave
import com.example.domain.model.WaveTimelinePoint
import com.example.domain.model.WaveTopicCatalog
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.util.concurrent.locks.ReentrantReadWriteLock
import kotlin.concurrent.read
import kotlin.concurrent.write
import kotlin.math.min

/**
 * Core on-device semantic topic clustering and adaptive rate-limiting engine.
 *
 * Guarantees:
 * - Bounded local memory (LRU caches, no raw post archives).
 * - Deduplicates already-seen post IDs so scrolling backward never double-counts.
 * - Independent state, exposure counter, and cooldown per discovered topic.
 * - Conservative thresholds: insufficient confidence or errors always allow content normally.
 */
class WaveFilteringEngine(
    private var embedder: SemanticEmbedder,
    private val nowProvider: () -> Long = { System.currentTimeMillis() }
) {
    companion object {
        private const val MAX_SEEN_POSTS = 500
        private const val MAX_CLUSTERS = 80
        private const val MAX_CLUSTER_TOKENS = 64
        private const val MIN_TEXT_LENGTH_FOR_ANALYSIS = 10
        private const val DEFAULT_TEMP_ALLOW_MINUTES = 30L
        const val AFFINITY_BOOST_THRESHOLD = 0.35f
        private const val E5_TOPIC_SIMILARITY_THRESHOLD = 0.72f
        private const val LITE_TOPIC_SIMILARITY_THRESHOLD = 0.78f
        private const val LITE_WAVE_CLUSTER_SIMILARITY_THRESHOLD = 0.90f
        private const val TOPIC_CONFIDENCE_MARGIN = 0.05f

        private val _latestRuleSignatureFlow = MutableStateFlow(0)
        val latestRuleSignatureFlow: StateFlow<Int> = _latestRuleSignatureFlow.asStateFlow()
    }

    /**
     * Result of classifying a single post's text/OCR against [WaveTopicCatalog].
     */
    data class TopicClassification(
        val topic: CatalogTopic,
        val combinedScore: Float,
        val semanticScore: Float,
        val keywordHits: Int
    )

    private data class CachedDecision(
        val configSignature: Int,
        val decision: PostFilterDecision
    )

    private class InternalCluster(
        val id: String,
        var title: String,
        val category: ContentPatternCategory,
        val frameKey: String?,
        var centroid: FloatArray,
        val fingerprints: LinkedHashSet<Long> = LinkedHashSet(),
        val imageHashes: LinkedHashSet<Long> = LinkedHashSet(),
        val recentTokens: LinkedHashSet<String> = LinkedHashSet(),
        var phase: FilteringPhase = FilteringPhase.NORMAL,
        var detectionReason: String = "موضوع مرصود محليًا أثناء التصفح",
        var similarPostCount: Int = 0,
        var collapsedCount: Int = 0,
        var firstDetectedAtMs: Long = 0L,
        var phaseEnteredAtMs: Long = 0L,
        var lastSeenAtMs: Long = 0L,
        var lastAllowedAtMs: Long = 0L,
        var reducedStepCounter: Int = 0,
        var recoveryStepCounter: Int = 0,
        var overrideState: TopicOverride = TopicOverride.NONE,
        var temporaryAllowUntilMs: Long = 0L,
        var customCooldownMinutes: Int? = null,
        var isEnded: Boolean = false,
        val timeline: MutableList<WaveTimelinePoint> = mutableListOf()
    ) {
        fun effectiveCooldownMinutes(defaultCooldownMinutes: Int): Int =
            customCooldownMinutes ?: defaultCooldownMinutes

        fun toTopicWave(): TopicWave = TopicWave(
            id = id,
            title = title,
            category = category,
            phase = phase,
            detectionReason = detectionReason,
            similarPostCount = similarPostCount,
            collapsedCount = collapsedCount,
            firstDetectedAtMs = firstDetectedAtMs,
            phaseEnteredAtMs = phaseEnteredAtMs,
            lastSeenAtMs = lastSeenAtMs,
            lastAllowedAtMs = lastAllowedAtMs,
            overrideState = overrideState,
            temporaryAllowUntilMs = temporaryAllowUntilMs,
            customCooldownMinutes = customCooldownMinutes,
            timeline = timeline.toList(),
            isEnded = isEnded
        )
    }

    private val stateMutex = Mutex()
    private val embedderLock = ReentrantReadWriteLock()
    @Volatile
    private var prototypeEmbeddingsCache: Map<String, FloatArray>? = null
    private val clusters = LinkedHashMap<String, InternalCluster>()
    private val seenDecisions = object : LinkedHashMap<String, CachedDecision>(128, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, CachedDecision>?): Boolean {
            return size > MAX_SEEN_POSTS
        }
    }
    private val seenPostIds = object : LinkedHashMap<String, Boolean>(256, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, Boolean>?): Boolean {
            return size > MAX_SEEN_POSTS * 2
        }
    }
    private val rollingWindowTopicIds = ArrayDeque<String>()

    private var totalAnalyzedUnique = 0
    private var totalCollapsed = 0
    private var lastErrorMessage: String? = null
    private var clusterSequence = 0

    private val _wavesFlow = MutableStateFlow<List<TopicWave>>(emptyList())
    val wavesFlow: StateFlow<List<TopicWave>> = _wavesFlow.asStateFlow()

    private val _statsFlow = MutableStateFlow(EngineSessionStats())
    val statsFlow: StateFlow<EngineSessionStats> = _statsFlow.asStateFlow()

    data class EngineSessionStats(
        val analyzedPosts: Int = 0,
        val collapsedPosts: Int = 0,
        val activeWavesCount: Int = 0,
        val repetitionIntensity: Float = 0f,
        val lastError: String? = null
    )

    fun swapEmbedder(newEmbedder: SemanticEmbedder) {
        embedderLock.write {
            prototypeEmbeddingsCache = null
            embedder.close()
            embedder = newEmbedder
        }
    }

    /**
     * Classifies raw post text (never author name) against the built-in Arabic/English
     * [WaveTopicCatalog] using hybrid semantic cosine similarity + normalized keyword matching.
     * Safe to call even when the ONNX model is unloaded (falls back to keyword matching).
     */
    fun classifyCatalogTopic(rawText: String, precomputedEmbedding: FloatArray? = null): TopicClassification? {
        if (rawText.isBlank()) return null
        val normalized = ArabicTextNormalizer.normalizeWithFranco(rawText)
        val rawWords = normalized.split(' ').filter { it.isNotEmpty() }.toHashSet()
        val stemmedTokens = ArabicTextNormalizer.tokenize(rawText).toHashSet()

        val embeddingForSemantic: FloatArray = if (precomputedEmbedding != null && precomputedEmbedding.isNotEmpty()) {
            precomputedEmbedding
        } else {
            embedderLock.read {
                val vec = runCatching { embedder.analyze(rawText, E5InputPrefix.PASSAGE) }.getOrNull()
                if (vec != null && vec.analysisMode != AnalysisMode.UNAVAILABLE && vec.embedding.isNotEmpty()) {
                    vec.embedding
                } else {
                    FloatArray(0)
                }
            }
        }

        val hasSemantic = embeddingForSemantic.isNotEmpty()
        val prototypes = if (hasSemantic) ensurePrototypeEmbeddings() else emptyMap()
        val isRealOnnx = hasSemantic && embedderLock.read { embedder.isOnnxModelLoaded }
        val isFullE5 = isRealOnnx && embedderLock.read {
            val name = embedder.backendDisplayName
            !name.contains("Lite", ignoreCase = true) && !name.contains("اختباري")
        }
        val semanticThreshold = if (isFullE5) {
            E5_TOPIC_SIMILARITY_THRESHOLD
        } else {
            LITE_TOPIC_SIMILARITY_THRESHOLD
        }

        val scored = ArrayList<TopicClassification>(WaveTopicCatalog.all.size)
        for (topic in WaveTopicCatalog.all) {
            val kwHits = countNormalizedKeywordHits(normalized, rawWords, stemmedTokens, topic.keywords)
            val protoVec = prototypes[topic.id]
            val sim = if (hasSemantic && protoVec != null && protoVec.isNotEmpty()) {
                cosineSimilarity(embeddingForSemantic, protoVec).coerceAtLeast(0f)
            } else {
                0f
            }

            // Combine unique whole-word keyword evidence with semantic similarity without clamping ties.
            val kwScore = when {
                kwHits >= 4 -> 1.15f
                kwHits == 3 -> 1.00f
                kwHits == 2 -> 0.85f
                kwHits == 1 -> 0.65f
                else -> 0f
            }
            val combined = when {
                isRealOnnx && kwHits > 0 -> (0.35f * sim) + kwScore
                isRealOnnx -> sim
                kwHits > 0 -> kwScore + (sim * 0.25f)
                else -> 0f
            }

            scored.add(
                TopicClassification(
                    topic = topic,
                    combinedScore = combined,
                    semanticScore = sim,
                    keywordHits = kwHits
                )
            )
        }

        if (scored.isEmpty()) return null
        // Prefer strictly stronger unique keyword evidence first (prevents index-0 POLITICS bias on ties
        // and prevents a single passing word from beating a multi-keyword COMEDY/TECH/SPORTS post).
        scored.sortWith(
            compareByDescending<TopicClassification> { it.keywordHits }
                .thenByDescending { it.combinedScore }
                .thenByDescending { it.semanticScore }
        )
        val best = scored[0]
        val secondBest = scored.getOrNull(1)

        // Conservative fail-open rule: prevent false positives from a single passing word in long posts
        // or from ties against another topic (e.g. a joke mentioning "الحكومة" or "وزير").
        val secondKwHits = secondBest?.keywordHits ?: 0
        val qualifies = when {
            best.keywordHits >= 2 -> true
            best.keywordHits == 1 && best.keywordHits > secondKwHits && (
                !isRealOnnx ||
                    best.semanticScore >= 0.35f ||
                    rawWords.size <= 12
                ) -> true
            best.keywordHits == 0 &&
                isRealOnnx &&
                best.semanticScore >= semanticThreshold &&
                (secondBest == null || (best.semanticScore - secondBest.semanticScore) >= TOPIC_CONFIDENCE_MARGIN) -> true
            else -> false
        }
        return if (qualifies) best else null
    }

    private fun ensurePrototypeEmbeddings(): Map<String, FloatArray> {
        prototypeEmbeddingsCache?.let { return it }
        return embedderLock.read {
            prototypeEmbeddingsCache?.let { return@read it }
            val built = LinkedHashMap<String, FloatArray>(WaveTopicCatalog.all.size)
            for (topic in WaveTopicCatalog.all) {
                val vec = runCatching {
                    embedder.analyze(topic.prototypeText, E5InputPrefix.QUERY)
                }.getOrNull()
                if (vec != null && vec.analysisMode != AnalysisMode.UNAVAILABLE && vec.embedding.isNotEmpty()) {
                    built[topic.id] = vec.embedding
                }
            }
            if (built.isNotEmpty()) {
                prototypeEmbeddingsCache = built
            }
            built
        }
    }

    private fun matchesWholeWordOrPhrase(
        normalizedText: String,
        rawWords: Set<String>,
        stemmedTokens: Set<String>,
        rawKeyword: String
    ): Boolean {
        val normKw = ArabicTextNormalizer.normalizeWithFranco(rawKeyword)
        if (normKw.isEmpty()) return false
        if (normKw.contains(' ')) {
            return " $normalizedText ".contains(" $normKw ")
        }
        if (normKw in rawWords || normKw in stemmedTokens) return true
        val stemmedKw = ArabicTextNormalizer.tokenize(rawKeyword).firstOrNull()
        return stemmedKw != null && (stemmedKw in stemmedTokens || stemmedKw in rawWords)
    }

    private fun findMatchedCustomKeyword(rawText: String, keywords: Set<String>): String? {
        if (keywords.isEmpty() || rawText.isBlank()) return null
        val normalized = ArabicTextNormalizer.normalizeWithFranco(rawText)
        val rawWords = normalized.split(' ').filter { it.isNotEmpty() }.toHashSet()
        val stemmedTokens = ArabicTextNormalizer.tokenize(rawText).toHashSet()
        for (kw in keywords) {
            val trimmed = kw.trim()
            if (trimmed.isEmpty()) continue
            if (matchesWholeWordOrPhrase(normalized, rawWords, stemmedTokens, trimmed)) {
                return trimmed
            }
        }
        return null
    }

    private fun countNormalizedKeywordHits(
        normalizedText: String,
        rawWords: Set<String>,
        stemmedTokens: Set<String>,
        keywords: Set<String>
    ): Int {
        if (keywords.isEmpty()) return 0
        // Deduplicate normalized spelling variants (e.g. "حكومة" & "حكومه" -> single hit)
        val uniqueHits = HashSet<String>()
        for (kw in keywords) {
            val normKw = ArabicTextNormalizer.normalizeWithFranco(kw)
            if (normKw.isEmpty() || normKw in uniqueHits) continue
            if (matchesWholeWordOrPhrase(normalizedText, rawWords, stemmedTokens, kw)) {
                uniqueHits.add(normKw)
            }
        }
        return uniqueHits.size
    }

    private fun configRuleSignature(config: FilteringConfig): Int {
        var h = config.filteringEnabled.hashCode()
        h = 31 * h + config.blockedTopicIds.hashCode()
        h = 31 * h + config.blockedKeywords.hashCode()
        h = 31 * h + config.preferredTopicIds.hashCode()
        h = 31 * h + config.preferredKeywords.hashCode()
        h = 31 * h + config.focusOnlyOnInterests.hashCode()
        h = 31 * h + config.topicAffinityScores.hashCode()
        h = 31 * h + config.excludedTopicIds.hashCode()
        h = 31 * h + config.filterTextAndImages.hashCode()
        h = 31 * h + config.filterContentPatterns.hashCode()
        h = 31 * h + config.similarityThreshold.hashCode()
        return h
    }

    private fun markPostAnalyzedLocked(postId: String): Boolean {
        if (postId in seenPostIds) return false
        seenPostIds[postId] = true
        totalAnalyzedUnique++
        return true
    }

    fun isUsingOnnxModel(): Boolean = embedderLock.read { embedder.isOnnxModelLoaded }

    fun activeBackendName(): String = embedderLock.read { embedder.backendDisplayName }

    fun currentEmbedder(): SemanticEmbedder = embedderLock.read { embedder }

    fun runtimeTelemetry(): EngineRuntimeTelemetry = embedderLock.read { embedder.runtimeTelemetry() }

    /**
     * Non-blocking coroutine evaluation of a single candidate post using [Mutex] + [StateFlow].
     *
     * Runs Arabic text normalization and ONNX Runtime inference on [Dispatchers.Default] completely
     * OUTSIDE [stateMutex] (using [embedderLock] read-lock) so UI threads never block and concurrent
     * evaluations never contend on a long-held monitor, while guaranteeing zero double-counting.
     *
     * Never throws; any unexpected error falls back to ALLOW_ON_ERROR.
     */
    suspend fun evaluateAsync(post: FeedPost, config: FilteringConfig): PostFilterDecision =
        withContext(Dispatchers.Default) {
            // 1. Fast non-blocking mutex cache / pause check (< 0.1ms)
            val ruleSig = configRuleSignature(config)
            _latestRuleSignatureFlow.value = ruleSig
            val initialNow = nowProvider()
            val fastHit = stateMutex.withLock {
                val cached = lookupCachedDecisionLocked(post.id, config, ruleSig, initialNow)
                if (cached != null) return@withLock cached
                if (!config.filteringEnabled) return@withLock buildPausedDecision(post.id)
                null
            }
            if (fastHit != null) return@withContext fastHit

            // 2. Lock-free text preparation — STRICTLY post.text + optional post.ocrText (NEVER post.author!)
            val combinedText = buildString {
                append(post.text.trim())
                if (config.filterTextAndImages && post.ocrText.isNotBlank()) {
                    if (isNotEmpty()) append(' ')
                    append(post.ocrText.trim())
                }
            }
            val hasImageHash = config.filterTextAndImages && post.imagePerceptualHash != null

            if (combinedText.length < MIN_TEXT_LENGTH_FOR_ANALYSIS && !hasImageHash) {
                return@withContext stateMutex.withLock {
                    val now = nowProvider()
                    val recheck = lookupCachedDecisionLocked(post.id, config, ruleSig, now)
                    if (recheck != null) return@withLock recheck
                    if (!config.filteringEnabled) return@withLock buildPausedDecision(post.id)

                    markPostAnalyzedLocked(post.id)
                    val decision = PostFilterDecision(
                        postId = post.id,
                        topicId = null,
                        topicTitle = null,
                        action = FilterAction.ALLOW,
                        classification = RepetitionClassification.LOW_CONFIDENCE,
                        similarityScore = 0f,
                        noveltyScore = 1f,
                        phase = FilteringPhase.NORMAL,
                        reason = "محتوى قصير — يعرض بشكل طبيعي"
                    )
                    seenDecisions[post.id] = CachedDecision(ruleSig, decision)
                    publishStateLocked(config)
                    decision
                }
            }

            // 3. Heavy work (fingerprinting + local ONNX/semantic inference) OUTSIDE stateMutex
            val fingerprint: Long
            val vectorInfo: SemanticAnalysisVector
            try {
                fingerprint = ArabicTextNormalizer.contentFingerprint(combinedText)
                vectorInfo = embedderLock.read { embedder.analyze(combinedText) }
            } catch (_: Throwable) {
                return@withContext stateMutex.withLock {
                    buildAndRecordErrorDecisionLocked(post.id, config)
                }
            }

            val isSemanticUnavailable = vectorInfo.analysisMode == AnalysisMode.UNAVAILABLE ||
                vectorInfo.embedding.isEmpty()

            // 3A. Hybrid Per-Post Personal Feed Classification (works with ONNX + offline keywords)
            val precomputedVec = if (isSemanticUnavailable) null else vectorInfo.embedding
            val catalogMatch = try {
                classifyCatalogTopic(combinedText, precomputedVec)
            } catch (_: Throwable) {
                null
            }
            val matchedBlockedKw = findMatchedCustomKeyword(combinedText, config.blockedKeywords)
            val matchedPreferredKw = findMatchedCustomKeyword(combinedText, config.preferredKeywords)

            val personalDecision = evaluatePersonalFeedRules(
                postId = post.id,
                catalogMatch = catalogMatch,
                matchedBlockedKw = matchedBlockedKw,
                matchedPreferredKw = matchedPreferredKw,
                config = config
            )
            if (personalDecision != null) {
                return@withContext stateMutex.withLock {
                    val now = nowProvider()
                    val recheck = lookupCachedDecisionLocked(post.id, config, ruleSig, now)
                    if (recheck != null) return@withLock recheck
                    if (!config.filteringEnabled) return@withLock buildPausedDecision(post.id)

                    val isNewPost = markPostAnalyzedLocked(post.id)
                    if (isNewPost && personalDecision.action == FilterAction.COLLAPSE) {
                        totalCollapsed++
                    }
                    seenDecisions[post.id] = CachedDecision(ruleSig, personalDecision)
                    publishStateLocked(config)
                    personalDecision
                }
            }

            // 3B. Strict Unavailable Guard: when full Multilingual E5 ONNX is not loaded/failed,
            // pause semantic wave clustering cleanly (or softly fold if focusOnlyOnInterests is active).
            if (isSemanticUnavailable) {
                return@withContext stateMutex.withLock {
                    val reason = vectorInfo.failureReason
                        ?: "التحليل الدلالي متوقف — نموذج Multilingual E5 Small INT8 غير محمّل"
                    lastErrorMessage = reason
                    val isFocusFold = config.focusOnlyOnInterests
                    val isNewPost = markPostAnalyzedLocked(post.id)
                    if (isNewPost && isFocusFold) {
                        totalCollapsed++
                    }
                    val decision = PostFilterDecision(
                        postId = post.id,
                        topicId = catalogMatch?.topic?.id,
                        topicTitle = catalogMatch?.topic?.arabicLabel,
                        action = if (isFocusFold) FilterAction.COLLAPSE else FilterAction.ALLOW_ON_ERROR,
                        classification = RepetitionClassification.LOW_CONFIDENCE,
                        similarityScore = catalogMatch?.combinedScore ?: 0f,
                        noveltyScore = 1f,
                        phase = FilteringPhase.NORMAL,
                        reason = if (isFocusFold) "أُخفي مؤقتًا — خارج وضع «اهتماماتي فقط»" else reason,
                        priorityBucket = FeedPriorityBucket.NORMAL,
                        priorityScore = if (isFocusFold) -0.5f else 0f,
                        matchedCatalogTopicId = catalogMatch?.topic?.id,
                        matchedCatalogTopicLabel = catalogMatch?.topic?.arabicLabel
                    )
                    seenDecisions[post.id] = CachedDecision(ruleSig, decision)
                    publishStateLocked(config)
                    decision
                }
            }

            // 4. Fast non-blocking mutex state update & StateFlow publish (< 1ms)
            stateMutex.withLock {
                val now = nowProvider()
                val recheck = lookupCachedDecisionLocked(post.id, config, ruleSig, now)
                if (recheck != null) return@withLock recheck
                if (!config.filteringEnabled) return@withLock buildPausedDecision(post.id)

                try {
                    applyClusterAndStateLocked(
                        post = post,
                        combinedText = combinedText,
                        hasImageHash = hasImageHash,
                        fingerprint = fingerprint,
                        vectorInfo = vectorInfo,
                        catalogMatch = catalogMatch,
                        ruleSig = ruleSig,
                        config = config,
                        now = now
                    )
                } catch (_: Throwable) {
                    buildAndRecordErrorDecisionLocked(post.id, config)
                }
            }
        }

    /**
     * Synchronous bridge strictly for non-UI background callers (such as WebView's JavaBridge thread
     * or JVM unit tests). Coroutine callers should always prefer [evaluateAsync].
     */
    fun evaluate(post: FeedPost, config: FilteringConfig): PostFilterDecision =
        runBlocking(Dispatchers.Default) { evaluateAsync(post, config) }

    /**
     * Evaluates strict per-post priority rules 1 (BLOCKED_TOPIC) and 2 (BOOSTED_INTEREST).
     * Returns null when the post should continue into wave clustering (priority 3) / NORMAL (priority 4).
     */
    private fun evaluatePersonalFeedRules(
        postId: String,
        catalogMatch: TopicClassification?,
        matchedBlockedKw: String?,
        matchedPreferredKw: String?,
        config: FilteringConfig
    ): PostFilterDecision? {
        val topicId = catalogMatch?.topic?.id
        val topicLabel = catalogMatch?.topic?.arabicLabel

        // Priority 1: BLOCKED_TOPIC (never blocks the author — only this post!)
        if (topicId != null && topicId in config.blockedTopicIds) {
            return PostFilterDecision(
                postId = postId,
                topicId = topicId,
                topicTitle = topicLabel,
                action = FilterAction.COLLAPSE,
                classification = RepetitionClassification.REPEATED_TOPIC,
                similarityScore = catalogMatch.combinedScore,
                noveltyScore = 0f,
                phase = FilteringPhase.LIMITED,
                reason = "أُخفي منشور ($topicLabel) — باقي منشورات الكاتب ما زالت ظاهرة",
                priorityBucket = FeedPriorityBucket.BLOCKED_TOPIC,
                priorityScore = -1.0f,
                matchedCatalogTopicId = topicId,
                matchedCatalogTopicLabel = topicLabel
            )
        }
        if (matchedBlockedKw != null) {
            return PostFilterDecision(
                postId = postId,
                topicId = topicId,
                topicTitle = topicLabel ?: matchedBlockedKw,
                action = FilterAction.COLLAPSE,
                classification = RepetitionClassification.REPEATED_TOPIC,
                similarityScore = 1.0f,
                noveltyScore = 0f,
                phase = FilteringPhase.LIMITED,
                reason = "أُخفي منشور (كلمة محظورة: $matchedBlockedKw) — باقي منشورات الكاتب ما زالت ظاهرة",
                priorityBucket = FeedPriorityBucket.BLOCKED_TOPIC,
                priorityScore = -1.0f,
                matchedCatalogTopicId = topicId,
                matchedCatalogTopicLabel = topicLabel
            )
        }

        // Priority 2: BOOSTED_INTEREST (preferred topic / keyword / high local affinity score)
        val affinity = if (topicId != null) config.topicAffinityScores[topicId] ?: 0f else 0f
        val isPreferredTopic = topicId != null && topicId in config.preferredTopicIds
        val isHighAffinity = topicId != null && affinity >= AFFINITY_BOOST_THRESHOLD
        if (isPreferredTopic || matchedPreferredKw != null || isHighAffinity) {
            val baseBoost = when {
                isPreferredTopic -> 1.0f
                matchedPreferredKw != null -> 0.9f
                else -> 0.6f
            }
            val score = (baseBoost + affinity.coerceAtLeast(0f)).coerceAtMost(3.0f)
            val reasonLabel = when {
                isPreferredTopic && topicLabel != null -> "من اهتماماتك ($topicLabel)"
                matchedPreferredKw != null -> "من اهتماماتك ($matchedPreferredKw)"
                topicLabel != null -> "من اهتماماتك ($topicLabel)"
                else -> "من اهتماماتك"
            }
            return PostFilterDecision(
                postId = postId,
                topicId = topicId,
                topicTitle = topicLabel,
                action = FilterAction.ALLOW,
                classification = RepetitionClassification.DISTINCT_TOPIC,
                similarityScore = catalogMatch?.combinedScore ?: 1.0f,
                noveltyScore = 1.0f,
                phase = FilteringPhase.NORMAL,
                reason = reasonLabel,
                priorityBucket = FeedPriorityBucket.BOOSTED_INTEREST,
                priorityScore = score,
                matchedCatalogTopicId = topicId,
                matchedCatalogTopicLabel = topicLabel
            )
        }
        return null
    }

    private fun lookupCachedDecisionLocked(
        postId: String,
        config: FilteringConfig,
        ruleSig: Int,
        now: Long
    ): PostFilterDecision? {
        val cachedEntry = seenDecisions[postId] ?: return null
        if (cachedEntry.configSignature != ruleSig) return null
        val cached = cachedEntry.decision
        if (!config.filteringEnabled) {
            return cached.copy(action = FilterAction.BYPASS_PAUSED, reason = "الفلترة متوقفة مؤقتًا")
        }
        val cluster = cached.topicId?.let { clusters[it] }
        if (cluster != null && isClusterOverridden(cluster, config, now)) {
            return cached.copy(action = FilterAction.BYPASS_OVERRIDDEN, reason = "تم السماح بهذا الموضوع")
        }
        return cached
    }

    private fun buildPausedDecision(postId: String): PostFilterDecision = PostFilterDecision(
        postId = postId,
        topicId = null,
        topicTitle = null,
        action = FilterAction.BYPASS_PAUSED,
        classification = RepetitionClassification.DISTINCT_TOPIC,
        similarityScore = 0f,
        noveltyScore = 1f,
        phase = FilteringPhase.NORMAL,
        reason = "الفلترة الذكية متوقفة مؤقتًا"
    )

    private fun buildAndRecordErrorDecisionLocked(
        postId: String,
        config: FilteringConfig
    ): PostFilterDecision {
        lastErrorMessage = "تعذر تحليل أحد المنشورات محليًا — تم عرضه بشكل طبيعي"
        publishStateLocked(config)
        return PostFilterDecision(
            postId = postId,
            topicId = null,
            topicTitle = null,
            action = FilterAction.ALLOW_ON_ERROR,
            classification = RepetitionClassification.LOW_CONFIDENCE,
            similarityScore = 0f,
            noveltyScore = 1f,
            phase = FilteringPhase.NORMAL,
            reason = lastErrorMessage ?: "عرض طبيعي عند تعذر التحليل"
        )
    }

    private fun applyClusterAndStateLocked(
        post: FeedPost,
        combinedText: String,
        hasImageHash: Boolean,
        fingerprint: Long,
        vectorInfo: SemanticAnalysisVector,
        catalogMatch: TopicClassification?,
        ruleSig: Int,
        config: FilteringConfig,
        now: Long
    ): PostFilterDecision {
        val isLiteOnnx = embedderLock.read {
            embedder.isOnnxModelLoaded &&
                (embedder.backendDisplayName.contains("Lite", ignoreCase = true) ||
                    embedder.backendDisplayName.contains("اختباري"))
        }

        // Find best matching existing cluster
        var matchedCluster: InternalCluster? = null
        var bestSimilarity = 0f
        var isExactDuplicate = false

        for (cluster in clusters.values) {
            // Check exact text duplicate
            if (combinedText.length >= MIN_TEXT_LENGTH_FOR_ANALYSIS && fingerprint in cluster.fingerprints) {
                matchedCluster = cluster
                bestSimilarity = 1.0f
                isExactDuplicate = true
                break
            }
            // Check perceptual image duplicate / near-duplicate
            if (hasImageHash && post.imagePerceptualHash != null) {
                val nearImg = cluster.imageHashes.any { existingHash ->
                    PerceptualHasher.isNearDuplicate(existingHash, post.imagePerceptualHash)
                }
                if (nearImg) {
                    matchedCluster = cluster
                    bestSimilarity = 0.96f
                    isExactDuplicate = true
                    break
                }
            }
            // Frame incompatibility guard: distinct semantic frames (e.g., AI jobs vs Angular AI tutorial) never merge
            if (vectorInfo.dominantFrameKey != null &&
                cluster.frameKey != null &&
                vectorInfo.dominantFrameKey != cluster.frameKey
            ) {
                continue
            }

            // Lite ONNX guard: require at least 1 shared normalized non-stopword lexical token
            // before merging two posts into the same repetitive wave cluster.
            if (isLiteOnnx && vectorInfo.tokens.none { it in cluster.recentTokens }) {
                continue
            }

            val sim = cosineSimilarity(vectorInfo.embedding, cluster.centroid)
            if (sim > bestSimilarity) {
                bestSimilarity = sim
                matchedCluster = cluster
            }
        }

        // Conservative threshold check: only attach to an existing cluster if confident
        val baseThreshold = config.similarityThreshold.coerceIn(0.60f, 0.92f)
        val threshold = if (isLiteOnnx) {
            maxOf(baseThreshold, LITE_WAVE_CLUSTER_SIMILARITY_THRESHOLD)
        } else {
            baseThreshold
        }
        val confidentMatch = matchedCluster != null && (isExactDuplicate || bestSimilarity >= threshold)

        val cluster: InternalCluster
        val classification: RepetitionClassification
        val noveltyScore: Float

        if (confidentMatch && matchedCluster != null) {
            cluster = matchedCluster
            noveltyScore = if (isExactDuplicate) 0f else computeNoveltyScore(vectorInfo.tokens, cluster.recentTokens)
            classification = when {
                isExactDuplicate -> RepetitionClassification.EXACT_DUPLICATE
                noveltyScore >= 0.52f && bestSimilarity < 0.93f -> RepetitionClassification.NEW_INFORMATION_IN_TOPIC
                cluster.category == ContentPatternCategory.ACHIEVEMENT ||
                    cluster.category == ContentPatternCategory.MEME -> RepetitionClassification.REPEATED_CATEGORY
                bestSimilarity >= 0.84f && noveltyScore < 0.35f -> RepetitionClassification.SEMANTIC_REPETITION
                else -> RepetitionClassification.REPEATED_TOPIC
            }
            // Smoothly update cluster centroid (bounded EMA)
            if (!isExactDuplicate) {
                updateCentroid(cluster, vectorInfo.embedding)
            }
        } else {
            // Create a new independent topic cluster
            cluster = createNewCluster(vectorInfo, now)
            noveltyScore = 1.0f
            classification = if (bestSimilarity >= threshold - 0.10f) {
                RepetitionClassification.LOW_CONFIDENCE
            } else {
                RepetitionClassification.DISTINCT_TOPIC
            }
        }

        // Record bounded fingerprints & tokens (never storing raw text!)
        if (combinedText.length >= MIN_TEXT_LENGTH_FOR_ANALYSIS) {
            addBounded(cluster.fingerprints, fingerprint, 50)
        }
        if (hasImageHash && post.imagePerceptualHash != null) {
            addBounded(cluster.imageHashes, post.imagePerceptualHash, 40)
        }
        for (tok in vectorInfo.tokens) {
            addBounded(cluster.recentTokens, tok, MAX_CLUSTER_TOKENS)
        }

        // Update rolling window of unique posts
        val isNewPost = markPostAnalyzedLocked(post.id)
        cluster.similarPostCount++
        cluster.lastSeenAtMs = now
        pushToRollingWindow(cluster.id, config.rollingWindowSize.coerceIn(5, 25))

        // Check recovery on OTHER active waves whose density has subsided in the rolling window
        evaluatePassiveRecoveryForOtherWaves(cluster.id, config, now)

        val matchedCatId = catalogMatch?.topic?.id
        val matchedCatLabel = catalogMatch?.topic?.arabicLabel
        val focusSoftFold = config.focusOnlyOnInterests

        // Respect content-pattern toggle (e.g., achievements or memes)
        val isPatternCategory = cluster.category == ContentPatternCategory.ACHIEVEMENT ||
            cluster.category == ContentPatternCategory.MEME
        if (isPatternCategory && !config.filterContentPatterns) {
            cluster.lastAllowedAtMs = now
            val decision = PostFilterDecision(
                postId = post.id,
                topicId = cluster.id,
                topicTitle = cluster.title,
                action = if (focusSoftFold) FilterAction.COLLAPSE else FilterAction.ALLOW,
                classification = classification,
                similarityScore = bestSimilarity,
                noveltyScore = noveltyScore,
                phase = FilteringPhase.NORMAL,
                reason = if (focusSoftFold) "أُخفي مؤقتًا — خارج وضع «اهتماماتي فقط»" else "فلترة أنماط المحتوى غير مفعّلة",
                priorityBucket = FeedPriorityBucket.NORMAL,
                priorityScore = if (focusSoftFold) -0.5f else 0f,
                matchedCatalogTopicId = matchedCatId,
                matchedCatalogTopicLabel = matchedCatLabel
            )
            if (isNewPost && focusSoftFold) totalCollapsed++
            seenDecisions[post.id] = CachedDecision(ruleSig, decision)
            publishStateLocked(config)
            return decision
        }

        // Check per-topic user overrides (excluded / temporarily allowed)
        if (isClusterOverridden(cluster, config, now)) {
            cluster.lastAllowedAtMs = now
            val decision = PostFilterDecision(
                postId = post.id,
                topicId = cluster.id,
                topicTitle = cluster.title,
                action = FilterAction.BYPASS_OVERRIDDEN,
                classification = classification,
                similarityScore = bestSimilarity,
                noveltyScore = noveltyScore,
                phase = cluster.phase,
                reason = if (cluster.overrideState == TopicOverride.EXCLUDED || cluster.id in config.excludedTopicIds) {
                    "الموضوع مستثنى من الفلترة"
                } else {
                    "تم السماح بهذا الموضوع مؤقتًا"
                },
                priorityBucket = FeedPriorityBucket.NORMAL,
                priorityScore = 0f,
                matchedCatalogTopicId = matchedCatId,
                matchedCatalogTopicLabel = matchedCatLabel
            )
            seenDecisions[post.id] = CachedDecision(ruleSig, decision)
            publishStateLocked(config)
            return decision
        }

        // Evaluate 4-stage adaptive filtering state machine for this cluster
        val recentDensity = rollingWindowTopicIds.count { it == cluster.id }
        val rawAction = applyStateMachine(cluster, recentDensity, classification, noveltyScore, config, now)

        val isWaveFold = rawAction == FilterAction.COLLAPSE
        val action = if (!isWaveFold && focusSoftFold && rawAction == FilterAction.ALLOW) {
            FilterAction.COLLAPSE
        } else {
            rawAction
        }

        if (action == FilterAction.COLLAPSE) {
            if (isWaveFold) cluster.collapsedCount++
            if (isNewPost) totalCollapsed++
        } else if (action == FilterAction.ALLOW || action == FilterAction.ALLOW_REPRESENTATIVE) {
            cluster.lastAllowedAtMs = now
        }

        val reason = if (!isWaveFold && focusSoftFold && action == FilterAction.COLLAPSE) {
            "أُخفي مؤقتًا — خارج وضع «اهتماماتي فقط»"
        } else {
            buildDecisionReason(cluster, action, classification, config)
        }
        val bucket = if (isWaveFold) FeedPriorityBucket.FOLDED_WAVE else FeedPriorityBucket.NORMAL
        val pScore = when {
            isWaveFold -> -0.6f
            action == FilterAction.COLLAPSE -> -0.5f
            else -> 0f
        }
        val decision = PostFilterDecision(
            postId = post.id,
            topicId = cluster.id,
            topicTitle = cluster.title,
            action = action,
            classification = classification,
            similarityScore = bestSimilarity,
            noveltyScore = noveltyScore,
            phase = cluster.phase,
            reason = reason,
            priorityBucket = bucket,
            priorityScore = pScore,
            matchedCatalogTopicId = matchedCatId,
            matchedCatalogTopicLabel = matchedCatLabel
        )
        seenDecisions[post.id] = CachedDecision(ruleSig, decision)
        lastErrorMessage = null
        publishStateLocked(config)
        return decision
    }

    private fun applyStateMachine(
        cluster: InternalCluster,
        recentDensity: Int,
        classification: RepetitionClassification,
        noveltyScore: Float,
        config: FilteringConfig,
        now: Long
    ): FilterAction {
        val triggerCount = config.triggerCountInWindow.coerceIn(2, config.rollingWindowSize)
        val reducedDurationMs = config.reducedDurationMinutes.coerceAtLeast(1) * 60_000L
        val cooldownMs = cluster.effectiveCooldownMinutes(config.limitedCooldownMinutes).coerceAtLeast(1) * 60_000L

        when (cluster.phase) {
            FilteringPhase.NORMAL -> {
                if (recentDensity >= triggerCount) {
                    cluster.isEnded = false
                    transitionPhase(
                        cluster = cluster,
                        newPhase = FilteringPhase.REDUCED,
                        now = now,
                        description = "اكتشاف كثافة متكررة ($recentDensity من آخر ${config.rollingWindowSize} منشورات) — بدء التقليل التدريجي"
                    )
                    cluster.detectionReason = "ظهور $recentDensity منشورات متشابهة ضمن آخر ${config.rollingWindowSize} منشورات"
                    cluster.reducedStepCounter = 1
                    // First post that triggers the wave is collapsed (2/3 reduction starts smoothly)
                    return FilterAction.COLLAPSE
                }
                return FilterAction.ALLOW
            }

            FilteringPhase.REDUCED -> {
                // Check if wave subsided
                if (recentDensity <= 1 && cluster.similarPostCount > triggerCount) {
                    transitionPhase(
                        cluster = cluster,
                        newPhase = FilteringPhase.RECOVERY,
                        now = now,
                        description = "تراجع كثافة التكرار — بدء التعافي التدريجي"
                    )
                    cluster.recoveryStepCounter = 1
                    return FilterAction.ALLOW
                }

                // Escalate to LIMITED if repetition persists after reducedDurationMinutes (default 10 min)
                val elapsedInReduced = now - cluster.phaseEnteredAtMs
                if (elapsedInReduced >= reducedDurationMs && recentDensity >= 2) {
                    transitionPhase(
                        cluster = cluster,
                        newPhase = FilteringPhase.LIMITED,
                        now = now,
                        description = "استمرار الموجة بعد ${config.reducedDurationMinutes} دقائق — تفعيل التعرض المحدود"
                    )
                    // Immediately apply LIMITED cooldown rule
                    return evaluateLimitedAction(cluster, classification, noveltyScore, cooldownMs, now)
                }

                // Exact duplicate inside an active wave is always collapsed
                if (classification == RepetitionClassification.EXACT_DUPLICATE) {
                    cluster.reducedStepCounter++
                    return FilterAction.COLLAPSE
                }

                // Reduce approximately 2/3 of repeated posts (2 collapsed, 1 allowed; prioritize high novelty)
                val step = cluster.reducedStepCounter++
                val allowThisStep = (step % 3 == 2) ||
                    (classification == RepetitionClassification.NEW_INFORMATION_IN_TOPIC && noveltyScore >= 0.65f && step % 2 == 1)
                return if (allowThisStep) FilterAction.ALLOW_REPRESENTATIVE else FilterAction.COLLAPSE
            }

            FilteringPhase.LIMITED -> {
                // Check if repetition subsided strongly
                if (recentDensity <= 1) {
                    transitionPhase(
                        cluster = cluster,
                        newPhase = FilteringPhase.RECOVERY,
                        now = now,
                        description = "انخفاض التكرار بصورة مستمرة — الانتقال إلى التعافي"
                    )
                    cluster.recoveryStepCounter = 1
                    return FilterAction.ALLOW
                }
                return evaluateLimitedAction(cluster, classification, noveltyScore, cooldownMs, now)
            }

            FilteringPhase.RECOVERY -> {
                // If repetition surges again during recovery, smoothly re-enter REDUCED
                if (recentDensity >= triggerCount) {
                    cluster.isEnded = false
                    transitionPhase(
                        cluster = cluster,
                        newPhase = FilteringPhase.REDUCED,
                        now = now,
                        description = "عودة التكرار المرتفع — إعادة تفعيل التقليل التدريجي"
                    )
                    cluster.reducedStepCounter = 1
                    return FilterAction.COLLAPSE
                }

                val step = cluster.recoveryStepCounter++
                if (step >= 3 && recentDensity <= 2) {
                    transitionPhase(
                        cluster = cluster,
                        newPhase = FilteringPhase.NORMAL,
                        now = now,
                        description = "انتهت الموجة وعاد التصفح إلى المعدل الطبيعي"
                    )
                    cluster.isEnded = true
                    return FilterAction.ALLOW
                }
                // Gradually restore exposure: allow 2 of 3 during recovery
                return if (step % 3 == 2 && classification == RepetitionClassification.EXACT_DUPLICATE) {
                    FilterAction.COLLAPSE
                } else {
                    FilterAction.ALLOW
                }
            }
        }
    }

    private fun evaluateLimitedAction(
        cluster: InternalCluster,
        classification: RepetitionClassification,
        noveltyScore: Float,
        cooldownMs: Long,
        now: Long
    ): FilterAction {
        val elapsedSinceAllowed = now - cluster.lastAllowedAtMs
        if (elapsedSinceAllowed < cooldownMs) {
            return FilterAction.COLLAPSE
        }
        // Cooldown elapsed: never waste the allowed slot on an exact duplicate
        if (classification == RepetitionClassification.EXACT_DUPLICATE) {
            return FilterAction.COLLAPSE
        }
        // Prefer a post containing new information when novelty is present;
        // still allow any non-duplicate original post so the user is never starved.
        return if (noveltyScore >= 0.25f || elapsedSinceAllowed >= cooldownMs) {
            FilterAction.ALLOW_REPRESENTATIVE
        } else {
            FilterAction.COLLAPSE
        }
    }

    /**
     * When user browses diverse unrelated content and an active wave falls out of the rolling window,
     * gradually transition it into RECOVERY and eventually NORMAL (ended wave).
     */
    private fun evaluatePassiveRecoveryForOtherWaves(
        currentTopicId: String,
        config: FilteringConfig,
        now: Long
    ) {
        val quietDurationMs = (config.reducedDurationMinutes.coerceAtLeast(5) * 60_000L)
        for (other in clusters.values) {
            if (other.id == currentTopicId) continue
            val density = rollingWindowTopicIds.count { it == other.id }
            if ((other.phase == FilteringPhase.REDUCED || other.phase == FilteringPhase.LIMITED) &&
                density == 0 &&
                (rollingWindowTopicIds.size >= config.rollingWindowSize || (now - other.lastSeenAtMs) >= quietDurationMs)
            ) {
                transitionPhase(
                    cluster = other,
                    newPhase = FilteringPhase.RECOVERY,
                    now = now,
                    description = "تراجع ظهور الموضوع في المنشورات الأخيرة — بدء التعافي"
                )
                other.recoveryStepCounter = 1
            } else if (other.phase == FilteringPhase.RECOVERY &&
                density == 0 &&
                (now - other.phaseEnteredAtMs) >= quietDurationMs
            ) {
                transitionPhase(
                    cluster = other,
                    newPhase = FilteringPhase.NORMAL,
                    now = now,
                    description = "انتهت الموجة وعاد العرض الطبيعي"
                )
                other.isEnded = true
            }
        }
    }

    /**
     * User override: allow a topic temporarily (default 30 minutes).
     */
    suspend fun allowTopicTemporarilyAsync(topicId: String, durationMinutes: Long = DEFAULT_TEMP_ALLOW_MINUTES, config: FilteringConfig) {
        stateMutex.withLock {
            val cluster = clusters[topicId] ?: return
            cluster.overrideState = TopicOverride.TEMPORARILY_ALLOWED
            cluster.temporaryAllowUntilMs = nowProvider() + durationMinutes * 60_000L
            publishStateLocked(config)
        }
    }

    fun allowTopicTemporarily(topicId: String, durationMinutes: Long = DEFAULT_TEMP_ALLOW_MINUTES, config: FilteringConfig) =
        runBlocking { allowTopicTemporarilyAsync(topicId, durationMinutes, config) }

    /**
     * User override: exclude or re-include a topic from filtering.
     */
    suspend fun setTopicExcludedAsync(topicId: String, excluded: Boolean, config: FilteringConfig) {
        stateMutex.withLock {
            val cluster = clusters[topicId] ?: return
            cluster.overrideState = if (excluded) TopicOverride.EXCLUDED else TopicOverride.NONE
            cluster.temporaryAllowUntilMs = 0L
            publishStateLocked(config)
        }
    }

    fun setTopicExcluded(topicId: String, excluded: Boolean, config: FilteringConfig) =
        runBlocking { setTopicExcludedAsync(topicId, excluded, config) }

    /**
     * User override: set per-topic cooldown interval (15 / 30 / 60 minutes) or null for default.
     */
    suspend fun setTopicCustomCooldownAsync(topicId: String, cooldownMinutes: Int?, config: FilteringConfig) {
        stateMutex.withLock {
            val cluster = clusters[topicId] ?: return
            cluster.customCooldownMinutes = cooldownMinutes
            publishStateLocked(config)
        }
    }

    fun setTopicCustomCooldown(topicId: String, cooldownMinutes: Int?, config: FilteringConfig) =
        runBlocking { setTopicCustomCooldownAsync(topicId, cooldownMinutes, config) }

    /**
     * User override: reset a topic back to default automatic filtering policy.
     */
    suspend fun resetTopicToDefaultAsync(topicId: String, config: FilteringConfig) {
        stateMutex.withLock {
            val cluster = clusters[topicId] ?: return
            cluster.overrideState = TopicOverride.NONE
            cluster.temporaryAllowUntilMs = 0L
            cluster.customCooldownMinutes = null
            publishStateLocked(config)
        }
    }

    fun resetTopicToDefault(topicId: String, config: FilteringConfig) =
        runBlocking { resetTopicToDefaultAsync(topicId, config) }

    /**
     * Syncs excluded topic IDs loaded from local DataStore preferences.
     */
    suspend fun applyExcludedTopicIdsAsync(excludedIds: Set<String>, config: FilteringConfig) {
        _latestRuleSignatureFlow.value = configRuleSignature(config)
        stateMutex.withLock {
            for (cluster in clusters.values) {
                if (cluster.id in excludedIds) {
                    cluster.overrideState = TopicOverride.EXCLUDED
                } else if (cluster.overrideState == TopicOverride.EXCLUDED) {
                    cluster.overrideState = TopicOverride.NONE
                }
            }
            publishStateLocked(config)
        }
    }

    fun applyExcludedTopicIds(excludedIds: Set<String>, config: FilteringConfig) =
        runBlocking { applyExcludedTopicIdsAsync(excludedIds, config) }

    /**
     * Clears all in-memory wave history, caches, and counters completely.
     */
    suspend fun clearAllHistoryAsync(config: FilteringConfig = FilteringConfig()) {
        stateMutex.withLock {
            clusters.clear()
            seenDecisions.clear()
            seenPostIds.clear()
            rollingWindowTopicIds.clear()
            totalAnalyzedUnique = 0
            totalCollapsed = 0
            lastErrorMessage = null
            publishStateLocked(config)
        }
    }

    fun clearAllHistory(config: FilteringConfig = FilteringConfig()) =
        runBlocking { clearAllHistoryAsync(config) }

    fun getWaveById(topicId: String): TopicWave? =
        wavesFlow.value.firstOrNull { it.id == topicId }
            ?: runBlocking { stateMutex.withLock { clusters[topicId]?.toTopicWave() } }

    fun getSnapshotWaves(): List<TopicWave> = wavesFlow.value

    private fun isClusterOverridden(cluster: InternalCluster, config: FilteringConfig, now: Long): Boolean {
        if (cluster.id in config.excludedTopicIds || cluster.overrideState == TopicOverride.EXCLUDED) {
            return true
        }
        if (cluster.overrideState == TopicOverride.TEMPORARILY_ALLOWED) {
            if (now < cluster.temporaryAllowUntilMs) {
                return true
            } else {
                cluster.overrideState = TopicOverride.NONE
                cluster.temporaryAllowUntilMs = 0L
            }
        }
        return false
    }

    private fun createNewCluster(vectorInfo: SemanticAnalysisVector, now: Long): InternalCluster {
        // Enforce bounded memory by evicting oldest calm cluster if limit reached
        if (clusters.size >= MAX_CLUSTERS) {
            val evictKey = clusters.values
                .minByOrNull { it.lastSeenAtMs }
                ?.id
            if (evictKey != null) {
                clusters.remove(evictKey)
            }
        }

        val id = vectorInfo.dominantFrameKey ?: "topic_${++clusterSequence}"
        val existing = clusters[id]
        if (existing != null) return existing

        val cluster = InternalCluster(
            id = id,
            title = vectorInfo.suggestedArabicTitle,
            category = vectorInfo.category,
            frameKey = vectorInfo.dominantFrameKey,
            centroid = vectorInfo.embedding.copyOf(),
            firstDetectedAtMs = now,
            phaseEnteredAtMs = now,
            lastSeenAtMs = now,
            lastAllowedAtMs = now,
            timeline = mutableListOf(
                WaveTimelinePoint(
                    phase = FilteringPhase.NORMAL,
                    timestampMs = now,
                    description = "بداية رصد الموضوع خلال التصفح الطبيعي"
                )
            )
        )
        clusters[id] = cluster
        return cluster
    }

    private fun transitionPhase(
        cluster: InternalCluster,
        newPhase: FilteringPhase,
        now: Long,
        description: String
    ) {
        if (cluster.phase == newPhase) return
        cluster.phase = newPhase
        cluster.phaseEnteredAtMs = now
        cluster.timeline.add(
            WaveTimelinePoint(
                phase = newPhase,
                timestampMs = now,
                description = description
            )
        )
        if (cluster.timeline.size > 12) {
            cluster.timeline.removeAt(0)
        }
    }

    private fun updateCentroid(cluster: InternalCluster, incoming: FloatArray) {
        val alpha = 0.2f
        val len = min(cluster.centroid.size, incoming.size)
        for (i in 0 until len) {
            cluster.centroid[i] = cluster.centroid[i] * (1f - alpha) + incoming[i] * alpha
        }
        cluster.centroid = l2Normalize(cluster.centroid)
    }

    private fun computeNoveltyScore(tokens: List<String>, existingTokens: Set<String>): Float {
        if (tokens.isEmpty()) return 0f
        if (existingTokens.isEmpty()) return 1f
        val uniqueIncoming = tokens.toSet()
        val unseen = uniqueIncoming.count { it !in existingTokens }
        return unseen.toFloat() / uniqueIncoming.size.toFloat()
    }

    private fun pushToRollingWindow(topicId: String, maxSize: Int) {
        rollingWindowTopicIds.addLast(topicId)
        while (rollingWindowTopicIds.size > maxSize) {
            rollingWindowTopicIds.removeFirst()
        }
    }

    private fun <T> addBounded(set: LinkedHashSet<T>, value: T, maxSize: Int) {
        set.add(value)
        while (set.size > maxSize) {
            val first = set.firstOrNull() ?: break
            set.remove(first)
        }
    }

    private fun buildDecisionReason(
        cluster: InternalCluster,
        action: FilterAction,
        classification: RepetitionClassification,
        config: FilteringConfig
    ): String {
        val cd = cluster.effectiveCooldownMinutes(config.limitedCooldownMinutes)
        return when (action) {
            FilterAction.COLLAPSE -> when (cluster.phase) {
                FilteringPhase.LIMITED -> "تم طي المنشور ضمن التعرض المحدود (منشور كل $cd دقيقة)"
                FilteringPhase.REDUCED -> "تم طي منشور متشابه لتنويع التصفح"
                else -> "تم طي محتوى مكرر"
            }
            FilterAction.ALLOW_REPRESENTATIVE -> when (classification) {
                RepetitionClassification.NEW_INFORMATION_IN_TOPIC ->
                    "المنشور المسموح به حاليًا — يتضمن زاوية أو معلومات جديدة"
                else -> "المنشور المسموح به حاليًا لهذه الموجة"
            }
            FilterAction.BYPASS_PAUSED -> "الفلترة متوقفة مؤقتًا"
            FilterAction.BYPASS_OVERRIDDEN -> "الموضوع مسموح به حسب اختيارك"
            FilterAction.ALLOW_ON_ERROR -> "عرض طبيعي عند تعذر التحليل"
            FilterAction.ALLOW -> "عرض طبيعي"
        }
    }

    private fun publishStateLocked(config: FilteringConfig) {
        val waves = clusters.values
            .filter { it.similarPostCount >= 2 || it.phase != FilteringPhase.NORMAL || it.isEnded }
            .sortedWith(
                compareByDescending<InternalCluster> {
                    when (it.phase) {
                        FilteringPhase.LIMITED -> 4
                        FilteringPhase.REDUCED -> 3
                        FilteringPhase.RECOVERY -> 2
                        FilteringPhase.NORMAL -> if (it.isEnded) 1 else 0
                    }
                }.thenByDescending { it.similarPostCount }
            )
            .map { it.toTopicWave() }

        val activeCount = waves.count {
            (it.phase == FilteringPhase.REDUCED || it.phase == FilteringPhase.LIMITED) &&
                it.overrideState == TopicOverride.NONE &&
                it.id !in config.excludedTopicIds
        }

        // Compute gentle visual repetition intensity [0.15f .. 1.0f]
        val maxWindowDensity = if (rollingWindowTopicIds.isEmpty()) {
            0f
        } else {
            val topCount = rollingWindowTopicIds.groupingBy { it }.eachCount().values.maxOrNull() ?: 0
            (topCount.toFloat() / config.rollingWindowSize.coerceAtLeast(1).toFloat()).coerceIn(0f, 1f)
        }

        _wavesFlow.value = waves
        _statsFlow.value = EngineSessionStats(
            analyzedPosts = totalAnalyzedUnique,
            collapsedPosts = totalCollapsed,
            activeWavesCount = activeCount,
            repetitionIntensity = maxWindowDensity,
            lastError = lastErrorMessage
        )
    }
}
