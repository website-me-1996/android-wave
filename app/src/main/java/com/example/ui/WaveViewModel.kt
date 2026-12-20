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
import com.example.data.MarketIntelligenceRepository
import com.example.data.WavePreferencesRepository
import com.example.data.local.WaveMarketDatabase
import android.system.Os
import android.system.OsConstants
import com.example.domain.model.AnalysisMode
import com.example.domain.model.CustomInterestCategory
import com.example.domain.model.DiscoveredTopicCluster
import com.example.domain.model.EngineRuntimeTelemetry
import com.example.domain.model.ExtractedFacebookItem
import com.example.domain.model.FacebookItemKind
import com.example.domain.model.FeedPost
import com.example.domain.model.FeedSourceType
import com.example.domain.model.FilterAction
import com.example.domain.model.FilteringConfig
import com.example.domain.model.FilteringPreset
import com.example.domain.model.FloatingAssistantState
import com.example.domain.model.LocalAiLabResult
import com.example.domain.model.LocalDatabaseStats
import com.example.domain.model.LocalEngineStatus
import com.example.domain.model.MarketPulseFilter
import com.example.domain.model.MarketPulseSnapshot
import com.example.domain.model.OperatingMode
import com.example.domain.model.PostFilterDecision
import com.example.domain.model.ReaderContentChannel
import com.example.domain.model.SavedReaderBookmark
import com.example.domain.model.TextPairSimilarityResult
import com.example.domain.model.ThemePreference
import com.example.domain.model.TopicWave
import com.example.engine.LocalModelRegistry
import com.example.engine.LocalPostOcrProcessor
import com.example.engine.OnnxMultilingualE5Embedder
import com.example.engine.OnnxPaddleOcrEngine
import com.example.engine.StrictProductionEmbedder
import com.example.engine.WaveFilteringEngine
import com.example.engine.market.MarketIntelligenceEngine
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
import org.json.JSONObject
import kotlin.math.ceil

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
    val assistantState: FloatingAssistantState = FloatingAssistantState(),
    val modelImportMessage: String? = null,
    val lastPostErrorNotice: String? = null,
    val marketPulse: MarketPulseSnapshot = MarketPulseSnapshot(),
    val marketFilter: MarketPulseFilter = MarketPulseFilter(),
    val customCategories: List<CustomInterestCategory> = emptyList(),
    val pauseLockRemainingMs: Long = PauseLockPolicy.LOCK_DURATION_MS,
    val isPauseUnlocked: Boolean = false,
    val readerFeedbackBanner: String? = null,
    val localDatabaseStats: LocalDatabaseStats = LocalDatabaseStats(),
    val databaseActionMessage: String? = null,
    val isDatabaseOperationBusy: Boolean = false,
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

    private val marketEngine = MarketIntelligenceEngine(
        embedderProvider = { filteringEngine.currentEmbedder() }
    )
    private val marketDatabase = WaveMarketDatabase.getInstance(appContext)
    private val marketRepository = MarketIntelligenceRepository(
        dao = marketDatabase.marketIntelligenceDao(),
        engine = marketEngine,
        dbSizeBytesProvider = { computeRoomDatabaseSizeBytes() }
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
    private val _readerFeedbackBanner = MutableStateFlow<String?>(null)

    private val _marketFilter = MutableStateFlow(MarketPulseFilter())
    private val _clockTickMs = MutableStateFlow(System.currentTimeMillis())
    private val _databaseActionMessage = MutableStateFlow<String?>(null)
    private val _isDatabaseOperationBusy = MutableStateFlow(false)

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
        _extractedReaderItems,
        _selectedReaderChannel,
        preferencesRepo.savedBookmarksFlow,
        _dismissedDigestTopicIds,
        _revealedTopicIds
    ) { items, channel, bookmarks, dismissedDigests, revealedTopics ->
        ReaderSnapshot(
            items = items,
            channel = channel,
            bookmarks = bookmarks,
            dismissedDigests = dismissedDigests,
            revealedTopics = revealedTopics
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

    private val marketAndLockFlow = combine(
        marketRepository.observeMarketPulse(_marketFilter),
        _marketFilter,
        preferencesRepo.customCategoriesFlow,
        preferencesRepo.pauseLockStartedAtMsFlow,
        _clockTickMs
    ) { marketPulse, marketFilter, customCats, lockStartMs, nowMs ->
        val remaining = PauseLockPolicy.remainingLockMs(lockStartMs, nowMs)
        MarketAndLockSnapshot(
            marketPulse = marketPulse,
            marketFilter = marketFilter,
            customCategories = customCats,
            pauseLockRemainingMs = remaining,
            isPauseUnlocked = remaining == 0L
        )
    }

    private val dbAndFeedbackFlow = combine(
        marketRepository.observeDatabaseStats(),
        _databaseActionMessage,
        _isDatabaseOperationBusy,
        _readerFeedbackBanner
    ) { dbStats, dbMessage, dbBusy, feedback ->
        DbAndFeedbackSnapshot(
            dbStats = dbStats,
            dbMessage = dbMessage,
            dbBusy = dbBusy,
            feedback = feedback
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
        marketAndLockFlow,
        dbAndFeedbackFlow
    ) { base, reader, aux, marketAndLock, dbFeedback ->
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
            assistantState = aux.assistant,
            modelImportMessage = aux.importMsg,
            lastPostErrorNotice = aux.postErr ?: base.stats.lastError,
            marketPulse = marketAndLock.marketPulse,
            marketFilter = marketAndLock.marketFilter,
            customCategories = marketAndLock.customCategories,
            pauseLockRemainingMs = marketAndLock.pauseLockRemainingMs,
            isPauseUnlocked = marketAndLock.isPauseUnlocked,
            readerFeedbackBanner = dbFeedback.feedback,
            localDatabaseStats = dbFeedback.dbStats,
            databaseActionMessage = dbFeedback.dbMessage,
            isDatabaseOperationBusy = dbFeedback.dbBusy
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
        val revealedTopics: Set<String>
    )

    private data class AuxSnapshot(
        val feedItems: List<FilteredFeedDisplayItem>,
        val hasMore: Boolean,
        val assistant: FloatingAssistantState,
        val importMsg: String?,
        val postErr: String?
    )

    private data class MarketAndLockSnapshot(
        val marketPulse: MarketPulseSnapshot,
        val marketFilter: MarketPulseFilter,
        val customCategories: List<CustomInterestCategory>,
        val pauseLockRemainingMs: Long,
        val isPauseUnlocked: Boolean
    )

    private data class DbAndFeedbackSnapshot(
        val dbStats: LocalDatabaseStats,
        val dbMessage: String?,
        val dbBusy: Boolean,
        val feedback: String?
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
                latestConfig = cfg
                filteringEngine.applyExcludedTopicIdsAsync(cfg.excludedTopicIds, cfg)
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

        viewModelScope.launch(Dispatchers.IO) {
            marketRepository.hydrateEngineFromLocalDb()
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
            marketEngine.clearInMemoryState()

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
     * Runs the exact production local analysis pipeline inside "مختبر الذكاء الاصطناعي المحلي — Local AI Lab".
     * Never writes personal user test inputs to disk or logs.
     */
    fun runLocalAiLabAnalysis(rawText: String, sourceName: String? = null) {
        val trimmed = rawText.trim()
        if (trimmed.isBlank()) return
        viewModelScope.launch(Dispatchers.Default) {
            _isLabRunning.value = true
            try {
                val result = marketEngine.analyzeForLocalAiLab(
                    rawPostText = trimmed,
                    sourceName = sourceName?.trim()?.takeIf { it.isNotEmpty() },
                    customCategories = latestCustomCategories,
                    useCache = false
                )
                _labAnalysisResult.value = result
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
                val result = marketEngine.compareTwoTexts(a, b)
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
                val result = marketEngine.analyzeForLocalAiLab(
                    rawPostText = probeText,
                    sourceName = "اختبار تشخيصي محلي",
                    customCategories = latestCustomCategories,
                    useCache = false
                )
                refreshLiveTelemetry()
                _diagnosticTestSummary.value = if (result.analysisMode == AnalysisMode.UNAVAILABLE) {
                    "نتيجة الاختبار: التحليل الدلالي متوقف (${result.errorReason ?: "نموذج Multilingual E5 غير محمّل"}). القارئ وقاعدة Room تعملان بشكل طبيعي."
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

    /**
     * Processes a real visible Facebook post extracted from [WaveWebView] asynchronously on
     * [Dispatchers.Default] via PaddleOCR + dHash + [WaveFilteringEngine] + [MarketIntelligenceRepository].
     */
    fun processVisibleFacebookPost(itemJson: String, imageDataUrl: String?) {
        viewModelScope.launch(Dispatchers.Default) {
            val parsed = parseExtractedItemJson(itemJson) ?: return@launch
            val (decision, ocrText) = localPostOcrProcessor.processVisibleWebPost(
                postId = parsed.id,
                visibleText = buildString {
                    append(parsed.author)
                    if (!parsed.groupName.isNullOrBlank()) {
                        append(' ')
                        append(parsed.groupName)
                    }
                    append('\n')
                    append(parsed.text)
                },
                imageDataUrl = imageDataUrl,
                config = latestConfig
            )

            // Run local 8-module Market Intelligence analysis & store anonymized metrics in Room
            val marketAnalysis = marketRepository.analyzeAndRecordPost(
                rawPostText = parsed.text,
                ocrText = ocrText,
                groupOrSourceName = parsed.groupName ?: parsed.author,
                wasFiltered = decision.action == FilterAction.COLLAPSE,
                customCategories = latestCustomCategories
            )

            val enriched = parsed.copy(
                ocrText = ocrText,
                decision = decision,
                marketIntentLabel = marketAnalysis?.intent?.arabicLabel,
                marketCategoryLabel = marketAnalysis?.categoryLabel
            )

            _extractedReaderItems.update { current ->
                val existingLiked = current.firstOrNull { it.id == enriched.id }?.isLiked ?: false
                val withoutExisting = current.filterNot { it.id == enriched.id }
                (listOf(enriched.copy(isLiked = existingLiked)) + withoutExisting).take(MAX_EXTRACTED_READER_ITEMS)
            }

            val stats = filteringEngine.statsFlow.value
            preferencesRepo.saveCompactSummary(stats.analyzedPosts, stats.collapsedPosts)
            refreshLiveTelemetry()
        }
    }

    fun markReaderItemLiked(postId: String, liked: Boolean) {
        _extractedReaderItems.update { items ->
            items.map { item ->
                if (item.id == postId) item.copy(isLiked = liked) else item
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

    fun clearExtractedReaderItems() {
        _extractedReaderItems.value = emptyList()
        _dismissedDigestTopicIds.value = emptySet()
        _revealedTopicIds.value = emptySet()
    }

    // --- Market Pulse Controls ---

    fun updateMarketFilter(transform: (MarketPulseFilter) -> MarketPulseFilter) {
        _marketFilter.update(transform)
    }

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
            val merged = (latestCustomCategories.filterNot { it.id == id }) + newCat
            latestCustomCategories = merged
            val updated = marketRepository.reclassifyHistoricalRecords(merged)
            if (updated > 0) {
                _databaseActionMessage.value = "تمت إضافة التصنيف وإعادة مطابقة $updated سجلًا تاريخيًا بالمتجهات الدلالية."
            }
        }
    }

    fun deleteCustomCategory(categoryId: String) {
        viewModelScope.launch {
            preferencesRepo.deleteCustomCategory(categoryId)
            val remaining = latestCustomCategories.filterNot { it.id == categoryId }
            latestCustomCategories = remaining
            marketRepository.reclassifyHistoricalRecords(remaining)
        }
    }

    fun promoteDiscoveredCluster(cluster: DiscoveredTopicCluster, finalTitle: String) {
        val cleanTitle = finalTitle.trim().ifBlank { cluster.suggestedTitle }
        viewModelScope.launch {
            marketRepository.promoteDiscoveredCluster(cluster.clusterId, cleanTitle)
            val newCat = CustomInterestCategory(
                id = "custom_${cluster.clusterId}",
                name = cleanTitle,
                seedPhrases = cluster.sampleKeywords.joinToString(" ").ifBlank { cleanTitle }
            )
            preferencesRepo.addCustomCategory(newCat)
            val merged = (latestCustomCategories.filterNot { it.id == newCat.id }) + newCat
            latestCustomCategories = merged
            marketRepository.reclassifyHistoricalRecords(merged)
        }
    }

    fun dismissDiscoveredCluster(cluster: DiscoveredTopicCluster) {
        viewModelScope.launch {
            marketRepository.dismissDiscoveredCluster(cluster.clusterId, cluster.suggestedTitle)
        }
    }

    fun reclassifyLocalDatabase() {
        if (_isDatabaseOperationBusy.value) return
        viewModelScope.launch {
            _isDatabaseOperationBusy.value = true
            try {
                val summary = marketRepository.reclassifyHistoricalRecordsDetailed(latestCustomCategories)
                _databaseActionMessage.value = when {
                    !filteringEngine.isUsingOnnxModel() ->
                        "تعذرت إعادة التصنيف الدلالي لأن نموذج Multilingual E5 غير محمّل حاليًا (تم تخطي ${summary.skippedIncompatibleCount} سجلًا حفاظًا على توافق المتجهات)."
                    summary.updatedCount > 0 && summary.skippedIncompatibleCount > 0 ->
                        "تمت إعادة تصنيف ${summary.updatedCount} سجلًا متوافقًا، وتخطي ${summary.skippedIncompatibleCount} سجلًا لإصدار نموذج مختلف."
                    summary.updatedCount > 0 ->
                        "تمت إعادة تصنيف ${summary.updatedCount} سجلًا تاريخيًا باستخدام المتجهات الدلالية المحفوظة."
                    summary.skippedIncompatibleCount > 0 ->
                        "تم تخطي ${summary.skippedIncompatibleCount} سجلًا لأن إصدار النموذج أو أبعاد المتجه غير متوافقة مع النموذج النشط."
                    else ->
                        "جميع السجلات التاريخية متطابقة بالفعل مع التصنيفات الحالية."
                }
            } catch (t: Throwable) {
                _databaseActionMessage.value = "تعذر إعادة تصنيف السجل: ${t.message ?: "خطأ غير متوقع"}"
            } finally {
                _isDatabaseOperationBusy.value = false
            }
        }
    }

    fun pruneExpiredLocalDatabase() {
        if (_isDatabaseOperationBusy.value) return
        viewModelScope.launch {
            _isDatabaseOperationBusy.value = true
            try {
                val pruned = marketRepository.pruneExpiredRecords()
                _databaseActionMessage.value = if (pruned > 0) {
                    "تم تنظيف $pruned سجلًا أقدم من 180 يومًا بنجاح."
                } else {
                    "لا توجد سجلات أقدم من 180 يومًا — القاعدة منظّفة بالفعل."
                }
            } catch (t: Throwable) {
                _databaseActionMessage.value = "تعذر تنظيف القاعدة: ${t.message ?: "خطأ غير متوقع"}"
            } finally {
                _isDatabaseOperationBusy.value = false
            }
        }
    }

    fun exportMarketDatabaseJson(targetUri: Uri) {
        if (_isDatabaseOperationBusy.value) return
        viewModelScope.launch {
            _isDatabaseOperationBusy.value = true
            try {
                val report = marketRepository.buildJsonExportReport(_marketFilter.value)
                withContext(Dispatchers.IO) {
                    appContext.contentResolver.openOutputStream(targetUri)?.use { stream ->
                        stream.write(report.toByteArray(Charsets.UTF_8))
                        stream.flush()
                    } ?: error("تعذر فتح مسار الحفظ المختار")
                }
                _databaseActionMessage.value = "تم تصدير تقرير نبض السوق بصيغة JSON محليًا بنجاح."
            } catch (t: Throwable) {
                _databaseActionMessage.value = "تعذر تصدير ملف JSON: ${t.message ?: "تحقق من المسار"}"
            } finally {
                _isDatabaseOperationBusy.value = false
            }
        }
    }

    fun exportMarketDatabaseCsv(targetUri: Uri) {
        if (_isDatabaseOperationBusy.value) return
        viewModelScope.launch {
            _isDatabaseOperationBusy.value = true
            try {
                val csv = marketRepository.buildCsvExportReport(_marketFilter.value)
                withContext(Dispatchers.IO) {
                    appContext.contentResolver.openOutputStream(targetUri)?.use { stream ->
                        stream.write(csv.toByteArray(Charsets.UTF_8))
                        stream.flush()
                    } ?: error("تعذر فتح مسار الحفظ المختار")
                }
                _databaseActionMessage.value = "تم تصدير جدول الفرص والاتجاهات بصيغة CSV محليًا بنجاح."
            } catch (t: Throwable) {
                _databaseActionMessage.value = "تعذر تصدير ملف CSV: ${t.message ?: "تحقق من المسار"}"
            } finally {
                _isDatabaseOperationBusy.value = false
            }
        }
    }

    fun clearDatabaseActionMessage() {
        _databaseActionMessage.value = null
    }

    private fun computeRoomDatabaseSizeBytes(): Long {
        val dbFile = appContext.getDatabasePath(WaveMarketDatabase.DB_NAME)
        val walFile = java.io.File("${dbFile.absolutePath}-wal")
        val shmFile = java.io.File("${dbFile.absolutePath}-shm")
        var total = 0L
        if (dbFile.exists()) total += dbFile.length()
        if (walFile.exists()) total += walFile.length()
        if (shmFile.exists()) total += shmFile.length()
        return total
    }

    /**
     * Explicit, clearly labeled local testing action allowing the user to verify the 8-module
     * Market Intelligence pipeline offline using realistic Arabic/Egyptian/Franco market samples.
     * Never triggered automatically on real browsing.
     */
    fun runExplicitMarketTestScenario() {
        viewModelScope.launch(Dispatchers.Default) {
            val now = System.currentTimeMillis()
            val dayMs = 86_400_000L
            val samples = listOf(
                Triple("يا جماعة حد يعرف مكان في إسكندرية بيبيع لابتوب مستعمل للبرمجة في حدود 15 ألف جنيه؟ كل الأسعار بقت مبالغ فيها.", "سوق كمبيوتر إسكندرية", 0),
                Triple("3ayez ashtery laptop mosta3mal lel barmaga fe alex fi 7dod 14 alf gneh, el as3ar ghalia gedan", "مبرمجين الإسكندرية", 1),
                Triple("محتاج أشتري لابتوب استيراد للبرمجة في الإسكندرية بميزانية 16 ألف جنيه ومش لاقي مكان مضمون", "جروب التقنية", 2),
                Triple("للبيع لابتوب مستعمل بحالة ممتازة للبرمجة في إسكندرية للتواصل واتساب", "سوق الكمبيوتر", 2),
                Triple("حد يعرف كورس برمجة للأطفال في البحيرة أو الإسكندرية؟ محتاج مكان كويس لابني في ابتدائي", "أولياء أمور البحيرة والإسكندرية", 0),
                Triple("محتاج كورس تعليم البرمجة للأطفال في دمنهور والإسكندرية بأسعار مناسبة لأن الأسعار بقت مبالغ فيها", "أولياء أمور البحيرة", 1),
                Triple("بندور على أكاديمية تعليم البرمجة للأطفال في الإسكندرية لأطفالي ومفيش أماكن كتير", "مدارس الإسكندرية", 3),
                Triple("عاوز بديل ChatGPT يشتغل من غير نت على الموبايل ويكون سريع", "مجتمع الذكاء الاصطناعي", 0),
                Triple("هل فيه نموذج ذكاء صناعي للموبايل يشتغل محليًا بدون API؟", "مطوري أندرويد العرب", 1),
                Triple("إزاي أشغل LLM محليًا على الهاتف بدون نت ومحتاج مترجم ذكي بدون API؟", "مطوري أندرويد العرب", 2),
                Triple("بدور على شغل من البيت فريلانس برمجة أو تصميم في القاهرة", "العمل الحر مصر", 3),
                Triple("الموبايل ده بطاريته سيئة جدًا وبيسخن بسرعة في الجيزة", "مراجعات الهواتف", 4),
                Triple("حد يعرف شركة طاقة شمسية وطاقة بديلة كويسة في الصعيد بسبب انقطاع الكهرباء؟", "أخبار الصعيد", 5)
            )
            samples.forEachIndexed { idx, (text, source, daysAgo) ->
                marketRepository.analyzeAndRecordPost(
                    rawPostText = text,
                    groupOrSourceName = source,
                    wasFiltered = idx % 3 == 0,
                    customCategories = latestCustomCategories,
                    nowMs = now - (daysAgo * dayMs) - (idx * 60_000L)
                )
            }
        }
    }

    private fun parseExtractedItemJson(rawJson: String): ExtractedFacebookItem? {
        return try {
            val obj = JSONObject(rawJson)
            val id = obj.optString("id").trim()
            val text = obj.optString("text").trim()
            val videoDuration = obj.optString("videoDuration").trim().takeIf { it.isNotEmpty() }
            val imageUrl = obj.optString("imageUrl").trim().takeIf { it.startsWith("http") }
            val isReel = obj.optBoolean("isReel", false)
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

            val groupName = obj.optString("groupName").trim().takeIf { it.isNotEmpty() }
            ExtractedFacebookItem(
                id = id,
                author = obj.optString("author").trim().ifBlank { "منشور فيسبوك" },
                groupName = groupName,
                timestampLabel = obj.optString("timestampLabel").trim().ifBlank { "الآن" },
                text = text.ifBlank { if (isReel) "مقطع ريلز من فيسبوك" else "فيديو من فيسبوك" },
                permalinkUrl = obj.optString("permalinkUrl").trim().ifBlank { "https://m.facebook.com/" },
                imageUrl = imageUrl,
                videoDuration = videoDuration,
                isReel = isReel,
                videoStreamUrl = videoStreamUrl,
                likesLabel = obj.optString("likesLabel").trim(),
                commentsLabel = obj.optString("commentsLabel").trim(),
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
            marketRepository.analyzeAndRecordPost(
                rawPostText = text,
                groupOrSourceName = author,
                wasFiltered = false,
                customCategories = latestCustomCategories
            )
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
            marketRepository.clearAllMarketData()
            preferencesRepo.clearStatisticsAndWaveData()
            _expandedGroupKeys.value = emptySet()
            _feedItems.value = emptyList()
            _extractedReaderItems.value = emptyList()
            _dismissedDigestTopicIds.value = emptySet()
            _revealedTopicIds.value = emptySet()
            _lastPostErrorNotice.value = null
            _readerFeedbackBanner.value = "تم مسح جميع الإحصائيات وبيانات نبض السوق المحلية بنجاح."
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
