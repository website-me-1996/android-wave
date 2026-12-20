package com.example

import com.example.domain.model.E5InputPrefix
import com.example.domain.model.FeedPost
import com.example.domain.model.FeedPriorityBucket
import com.example.domain.model.FilterAction
import com.example.domain.model.FilteringConfig
import com.example.domain.model.FilteringPhase
import com.example.domain.model.RepetitionClassification
import com.example.domain.model.TopicOverride
import com.example.engine.ArabicTextNormalizer
import com.example.engine.CompositeLocalEmbedder
import com.example.engine.LocalSemanticFallbackEmbedder
import com.example.engine.OcrStatus
import com.example.engine.OnnxMultilingualE5Embedder
import com.example.engine.OnnxPaddleOcrEngine
import com.example.engine.PerceptualHasher
import com.example.engine.SemanticAnalysisVector
import com.example.engine.SemanticEmbedder
import com.example.engine.WaveFilteringEngine
import com.example.engine.cosineSimilarity
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.util.concurrent.Callable
import java.util.concurrent.CountDownLatch
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger

class WaveEngineUnitTest {

    private fun makePost(
        id: String,
        text: String,
        imageHash: Long? = null
    ) = FeedPost(
        id = id,
        author = "كاتب",
        sourceLabel = "اختبار",
        timestampLabel = "الآن",
        text = text,
        imagePerceptualHash = imageHash
    )

    @Test
    fun `arabic and egyptian text normalizer unifies orthography and strips diacritics`() {
        val rawA = "الذَّكَاءُ الإصْطِنَاعِيُّ سَيَسْتَبْدِلُ المُبَرْمِجِينَ"
        val rawB = "الذكاء الاصطناعي سيستبدل المبرمجين"
        assertEquals(ArabicTextNormalizer.normalize(rawB), ArabicTextNormalizer.normalize(rawA))

        val tatweel = "بـــرمجـــة وتطـــوير"
        assertEquals("برمجه وتطوير", ArabicTextNormalizer.normalize(tatweel))

        val egyptian = "بصراحة الـ AI هيقعد المبرمجين في البيت"
        val tokens = ArabicTextNormalizer.tokenize(egyptian)
        assertTrue(tokens.contains("ai"))
        assertTrue(tokens.contains("مبرمجين"))
    }

    @Test
    fun `semantic repetition groups differently worded Arabic AI job posts while separating Angular tutorial`() {
        val embedder = LocalSemanticFallbackEmbedder()

        val post1 = embedder.analyze("الذكاء الاصطناعي سيستبدل المبرمجين خلال السنوات القادمة")
        val post2 = embedder.analyze("انتهى مستقبل مطوري البرمجيات التقليديين مع أدوات الذكاء الاصطناعي")
        val post3English = embedder.analyze("Software engineers are being replaced by AI coding agents")
        val angularTutorial = embedder.analyze("شرح استخدام الذكاء الاصطناعي في تطوير تطبيقات Angular بخطوات عملية")

        val simSameTopic = cosineSimilarity(post1.embedding, post2.embedding)
        val simCrossLingual = cosineSimilarity(post1.embedding, post3English.embedding)
        val simDifferentTopic = cosineSimilarity(post1.embedding, angularTutorial.embedding)

        assertTrue("Expected high similarity between paraphrased AI-jobs posts, got $simSameTopic", simSameTopic >= 0.72f)
        assertTrue("Expected cross-lingual similarity, got $simCrossLingual", simCrossLingual >= 0.72f)
        assertTrue("Expected low similarity for Angular tutorial, got $simDifferentTopic", simDifferentTopic < 0.55f)
        assertEquals(post1.dominantFrameKey, post2.dominantFrameKey)
        assertNotEquals(post1.dominantFrameKey, angularTutorial.dominantFrameKey)
    }

    @Test
    fun `duplicate post detection catches exact text duplicates, perceptual image near-duplicates, and prevents scroll-back double counting`() {
        var now = 1_000_000L
        val engine = WaveFilteringEngine(LocalSemanticFallbackEmbedder()) { now }
        val config = FilteringConfig()

        val p1 = makePost("p1", "الذكاء الاصطناعي سيستبدل المبرمجين قريبًا في سوق العمل")
        val d1 = engine.evaluate(p1, config)
        assertEquals(FilterAction.ALLOW, d1.action)

        // Scroll-back / re-render of same post ID must NOT double-count
        val d1Again = engine.evaluate(p1, config)
        assertEquals(d1.action, d1Again.action)
        assertEquals(1, engine.statsFlow.value.analyzedPosts)

        // Exact text duplicate under a different post ID
        val p2 = makePost("p2", "الذَّكَاءُ الإصْطِنَاعِيُّ سيستبدل المبرمجين قريبًا في سوق العمل!")
        val d2 = engine.evaluate(p2, config)
        assertEquals(RepetitionClassification.EXACT_DUPLICATE, d2.classification)
        assertEquals(2, engine.statsFlow.value.analyzedPosts)

        // Perceptual hash near-duplicate (Hamming distance 1)
        val gradA = IntArray(72) { idx -> 200 - (idx % 9) * 20 }
        val hashA = PerceptualHasher.computeDHashFromGrayscale9x8(gradA)
        val hashNear = hashA xor 1L // 1 bit flipped
        assertEquals(1, PerceptualHasher.hammingDistance(hashA, hashNear))
        assertTrue(PerceptualHasher.isNearDuplicate(hashA, hashNear))

        val img1 = makePost("img1", "صورة ميم متداولة عن يوم الأحد والشغل", imageHash = hashA)
        val img2 = makePost("img2", "نفس الصورة مع تعليق مختلف تمامًا", imageHash = hashNear)
        val imgDec1 = engine.evaluate(img1, config)
        val imgDec2 = engine.evaluate(img2, config)
        assertEquals(imgDec1.topicId, imgDec2.topicId)
        assertEquals(RepetitionClassification.EXACT_DUPLICATE, imgDec2.classification)
    }

    @Test
    fun `independent topic counters and phases do not interfere across distinct waves`() {
        var now = 1_000_000L
        val engine = WaveFilteringEngine(LocalSemanticFallbackEmbedder()) { now }
        val config = FilteringConfig(triggerCountInWindow = 4, rollingWindowSize = 10)

        // 4 posts about AI jobs -> triggers REDUCED on ai_jobs_replacement
        val aiTexts = listOf(
            "الذكاء الاصطناعي سيستبدل المبرمجين قريبًا في معظم الشركات",
            "انتهى مستقبل مطوري البرمجيات بسبب أدوات البرمجة الذكية",
            "بصراحة AI هيقعد المبرمجين في البيت وهيحصل تسريح واسع",
            "وظائف المبرمجين في خطر كبير مع تطور الذكاء الاصطناعي"
        )
        var aiTopicId: String? = null
        aiTexts.forEachIndexed { i, text ->
            val dec = engine.evaluate(makePost("ai_$i", text), config)
            aiTopicId = dec.topicId
        }

        // 2 posts about career achievements -> must remain NORMAL
        val ach1 = engine.evaluate(
            makePost("ach_1", "الحمد لله يسعدني انضمامي لفريق العمل الجديد كمهندس برمجيات"),
            config
        )
        val ach2 = engine.evaluate(
            makePost("ach_2", "فخور جدًا بحصولي على شهادة مهنية وترقيتي في الشركة"),
            config
        )

        assertNotNull(aiTopicId)
        assertNotEquals(aiTopicId, ach1.topicId)

        val aiWave = engine.getWaveById(aiTopicId!!)!!
        val achWave = engine.getWaveById(ach1.topicId!!)!!

        assertEquals(FilteringPhase.REDUCED, aiWave.phase)
        assertEquals(4, aiWave.similarPostCount)
        assertEquals(FilteringPhase.NORMAL, achWave.phase)
        assertEquals(2, achWave.similarPostCount)
        assertEquals(FilterAction.ALLOW, ach2.action)
    }

    @Test
    fun `state transitions follow NORMAL to REDUCED (two thirds collapsed) to LIMITED (1 per 30 min) and RECOVERY`() {
        var now = 10_000_000L
        val engine = WaveFilteringEngine(LocalSemanticFallbackEmbedder()) { now }
        val config = FilteringConfig(
            triggerCountInWindow = 4,
            rollingWindowSize = 10,
            reducedDurationMinutes = 10,
            limitedCooldownMinutes = 30
        )

        // Posts 1..3: NORMAL -> ALLOW
        assertEquals(FilterAction.ALLOW, engine.evaluate(makePost("t1", "الذكاء الاصطناعي سيستبدل المبرمجين في السوق"), config).action)
        assertEquals(FilterAction.ALLOW, engine.evaluate(makePost("t2", "انتهى مستقبل مطوري البرمجيات مع البرمجة التلقائية"), config).action)
        assertEquals(FilterAction.ALLOW, engine.evaluate(makePost("t3", "AI is replacing software engineers and coding jobs"), config).action)

        // Post 4: triggers REDUCED -> COLLAPSE
        val d4 = engine.evaluate(makePost("t4", "الذكاء الاصطناعي يهدد وظائف المبرمجين بشكل مباشر"), config)
        assertEquals(FilteringPhase.REDUCED, d4.phase)
        assertEquals(FilterAction.COLLAPSE, d4.action)
        val topicId = d4.topicId!!

        // Posts 5..7 within first 10 minutes: REDUCED collapses ~2/3 and allows ~1/3
        now += 2 * 60_000L
        val d5 = engine.evaluate(makePost("t5", "تسريح المبرمجين يتزايد بسبب أدوات الذكاء الاصطناعي"), config)
        val d6 = engine.evaluate(makePost("t6", "هل انتهى سوق العمل لمطوري البرمجيات فعلًا؟"), config)
        val d7 = engine.evaluate(makePost("t7", "الشركات تستبدل المبرمجين بأنظمة ذكاء اصطناعي جديدة"), config)
        val reducedActions = listOf(d5.action, d6.action, d7.action)
        assertTrue("Expected both collapsed and representative allowed in REDUCED", FilterAction.COLLAPSE in reducedActions)
        assertTrue("Expected some exposure retained in REDUCED", FilterAction.ALLOW_REPRESENTATIVE in reducedActions)

        // Advance past 10 minutes -> transitions to LIMITED
        now += 11 * 60_000L
        val d8 = engine.evaluate(makePost("t8", "استمرار موجة استبدال المبرمجين بالذكاء الاصطناعي هذا الأسبوع"), config)
        assertEquals(FilteringPhase.LIMITED, d8.phase)
        assertEquals(FilterAction.COLLAPSE, d8.action)

        // 15 minutes later (still < 30 min cooldown) -> still COLLAPSE
        now += 15 * 60_000L
        val d9 = engine.evaluate(makePost("t9", "نقاش آخر حول انتهاء وظائف البرمجة مع الذكاء الاصطناعي"), config)
        assertEquals(FilterAction.COLLAPSE, d9.action)

        // Advance past 30 minutes cooldown -> exact duplicate still collapsed, novel original post allowed as representative!
        now += 20 * 60_000L
        val dDupAfterCd = engine.evaluate(makePost("t10_dup", "استمرار موجة استبدال المبرمجين بالذكاء الاصطناعي هذا الأسبوع"), config)
        assertEquals(FilterAction.COLLAPSE, dDupAfterCd.action)

        val dNovelAfterCd = engine.evaluate(
            makePost("t10_novel", "دراسة جامعية جديدة حول مستقبل وظائف المبرمجين والذكاء الاصطناعي تكشف ارتفاع الطلب على هندسة الأنظمة بنسبة 28 بالمئة"),
            config
        )
        assertEquals(FilterAction.ALLOW_REPRESENTATIVE, dNovelAfterCd.action)

        // Recovery: browse 10 diverse unrelated posts to flush the rolling window
        val diversePosts = listOf(
            "رواية ثلاثية غرناطة لرضوى عاشور تجربة أدبية هادئة وجميلة",
            "تحضير القهوة المختصة بدرجة حرارة 92 مئوية يعطي نكهة متوازنة",
            "التصوير الفوتوغرافي في شارع المعز وقت الفجر يبرز جمال العمارة",
            "رحلة شتوية إلى واحة سيوة لمشاهدة النجوم والسماء الصافية",
            "تنظيم ملاحظات القراءة في دفتر ورقي يساعد على التركيز والهدوء",
            "وصفة صحية لتحضير شوربة العدس بالخضار الطازجة لفصل الشتاء",
            "زراعة النعناع والريحان في شرفة المنزل هواية مريحة للأعصاب",
            "المشي نصف ساعة صباحًا يحسن المزاج والنشاط اليومي بشكل ملحوظ",
            "زيارة المتحف المصري الكبير والتأمل في آثار الحضارة القديمة",
            "ترتيب المكتب وتقليل الفوضى البصرية يرفع الإنتاجية اليومية"
        )
        now += 15 * 60_000L
        diversePosts.forEachIndexed { idx, txt ->
            engine.evaluate(makePost("div_$idx", txt), config)
        }

        val recoveredWave = engine.getWaveById(topicId)!!
        assertEquals(FilteringPhase.RECOVERY, recoveredWave.phase)
    }

    @Test
    fun `user overrides (temporary allow, exclude topic, global pause) bypass collapsing immediately`() {
        var now = 5_000_000L
        val engine = WaveFilteringEngine(LocalSemanticFallbackEmbedder()) { now }
        val config = FilteringConfig(triggerCountInWindow = 3, rollingWindowSize = 10)

        engine.evaluate(makePost("o1", "الذكاء الاصطناعي سيستبدل المبرمجين قريبًا"), config)
        engine.evaluate(makePost("o2", "انتهى مستقبل مطوري البرمجيات في السوق"), config)
        val trigger = engine.evaluate(makePost("o3", "وظائف المبرمجين مهددة بالاستبدال بالذكاء الاصطناعي"), config)
        assertEquals(FilterAction.COLLAPSE, trigger.action)
        val topicId = trigger.topicId!!

        // 1. Temporary allow
        engine.allowTopicTemporarily(topicId, durationMinutes = 30L, config = config)
        val duringTempAllow = engine.evaluate(makePost("o4", "هل انتهى مستقبل المبرمجين بسبب الذكاء الاصطناعي؟"), config)
        assertEquals(FilterAction.BYPASS_OVERRIDDEN, duringTempAllow.action)

        // After 31 minutes temporary allow expires
        now += 31 * 60_000L
        val afterTempAllow = engine.evaluate(makePost("o5", "الذكاء الاصطناعي يهدد وظائف مطوري البرمجيات"), config)
        assertNotEquals(FilterAction.BYPASS_OVERRIDDEN, afterTempAllow.action)

        // 2. Permanent exclusion
        engine.setTopicExcluded(topicId, true, config)
        val excludedDec = engine.evaluate(makePost("o6", "تسريح المبرمجين واستبدالهم بالذكاء الاصطناعي"), config)
        assertEquals(FilterAction.BYPASS_OVERRIDDEN, excludedDec.action)
        assertEquals(TopicOverride.EXCLUDED, engine.getWaveById(topicId)!!.overrideState)

        // Reset to default
        engine.resetTopicToDefault(topicId, config)
        assertEquals(TopicOverride.NONE, engine.getWaveById(topicId)!!.overrideState)

        // 3. Global pause
        val pausedConfig = config.copy(filteringEnabled = false)
        val pausedDec = engine.evaluate(makePost("o7", "الذكاء الاصطناعي سيستبدل المبرمجين"), pausedConfig)
        assertEquals(FilterAction.BYPASS_PAUSED, pausedDec.action)
    }

    @Test
    fun `missing ONNX model assets are reported honestly without crashing and fallback works offline`() {
        val missingE5 = File("/nonexistent/e5_small_int8.onnx")
        val missingOcr = File("/nonexistent/paddle_ocr_rec_ar.onnx")

        val onnxE5 = OnnxMultilingualE5Embedder(missingE5, null)
        assertFalse(onnxE5.isOnnxModelLoaded)

        val composite = CompositeLocalEmbedder(onnxEmbedder = onnxE5)
        assertFalse(composite.isOnnxModelLoaded)
        assertTrue(composite.backendDisplayName.contains("اختباري"))

        // Offline analysis still works cleanly without any network
        val vec = composite.analyze("الذكاء الاصطناعي سيستبدل المبرمجين")
        assertEquals(384, vec.embedding.size)
        assertFalse(vec.isFromOnnxModel)

        val ocr = OnnxPaddleOcrEngine(missingOcr, null)
        assertFalse(ocr.isModelAvailable)
    }

    @Test
    fun `single post analysis failure safely returns ALLOW_ON_ERROR without blocking browsing`() {
        val failingEmbedder = object : SemanticEmbedder {
            override val isOnnxModelLoaded: Boolean = false
            override val backendDisplayName: String = "FailingTestEmbedder"
            override fun analyze(text: String, prefix: E5InputPrefix): SemanticAnalysisVector {
                throw IllegalStateException("Simulated tensor failure")
            }
        }
        val engine = WaveFilteringEngine(failingEmbedder)
        val decision = engine.evaluate(
            makePost("err_1", "منشور عربي طويل نسبيًا لاختبار التعامل الآمن مع الأخطاء"),
            FilteringConfig()
        )
        assertEquals(FilterAction.ALLOW_ON_ERROR, decision.action)
        assertNotNull(engine.statsFlow.value.lastError)
    }

    @Test
    fun `concurrent evaluations run inference outside state lock without double counting or race conditions`() {
        val delegate = LocalSemanticFallbackEmbedder()
        val activeInferCount = AtomicInteger(0)
        val peakParallelInfer = AtomicInteger(0)
        val bothInInferLatch = CountDownLatch(2)

        val parallelTrackingEmbedder = object : SemanticEmbedder {
            override val isOnnxModelLoaded: Boolean = false
            override val backendDisplayName: String = "ParallelTestEmbedder"
            override fun analyze(text: String, prefix: E5InputPrefix): SemanticAnalysisVector {
                val current = activeInferCount.incrementAndGet()
                peakParallelInfer.accumulateAndGet(current, Math::max)
                bothInInferLatch.countDown()
                // Brief wait proves two threads can execute embedder.analyze() simultaneously
                bothInInferLatch.await(150, TimeUnit.MILLISECONDS)
                return try {
                    delegate.analyze(text, prefix)
                } finally {
                    activeInferCount.decrementAndGet()
                }
            }
        }

        val engine = WaveFilteringEngine(parallelTrackingEmbedder)
        val config = FilteringConfig(triggerCountInWindow = 4, rollingWindowSize = 10)
        val pool = Executors.newFixedThreadPool(6)

        try {
            val sharedIdPost = makePost(
                "concurrent_shared_1",
                "الذكاء الاصطناعي سيستبدل المبرمجين خلال السنوات القادمة في سوق العمل"
            )
            val uniquePosts = listOf(
                makePost("c_1", "تحضير القهوة المختصة بدرجة حرارة متوازنة يمنح نكهة رائعة"),
                makePost("c_2", "رحلة شتوية جميلة إلى واحة سيوة لمشاهدة النجوم الساطعة"),
                makePost("c_3", "تنظيم ملاحظات القراءة في دفتر ورقي يساعد على التركيز والهدوء"),
                makePost("c_4", "التصوير الفوتوغرافي وقت الفجر يبرز جمال العمارة التاريخية")
            )

            // Launch 4 threads hammering the SAME post ID + 4 distinct posts concurrently
            val tasks = mutableListOf<Callable<Unit>>()
            repeat(4) {
                tasks.add(Callable {
                    engine.evaluate(sharedIdPost, config)
                    Unit
                })
            }
            uniquePosts.forEach { post ->
                tasks.add(Callable {
                    engine.evaluate(post, config)
                    Unit
                })
            }

            val futures = pool.invokeAll(tasks)
            futures.forEach { it.get(5, TimeUnit.SECONDS) }

            // Safe embedder hot-swap after concurrent evaluations
            engine.swapEmbedder(LocalSemanticFallbackEmbedder())
            val afterSwap = engine.evaluate(
                makePost("c_after_swap", "زراعة النعناع والريحان في شرفة المنزل هواية مريحة للغاية"),
                config
            )
            assertEquals(FilterAction.ALLOW, afterSwap.action)

            // Proves inference ran concurrently without blocking on a single monitor lock
            assertTrue(
                "Expected >= 2 concurrent embedder.analyze() executions, observed peak=${peakParallelInfer.get()}",
                peakParallelInfer.get() >= 2
            )
            // Exact unique count: 1 sharedIdPost + 4 uniquePosts + 1 afterSwap = 6 (zero double counting!)
            assertEquals(6, engine.statsFlow.value.analyzedPosts)
        } finally {
            pool.shutdownNow()
        }
    }

    @Test
    fun `evaluateAsync processes concurrent coroutines safely with Mutex and StateFlow without double counting`() = runBlocking {
        val engine = WaveFilteringEngine(LocalSemanticFallbackEmbedder())
        val config = FilteringConfig(triggerCountInWindow = 4, rollingWindowSize = 10)
        val duplicatePost = makePost(
            "async_dup_1",
            "الذكاء الاصطناعي سيستبدل المبرمجين خلال السنوات القادمة في سوق العمل"
        )
        val distinctPosts = (1..6).map { idx ->
            makePost(
                "async_unique_$idx",
                "منشور مستقل رقم $idx حول التصوير والقراءة والقهوة المختصة في القاهرة $idx"
            )
        }

        val scope = this
        val deferreds = buildList {
            repeat(5) {
                add(scope.async(Dispatchers.Default) {
                    engine.evaluateAsync(duplicatePost, config)
                })
            }
            distinctPosts.forEach { post ->
                add(scope.async(Dispatchers.Default) {
                    engine.evaluateAsync(post, config)
                })
            }
        }
        val decisions = deferreds.map { it.await() }

        assertEquals(11, decisions.size)
        // 1 duplicatePost + 6 distinctPosts = 7 unique analyzed posts
        assertEquals(7, engine.statsFlow.value.analyzedPosts)
    }

    @Test
    fun `per-post topic blocking hides ONLY politics post from same author and keeps sports visible`() {
        val engine = WaveFilteringEngine(LocalSemanticFallbackEmbedder())
        val config = FilteringConfig(
            blockedTopicIds = setOf("POLITICS")
        )

        val ahmedPolitics = FeedPost(
            id = "ahmed_pol_1",
            author = "أحمد",
            sourceLabel = "فيسبوك",
            timestampLabel = "الآن",
            text = "قرارات جديدة في البرلمان والحكومة حول الانتخابات المقبلة"
        )
        val ahmedSports = FeedPost(
            id = "ahmed_spr_1",
            author = "أحمد",
            sourceLabel = "فيسبوك",
            timestampLabel = "الآن",
            text = "فوز رائع للاهلي اليوم بهدف قاتل في الدقيقة الأخيرة من المباراة"
        )

        val polDecision = engine.evaluate(ahmedPolitics, config)
        val sprDecision = engine.evaluate(ahmedSports, config)

        assertEquals(FilterAction.COLLAPSE, polDecision.action)
        assertEquals(FeedPriorityBucket.BLOCKED_TOPIC, polDecision.priorityBucket)
        assertEquals("POLITICS", polDecision.matchedCatalogTopicId)
        assertEquals(
            "أُخفي منشور (سياسة) — باقي منشورات الكاتب ما زالت ظاهرة",
            polDecision.reason
        )

        // Same author "أحمد" posting Sports MUST remain visible!
        assertEquals(FilterAction.ALLOW, sprDecision.action)
        assertNotEquals(FeedPriorityBucket.BLOCKED_TOPIC, sprDecision.priorityBucket)
        assertEquals("SPORTS", sprDecision.matchedCatalogTopicId)
    }

    @Test
    fun `preferred topics and learned topicAffinityScores boost priority bucket and score`() {
        val engine = WaveFilteringEngine(LocalSemanticFallbackEmbedder())
        val config = FilteringConfig(
            preferredTopicIds = setOf("TECH_CODING"),
            topicAffinityScores = mapOf("LITERATURE_CULTURE" to 0.6f)
        )

        val techPost = makePost(
            "boost_tech",
            "شرح بناء تطبيق أندرويد حديث بلغة kotlin وهندسة البرمجيات"
        )
        val litPost = makePost(
            "boost_lit",
            "مراجعة رواية أدبية رائعة وملاحظات عن القراءة في معرض الكتاب"
        )
        val neutralPost = makePost(
            "neutral_post",
            "الجو لطيف اليوم مع فنجان قهوة دافئ في الصباح الباكر"
        )

        val techDecision = engine.evaluate(techPost, config)
        val litDecision = engine.evaluate(litPost, config)
        val neutralDecision = engine.evaluate(neutralPost, config)

        assertEquals(FilterAction.ALLOW, techDecision.action)
        assertEquals(FeedPriorityBucket.BOOSTED_INTEREST, techDecision.priorityBucket)
        assertTrue(techDecision.priorityScore > 0f)

        assertEquals(FilterAction.ALLOW, litDecision.action)
        assertEquals(FeedPriorityBucket.BOOSTED_INTEREST, litDecision.priorityBucket)
        assertTrue(litDecision.priorityScore > 0f)

        assertEquals(FilterAction.ALLOW, neutralDecision.action)
        assertEquals(FeedPriorityBucket.NORMAL, neutralDecision.priorityBucket)
    }

    @Test
    fun `focusOnlyOnInterests filters non-preferred topics while keeping preferred visible`() {
        val engine = WaveFilteringEngine(LocalSemanticFallbackEmbedder())
        val config = FilteringConfig(
            preferredTopicIds = setOf("SPORTS"),
            focusOnlyOnInterests = true
        )

        val sportsPost = makePost(
            "focus_sports",
            "مباراة قمة في الدوري اليوم وتشكيل المنتخب الوطني"
        )
        val comedyPost = makePost(
            "focus_comedy",
            "نكتة وموقف مضحك وكوميك ساخر عن يوم الأحد في الشغل"
        )
        val adsPost = makePost(
            "focus_ads",
            "إعلان عرض خاص وخصم 50 بالمئة وشحن مجاني اطلب الآن"
        )

        val sportsDec = engine.evaluate(sportsPost, config)
        val comedyDec = engine.evaluate(comedyPost, config)
        val adsDec = engine.evaluate(adsPost, config)

        assertEquals(FilterAction.ALLOW, sportsDec.action)
        assertEquals(FeedPriorityBucket.BOOSTED_INTEREST, sportsDec.priorityBucket)

        assertEquals(FilterAction.COLLAPSE, comedyDec.action)
        assertTrue(comedyDec.reason.contains("اهتماماتي فقط"))

        assertEquals(FilterAction.COLLAPSE, adsDec.action)
        assertTrue(adsDec.reason.contains("اهتماماتي فقط"))
    }

    @Test
    fun `custom blocked and preferred keywords work per post even without catalog topic match`() {
        val engine = WaveFilteringEngine(LocalSemanticFallbackEmbedder())
        val config = FilteringConfig(
            blockedKeywords = setOf("سبويلر"),
            preferredKeywords = setOf("قهوة مختصة")
        )

        val blockedKwPost = makePost(
            "kw_block_1",
            "تنبيه مهم جدًا سبويلر لنهاية الحلقة الأخيرة من المسلسل"
        )
        val boostedKwPost = makePost(
            "kw_boost_1",
            "تجربة تحضير قهوة مختصة بدرجة حرارة متوازنة في البيت"
        )

        val blockedDec = engine.evaluate(blockedKwPost, config)
        val boostedDec = engine.evaluate(boostedKwPost, config)

        assertEquals(FilterAction.COLLAPSE, blockedDec.action)
        assertEquals(FeedPriorityBucket.BLOCKED_TOPIC, blockedDec.priorityBucket)
        assertTrue(blockedDec.reason.contains("سبويلر"))

        assertEquals(FilterAction.ALLOW, boostedDec.action)
        assertEquals(FeedPriorityBucket.BOOSTED_INTEREST, boostedDec.priorityBucket)
        assertTrue(boostedDec.priorityScore > 0f)
    }

    @Test
    fun `changing preferences re-evaluates cached post id without double counting unique posts`() {
        val engine = WaveFilteringEngine(LocalSemanticFallbackEmbedder())
        val post = FeedPost(
            id = "reeval_1",
            author = "أحمد",
            sourceLabel = "فيسبوك",
            timestampLabel = "الآن",
            text = "قرارات جديدة من الحكومة والبرلمان حول الانتخابات"
        )

        val d1 = engine.evaluate(post, FilteringConfig())
        assertEquals(FilterAction.ALLOW, d1.action)
        assertEquals(1, engine.statsFlow.value.analyzedPosts)

        val d2 = engine.evaluate(post, FilteringConfig(blockedTopicIds = setOf("POLITICS")))
        assertEquals(FilterAction.COLLAPSE, d2.action)
        assertEquals(FeedPriorityBucket.BLOCKED_TOPIC, d2.priorityBucket)
        assertEquals(1, engine.statsFlow.value.analyzedPosts)
    }
}

