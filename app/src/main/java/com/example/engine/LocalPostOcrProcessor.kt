package com.example.engine

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.util.Base64
import com.example.domain.model.FeedPost
import com.example.domain.model.FeedSourceType
import com.example.domain.model.FilteringConfig
import com.example.domain.model.PostFilterDecision
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext
import java.util.concurrent.locks.ReentrantReadWriteLock
import kotlin.concurrent.read
import kotlin.concurrent.write

data class LocalProcessorStats(
    val ocrImagesScanned: Int = 0,
    val ocrTextsExtracted: Int = 0,
    val lastOcrLatencyMs: Long = 0L,
    val isPaddleOcrActive: Boolean = false
)

/**
 * Strictly on-device Local Processor that runs PaddleOCR (Arabic + English ONNX) and dHash
 * perceptual hashing in RAM on visible Facebook post images, then forwards the enriched
 * text + OCR text + perceptual hash to [WaveFilteringEngine.evaluateAsync] without sending
 * any user content to any cloud service.
 */
class LocalPostOcrProcessor(
    private val filteringEngine: WaveFilteringEngine,
    initialOcrEngine: LocalOcrEngine? = null
) {
    companion object {
        private const val MAX_OCR_CACHE = 120
        private const val MAX_DECODE_DIMENSION = 640
    }

    private val ocrLock = ReentrantReadWriteLock()
    private var ocrEngine: LocalOcrEngine? = initialOcrEngine

    private val concurrencyLimiter = Semaphore(permits = 2)
    private val cacheLock = Any()
    private val ocrCacheByHash = object : LinkedHashMap<Long, String>(64, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<Long, String>?): Boolean {
            return size > MAX_OCR_CACHE
        }
    }

    private val _statsFlow = MutableStateFlow(
        LocalProcessorStats(isPaddleOcrActive = initialOcrEngine?.isModelAvailable == true)
    )
    val statsFlow: StateFlow<LocalProcessorStats> = _statsFlow.asStateFlow()

    fun swapOcrEngine(newEngine: LocalOcrEngine?) {
        ocrLock.write {
            try {
                ocrEngine?.close()
            } catch (_: Throwable) {
            }
            ocrEngine = newEngine
        }
        _statsFlow.update {
            it.copy(isPaddleOcrActive = newEngine?.isModelAvailable == true)
        }
    }

    fun isOcrAvailable(): Boolean = ocrLock.read { ocrEngine?.isModelAvailable == true }

    suspend fun runSelfTest(): OcrResult = withContext(Dispatchers.Default) {
        ocrLock.read {
            val engine = ocrEngine
            if (engine is OnnxPaddleOcrEngine) {
                engine.runOfflineSelfTest()
            } else {
                OcrResult(
                    status = OcrStatus.MODEL_NOT_INSTALLED,
                    message = "محرك PaddleOCR غير جاهز بعد"
                )
            }
        }
    }

    /**
     * Runs local PaddleOCR + dHash on a visible Facebook post image (if provided as base64 data URL)
     * in RAM, immediately recycles the temporary Bitmap, and evaluates the combined content through
     * [WaveFilteringEngine.evaluateAsync].
     *
     * @return Pair of [PostFilterDecision] and extracted local OCR text (empty if none).
     */
    suspend fun processVisibleWebPost(
        postId: String,
        visibleText: String,
        imageDataUrl: String?,
        config: FilteringConfig,
        author: String = "منشور فيسبوك"
    ): Pair<PostFilterDecision, String> = withContext(Dispatchers.Default) {
        var extractedOcr = ""
        var imageHash: Long? = null

        if (config.filterTextAndImages && !imageDataUrl.isNullOrBlank()) {
            val decodedBitmap = decodeDataUrlSafely(imageDataUrl)
            if (decodedBitmap != null) {
                try {
                    val (hash, ocrText) = analyzeBitmapInMemory(decodedBitmap)
                    imageHash = hash
                    extractedOcr = ocrText
                } finally {
                    if (!decodedBitmap.isRecycled) {
                        decodedBitmap.recycle()
                    }
                }
            }
        }

        val candidate = FeedPost(
            id = postId,
            author = author.ifBlank { "منشور فيسبوك" },
            sourceLabel = "قارئ فيسبوك المبتكر",
            timestampLabel = "الآن",
            text = visibleText.take(900),
            ocrText = extractedOcr.take(600),
            imagePerceptualHash = imageHash,
            sourceType = FeedSourceType.FILTERED_WEB_BROWSER,
            isSimulatedDemo = false
        )
        val decision = filteringEngine.evaluateAsync(candidate, config)
        decision to extractedOcr
    }

    /**
     * Processes an in-memory Bitmap (e.g., Mode B Native Assistant frame or direct local image),
     * extracts Arabic/English text via PaddleOCR, and evaluates it via [WaveFilteringEngine.evaluateAsync].
     */
    suspend fun processBitmapPost(
        postId: String,
        visibleText: String,
        bitmap: Bitmap,
        sourceType: FeedSourceType,
        config: FilteringConfig
    ): Pair<PostFilterDecision, String> = withContext(Dispatchers.Default) {
        val (hash, ocrText) = analyzeBitmapInMemory(bitmap)
        val candidate = FeedPost(
            id = postId,
            author = if (sourceType == FeedSourceType.NATIVE_ASSISTANT_SESSION) "جلسة المساعد المرئي" else "منشور مرئي",
            sourceLabel = if (sourceType == FeedSourceType.NATIVE_ASSISTANT_SESSION) "التطبيق الخارجي" else "قارئ فيسبوك المبتكر",
            timestampLabel = "الآن",
            text = visibleText.ifBlank { ocrText }.take(900),
            ocrText = ocrText.take(600),
            imagePerceptualHash = hash,
            sourceType = sourceType,
            isSimulatedDemo = false
        )
        val decision = filteringEngine.evaluateAsync(candidate, config)
        decision to ocrText
    }

    private suspend fun analyzeBitmapInMemory(bitmap: Bitmap): Pair<Long, String> {
        val dHash = PerceptualHasher.computeDHash(bitmap)

        val cached = synchronized(cacheLock) {
            ocrCacheByHash[dHash] ?: ocrCacheByHash.entries.firstOrNull { (k, _) ->
                PerceptualHasher.isNearDuplicate(k, dHash, maxHammingDistance = 3)
            }?.value
        }
        if (cached != null) return dHash to cached

        val ocrResult = concurrencyLimiter.withPermit {
            ocrLock.read {
                val engine = ocrEngine
                if (engine != null && engine.isModelAvailable) {
                    engine.extractText(bitmap)
                } else {
                    OcrResult(OcrStatus.MODEL_NOT_INSTALLED)
                }
            }
        }

        val extracted = if (ocrResult.status == OcrStatus.SUCCESS) ocrResult.extractedText else ""
        if (ocrResult.status != OcrStatus.MODEL_NOT_INSTALLED) {
            synchronized(cacheLock) {
                ocrCacheByHash[dHash] = extracted
            }
            _statsFlow.update { prev ->
                prev.copy(
                    ocrImagesScanned = prev.ocrImagesScanned + 1,
                    ocrTextsExtracted = prev.ocrTextsExtracted + if (extracted.isNotBlank()) 1 else 0,
                    lastOcrLatencyMs = ocrResult.inferenceTimeMs
                )
            }
        }

        return dHash to extracted
    }

    private fun decodeDataUrlSafely(dataUrl: String): Bitmap? {
        return try {
            val commaIdx = dataUrl.indexOf(',')
            val base64Payload = if (commaIdx >= 0) dataUrl.substring(commaIdx + 1) else dataUrl
            if (base64Payload.isBlank() || base64Payload.length > 2_500_000) return null
            val bytes = Base64.decode(base64Payload, Base64.DEFAULT)
            if (bytes.isEmpty()) return null

            val boundsOpts = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            BitmapFactory.decodeByteArray(bytes, 0, bytes.size, boundsOpts)
            val srcW = boundsOpts.outWidth
            val srcH = boundsOpts.outHeight
            if (srcW <= 24 || srcH <= 24) return null

            var sampleSize = 1
            while ((srcW / sampleSize) > MAX_DECODE_DIMENSION || (srcH / sampleSize) > MAX_DECODE_DIMENSION) {
                sampleSize *= 2
            }

            val decodeOpts = BitmapFactory.Options().apply {
                inSampleSize = sampleSize
                inPreferredConfig = Bitmap.Config.ARGB_8888
            }
            BitmapFactory.decodeByteArray(bytes, 0, bytes.size, decodeOpts)
        } catch (_: Throwable) {
            null
        }
    }

    fun clearCache() {
        synchronized(cacheLock) {
            ocrCacheByHash.clear()
        }
        _statsFlow.update {
            it.copy(ocrImagesScanned = 0, ocrTextsExtracted = 0, lastOcrLatencyMs = 0L)
        }
    }

    fun close() {
        swapOcrEngine(null)
    }
}
