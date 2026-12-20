package com.example.ui

import android.app.ActivityManager
import android.app.Application
import android.content.Context
import android.net.Uri
import android.provider.Settings
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.example.assistant.AssistantSessionBus
import com.example.data.DemoArabicFeedSource
import com.example.data.FeedSource
import com.example.data.WavePreferencesRepository
import android.system.Os
import android.system.OsConstants
import com.example.domain.model.AnalysisMode
import com.example.domain.model.CustomInterestCategory
import com.example.domain.model.E5InputPrefix
import com.example.domain.model.EngineRuntimeTelemetry
import com.example.domain.model.ExtractedComment
import com.example.domain.model.ExtractedFacebookItem
import com.example.domain.model.FacebookItemKind
import com.example.domain.model.FeedPost
import com.example.domain.model.FeedSourceType
import com.example.domain.model.FilterAction
import com.example.domain.model.FilteringConfig
import com.example.domain.model.FilteringPreset
import com.example.domain.model.FloatingAssistantState
import com.example.domain.model.LocalAiLabResult
import com.example.domain.model.LocalEngineStatus
import com.example.domain.model.OperatingMode
import com.example.domain.model.PostFilterDecision
import com.example.domain.model.ReaderContentChannel
import com.example.domain.model.SavedReaderBookmark
import com.example.domain.model.TextPairSimilarityResult
import com.example.domain.model.ThemePreference
import com.example.domain.model.TopicWave
import com.example.domain.model.WaveTopicCatalog
import com.example.engine.ArabicTextNormalizer
import com.example.engine.LocalModelRegistry
import com.example.engine.LocalPostOcrProcessor
import com.example.engine.OnnxMultilingualE5Embedder
import com.example.engine.OnnxPaddleOcrEngine
import com.example.engine.StrictProductionEmbedder
import com.example.engine.WaveFilteringEngine
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import kotlin.math.ceil
import kotlin.math.sqrt

/**
 * Pure-Kotlin helper computing the 30-minute Pause button lock state.
 */
object PauseLockPolicy {
    const val LOCK_DURATION_MS = WavePreferencesRepository.PAUSE_LOCK_DURATION_MS

    fun remainingLockMs(startedAtMs: Long, nowMs: Long = System.currentTimeMillis()): Long {
        if (startedAtMs <= 0L) return LOCK_DURATION_MS
        val elapsed = (nowMs - startedAtMs).coerceAtLeast(0L)
        return (LOCK_DURATION_MS - elapsed).coerceAtLeast(0L)
    }

    fun isPauseUnlocked(startedAtMs: Long, nowMs: Long = System.currentTimeMillis()): Boolean =
        remainingLockMs(startedAtMs, nowMs) == 0L

    fun formatRemainingArabic(remainingMs: Long): String {
        if (remainingMs <= 0L) return "متاح الآن"
        val minutes = ceil(remainingMs / 60_000.0).toInt().coerceAtLeast(1)
        return "بعد $minutes د"
    }
}

/**
 * UI display element inside Local Demo / Testing feed.
 */
sealed class FilteredFeedDisplayItem {
    abstract val key: String

    data class VisiblePost(
        override val key: String,
        val post: FeedPost,
        val decision: PostFilterDecision
    ) : FilteredFeedDisplayItem()

    data class CollapsedGroup(
        override val key: String,
        val topicId: String,
        val topicTitle: String,
        val posts: List<Pair<FeedPost, PostFilterDecision>>,
        val isExpanded: Boolean
    ) : FilteredFeedDisplayItem()
}

data class WaveUiState(
    val config: FilteringConfig = FilteringConfig(),
    val engineStatus: LocalEngineStatus = LocalEngineStatus(isPreparing = true),
    val waves: List<TopicWave> = emptyList(),
    val analyzedPostsCount: Int = 0,
    val collapsedPostsCount: Int = 0,
    val activeWavesCount: Int = 0,
    val repetitionIntensity: Float = 0.15f,
    val feedDisplayItems: List<FilteredFeedDisplayItem> = emptyList(),
    val hasMoreDemoPosts: Boolean = true,
    val extractedReaderItems: List<ExtractedFacebookItem> = emptyList(),
    val selectedReaderChannel: ReaderContentChannel = ReaderContentChannel.ALL,
    val savedBookmarks: List<SavedReaderBookmark> = emptyList(),
    val dismissedDigestTopicIds: Set<String> = emptySet(),
    val revealedTopicIds: Set<String> = emptySet(),
    val revealedPostIds: Set<String> = emptySet(),
    val assistantState: FloatingAssistantState = FloatingAssistantState(),
    val modelImportMessage: String? = null,
    val lastPostErrorNotice: String? = null,
    val customCategories: List<CustomInterestCategory> = emptyList(),
    val pauseLockRemainingMs: Long = PauseLockPolicy.LOCK_DURATION_MS,
    val isPauseUnlocked: Boolean = false,
    val readerFeedbackBanner: String? = null,
    val engineTelemetry: EngineRuntimeTelemetry = EngineRuntimeTelemetry(),
    val labAnalysisResult: LocalAiLabResult? = null,
    val labPairSimilarityResult: TextPairSimilarityResult? = null,
    val isLabRunning: Boolean = false,
    val diagnosticTestSummary: String? = null
)

class WaveViewModel(application: Application) : AndroidViewModel(application) {

    companion object {
        private const val MAX_EXTRACTED_READER_ITEMS = 80
    }

    private val appContext = application.applicationContext
    private val preferencesRepo = WavePreferencesRepository(appContext)
    private val modelRegistry = LocalModelRegistry(appContext)
    private val feedSource: FeedSource = DemoArabicFeedSource()

    val filteringEngine = WaveFilteringEngine(
        embedder = StrictProductionEmbedder(
            onnxEmbedder = null,
            modelDirectoryPath = modelRegistry.getModelsDirectory().absolutePath
        )
    )

    val localPostOcrProcessor = LocalPostOcrProcessor(
        filteringEngine = filteringEngine,
        initialOcrEngine = null
    )

    private val _engineStatus = MutableStateFlow(
        LocalEngineStatus(
            isPreparing = true,
            modelDirectoryPath = modelRegistry.getModelsDirectory().absolutePath
        )
    )
    private val _engineTelemetry = MutableStateFlow(
        EngineRuntimeTelemetry(
            modelFilePath = modelRegistry.getModelsDirectory().absolutePath,
            systemPageSizeBytes = queryActualSystemPageSizeBytes()
        )
    )
    private val _labAnalysisResult = MutableStateFlow<LocalAiLabResult?>(null)
    private val _labPairSimilarityResult = MutableStateFlow<TextPairSimilarityResult?>(null)
    private val _isLabRunning = MutableStateFlow(false)
    private val _diagnosticTestSummary = MutableStateFlow<String?>(null)
    private val _expandedGroupKeys = MutableStateFlow<Set<String>>(emptySet())
    private val _feedItems = MutableStateFlow<List<FilteredFeedDisplayItem>>(emptyList())
    private val _hasMoreDemo = MutableStateFlow(true)
    private val _modelImportMessage = MutableStateFlow<String?>(null)
    private val _lastPostErrorNotice = MutableStateFlow<String?>(null)

    private val _extractedReaderItems = MutableStateFlow<List<ExtractedFacebookItem>>(emptyList())
    private val _selectedReaderChannel = MutableStateFlow(ReaderContentChannel.ALL)
    private val _dismissedDigestTopicIds = MutableStateFlow<Set<String>>(emptySet())
    private val _revealedTopicIds = MutableStateFlow<Set<String>>(emptySet())
    private val _revealedPostIds = MutableStateFlow<Set<String>>(emptySet())
    private val _readerFeedbackBanner = MutableStateFlow<String?>(null)

    private val _clockTickMs = MutableStateFlow(System.currentTimeMillis())

    private var modelDownloadJob: kotlinx.coroutines.Job? = null
    private val rebuildMutex = Mutex()
    @Volatile
    private var latestConfig = FilteringConfig()
    @Volatile
    private var latestCustomCategories: List<CustomInterestCategory> = emptyList()
    @Volatile
    private var latestPauseLockStartedAtMs: Long = 0L

    private val baseFlow = combine(
        preferencesRepo.configFlow,
        _engineStatus,
        localPostOcrProcessor.statsFlow,
        filteringEngine.wavesFlow,
        filteringEngine.statsFlow
    ) { config, engineStatus, ocrStats, waves, stats ->
        BaseSnapshot(
            config = config,
            engineStatus = engineStatus.copy(
                onnxPaddleOcrAvailable = engineStatus.onnxPaddleOcrAvailable || ocrStats.isPaddleOcrActive,
                ocrImagesScanned = ocrStats.ocrImagesScanned,
                ocrTextsExtracted = ocrStats.ocrTextsExtracted,
                lastOcrLatencyMs = ocrStats.lastOcrLatencyMs
            ),
            waves = waves,
            stats = stats
        )
    }

    private val readerFlow = combine(
        combine(
            _extractedReaderItems,
            _selectedReaderChannel,
            preferencesRepo.savedBookmarksFlow
        ) { items, channel, bookmarks -> Triple(items, channel, bookmarks) },
        _dismissedDigestTopicIds,
        _revealedTopicIds,
        _revealedPostIds
    ) { triple, dismissedDigests, revealedTopics, revealedPosts ->
        ReaderSnapshot(
            items = triple.first,
            channel = triple.second,
            bookmarks = triple.third,
            dismissedDigests = dismissedDigests,
            revealedTopics = revealedTopics,
            revealedPostIds = revealedPosts
        )
    }

    private val demoAndAuxFlow = combine(
        _feedItems,
        _hasMoreDemo,
        AssistantSessionBus.state,
        _modelImportMessage,
        _lastPostErrorNotice
    ) { feedItems, hasMore, assistant, importMsg, postErr ->
        AuxSnapshot(
            feedItems = feedItems,
            hasMore = hasMore,
            assistant = assistant,
            importMsg = importMsg,
            postErr = postErr
        )
    }

    private val lockAndCategoriesFlow = combine(
        preferencesRepo.customCategoriesFlow,
        preferencesRepo.pauseLockStartedAtMsFlow,
        _clockTickMs
    ) { customCats, lockStartMs, nowMs ->
        val remaining = PauseLockPolicy.remainingLockMs(lockStartMs, nowMs)
        LockAndCategoriesSnapshot(
            customCategories = customCats,
            pauseLockRemainingMs = remaining,
            isPauseUnlocked = remaining == 0L
        )
    }

    private val diagnosticsAndLabFlow = combine(
        _engineTelemetry,
        _labAnalysisResult,
        _labPairSimilarityResult,
        _isLabRunning,
        _diagnosticTestSummary
    ) { telemetry, labResult, pairResult, labBusy, diagSummary ->
        DiagnosticsAndLabSnapshot(
            telemetry = telemetry,
            labResult = labResult,
            pairResult = pairResult,
            labBusy = labBusy,
            diagSummary = diagSummary
        )
    }

    private val primaryCombinedFlow = combine(
        baseFlow,
        readerFlow,
        demoAndAuxFlow,
        lockAndCategoriesFlow,
        _readerFeedbackBanner
    ) { base, reader, aux, lockAndCats, feedback ->
        WaveUiState(
            config = base.config,
            engineStatus = base.engineStatus,
            waves = base.waves,
            analyzedPostsCount = base.stats.analyzedPosts,
            collapsedPostsCount = base.stats.collapsedPosts,
            activeWavesCount = base.stats.activeWavesCount,
            repetitionIntensity = base.stats.repetitionIntensity,
            feedDisplayItems = aux.feedItems,
            hasMoreDemoPosts = aux.hasMore,
            extractedReaderItems = reader.items,
            selectedReaderChannel = reader.channel,
            savedBookmarks = reader.bookmarks,
            dismissedDigestTopicIds = reader.dismissedDigests,
            revealedTopicIds = reader.revealedTopics,
            revealedPostIds = reader.revealedPostIds,
            assistantState = aux.assistant,
            modelImportMessage = aux.importMsg,
            lastPostErrorNotice = aux.postErr ?: base.stats.lastError,
            customCategories = lockAndCats.customCategories,
            pauseLockRemainingMs = lockAndCats.pauseLockRemainingMs,
            isPauseUnlocked = lockAndCats.isPauseUnlocked,
            readerFeedbackBanner = feedback
        )
    }

    val uiState: StateFlow<WaveUiState> = combine(
        primaryCombinedFlow,
        diagnosticsAndLabFlow
    ) { state, diag ->
        state.copy(
            engineTelemetry = diag.telemetry,
            labAnalysisResult = diag.labResult,
            labPairSimilarityResult = diag.pairResult,
            isLabRunning = diag.labBusy,
            diagnosticTestSummary = diag.diagSummary
        )
    }.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5_000),
        initialValue = WaveUiState()
    )

    private data class BaseSnapshot(
        val config: FilteringConfig,
        val engineStatus: LocalEngineStatus,
        val waves: List<TopicWave>,
        val stats: WaveFilteringEngine.EngineSessionStats
    )

    private data class ReaderSnapshot(
        val items: List<ExtractedFacebookItem>,
        val channel: ReaderContentChannel,
        val bookmarks: List<SavedReaderBookmark>,
        val dismissedDigests: Set<String>,
        val revealedTopics: Set<String>,
        val revealedPostIds: Set<String>
    )

    private data class AuxSnapshot(
        val feedItems: List<FilteredFeedDisplayItem>,
        val hasMore: Boolean,
        val assistant: FloatingAssistantState,
        val importMsg: String?,
        val postErr: String?
    )

    private data class LockAndCategoriesSnapshot(
        val customCategories: List<CustomInterestCategory>,
        val pauseLockRemainingMs: Long,
        val isPauseUnlocked: Boolean
    )

    private data class DiagnosticsAndLabSnapshot(
        val telemetry: EngineRuntimeTelemetry,
        val labResult: LocalAiLabResult?,
        val pairResult: TextPairSimilarityResult?,
        val labBusy: Boolean,
        val diagSummary: String?
    )

    init {
        AssistantSessionBus.sharedEngine = filteringEngine
        refreshOverlayPermissionStatus()

        viewModelScope.launch {
            preferencesRepo.configFlow.collect { cfg ->
                val previous = latestConfig
                latestConfig = cfg
                filteringEngine.applyExcludedTopicIdsAsync(cfg.excludedTopicIds, cfg)
                val feedRulesChanged =
                    previous.blockedTopicIds != cfg.blockedTopicIds ||
                        previous.blockedKeywords != cfg.blockedKeywords ||
                        previous.preferredTopicIds != cfg.preferredTopicIds ||
                        previous.preferredKeywords != cfg.preferredKeywords ||
                        previous.focusOnlyOnInterests != cfg.focusOnlyOnInterests ||
                        previous.topicAffinityScores != cfg.topicAffinityScores ||
                        previous.filteringEnabled != cfg.filteringEnabled
                if (feedRulesChanged && _extractedReaderItems.value.isNotEmpty()) {
                    reEvaluateExtractedReaderItems(cfg)
                }
                if (feedSource.postsFlow.value.isNotEmpty()) {
                    rebuildDemoFeedDisplay()
                }
            }
        }

        viewModelScope.launch {
            preferencesRepo.customCategoriesFlow.collect { cats ->
                latestCustomCategories = cats
            }
        }

        viewModelScope.launch {
            latestPauseLockStartedAtMs = preferencesRepo.ensurePauseLockStarted()
            preferencesRepo.pauseLockStartedAtMsFlow.collect { startedAt ->
                latestPauseLockStartedAtMs = startedAt
            }
        }

        // Lightweight periodic ticker updating the 30-minute pause unlock countdown
        viewModelScope.launch {
            while (isActive) {
                _clockTickMs.value = System.currentTimeMillis()
                delay(15_000L)
            }
        }

        initializeLocalEngine()
    }

    fun retryInitializeLocalEngine() {
        initializeLocalEngine()
    }

    private fun queryActualSystemPageSizeBytes(): Long = runCatching {
        Os.sysconf(OsConstants._SC_PAGESIZE)
    }.getOrDefault(0L)

    private fun refreshLiveTelemetry() {
        val live = filteringEngine.runtimeTelemetry()
        _engineTelemetry.value = live.copy(
            systemPageSizeBytes = queryActualSystemPageSizeBytes()
        )
    }

    private fun initializeLocalEngine() {
        viewModelScope.launch(Dispatchers.Default) {
            _engineStatus.update { it.copy(isPreparing = true) }

            val am = appContext.getSystemService(Context.ACTIVITY_SERVICE) as? ActivityManager
            val constrained = am?.isLowRamDevice == true

            val inventory = modelRegistry.inspectInventory()

            // STRICT PRODUCTION POLICY:
            // Load ONLY the full Multilingual E5 Small INT8 ONNX model + SentencePiece vocab.
            // NEVER fall back silently to wave_lite_embedder.onnx or heuristic hash embedders.
            val fullE5Embedder = if (inventory.hasE5Model && inventory.e5ModelFile != null) {
                OnnxMultilingualE5Embedder(
                    modelFile = inventory.e5ModelFile,
                    vocabFile = inventory.e5VocabFile,
                    isLiteBundledModel = false
                )
            } else {
                null
            }

            val missingReason = when {
                !inventory.hasE5Model ->
                    "ملف نموذج Multilingual E5 Small INT8 (${LocalModelRegistry.E5_MODEL_FILE}) غير مثبّت محليًا. التحليل الدلالي متوقف فقط؛ يمكنك مواصلة قراءة فيسبوك وتصفح إحصائياتك السابقة."
                inventory.e5VocabFile == null || !inventory.e5VocabFile.exists() ->
                    "ملف قاموس المفردات (${LocalModelRegistry.E5_VOCAB_FILE}) مفقود. يلزم تثبيته مع النموذج لتفعيل الاستدلال الحقيقي."
                else ->
                    fullE5Embedder?.lastFailureReason ?: "تعذر تحميل نموذج Multilingual E5 Small INT8"
            }

            val productionEmbedder = StrictProductionEmbedder(
                onnxEmbedder = fullE5Embedder,
                missingModelReason = missingReason,
                modelDirectoryPath = inventory.modelsDir.absolutePath
            )
            filteringEngine.swapEmbedder(productionEmbedder)

            val paddleOcrEngine = if (inventory.hasPaddleOcr) {
                OnnxPaddleOcrEngine(
                    recModelFile = inventory.paddleOcrRecFile,
                    dictFile = inventory.paddleOcrDictFile
                )
            } else {
                null
            }
            localPostOcrProcessor.swapOcrEngine(paddleOcrEngine)

            val fullE5Loaded = productionEmbedder.isOnnxModelLoaded
            val ocrReady = paddleOcrEngine?.isModelAvailable == true
            val telemetry = productionEmbedder.runtimeTelemetry().copy(
                systemPageSizeBytes = queryActualSystemPageSizeBytes()
            )
            _engineTelemetry.value = telemetry

            _engineStatus.update { prev ->
                prev.copy(
                    isPreparing = false,
                    onnxLiteBundledAvailable = false,
                    onnxE5Available = fullE5Loaded,
                    onnxPaddleOcrAvailable = ocrReady,
                    onnxRuntimeReady = fullE5Loaded,
                    activeAnalyzerLabel = if (fullE5Loaded) {
                        "Multilingual E5 Small INT8 (ONNX Runtime المحلي)"
                    } else {
                        "التحليل الدلالي متوقف (بانتظار Multilingual E5 Small INT8)"
                    },
                    modelDirectoryPath = inventory.modelsDir.absolutePath,
                    lastAnalysisError = if (fullE5Loaded) null else telemetry.lastFailureReason,
                    performanceConstrained = constrained
                )
            }

            feedSource.loadInitialBatch()
            rebuildDemoFeedDisplay()
        }
    }

    fun runPaddleOcrSelfTest() {
        viewModelScope.launch(Dispatchers.Default) {
            _engineStatus.update { it.copy(ocrSelfTestMessage = "جاري اختبار محرك PaddleOCR محليًا...") }
            val result = localPostOcrProcessor.runSelfTest()
            val message = if (result.status == com.example.engine.OcrStatus.SUCCESS) {
                "${result.message} (زمن الاستنتاج: ${result.inferenceTimeMs} مللي ثانية)"
            } else {
                result.message
            }
            _engineStatus.update { it.copy(ocrSelfTestMessage = message) }
        }
    }

    /**
     * Runs the exact production local embedder pipeline inside "مختبر الذكاء الاصطناعي المحلي — Local AI Lab".
     * Never writes personal user test inputs to disk or logs.
     */
    fun runLocalAiLabAnalysis(rawText: String, sourceName: String? = null) {
        val trimmed = rawText.trim()
        if (trimmed.isBlank()) return
        viewModelScope.launch(Dispatchers.Default) {
            _isLabRunning.value = true
            try {
                _labAnalysisResult.value = analyzeTextLocally(trimmed, sourceName)
                refreshLiveTelemetry()
            } finally {
                _isLabRunning.value = false
            }
        }
    }

    fun compareTwoTextsInLab(textA: String, textB: String) {
        val a = textA.trim()
        val b = textB.trim()
        if (a.isBlank() || b.isBlank()) return
        viewModelScope.launch(Dispatchers.Default) {
            _isLabRunning.value = true
            try {
                val embedder = filteringEngine.currentEmbedder()
                val normA = ArabicTextNormalizer.normalizeWithFranco(a)
                val normB = ArabicTextNormalizer.normalizeWithFranco(b)
                val startNs = System.nanoTime()
                val vecA = embedder.analyze(normA.ifBlank { a }, E5InputPrefix.PASSAGE)
                val vecB = embedder.analyze(normB.ifBlank { b }, E5InputPrefix.PASSAGE)
                val elapsedMs = ((System.nanoTime() - startNs) / 1_000_000L).coerceAtLeast(0L)

                val result = if (vecA.analysisMode == AnalysisMode.UNAVAILABLE ||
                    vecB.analysisMode == AnalysisMode.UNAVAILABLE ||
                    vecA.embedding.isEmpty() ||
                    vecB.embedding.isEmpty()
                ) {
                    TextPairSimilarityResult(
                        textA = a,
                        textB = b,
                        cosineSimilarity = null,
                        latencyMs = elapsedMs,
                        analysisMode = AnalysisMode.UNAVAILABLE,
                        interpretationArabic = "تعذر حساب التشابه الدلالي — النموذج غير محمّل",
                        errorReason = vecA.failureReason ?: vecB.failureReason
                            ?: "التحليل الدلالي متوقف لعدم توفر نموذج Multilingual E5 Small INT8"
                    )
                } else {
                    val sim = cosineSimilarity(vecA.embedding, vecB.embedding)
                    val interpretation = when {
                        sim >= 0.85f -> "تشابه دلالي مرتفع جدًا (نفس المعنى أو إعادة صياغة قريبة)"
                        sim >= 0.72f -> "تشابه دلالي واضح (نفس الموضوع العام)"
                        sim >= 0.55f -> "ارتباط دلالي متوسط (تقاطع جزئي في السياق)"
                        else -> "موضوعان مختلفان دلاليًا"
                    }
                    TextPairSimilarityResult(
                        textA = a,
                        textB = b,
                        cosineSimilarity = sim,
                        latencyMs = elapsedMs,
                        analysisMode = if (vecA.isFromOnnxModel) AnalysisMode.AI else AnalysisMode.RULES_ONLY,
                        interpretationArabic = interpretation,
                        errorReason = null
                    )
                }
                _labPairSimilarityResult.value = result
                refreshLiveTelemetry()
            } finally {
                _isLabRunning.value = false
            }
        }
    }

    fun clearLocalAiLabResults() {
        _labAnalysisResult.value = null
        _labPairSimilarityResult.value = null
    }

    /**
     * Executes a real local inference probe for the Engine Diagnostics screen ("اختبار المحرك الآن").
     * Reports genuine ONNX inference success or exact failure reason without any simulation.
     */
    fun runLiveEngineDiagnosticTest() {
        viewModelScope.launch(Dispatchers.Default) {
            _isLabRunning.value = true
            _diagnosticTestSummary.value = "جاري تنفيذ اختبار استدلال محلي فعلي..."
            try {
                val probeText = "محتاج أشتري لابتوب مستعمل للبرمجة في الإسكندرية في حدود 15 ألف جنيه"
                val result = analyzeTextLocally(probeText, "اختبار تشخيصي محلي")
                refreshLiveTelemetry()
                _diagnosticTestSummary.value = if (result.analysisMode == AnalysisMode.UNAVAILABLE) {
                    "نتيجة الاختبار: التحليل الدلالي متوقف (${result.errorReason ?: "نموذج Multilingual E5 غير محمّل"}). القارئ يعمل بشكل طبيعي."
                } else {
                    val simText = result.primarySimilarityScore?.let { "%.3f".format(java.util.Locale.US, it) } ?: "—"
                    "نجح الاستدلال المحلي الفعلي (${result.analysisMode.codeLabel}) • التصنيف: ${result.primaryCategoryLabel} • التشابه: $simText • الأبعاد: ${result.embeddingDimensions} • الزمن: ${result.inferenceLatencyMs} م.ث"
                }
            } catch (t: Throwable) {
                refreshLiveTelemetry()
                _diagnosticTestSummary.value = "فشل الاختبار التشخيصي: ${t.javaClass.simpleName}: ${t.message ?: "خطأ غير متوقع"}"
            } finally {
                _isLabRunning.value = false
            }
        }
    }

    private fun analyzeTextLocally(rawPostText: String, sourceName: String?): LocalAiLabResult {
        val embedder = filteringEngine.currentEmbedder()
        val telemetry = embedder.runtimeTelemetry()
        val normalized = ArabicTextNormalizer.normalizeWithFranco(rawPostText)
        val combined = if (!sourceName.isNullOrBlank()) "$sourceName\n$normalized" else normalized
        val vectorInfo = embedder.analyze(combined.ifBlank { rawPostText }, E5InputPrefix.PASSAGE)
        val isUnavailable = vectorInfo.analysisMode == AnalysisMode.UNAVAILABLE || vectorInfo.embedding.isEmpty()

        val rankings = if (isUnavailable) {
            emptyList()
        } else {
            latestCustomCategories.mapNotNull { cat ->
                val catVec = embedder.analyze(cat.seedPhrases.ifBlank { cat.name }, E5InputPrefix.QUERY).embedding
                if (catVec.isEmpty()) null else cat.name to cosineSimilarity(vectorInfo.embedding, catVec)
            }.sortedByDescending { it.second }.take(5)
        }

        val topMatch = rankings.firstOrNull()
        val secondMatch = rankings.getOrNull(1)
        val attribution = listOf(
            "التضمين الدلالي" to when (vectorInfo.analysisMode) {
                AnalysisMode.AI, AnalysisMode.HYBRID -> "ONNX Multilingual E5 (محلي بالكامل)"
                AnalysisMode.RULES_ONLY -> "محرك قواعد اختباري (ليس ONNX)"
                AnalysisMode.UNAVAILABLE -> "متوقف — نموذج Multilingual E5 غير محمّل"
            },
            "تطبيع النص" to "تطبيع عربي/فرانكو محلي في الذاكرة"
        )

        return LocalAiLabResult(
            inputText = rawPostText,
            normalizedText = normalized,
            tokenCount = vectorInfo.tokenCount,
            inferenceLatencyMs = vectorInfo.inferenceLatencyMs,
            embeddingDimensions = vectorInfo.embedding.size,
            analysisMode = vectorInfo.analysisMode,
            modelName = telemetry.modelName,
            modelVersion = vectorInfo.modelVersion,
            primaryCategoryLabel = topMatch?.first ?: vectorInfo.suggestedArabicTitle,
            primarySimilarityScore = if (isUnavailable) null else topMatch?.second,
            secondaryCategoryLabel = if (isUnavailable) null else secondMatch?.first,
            secondarySimilarityScore = if (isUnavailable) null else secondMatch?.second,
            similarityRankings = rankings,
            discoveredTopics = if (isUnavailable) emptyList() else vectorInfo.tokens.distinct().take(4),
            intentLabel = "تصفية اهتمامات شخصية",
            sentimentLabel = "محايد",
            componentAttribution = attribution,
            rejectionReason = vectorInfo.failureReason,
            errorReason = if (isUnavailable) vectorInfo.failureReason else null
        )
    }

    private fun cosineSimilarity(a: FloatArray, b: FloatArray): Float {
        if (a.isEmpty() || b.isEmpty() || a.size != b.size) return 0f
        var dot = 0f
        var normA = 0f
        var normB = 0f
        for (i in a.indices) {
            dot += a[i] * b[i]
            normA += a[i] * a[i]
            normB += b[i] * b[i]
        }
        val denom = sqrt(normA) * sqrt(normB)
        return if (denom > 0f) (dot / denom).coerceIn(-1f, 1f) else 0f
    }

    /**
     * Processes a real visible Facebook post extracted from [WaveWebView] asynchronously on
     * [Dispatchers.Default] via PaddleOCR + dHash + [WaveFilteringEngine] + [MarketIntelligenceRepository].
     */
    fun processVisibleFacebookPost(itemJson: String, imageDataUrl: String?) {
        viewModelScope.launch(Dispatchers.Default) {
            val parsed = parseExtractedItemJson(itemJson) ?: return@launch
            // STRICT PER-POST RULE: pass ONLY post text (+ OCR), never parsed.author, into classifier.
            // Append sponsored markers only to classifier input so ADS_SALES catches ads without altering UI text.
            val classifierText = if (parsed.isSponsored) {
                "${parsed.text}\nممول sponsored"
            } else {
                parsed.text
            }
            val (decision, ocrText) = localPostOcrProcessor.processVisibleWebPost(
                postId = parsed.id,
                visibleText = classifierText,
                imageDataUrl = imageDataUrl,
                config = latestConfig,
                author = parsed.author
            )

            val enriched = parsed.copy(
                ocrText = ocrText,
                decision = decision
            )

            _extractedReaderItems.update { current ->
                val existing = current.firstOrNull { it.id == enriched.id }
                val mergedItem = if (existing != null) {
                    val keepLiked = existing.isLiked || enriched.isLiked
                    val keepLikesLabel = if (existing.isLiked && !enriched.isLiked && existing.likesLabel.isNotBlank()) {
                        existing.likesLabel
                    } else {
                        enriched.likesLabel.ifBlank { existing.likesLabel }
                    }
                    val mergedComments = mergeComments(existing.comments, enriched.comments)
                    val keepCommentsLabel = enriched.commentsLabel.ifBlank {
                        if (mergedComments.isNotEmpty()) mergedComments.size.toString() else existing.commentsLabel
                    }
                    enriched.copy(
                        isLiked = keepLiked,
                        likesLabel = keepLikesLabel,
                        commentsLabel = keepCommentsLabel,
                        comments = mergedComments
                    )
                } else {
                    enriched
                }
                val withoutExisting = current.filterNot { it.id == enriched.id }
                (listOf(mergedItem) + withoutExisting).take(MAX_EXTRACTED_READER_ITEMS)
            }

            val stats = filteringEngine.statsFlow.value
            preferencesRepo.saveCompactSummary(stats.analyzedPosts, stats.collapsedPosts)
            refreshLiveTelemetry()
        }
    }

    fun markReaderItemLiked(postId: String, liked: Boolean) {
        _extractedReaderItems.update { items ->
            items.map { item ->
                if (item.id == postId && item.isLiked != liked) {
                    val delta = if (liked) 1 else -1
                    item.copy(
                        isLiked = liked,
                        likesLabel = adjustCountLabel(item.likesLabel, delta)
                    )
                } else {
                    item
                }
            }
        }
    }

    fun addLocalCommentOrReply(
        postId: String,
        parentCommentId: String?,
        commentText: String
    ) {
        val cleaned = stripPuaAndArtifacts(commentText)
        if (cleaned.isBlank()) return
        val newEntry = ExtractedComment(
            id = "local_cmt_${System.currentTimeMillis()}_${(0..999).random()}",
            author = "أنت",
            text = cleaned,
            timestampLabel = "الآن"
        )
        _extractedReaderItems.update { items ->
            items.map { item ->
                if (item.id != postId) return@map item
                val updatedComments = if (parentCommentId.isNullOrBlank()) {
                    item.comments + newEntry
                } else {
                    var attached = false
                    val mapped = item.comments.map { comment ->
                        if (comment.id == parentCommentId) {
                            attached = true
                            comment.copy(replies = comment.replies + newEntry)
                        } else {
                            comment
                        }
                    }
                    if (attached) mapped else mapped + newEntry
                }
                item.copy(
                    comments = updatedComments,
                    commentsLabel = adjustCountLabel(item.commentsLabel, 1)
                )
            }
        }
    }

    fun setReaderFeedback(message: String?) {
        _readerFeedbackBanner.value = message
    }

    fun selectReaderChannel(channel: ReaderContentChannel) {
        _selectedReaderChannel.value = channel
    }

    fun toggleBookmark(item: ExtractedFacebookItem) {
        viewModelScope.launch {
            preferencesRepo.toggleBookmark(
                SavedReaderBookmark(
                    id = item.id,
                    author = item.author,
                    groupName = item.groupName,
                    text = item.text,
                    permalinkUrl = item.permalinkUrl,
                    imageUrl = item.imageUrl,
                    videoDuration = item.videoDuration,
                    kind = item.kind,
                    timestampLabel = item.timestampLabel
                )
            )
        }
    }

    fun removeBookmark(bookmark: SavedReaderBookmark) {
        viewModelScope.launch {
            preferencesRepo.toggleBookmark(bookmark)
        }
    }

    fun dismissDigestBanner(topicId: String) {
        _dismissedDigestTopicIds.update { it + topicId }
    }

    fun revealAllCollapsedForTopic(topicId: String) {
        _revealedTopicIds.update { it + topicId }
        allowTopicTemporarily(topicId)
    }

    fun revealFoldedPost(postId: String) {
        _revealedPostIds.update { it + postId }
    }

    fun clearExtractedReaderItems() {
        _extractedReaderItems.value = emptyList()
        _dismissedDigestTopicIds.value = emptySet()
        _revealedTopicIds.value = emptySet()
        _revealedPostIds.value = emptySet()
    }

    // --- Personal Feed Control & Local Interaction Learning ---

    fun completeInterestSetup(preferredTopicIds: Set<String>, blockedTopicIds: Set<String>) {
        val cleanBlocked = blockedTopicIds - preferredTopicIds
        viewModelScope.launch {
            preferencesRepo.updateConfig { cfg ->
                cfg.copy(
                    preferredTopicIds = preferredTopicIds,
                    blockedTopicIds = cleanBlocked,
                    hasCompletedInterestSetup = true
                )
            }
            _readerFeedbackBanner.value = "تم حفظ اهتماماتك ومواضيعك المحظورة محليًا"
        }
    }

    fun skipInterestSetup() {
        viewModelScope.launch {
            preferencesRepo.updateConfig { it.copy(hasCompletedInterestSetup = true) }
        }
    }

    fun togglePreferredTopic(topicId: String) {
        viewModelScope.launch {
            preferencesRepo.updateConfig { cfg ->
                val isAdding = topicId !in cfg.preferredTopicIds
                val updatedPreferred = if (isAdding) cfg.preferredTopicIds + topicId else cfg.preferredTopicIds - topicId
                val updatedBlocked = if (isAdding) cfg.blockedTopicIds - topicId else cfg.blockedTopicIds
                val updatedAffinity = if (isAdding) {
                    val prev = cfg.topicAffinityScores[topicId] ?: 0f
                    cfg.topicAffinityScores + (topicId to (prev + 0.25f).coerceIn(-1f, 2f))
                } else {
                    cfg.topicAffinityScores
                }
                cfg.copy(
                    preferredTopicIds = updatedPreferred,
                    blockedTopicIds = updatedBlocked,
                    topicAffinityScores = updatedAffinity
                )
            }
        }
    }

    fun toggleBlockedTopic(topicId: String) {
        viewModelScope.launch {
            preferencesRepo.updateConfig { cfg ->
                val isBlocking = topicId !in cfg.blockedTopicIds
                val updatedBlocked = if (isBlocking) cfg.blockedTopicIds + topicId else cfg.blockedTopicIds - topicId
                val updatedPreferred = if (isBlocking) cfg.preferredTopicIds - topicId else cfg.preferredTopicIds
                cfg.copy(
                    blockedTopicIds = updatedBlocked,
                    preferredTopicIds = updatedPreferred
                )
            }
        }
    }

    fun addBlockedKeyword(keyword: String) {
        val cleaned = keyword.trim()
        if (cleaned.length < 2) return
        viewModelScope.launch {
            preferencesRepo.updateConfig { cfg ->
                cfg.copy(
                    blockedKeywords = cfg.blockedKeywords + cleaned,
                    preferredKeywords = cfg.preferredKeywords - cleaned
                )
            }
        }
    }

    fun removeBlockedKeyword(keyword: String) {
        viewModelScope.launch {
            preferencesRepo.updateConfig { cfg ->
                cfg.copy(blockedKeywords = cfg.blockedKeywords - keyword)
            }
        }
    }

    fun addPreferredKeyword(keyword: String) {
        val cleaned = keyword.trim()
        if (cleaned.length < 2) return
        viewModelScope.launch {
            preferencesRepo.updateConfig { cfg ->
                cfg.copy(
                    preferredKeywords = cfg.preferredKeywords + cleaned,
                    blockedKeywords = cfg.blockedKeywords - cleaned
                )
            }
        }
    }

    fun removePreferredKeyword(keyword: String) {
        viewModelScope.launch {
            preferencesRepo.updateConfig { cfg ->
                cfg.copy(preferredKeywords = cfg.preferredKeywords - keyword)
            }
        }
    }

    fun toggleFocusOnlyOnInterests(enabled: Boolean) {
        viewModelScope.launch {
            preferencesRepo.updateConfig { cfg ->
                cfg.copy(focusOnlyOnInterests = enabled)
            }
            _readerFeedbackBanner.value = if (enabled) {
                "تم تفعيل وضع «اهتماماتي فقط»"
            } else {
                "تم إيقاف وضع «اهتماماتي فقط»"
            }
        }
    }

    fun onPreferTopicMore(topicId: String?, fallbackText: String = "") {
        viewModelScope.launch(Dispatchers.Default) {
            val resolvedId = resolveCatalogTopicId(topicId, fallbackText)
            if (resolvedId == null) {
                val fallbackKw = fallbackText.trim().split(' ').firstOrNull { it.length >= 4 }
                if (!fallbackKw.isNullOrBlank()) {
                    preferencesRepo.updateConfig { cfg ->
                        cfg.copy(preferredKeywords = cfg.preferredKeywords + fallbackKw)
                    }
                    _readerFeedbackBanner.value = "سنُظهر لك المزيد حول «$fallbackKw»"
                } else {
                    _readerFeedbackBanner.value = "تعذر تحديد موضوع هذا المنشور بعد"
                }
                return@launch
            }
            val label = WaveTopicCatalog.byId(resolvedId)?.arabicLabel ?: resolvedId
            preferencesRepo.updateConfig { cfg ->
                val current = cfg.topicAffinityScores[resolvedId] ?: 0f
                val updatedScore = (current + 0.35f).coerceIn(-1f, 2f)
                cfg.copy(
                    blockedTopicIds = cfg.blockedTopicIds - resolvedId,
                    topicAffinityScores = cfg.topicAffinityScores + (resolvedId to updatedScore)
                )
            }
            _readerFeedbackBanner.value = "سنُظهر لك المزيد من ($label)"
        }
    }

    fun onMuteTopicOnly(topicId: String?, fallbackText: String = "") {
        viewModelScope.launch(Dispatchers.Default) {
            val resolvedId = resolveCatalogTopicId(topicId, fallbackText)
            if (resolvedId == null) {
                _readerFeedbackBanner.value = "تعذر تحديد موضوع هذا المنشور تلقائيًا — يمكنك إضافة كلمة محظورة من الإعدادات"
                return@launch
            }
            val label = WaveTopicCatalog.byId(resolvedId)?.arabicLabel ?: resolvedId
            preferencesRepo.updateConfig { cfg ->
                val current = cfg.topicAffinityScores[resolvedId] ?: 0f
                val updatedScore = (current - 0.5f).coerceIn(-1f, 2f)
                cfg.copy(
                    blockedTopicIds = cfg.blockedTopicIds + resolvedId,
                    preferredTopicIds = cfg.preferredTopicIds - resolvedId,
                    topicAffinityScores = cfg.topicAffinityScores + (resolvedId to updatedScore)
                )
            }
            _readerFeedbackBanner.value = "تم منع موضوع ($label) فقط — باقي منشورات الكاتب ما زالت ظاهرة"
        }
    }

    fun onRecordPostEngagement(item: ExtractedFacebookItem, delta: Float = 0.15f) {
        val topicId = item.decision?.matchedCatalogTopicId ?: return
        if (topicId in latestConfig.blockedTopicIds) return
        viewModelScope.launch {
            preferencesRepo.updateConfig { cfg ->
                if (topicId in cfg.blockedTopicIds) return@updateConfig cfg
                val current = cfg.topicAffinityScores[topicId] ?: 0f
                val updated = (current + delta).coerceIn(-1f, 2f)
                cfg.copy(topicAffinityScores = cfg.topicAffinityScores + (topicId to updated))
            }
        }
    }

    /**
     * Passively learns positive topic affinity from real user Like/Comment taps inside WaveWebView.
     * Never modifies blocked topics and runs strictly on-device.
     */
    fun recordWebPassiveEngagement(topicId: String?, postText: String, delta: Float = 0.15f) {
        viewModelScope.launch(Dispatchers.Default) {
            val resolvedId = resolveCatalogTopicId(topicId, postText) ?: return@launch
            if (resolvedId in latestConfig.blockedTopicIds) return@launch
            preferencesRepo.updateConfig { cfg ->
                if (resolvedId in cfg.blockedTopicIds) return@updateConfig cfg
                val current = cfg.topicAffinityScores[resolvedId] ?: 0f
                val updated = (current + delta).coerceIn(-1f, 2f)
                cfg.copy(topicAffinityScores = cfg.topicAffinityScores + (resolvedId to updated))
            }
        }
    }

    fun resetLearnedAffinities() {
        viewModelScope.launch {
            preferencesRepo.updateConfig { cfg ->
                cfg.copy(topicAffinityScores = emptyMap())
            }
            _readerFeedbackBanner.value = "تمت إعادة ضبط درجات التعلم المحلي"
        }
    }

    private fun resolveCatalogTopicId(topicId: String?, fallbackText: String): String? {
        if (!topicId.isNullOrBlank() && WaveTopicCatalog.byId(topicId) != null) {
            return topicId
        }
        if (fallbackText.isBlank()) return null
        return filteringEngine.classifyCatalogTopic(fallbackText)?.topic?.id
    }

    private fun reEvaluateExtractedReaderItems(cfg: FilteringConfig) {
        viewModelScope.launch(Dispatchers.Default) {
            val currentItems = _extractedReaderItems.value
            if (currentItems.isEmpty()) return@launch
            val updated = currentItems.map { item ->
                val classifierText = if (item.isSponsored) {
                    "${item.text}\nممول sponsored"
                } else {
                    item.text
                }
                val post = FeedPost(
                    id = item.id,
                    author = item.author,
                    sourceLabel = "قارئ فيسبوك المبتكر",
                    timestampLabel = item.timestampLabel,
                    text = classifierText,
                    ocrText = item.ocrText,
                    sourceType = FeedSourceType.FILTERED_WEB_BROWSER,
                    isSimulatedDemo = false
                )
                val decision = filteringEngine.evaluateAsync(post, cfg)
                item.copy(decision = decision)
            }
            _extractedReaderItems.value = updated
        }
    }

    // --- Custom Local Interest Categories ---

    fun addCustomCategory(name: String, seedPhrases: String) {
        val trimmedName = name.trim()
        if (trimmedName.isBlank()) return
        viewModelScope.launch {
            val id = "custom_${trimmedName.hashCode().toUInt().toString(16)}"
            val newCat = CustomInterestCategory(
                id = id,
                name = trimmedName,
                seedPhrases = seedPhrases.trim().ifBlank { trimmedName }
            )
            preferencesRepo.addCustomCategory(newCat)
            latestCustomCategories = (latestCustomCategories.filterNot { it.id == id }) + newCat
        }
    }

    fun deleteCustomCategory(categoryId: String) {
        viewModelScope.launch {
            preferencesRepo.deleteCustomCategory(categoryId)
            latestCustomCategories = latestCustomCategories.filterNot { it.id == categoryId }
        }
    }

    private fun stripPuaAndArtifacts(raw: String): String {
        if (raw.isEmpty()) return ""
        return raw
            .replace(Regex("[\\uE000-\\uF8FF\\u200B-\\u200F\\u202A-\\u202E\\uFEFF]"), "")
            .replace("\r", "")
            .lines()
            .map { it.trim() }
            .filter { it.isNotEmpty() }
            .joinToString("\n")
            .trim()
    }

    private fun adjustCountLabel(current: String, delta: Int): String {
        val trimmed = current.trim()
        if (trimmed.isEmpty()) return if (delta > 0) delta.toString() else ""
        val plainInt = trimmed.toIntOrNull() ?: return trimmed
        val next = (plainInt + delta).coerceAtLeast(0)
        return if (next == 0) "" else next.toString()
    }

    private fun mergeComments(
        existing: List<ExtractedComment>,
        incoming: List<ExtractedComment>
    ): List<ExtractedComment> {
        if (existing.isEmpty()) return incoming
        if (incoming.isEmpty()) return existing
        val localTopLevel = existing.filter { it.id.startsWith("local_cmt_") }
        val existingById = existing.associateBy { it.id }
        val mergedIncoming = incoming.map { inc ->
            val old = existingById[inc.id]
            val localReplies = old?.replies?.filter { it.id.startsWith("local_cmt_") }.orEmpty()
            val incReplyIds = inc.replies.map { it.id }.toSet()
            val combinedReplies = inc.replies + localReplies.filterNot { it.id in incReplyIds }
            inc.copy(replies = combinedReplies)
        }
        val incomingIds = mergedIncoming.map { it.id }.toSet()
        return mergedIncoming + localTopLevel.filterNot { it.id in incomingIds }
    }

    private fun parseCommentsArray(array: JSONArray?): List<ExtractedComment> {
        if (array == null || array.length() == 0) return emptyList()
        val parsed = mutableListOf<ExtractedComment>()
        for (i in 0 until array.length()) {
            val obj = array.optJSONObject(i) ?: continue
            val id = obj.optString("id").trim().ifBlank { "cmt_$i" }
            val text = stripPuaAndArtifacts(obj.optString("text"))
            if (text.isBlank()) continue
            val author = stripPuaAndArtifacts(obj.optString("author")).ifBlank { "مستخدم" }
            val timestamp = stripPuaAndArtifacts(obj.optString("timestampLabel"))
            val replies = parseCommentsArray(obj.optJSONArray("replies"))
            parsed.add(
                ExtractedComment(
                    id = id,
                    author = author,
                    text = text,
                    timestampLabel = timestamp,
                    replies = replies
                )
            )
        }
        return parsed
    }

    private fun parseExtractedItemJson(rawJson: String): ExtractedFacebookItem? {
        return try {
            val obj = JSONObject(rawJson)
            val id = obj.optString("id").trim()
            val text = stripPuaAndArtifacts(obj.optString("text"))
            val videoDuration = obj.optString("videoDuration").trim().takeIf { it.isNotEmpty() }
            val imageUrl = obj.optString("imageUrl").trim().takeIf { it.startsWith("http") }
            val isReel = obj.optBoolean("isReel", false)
            val isSponsored = obj.optBoolean("isSponsored", false)
            val isLiked = obj.optBoolean("isLiked", false)
            val videoStreamUrl = obj.optString("videoStreamUrl").trim().takeIf { it.startsWith("http") }
            val kind = when (obj.optString("kind").uppercase()) {
                "VIDEO" -> FacebookItemKind.VIDEO
                "GROUP" -> FacebookItemKind.GROUP
                "PAGE" -> FacebookItemKind.PAGE
                else -> FacebookItemKind.POST
            }
            if (id.isEmpty()) return null
            // Videos/Reels sometimes have short captions; accept them when video metadata exists
            if (text.length < 10 && kind != FacebookItemKind.VIDEO) return null
            if (text.isBlank() && imageUrl == null && videoDuration == null) return null

            val groupName = stripPuaAndArtifacts(obj.optString("groupName")).takeIf { it.isNotEmpty() }
            val author = stripPuaAndArtifacts(obj.optString("author")).ifBlank { "منشور فيسبوك" }
            val timestampLabel = stripPuaAndArtifacts(obj.optString("timestampLabel")).ifBlank { "الآن" }
            val comments = parseCommentsArray(obj.optJSONArray("comments"))

            ExtractedFacebookItem(
                id = id,
                author = author,
                groupName = groupName,
                timestampLabel = timestampLabel,
                text = text.ifBlank { if (isReel) "مقطع ريلز من فيسبوك" else "فيديو من فيسبوك" },
                permalinkUrl = obj.optString("permalinkUrl").trim().ifBlank { "https://m.facebook.com/" },
                imageUrl = imageUrl,
                videoDuration = videoDuration,
                isReel = isReel,
                videoStreamUrl = videoStreamUrl,
                likesLabel = obj.optString("likesLabel").trim(),
                commentsLabel = obj.optString("commentsLabel").trim(),
                sharesLabel = obj.optString("sharesLabel").trim(),
                isLiked = isLiked,
                isSponsored = isSponsored,
                comments = comments,
                kind = kind
            )
        } catch (_: Throwable) {
            null
        }
    }

    fun downloadFullE5Model() {
        if (modelDownloadJob?.isActive == true) return
        modelDownloadJob = viewModelScope.launch {
            _engineStatus.update {
                it.copy(
                    isDownloadingFullE5 = true,
                    downloadProgressPercent = 1,
                    downloadProgressDetail = "بدء الاتصال بمصدر النموذج المفتوح (MIT)..."
                )
            }
            val result = modelRegistry.downloadFullE5Model { pct, detail ->
                _engineStatus.update {
                    it.copy(
                        isDownloadingFullE5 = true,
                        downloadProgressPercent = pct,
                        downloadProgressDetail = detail
                    )
                }
            }
            if (result.isSuccess) {
                _engineStatus.update {
                    it.copy(
                        isDownloadingFullE5 = false,
                        downloadProgressPercent = 100,
                        downloadProgressDetail = null
                    )
                }
                _modelImportMessage.value = "تم تنزيل وتثبيت Multilingual E5 Small INT8 محليًا بنجاح — يعمل الآن دون إنترنت."
                initializeLocalEngine()
            } else {
                val err = result.exceptionOrNull()
                val msg = if (err is kotlinx.coroutines.CancellationException) {
                    "تم إلغاء التنزيل — يظل التحليل الدلالي متوقفًا لحين تثبيت Multilingual E5، بينما يستمر القارئ والإحصائيات السابقة."
                } else {
                    "تعذر تنزيل النموذج الكامل (${err?.message ?: "تحقق من الاتصال"}) — التحليل الدلالي متوقف حاليًا دون أي نتائج وهمية."
                }
                _engineStatus.update {
                    it.copy(
                        isDownloadingFullE5 = false,
                        downloadProgressPercent = 0,
                        downloadProgressDetail = null
                    )
                }
                _modelImportMessage.value = msg
            }
        }
    }

    fun cancelModelDownload() {
        modelDownloadJob?.cancel()
        modelDownloadJob = null
    }

    fun allowTopicTemporarilyFromWeb(topicId: String) {
        if (topicId.isBlank()) return
        viewModelScope.launch(Dispatchers.Default) {
            filteringEngine.allowTopicTemporarilyAsync(topicId, durationMinutes = 30L, config = latestConfig)
        }
    }

    fun refreshOverlayPermissionStatus() {
        val granted = try {
            Settings.canDrawOverlays(appContext)
        } catch (_: Throwable) {
            false
        }
        AssistantSessionBus.updateOverlayPermission(granted)
    }

    fun completeOnboarding(mode: OperatingMode) {
        viewModelScope.launch {
            preferencesRepo.updateConfig {
                it.copy(
                    onboardingCompleted = true,
                    preferredMode = mode
                )
            }
        }
    }

    fun setPreferredMode(mode: OperatingMode) {
        viewModelScope.launch {
            preferencesRepo.updateConfig { it.copy(preferredMode = mode) }
        }
    }

    /**
     * Toggles filtering while respecting the calm 30-minute Pause lock when pausing.
     */
    fun toggleFilteringEnabled(enabled: Boolean) {
        viewModelScope.launch {
            val now = System.currentTimeMillis()
            if (!enabled) {
                val remaining = PauseLockPolicy.remainingLockMs(latestPauseLockStartedAtMs, now)
                if (remaining > 0L) {
                    _clockTickMs.value = now
                    _readerFeedbackBanner.value =
                        "زر إيقاف الفلترة يُفعّل تلقائيًا ${PauseLockPolicy.formatRemainingArabic(remaining)} للحفاظ على هدوء التصفح."
                    return@launch
                }
            } else {
                preferencesRepo.resetPauseLockStart(now)
                latestPauseLockStartedAtMs = now
                _clockTickMs.value = now
            }
            preferencesRepo.updateConfig { it.copy(filteringEnabled = enabled) }
        }
    }

    fun applyPreset(preset: FilteringPreset) {
        viewModelScope.launch {
            preferencesRepo.updateConfig { FilteringConfig.forPreset(preset, it) }
        }
    }

    fun updateTriggerCount(triggerCount: Int) {
        viewModelScope.launch {
            preferencesRepo.updateConfig {
                it.copy(triggerCountInWindow = triggerCount.coerceIn(2, 8))
            }
        }
    }

    fun updateReducedDuration(minutes: Int) {
        viewModelScope.launch {
            preferencesRepo.updateConfig {
                it.copy(reducedDurationMinutes = minutes.coerceIn(5, 30))
            }
        }
    }

    fun updateLimitedCooldown(minutes: Int) {
        viewModelScope.launch {
            preferencesRepo.updateConfig {
                it.copy(limitedCooldownMinutes = minutes)
            }
        }
    }

    fun updateSimilarityThreshold(threshold: Float) {
        viewModelScope.launch {
            preferencesRepo.updateConfig {
                it.copy(similarityThreshold = threshold.coerceIn(0.62f, 0.88f))
            }
        }
    }

    fun toggleFilterTextAndImages(enabled: Boolean) {
        viewModelScope.launch {
            preferencesRepo.updateConfig { it.copy(filterTextAndImages = enabled) }
        }
    }

    fun toggleFilterContentPatterns(enabled: Boolean) {
        viewModelScope.launch {
            preferencesRepo.updateConfig { it.copy(filterContentPatterns = enabled) }
        }
    }

    fun toggleFloatingHints(enabled: Boolean) {
        viewModelScope.launch {
            preferencesRepo.updateConfig { it.copy(floatingHintsEnabled = enabled) }
        }
    }

    fun toggleLowPowerMode(enabled: Boolean) {
        viewModelScope.launch {
            preferencesRepo.updateConfig { it.copy(lowPowerMode = enabled) }
        }
    }

    fun updateThemePreference(themePreference: ThemePreference) {
        viewModelScope.launch {
            preferencesRepo.updateConfig { it.copy(themePreference = themePreference) }
        }
    }

    fun loadMoreDemoPosts() {
        viewModelScope.launch(Dispatchers.Default) {
            val loaded = feedSource.loadMore()
            _hasMoreDemo.value = loaded
            rebuildDemoFeedDisplay()
        }
    }

    fun addCustomTestPost(author: String, text: String) {
        viewModelScope.launch(Dispatchers.Default) {
            feedSource.appendCustomPost(author, text)
            rebuildDemoFeedDisplay()
        }
    }

    fun resetDemoFeed() {
        viewModelScope.launch(Dispatchers.Default) {
            _expandedGroupKeys.value = emptySet()
            filteringEngine.clearAllHistoryAsync(latestConfig)
            feedSource.reset()
            _hasMoreDemo.value = true
            rebuildDemoFeedDisplay()
        }
    }

    fun toggleCollapsedGroupExpanded(groupKey: String) {
        _expandedGroupKeys.update { current ->
            if (groupKey in current) current - groupKey else current + groupKey
        }
        viewModelScope.launch(Dispatchers.Default) {
            rebuildDemoFeedDisplay()
        }
    }

    fun allowTopicTemporarily(topicId: String) {
        viewModelScope.launch(Dispatchers.Default) {
            filteringEngine.allowTopicTemporarilyAsync(topicId, durationMinutes = 30L, config = latestConfig)
            rebuildDemoFeedDisplay()
        }
    }

    fun setTopicExcluded(topicId: String, excluded: Boolean) {
        viewModelScope.launch {
            filteringEngine.setTopicExcludedAsync(topicId, excluded, latestConfig)
            preferencesRepo.updateConfig { cfg ->
                val updatedSet = if (excluded) cfg.excludedTopicIds + topicId else cfg.excludedTopicIds - topicId
                cfg.copy(excludedTopicIds = updatedSet)
            }
            rebuildDemoFeedDisplay()
        }
    }

    fun setTopicCustomCooldown(topicId: String, minutes: Int?) {
        viewModelScope.launch(Dispatchers.Default) {
            filteringEngine.setTopicCustomCooldownAsync(topicId, minutes, latestConfig)
            rebuildDemoFeedDisplay()
        }
    }

    fun resetTopicToDefault(topicId: String) {
        viewModelScope.launch {
            filteringEngine.resetTopicToDefaultAsync(topicId, latestConfig)
            preferencesRepo.updateConfig { cfg ->
                cfg.copy(excludedTopicIds = cfg.excludedTopicIds - topicId)
            }
            rebuildDemoFeedDisplay()
        }
    }

    fun evaluateWebBrowserPost(postId: String, textSnippet: String): PostFilterDecision {
        val candidate = FeedPost(
            id = postId,
            author = "منشور ويب",
            sourceLabel = "المتصفح المفلتر",
            timestampLabel = "الآن",
            text = textSnippet,
            sourceType = FeedSourceType.FILTERED_WEB_BROWSER,
            isSimulatedDemo = false
        )
        return filteringEngine.evaluate(candidate, latestConfig)
    }

    fun importLocalModelFile(uri: Uri, targetFileName: String) {
        viewModelScope.launch {
            _modelImportMessage.value = "جاري نسخ ملف النموذج محليًا..."
            val result = modelRegistry.importModelFile(uri, targetFileName)
            if (result.isSuccess) {
                _modelImportMessage.value = "تم تثبيت $targetFileName محليًا بنجاح — جاري تحديث المحرك"
                initializeLocalEngine()
            } else {
                _modelImportMessage.value = result.exceptionOrNull()?.message ?: "تعذر استيراد الملف"
            }
        }
    }

    fun clearImportMessage() {
        _modelImportMessage.value = null
    }

    fun clearWaveHistory() {
        viewModelScope.launch {
            filteringEngine.clearAllHistoryAsync(latestConfig)
            localPostOcrProcessor.clearCache()
            preferencesRepo.clearStatisticsAndWaveData()
            _expandedGroupKeys.value = emptySet()
            _feedItems.value = emptyList()
            _extractedReaderItems.value = emptyList()
            _dismissedDigestTopicIds.value = emptySet()
            _revealedTopicIds.value = emptySet()
            _lastPostErrorNotice.value = null
            _readerFeedbackBanner.value = "تم مسح جميع الإحصائيات وبيانات الموجات المحلية بنجاح."
        }
    }

    fun stopAllAnalysis() {
        viewModelScope.launch {
            preferencesRepo.updateConfig { it.copy(filteringEnabled = false) }
            AssistantSessionBus.markSessionEnded()
        }
    }

    fun previewFloatingAssistantAlert() {
        val topWave = filteringEngine.getSnapshotWaves().firstOrNull()
        AssistantSessionBus.showDetectedWaveAlert(
            topicId = topWave?.id ?: "ai_jobs_replacement",
            topicTitle = topWave?.title ?: "الذكاء الاصطناعي والوظائف",
            similarCount = topWave?.similarPostCount ?: 9,
            expand = true
        )
    }

    fun dismissFloatingAlert() {
        AssistantSessionBus.dismissAlert()
    }

    fun toggleFloatingAlertPreview() {
        AssistantSessionBus.toggleAlertExpanded()
    }

    fun pauseAssistantTemporarily(paused: Boolean) {
        AssistantSessionBus.setPausedTemporarily(paused)
    }

    fun clearPostErrorNotice() {
        _lastPostErrorNotice.value = null
    }

    private suspend fun rebuildDemoFeedDisplay() = rebuildMutex.withLock {
        withContext(Dispatchers.Default) {
            val posts = feedSource.postsFlow.value
            val config = latestConfig
            val expandedKeys = _expandedGroupKeys.value

            val evaluated = posts.map { post ->
                post to filteringEngine.evaluateAsync(post, config)
            }

            val stats = filteringEngine.statsFlow.value
            preferencesRepo.saveCompactSummary(stats.analyzedPosts, stats.collapsedPosts)

            val result = mutableListOf<FilteredFeedDisplayItem>()
            var i = 0
            while (i < evaluated.size) {
                val (post, decision) = evaluated[i]
                if (decision.action == FilterAction.COLLAPSE && decision.topicId != null) {
                    val topicId = decision.topicId
                    val topicTitle = decision.topicTitle ?: "موضوع متكرر"
                    val grouped = mutableListOf(post to decision)
                    var j = i + 1
                    while (j < evaluated.size) {
                        val nextPair = evaluated[j]
                        if (nextPair.second.action == FilterAction.COLLAPSE && nextPair.second.topicId == topicId) {
                            grouped.add(nextPair)
                            j++
                        } else {
                            break
                        }
                    }
                    val groupKey = "collapse_${topicId}_${post.id}"
                    result.add(
                        FilteredFeedDisplayItem.CollapsedGroup(
                            key = groupKey,
                            topicId = topicId,
                            topicTitle = topicTitle,
                            posts = grouped,
                            isExpanded = groupKey in expandedKeys
                        )
                    )
                    i = j
                } else {
                    result.add(
                        FilteredFeedDisplayItem.VisiblePost(
                            key = "post_${post.id}",
                            post = post,
                            decision = decision
                        )
                    )
                    i++
                }
            }
            _feedItems.value = result
        }
    }

    override fun onCleared() {
        super.onCleared()
        localPostOcrProcessor.close()
        filteringEngine.swapEmbedder(
            StrictProductionEmbedder(
                onnxEmbedder = null,
                modelDirectoryPath = modelRegistry.getModelsDirectory().absolutePath
            )
        )
    }
}
