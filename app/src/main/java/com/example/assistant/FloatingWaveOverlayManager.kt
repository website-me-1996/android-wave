package com.example.assistant

import android.content.Context
import android.content.Intent
import android.content.res.Configuration
import android.graphics.Color
import android.graphics.PixelFormat
import android.graphics.drawable.GradientDrawable
import android.os.Build
import android.provider.Settings
import android.util.TypedValue
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.WindowManager
import android.widget.LinearLayout
import android.widget.TextView
import com.example.MainActivity
import com.example.domain.model.FloatingAssistantState

/**
 * Displays a small, calm, dismissible floating indicator over other apps when
 * Mode B (Native App Assistant) is active and the user explicitly granted overlay permission.
 *
 * Strictly obeys Android & UX policies:
 * - Compact Wave icon only during normal browsing.
 * - Expands gently on detected wave without blocking Facebook buttons or automating taps.
 * - Never claims to hide or modify posts inside the official Facebook app.
 */
class FloatingWaveOverlayManager(
    private val context: Context,
    private val onPauseSession: () -> Unit,
    private val onStopSession: () -> Unit
) {
    private val windowManager = context.getSystemService(Context.WINDOW_SERVICE) as WindowManager
    private var rootView: View? = null
    private var layoutParams: WindowManager.LayoutParams? = null
    private var currentExpanded = false
    private var currentDarkMode = false
    private var currentPaused = false
    private var expandedTitleView: TextView? = null
    private var expandedSubtitleView: TextView? = null
    private var pillBackground: GradientDrawable? = null
    private var currentTopicId: String? = null
    private var lastRenderedTitle: String? = null
    private var lastRenderedCount: Int = -1

    fun canDrawOverlays(): Boolean = Settings.canDrawOverlays(context)

    private fun isDarkMode(): Boolean =
        (context.resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK) == Configuration.UI_MODE_NIGHT_YES

    fun showOrUpdate(state: FloatingAssistantState) {
        if (!canDrawOverlays()) return
        val shouldExpand = state.isAlertExpanded && !state.detectedTopicTitle.isNullOrBlank()
        val darkMode = isDarkMode()
        if (rootView == null) {
            attachView(state, shouldExpand, darkMode)
        } else if (currentExpanded != shouldExpand || currentDarkMode != darkMode) {
            remove()
            attachView(state, shouldExpand, darkMode)
        } else if (shouldExpand) {
            if (lastRenderedTitle != state.detectedTopicTitle ||
                lastRenderedCount != state.detectedSimilarCount ||
                currentTopicId != state.detectedTopicId
            ) {
                expandedTitleView?.text = formatExpandedTitle(state.detectedTopicTitle)
                expandedSubtitleView?.text = formatExpandedSubtitle(state.detectedSimilarCount)
                currentTopicId = state.detectedTopicId
                lastRenderedTitle = state.detectedTopicTitle
                lastRenderedCount = state.detectedSimilarCount
            }
        } else {
            currentTopicId = state.detectedTopicId
            lastRenderedTitle = state.detectedTopicTitle
            lastRenderedCount = state.detectedSimilarCount
            if (currentPaused != state.isPausedTemporarily) {
                pillBackground?.setColor(
                    if (state.isPausedTemporarily) Color.parseColor("#904D00") else Color.parseColor("#005439")
                )
                currentPaused = state.isPausedTemporarily
            }
        }
    }

    fun remove() {
        rootView?.let { view ->
            try {
                windowManager.removeView(view)
            } catch (_: Throwable) {
            }
        }
        rootView = null
        expandedTitleView = null
        expandedSubtitleView = null
        pillBackground = null
        currentTopicId = null
        lastRenderedTitle = null
        lastRenderedCount = -1
        currentExpanded = false
        currentDarkMode = false
        currentPaused = false
    }

    private fun attachView(state: FloatingAssistantState, shouldExpand: Boolean, darkMode: Boolean) {
        val type = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY
        } else {
            @Suppress("DEPRECATION")
            WindowManager.LayoutParams.TYPE_PHONE
        }

        val params = layoutParams ?: WindowManager.LayoutParams(
            WindowManager.LayoutParams.WRAP_CONTENT,
            WindowManager.LayoutParams.WRAP_CONTENT,
            type,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN,
            PixelFormat.TRANSLUCENT
        ).apply {
            gravity = Gravity.TOP or Gravity.END
            x = dp(16)
            y = dp(140)
        }
        layoutParams = params
        currentExpanded = shouldExpand
        currentDarkMode = darkMode
        currentPaused = state.isPausedTemporarily
        currentTopicId = state.detectedTopicId
        lastRenderedTitle = state.detectedTopicTitle
        lastRenderedCount = state.detectedSimilarCount

        val view = if (shouldExpand) {
            buildExpandedCard(state, darkMode)
        } else {
            buildCompactPill(state)
        }

        attachDragListener(view, params)
        try {
            windowManager.addView(view, params)
            rootView = view
        } catch (_: Throwable) {
            rootView = null
            expandedTitleView = null
            expandedSubtitleView = null
            pillBackground = null
        }
    }

    private fun formatExpandedTitle(topicTitle: String?): String =
        "موجة متكررة: ${topicTitle.orEmpty()}"

    private fun formatExpandedSubtitle(similarCount: Int): String =
        if (similarCount > 0) {
            "رُصد $similarCount منشورات متشابهة محليًا — إشارة توضيحية فقط دون تعديل التطبيق"
        } else {
            "رُصد تكرار محليًا — إشارة توضيحية فقط دون تعديل التطبيق"
        }

    private fun buildCompactPill(state: FloatingAssistantState): View {
        val pill = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER
            layoutDirection = View.LAYOUT_DIRECTION_RTL
            val bg = GradientDrawable().apply {
                shape = GradientDrawable.OVAL
                setColor(if (state.isPausedTemporarily) Color.parseColor("#904D00") else Color.parseColor("#005439"))
                setStroke(dp(2), Color.parseColor("#DBE5DD"))
            }
            pillBackground = bg
            background = bg
            elevation = dp(6).toFloat()
            minimumWidth = dp(48)
            minimumHeight = dp(48)
            setPadding(dp(12), dp(12), dp(12), dp(12))
            contentDescription = "إشارة موجة المساعدة"
        }

        val label = TextView(context).apply {
            text = "م"
            setTextColor(Color.WHITE)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 16f)
            gravity = Gravity.CENTER
        }
        pill.addView(label)
        pill.setOnClickListener {
            if (!lastRenderedTitle.isNullOrBlank()) {
                AssistantSessionBus.toggleAlertExpanded()
            } else {
                openAppToAssistant()
            }
        }
        return pill
    }

    private fun buildExpandedCard(state: FloatingAssistantState, darkMode: Boolean): View {
        val surfaceColor = if (darkMode) "#1B2420" else "#FFFFFF"
        val borderColor = if (darkMode) "#2E3D35" else "#904D00"
        val titleColor = if (darkMode) "#E3ECE6" else "#191C1A"
        val subtitleColor = if (darkMode) "#B4C2B9" else "#3F4943"
        val stopLinkColor = if (darkMode) "#9AB0A3" else "#687C80"

        val card = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            layoutDirection = View.LAYOUT_DIRECTION_RTL
            val bg = GradientDrawable().apply {
                cornerRadius = dp(18).toFloat()
                setColor(Color.parseColor(surfaceColor))
                setStroke(dp(2), Color.parseColor(borderColor))
            }
            background = bg
            elevation = dp(8).toFloat()
            setPadding(dp(16), dp(14), dp(16), dp(12))
        }

        val title = TextView(context).apply {
            text = formatExpandedTitle(state.detectedTopicTitle)
            setTextColor(Color.parseColor(titleColor))
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 14f)
            maxWidth = dp(248)
        }
        expandedTitleView = title
        card.addView(title)

        val subtitle = TextView(context).apply {
            text = formatExpandedSubtitle(state.detectedSimilarCount)
            setTextColor(Color.parseColor(subtitleColor))
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 11f)
            setPadding(0, dp(4), 0, dp(10))
            maxWidth = dp(248)
        }
        expandedSubtitleView = subtitle
        card.addView(subtitle)

        val actionsRow = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            layoutDirection = View.LAYOUT_DIRECTION_RTL
        }

        actionsRow.addView(makeActionChip("تفاصيل", primary = true, darkMode = darkMode) {
            val topicId = currentTopicId
            AssistantSessionBus.dismissAlert()
            openAppToWaveDetails(topicId)
        })
        actionsRow.addView(makeActionChip("تجاهل", primary = false, darkMode = darkMode) {
            AssistantSessionBus.dismissAlert()
        })
        actionsRow.addView(makeActionChip("إيقاف مؤقت", primary = false, darkMode = darkMode) {
            onPauseSession()
            AssistantSessionBus.setPausedTemporarily(true)
        })
        card.addView(actionsRow)

        val stopLink = TextView(context).apply {
            text = "إنهاء جلسة المساعدة"
            setTextColor(Color.parseColor(stopLinkColor))
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 11f)
            setPadding(0, dp(8), 0, dp(2))
            setOnClickListener { onStopSession() }
        }
        card.addView(stopLink)

        return card
    }

    private fun makeActionChip(
        label: String,
        primary: Boolean,
        darkMode: Boolean = false,
        onClick: () -> Unit
    ): TextView {
        val textColor = when {
            primary -> Color.WHITE
            darkMode -> Color.parseColor("#E3ECE6")
            else -> Color.parseColor("#005439")
        }
        val bgColor = when {
            primary -> Color.parseColor("#005439")
            darkMode -> Color.parseColor("#2E3D35")
            else -> Color.parseColor("#DBE5DD")
        }
        return TextView(context).apply {
            text = label
            setTextColor(textColor)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 12f)
            val bg = GradientDrawable().apply {
                cornerRadius = dp(12).toFloat()
                setColor(bgColor)
            }
            background = bg
            setPadding(dp(10), dp(6), dp(10), dp(6))
            val lp = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply {
                marginEnd = dp(6)
            }
            layoutParams = lp
            setOnClickListener { onClick() }
        }
    }

    private fun attachDragListener(view: View, params: WindowManager.LayoutParams) {
        var startX = 0
        var startY = 0
        var touchX = 0f
        var touchY = 0f
        var moved = false

        view.setOnTouchListener { v, event ->
            when (event.action) {
                MotionEvent.ACTION_DOWN -> {
                    startX = params.x
                    startY = params.y
                    touchX = event.rawX
                    touchY = event.rawY
                    moved = false
                    false
                }
                MotionEvent.ACTION_MOVE -> {
                    val dx = (touchX - event.rawX).toInt()
                    val dy = (event.rawY - touchY).toInt()
                    if (kotlin.math.abs(dx) > dp(4) || kotlin.math.abs(dy) > dp(4)) {
                        moved = true
                        params.x = startX + dx
                        params.y = startY + dy
                        try {
                            windowManager.updateViewLayout(v, params)
                        } catch (_: Throwable) {
                        }
                    }
                    moved
                }
                else -> false
            }
        }
    }

    private fun openAppToWaveDetails(topicId: String?) {
        runCatching {
            val intent = Intent(context, MainActivity::class.java).apply {
                flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP
                putExtra("open_wave_id", topicId)
            }
            context.startActivity(intent)
        }
    }

    private fun openAppToAssistant() {
        runCatching {
            val intent = Intent(context, MainActivity::class.java).apply {
                flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP
                putExtra("open_assistant", true)
            }
            context.startActivity(intent)
        }
    }

    private fun dp(value: Int): Int =
        TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_DIP, value.toFloat(), context.resources.displayMetrics).toInt()
}
