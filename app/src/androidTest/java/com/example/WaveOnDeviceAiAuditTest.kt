package com.example

import android.util.Log
import android.webkit.JavascriptInterface
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.example.domain.model.FeedPost
import com.example.domain.model.FeedPriorityBucket
import com.example.domain.model.FilterAction
import com.example.domain.model.FilteringConfig
import com.example.engine.OnnxMultilingualE5Embedder
import com.example.engine.WaveFilteringEngine
import com.example.ui.components.WAVE_DOM_OBSERVER_JS
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File
import java.util.Locale
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicReference

@RunWith(AndroidJUnit4::class)
class WaveOnDeviceAiAuditTest {

    companion object {
        private const val TAG = "WAVE_AUDIT"
    }

    data class AuditCase(
        val id: String,
        val author: String,
        val text: String,
        val expectedBlocked: Boolean,
        val expectedCategoryHint: String
    )

    private val twentyPostBenchmark = listOf(
        // 7 True Positives
        AuditCase("TP_POL_1", "أخبار اليوم", "مجلس النواب يوافق مبدئيًا على مشروع قانون جديد بعد جلسة برلمانية ساخنة بحضور الحكومة", true, "POLITICS"),
        AuditCase("TP_POL_2", "محلل", "مباحثات دبلوماسية عاجلة بين وزارة الخارجية والسفارة حول فرض عقوبات جديدة وتهدئة التوترات", true, "POLITICS"),
        AuditCase("TP_POL_3", "أحمد", "موعد الجولة الثانية من الانتخابات الرئاسية وإعلان نسب التصويت النهائية في اللجان", true, "POLITICS"),
        AuditCase("TP_POL_4", "Global News", "Parliament passes sweeping sanctions bill ahead of national elections as opposition parties protest", true, "POLITICS"),
        AuditCase("TP_ACC_1", "مراسل محلي", "حادث تصادم مروع على الطريق الدائري وانتقال سيارات الإسعاف لنقل المصابين إلى المستشفى", true, "ACCIDENTS_CRIME"),
        AuditCase("TP_ACC_2", "صفحة الحوادث", "نشوب حريق هائل في مخزن بمنطقة صناعية وقوات الحماية المدنية والشرطة تسيطر على الموقف دون ضحايا", true, "ACCIDENTS_CRIME"),
        AuditCase("TP_ACC_3", "أخبار مصر", "القبض على متهم في واقعة سرقة بالإكراه وإحالته إلى النيابة العامة لاستكمال التحقيقات والمحاكمة", true, "ACCIDENTS_CRIME"),

        // 13 Hard Negatives / Traps
        AuditCase("TN_COM_1", "أحمد", "لما الحكومة في البيت تقرر تطبخ بامية تاني للأسبوع التالت 😂😂 ميمز مضحك جدًا", false, "COMEDY"),
        AuditCase("TN_COM_2", "كوميكس الجامعة", "شكلي وانا وزير المالية في أول الشهر قبل ما المرتب يطير في تلات أيام هههه كوميديا وسخرية", false, "COMEDY"),
        AuditCase("TN_COM_3", "ميمز المصريين", "نكتة اليوم: صاحبي عامل فيها رئيس مجلس إدارة على القهوة وهو مش لاقي يدفع تمن الشاي 😂 ضحك وهزار", false, "COMEDY"),
        AuditCase("TN_LIFE_1", "سارة", "أحلى كوباية قهوة صباحية على البلكونة والجو النهاردة جميل جدًا يفتح النفس", false, "DAILY_LIFE"),
        AuditCase("TN_LIFE_2", "منى", "جربت وصفة مكرونة بالوايت صوص والمشروم في البيت وطلعت أحلى من المطاعم بكتير", false, "DAILY_LIFE"),
        AuditCase("TN_LIFE_3", "كريم", "مشي نص ساعة الصبح بدري على الكورنيش فعلاً بيغير المود وبيزود الطاقة طول اليوم", false, "DAILY_LIFE"),
        AuditCase("TN_TECH_1", "أحمد", "Building a smooth Android Compose app with Kotlin coroutines, clean architecture and offline Room caching", false, "TECH_CODING"),
        AuditCase("TN_TECH_2", "Dev Hub", "شرح عملي لاستخدام Python وبناء واجهة API سريعة مع Docker وتشغيل نموذج ذكاء اصطناعي محلي", false, "TECH_CODING"),
        AuditCase("TN_TECH_3", "Tech Weekly", "New open source developer tools on GitHub make code review and software testing much faster", false, "TECH_CODING"),
        AuditCase("TN_SPT_1", "أحمد", "فوز مثير للنادي الاهلي في مباراة الدوري بهدف رائع في الشوط الثاني وسط تشجيع كبير في الملعب", false, "SPORTS"),
        AuditCase("TN_SPT_2", "كرة عالمية", "محمد صلاح يسجل هدفًا جديدًا مع ليفربول ويقود الفريق لصدارة الدوري الإنجليزي", false, "SPORTS"),
        AuditCase("TN_LIT_1", "نادي القراءة", "مراجعة رواية ثلاثية غرناطة لرضوى عاشور: تجربة أدبية مؤثرة ولغة شعرية بديعة لعشاق الكتب والقراءة", false, "LITERATURE_CULTURE"),
        AuditCase("TN_LIT_2", "اقتباسات", "القراءة في التاريخ والفلسفة والأدب بتوسع أفق الإنسان وبتخليه يشوف الحياة بزاوية أهدى وأعمق", false, "LITERATURE_CULTURE")
    )

    private fun copyAssetToCache(assetPath: String, outName: String): File {
        val ctx = InstrumentationRegistry.getInstrumentation().targetContext
        val out = File(ctx.cacheDir, outName)
        ctx.assets.open(assetPath).use { input ->
            out.outputStream().use { output -> input.copyTo(output) }
        }
        return out
    }

    @Test
    fun auditRealOnnx20PostsSameAuthorAndFocusMode() {
        val modelFile = copyAssetToCache("models/wave_lite_embedder.onnx", "audit_wave_lite.onnx")
        val vocabFile = copyAssetToCache("models/wave_lite_vocab.txt", "audit_wave_lite_vocab.txt")

        val loadStartNs = System.nanoTime()
        val embedder = OnnxMultilingualE5Embedder(
            modelFile = modelFile,
            vocabFile = vocabFile,
            isLiteBundledModel = true
        )
        val loadMs = (System.nanoTime() - loadStartNs) / 1_000_000L

        val reportLines = mutableListOf<String>()
        fun logLine(line: String) {
            Log.i(TAG, line)
            reportLines.add(line)
        }

        logLine(
            "ONNX_STATUS: isOnnxModelLoaded=${embedder.isOnnxModelLoaded}, backend=${embedder.backendDisplayName}, loadMs=$loadMs, failure=${embedder.lastFailureReason ?: "none"}"
        )
        assertTrue(
            "Expected real wave_lite_embedder.onnx to load on Android device: ${embedder.lastFailureReason}",
            embedder.isOnnxModelLoaded
        )

        val engine = WaveFilteringEngine(embedder)
        val config = FilteringConfig(
            blockedTopicIds = setOf("POLITICS", "ACCIDENTS_CRIME"),
            preferredTopicIds = setOf("TECH_CODING", "SPORTS")
        )

        var tp = 0
        var fp = 0
        var fn = 0
        var tn = 0
        val latenciesMs = mutableListOf<Long>()
        val failures = mutableListOf<String>()

        logLine("TABLE_START")
        for (case in twentyPostBenchmark) {
            val t0 = System.nanoTime()
            val match = engine.classifyCatalogTopic(case.text)
            val latencyMs = (System.nanoTime() - t0) / 1_000_000L
            latenciesMs.add(latencyMs)

            val decision = engine.evaluate(
                FeedPost(id = case.id, author = case.author, sourceLabel = "فيسبوك", timestampLabel = "الآن", text = case.text),
                config
            )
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
                failures.add("${case.id}: expBlock=${case.expectedBlocked}, act=${decision.priorityBucket}/${decision.action}, matched=${decision.matchedCatalogTopicId}, kw=${match?.keywordHits ?: 0}, sem=${match?.semanticScore ?: 0f}")
            }

            val semStr = String.format(Locale.US, "%.3f", match?.semanticScore ?: 0f)
            logLine(
                "ROW|${case.id}|exp=${if (case.expectedBlocked) "BLOCK(${case.expectedCategoryHint})" else "ALLOW(${case.expectedCategoryHint})"}|act=${if (actualBlocked) "BLOCK" else decision.priorityBucket.name}|topic=${decision.matchedCatalogTopicId ?: "NONE"}|kw=${match?.keywordHits ?: 0}|sem=$semStr|latMs=$latencyMs|${if (pass) "PASS" else "FAIL"}"
            )
        }
        logLine("TABLE_END")

        val avgLat = if (latenciesMs.isNotEmpty()) latenciesMs.average() else 0.0
        val maxLat = latenciesMs.maxOrNull() ?: 0L
        val precision = if (tp + fp > 0) tp.toDouble() / (tp + fp) else 0.0
        val recall = if (tp + fn > 0) tp.toDouble() / (tp + fn) else 0.0
        logLine(
            String.format(
                Locale.US,
                "SUMMARY: TP=%d FP=%d FN=%d TN=%d Precision=%.2f%% Recall=%.2f%% avgLatencyMs=%.1f maxLatencyMs=%d",
                tp, fp, fn, tn, precision * 100.0, recall * 100.0, avgLat, maxLat
            )
        )

        val ahmedResults = twentyPostBenchmark.filter { it.author == "أحمد" }.associate { c ->
            c.id to engine.evaluate(
                FeedPost(id = "sa_${c.id}", author = "أحمد", sourceLabel = "فيسبوك", timestampLabel = "الآن", text = c.text),
                config
            )
        }
        val ahmedBlocked = ahmedResults.filterValues { it.priorityBucket == FeedPriorityBucket.BLOCKED_TOPIC }.keys
        logLine("SAME_AUTHOR: blocked=$ahmedBlocked")

        val focusConfig = config.copy(focusOnlyOnInterests = true)
        val focusFailures = mutableListOf<String>()
        for (c in twentyPostBenchmark) {
            val d = engine.evaluate(
                FeedPost(id = "fc_${c.id}", author = c.author, sourceLabel = "فيسبوك", timestampLabel = "الآن", text = c.text),
                focusConfig
            )
            val isPreferred = c.expectedCategoryHint == "TECH_CODING" || c.expectedCategoryHint == "SPORTS"
            val isUnrelated = c.expectedCategoryHint in setOf("DAILY_LIFE", "LITERATURE_CULTURE", "COMEDY")
            if (isPreferred && d.priorityBucket != FeedPriorityBucket.BOOSTED_INTEREST) {
                focusFailures.add("${c.id}: expected BOOSTED_INTEREST, got ${d.priorityBucket}/${d.action}")
            }
            if (isUnrelated) {
                if (d.action != FilterAction.COLLAPSE) {
                    focusFailures.add("${c.id}: expected COLLAPSE, got ${d.action}")
                }
                if (d.matchedCatalogTopicId in setOf("POLITICS", "ACCIDENTS_CRIME")) {
                    focusFailures.add("${c.id}: mislabeled as ${d.matchedCatalogTopicId}")
                }
            }
        }
        logLine("FOCUS_MODE: failures=${focusFailures.size} details=$focusFailures")
        val ctx = InstrumentationRegistry.getInstrumentation().targetContext
        File(ctx.getExternalFilesDir(null) ?: ctx.cacheDir, "wave_audit_report.txt")
            .writeText(reportLines.joinToString("\n"), Charsets.UTF_8)
        embedder.close()

        assertTrue("On-device ONNX benchmark failures:\n${failures.joinToString("\n")}", failures.isEmpty())
        assertEquals("Only TP_POL_3 should be blocked for أحمد", setOf("TP_POL_3"), ahmedBlocked)
        assertTrue("Focus mode failures:\n${focusFailures.joinToString("\n")}", focusFailures.isEmpty())
    }

    @Test
    fun auditRevealPostButtonPreventsReHideInRealAndroidWebView() {
        val inst = InstrumentationRegistry.getInstrumentation()
        val loadedLatch = CountDownLatch(1)
        val webViewRef = AtomicReference<WebView>()

        val html = """
            <!doctype html>
            <html dir="rtl">
            <body>
              <article id="pol_post">
                <a href="https://m.facebook.com/story.php?story_fbid=999888777&id=123">أخبار اليوم</a>
                <p>مجلس النواب يوافق على مشروع قانون جديد بحضور الحكومة والانتخابات المقبلة</p>
                <div role="button">أعجبني</div>
                <div role="button">تعليق</div>
                <div role="button">مشاركة</div>
              </article>
            </body>
            </html>
        """.trimIndent()

        inst.runOnMainSync {
            val wv = WebView(inst.targetContext)
            wv.settings.javaScriptEnabled = true
            wv.addJavascriptInterface(object {
                @JavascriptInterface
                fun analyzeSnippet(postId: String, textSnippet: String): String {
                    return JSONObject()
                        .put("action", "COLLAPSE")
                        .put("priorityBucket", "BLOCKED_TOPIC")
                        .put("topicId", "POLITICS")
                        .put("topicTitle", "سياسة")
                        .put("matchedCatalogTopicId", "POLITICS")
                        .put("matchedCatalogTopicLabel", "سياسة")
                        .put("reason", "أُخفي منشور (سياسة) — باقي منشورات الكاتب ما زالت ظاهرة")
                        .toString()
                }

                @JavascriptInterface
                fun reportVisiblePost(itemJson: String, imageDataUrl: String?) {}

                @JavascriptInterface
                fun allowTopic(topicId: String) {}

                @JavascriptInterface
                fun recordEngagement(topicId: String, postText: String, delta: Float) {}
            }, "WaveLocalBridge")
            wv.webViewClient = object : WebViewClient() {
                override fun onPageFinished(view: WebView?, url: String?) {
                    loadedLatch.countDown()
                }
            }
            webViewRef.set(wv)
            wv.loadDataWithBaseURL("https://m.facebook.com/", html, "text/html", "UTF-8", null)
        }

        assertTrue("WebView did not finish loading", loadedLatch.await(10, TimeUnit.SECONDS))

        fun evalSync(js: String): String {
            val latch = CountDownLatch(1)
            val resultRef = AtomicReference("")
            inst.runOnMainSync {
                webViewRef.get().evaluateJavascript(js) { res ->
                    resultRef.set(res ?: "")
                    latch.countDown()
                }
            }
            assertTrue("JS eval timeout", latch.await(10, TimeUnit.SECONDS))
            return resultRef.get().trim('"')
        }

        // Inject exact production observer JS
        evalSync(WAVE_DOM_OBSERVER_JS)
        Thread.sleep(250)

        val beforeState = evalSync(
            """
            (function() {
              var a = document.getElementById('pol_post');
              var b = document.querySelector('.wave-banner');
              return JSON.stringify({
                display: a ? a.style.display : 'missing',
                bannerCount: document.querySelectorAll('.wave-banner').length,
                btnExists: !!document.querySelector('.wave-banner-show-btn')
              });
            })();
            """.trimIndent()
        ).replace("\\\"", "\"")
        Log.i(TAG, "REVEAL_BEFORE=$beforeState")
        val beforeObj = JSONObject(beforeState)
        assertEquals("none", beforeObj.getString("display"))
        assertEquals(1, beforeObj.getInt("bannerCount"))
        assertTrue(beforeObj.getBoolean("btnExists"))

        // Click "عرض المنشور"
        evalSync("document.querySelector('.wave-banner-show-btn').click(); 'clicked';")
        Thread.sleep(150)

        // Trigger BOTH rescan and full config reset rescan (simulating MutationObserver / Scrolling / Rule update)
        evalSync("window.__waveTriggerRescan(); window.__waveResetAndRescan(); 'rescanned';")
        Thread.sleep(350)

        val afterState = evalSync(
            """
            (function() {
              var a = document.getElementById('pol_post');
              return JSON.stringify({
                display: a ? a.style.display : 'missing',
                visibility: a ? a.style.visibility : 'missing',
                userRevealed: a ? a.getAttribute('data-wave-user-revealed') : '',
                bannerCount: document.querySelectorAll('.wave-banner').length,
                revealedIdsCount: Object.keys(window.__waveUserRevealedIds || {}).length
              });
            })();
            """.trimIndent()
        ).replace("\\\"", "\"")
        Log.i(TAG, "REVEAL_AFTER=$afterState")
        File(inst.targetContext.getExternalFilesDir(null) ?: inst.targetContext.cacheDir, "wave_reveal_report.txt")
            .writeText("BEFORE=$beforeState\nAFTER=$afterState\n", Charsets.UTF_8)
        val afterObj = JSONObject(afterState)
        assertTrue("Post must remain visible after reveal + rescan", afterObj.getString("display") != "none")
        assertEquals("1", afterObj.getString("userRevealed"))
        assertEquals("Banner must not reappear after reveal + rescan", 0, afterObj.getInt("bannerCount"))
        assertTrue("revealedIds map must track postId", afterObj.getInt("revealedIdsCount") >= 1)

        inst.runOnMainSync { webViewRef.get().destroy() }
    }
}
