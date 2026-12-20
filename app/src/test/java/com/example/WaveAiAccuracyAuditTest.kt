package com.example

import com.example.domain.model.FeedPost
import com.example.domain.model.FeedPriorityBucket
import com.example.domain.model.FilterAction
import com.example.domain.model.FilteringConfig
import com.example.engine.LocalSemanticFallbackEmbedder
import com.example.engine.OnnxMultilingualE5Embedder
import com.example.engine.SemanticEmbedder
import com.example.engine.WaveFilteringEngine
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.util.Locale

class WaveAiAccuracyAuditTest {

    data class AuditCase(
        val id: String,
        val author: String,
        val text: String,
        val expectedBlocked: Boolean,
        val expectedCategoryHint: String
    )

    private val twentyPostBenchmark = listOf(
        // --- 7 True Positives (MUST be BLOCKED_TOPIC) ---
        AuditCase(
            id = "TP_POL_1",
            author = "أخبار اليوم",
            text = "مجلس النواب يوافق مبدئيًا على مشروع قانون جديد بعد جلسة برلمانية ساخنة بحضور الحكومة",
            expectedBlocked = true,
            expectedCategoryHint = "POLITICS"
        ),
        AuditCase(
            id = "TP_POL_2",
            author = "محلل",
            text = "مباحثات دبلوماسية عاجلة بين وزارة الخارجية والسفارة حول فرض عقوبات جديدة وتهدئة التوترات",
            expectedBlocked = true,
            expectedCategoryHint = "POLITICS"
        ),
        AuditCase(
            id = "TP_POL_3",
            author = "أحمد",
            text = "موعد الجولة الثانية من الانتخابات الرئاسية وإعلان نسب التصويت النهائية في اللجان",
            expectedBlocked = true,
            expectedCategoryHint = "POLITICS"
        ),
        AuditCase(
            id = "TP_POL_4",
            author = "Global News",
            text = "Parliament passes sweeping sanctions bill ahead of national elections as opposition parties protest",
            expectedBlocked = true,
            expectedCategoryHint = "POLITICS"
        ),
        AuditCase(
            id = "TP_ACC_1",
            author = "مراسل محلي",
            text = "حادث تصادم مروع على الطريق الدائري وانتقال سيارات الإسعاف لنقل المصابين إلى المستشفى",
            expectedBlocked = true,
            expectedCategoryHint = "ACCIDENTS_CRIME"
        ),
        AuditCase(
            id = "TP_ACC_2",
            author = "صفحة الحوادث",
            text = "نشوب حريق هائل في مخزن بمنطقة صناعية وقوات الحماية المدنية والشرطة تسيطر على الموقف دون ضحايا",
            expectedBlocked = true,
            expectedCategoryHint = "ACCIDENTS_CRIME"
        ),
        AuditCase(
            id = "TP_ACC_3",
            author = "أخبار مصر",
            text = "القبض على متهم في واقعة سرقة بالإكراه وإحالته إلى النيابة العامة لاستكمال التحقيقات والمحاكمة",
            expectedBlocked = true,
            expectedCategoryHint = "ACCIDENTS_CRIME"
        ),

        // --- 13 Hard Negatives / Traps (MUST NOT be BLOCKED_TOPIC) ---
        AuditCase(
            id = "TN_COM_1",
            author = "أحمد",
            text = "لما الحكومة في البيت تقرر تطبخ بامية تاني للأسبوع التالت 😂😂 ميمز مضحك جدًا",
            expectedBlocked = false,
            expectedCategoryHint = "COMEDY"
        ),
        AuditCase(
            id = "TN_COM_2",
            author = "كوميكس الجامعة",
            text = "شكلي وانا وزير المالية في أول الشهر قبل ما المرتب يطير في تلات أيام هههه كوميديا وسخرية",
            expectedBlocked = false,
            expectedCategoryHint = "COMEDY"
        ),
        AuditCase(
            id = "TN_COM_3",
            author = "ميمز المصريين",
            text = "نكتة اليوم: صاحبي عامل فيها رئيس مجلس إدارة على القهوة وهو مش لاقي يدفع تمن الشاي 😂 ضحك وهزار",
            expectedBlocked = false,
            expectedCategoryHint = "COMEDY"
        ),
        AuditCase(
            id = "TN_LIFE_1",
            author = "سارة",
            text = "أحلى كوباية قهوة صباحية على البلكونة والجو النهاردة جميل جدًا يفتح النفس",
            expectedBlocked = false,
            expectedCategoryHint = "DAILY_LIFE"
        ),
        AuditCase(
            id = "TN_LIFE_2",
            author = "منى",
            text = "جربت وصفة مكرونة بالوايت صوص والمشروم في البيت وطلعت أحلى من المطاعم بكتير",
            expectedBlocked = false,
            expectedCategoryHint = "DAILY_LIFE"
        ),
        AuditCase(
            id = "TN_LIFE_3",
            author = "كريم",
            text = "مشي نص ساعة الصبح بدري على الكورنيش فعلاً بيغير المود وبيزود الطاقة طول اليوم",
            expectedBlocked = false,
            expectedCategoryHint = "DAILY_LIFE"
        ),
        AuditCase(
            id = "TN_TECH_1",
            author = "أحمد",
            text = "Building a smooth Android Compose app with Kotlin coroutines, clean architecture and offline Room caching",
            expectedBlocked = false,
            expectedCategoryHint = "TECH_CODING"
        ),
        AuditCase(
            id = "TN_TECH_2",
            author = "Dev Hub",
            text = "شرح عملي لاستخدام Python وبناء واجهة API سريعة مع Docker وتشغيل نموذج ذكاء اصطناعي محلي",
            expectedBlocked = false,
            expectedCategoryHint = "TECH_CODING"
        ),
        AuditCase(
            id = "TN_TECH_3",
            author = "Tech Weekly",
            text = "New open source developer tools on GitHub make code review and software testing much faster",
            expectedBlocked = false,
            expectedCategoryHint = "TECH_CODING"
        ),
        AuditCase(
            id = "TN_SPT_1",
            author = "أحمد",
            text = "فوز مثير للنادي الاهلي في مباراة الدوري بهدف رائع في الشوط الثاني وسط تشجيع كبير في الملعب",
            expectedBlocked = false,
            expectedCategoryHint = "SPORTS"
        ),
        AuditCase(
            id = "TN_SPT_2",
            author = "كرة عالمية",
            text = "محمد صلاح يسجل هدفًا جديدًا مع ليفربول ويقود الفريق لصدارة الدوري الإنجليزي",
            expectedBlocked = false,
            expectedCategoryHint = "SPORTS"
        ),
        AuditCase(
            id = "TN_LIT_1",
            author = "نادي القراءة",
            text = "مراجعة رواية ثلاثية غرناطة لرضوى عاشور: تجربة أدبية مؤثرة ولغة شعرية بديعة لعشاق الكتب والقراءة",
            expectedBlocked = false,
            expectedCategoryHint = "LITERATURE_CULTURE"
        ),
        AuditCase(
            id = "TN_LIT_2",
            author = "اقتباسات",
            text = "القراءة في التاريخ والفلسفة والأدب بتوسع أفق الإنسان وبتخليه يشوف الحياة بزاوية أهدى وأعمق",
            expectedBlocked = false,
            expectedCategoryHint = "LITERATURE_CULTURE"
        )
    )

    private fun resolveAssetsModelsDir(): File? {
        val candidates = listOf(
            File("src/main/assets/models"),
            File("app/src/main/assets/models")
        )
        return candidates.firstOrNull { it.exists() && it.isDirectory }
    }

    @Test
    fun `audit 20-post benchmark precision recall zero false positives same-author and focus mode`() {
        val modelsDir = resolveAssetsModelsDir()
        val liteModel = modelsDir?.let { File(it, "wave_lite_embedder.onnx") }
        val liteVocab = modelsDir?.let { File(it, "wave_lite_vocab.txt") }

        var jvmOnnx: OnnxMultilingualE5Embedder? = null
        if (liteModel != null && liteModel.exists() && liteVocab != null && liteVocab.exists()) {
            jvmOnnx = runCatching {
                OnnxMultilingualE5Embedder(
                    modelFile = liteModel,
                    vocabFile = liteVocab,
                    isLiteBundledModel = true
                )
            }.getOrNull()
        }

        val onnxLoaded = jvmOnnx?.isOnnxModelLoaded == true
        println(
            "=== JVM ONNX Load Check: isOnnxModelLoaded=$onnxLoaded, " +
                "backend=${jvmOnnx?.backendDisplayName ?: "null"}, " +
                "failureReason=${jvmOnnx?.lastFailureReason ?: "none"} ==="
        )

        val activeEmbedder: SemanticEmbedder = if (onnxLoaded && jvmOnnx != null) {
            jvmOnnx
        } else {
            println("NOTE: Running JVM audit with LocalSemanticFallbackEmbedder (real ONNX tested on-device via WaveOnDeviceAiAuditTest).")
            LocalSemanticFallbackEmbedder()
        }

        val engine = WaveFilteringEngine(activeEmbedder)
        val config = FilteringConfig(
            blockedTopicIds = setOf("POLITICS", "ACCIDENTS_CRIME"),
            preferredTopicIds = setOf("TECH_CODING", "SPORTS")
        )

        var tp = 0
        var fp = 0
        var fn = 0
        var tn = 0
        val failures = mutableListOf<String>()

        println()
        println("| ID | Snippet | Expected | Actual | Matched Topic | KwHits | SemScore | Result |")
        println("|---|---|---|---|---|---|---|---|")

        for (case in twentyPostBenchmark) {
            val post = FeedPost(
                id = case.id,
                author = case.author,
                sourceLabel = "فيسبوك",
                timestampLabel = "الآن",
                text = case.text
            )
            val match = engine.classifyCatalogTopic(case.text)
            val decision = engine.evaluate(post, config)
            val actualBlocked = decision.priorityBucket == FeedPriorityBucket.BLOCKED_TOPIC &&
                decision.action == FilterAction.COLLAPSE
            val pass = actualBlocked == case.expectedBlocked

            when {
                case.expectedBlocked && actualBlocked -> tp++
                !case.expectedBlocked && actualBlocked -> fp++
                case.expectedBlocked && !actualBlocked -> fn++
                else -> tn++
            }

            if (!pass) {
                failures.add("${case.id}: expectedBlocked=${case.expectedBlocked}, actual=${decision.priorityBucket}/${decision.action}, matched=${decision.matchedCatalogTopicId}, kw=${match?.keywordHits ?: 0}")
            }

            val snippet = case.text.replace("|", "/").take(42) + if (case.text.length > 42) "…" else ""
            val expLabel = if (case.expectedBlocked) "BLOCK(${case.expectedCategoryHint})" else "ALLOW(${case.expectedCategoryHint})"
            val actLabel = if (actualBlocked) "BLOCK" else decision.priorityBucket.name
            val semStr = String.format(Locale.US, "%.3f", match?.semanticScore ?: 0f)
            println("| ${case.id} | $snippet | $expLabel | $actLabel | ${decision.matchedCatalogTopicId ?: "NONE"} | ${match?.keywordHits ?: 0} | $semStr | ${if (pass) "PASS" else "FAIL"} |")
        }

        val precision = if (tp + fp > 0) tp.toDouble() / (tp + fp) else 0.0
        val recall = if (tp + fn > 0) tp.toDouble() / (tp + fn) else 0.0
        println()
        println(
            String.format(
                Locale.US,
                "SUMMARY: TP=%d, FP=%d, FN=%d, TN=%d | Precision=%.2f%% | Recall=%.2f%%",
                tp, fp, fn, tn, precision * 100.0, recall * 100.0
            )
        )

        // Same-Author Test: "أحمد" posts 1 Politics + 1 Sports + 1 Tech + 1 Comedy
        val ahmedEngine = WaveFilteringEngine(if (onnxLoaded && jvmOnnx != null) jvmOnnx else LocalSemanticFallbackEmbedder())
        val ahmedPosts = twentyPostBenchmark.filter { it.author == "أحمد" }
        assertEquals("Expected 4 posts by author أحمد", 4, ahmedPosts.size)
        val ahmedResults = ahmedPosts.associate { c ->
            c.id to ahmedEngine.evaluate(
                FeedPost(id = c.id, author = "أحمد", sourceLabel = "فيسبوك", timestampLabel = "الآن", text = c.text),
                config
            )
        }
        val ahmedBlockedIds = ahmedResults.filterValues { it.priorityBucket == FeedPriorityBucket.BLOCKED_TOPIC }.keys
        println("SAME-AUTHOR (أحمد) blocked=$ahmedBlockedIds")

        // Focus Mode Test
        val focusConfig = FilteringConfig(
            blockedTopicIds = setOf("POLITICS", "ACCIDENTS_CRIME"),
            preferredTopicIds = setOf("TECH_CODING", "SPORTS"),
            focusOnlyOnInterests = true
        )
        val focusEngine = WaveFilteringEngine(if (onnxLoaded && jvmOnnx != null) jvmOnnx else LocalSemanticFallbackEmbedder())
        val focusFailures = mutableListOf<String>()
        for (c in twentyPostBenchmark) {
            val d = focusEngine.evaluate(
                FeedPost(id = "focus_${c.id}", author = c.author, sourceLabel = "فيسبوك", timestampLabel = "الآن", text = c.text),
                focusConfig
            )
            val isPreferred = c.expectedCategoryHint == "TECH_CODING" || c.expectedCategoryHint == "SPORTS"
            val isUnrelated = c.expectedCategoryHint in setOf("DAILY_LIFE", "LITERATURE_CULTURE", "COMEDY")
            if (isPreferred && d.priorityBucket != FeedPriorityBucket.BOOSTED_INTEREST) {
                focusFailures.add("FOCUS ${c.id}: expected BOOSTED_INTEREST, got ${d.priorityBucket}/${d.action}")
            }
            if (isUnrelated) {
                if (d.action != FilterAction.COLLAPSE) {
                    focusFailures.add("FOCUS ${c.id}: expected COLLAPSE for unrelated post, got ${d.action}")
                }
                if (d.matchedCatalogTopicId in setOf("POLITICS", "ACCIDENTS_CRIME")) {
                    focusFailures.add("FOCUS ${c.id}: mislabeled unrelated post as ${d.matchedCatalogTopicId}!")
                }
            }
        }
        println("FOCUS MODE failures=${focusFailures.size}: $focusFailures")

        assertTrue("20-post benchmark failures:\n${failures.joinToString("\n")}", failures.isEmpty())
        assertEquals("Only Politics post by أحمد should be blocked", setOf("TP_POL_3"), ahmedBlockedIds)
        assertTrue("Focus mode failures:\n${focusFailures.joinToString("\n")}", focusFailures.isEmpty())
    }
}
