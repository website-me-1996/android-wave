package com.example.engine

import android.content.Context
import android.net.Uri
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.io.File
import java.net.HttpURLConnection
import java.net.URL

/**
 * Manages strictly local ONNX model assets stored inside the app's private directory.
 *
 * - Automatically extracts the bundled lightweight semantic ONNX model (`wave_lite_embedder.onnx`)
 *   from APK assets so ONNX Runtime Mobile runs 100% offline from first launch.
 * - Supports optional user-initiated one-tap download of the full MIT-licensed
 *   Multilingual E5 Small INT8 ONNX model (`Xenova/multilingual-e5-small`) for permanent offline use.
 * - Supports air-gapped local file import via Android Storage Access Framework (SAF).
 * - Never sends any user posts or content over the network.
 */
class LocalModelRegistry(private val context: Context) {

    companion object {
        const val MODELS_DIR_NAME = "wave_models"
        const val LITE_MODEL_FILE = "wave_lite_embedder.onnx"
        const val LITE_VOCAB_FILE = "wave_lite_vocab.txt"
        const val E5_MODEL_FILE = "e5_small_int8.onnx"
        const val E5_VOCAB_FILE = "e5_vocab.txt"
        const val PADDLE_OCR_DET_FILE = "paddle_ocr_det.onnx"
        const val PADDLE_OCR_REC_FILE = "paddle_ocr_rec_ar.onnx"
        const val PADDLE_OCR_DICT_FILE = "arabic_dict.txt"

        // Official open-source MIT Hugging Face quantized ONNX repository for Multilingual E5 Small
        private const val HF_E5_QUANTIZED_ONNX_URL =
            "https://huggingface.co/Xenova/multilingual-e5-small/resolve/main/onnx/model_quantized.onnx"
        private const val HF_E5_TOKENIZER_JSON_URL =
            "https://huggingface.co/Xenova/multilingual-e5-small/resolve/main/tokenizer.json"

        private const val MIN_E5_MODEL_BYTES = 50L * 1024L * 1024L
        private const val MIN_TOKENIZER_BYTES = 64L * 1024L
    }

    data class ModelInventory(
        val modelsDir: File,
        val liteModelFile: File?,
        val liteVocabFile: File?,
        val e5ModelFile: File?,
        val e5VocabFile: File?,
        val paddleOcrDetFile: File?,
        val paddleOcrRecFile: File?,
        val paddleOcrDictFile: File?
    ) {
        val hasLiteModel: Boolean get() = liteModelFile != null && liteModelFile.length() > 1024L
        val hasE5Model: Boolean get() = e5ModelFile != null && e5ModelFile.length() > 1024L
        val hasPaddleOcr: Boolean get() = paddleOcrRecFile != null && paddleOcrRecFile.length() > 1024L
    }

    fun getModelsDirectory(): File {
        val dir = File(context.filesDir, MODELS_DIR_NAME)
        if (!dir.exists()) {
            dir.mkdirs()
        }
        return dir
    }

    /**
     * Checks local private storage and bundled APK assets for offline ONNX model files.
     */
    suspend fun inspectInventory(): ModelInventory = withContext(Dispatchers.IO) {
        val dir = getModelsDirectory()
        // Always ensure bundled lightweight ONNX semantic model is extracted locally
        copyBundledAssetIfExists("models/$LITE_MODEL_FILE", File(dir, LITE_MODEL_FILE))
        copyBundledAssetIfExists("models/$LITE_VOCAB_FILE", File(dir, LITE_VOCAB_FILE))
        // Copy any optional pre-bundled full models if present
        copyBundledAssetIfExists("models/$E5_MODEL_FILE", File(dir, E5_MODEL_FILE))
        copyBundledAssetIfExists("models/$E5_VOCAB_FILE", File(dir, E5_VOCAB_FILE))
        copyBundledAssetIfExists("models/$PADDLE_OCR_DET_FILE", File(dir, PADDLE_OCR_DET_FILE))
        copyBundledAssetIfExists("models/$PADDLE_OCR_REC_FILE", File(dir, PADDLE_OCR_REC_FILE))
        copyBundledAssetIfExists("models/$PADDLE_OCR_DICT_FILE", File(dir, PADDLE_OCR_DICT_FILE))

        ModelInventory(
            modelsDir = dir,
            liteModelFile = existingNonEmpty(File(dir, LITE_MODEL_FILE)),
            liteVocabFile = existingNonEmpty(File(dir, LITE_VOCAB_FILE)),
            e5ModelFile = existingNonEmpty(File(dir, E5_MODEL_FILE)),
            e5VocabFile = existingNonEmpty(File(dir, E5_VOCAB_FILE)),
            paddleOcrDetFile = existingNonEmpty(File(dir, PADDLE_OCR_DET_FILE)),
            paddleOcrRecFile = existingNonEmpty(File(dir, PADDLE_OCR_REC_FILE)),
            paddleOcrDictFile = existingNonEmpty(File(dir, PADDLE_OCR_DICT_FILE))
        )
    }

    /**
     * Downloads the official MIT-licensed Multilingual E5 Small quantized INT8 ONNX model
     * and extracts its vocabulary locally so inference runs 100% offline afterward.
     * Invoked ONLY when the user explicitly clicks "تنزيل الآن".
     */
    suspend fun downloadFullE5Model(
        onProgress: (percent: Int, detail: String) -> Unit
    ): Result<File> = withContext(Dispatchers.IO) {
        runCatching {
            val dir = getModelsDirectory()
            val tmpModel = File(dir, "$E5_MODEL_FILE.tmp")
            val finalModel = File(dir, E5_MODEL_FILE)
            val tmpTok = File(dir, "tokenizer.json.tmp")
            val tmpVocab = File(dir, "$E5_VOCAB_FILE.tmp")
            val vocabOut = File(dir, E5_VOCAB_FILE)

            try {
                // Step 1: Download tokenizer.json (small, ~17MB or less) and extract vocab
                onProgress(2, "جاري تنزيل قاموس المفردات العربي/الإنجليزي...")
                downloadUrlToFile(HF_E5_TOKENIZER_JSON_URL, tmpTok) { downloaded, total ->
                    val subPct = if (total > 0L) ((downloaded * 10) / total).toInt().coerceIn(2, 10) else 5
                    onProgress(subPct, "تنزيل قاموس المفردات (${formatMb(downloaded)})")
                }
                if (tmpTok.length() < MIN_TOKENIZER_BYTES) {
                    tmpTok.delete()
                    error("ملف قاموس المفردات الذي تم تنزيله غير مكتمل")
                }
                extractVocabFromTokenizerJson(tmpTok, tmpVocab)
                if (tmpVocab.length() <= 0L) {
                    tmpVocab.delete()
                    error("تعذر إنشاء ملف مفردات صالح")
                }
                atomicReplace(tmpVocab, vocabOut)
                tmpTok.delete()

                // Step 2: Download quantized INT8 ONNX weights (~118 MB)
                onProgress(12, "جاري تنزيل نموذج Multilingual E5 Small INT8...")
                downloadUrlToFile(HF_E5_QUANTIZED_ONNX_URL, tmpModel) { downloaded, total ->
                    val pct = if (total > 0L) {
                        12 + ((downloaded * 86) / total).toInt().coerceIn(0, 86)
                    } else {
                        50
                    }
                    val totalStr = if (total > 0L) " / ${formatMb(total)}" else ""
                    onProgress(pct, "تم تنزيل ${formatMb(downloaded)}$totalStr")
                }

                if (tmpModel.length() < MIN_E5_MODEL_BYTES) {
                    tmpModel.delete()
                    error("الملف الذي تم تنزيله غير مكتمل")
                }
                atomicReplace(tmpModel, finalModel)
                onProgress(100, "تم تثبيت Multilingual E5 Small INT8 محليًا بنجاح")
                finalModel
            } catch (t: Throwable) {
                tmpModel.delete()
                tmpTok.delete()
                tmpVocab.delete()
                throw t
            }
        }
    }

    private suspend fun downloadUrlToFile(
        urlString: String,
        target: File,
        onBytes: (downloaded: Long, total: Long) -> Unit
    ) {
        var currentUrl = urlString
        var redirects = 0
        var connection: HttpURLConnection? = null

        try {
            while (redirects < 6) {
                currentCoroutineContext().ensureActive()
                val conn = (URL(currentUrl).openConnection() as HttpURLConnection).apply {
                    instanceFollowRedirects = false
                    connectTimeout = 20_000
                    readTimeout = 30_000
                    requestMethod = "GET"
                    setRequestProperty("User-Agent", "WaveAndroidLocalDownloader/1.0")
                }
                val code = conn.responseCode
                if (code in 300..399) {
                    val location = conn.getHeaderField("Location")
                    conn.disconnect()
                    if (location.isNullOrBlank()) error("إعادة توجيه غير صالحة ($code)")
                    currentUrl = if (location.startsWith("http")) location else URL(URL(currentUrl), location).toString()
                    redirects++
                } else if (code in 200..299) {
                    connection = conn
                    break
                } else {
                    conn.disconnect()
                    error("تعذر التنزيل من المصدر المفتوح (HTTP $code)")
                }
            }

            val activeConn = connection ?: error("تعذر الاتصال بمصدر النموذج المفتوح")
            val totalBytes = activeConn.contentLengthLong
            var downloaded = 0L
            var lastEmit = 0L

            activeConn.inputStream.use { input ->
                target.outputStream().use { output ->
                    val buffer = ByteArray(32 * 1024)
                    while (true) {
                        currentCoroutineContext().ensureActive()
                        val read = input.read(buffer)
                        if (read == -1) break
                        output.write(buffer, 0, read)
                        downloaded += read
                        val now = System.currentTimeMillis()
                        if (now - lastEmit >= 250L) {
                            lastEmit = now
                            onBytes(downloaded, totalBytes)
                        }
                    }
                }
            }
            onBytes(downloaded, totalBytes)
            if (downloaded <= 0L) {
                target.delete()
                error("الملف الذي تم تنزيله فارغ")
            }
            if (totalBytes > 0L && downloaded != totalBytes) {
                target.delete()
                error("التنزيل غير مكتمل ($downloaded / $totalBytes بايت)")
            }
        } finally {
            connection?.disconnect()
        }
    }

    private fun atomicReplace(tmpFile: File, finalFile: File) {
        if (!tmpFile.renameTo(finalFile)) {
            if (finalFile.exists()) {
                finalFile.delete()
            }
            check(tmpFile.renameTo(finalFile)) { "تعذر حفظ ملف النموذج محليًا" }
        }
    }

    private fun extractVocabFromTokenizerJson(tokenizerFile: File, vocabOut: File) {
        val raw = tokenizerFile.readText(Charsets.UTF_8)
        val root = JSONObject(raw)
        val model = root.optJSONObject("model") ?: error("ملف tokenizer.json لا يحتوي على كائن model")
        val vocabObj = model.optJSONObject("vocab")
        val vocabArr = model.optJSONArray("vocab")

        val tokensById = sortedMapOf<Int, String>()
        if (vocabArr != null) {
            for (i in 0 until vocabArr.length()) {
                val entry = vocabArr.optJSONArray(i)
                val token = entry?.optString(0).orEmpty()
                tokensById[i] = token
            }
        } else if (vocabObj != null) {
            val keys = vocabObj.keys()
            while (keys.hasNext()) {
                val k = keys.next()
                tokensById[vocabObj.optInt(k, 0)] = k
            }
        }

        val addedTokens = root.optJSONArray("added_tokens")
        if (addedTokens != null) {
            for (i in 0 until addedTokens.length()) {
                val item = addedTokens.optJSONObject(i) ?: continue
                val id = item.optInt("id", -1)
                val content = item.optString("content", "")
                if (id >= 0 && content.isNotEmpty()) {
                    tokensById[id] = content
                }
            }
        }

        if (tokensById.isEmpty()) {
            error("تعذر استخراج مفردات Tokenizer من ملف tokenizer.json")
        }

        val maxId = tokensById.lastKey()
        vocabOut.bufferedWriter(Charsets.UTF_8).use { writer ->
            for (id in 0..maxId) {
                writer.write(tokensById[id].orEmpty())
                writer.newLine()
            }
        }
    }

    /**
     * Imports a user-selected offline model file via Android Storage Access Framework (zero broad storage permissions).
     */
    suspend fun importModelFile(sourceUri: Uri, targetFileName: String): Result<File> =
        withContext(Dispatchers.IO) {
            runCatching {
                val allowedTargets = setOf(
                    LITE_MODEL_FILE,
                    LITE_VOCAB_FILE,
                    E5_MODEL_FILE,
                    E5_VOCAB_FILE,
                    PADDLE_OCR_DET_FILE,
                    PADDLE_OCR_REC_FILE,
                    PADDLE_OCR_DICT_FILE
                )
                require(targetFileName in allowedTargets) { "اسم ملف نموذج غير مدعوم" }

                val dir = getModelsDirectory()
                val target = File(dir, targetFileName)
                val inputStream = context.contentResolver.openInputStream(sourceUri)
                    ?: error("تعذر قراءة الملف المحدد")

                inputStream.use { input ->
                    target.outputStream().use { output ->
                        input.copyTo(output, bufferSize = 32 * 1024)
                    }
                }
                if (target.length() <= 0L) {
                    target.delete()
                    error("الملف المحدد فارغ")
                }
                target
            }
        }

    suspend fun clearImportedModels() = withContext(Dispatchers.IO) {
        val dir = getModelsDirectory()
        dir.listFiles()?.forEach { file ->
            if (file.name != LITE_MODEL_FILE && file.name != LITE_VOCAB_FILE) {
                file.delete()
            }
        }
    }

    private fun existingNonEmpty(file: File): File? =
        if (file.exists() && file.isFile && file.length() > 0L) file else null

    private fun copyBundledAssetIfExists(assetPath: String, destination: File) {
        if (destination.exists() && destination.length() > 0L) return
        try {
            context.assets.open(assetPath).use { input ->
                destination.outputStream().use { output ->
                    input.copyTo(output)
                }
            }
        } catch (_: Exception) {
        }
    }

    private fun formatMb(bytes: Long): String {
        val mb = bytes.toDouble() / (1024.0 * 1024.0)
        return String.format("%.1f م.ب", mb)
    }
}
