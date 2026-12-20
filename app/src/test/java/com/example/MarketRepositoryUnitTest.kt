package com.example

import com.example.data.MarketIntelligenceRepository
import com.example.data.local.DailyBrowsingStatEntity
import com.example.data.local.DatabaseSummaryProjection
import com.example.data.local.DiscoveredClusterEntity
import com.example.data.local.MarketInsightRecordEntity
import com.example.data.local.MarketIntelligenceDao
import com.example.domain.model.CustomInterestCategory
import com.example.domain.model.MarketPulseFilter
import com.example.domain.model.MarketTimeHorizon
import com.example.engine.LocalSemanticFallbackEmbedder
import com.example.engine.cosineSimilarity
import com.example.engine.market.EmbeddingQuantizer
import com.example.engine.market.MarketIntelligenceEngine
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Pure-JVM deterministic verification of [EmbeddingQuantizer] and [MarketIntelligenceRepository]
 * covering deduplication, INT8 vector storage, 7/30/90-day windows, 180-day pruning,
 * retrospective semantic re-classification, CSV export, and full wipe.
 */
class MarketRepositoryUnitTest {

    private class InMemoryMarketDao : MarketIntelligenceDao {
        private val records = MutableStateFlow<Map<Long, MarketInsightRecordEntity>>(emptyMap())
        private val clusters = MutableStateFlow<Map<String, DiscoveredClusterEntity>>(emptyMap())
        private val dailyStats = MutableStateFlow<Map<String, DailyBrowsingStatEntity>>(emptyMap())

        override fun observeRecordsSince(sinceMs: Long): Flow<List<MarketInsightRecordEntity>> =
            records.map { map -> map.values.filter { it.analyzedAtMs >= sinceMs }.sortedByDescending { it.analyzedAtMs } }

        override suspend fun getAllRecordsOnce(): List<MarketInsightRecordEntity> =
            records.value.values.sortedByDescending { it.analyzedAtMs }

        override suspend fun getAllRecordsWithVectorsOnce(): List<MarketInsightRecordEntity> =
            records.value.values.filter { it.embeddingBlob != null }

        override fun observeDatabaseSummary(): Flow<DatabaseSummaryProjection> =
            records.map { map ->
                val list = map.values
                DatabaseSummaryProjection(
                    totalRecords = list.size,
                    vectorsCount = list.count { it.embeddingBlob != null },
                    oldestAtMs = list.minOfOrNull { it.analyzedAtMs },
                    newestAtMs = list.maxOfOrNull { it.analyzedAtMs }
                )
            }

        override fun observeClustersCount(): Flow<Int> = clusters.map { it.size }
        override fun observeDailyStatsCount(): Flow<Int> = dailyStats.map { it.size }
        override suspend fun hasFingerprint(fingerprintHash: Long): Boolean = records.value.containsKey(fingerprintHash)

        override suspend fun insertInsightIfNew(entity: MarketInsightRecordEntity): Long {
            if (records.value.containsKey(entity.fingerprintHash)) return -1L
            records.value = records.value + (entity.fingerprintHash to entity)
            return 1L
        }

        override suspend fun incrementDuplicateCount(fingerprintHash: Long) {
            val existing = records.value[fingerprintHash] ?: return
            records.value = records.value + (
                fingerprintHash to existing.copy(duplicateCount = existing.duplicateCount + 1)
                )
        }

        override suspend fun updateRecordCategory(fingerprintHash: Long, categoryId: String, categoryLabel: String) {
            val existing = records.value[fingerprintHash] ?: return
            records.value = records.value + (
                fingerprintHash to existing.copy(categoryId = categoryId, categoryLabel = categoryLabel)
                )
        }

        override suspend fun pruneOlderThan(cutoffMs: Long): Int {
            val before = records.value.size
            records.value = records.value.filterValues { it.analyzedAtMs >= cutoffMs }
            return before - records.value.size
        }

        override suspend fun pruneDailyStatsOlderThan(cutoffDayKey: String): Int {
            val before = dailyStats.value.size
            dailyStats.value = dailyStats.value.filterKeys { it >= cutoffDayKey }
            return before - dailyStats.value.size
        }

        override fun observeDiscoveredClusters(): Flow<List<DiscoveredClusterEntity>> =
            clusters.map { map ->
                map.values.sortedWith(
                    compareByDescending<DiscoveredClusterEntity> { it.uniquePostCount }
                        .thenByDescending { it.lastSeenAtMs }
                )
            }

        override suspend fun getAllDiscoveredClustersOnce(): List<DiscoveredClusterEntity> =
            clusters.value.values.toList()

        override suspend fun upsertDiscoveredCluster(entity: DiscoveredClusterEntity) {
            clusters.value = clusters.value + (entity.clusterId to entity)
        }

        override suspend fun updateClusterStatus(clusterId: String, statusName: String, title: String) {
            val existing = clusters.value[clusterId] ?: return
            clusters.value = clusters.value + (clusterId to existing.copy(statusName = statusName, suggestedTitle = title))
        }

        override fun observeDailyStats(): Flow<List<DailyBrowsingStatEntity>> =
            dailyStats.map { map -> map.values.sortedByDescending { it.dayKey }.take(180) }

        override suspend fun getDailyStat(dayKey: String): DailyBrowsingStatEntity? = dailyStats.value[dayKey]

        override suspend fun upsertDailyStat(entity: DailyBrowsingStatEntity) {
            dailyStats.value = dailyStats.value + (entity.dayKey to entity)
        }

        override suspend fun clearAllInsights() {
            records.value = emptyMap()
        }

        override suspend fun clearAllClusters() {
            clusters.value = emptyMap()
        }

        override suspend fun clearAllDailyStats() {
            dailyStats.value = emptyMap()
        }
    }

    @Test
    fun `int8 embedding quantizer preserves cosine fidelity above 0_995 in 388 bytes`() {
        val embedder = LocalSemanticFallbackEmbedder()
        val vec = embedder.analyze("محتاج أشتري لابتوب مستعمل للبرمجة في الإسكندرية في حدود 15 ألف جنيه").embedding
        val blob = EmbeddingQuantizer.quantizeToInt8(vec)
        assertEquals(388, blob.size)
        val decoded = EmbeddingQuantizer.dequantizeFromInt8(blob)
        val sim = cosineSimilarity(vec, decoded)
        assertTrue("Expected cosine similarity >= 0.995, got $sim", sim >= 0.995f)
    }

    @Test
    fun `repository enforces deduplication, 180-day pruning, retrospective reclassification, csv export, and wipe`() = runBlocking {
        val dao = InMemoryMarketDao()
        val embedder = LocalSemanticFallbackEmbedder()
        val engine = MarketIntelligenceEngine { embedder }
        val repo = MarketIntelligenceRepository(dao = dao, engine = engine, dbSizeBytesProvider = { 8192L })

        val now = System.currentTimeMillis()
        val dayMs = 86_400_000L
        val secretRaw = "معلومة شخصية لا يجب ظهورها في التصدير"

        // Record duplicate twice -> must store once with INT8 vector
        val post1 = "عاوز أشتري لابتوب مستعمل للبرمجة في الإسكندرية في حدود 15 ألف جنيه $secretRaw"
        repo.analyzeAndRecordPost(post1, groupOrSourceName = "سوق إسكندرية", wasFiltered = true, nowMs = now - 2 * dayMs)
        repo.analyzeAndRecordPost(post1, groupOrSourceName = "سوق إسكندرية", wasFiltered = true, nowMs = now - 2 * dayMs)

        // Additional records across 30, 75, 120, and 195 days
        repo.analyzeAndRecordPost("حد يعرف كورس برمجة للأطفال في الإسكندرية يكون كويس؟", nowMs = now - 20 * dayMs)
        repo.analyzeAndRecordPost("عاوز أشتري ألواح طاقة شمسية للري الزراعي وطلمبات غاطسة في الصعيد", nowMs = now - 75 * dayMs)
        repo.analyzeAndRecordPost("حد يعرف مركز صيانة موبايلات كويس في القاهرة لأن البطارية ضعيفة؟", nowMs = now - 120 * dayMs)
        repo.analyzeAndRecordPost("بدور على شقة إيجار في المنصورة في حدود 4000 جنيه", nowMs = now - 195 * dayMs)

        assertEquals(1, repo.pruneExpiredRecords(now))

        val stats = repo.observeDatabaseStats().first()
        assertEquals(4, stats.uniqueRecordsCount)
        assertEquals(4, stats.storedVectorsCount)
        assertEquals(180, stats.retentionDays)
        assertNotNull(stats.oldestRecordMs)

        // Verify 7 / 30 / 90 day horizon queries
        assertEquals(1, repo.observeMarketPulse(flowOf(MarketPulseFilter(horizon = MarketTimeHorizon.WEEK_7))).first().uniquePostsCount)
        assertEquals(2, repo.observeMarketPulse(flowOf(MarketPulseFilter(horizon = MarketTimeHorizon.MONTH_30))).first().uniquePostsCount)
        assertEquals(3, repo.observeMarketPulse(flowOf(MarketPulseFilter(horizon = MarketTimeHorizon.QUARTER_90))).first().uniquePostsCount)

        // Retrospective re-classification via stored INT8 vectors
        val customCat = CustomInterestCategory(
            id = "custom_solar_agri",
            name = "الري بالطاقة الشمسية",
            seedPhrases = "ألواح طاقة شمسية ري زراعي طلمبات غاطسة"
        )
        val updatedCount = repo.reclassifyHistoricalRecords(listOf(customCat))
        assertTrue("Expected at least 1 historical record reclassified via stored INT8 vector", updatedCount >= 1)
        assertTrue(dao.getAllRecordsOnce().any { it.categoryId == "custom_solar_agri" })

        // Anonymized UTF-8 BOM CSV export must NEVER leak raw text
        val csv = repo.buildCsvExportReport(MarketPulseFilter(horizon = MarketTimeHorizon.QUARTER_90), nowMs = now)
        assertTrue(csv.startsWith("\uFEFF"))
        assertTrue(csv.contains("فرصة تجارية"))
        assertFalse(csv.contains(secretRaw))

        // Full 1-tap wipe
        repo.clearAllMarketData()
        val afterWipe = repo.observeDatabaseStats().first()
        assertEquals(0, afterWipe.uniqueRecordsCount)
        assertEquals(0, afterWipe.storedVectorsCount)
    }
}
