package com.example.assistant

import com.example.domain.model.AssistantSessionState
import com.example.domain.model.FloatingAssistantState
import com.example.engine.WaveFilteringEngine
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update

/**
 * Process-local state bus coordinating Mode B (Native App Assistant) between
 * WaveAssistantService, FloatingWaveOverlayManager, and the Compose UI.
 */
object AssistantSessionBus {

    private val _state = MutableStateFlow(FloatingAssistantState())
    val state: StateFlow<FloatingAssistantState> = _state.asStateFlow()

    private val _isWaveInForeground = MutableStateFlow(false)
    val isWaveInForeground: StateFlow<Boolean> = _isWaveInForeground.asStateFlow()

    @Volatile
    var sharedEngine: WaveFilteringEngine? = null

    fun setWaveInForeground(inForeground: Boolean) {
        _isWaveInForeground.value = inForeground
    }

    fun updateOverlayPermission(granted: Boolean) {
        _state.update { it.copy(overlayPermissionGranted = granted) }
    }

    fun markSessionStarted() {
        _state.update {
            it.copy(
                sessionState = AssistantSessionState.RUNNING,
                isPausedTemporarily = false,
                framesAnalyzedInSession = 0,
                privacyScreenSkipped = false
            )
        }
    }

    fun markSessionEnded() {
        _state.update {
            it.copy(
                sessionState = AssistantSessionState.ENDED,
                isAlertExpanded = false,
                isPausedTemporarily = false
            )
        }
    }

    fun markPermissionDenied() {
        _state.update {
            it.copy(
                sessionState = AssistantSessionState.PERMISSION_DENIED,
                isAlertExpanded = false
            )
        }
    }

    fun markIdle() {
        _state.update {
            it.copy(
                sessionState = AssistantSessionState.IDLE,
                isAlertExpanded = false,
                detectedTopicId = null,
                detectedTopicTitle = null,
                detectedSimilarCount = 0
            )
        }
    }

    fun recordFrameAnalyzed(privacySkipped: Boolean = false) {
        _state.update {
            it.copy(
                framesAnalyzedInSession = if (privacySkipped) it.framesAnalyzedInSession else it.framesAnalyzedInSession + 1,
                privacyScreenSkipped = privacySkipped
            )
        }
    }

    fun showDetectedWaveAlert(topicId: String, topicTitle: String, similarCount: Int, expand: Boolean = true) {
        _state.update {
            it.copy(
                detectedTopicId = topicId,
                detectedTopicTitle = topicTitle,
                detectedSimilarCount = similarCount,
                isAlertExpanded = expand
            )
        }
    }

    fun toggleAlertExpanded() {
        _state.update { it.copy(isAlertExpanded = !it.isAlertExpanded) }
    }

    fun dismissAlert() {
        _state.update { it.copy(isAlertExpanded = false) }
    }

    fun setPausedTemporarily(paused: Boolean) {
        _state.update {
            it.copy(
                isPausedTemporarily = paused,
                isAlertExpanded = if (paused) false else it.isAlertExpanded
            )
        }
    }
}
