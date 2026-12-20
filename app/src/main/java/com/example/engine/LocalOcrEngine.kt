package com.example.engine

import ai.onnxruntime.OnnxTensor
import ai.onnxruntime.OrtEnvironment
import ai.onnxruntime.OrtSession
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import java.io.File
import java.nio.FloatBuffer
import java.util.concurrent.locks.ReentrantReadWriteLock
import kotlin.concurrent.read
import kotlin.concurrent.write
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

enum class OcrStatus {
    SUCCESS,
    MODEL_NOT_INSTALLED,
    EMPTY_TEXT,
    ERROR
}

data class OcrResult(
    val status: OcrStatus,
    val extractedText: String = "",
    val message: String = "",
    val lineCount: Int = 0,
    val inferenceTimeMs: Long = 0L
)

/**
 * Strictly offline OCR abstraction for extracting Arabic and English text from images/frames in memory.
 */
interface LocalOcrEngine {
    val isModelAvailable: Boolean
    val modelDisplayName: String
    fun extractText(bitmap: Bitmap): OcrResult
    fun close() {}
}

/**
 * Local ONNX Runtime Mobile runner for Apache-2.0 PaddleOCR Arabic/English recognition (`arabic_PP-OCRv3_rec`).
 *
 * Verified model contract for bundled `paddle_ocr_rec_ar.onnx` + `arabic_dict.txt`:
 * - Input tensor: `x` with shape `[1, 3, 48, W]` (BGR normalized to `[-1, 1]`, height=48, dynamic width).
 * - Output tensor: `softmax_2.tmp_0` with shape `[1, T, 163]` (0 = CTC blank, 1..161 = arabic_dict.txt, 162 = space).
 * - Multi-line post images are sliced into horizontal text bands in RAM so Arabic/English text on
 *   memes and screenshots is extracted accurately without writing anything to disk.
 * - Immediately recycles every intermediate Bitmap in `finally`.
 */
class OnnxPaddleOcrEngine(
    private val recModelFile: File?,
    private val dictFile: File?
) : LocalOcrEngine {

    companion object {
        private const val TARGET_HEIGHT = 48
        private const val MIN_WIDTH = 48
        private const val MAX_WIDTH = 640
        private const val MAX_TEXT_BANDS = 6

        /**
         * Loads `arabic_dict.txt` and appends the PaddleOCR `use_space_char=True` space token
         * so indices align 1:1 with CTC output logits (0 = blank, 1..N = chars, N+1 = space).
         */
        fun loadDictionaryWithSpace(file: File?): List<String> {
            if (file == null || !file.exists() || file.length() <= 0L) return emptyList()
            return try {
                val base = file.readLines(Charsets.UTF_8)
                    .map { it.trimEnd('\r', '\n') }
                    .filter { it.isNotEmpty() }
                if (base.isEmpty()) emptyList() else base + " "
            } catch (_: Throwable) {
                emptyList()
            }
        }

        /**
         * Greedy CTC decoder compatible with PaddleOCR `CTCLabelDecode`.
         * Index 0 is the CTC blank token; repeated consecutive indices are collapsed.
         */
        fun decodeCtcLogits(
            timeSteps: Array<FloatArray>,
            dictionaryWithSpace: List<String>,
            minConfidence: Float = 0.20f
        ): String {
            if (timeSteps.isEmpty() || dictionaryWithSpace.isEmpty()) return ""
            val sb = StringBuilder()
            var prevIdx = -1
            var acceptedScoreSum = 0f
            var acceptedCount = 0

            for (probs in timeSteps) {
                if (probs.isEmpty()) continue
                var bestIdx = 0
                var bestVal = Float.NEGATIVE_INFINITY
                for (i in probs.indices) {
                    if (probs[i] > bestVal) {
                        bestVal = probs[i]
                        bestIdx = i
                    }
                }
                if (bestIdx != 0 && bestIdx != prevIdx) {
                    val dictIdx = bestIdx - 1
                    if (dictIdx in dictionaryWithSpace.indices) {
                        sb.append(dictionaryWithSpace[dictIdx])
                        acceptedScoreSum += bestVal
                        acceptedCount++
                    }
                }
                prevIdx = bestIdx
            }

            if (acceptedCount == 0) return ""
            val avgConf = acceptedScoreSum / acceptedCount
            if (avgConf < minConfidence) return ""
            val raw = sb.toString().replace(Regex("\\s+"), " ").trim()
            return normalizePaddleArabicOrder(raw)
        }

        /**
         * PaddleOCR's `arabic_PP-OCRv3_rec` outputs characters in visual left-to-right order.
         * When Arabic script is present, reverse visual order to logical Arabic order while
         * keeping contiguous Latin letters and Western digits left-to-right.
         */
        fun normalizePaddleArabicOrder(raw: String): String {
            if (raw.isBlank()) return ""
            val hasArabic = raw.any { isArabicChar(it) }
            if (!hasArabic) return raw

            val reversed = raw.reversed()
            val ltrRunRegex = Regex("[A-Za-z0-9]+(?:[._:/-][A-Za-z0-9]+)*")
            return ltrRunRegex.replace(reversed) { match ->
                match.value.reversed()
            }.replace(Regex("\\s+"), " ").trim()
        }

        private fun isArabicChar(c: Char): Boolean {
            val code = c.code
            return (code in 0x0600..0x06FF) ||
                (code in 0x0750..0x077F) ||
                (code in 0x08A0..0x08FF) ||
                (code in 0xFB50..0xFDFF) ||
                (code in 0xFE70..0xFEFF)
        }
    }

    private val sessionLock = ReentrantReadWriteLock()
    private var env: OrtEnvironment? = null
    private var recSession: OrtSession? = null
    private val dictionaryWithSpace: List<String> = loadDictionaryWithSpace(dictFile)

    @Volatile
    override var isModelAvailable: Boolean = false
        private set

    override val modelDisplayName: String
        get() = if (isModelAvailable) {
            "PaddleOCR Arabic/English v3 (ONNX Runtime المحلي)"
        } else {
            "PaddleOCR غير مثبّت"
        }

    init {
        try {
            if (recModelFile != null &&
                recModelFile.exists() &&
                recModelFile.length() > 1024L &&
                dictionaryWithSpace.isNotEmpty()
            ) {
                val environment = OrtEnvironment.getEnvironment()
                val opts = OrtSession.SessionOptions().apply {
                    setIntraOpNumThreads(2)
                    setInterOpNumThreads(1)
                    setOptimizationLevel(OrtSession.SessionOptions.OptLevel.ALL_OPT)
                }
                env = environment
                recSession = environment.createSession(recModelFile.absolutePath, opts)
                isModelAvailable = true
            }
        } catch (_: Throwable) {
            isModelAvailable = false
            close()
        }
    }

    override fun extractText(bitmap: Bitmap): OcrResult {
        if (bitmap.isRecycled || bitmap.width <= 4 || bitmap.height <= 4) {
            return OcrResult(OcrStatus.EMPTY_TEXT)
        }

        val startMs = System.currentTimeMillis()
        return sessionLock.read {
            val activeEnv = env
            val activeSession = recSession
            if (!isModelAvailable || activeEnv == null || activeSession == null) {
                return@read OcrResult(
                    status = OcrStatus.MODEL_NOT_INSTALLED,
                    message = "ملفات PaddleOCR المحلية غير مثبتة بعد"
                )
            }

            try {
                val bands = sliceHorizontalTextBands(bitmap)
                val extractedLines = mutableListOf<String>()
                try {
                    for (band in bands) {
                        val line = recognizeSingleBand(activeEnv, activeSession, band)
                        if (line.length >= 2) {
                            extractedLines.add(line)
                        }
                    }
                } finally {
                    for (band in bands) {
                        if (band !== bitmap && !band.isRecycled) {
                            band.recycle()
                        }
                    }
                }

                val elapsed = System.currentTimeMillis() - startMs
                val joined = extractedLines.joinToString("\n").trim()
                if (joined.isBlank()) {
                    OcrResult(
                        status = OcrStatus.EMPTY_TEXT,
                        inferenceTimeMs = elapsed
                    )
                } else {
                    OcrResult(
                        status = OcrStatus.SUCCESS,
                        extractedText = joined,
                        lineCount = extractedLines.size,
                        inferenceTimeMs = elapsed
                    )
                }
            } catch (t: Throwable) {
                OcrResult(
                    status = OcrStatus.ERROR,
                    message = t.message ?: "خطأ أثناء استخراج النص المحلي",
                    inferenceTimeMs = System.currentTimeMillis() - startMs
                )
            }
        }
    }

    /**
     * Runs an immediate local self-test on an in-memory bitmap to verify ONNX Runtime + PaddleOCR.
     */
    fun runOfflineSelfTest(): OcrResult {
        if (!isModelAvailable) {
            return OcrResult(
                status = OcrStatus.MODEL_NOT_INSTALLED,
                message = "ملفات PaddleOCR المحلية غير مثبتة"
            )
        }
        val testBitmap = Bitmap.createBitmap(320, 64, Bitmap.Config.ARGB_8888)
        return try {
            val canvas = Canvas(testBitmap)
            canvas.drawColor(Color.WHITE)
            val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                color = Color.BLACK
                textSize = 30f
                textAlign = Paint.Align.CENTER
            }
            canvas.drawText("WAVE 2026", 160f, 44f, paint)
            extractText(testBitmap)
        } finally {
            if (!testBitmap.isRecycled) {
                testBitmap.recycle()
            }
        }
    }

    private fun recognizeSingleBand(
        activeEnv: OrtEnvironment,
        activeSession: OrtSession,
        band: Bitmap
    ): String {
        val ratio = band.width.toFloat() / band.height.coerceAtLeast(1).toFloat()
        val scaledW = (TARGET_HEIGHT * ratio).roundToInt().coerceIn(MIN_WIDTH, MAX_WIDTH)
        val paddedW = max(scaledW, 320).coerceAtMost(MAX_WIDTH)

        val resized = Bitmap.createScaledBitmap(band, scaledW, TARGET_HEIGHT, true)
        return try {
            val pixels = IntArray(scaledW * TARGET_HEIGHT)
            resized.getPixels(pixels, 0, scaledW, 0, 0, scaledW, TARGET_HEIGHT)

            val planeSize = TARGET_HEIGHT * paddedW
            val chw = FloatArray(3 * planeSize)
            for (y in 0 until TARGET_HEIGHT) {
                val srcRowOffset = y * scaledW
                val dstRowOffset = y * paddedW
                for (x in 0 until scaledW) {
                    val c = pixels[srcRowOffset + x]
                    // PaddleOCR expects BGR channel order normalized to [-1, 1]
                    val b = (((c and 0xFF) / 255f) - 0.5f) / 0.5f
                    val g = ((((c shr 8) and 0xFF) / 255f) - 0.5f) / 0.5f
                    val r = ((((c shr 16) and 0xFF) / 255f) - 0.5f) / 0.5f
                    val dstIdx = dstRowOffset + x
                    chw[dstIdx] = b
                    chw[planeSize + dstIdx] = g
                    chw[2 * planeSize + dstIdx] = r
                }
            }

            val inputName = activeSession.inputNames.firstOrNull() ?: "x"
            val tensor = OnnxTensor.createTensor(
                activeEnv,
                FloatBuffer.wrap(chw),
                longArrayOf(1L, 3L, TARGET_HEIGHT.toLong(), paddedW.toLong())
            )
            try {
                activeSession.run(mapOf(inputName to tensor)).use { outputs ->
                    decodeRawOutput(outputs[0].value)
                }
            } finally {
                tensor.close()
            }
        } finally {
            if (resized !== band && !resized.isRecycled) {
                resized.recycle()
            }
        }
    }

    private fun sliceHorizontalTextBands(source: Bitmap): List<Bitmap> {
        val w = source.width
        val h = source.height
        if (h <= 72 || h.toFloat() / w.toFloat() <= 0.28f) {
            return listOf(source)
        }

        val probeW = min(w, 160)
        val probeH = min(h, 240)
        val probe = Bitmap.createScaledBitmap(source, probeW, probeH, false)
        val rowEnergy = FloatArray(probeH)
        try {
            val px = IntArray(probeW * probeH)
            probe.getPixels(px, 0, probeW, 0, 0, probeW, probeH)
            for (y in 0 until probeH) {
                var diffSum = 0f
                val rowOff = y * probeW
                var prevLuma = luma(px[rowOff])
                for (x in 1 until probeW) {
                    val curLuma = luma(px[rowOff + x])
                    diffSum += abs(curLuma - prevLuma)
                    prevLuma = curLuma
                }
                rowEnergy[y] = diffSum / probeW.toFloat()
            }
        } finally {
            if (probe !== source && !probe.isRecycled) {
                probe.recycle()
            }
        }

        val maxEnergy = rowEnergy.maxOrNull() ?: 0f
        if (maxEnergy < 5f) return listOf(source)

        val threshold = max(4.5f, maxEnergy * 0.22f)
        val rawRanges = mutableListOf<IntRange>()
        var inBand = false
        var startY = 0
        for (y in 0 until probeH) {
            if (rowEnergy[y] >= threshold) {
                if (!inBand) {
                    inBand = true
                    startY = y
                }
            } else if (inBand) {
                inBand = false
                if (y - startY >= 4) rawRanges.add(startY..y)
            }
        }
        if (inBand && probeH - startY >= 4) {
            rawRanges.add(startY until probeH)
        }
        if (rawRanges.isEmpty()) return listOf(source)

        val merged = mutableListOf<IntRange>()
        for (r in rawRanges) {
            val prev = merged.lastOrNull()
            if (prev != null && r.first - prev.last <= 3) {
                merged[merged.lastIndex] = prev.first..r.last
            } else {
                merged.add(r)
            }
        }

        val scaleY = h.toFloat() / probeH.toFloat()
        val bands = mutableListOf<Bitmap>()
        for (range in merged.take(MAX_TEXT_BANDS)) {
            val top = ((range.first - 2).coerceAtLeast(0) * scaleY).toInt().coerceIn(0, h - 1)
            val bottom = ((range.last + 3).coerceAtMost(probeH) * scaleY).toInt().coerceIn(top + 1, h)
            val bandH = (bottom - top).coerceAtLeast(1)
            if (bandH >= 12) {
                bands.add(Bitmap.createBitmap(source, 0, top, w, bandH))
            }
        }
        return if (bands.isEmpty()) listOf(source) else bands
    }

    private fun luma(argb: Int): Float {
        val r = (argb shr 16) and 0xFF
        val g = (argb shr 8) and 0xFF
        val b = argb and 0xFF
        return 0.299f * r + 0.587f * g + 0.114f * b
    }

    @Suppress("UNCHECKED_CAST")
    private fun decodeRawOutput(raw: Any?): String {
        val batch = raw as? Array<*> ?: return ""
        val timeSteps = batch.firstOrNull() as? Array<FloatArray> ?: return ""
        return decodeCtcLogits(timeSteps, dictionaryWithSpace)
    }

    override fun close() {
        sessionLock.write {
            try {
                recSession?.close()
            } catch (_: Throwable) {
            }
            recSession = null
            env = null
            isModelAvailable = false
        }
    }
}
