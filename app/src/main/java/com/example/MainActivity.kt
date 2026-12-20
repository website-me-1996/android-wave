package com.example

import android.content.Intent
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.viewModels
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.assistant.AssistantSessionBus
import com.example.ui.WaveApp
import com.example.ui.WaveViewModel
import com.example.ui.theme.WaveTheme

class MainActivity : ComponentActivity() {

    private val viewModel: WaveViewModel by viewModels()

    private var deepLinkWaveId by mutableStateOf<String?>(null)
    private var deepLinkOpenAssistant by mutableStateOf(false)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        consumeIntentExtras(intent)

        setContent {
            val uiState by viewModel.uiState.collectAsStateWithLifecycle()
            WaveTheme(themePreference = uiState.config.themePreference) {
                WaveApp(
                    viewModel = viewModel,
                    deepLinkWaveId = deepLinkWaveId,
                    deepLinkOpenAssistant = deepLinkOpenAssistant,
                    onConsumeDeepLink = {
                        deepLinkWaveId = null
                        deepLinkOpenAssistant = false
                    }
                )
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        consumeIntentExtras(intent)
    }

    override fun onResume() {
        super.onResume()
        AssistantSessionBus.setWaveInForeground(true)
    }

    override fun onPause() {
        AssistantSessionBus.setWaveInForeground(false)
        super.onPause()
    }

    private fun consumeIntentExtras(intent: Intent?) {
        if (intent == null) return
        val waveId = intent.getStringExtra("open_wave_id")
        if (!waveId.isNullOrBlank()) {
            deepLinkWaveId = waveId
        }
        if (intent.getBooleanExtra("open_assistant", false)) {
            deepLinkOpenAssistant = true
        }
    }
}
