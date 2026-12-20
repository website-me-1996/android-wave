package com.example

import com.example.domain.model.CustomInterestCategory
import com.example.domain.model.DiscoveredClusterStatus
import com.example.domain.model.DiscoveredTopicCluster
import com.example.domain.model.ExplicitAudienceCue
import com.example.domain.model.LocationFilterScope
import com.example.domain.model.MarketIntent
import com.example.domain.model.MarketPulseFilter
import com.example.domain.model.MarketSentiment
import com.example.domain.model.MarketTimeHorizon
import com.example.engine.ArabicTextNormalizer
import com.example.engine.LocalSemanticFallbackEmbedder
import com.example.engine.market.MarketIntelligenceEngine
import com.example.engine.market.MarketIntentAndEntityAnalyzer
import com.example.ui.PauseLockPolicy
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

class MarketIntelligenceAndLockTest {

    @Test
    fun `franco arabic normalizer converts egyptian franco text into normalized arabic tokens`() {
        val rawFranco = "3ayz laptop mosta3mal fe alex b 15000 egp lel barmaga"
        val normalized = ArabicTextNormalizer.normalizeWithFranco(rawFranco)

        assertTrue("Expected 'عاوز' from 3ayz, got: $normalized", normalized.contains("عاوز"))
        assertTrue("Expected 'لابتوب' from laptop, got: $normalized", normalized.contains("لابتوب"))
        assertTrue("Expected 'الاسكندريه' from alex, got: $normalized", normalized.contains("الاسكندريه"))
        assertTrue("Expected '15000' preserved, got: $normalized", normalized.contains("15000"))

        val extraction = MarketIntentAndEntityAnalyzer.analyze(rawFranco)
        assertEquals("الإسكندرية", extraction.topicLocation)
        assertEquals(15_000, extraction.budgetAmountEgp)
        assertEquals("لابتوب مستعمل", extraction.extractedEntity)
    }

    @Test
    fun `multi dimensional analyzer extracts full commercial structure from alexandria laptop post`() {
        val post = "يا جماعة حد يعرف مكان في إسكندرية بيبيع لابتوب مستعمل للبرمجة في حدود 15 ألف جنيه؟ كل الأسعار بقت مبالغ فيها."
        val result = MarketIntentAndEntityAnalyzer.analyze(
            rawPostText = post,
            groupOrSourceName = "جروب مطوري القاهرة"
        )

        assertEquals(MarketIntent.PURCHASE_INTENT, result.intent)
        assertEquals(MarketSentiment.COMPLAINT, result.sentiment)
        assertEquals("لابتوب مستعمل", result.extractedEntity)
        assertEquals("البرمجة", result.extractedPurpose)
        assertEquals(15_000, result.budgetAmountEgp)
        assertEquals("الإسكندرية", result.topicLocation)
        assertEquals("القاهرة", result.sourceLocation)
        assertEquals("ارتفاع الأسعار", result.painPointTag)
    }

    @Test
    fun `intent analyzer accurately distinguishes all 8 market intents`() {
        assertEquals(
            MarketIntent.PRODUCT_SEARCH,
            MarketIntentAndEntityAnalyzer.analyze("حد يعرف لابتوب كويس للبرمجة؟").intent
        )
        assertEquals(
            MarketIntent.PURCHASE_INTENT,
            MarketIntentAndEntityAnalyzer.analyze("عاوز أشتري موبايل في حدود 10 آلاف جنيه").intent
        )
        assertEquals(
            MarketIntent.COMPLAINT,
            MarketIntentAndEntityAnalyzer.analyze("الموبايل ده بطاريته سيئة جدًا وبيسخن بسرعة").intent
        )
        assertEquals(
            MarketIntent.SERVICE_SEARCH,
            MarketIntentAndEntityAnalyzer.analyze("حد يعرف كورس برمجة للأطفال يكون كويس؟").intent
        )
        assertEquals(
            MarketIntent.JOB_HIRING,
            MarketIntentAndEntityAnalyzer.analyze("مطلوب مبرمج Angular للعمل عن بعد بدوام كامل").intent
        )
        assertEquals(
            MarketIntent.POSITIVE_EXPERIENCE,
            MarketIntentAndEntityAnalyzer.analyze("جربت المنتج ده وعجبني جدًا بصراحة ممتاز").intent
        )
        assertEquals(
            MarketIntent.SELL_OFFER,
            MarketIntentAndEntityAnalyzer.analyze("للبيع لابتوب بحالة ممتازة للتواصل واتساب").intent
        )
        assertEquals(
            MarketIntent.DISCUSSION_NEWS,
            MarketIntentAndEntityAnalyzer.analyze("الذكاء الاصطناعي هيستبدل المبرمجين خلال السنوات القادمة").intent
        )
    }

    @Test
    fun `dual location separates topic vs source and explicit audience cue avoids guessing`() {
        val neutralPost = MarketIntentAndEntityAnalyzer.analyze(
            rawPostText = "محتاج أشتري شقة إيجار في المنصورة في حدود 5000 جنيه",
            groupOrSourceName = "سوق العقارات - القاهرة"
        )
        assertEquals("الدلتا والمنصورة", neutralPost.topicLocation)
        assertEquals("القاهرة", neutralPost.sourceLocation)
        assertNull("Should not guess audience/age when no explicit cue exists", neutralPost.explicitAudienceCue)

        val parentsPost = MarketIntentAndEntityAnalyzer.analyze(
            rawPostText = "حد يعرف كورس برمجة لأطفالي في الإسكندرية يكون عملي ومناسب للابتدائي؟"
        )
        assertEquals(ExplicitAudienceCue.PARENTS_KIDS, parentsPost.explicitAudienceCue)
        assertEquals("الإسكندرية", parentsPost.topicLocation)
    }

    @Test
    fun `incremental clustering discovers emerging offline ai topic and supports custom categories`() {
        val embedder = LocalSemanticFallbackEmbedder()
        val engine = MarketIntelligenceEngine { embedder }
        val baseTime = 1_750_000_000_000L

        val offlinePosts = listOf(
            "عاوز بديل ChatGPT يشتغل من غير نت على الموبايل",
            "هل فيه نموذج ذكاء صناعي للموبايل يشتغل بدون نت وبدون API؟",
            "إزاي أشغل LLM محليًا على أندرويد باستخدام ONNX؟"
        )

        var lastCluster: MarketIntelligenceEngine.EmergingClusterSnapshot? = null
        offlinePosts.forEachIndexed { idx, text ->
            val bundle = engine.analyzePost(rawPostText = text, nowMs = baseTime + idx * 60_000L)
            assertNotNull("Expected emerging cluster candidate for offline AI niche", bundle.updatedCluster)
            lastCluster = bundle.updatedCluster
        }

        assertNotNull(lastCluster)
        assertTrue(
            "Expected incremental cluster to merge >= 2 unique posts, got ${lastCluster?.uniquePostCount}",
            (lastCluster?.uniquePostCount ?: 0) >= 2
        )

        // Custom user category should capture domain-specific seed phrases
        val customCats = listOf(
            CustomInterestCategory(
                id = "custom_solar",
                name = "مزارع الطاقة الشمسية",
                seedPhrases = "ألواح شمسية ري زراعي طلمبات غاطسة بطاريات ليثيوم"
            )
        )
        val customBundle = engine.analyzePost(
            rawPostText = "عاوز أشتري ألواح شمسية لتشغيل طلمبات غاطسة في مزرعة بالصعيد في حدود 40 ألف جنيه",
            customCategories = customCats,
            nowMs = baseTime + 300_000L
        )
        assertEquals("custom_solar", customBundle.analysis.categoryId)
        assertEquals("مزارع الطاقة الشمسية", customBundle.analysis.categoryLabel)
        assertEquals(40_000, customBundle.analysis.budgetAmountEgp)
    }

    @Test
    fun `market pulse snapshot computes demand vs supply gap, growth, dual location filter, and 7-day chart`() {
        val embedder = LocalSemanticFallbackEmbedder()
        val engine = MarketIntelligenceEngine { embedder }
        val dayMs = 86_400_000L
        val nowMs = 1_750_000_000_000L
        val fmt = SimpleDateFormat("yyyy-MM-dd", Locale.US)

        fun rec(
            id: Long,
            daysAgo: Int,
            subTopic: String,
            intent: MarketIntent,
            topicLoc: String?,
            sourceLoc: String? = null,
            budget: Int? = null,
            pain: String? = null,
            filtered: Boolean = false
        ) = MarketIntelligenceEngine.StoredInsightRecord(
            fingerprintHash = id,
            analyzedAtMs = nowMs - daysAgo * dayMs,
            dayKey = fmt.format(Date(nowMs - daysAgo * dayMs)),
            categoryId = "education_courses",
            categoryLabel = "التعليم والدورات",
            subTopicLabel = subTopic,
            intent = intent,
            sentiment = if (pain != null) MarketSentiment.COMPLAINT else MarketSentiment.NEUTRAL,
            painPointTag = pain,
            extractedEntity = subTopic,
            extractedPurpose = "تعليم الأطفال",
            budgetAmountEgp = budget,
            topicLocation = topicLoc,
            sourceLocation = sourceLoc,
            explicitAudienceCue = ExplicitAudienceCue.PARENTS_KIDS,
            wasFiltered = filtered,
            discoveredClusterId = null
        )

        val records = listOf(
            // Current 30-day window: strong demand for kids coding in Alexandria (4 demand, 1 supply)
            rec(1, 1, "كورس برمجة للأطفال", MarketIntent.SERVICE_SEARCH, "الإسكندرية", "القاهرة", 3500, "ارتفاع الأسعار", filtered = true),
            rec(2, 2, "كورس برمجة للأطفال", MarketIntent.PURCHASE_INTENT, "الإسكندرية", "القاهرة", 4500, "صعوبة إيجاد مكان موثوق"),
            rec(3, 3, "كورس برمجة للأطفال", MarketIntent.SERVICE_SEARCH, "الإسكندرية", "البحيرة والإسكندرية", 4000, "ارتفاع الأسعار"),
            rec(4, 4, "كورس برمجة للأطفال", MarketIntent.COMPLAINT, "الإسكندرية", "البحيرة والإسكندرية", null, "ارتفاع الأسعار", filtered = true),
            rec(5, 5, "كورس برمجة للأطفال", MarketIntent.SELL_OFFER, "الإسكندرية", "القاهرة"),
            // Previous 30-day window (35..50 days ago): only 2 posts -> strong positive growth
            rec(6, 35, "كورس برمجة للأطفال", MarketIntent.SERVICE_SEARCH, "الإسكندرية", "القاهرة"),
            rec(7, 40, "كورس برمجة للأطفال", MarketIntent.DISCUSSION_NEWS, "الإسكندرية", "القاهرة")
        )

        val emergingCluster = DiscoveredTopicCluster(
            clusterId = "cl_offline_ai",
            suggestedTitle = "أدوات ذكاء اصطناعي محلية",
            sampleKeywords = listOf("محلي", "onnx", "بدون نت"),
            uniquePostCount = 3,
            demandPostCount = 3,
            status = DiscoveredClusterStatus.CANDIDATE,
            lastSeenAtMs = nowMs
        )

        val snapshotAll = engine.computeMarketPulseSnapshot(
            records = records,
            discoveredClusters = listOf(emergingCluster),
            dailyBrowsingMap = emptyMap(),
            filter = MarketPulseFilter(horizon = MarketTimeHorizon.MONTH_30),
            nowMs = nowMs
        )

        assertEquals(5, snapshotAll.uniquePostsCount)
        assertEquals(4, snapshotAll.totalDemandPosts)
        assertEquals(1, snapshotAll.totalSupplyPosts)
        assertEquals(7, snapshotAll.weeklyBrowsingPoints.size)
        assertEquals(1, snapshotAll.discoveredClusters.size)
        assertTrue(snapshotAll.topOpportunities.isNotEmpty())

        val topOpp = snapshotAll.topOpportunities.first()
        assertEquals("كورس برمجة للأطفال", topOpp.title)
        assertEquals(4, topOpp.demandPostCount)
        assertEquals(1, topOpp.supplyOfferCount)
        assertEquals(4000, topOpp.averageBudgetEgp)
        assertTrue("Expected positive growth > 0, got ${topOpp.growthPercent}", topOpp.growthPercent > 0)
        assertTrue(topOpp.geographicScope.contains("الإسكندرية"))

        // Dual Location Filter: TOPIC_LOCATION_ONLY for القاهرة should return 0 (since القاهرة was only sourceLocation!)
        val topicOnlyCairo = engine.computeMarketPulseSnapshot(
            records = records,
            discoveredClusters = emptyList(),
            dailyBrowsingMap = emptyMap(),
            filter = MarketPulseFilter(
                horizon = MarketTimeHorizon.MONTH_30,
                selectedLocation = "القاهرة",
                locationScope = LocationFilterScope.TOPIC_LOCATION_ONLY
            ),
            nowMs = nowMs
        )
        assertEquals(0, topicOnlyCairo.uniquePostsCount)

        // SOURCE_LOCATION_ONLY for القاهرة should return the 3 records posted inside Cairo groups
        val sourceOnlyCairo = engine.computeMarketPulseSnapshot(
            records = records,
            discoveredClusters = emptyList(),
            dailyBrowsingMap = emptyMap(),
            filter = MarketPulseFilter(
                horizon = MarketTimeHorizon.MONTH_30,
                selectedLocation = "القاهرة",
                locationScope = LocationFilterScope.SOURCE_LOCATION_ONLY
            ),
            nowMs = nowMs
        )
        assertEquals(3, sourceOnlyCairo.uniquePostsCount)
    }

    @Test
    fun `pause lock policy enforces 30 minute lock and formats calm arabic countdown`() {
        val start = 1_000_000L

        // Immediately after starting: locked for full 30 minutes
        assertFalse(PauseLockPolicy.isPauseUnlocked(start, nowMs = start))
        assertEquals(PauseLockPolicy.LOCK_DURATION_MS, PauseLockPolicy.remainingLockMs(start, nowMs = start))
        assertEquals("بعد 30 د", PauseLockPolicy.formatRemainingArabic(PauseLockPolicy.remainingLockMs(start, start)))

        // After 15 minutes: still locked with 15 minutes remaining
        val after15Min = start + 15 * 60_000L
        assertFalse(PauseLockPolicy.isPauseUnlocked(start, nowMs = after15Min))
        assertEquals(15 * 60_000L, PauseLockPolicy.remainingLockMs(start, nowMs = after15Min))
        assertEquals("بعد 15 د", PauseLockPolicy.formatRemainingArabic(PauseLockPolicy.remainingLockMs(start, after15Min)))

        // After 29 min 30 sec: still locked, displays "بعد 1 د"
        val after29m30s = start + 29 * 60_000L + 30_000L
        assertFalse(PauseLockPolicy.isPauseUnlocked(start, nowMs = after29m30s))
        assertEquals("بعد 1 د", PauseLockPolicy.formatRemainingArabic(PauseLockPolicy.remainingLockMs(start, after29m30s)))

        // At exactly 30 minutes: unlocked
        val after30Min = start + 30 * 60_000L
        assertTrue(PauseLockPolicy.isPauseUnlocked(start, nowMs = after30Min))
        assertEquals(0L, PauseLockPolicy.remainingLockMs(start, nowMs = after30Min))
        assertEquals("متاح الآن", PauseLockPolicy.formatRemainingArabic(0L))
    }
}
