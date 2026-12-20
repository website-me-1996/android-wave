package com.example

import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.example.data.MarketIntelligenceRepository
import com.example.data.local.WaveMarketDatabase
import com.example.domain.model.AnalysisMode
import com.example.domain.model.CustomInterestCategory
import com.example.domain.model.MarketPulseFilter
import com.example.domain.model.MarketTimeHorizon
import com.example.engine.LocalSemanticFallbackEmbedder
import com.example.engine.StrictProductionEmbedder
import com.example.engine.cosineSimilarity
import com.example.engine.market.EmbeddingQuantizer
import com.example.engine.market.MarketIntelligenceEngine
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.runBlocking
import org.json.JSONObject
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class RoomMarketDatabaseTest {

    private lateinit var database: WaveMarketDatabase
    private lateinit var embedder: LocalSemanticFallbackEmbedder
    private lateinit var engine: MarketIntelligenceEngine
    private lateinit var repository: MarketIntelligenceRepository

    @Before
    fun setUp() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        database = Room.inMemoryDatabaseBuilder(context, WaveMarketDatabase::class.java)
            .allowMainThreadQueries()
            .build()
        embedder = LocalSemanticFallbackEmbedder()
        engine = MarketIntelligenceEngine { embedder }
        repository = MarketIntelligenceRepository(
            dao = database.marketIntelligenceDao(),
            engine = engine,
            dbSizeBytesProvider = { 16_384L }
        )
    }

    @After
    fun tearDown() {
        database.close()
    }

    @Test
    fun `int8 embedding quantizer compacts 384 dims to 388 bytes with high cosine fidelity`() {
        val original = embedder.analyze("عاوز أشتري لابتوب مستعمل للبرمجة في الإسكندرية في حدود 15 ألف جنيه").embedding
        assertEquals(384, original.size)

        val blob = EmbeddingQuantizer.quantizeToInt8(original)
        assertEquals(388, blob.size)
        assertTrue(EmbeddingQuantizer.isValidBlob(blob))

        val restored = EmbeddingQuantizer.dequantizeFromInt8(blob)
        assertEquals(384, restored.size)
        val sim = cosineSimilarity(original, restored)
        assertTrue("Expected cosine similarity >= 0.995 after INT8 round-trip, got $sim", sim >= 0.995f)
    }

    @Test
    fun `room repository deduplicates repeated posts and persists int8 semantic vectors`() = runBlocking {
        val now = System.currentTimeMillis()
        val rawPost = "يا جماعة حد يعرف مكان في إسكندرية بيبيع لابتوب مستعمل للبرمجة في حدود 15 ألف جنيه؟"

        repository.analyzeAndRecordPost(rawPostText = rawPost, groupOrSourceName = "سوق إسكندرية", wasFiltered = true, nowMs = now)
        // Re-evaluating the exact same post must not inflate counts
        repository.analyzeAndRecordPost(rawPostText = rawPost, groupOrSourceName = "سوق إسكندرية", wasFiltered = true, nowMs = now + 5_000L)

        val stats = repository.observeDatabaseStats().first()
        assertEquals(1, stats.uniqueRecordsCount)
        assertEquals(1, stats.storedVectorsCount)
        assertEquals(180, stats.retentionDays)

        val stored = database.marketIntelligenceDao().getAllRecordsWithVectorsOnce()
        assertEquals(1, stored.size)
        assertNotNull(stored.first().embeddingBlob)
        assertEquals(388, stored.first().embeddingBlob?.size)
        assertEquals(2, stored.first().duplicateCount)
        assertEquals(embedder.modelVersion, stored.first().modelVersion)
        assertEquals(384, stored.first().embeddingDim)
    }

    @Test
    fun `room tracks 7 to 90 day horizons and prunes records older than 180 days`() = runBlocking {
        val now = System.currentTimeMillis()
        val dayMs = 86_400_000L

        repository.analyzeAndRecordPost(
            rawPostText = "حد يعرف كورس برمجة للأطفال في الإسكندرية يكون عملي ومناسب؟",
            nowMs = now - 2 * dayMs
        )
        repository.analyzeAndRecordPost(
            rawPostText = "عاوز أشتري لابتوب مستعمل للبرمجة في الإسكندرية بميزانية 15 ألف جنيه",
            nowMs = now - 20 * dayMs
        )
        repository.analyzeAndRecordPost(
            rawPostText = "محتاج شركة طاقة شمسية وطاقة بديلة في الصعيد بسبب انقطاع الكهرباء",
            nowMs = now - 70 * dayMs
        )
        // Baseline record at 120 days (must survive 180-day pruning for 90-day comparison!)
        repository.analyzeAndRecordPost(
            rawPostText = "حد يعرف مركز صيانة موبايلات كويس في القاهرة لأن البطارية ضعيفة جدًا؟",
            nowMs = now - 120 * dayMs
        )
        // Expired record at 195 days (must be pruned!)
        repository.analyzeAndRecordPost(
            rawPostText = "بدور على شقة إيجار في المنصورة في حدود 4000 جنيه قريبة من الجامعة",
            nowMs = now - 195 * dayMs
        )

        val prunedCount = repository.pruneExpiredRecords(nowMs = now)
        assertEquals(1, prunedCount)

        val statsAfterPrune = repository.observeDatabaseStats().first()
        assertEquals(4, statsAfterPrune.uniqueRecordsCount)

        val pulse7 = repository.observeMarketPulse(flowOf(MarketPulseFilter(horizon = MarketTimeHorizon.WEEK_7))).first()
        val pulse30 = repository.observeMarketPulse(flowOf(MarketPulseFilter(horizon = MarketTimeHorizon.MONTH_30))).first()
        val pulse90 = repository.observeMarketPulse(flowOf(MarketPulseFilter(horizon = MarketTimeHorizon.QUARTER_90))).first()

        assertEquals(1, pulse7.uniquePostsCount)
        assertEquals(2, pulse30.uniquePostsCount)
        assertEquals(3, pulse90.uniquePostsCount)
    }

    @Test
    fun `stored int8 vectors enable retrospective reclassification when new custom category is added`() = runBlocking {
        val now = System.currentTimeMillis()
        repository.analyzeAndRecordPost(
            rawPostText = "عاوز أشتري ألواح طاقة شمسية للري الزراعي وطلمبات غاطسة في مزرعة بالصعيد في حدود 50 ألف جنيه",
            nowMs = now
        )

        val newCustomCategory = CustomInterestCategory(
            id = "custom_agri_solar",
            name = "الري بالطاقة الشمسية",
            seedPhrases = "ألواح طاقة شمسية ري زراعي طلمبات غاطسة مزرعة"
        )

        val updatedCount = repository.reclassifyHistoricalRecords(listOf(newCustomCategory))
        assertEquals(1, updatedCount)

        val updatedRecord = database.marketIntelligenceDao().getAllRecordsOnce().first()
        assertEquals("custom_agri_solar", updatedRecord.categoryId)
        assertEquals("الري بالطاقة الشمسية", updatedRecord.categoryLabel)
    }

    @Test
    fun `json and csv exports produce structured anonymized reports and full wipe clears all tables`() = runBlocking {
        val now = System.currentTimeMillis()
        val secretRawSnippet = "عبارة سرية خاصة بالمستخدم لا يجب تصديرها حرفيًا"
        repository.analyzeAndRecordPost(
            rawPostText = "محتاج أشتري لابتوب مستعمل للبرمجة في الإسكندرية في حدود 15 ألف جنيه $secretRawSnippet",
            groupOrSourceName = "سوق كمبيوتر إسكندرية",
            nowMs = now
        )

        val filter = MarketPulseFilter(horizon = MarketTimeHorizon.MONTH_30)
        val jsonReport = repository.buildJsonExportReport(filter, nowMs = now)
        val parsed = JSONObject(jsonReport)

        assertEquals(3, parsed.getInt("schemaVersion"))
        assertEquals(180, parsed.getInt("retentionDays"))
        assertEquals(1, parsed.getJSONObject("summary").getInt("totalStoredRecords"))
        assertEquals(1, parsed.getJSONObject("summary").getInt("storedSemanticVectors"))
        assertTrue(parsed.getJSONArray("opportunities").length() >= 1)
        assertFalse("Raw post text must NEVER be exported into JSON", jsonReport.contains(secretRawSnippet))

        val csvReport = repository.buildCsvExportReport(filter, nowMs = now)
        assertTrue("CSV must start with UTF-8 BOM for Arabic Excel support", csvReport.startsWith("\uFEFF"))
        assertTrue(csvReport.contains("فرصة تجارية"))
        assertTrue(csvReport.contains("سجل دلالي"))
        assertFalse("Raw post text must NEVER be exported into CSV", csvReport.contains(secretRawSnippet))

        // Full 1-tap privacy wipe must clear all tables
        repository.clearAllMarketData()
        val statsAfterWipe = repository.observeDatabaseStats().first()
        assertEquals(0, statsAfterWipe.uniqueRecordsCount)
        assertEquals(0, statsAfterWipe.storedVectorsCount)
        assertEquals(0, statsAfterWipe.discoveredClustersCount)
        assertEquals(0, statsAfterWipe.dailyStatsCount)
    }

    @Test
    fun `room v3 skips unavailable semantic posts and refuses cross-model reclassification`() = runBlocking {
        // 1. Strict UNAVAILABLE embedder must NEVER persist fake semantic records into Room
        val unavailableEngine = MarketIntelligenceEngine { StrictProductionEmbedder(null) }
        val unavailableRepo = MarketIntelligenceRepository(
            dao = database.marketIntelligenceDao(),
            engine = unavailableEngine
        )
        val unavailAnalysis = unavailableRepo.analyzeAndRecordPost(
            rawPostText = "عاوز أشتري لابتوب مستعمل للبرمجة في الإسكندرية في حدود 15 ألف جنيه"
        )
        assertEquals(AnalysisMode.UNAVAILABLE, unavailAnalysis?.analysisMode)
        assertEquals(0, database.marketIntelligenceDao().getAllRecordsOnce().size)

        // 2. Insert a legacy v2 record with a mismatched modelVersion and verify reclassification skips it safely
        val sampleVec = embedder.analyze("ألواح طاقة شمسية للري الزراعي").embedding
        database.marketIntelligenceDao().insertInsightIfNew(
            com.example.data.local.MarketInsightRecordEntity(
                fingerprintHash = 999_888L,
                analyzedAtMs = System.currentTimeMillis(),
                dayKey = "2026-12-06",
                categoryId = "energy_home",
                categoryLabel = "الطاقة البديلة والمنزل",
                subTopicLabel = "الطاقة الشمسية",
                intentName = "PURCHASE_INTENT",
                sentimentName = "NEUTRAL",
                painPointTag = null,
                extractedEntity = "الطاقة الشمسية والبديلة",
                extractedPurpose = null,
                budgetAmountEgp = 50_000,
                topicLocation = "الصعيد",
                sourceLocation = null,
                explicitAudienceCueName = null,
                wasFiltered = false,
                discoveredClusterId = null,
                embeddingBlob = EmbeddingQuantizer.quantizeToInt8(sampleVec),
                modelVersion = "different-incompatible-model-v0",
                embeddingDim = 384,
                similarityScore = 0.7f,
                analysisMethod = "HYBRID",
                duplicateCount = 1
            )
        )

        val customCat = CustomInterestCategory(
            id = "custom_solar_v3",
            name = "الري بالطاقة الشمسية",
            seedPhrases = "ألواح طاقة شمسية للري الزراعي"
        )
        val summary = repository.reclassifyHistoricalRecordsDetailed(listOf(customCat))
        assertEquals(0, summary.updatedCount)
        assertEquals(1, summary.skippedIncompatibleCount)
        val untouched = database.marketIntelligenceDao().getAllRecordsOnce().first { it.fingerprintHash == 999_888L }
        assertEquals("energy_home", untouched.categoryId)
    }
}
