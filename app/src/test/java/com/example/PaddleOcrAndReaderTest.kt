package com.example

import com.example.domain.model.ExtractedFacebookItem
import com.example.domain.model.FacebookItemKind
import com.example.domain.model.FilterAction
import com.example.domain.model.FilteringPhase
import com.example.domain.model.PostFilterDecision
import com.example.domain.model.ReaderContentChannel
import com.example.domain.model.RepetitionClassification
import com.example.engine.OnnxPaddleOcrEngine
import com.example.ui.screens.ReaderFeedEntry
import com.example.ui.screens.ReaderFeedOrganizer
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

class PaddleOcrAndReaderTest {

    @Test
    fun `bundled PaddleOCR Arabic and English ONNX assets exist with expected dictionary classes`() {
        val candidates = listOf(
            File("src/main/assets/models"),
            File("app/src/main/assets/models")
        )
        val modelsDir = candidates.firstOrNull { it.exists() && it.isDirectory }
        assertTrue("Expected bundled models directory to exist", modelsDir != null)

        val recModel = File(modelsDir, "paddle_ocr_rec_ar.onnx")
        val dictFile = File(modelsDir, "arabic_dict.txt")

        assertTrue("Expected paddle_ocr_rec_ar.onnx to be bundled", recModel.exists() && recModel.length() > 1_000_000L)
        assertTrue("Expected arabic_dict.txt to be bundled", dictFile.exists() && dictFile.length() > 100L)

        val dictLines = dictFile.readLines(Charsets.UTF_8)
        assertEquals("PP-OCRv3 Arabic dict must have 161 entries (+ blank + space = 163 classes)", 161, dictLines.size)
    }

    @Test
    fun `PaddleOCR CTC decoder collapses repeated tokens and blanks and preserves Arabic plus English order`() {
        // Dictionary with use_space_char=True: index 1='ا', 2='ب', 3='A', 4='9', 5=' '
        val dictWithSpace = listOf("ا", "ب", "A", "9", " ")
        val numClasses = 6 // 0=blank, 1..5=dictWithSpace

        fun logitsFor(vararg classIds: Int): Array<FloatArray> {
            return Array(classIds.size) { t ->
                FloatArray(numClasses) { c -> if (c == classIds[t]) 10f else 0f }
            }
        }

        // Visual LTR sequence from PaddleOCR for Arabic "اب": 'ب', 'ب', blank, 'ا', space, 'A', '9'
        val decoded = OnnxPaddleOcrEngine.decodeCtcLogits(
            timeSteps = logitsFor(2, 2, 0, 1, 5, 3, 4),
            dictionaryWithSpace = dictWithSpace
        )
        // Reversing visual Arabic sequence while preserving LTR Latin/digits yields "A9 اب" or "اب A9"
        assertTrue("Decoded text must contain Arabic token", decoded.contains("اب"))
        assertTrue("Decoded text must preserve LTR English/digits run A9", decoded.contains("A9"))

        // Pure English/number string remains strictly LTR
        val latinOnly = OnnxPaddleOcrEngine.normalizePaddleArabicOrder("Angular 19 ONNX")
        assertEquals("Angular 19 ONNX", latinOnly)
    }

    @Test
    fun `ReaderFeedOrganizer filters by channel, hides collapsed waves unless revealed, and clusters group posts into GroupDigest`() {
        val collapsedDecision = PostFilterDecision(
            postId = "p_collapsed",
            topicId = "ai_wave",
            topicTitle = "الذكاء الاصطناعي",
            action = FilterAction.COLLAPSE,
            classification = RepetitionClassification.SEMANTIC_REPETITION,
            similarityScore = 0.85f,
            noveltyScore = 0.1f,
            phase = FilteringPhase.LIMITED,
            reason = "مكرر"
        )
        val allowedDecision = collapsedDecision.copy(
            postId = "p_ok",
            action = FilterAction.ALLOW,
            phase = FilteringPhase.NORMAL
        )

        val items = listOf(
            ExtractedFacebookItem(
                id = "vid_1",
                author = "أحمد المنصور",
                timestampLabel = "منذ 8 دقائق",
                text = "استخدام الذكاء الاصطناعي في بناء مكونات Angular 19",
                permalinkUrl = "https://m.facebook.com/watch/?v=1",
                videoDuration = "04:18",
                kind = FacebookItemKind.VIDEO,
                decision = allowedDecision
            ),
            ExtractedFacebookItem(
                id = "grp_1",
                author = "عضو أول",
                groupName = "مجتمع مطوري أندرويد العرب",
                timestampLabel = "منذ 14 دقيقة",
                text = "أداء ONNX على Samsung A34 ممتاز جدًا",
                permalinkUrl = "https://m.facebook.com/groups/android/1",
                kind = FacebookItemKind.GROUP,
                decision = allowedDecision
            ),
            ExtractedFacebookItem(
                id = "grp_2",
                author = "عضو ثانٍ",
                groupName = "مجتمع مطوري أندرويد العرب",
                timestampLabel = "منذ 20 دقيقة",
                text = "مقارنة E5 Small INT8 في التحليل المحلي",
                permalinkUrl = "https://m.facebook.com/groups/android/2",
                kind = FacebookItemKind.GROUP,
                decision = collapsedDecision
            ),
            ExtractedFacebookItem(
                id = "post_1",
                author = "سارة العتيبي",
                timestampLabel = "منذ 19 دقيقة",
                text = "تجربة التصوير الليلي بالهاتف في شوارع وسط البلد",
                permalinkUrl = "https://m.facebook.com/story.php?id=1",
                kind = FacebookItemKind.POST,
                decision = allowedDecision
            ),
            ExtractedFacebookItem(
                id = "post_collapsed",
                author = "حساب مكرر",
                timestampLabel = "منذ 5 دقائق",
                text = "الذكاء الاصطناعي سيستبدل جميع المبرمجين",
                permalinkUrl = "https://m.facebook.com/story.php?id=2",
                kind = FacebookItemKind.POST,
                decision = collapsedDecision
            ),
            ExtractedFacebookItem(
                id = "page_1",
                author = "أكاديمية التكنولوجيا",
                timestampLabel = "منذ ساعة",
                text = "دليل عملي لتقليل استهلاك البطارية عند تشغيل نماذج التعلم الآلي",
                permalinkUrl = "https://m.facebook.com/pages/tech/1",
                kind = FacebookItemKind.PAGE,
                decision = allowedDecision
            )
        )

        // ALL channel: clusters grp_1 + grp_2 into 1 GroupDigest, hides post_collapsed -> 4 entries total
        val allEntries = ReaderFeedOrganizer.organize(
            items = items,
            channel = ReaderContentChannel.ALL,
            filteringEnabled = true,
            revealedTopicIds = emptySet()
        )
        assertEquals(4, allEntries.size)
        val groupDigest = allEntries.filterIsInstance<ReaderFeedEntry.GroupDigest>().single()
        assertEquals("مجتمع مطوري أندرويد العرب", groupDigest.groupName)
        assertEquals(1, groupDigest.excludedDuplicateCount)

        // Revealing ai_wave restores post_collapsed -> 5 entries total
        val revealedEntries = ReaderFeedOrganizer.organize(
            items = items,
            channel = ReaderContentChannel.ALL,
            filteringEnabled = true,
            revealedTopicIds = setOf("ai_wave")
        )
        assertEquals(5, revealedEntries.size)

        // VIDEOS channel returns only video item
        val videosOnly = ReaderFeedOrganizer.organize(
            items = items,
            channel = ReaderContentChannel.VIDEOS,
            filteringEnabled = true,
            revealedTopicIds = emptySet()
        )
        assertEquals(1, videosOnly.size)
        assertEquals("vid_1", (videosOnly.first() as ReaderFeedEntry.SingleItem).item.id)

        // PAGES channel returns only page item
        val pagesOnly = ReaderFeedOrganizer.organize(
            items = items,
            channel = ReaderContentChannel.PAGES,
            filteringEnabled = true,
            revealedTopicIds = emptySet()
        )
        assertEquals(1, pagesOnly.size)
        assertEquals("page_1", (pagesOnly.first() as ReaderFeedEntry.SingleItem).item.id)
    }
}
