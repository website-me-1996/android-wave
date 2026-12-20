package com.example.engine

import ai.onnxruntime.OnnxTensor
import ai.onnxruntime.OrtEnvironment
import ai.onnxruntime.OrtSession
import com.example.domain.model.AnalysisMode
import com.example.domain.model.ContentPatternCategory
import com.example.domain.model.E5InputPrefix
import com.example.domain.model.EngineRuntimeTelemetry
import java.io.File
import java.nio.LongBuffer
import java.security.MessageDigest
import java.util.concurrent.atomic.AtomicLong
import kotlin.math.abs
import kotlin.math.sqrt

/**
 * Output of the local semantic text embedder.
 */
data class SemanticAnalysisVector(
    val embedding: FloatArray,
    val category: ContentPatternCategory,
    val dominantFrameKey: String?,
    val suggestedArabicTitle: String,
    val tokens: List<String>,
    val isFromOnnxModel: Boolean,
    val analysisMode: AnalysisMode = if (isFromOnnxModel) AnalysisMode.AI else AnalysisMode.UNAVAILABLE,
    val modelVersion: String = "unavailable",
    val inferenceLatencyMs: Long = 0L,
    val tokenCount: Int = tokens.size,
    val failureReason: String? = null
)

/**
 * Abstraction for strictly offline semantic text embedding.
 */
interface SemanticEmbedder {
    val isOnnxModelLoaded: Boolean
    val backendDisplayName: String
    val modelVersion: String
        get() = "unknown"

    fun analyze(text: String): SemanticAnalysisVector = analyze(text, E5InputPrefix.PASSAGE)
    fun analyze(text: String, prefix: E5InputPrefix): SemanticAnalysisVector
    fun runtimeTelemetry(): EngineRuntimeTelemetry = EngineRuntimeTelemetry(
        isModelLoaded = isOnnxModelLoaded,
        isSemanticAnalysisActive = isOnnxModelLoaded,
        analysisMode = if (isOnnxModelLoaded) AnalysisMode.AI else AnalysisMode.UNAVAILABLE,
        modelName = backendDisplayName,
        modelVersion = modelVersion
    )

    fun close() {}
}

/**
 * SentencePiece Unigram / Subword Tokenizer compatible with XLM-RoBERTa & Multilingual E5 Small.
 *
 * Uses greedy longest-subword decomposition with the SentencePiece word-boundary marker '▁' (U+2581),
 * official E5 prefixes ("query: " / "passage: "), and exact vocabulary token IDs loaded from tokenizer.json / vocab.
 */
class SentencePieceSubwordTokenizer(
    private val vocabMap: Map<String, Long>,
    private val maxSeqLength: Int = 256
) {
    companion object {
        private const val SPIECE_UNDERLINE = "\u2581"
    }

    val vocabSize: Int get() = vocabMap.size

    private val clsId: Long = vocabMap["<s>"] ?: vocabMap["[CLS]"] ?: 0L
    private val padId: Long = vocabMap["<pad>"] ?: vocabMap["[PAD]"] ?: 1L
    private val sepId: Long = vocabMap["</s>"] ?: vocabMap["[SEP]"] ?: 2L
    private val unkId: Long = vocabMap["<unk>"] ?: vocabMap["[UNK]"] ?: 3L

    data class EncodedSequence(
        val inputIds: LongArray,
        val attentionMask: LongArray,
        val tokenTypeIds: LongArray,
        val unknownTokenCount: Int
    )

    fun encode(rawText: String, prefix: E5InputPrefix = E5InputPrefix.PASSAGE): EncodedSequence {
        val cleaned = rawText.trim().replace(Regex("\\s+"), " ")
        val prefixed = if (cleaned.startsWith("query:") || cleaned.startsWith("passage:")) {
            cleaned
        } else {
            prefix.rawPrefix + cleaned
        }

        val ids = ArrayList<Long>(maxSeqLength.coerceAtMost(256))
        ids.add(clsId)
        var unkCount = 0

        val words = prefixed.split(' ').filter { it.isNotBlank() }
        for (word in words) {
            if (ids.size >= maxSeqLength - 1) break
            val spWord = SPIECE_UNDERLINE + word
            val direct = vocabMap[spWord] ?: vocabMap[word]
            if (direct != null) {
                ids.add(direct)
                continue
            }

            // Greedy longest-match SentencePiece subword segmentation
            var pos = 0
            while (pos < spWord.length && ids.size < maxSeqLength - 1) {
                var matchedId: Long? = null
                var matchedEnd = pos
                val maxEnd = (pos + 24).coerceAtMost(spWord.length)
                for (end in maxEnd downTo pos + 1) {
                    val piece = spWord.substring(pos, end)
                    val id = vocabMap[piece]
                    if (id != null) {
                        matchedId = id
                        matchedEnd = end
                        break
                    }
                }
                if (matchedId != null) {
                    ids.add(matchedId)
                    pos = matchedEnd
                } else {
                    ids.add(unkId)
                    unkCount++
                    pos += 1
                }
            }
        }

        if (ids.size == 1) {
            ids.add(unkId)
            unkCount++
        }
        ids.add(sepId)

        val seqLen = ids.size
        val inputIds = LongArray(seqLen) { ids[it] }
        val attentionMask = LongArray(seqLen) { if (ids[it] == padId) 0L else 1L }
        val tokenTypeIds = LongArray(seqLen) { 0L }
        return EncodedSequence(
            inputIds = inputIds,
            attentionMask = attentionMask,
            tokenTypeIds = tokenTypeIds,
            unknownTokenCount = unkCount
        )
    }
}

/**
 * Real ONNX Runtime Mobile embedder for Multilingual E5 Small (INT8 quantized).
 *
 * Strict production guarantees:
 * - Runs real OrtEnvironment / OrtSession / OnnxTensor / session.run() inference.
 * - Performs Masked Mean Pooling + L2 Normalization per Multilingual E5 documentation.
 * - Tracks live success/failure counts, latency, SHA-256, model size, and exact failure reasons.
 * - NEVER silently falls back to hash/keyword heuristics on failure!
 */
class OnnxMultilingualE5Embedder(
    private val modelFile: File,
    private val vocabFile: File?,
    val isLiteBundledModel: Boolean = false,
    private val maxSeqLength: Int = 256,
    private val minExpectedModelBytes: Long = if (isLiteBundledModel) 1024L else 5L * 1024L * 1024L
) : SemanticEmbedder {

    companion object {
        const val FULL_E5_VERSION = "multilingual-e5-small-int8-v1"
        const val FULL_E5_NAME = "intfloat/multilingual-e5-small (INT8 ONNX)"
    }

    private var env: OrtEnvironment? = null
    private var session: OrtSession? = null
    private val vocabMap: Map<String, Long> = loadVocab(vocabFile)
    private val tokenizer = SentencePieceSubwordTokenizer(vocabMap, maxSeqLength)

    private val successCount = AtomicLong(0L)
    private val failureCount = AtomicLong(0L)
    private val totalLatencyMs = AtomicLong(0L)
    private val lastLatencyMs = AtomicLong(0L)
    private val lastSuccessEpochMs = AtomicLong(0L)

    @Volatile
    var lastFailureReason: String? = null
        private set

    @Volatile
    var isOrtRuntimeAvailable: Boolean = false
        private set

    @Volatile
    var modelLoadTimeMs: Long = 0L
        private set

    @Volatile
    var detectedEmbeddingDim: Int = 384
        private set

    val modelSizeBytes: Long = if (modelFile.exists()) modelFile.length() else 0L
    val modelSha256: String = if (modelFile.exists() && modelSizeBytes > 0L) computeSha256(modelFile) else ""

    override var isOnnxModelLoaded: Boolean = false
        private set

    override val modelVersion: String
        get() = if (isLiteBundledModel) "wave-lite-onnx-v1" else FULL_E5_VERSION

    override val backendDisplayName: String
        get() = when {
            isOnnxModelLoaded && !isLiteBundledModel -> "Multilingual E5 Small INT8 (ONNX Runtime المحلي)"
            isOnnxModelLoaded && isLiteBundledModel -> "Wave Lite Semantic ONNX (اختباري)"
            else -> "التحليل الدلالي غير متاح (Multilingual E5 غير محمّل)"
        }

    init {
        val startMs = System.currentTimeMillis()
        try {
            val environment = OrtEnvironment.getEnvironment()
            isOrtRuntimeAvailable = true

            when {
                !modelFile.exists() -> {
                    lastFailureReason = "ملف النموذج غير موجود: ${modelFile.name}"
                }
                modelFile.length() < minExpectedModelBytes -> {
                    lastFailureReason = "ملف النموذج غير مكتمل أو أصغر من الحجم المتوقع (${modelFile.length()} بايت)"
                }
                !isLiteBundledModel && vocabMap.isEmpty() -> {
                    lastFailureReason = "ملف قاموس المفردات (e5_vocab.txt) غير موجود أو فارغ — يلزم تثبيت Tokenizer مع النموذج"
                }
                else -> {
                    val options = OrtSession.SessionOptions().apply {
                        setIntraOpNumThreads(2)
                        setInterOpNumThreads(1)
                        setOptimizationLevel(OrtSession.SessionOptions.OptLevel.ALL_OPT)
                    }
                    env = environment
                    session = environment.createSession(modelFile.absolutePath, options)
                    isOnnxModelLoaded = true
                    lastFailureReason = null
                }
            }
        } catch (t: Throwable) {
            isOnnxModelLoaded = false
            lastFailureReason = "فشل تهيئة ONNX Runtime: ${t.javaClass.simpleName}: ${t.message ?: "خطأ غير معروف"}"
            close()
        } finally {
            modelLoadTimeMs = (System.currentTimeMillis() - startMs).coerceAtLeast(0L)
        }
    }

    override fun analyze(text: String, prefix: E5InputPrefix): SemanticAnalysisVector {
        val normalizedTokens = ArabicTextNormalizer.tokenize(text)
        val activeEnv = env
        val activeSession = session

        if (!isOnnxModelLoaded || activeEnv == null || activeSession == null) {
            failureCount.incrementAndGet()
            val reason = lastFailureReason ?: "نموذج Multilingual E5 Small INT8 غير محمّل"
            return SemanticAnalysisVector(
                embedding = FloatArray(0),
                category = ContentPatternCategory.GENERAL,
                dominantFrameKey = null,
                suggestedArabicTitle = deriveTitleFromTokens(normalizedTokens),
                tokens = normalizedTokens,
                isFromOnnxModel = false,
                analysisMode = AnalysisMode.UNAVAILABLE,
                modelVersion = "unavailable",
                inferenceLatencyMs = 0L,
                tokenCount = normalizedTokens.size,
                failureReason = reason
            )
        }

        val startNs = System.nanoTime()
        return try {
            val encoded = tokenizer.encode(text, prefix)
            val shape = longArrayOf(1L, encoded.inputIds.size.toLong())
            val inputs = mutableMapOf<String, OnnxTensor>()
            val inputNames = activeSession.inputNames

            try {
                if ("input_ids" in inputNames) {
                    inputs["input_ids"] = OnnxTensor.createTensor(activeEnv, LongBuffer.wrap(encoded.inputIds), shape)
                }
                if ("attention_mask" in inputNames) {
                    inputs["attention_mask"] = OnnxTensor.createTensor(activeEnv, LongBuffer.wrap(encoded.attentionMask), shape)
                }
                if ("token_type_ids" in inputNames) {
                    inputs["token_type_ids"] = OnnxTensor.createTensor(activeEnv, LongBuffer.wrap(encoded.tokenTypeIds), shape)
                }

                if (inputs.isEmpty()) {
                    error("أسماء مدخلات جلسة ONNX غير متوافقة: $inputNames")
                }

                activeSession.run(inputs).use { result ->
                    val rawOutput = result[0].value
                    val pooled = extractMeanPooledVector(rawOutput, encoded.attentionMask)
                    if (pooled.isEmpty()) {
                        error("مخرجات جلسة ONNX فارغة")
                    }
                    detectedEmbeddingDim = pooled.size
                    val normalized = l2Normalize(pooled)
                    val elapsedMs = ((System.nanoTime() - startNs) / 1_000_000L).coerceAtLeast(1L)
                    successCount.incrementAndGet()
                    totalLatencyMs.addAndGet(elapsedMs)
                    lastLatencyMs.set(elapsedMs)
                    lastSuccessEpochMs.set(System.currentTimeMillis())
                    lastFailureReason = null

                    SemanticAnalysisVector(
                        embedding = normalized,
                        category = ContentPatternCategory.GENERAL,
                        dominantFrameKey = null,
                        suggestedArabicTitle = deriveTitleFromTokens(normalizedTokens),
                        tokens = normalizedTokens,
                        isFromOnnxModel = true,
                        analysisMode = AnalysisMode.AI,
                        modelVersion = modelVersion,
                        inferenceLatencyMs = elapsedMs,
                        tokenCount = encoded.inputIds.size,
                        failureReason = null
                    )
                }
            } finally {
                inputs.values.forEach { tensor ->
                    runCatching { tensor.close() }
                }
            }
        } catch (t: Throwable) {
            val elapsedMs = ((System.nanoTime() - startNs) / 1_000_000L).coerceAtLeast(0L)
            failureCount.incrementAndGet()
            lastLatencyMs.set(elapsedMs)
            val reason = "فشل استدلال ONNX: ${t.javaClass.simpleName}: ${t.message ?: "خطأ غير معروف"}"
            lastFailureReason = reason
            SemanticAnalysisVector(
                embedding = FloatArray(0),
                category = ContentPatternCategory.GENERAL,
                dominantFrameKey = null,
                suggestedArabicTitle = deriveTitleFromTokens(normalizedTokens),
                tokens = normalizedTokens,
                isFromOnnxModel = false,
                analysisMode = AnalysisMode.UNAVAILABLE,
                modelVersion = "unavailable",
                inferenceLatencyMs = elapsedMs,
                tokenCount = normalizedTokens.size,
                failureReason = reason
            )
        }
    }

    override fun runtimeTelemetry(): EngineRuntimeTelemetry {
        val succ = successCount.get()
        val avg = if (succ > 0L) totalLatencyMs.get().toDouble() / succ.toDouble() else 0.0
        val lastSucc = lastSuccessEpochMs.get().takeIf { it > 0L }
        return EngineRuntimeTelemetry(
            isModelLoaded = isOnnxModelLoaded,
            isOrtRuntimeAvailable = isOrtRuntimeAvailable,
            isSemanticAnalysisActive = isOnnxModelLoaded,
            analysisMode = if (isOnnxModelLoaded) AnalysisMode.HYBRID else AnalysisMode.UNAVAILABLE,
            modelName = FULL_E5_NAME,
            modelVersion = if (isOnnxModelLoaded) modelVersion else "unloaded",
            modelFilePath = modelFile.absolutePath,
            modelSizeBytes = modelSizeBytes,
            modelSha256 = modelSha256,
            tokenizerInfo = "SentencePiece Unigram (${tokenizer.vocabSize} مفردة)",
            maxSeqLength = maxSeqLength,
            embeddingDimension = detectedEmbeddingDim,
            modelLoadTimeMs = modelLoadTimeMs,
            successfulInferences = succ,
            failedInferences = failureCount.get(),
            lastInferenceLatencyMs = lastLatencyMs.get(),
            averageInferenceLatencyMs = avg,
            lastSuccessfulInferenceAtMs = lastSucc,
            lastFailureReason = lastFailureReason
        )
    }

    override fun close() {
        runCatching { session?.close() }
        session = null
        env = null
        isOnnxModelLoaded = false
    }

    @Suppress("UNCHECKED_CAST")
    private fun extractMeanPooledVector(rawOutput: Any?, attentionMask: LongArray): FloatArray {
        return when (rawOutput) {
            is Array<*> -> {
                val first = rawOutput.firstOrNull()
                if (first is FloatArray) {
                    first.copyOf()
                } else if (first is Array<*>) {
                    val seq = first as Array<FloatArray>
                    val hiddenSize = seq.firstOrNull()?.size ?: return FloatArray(0)
                    val accum = FloatArray(hiddenSize)
                    var validCount = 0f
                    for (i in seq.indices) {
                        if (i < attentionMask.size && attentionMask[i] == 1L) {
                            val tokenVec = seq[i]
                            for (d in 0 until hiddenSize) {
                                accum[d] += tokenVec[d]
                            }
                            validCount += 1f
                        }
                    }
                    if (validCount > 0f) {
                        for (d in 0 until hiddenSize) accum[d] /= validCount
                    }
                    accum
                } else {
                    FloatArray(0)
                }
            }
            else -> FloatArray(0)
        }
    }

    private fun loadVocab(file: File?): Map<String, Long> {
        if (file == null || !file.exists() || file.length() <= 0L) return emptyMap()
        return try {
            val map = HashMap<String, Long>(32_768)
            file.bufferedReader(Charsets.UTF_8).useLines { lines ->
                lines.forEachIndexed { index, line ->
                    val token = line.trimEnd('\r', '\n')
                    if (token.isNotEmpty()) {
                        map[token] = index.toLong()
                    }
                }
            }
            map
        } catch (_: Throwable) {
            emptyMap()
        }
    }

    private fun computeSha256(file: File): String = try {
        val md = MessageDigest.getInstance("SHA-256")
        val buf = ByteArray(64 * 1024)
        file.inputStream().use { input ->
            while (true) {
                val r = input.read(buf)
                if (r == -1) break
                md.update(buf, 0, r)
            }
        }
        md.digest().joinToString("") { "%02x".format(it) }
    } catch (_: Throwable) {
        ""
    }

    private fun deriveTitleFromTokens(tokens: List<String>): String {
        val meaningful = tokens.filter { it.length >= 3 }.distinct().take(3)
        return if (meaningful.isEmpty()) "موضوع عام" else meaningful.joinToString(" ")
    }
}

/**
 * Strict production embedder that enforces real Multilingual E5 Small INT8 ONNX inference ONLY.
 *
 * When the full ONNX model is not installed or fails to initialize, this embedder explicitly reports
 * [AnalysisMode.UNAVAILABLE] with the exact failure reason instead of silently fabricating embeddings.
 */
class StrictProductionEmbedder(
    private val onnxEmbedder: OnnxMultilingualE5Embedder?,
    private val missingModelReason: String =
        "ملف نموذج Multilingual E5 Small INT8 (e5_small_int8.onnx) غير مثبّت محليًا بعد. قم بتنزيله أو استيراده لتفعيل التحليل الدلالي الحقيقي.",
    private val modelDirectoryPath: String = ""
) : SemanticEmbedder {

    private val unavailableAttempts = AtomicLong(0L)

    override val isOnnxModelLoaded: Boolean
        get() = onnxEmbedder?.isOnnxModelLoaded == true && !onnxEmbedder.isLiteBundledModel

    override val modelVersion: String
        get() = if (isOnnxModelLoaded) onnxEmbedder!!.modelVersion else "unavailable"

    override val backendDisplayName: String
        get() = if (isOnnxModelLoaded) {
            onnxEmbedder!!.backendDisplayName
        } else {
            "التحليل الدلالي متوقف (بانتظار Multilingual E5 Small INT8)"
        }

    override fun analyze(text: String, prefix: E5InputPrefix): SemanticAnalysisVector {
        val active = onnxEmbedder
        if (active != null && active.isOnnxModelLoaded && !active.isLiteBundledModel) {
            return active.analyze(text, prefix)
        }
        unavailableAttempts.incrementAndGet()
        val tokens = ArabicTextNormalizer.tokenize(text)
        val reason = active?.lastFailureReason ?: missingModelReason
        return SemanticAnalysisVector(
            embedding = FloatArray(0),
            category = ContentPatternCategory.GENERAL,
            dominantFrameKey = null,
            suggestedArabicTitle = "التحليل الدلالي غير متاح",
            tokens = tokens,
            isFromOnnxModel = false,
            analysisMode = AnalysisMode.UNAVAILABLE,
            modelVersion = "unavailable",
            inferenceLatencyMs = 0L,
            tokenCount = tokens.size,
            failureReason = reason
        )
    }

    override fun runtimeTelemetry(): EngineRuntimeTelemetry {
        val active = onnxEmbedder
        if (active != null) {
            val base = active.runtimeTelemetry()
            return if (isOnnxModelLoaded) {
                base
            } else {
                base.copy(
                    isModelLoaded = false,
                    isSemanticAnalysisActive = false,
                    analysisMode = AnalysisMode.UNAVAILABLE,
                    failedInferences = base.failedInferences + unavailableAttempts.get(),
                    lastFailureReason = base.lastFailureReason ?: missingModelReason
                )
            }
        }
        val ortAvailable = runCatching {
            OrtEnvironment.getEnvironment()
            true
        }.getOrDefault(false)

        return EngineRuntimeTelemetry(
            isModelLoaded = false,
            isOrtRuntimeAvailable = ortAvailable,
            isSemanticAnalysisActive = false,
            analysisMode = AnalysisMode.UNAVAILABLE,
            modelFilePath = modelDirectoryPath,
            failedInferences = unavailableAttempts.get(),
            lastFailureReason = missingModelReason
        )
    }

    override fun close() {
        onnxEmbedder?.close()
    }
}

/**
 * TEST / ABLATION HARNESS ONLY — NOT used in production WaveViewModel.
 *
 * Retained exclusively for deterministic JVM unit tests and Ablation comparisons
 * where ONNX native binaries are absent or intentionally isolated.
 */
class LocalSemanticFallbackEmbedder : SemanticEmbedder {

    override val isOnnxModelLoaded: Boolean = false
    override val modelVersion: String = "test-heuristic-harness-v1"
    override val backendDisplayName: String =
        "محرك اختباري غير عصبي (للاختبارات وعزل المكونات فقط)"

    private data class SemanticFrame(
        val key: String,
        val arabicTitle: String,
        val category: ContentPatternCategory,
        val primaryDimensions: IntArray,
        val anchorKeywords: Set<String>,
        val secondaryKeywords: Set<String>,
        val negativeGuards: Set<String> = emptySet()
    )

    private val semanticFrames = listOf(
        SemanticFrame(
            key = "ai_jobs_replacement",
            arabicTitle = "الذكاء الاصطناعي ومستقبل الوظائف",
            category = ContentPatternCategory.TOPIC,
            primaryDimensions = intArrayOf(0, 1, 2, 3, 4, 5, 6, 7),
            anchorKeywords = setOf(
                "سيستبدل", "ستستبدل", "استبدال", "يستبدل", "تستبدل", "انتهي", "نهايه", "مستقبل", "وظائف", "وظيفه",
                "تسريح", "بطاله", "تهديد", "يهدد", "تهدد", "مهدده", "خطر", "replace", "replacing", "replaced", "obsolete",
                "layoffs", "extinct", "dead", "هيقعد", "هيطير", "ملهاش", "شغل", "البرمجه انتهت",
                "سوق العمل", "وظايف"
            ),
            secondaryKeywords = setOf(
                "ذكاء", "اصطناعي", "مبرمجين", "مبرمج", "مطورين", "مطوري", "برمجيات", "برمجه",
                "مهندسين", "كود", "ai", "developers", "programmers", "engineers", "software", "coding", "jobs"
            ),
            negativeGuards = setOf(
                "شرح", "دوره", "كورس", "تطبيقات", "angular", "react", "kotlin", "flutter",
                "خطوات", "درس", "تعلم", "مثال", "tutorial", "guide", "build", "how to"
            )
        ),
        SemanticFrame(
            key = "dev_tutorial_engineering",
            arabicTitle = "شروحات وتطوير التطبيقات",
            category = ContentPatternCategory.TUTORIAL,
            primaryDimensions = intArrayOf(16, 17, 18, 19, 20, 21, 22, 23),
            anchorKeywords = setOf(
                "شرح", "دوره", "كورس", "درس", "خطوات", "تطوير", "بناء", "برمجه تطبيق",
                "angular", "react", "kotlin", "compose", "flutter", "python", "tutorial", "guide",
                "مكتبه", "واجهه", "مثال عملي", "نصائح برمجيه", "تطبيقات"
            ),
            secondaryKeywords = setOf(
                "استخدام", "كيفيه", "طريقه", "اداه", "مشروع", "كود", "تحديث", "اصدار", "framework"
            )
        ),
        SemanticFrame(
            key = "career_achievements",
            arabicTitle = "الإنجازات المهنية والشخصية",
            category = ContentPatternCategory.ACHIEVEMENT,
            primaryDimensions = intArrayOf(32, 33, 34, 35, 36, 37, 38, 39),
            anchorKeywords = setOf(
                "يسعدني", "فخور", "الحمدلله", "انضمامي", "ترقيتي", "ترقيه", "شهاده", "تخرجت",
                "حصلت", "جائزه", "منصب", "وظيفه جديده", "انجاز", "مبروك", "فرحان", "اخيرا",
                "excited", "thrilled", "proud", "announce", "joined", "promoted", "certification", "graduated"
            ),
            secondaryKeywords = setOf(
                "شركه", "فريق", "رحله", "عمل", "شكر", "مجهود", "تعب", "نجاح", "منحه", "مسابقه"
            )
        ),
        SemanticFrame(
            key = "memes_sarcasm",
            arabicTitle = "الكوميكس والمنشورات الساخرة",
            category = ContentPatternCategory.MEME,
            primaryDimensions = intArrayOf(48, 49, 50, 51, 52, 53, 54, 55),
            anchorKeywords = setOf(
                "كوميك", "كوميكس", "ميم", "ميمز", "نكته", "سخريه", "ساخر", "ضحك", "مضحك",
                "تريقه", "بوست ساخر", "لما تصحي", "لما تفتح", "شكلي وانا", "المرتب خلص",
                "meme", "memes", "funny", "lol", "sarcasm", "pov", "موقف مضحك", "هزار"
            ),
            secondaryKeywords = setOf(
                "الاحد", "الشغل", "المدير", "المرتب", "اخر الشهر", "امتحانات", "كليه", "قهوه الصبح"
            )
        ),
        SemanticFrame(
            key = "breaking_incident",
            arabicTitle = "تغطية حادث متداول",
            category = ContentPatternCategory.INCIDENT,
            primaryDimensions = intArrayOf(64, 65, 66, 67, 68, 69, 70, 71),
            anchorKeywords = setOf(
                "عاجل", "حادث", "تصادم", "حريق", "انهيار", "واقعه", "تفاصيل الحادث", "شهود عيان",
                "الاسعاف", "الطريق الدائري", "انفجار", "كارثه", "تحقيقات", "بيان رسمي", "اصابات",
                "breaking", "accident", "incident", "crash", "fire"
            ),
            secondaryKeywords = setOf(
                "طريق", "سيارات", "مرور", "انقاذ", "مستشفي", "شرطه", "اخلاء", "خسائر", "لحظه"
            )
        ),
        SemanticFrame(
            key = "economy_markets_news",
            arabicTitle = "أخبار الاقتصاد والأسعار",
            category = ContentPatternCategory.NEWS,
            primaryDimensions = intArrayOf(80, 81, 82, 83, 84, 85, 86, 87),
            anchorKeywords = setOf(
                "الدولار", "دولار", "الذهب", "ذهب", "التضخم", "تضخم", "الفائده", "البنك المركزي",
                "اسعار", "سعر الصرف", "بورصه", "اقتصاد", "ارتفاع الاسعار", "جنيه", "عمله",
                "inflation", "economy", "gold", "dollar", "rates"
            ),
            secondaryKeywords = setOf(
                "سوق", "بنك", "استثمار", "توقعات", "قرار", "زياده", "هبوط", "قفزه", "تقرير"
            )
        ),
        SemanticFrame(
            key = "football_sports_trend",
            arabicTitle = "مباريات وأخبار كرة القدم",
            category = ContentPatternCategory.TOPIC,
            primaryDimensions = intArrayOf(96, 97, 98, 99, 100, 101, 102, 103),
            anchorKeywords = setOf(
                "مباراه", "ماتش", "هدف", "جول", "الاهلي", "الزمالك", "ليفربول", "صلاح", "ريال مدريد",
                "برشلونه", "دوري", "بطوله", "مدرب", "حكم", "تشكيل", "صفقه", "كاس", "كره القدم"
            ),
            secondaryKeywords = setOf(
                "ملعب", "جماهير", "فوز", "خساره", "تعادل", "شوط", "لاعب", "نادي", "موسم"
            )
        )
    )

    override fun analyze(text: String, prefix: E5InputPrefix): SemanticAnalysisVector {
        val normalized = ArabicTextNormalizer.normalize(text)
        val tokens = ArabicTextNormalizer.tokenize(text)
        val vector = FloatArray(384)

        var bestFrame: SemanticFrame? = null
        var bestFrameScore = 0f

        for (frame in semanticFrames) {
            val guardHits = countMatches(normalized, tokens, frame.negativeGuards)
            val anchorHits = countMatches(normalized, tokens, frame.anchorKeywords)
            val secondaryHits = countMatches(normalized, tokens, frame.secondaryKeywords)

            val rawScore = (anchorHits * 2.2f + secondaryHits * 0.9f) - (guardHits * 3.0f)
            val qualifies = (anchorHits >= 1 && (anchorHits + secondaryHits) >= 2 && guardHits == 0) ||
                (anchorHits >= 2 && guardHits == 0)
            if (qualifies && rawScore > bestFrameScore) {
                bestFrameScore = rawScore
                bestFrame = frame
            }
        }

        if (bestFrame != null) {
            val weight = (2.6f + bestFrameScore.coerceAtMost(4f) * 0.4f)
            for (dim in bestFrame.primaryDimensions) {
                vector[dim] += weight
            }
        }

        for (token in tokens) {
            val bucket = 128 + (abs(token.hashCode()) % 128)
            val sign = if ((token.hashCode() and 1) == 0) 1f else -1f
            vector[bucket] += sign * 0.85f
        }

        val ngrams = ArabicTextNormalizer.charNgrams(tokens, 3)
        for (ng in ngrams) {
            val bucket = 256 + (abs(ng.hashCode()) % 128)
            val sign = if ((ng.hashCode() and 1) == 0) 1f else -1f
            vector[bucket] += sign * 0.25f
        }

        val normalizedVector = l2Normalize(vector)
        val suggestedTitle = bestFrame?.arabicTitle ?: deriveTitleFromTokens(tokens)
        val category = bestFrame?.category ?: ContentPatternCategory.GENERAL

        return SemanticAnalysisVector(
            embedding = normalizedVector,
            category = category,
            dominantFrameKey = bestFrame?.key,
            suggestedArabicTitle = suggestedTitle,
            tokens = tokens,
            isFromOnnxModel = false,
            analysisMode = AnalysisMode.RULES_ONLY,
            modelVersion = modelVersion,
            inferenceLatencyMs = 0L,
            tokenCount = tokens.size,
            failureReason = null
        )
    }

    private fun countMatches(normalized: String, tokens: List<String>, keywords: Set<String>): Int {
        if (keywords.isEmpty()) return 0
        var count = 0
        val tokenSet = tokens.toHashSet()
        for (kw in keywords) {
            val normKw = ArabicTextNormalizer.normalize(kw)
            if (normKw.contains(' ')) {
                if (normalized.contains(normKw)) count++
            } else {
                if (normKw in tokenSet || tokens.any { it.contains(normKw) && normKw.length >= 4 }) {
                    count++
                }
            }
        }
        return count
    }

    private fun deriveTitleFromTokens(tokens: List<String>): String {
        val meaningful = tokens.filter { it.length >= 3 }.distinct().take(3)
        return if (meaningful.isEmpty()) "موضوع عام" else meaningful.joinToString(" ")
    }
}

/**
 * Legacy test wrapper retained for existing unit tests; production code uses [StrictProductionEmbedder].
 */
class CompositeLocalEmbedder(
    private val onnxEmbedder: OnnxMultilingualE5Embedder?,
    private val fallbackEmbedder: LocalSemanticFallbackEmbedder = LocalSemanticFallbackEmbedder()
) : SemanticEmbedder {

    override val isOnnxModelLoaded: Boolean
        get() = onnxEmbedder?.isOnnxModelLoaded == true

    override val modelVersion: String
        get() = if (isOnnxModelLoaded) onnxEmbedder!!.modelVersion else fallbackEmbedder.modelVersion

    override val backendDisplayName: String
        get() = if (isOnnxModelLoaded) {
            onnxEmbedder!!.backendDisplayName
        } else {
            fallbackEmbedder.backendDisplayName
        }

    override fun analyze(text: String, prefix: E5InputPrefix): SemanticAnalysisVector {
        return if (isOnnxModelLoaded) {
            onnxEmbedder!!.analyze(text, prefix)
        } else {
            fallbackEmbedder.analyze(text, prefix)
        }
    }

    override fun close() {
        onnxEmbedder?.close()
    }
}

fun cosineSimilarity(a: FloatArray, b: FloatArray): Float {
    val len = minOf(a.size, b.size)
    if (len == 0) return 0f
    var dot = 0f
    var normA = 0f
    var normB = 0f
    for (i in 0 until len) {
        dot += a[i] * b[i]
        normA += a[i] * a[i]
        normB += b[i] * b[i]
    }
    val denom = sqrt(normA) * sqrt(normB)
    return if (denom > 1e-6f) (dot / denom).coerceIn(-1f, 1f) else 0f
}

fun l2Normalize(vec: FloatArray): FloatArray {
    var sumSq = 0f
    for (v in vec) sumSq += v * v
    val norm = sqrt(sumSq)
    if (norm <= 1e-6f) return vec
    return FloatArray(vec.size) { vec[it] / norm }
}
