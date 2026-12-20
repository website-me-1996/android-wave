package com.example.assistant

import android.app.Activity
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.graphics.Bitmap
import android.graphics.PixelFormat
import android.hardware.display.DisplayManager
import android.hardware.display.VirtualDisplay
import android.media.ImageReader
import android.media.projection.MediaProjection
import android.media.projection.MediaProjectionManager
import android.os.Build
import android.os.Handler
import android.os.HandlerThread
import android.os.IBinder
import android.view.WindowManager
import androidx.core.app.NotificationCompat
import com.example.MainActivity
import com.example.R
import com.example.data.WavePreferencesRepository
import com.example.domain.model.FeedPost
import com.example.domain.model.FeedSourceType
import com.example.domain.model.FilteringConfig
import com.example.domain.model.FilteringPhase
import com.example.engine.LocalModelRegistry
import com.example.engine.OnnxPaddleOcrEngine
import com.example.engine.PerceptualHasher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch

/**
 * Mode B (Native App Assistant) Foreground Service using official Android MediaProjection.
 *
 * Privacy & Performance Guarantees:
 * - Starts ONLY after explicit user consent via MediaProjectionManager.
 * - Samples throttled single frames (every 4.5 seconds) to protect Galaxy A34 battery/CPU.
 * - Processes frames purely in RAM and immediately closes/recycles Image & Bitmap objects.
 * - Never writes screenshots to disk and never transmits any data externally.
 * - Automatically skips private message or password screens.
 * - Never automates clicks, scrolling, or actions in external apps.
 */
class WaveAssistantService : Service() {

    companion object {
        const val ACTION_START = "com.example.assistant.ACTION_START"
        const val ACTION_STOP = "com.example.assistant.ACTION_STOP"
        const val EXTRA_RESULT_CODE = "extra_result_code"
        const val EXTRA_RESULT_DATA = "extra_result_data"

        private const val CHANNEL_ID = "wave_assistant_channel"
        private const val NOTIFICATION_ID = 4102
        private const val SAMPLE_INTERVAL_MS = 4500L
        private const val ALERT_AUTO_COLLAPSE_MS = 7000L

        private val selfUiOrSystemKeywords = listOf(
            "موجة", "الإعدادات والموجات", "إنهاء جلسة المساعدة", "إغلاق الكل"
        )

        private val sensitivePrivacyKeywords = listOf(
            "كلمة المرور", "كلمة السر", "password", "passcode", "otp", "رمز التحقق",
            "رسالة خاصة", "محادثة مشفرة", "messenger", "direct message", "رقم البطاقة", "cvv"
        )

        fun buildStartIntent(context: Context, resultCode: Int, resultData: Intent): Intent {
            return Intent(context, WaveAssistantService::class.java).apply {
                action = ACTION_START
                putExtra(EXTRA_RESULT_CODE, resultCode)
                putExtra(EXTRA_RESULT_DATA, resultData)
            }
        }

        fun buildStopIntent(context: Context): Intent {
            return Intent(context, WaveAssistantService::class.java).apply {
                action = ACTION_STOP
            }
        }
    }

    private val serviceScope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private var mediaProjection: MediaProjection? = null
    private var virtualDisplay: VirtualDisplay? = null
    private var imageReader: ImageReader? = null
    private var captureThread: HandlerThread? = null
    private var captureHandler: Handler? = null
    private var samplingJob: Job? = null
    private var overlayObserverJob: Job? = null
    private var alertAutoCollapseJob: Job? = null
    private var configObserverJob: Job? = null
    private var ocrInitJob: Job? = null
    private val capturedContentVisible = MutableStateFlow(true)
    private var lastSampledDHash: Long? = null
    @Volatile
    private var currentConfig: FilteringConfig = FilteringConfig()
    private var overlayManager: FloatingWaveOverlayManager? = null
    private var ocrEngine: OnnxPaddleOcrEngine? = null
    private var frameCounter = 0

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        createNotificationChannel()
        configObserverJob?.cancel()
        configObserverJob = serviceScope.launch {
            WavePreferencesRepository(applicationContext).configFlow.collectLatest { cfg ->
                currentConfig = cfg
            }
        }
        overlayManager = FloatingWaveOverlayManager(
            context = this,
            onPauseSession = { AssistantSessionBus.setPausedTemporarily(true) },
            onStopSession = { stopSessionAndSelf() }
        )
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action) {
            ACTION_STOP -> {
                stopSessionAndSelf()
                return START_NOT_STICKY
            }
            ACTION_START -> {
                val resultCode = intent.getIntExtra(EXTRA_RESULT_CODE, Activity.RESULT_CANCELED)
                val resultData = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                    intent.getParcelableExtra(EXTRA_RESULT_DATA, Intent::class.java)
                } else {
                    @Suppress("DEPRECATION")
                    intent.getParcelableExtra(EXTRA_RESULT_DATA)
                }

                if (resultCode != Activity.RESULT_OK || resultData == null) {
                    AssistantSessionBus.markPermissionDenied()
                    stopSelf()
                    return START_NOT_STICKY
                }

                startForegroundWithType()
                initializeSession(resultCode, resultData)
            }
        }
        return START_NOT_STICKY
    }

    private fun startForegroundWithType() {
        val notification = buildNotification()
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            startForeground(
                NOTIFICATION_ID,
                notification,
                ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PROJECTION
            )
        } else {
            startForeground(NOTIFICATION_ID, notification)
        }
    }

    private fun initializeSession(resultCode: Int, resultData: Intent) {
        val projectionManager = getSystemService(Context.MEDIA_PROJECTION_SERVICE) as MediaProjectionManager
        val projection = try {
            projectionManager.getMediaProjection(resultCode, resultData)
        } catch (_: Throwable) {
            null
        }

        if (projection == null) {
            AssistantSessionBus.markPermissionDenied()
            stopSelf()
            return
        }

        mediaProjection = projection
        capturedContentVisible.value = true
        lastSampledDHash = null
        captureThread = HandlerThread("WaveCaptureThread").apply { start() }
        captureHandler = Handler(captureThread!!.looper)

        projection.registerCallback(object : MediaProjection.Callback() {
            override fun onStop() {
                stopSessionAndSelf()
            }

            override fun onCapturedContentResize(width: Int, height: Int) {
                // Handled gracefully without recreating capture loop
            }

            override fun onCapturedContentVisibilityChanged(isVisible: Boolean) {
                capturedContentVisible.value = isVisible
                if (!isVisible) {
                    alertAutoCollapseJob?.cancel()
                    alertAutoCollapseJob = null
                    serviceScope.launch(Dispatchers.Main) {
                        overlayManager?.remove()
                    }
                }
            }
        }, captureHandler)

        val (screenW, screenH, densityDpi) = resolveDisplayBounds()
        // Downscaled virtual display resolution for legible Arabic OCR & low RAM usage
        val captureW = (screenW / 2).coerceIn(360, 720)
        val captureH = (screenH / 2).coerceIn(640, 1280)

        imageReader = ImageReader.newInstance(captureW, captureH, PixelFormat.RGBA_8888, 2)
        virtualDisplay = projection.createVirtualDisplay(
            "WaveLocalAssistantDisplay",
            captureW,
            captureH,
            densityDpi,
            DisplayManager.VIRTUAL_DISPLAY_FLAG_AUTO_MIRROR,
            imageReader?.surface,
            null,
            captureHandler
        )

        AssistantSessionBus.markSessionStarted()

        // Observe overlay updates on Main thread, hiding whenever captured content is hidden or Wave is in foreground
        overlayObserverJob?.cancel()
        overlayObserverJob = serviceScope.launch(Dispatchers.Main) {
            combine(
                AssistantSessionBus.state,
                capturedContentVisible,
                AssistantSessionBus.isWaveInForeground
            ) { st, isVisible, inWaveForeground ->
                Triple(st, isVisible, inWaveForeground)
            }.collectLatest { (st, isVisible, inWaveForeground) ->
                if (!isVisible || inWaveForeground) {
                    overlayManager?.remove()
                } else {
                    overlayManager?.showOrUpdate(st)
                }
            }
        }

        // Load local PaddleOCR model if available (strictly offline)
        ocrInitJob?.cancel()
        ocrInitJob = serviceScope.launch {
            val inventory = LocalModelRegistry(applicationContext).inspectInventory()
            val engine = OnnxPaddleOcrEngine(inventory.paddleOcrRecFile, inventory.paddleOcrDictFile)
            if (!isActive) {
                try {
                    engine.close()
                } catch (_: Throwable) {
                }
                return@launch
            }
            try {
                ocrEngine?.close()
            } catch (_: Throwable) {
            }
            ocrEngine = engine
            startThrottledSamplingLoop()
        }
    }

    private fun startThrottledSamplingLoop() {
        samplingJob?.cancel()
        samplingJob = serviceScope.launch {
            while (isActive) {
                delay(SAMPLE_INTERVAL_MS)
                val state = AssistantSessionBus.state.value
                if (state.isPausedTemporarily ||
                    !capturedContentVisible.value ||
                    AssistantSessionBus.isWaveInForeground.value
                ) continue
                analyzeSingleFrameInMemory()
            }
        }
    }

    private fun resolveDisplayBounds(): Triple<Int, Int, Int> {
        val densityDpi = resources.displayMetrics.densityDpi
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            val wm = getSystemService(Context.WINDOW_SERVICE) as WindowManager
            val bounds = wm.currentWindowMetrics.bounds
            Triple(bounds.width().coerceAtLeast(360), bounds.height().coerceAtLeast(640), densityDpi)
        } else {
            val dm = resources.displayMetrics
            Triple(dm.widthPixels.coerceAtLeast(360), dm.heightPixels.coerceAtLeast(640), densityDpi)
        }
    }

    private suspend fun analyzeSingleFrameInMemory() {
        val reader = imageReader ?: return
        val image = try {
            reader.acquireLatestImage()
        } catch (_: Throwable) {
            null
        } ?: return

        var bitmap: Bitmap? = null
        try {
            val plane = image.planes[0]
            val buffer = plane.buffer
            val pixelStride = plane.pixelStride
            val rowStride = plane.rowStride
            val rowPadding = rowStride - pixelStride * image.width
            val fullWidth = image.width + rowPadding / pixelStride

            bitmap = Bitmap.createBitmap(fullWidth, image.height, Bitmap.Config.ARGB_8888)
            bitmap.copyPixelsFromBuffer(buffer)

            // 1. Perceptual hash in RAM
            val dHash = PerceptualHasher.computeDHash(bitmap)

            // 2. Local OCR (only if PaddleOCR model installed offline)
            val ocrResult = ocrEngine?.extractText(bitmap)
            val extractedText = ocrResult?.extractedText.orEmpty()

            // 2b. Self-UI / Recents guard: skip OCR analysis and collapse any open alert
            if (isSelfUiOrSystemText(extractedText)) {
                alertAutoCollapseJob?.cancel()
                alertAutoCollapseJob = null
                AssistantSessionBus.dismissAlert()
                return
            }

            // 3. Privacy guard: never analyze password screens or private messages
            if (isSensitivePrivacyText(extractedText)) {
                AssistantSessionBus.recordFrameAnalyzed(privacySkipped = true)
                return
            }

            AssistantSessionBus.recordFrameAnalyzed(privacySkipped = false)

            // 4. Feed into shared local filtering engine (detection only — never modifies external apps!)
            val engine = AssistantSessionBus.sharedEngine ?: return
            frameCounter++
            val candidate = FeedPost(
                id = "assistant_frame_${frameCounter}_${dHash}",
                author = "جلسة المساعد المرئي",
                sourceLabel = "التطبيق الخارجي",
                timestampLabel = "الآن",
                text = extractedText,
                ocrText = extractedText,
                imagePerceptualHash = dHash,
                sourceType = FeedSourceType.NATIVE_ASSISTANT_SESSION,
                isSimulatedDemo = false
            )
            val decision = engine.evaluateAsync(candidate, currentConfig)
            if (decision.topicId != null &&
                decision.topicTitle != null &&
                (decision.phase == FilteringPhase.REDUCED || decision.phase == FilteringPhase.LIMITED)
            ) {
                val wave = engine.getWaveById(decision.topicId)
                AssistantSessionBus.showDetectedWaveAlert(
                    topicId = decision.topicId,
                    topicTitle = decision.topicTitle,
                    similarCount = wave?.similarPostCount ?: 4,
                    expand = true
                )
                scheduleAlertAutoCollapse()
            } else if (lastSampledDHash != null &&
                lastSampledDHash != dHash &&
                AssistantSessionBus.state.value.isAlertExpanded
            ) {
                alertAutoCollapseJob?.cancel()
                alertAutoCollapseJob = null
                AssistantSessionBus.dismissAlert()
            }
            lastSampledDHash = dHash
        } catch (_: Throwable) {
            // Silently ignore transient frame issues; never crash or block external app
        } finally {
            // Immediately discard captured image & bitmap from memory
            try {
                image.close()
            } catch (_: Throwable) {
            }
            if (bitmap != null && !bitmap.isRecycled) {
                bitmap.recycle()
            }
        }
    }

    private fun scheduleAlertAutoCollapse() {
        alertAutoCollapseJob?.cancel()
        alertAutoCollapseJob = serviceScope.launch {
            delay(ALERT_AUTO_COLLAPSE_MS)
            AssistantSessionBus.dismissAlert()
        }
    }

    private fun isSelfUiOrSystemText(text: String): Boolean {
        if (text.isBlank()) return false
        return selfUiOrSystemKeywords.any { text.contains(it) }
    }

    private fun isSensitivePrivacyText(text: String): Boolean {
        if (text.isBlank()) return false
        val lower = text.lowercase()
        return sensitivePrivacyKeywords.any { lower.contains(it) }
    }

    private fun stopSessionAndSelf() {
        ocrInitJob?.cancel()
        samplingJob?.cancel()
        overlayObserverJob?.cancel()
        alertAutoCollapseJob?.cancel()
        alertAutoCollapseJob = null
        serviceScope.launch(Dispatchers.Main) {
            overlayManager?.remove()
        }
        cleanupCaptureResources()
        AssistantSessionBus.markSessionEnded()
        stopForeground(STOP_FOREGROUND_REMOVE)
        stopSelf()
    }

    private fun cleanupCaptureResources() {
        ocrInitJob?.cancel()
        ocrInitJob = null
        alertAutoCollapseJob?.cancel()
        alertAutoCollapseJob = null
        lastSampledDHash = null

        try {
            virtualDisplay?.release()
        } catch (_: Throwable) {
        }
        virtualDisplay = null

        try {
            imageReader?.close()
        } catch (_: Throwable) {
        }
        imageReader = null

        try {
            mediaProjection?.stop()
        } catch (_: Throwable) {
        }
        mediaProjection = null

        try {
            captureThread?.quitSafely()
        } catch (_: Throwable) {
        }
        captureThread = null
        captureHandler = null

        try {
            ocrEngine?.close()
        } catch (_: Throwable) {
        }
        ocrEngine = null
    }

    override fun onDestroy() {
        alertAutoCollapseJob?.cancel()
        alertAutoCollapseJob = null
        overlayManager?.remove()
        cleanupCaptureResources()
        configObserverJob?.cancel()
        serviceScope.cancel()
        super.onDestroy()
    }

    private fun createNotificationChannel() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val channel = NotificationChannel(
                CHANNEL_ID,
                getString(R.string.assistant_channel_name),
                NotificationManager.IMPORTANCE_LOW
            ).apply {
                description = getString(R.string.assistant_channel_desc)
                setShowBadge(false)
            }
            val nm = getSystemService(NotificationManager::class.java)
            nm.createNotificationChannel(channel)
        }
    }

    private fun buildNotification(): Notification {
        val openIntent = PendingIntent.getActivity(
            this,
            0,
            Intent(this, MainActivity::class.java).apply {
                flags = Intent.FLAG_ACTIVITY_SINGLE_TOP
                putExtra("open_assistant", true)
            },
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        )

        val stopIntent = PendingIntent.getService(
            this,
            1,
            buildStopIntent(this),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        )

        return NotificationCompat.Builder(this, CHANNEL_ID)
            .setSmallIcon(R.mipmap.ic_launcher)
            .setContentTitle(getString(R.string.assistant_notif_title))
            .setContentText(getString(R.string.assistant_notif_text))
            .setOngoing(true)
            .setSilent(true)
            .setContentIntent(openIntent)
            .addAction(0, getString(R.string.assistant_notif_stop), stopIntent)
            .build()
    }
}
