package com.example.data

import com.example.data.local.CategoryReassignment
import com.example.data.local.DailyBrowsingStatEntity
import com.example.data.local.DiscoveredClusterEntity
import com.example.data.local.MarketInsightRecordEntity
import com.example.data.local.MarketIntelligenceDao
import com.example.domain.model.AnalysisMode
import com.example.domain.model.CustomInterestCategory
import com.example.domain.model.DiscoveredClusterStatus
import com.example.domain.model.DiscoveredTopicCluster
import com.example.domain.model.ExplicitAudienceCue
import com.example.domain.model.LocalDatabaseStats
import com.example.domain.model.MarketIntent
import com.example.domain.model.MarketPostAnalysis
import com.example.domain.model.MarketPulseFilter
import com.example.domain.model.MarketPulseSnapshot
import com.example.domain.model.MarketSentiment
import com.example.engine.market.EmbeddingQuantizer
import com.example.engine.market.MarketIntelligenceEngine
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * Local-only Repository abstracting Room SQLite access and the on-device [MarketIntelligenceEngine].
 *
 * Responsibilities:
 * - Strict deduplication by [fingerprintHash].
 * - Compact INT8 semantic vector persistence (388 bytes per unique record, zero raw text).
 * - 180-day retention window enabling full 90-day vs. prior 90-day trend comparison + automatic pruning.
 * - Retrospective semantic re-classification over stored INT8 vectors when custom categories change.
 * - Zero-permission local JSON & CSV (UTF-8 BOM) export builders and 1-tap full wipe.
 */
class MarketIntelligenceRepository(
    private val dao: MarketIntelligenceDao,
    private val engine: MarketIntelligenceEngine,
    private val dbSizeBytesProvider: () -> Long = { 0L }
) {

    companion object {
        const val RETENTION_WINDOW_DAYS = 180
        private const val RETENTION_MS = RETENTION_WINDOW_DAYS * 86_400_000L
    }

    data class ReclassificationSummary(
        val updatedCount: Int,
        val skippedIncompatibleCount: Int
    )

    suspend fun hydrateEngineFromLocalDb(nowMs: Long = System.currentTimeMillis()): Int = withContext(Dispatchers.IO) {
        val storedClusters = dao.getAllDiscoveredClustersOnce().map { entity ->
            val centroid = if (EmbeddingQuantizer.isValidBlob(entity.centroidBlob)) {
                EmbeddingQuantizer.dequantizeFromInt8(entity.centroidBlob!!)
            } else {
                decodeCentroidCsv(entity.centroidCsv)
            }
            MarketIntelligenceEngine.EmergingClusterSnapshot(
                clusterId = entity.clusterId,
                suggestedTitle = entity.suggestedTitle,
                centroid = centroid,
                sampleKeywords = entity.sampleKeywordsCsv.split('|').filter { it.isNotBlank() },
                uniquePostCount = entity.uniquePostCount,
                demandPostCount = entity.demandPostCount,
                status = runCatching { DiscoveredClusterStatus.valueOf(entity.statusName) }
                    .getOrDefault(DiscoveredClusterStatus.CANDIDATE),
                firstSeenAtMs = entity.firstSeenAtMs,
                lastSeenAtMs = entity.lastSeenAtMs
            )
        }
        engine.hydrateEmergingClusters(storedClusters)
        pruneExpiredRecords(nowMs)
    }

    /**
     * Deletes records and daily counters older than 180 days to keep SQLite lean on mid-range devices
     * while preserving full 90-day current + 90-day prior comparison windows.
     */
    suspend fun pruneExpiredRecords(nowMs: Long = System.currentTimeMillis()): Int = withContext(Dispatchers.IO) {
        val cutoffMs = nowMs - RETENTION_MS
        val cutoffDayKey = formatDayKey(cutoffMs)
        val prunedInsights = dao.pruneOlderThan(cutoffMs)
        dao.pruneDailyStatsOlderThan(cutoffDayKey)
        prunedInsights
    }

    /**
     * Analyzes one candidate post locally and persists ONLY anonymized structured analytics
     * + its compact INT8 quantized embedding vector if this fingerprint has not been recorded before.
     */
    suspend fun analyzeAndRecordPost(
        rawPostText: String,
        ocrText: String = "",
        groupOrSourceName: String? = null,
        wasFiltered: Boolean = false,
        customCategories: List<CustomInterestCategory> = emptyList(),
        nowMs: Long = System.currentTimeMillis()
    ): MarketPostAnalysis? = withContext(Dispatchers.Default) {
        if (rawPostText.trim().length + ocrText.trim().length < 10) return@withContext null

        val bundle = engine.analyzePost(
            rawPostText = rawPostText,
            ocrText = ocrText,
            groupOrSourceName = groupOrSourceName,
            customCategories = customCategories,
            nowMs = nowMs
        )
        val analysis = bundle.analysis

        // STRICT UNAVAILABLE GUARD: Never persist fake semantic records when Multilingual E5 is unavailable.
        if (analysis.analysisMode == AnalysisMode.UNAVAILABLE || bundle.postEmbedding.isEmpty()) {
            return@withContext analysis
        }

        val quantizedEmbedding = EmbeddingQuantizer.quantizeToInt8(bundle.postEmbedding)

        withContext(Dispatchers.IO) {
            if (dao.hasFingerprint(analysis.fingerprintHash)) {
                dao.incrementDuplicateCount(analysis.fingerprintHash)
                return@withContext analysis
            }
            val dayKey = formatDayKey(nowMs)
            val insertedRow = dao.insertInsightIfNew(
                MarketInsightRecordEntity(
                    fingerprintHash = analysis.fingerprintHash,
                    analyzedAtMs = nowMs,
                    dayKey = dayKey,
                    categoryId = analysis.categoryId,
                    categoryLabel = analysis.categoryLabel,
                    subTopicLabel = analysis.subTopicLabel,
                    intentName = analysis.intent.name,
                    sentimentName = analysis.sentiment.name,
                    painPointTag = analysis.painPointTag,
                    extractedEntity = analysis.extractedEntity,
                    extractedPurpose = analysis.extractedPurpose,
                    budgetAmountEgp = analysis.budgetAmountEgp,
                    topicLocation = analysis.topicLocation,
                    sourceLocation = analysis.sourceLocation,
                    explicitAudienceCueName = analysis.explicitAudienceCue?.name,
                    wasFiltered = wasFiltered,
                    discoveredClusterId = analysis.discoveredClusterId,
                    embeddingBlob = quantizedEmbedding,
                    modelVersion = analysis.modelVersion,
                    embeddingDim = analysis.embeddingDim,
                    similarityScore = analysis.similarityScore,
                    analysisMethod = analysis.analysisMode.name,
                    duplicateCount = 1
                )
            )
            if (insertedRow != -1L) {
                val existingDay = dao.getDailyStat(dayKey)
                dao.upsertDailyStat(
                    DailyBrowsingStatEntity(
                        dayKey = dayKey,
                        uniqueBrowsedCount = (existingDay?.uniqueBrowsedCount ?: 0) + 1,
                        filteredCount = (existingDay?.filteredCount ?: 0) + if (wasFiltered) 1 else 0,
                        updatedAtMs = nowMs
                    )
                )
                bundle.updatedCluster?.let { cluster ->
                    dao.upsertDiscoveredCluster(
                        DiscoveredClusterEntity(
                            clusterId = cluster.clusterId,
                            suggestedTitle = cluster.suggestedTitle,
                            centroidCsv = "",
                            sampleKeywordsCsv = cluster.sampleKeywords.joinToString("|"),
                            uniquePostCount = cluster.uniquePostCount,
                            demandPostCount = cluster.demandPostCount,
                            statusName = cluster.status.name,
                            firstSeenAtMs = cluster.firstSeenAtMs,
                            lastSeenAtMs = cluster.lastSeenAtMs,
                            centroidBlob = EmbeddingQuantizer.quantizeToInt8(cluster.centroid)
                        )
                    )
                }
            }
        }
        analysis
    }

    /**
     * Retrospectively re-classifies stored INT8 semantic vectors against the latest custom
     * and built-in categories — strictly verifying [modelVersion] & [embeddingDim] compatibility
     * so vectors from different models or dimensions are NEVER mixed.
     */
    suspend fun reclassifyHistoricalRecordsDetailed(
        customCategories: List<CustomInterestCategory>
    ): ReclassificationSummary = withContext(Dispatchers.Default) {
        val activeVersion = engine.activeModelVersion()
        if (activeVersion == "unavailable" || activeVersion == "unloaded") {
            val allCount = withContext(Dispatchers.IO) { dao.getAllRecordsWithVectorsOnce().size }
            return@withContext ReclassificationSummary(
                updatedCount = 0,
                skippedIncompatibleCount = allCount
            )
        }

        val recordsWithVectors = withContext(Dispatchers.IO) {
            dao.getAllRecordsWithVectorsOnce()
        }
        if (recordsWithVectors.isEmpty()) {
            return@withContext ReclassificationSummary(0, 0)
        }

        val updates = ArrayList<CategoryReassignment>()
        var skippedIncompatible = 0

        for (entity in recordsWithVectors) {
            val blob = entity.embeddingBlob
            if (blob == null || !EmbeddingQuantizer.isValidBlob(blob)) {
                skippedIncompatible++
                continue
            }
            val vec = EmbeddingQuantizer.dequantizeFromInt8(blob)
            if (entity.modelVersion != activeVersion || entity.embeddingDim != vec.size) {
                skippedIncompatible++
                continue
            }
            val (newCatId, newCatLabel) = engine.reclassifyEmbedding(
                embedding = vec,
                customCategories = customCategories,
                fallbackCategoryId = entity.categoryId,
                fallbackCategoryLabel = entity.categoryLabel
            )
            if (newCatId != entity.categoryId || newCatLabel != entity.categoryLabel) {
                updates.add(
                    CategoryReassignment(
                        fingerprintHash = entity.fingerprintHash,
                        categoryId = newCatId,
                        categoryLabel = newCatLabel
                    )
                )
            }
        }

        if (updates.isNotEmpty()) {
            withContext(Dispatchers.IO) {
                dao.applyCategoryReassignments(updates)
            }
        }
        ReclassificationSummary(
            updatedCount = updates.size,
            skippedIncompatibleCount = skippedIncompatible
        )
    }

    suspend fun reclassifyHistoricalRecords(
        customCategories: List<CustomInterestCategory>
    ): Int = reclassifyHistoricalRecordsDetailed(customCategories).updatedCount

    /**
     * Reactive stream of live Room database health & footprint metrics for Privacy Settings.
     */
    fun observeDatabaseStats(): Flow<LocalDatabaseStats> = combine(
        dao.observeDatabaseSummary(),
        dao.observeClustersCount(),
        dao.observeDailyStatsCount()
    ) { summary, clustersCount, dailyCount ->
        LocalDatabaseStats(
            uniqueRecordsCount = summary.totalRecords,
            storedVectorsCount = summary.vectorsCount,
            discoveredClustersCount = clustersCount,
            dailyStatsCount = dailyCount,
            oldestRecordMs = summary.oldestAtMs,
            newestRecordMs = summary.newestAtMs,
            databaseSizeBytes = dbSizeBytesProvider(),
            retentionDays = RETENTION_WINDOW_DAYS
        )
    }

    /**
     * Reactive stream computing the full [MarketPulseSnapshot] whenever local Room analytics
     * or user filter controls change.
     */
    fun observeMarketPulse(filterFlow: Flow<MarketPulseFilter>): Flow<MarketPulseSnapshot> {
        val cutoffMs = System.currentTimeMillis() - RETENTION_MS
        return combine(
            dao.observeRecordsSince(cutoffMs),
            dao.observeDiscoveredClusters(),
            dao.observeDailyStats(),
            filterFlow
        ) { recordEntities, clusterEntities, dailyEntities, filter ->
            val storedRecords = recordEntities.map { it.toStoredInsightRecord() }
            val clusters = clusterEntities.map { it.toDomainCluster() }
            val dailyMap = dailyEntities.associate {
                it.dayKey to (it.uniqueBrowsedCount to it.filteredCount)
            }

            engine.computeMarketPulseSnapshot(
                records = storedRecords,
                discoveredClusters = clusters,
                dailyBrowsingMap = dailyMap,
                filter = filter
            )
        }
    }

    /**
     * Builds an anonymized structured JSON report of Market Pulse trends, commercial opportunities,
     * and structured records (zero raw post text, author names, or binary blobs).
     */
    suspend fun buildJsonExportReport(
        filter: MarketPulseFilter,
        nowMs: Long = System.currentTimeMillis()
    ): String = withContext(Dispatchers.Default) {
        val (records, clusters, dailyStats) = withContext(Dispatchers.IO) {
            Triple(
                dao.getAllRecordsOnce(),
                dao.getAllDiscoveredClustersOnce(),
                emptyMap<String, Pair<Int, Int>>()
            )
        }
        val storedRecords = records.map { it.toStoredInsightRecord() }
        val domainClusters = clusters.map { it.toDomainCluster() }
        val snapshot = engine.computeMarketPulseSnapshot(
            records = storedRecords,
            discoveredClusters = domainClusters,
            dailyBrowsingMap = dailyStats,
            filter = filter,
            nowMs = nowMs
        )

        val root = JSONObject()
        root.put("app", "موجة (WAVE)")
        root.put("schemaVersion", 3)
        root.put("exportedAtIso", formatIsoTimestamp(nowMs))
        root.put("privacyNotice", "بيانات إحصائية مجهولة بالكامل دون نصوص منشورات أو أسماء مستخدمين")
        root.put("retentionDays", RETENTION_WINDOW_DAYS)
        root.put("horizonDays", filter.horizon.days)

        val summaryObj = JSONObject().apply {
            put("uniquePostsInHorizon", snapshot.uniquePostsCount)
            put("totalDemandPosts", snapshot.totalDemandPosts)
            put("totalSupplyPosts", snapshot.totalSupplyPosts)
            put("opportunitiesCount", snapshot.opportunitiesCount)
            put("totalStoredRecords", records.size)
            put("storedSemanticVectors", records.count { EmbeddingQuantizer.isValidBlob(it.embeddingBlob) })
        }
        root.put("summary", summaryObj)

        val oppsArray = JSONArray()
        for (opp in snapshot.topOpportunities) {
            oppsArray.put(
                JSONObject().apply {
                    put("title", opp.title)
                    put("category", opp.categoryLabel)
                    put("geographicScope", opp.geographicScope)
                    put("demandCount", opp.demandPostCount)
                    put("supplyCount", opp.supplyOfferCount)
                    put("growthPercent", opp.growthPercent)
                    put("averageBudgetEgp", opp.averageBudgetEgp ?: JSONObject.NULL)
                    put("opportunityScore", opp.opportunityScore.toDouble())
                    put("recurringNeeds", JSONArray(opp.recurringNeeds))
                }
            )
        }
        root.put("opportunities", oppsArray)

        val trendsArray = JSONArray()
        for (item in snapshot.growingInterests) {
            trendsArray.put(
                JSONObject().apply {
                    put("label", item.label)
                    put("currentCount", item.currentCount)
                    put("previousCount", item.previousCount)
                    put("growthPercent", item.growthPercent)
                    put("demandCount", item.demandCount)
                }
            )
        }
        root.put("growingInterests", trendsArray)

        val recordsArray = JSONArray()
        for (entity in records) {
            val rec = entity.toStoredInsightRecord()
            recordsArray.put(
                JSONObject().apply {
                    put("day", rec.dayKey)
                    put("category", rec.categoryLabel)
                    put("subTopic", rec.subTopicLabel)
                    put("intent", rec.intent.arabicLabel)
                    put("sentiment", rec.sentiment.arabicLabel)
                    put("entity", rec.extractedEntity ?: JSONObject.NULL)
                    put("purpose", rec.extractedPurpose ?: JSONObject.NULL)
                    put("budgetEgp", rec.budgetAmountEgp ?: JSONObject.NULL)
                    put("topicLocation", rec.topicLocation ?: JSONObject.NULL)
                    put("sourceLocation", rec.sourceLocation ?: JSONObject.NULL)
                    put("painPoint", rec.painPointTag ?: JSONObject.NULL)
                    put("audienceCue", rec.explicitAudienceCue?.arabicLabel ?: JSONObject.NULL)
                    put("wasFiltered", rec.wasFiltered)
                    put("modelVersion", entity.modelVersion)
                    put("embeddingDim", entity.embeddingDim)
                    put("similarityScore", entity.similarityScore.toDouble())
                    put("analysisMethod", entity.analysisMethod)
                    put("duplicateCount", entity.duplicateCount)
                }
            )
        }
        root.put("records", recordsArray)

        root.toString(2)
    }

    /**
     * Builds a UTF-8 (with BOM) CSV report for seamless Arabic rendering in Excel & Google Sheets.
     * Contains ranked commercial opportunities followed by structured anonymized insight rows.
     */
    suspend fun buildCsvExportReport(
        filter: MarketPulseFilter,
        nowMs: Long = System.currentTimeMillis()
    ): String = withContext(Dispatchers.Default) {
        val records = withContext(Dispatchers.IO) { dao.getAllRecordsOnce() }
        val storedRecords = records.map { it.toStoredInsightRecord() }
        val snapshot = engine.computeMarketPulseSnapshot(
            records = storedRecords,
            discoveredClusters = emptyList(),
            dailyBrowsingMap = emptyMap(),
            filter = filter,
            nowMs = nowMs
        )

        buildString {
            // UTF-8 BOM for proper Arabic display in spreadsheet apps
            append('\uFEFF')
            appendLine("القسم,التاريخ/النطاق,التصنيف,الموضوع الفرعي,النية/الفرصة,الطلب,العرض,النمو %,متوسط الميزانية (جنيه),نقطة الألم/الاحتياج,الموقع المطلوب,موقع المصدر")

            for (opp in snapshot.topOpportunities) {
                appendLine(
                    listOf(
                        "فرصة تجارية",
                        opp.geographicScope,
                        opp.categoryLabel,
                        opp.title,
                        "فجوة طلب مقابل عرض",
                        opp.demandPostCount.toString(),
                        opp.supplyOfferCount.toString(),
                        opp.growthPercent.toString(),
                        opp.averageBudgetEgp?.toString().orEmpty(),
                        opp.recurringNeeds.joinToString(" | "),
                        opp.geographicScope,
                        ""
                    ).joinToString(",") { csvEscape(it) }
                )
            }

            for (rec in storedRecords) {
                appendLine(
                    listOf(
                        "سجل دلالي",
                        rec.dayKey,
                        rec.categoryLabel,
                        rec.subTopicLabel,
                        rec.intent.arabicLabel,
                        if (rec.intent.isDemandSignal) "1" else "0",
                        if (rec.intent.isSupplySignal) "1" else "0",
                        "",
                        rec.budgetAmountEgp?.toString().orEmpty(),
                        rec.painPointTag.orEmpty(),
                        rec.topicLocation.orEmpty(),
                        rec.sourceLocation.orEmpty()
                    ).joinToString(",") { csvEscape(it) }
                )
            }
        }
    }

    suspend fun promoteDiscoveredCluster(clusterId: String, finalTitle: String) = withContext(Dispatchers.IO) {
        dao.updateClusterStatus(
            clusterId = clusterId,
            statusName = DiscoveredClusterStatus.PROMOTED.name,
            title = finalTitle.trim().ifBlank { "تصنيف مخصص" }
        )
    }

    suspend fun dismissDiscoveredCluster(clusterId: String, currentTitle: String) = withContext(Dispatchers.IO) {
        dao.updateClusterStatus(
            clusterId = clusterId,
            statusName = DiscoveredClusterStatus.DISMISSED.name,
            title = currentTitle
        )
    }

    suspend fun clearAllMarketData() = withContext(Dispatchers.IO) {
        dao.clearAllInsights()
        dao.clearAllClusters()
        dao.clearAllDailyStats()
        engine.clearInMemoryState()
    }

    private fun MarketInsightRecordEntity.toStoredInsightRecord() =
        MarketIntelligenceEngine.StoredInsightRecord(
            fingerprintHash = fingerprintHash,
            analyzedAtMs = analyzedAtMs,
            dayKey = dayKey,
            categoryId = categoryId,
            categoryLabel = categoryLabel,
            subTopicLabel = subTopicLabel,
            intent = runCatching { MarketIntent.valueOf(intentName) }
                .getOrDefault(MarketIntent.DISCUSSION_NEWS),
            sentiment = runCatching { MarketSentiment.valueOf(sentimentName) }
                .getOrDefault(MarketSentiment.NEUTRAL),
            painPointTag = painPointTag,
            extractedEntity = extractedEntity,
            extractedPurpose = extractedPurpose,
            budgetAmountEgp = budgetAmountEgp,
            topicLocation = topicLocation,
            sourceLocation = sourceLocation,
            explicitAudienceCue = explicitAudienceCueName?.let {
                runCatching { ExplicitAudienceCue.valueOf(it) }.getOrNull()
            },
            wasFiltered = wasFiltered,
            discoveredClusterId = discoveredClusterId
        )

    private fun DiscoveredClusterEntity.toDomainCluster() =
        DiscoveredTopicCluster(
            clusterId = clusterId,
            suggestedTitle = suggestedTitle,
            sampleKeywords = sampleKeywordsCsv.split('|').filter { it.isNotBlank() },
            uniquePostCount = uniquePostCount,
            demandPostCount = demandPostCount,
            status = runCatching { DiscoveredClusterStatus.valueOf(statusName) }
                .getOrDefault(DiscoveredClusterStatus.CANDIDATE),
            lastSeenAtMs = lastSeenAtMs
        )

    private fun formatDayKey(timestampMs: Long): String {
        val sdf = SimpleDateFormat("yyyy-MM-dd", Locale.US)
        return sdf.format(Date(timestampMs))
    }

    private fun formatIsoTimestamp(timestampMs: Long): String {
        val sdf = SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ss'Z'", Locale.US)
        return sdf.format(Date(timestampMs))
    }

    private fun csvEscape(value: String): String {
        val needsQuote = value.contains(',') || value.contains('"') || value.contains('\n') || value.contains('\r')
        return if (needsQuote) {
            "\"${value.replace("\"", "\"\"")}\""
        } else {
            value
        }
    }

    private fun decodeCentroidCsv(csv: String): FloatArray {
        if (csv.isBlank()) return FloatArray(384)
        val parts = csv.split(',')
        return FloatArray(parts.size) { idx -> parts[idx].toFloatOrNull() ?: 0f }
    }
}
