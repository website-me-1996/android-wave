package com.example.ui

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.navigation.NavType
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.rememberNavController
import androidx.navigation.navArgument
import com.example.domain.model.ThemePreference
import com.example.ui.screens.DemoFeedScreen
import com.example.ui.screens.DetectedWavesScreen
import com.example.ui.screens.EngineDiagnosticsScreen
import com.example.ui.screens.FilteringSettingsScreen
import com.example.ui.screens.HomeDashboardScreen
import com.example.ui.screens.InnovativeFacebookReaderScreen
import com.example.ui.screens.InterestSetupSheet
import com.example.ui.screens.LocalAiLabScreen
import com.example.ui.screens.LocalAiPrivacyScreen
import com.example.ui.screens.NativeAssistantScreen
import com.example.ui.screens.OnboardingPrivacyScreen
import com.example.ui.screens.WaveDetailScreen
import com.example.ui.screens.WelcomeScreen

object WaveRoutes {
    const val READER = "reader"
    const val SETTINGS = "settings"
    const val HOME = "home"
    const val WAVES = "waves"
    const val WAVE_DETAIL = "wave_detail/{waveId}"
    const val DEMO_FEED = "demo_feed"
    const val NATIVE_ASSISTANT = "native_assistant"
    const val LOCAL_AI_PRIVACY = "local_ai_privacy"
    const val LOCAL_AI_LAB = "local_ai_lab"
    const val ENGINE_DIAGNOSTICS = "engine_diagnostics"
    const val WELCOME = "welcome"
    const val ONBOARDING_PRIVACY = "onboarding_privacy"

    fun waveDetail(waveId: String): String = "wave_detail/$waveId"
}

/**
 * Root Navigation Host for "موجة" (WAVE).
 *
 * Launches directly into the Stitch Innovative Facebook Reader ("قارئ فيسبوك المبتكر") from the
 * very first open with zero welcome/onboarding gates and zero nested Scaffolds/bottom bars,
 * keeping all auxiliary views neatly organized inside the Settings Hub.
 */
@Composable
fun WaveApp(
    viewModel: WaveViewModel,
    deepLinkWaveId: String? = null,
    deepLinkOpenAssistant: Boolean = false,
    onConsumeDeepLink: () -> Unit = {}
) {
    val uiState by viewModel.uiState.collectAsStateWithLifecycle()
    val navController = rememberNavController()
    var showInterestPickerManually by rememberSaveable { mutableStateOf(false) }
    val systemDark = isSystemInDarkTheme()
    val isDarkTheme = when (uiState.config.themePreference) {
        ThemePreference.DARK -> true
        ThemePreference.LIGHT -> false
        ThemePreference.SYSTEM -> systemDark
    }

    LaunchedEffect(deepLinkWaveId, deepLinkOpenAssistant) {
        if (!deepLinkWaveId.isNullOrBlank()) {
            navController.navigate(WaveRoutes.waveDetail(deepLinkWaveId))
            onConsumeDeepLink()
        } else if (deepLinkOpenAssistant) {
            navController.navigate(WaveRoutes.NATIVE_ASSISTANT)
            onConsumeDeepLink()
        }
    }

    NavHost(
        navController = navController,
        startDestination = WaveRoutes.READER,
        modifier = Modifier.fillMaxSize()
    ) {
        // Primary Default Screen — Innovative Facebook Reader + Instant-Switch Interactive Browser
        composable(WaveRoutes.READER) {
            InnovativeFacebookReaderScreen(
                uiState = uiState,
                isDarkTheme = isDarkTheme,
                onToggleFiltering = viewModel::toggleFilteringEnabled,
                onSelectChannel = viewModel::selectReaderChannel,
                onToggleBookmark = viewModel::toggleBookmark,
                onRemoveBookmark = viewModel::removeBookmark,
                onDismissDigestBanner = viewModel::dismissDigestBanner,
                onRevealTopicInReader = viewModel::revealAllCollapsedForTopic,
                onEvaluateWebPost = viewModel::evaluateWebBrowserPost,
                onAllowWebTopicTemporarily = viewModel::allowTopicTemporarilyFromWeb,
                onExtractedWebFeedItem = viewModel::processVisibleFacebookPost,
                onClearReaderSessionItems = viewModel::clearExtractedReaderItems,
                onLikeReaderItem = viewModel::markReaderItemLiked,
                onSetReaderFeedback = viewModel::setReaderFeedback,
                onOpenSettings = {
                    navController.navigate(WaveRoutes.SETTINGS)
                },
                onOpenWaves = {
                    navController.navigate(WaveRoutes.WAVES)
                },
                onPreferTopicMore = viewModel::onPreferTopicMore,
                onMuteTopicOnly = viewModel::onMuteTopicOnly,
                onRevealFoldedPost = viewModel::revealFoldedPost,
                onToggleFocusOnly = viewModel::toggleFocusOnlyOnInterests,
                onRecordEngagement = viewModel::onRecordPostEngagement,
                onRetryEngineInit = viewModel::retryInitializeLocalEngine,
                onOpenLocalAiPrivacy = {
                    navController.navigate(WaveRoutes.LOCAL_AI_PRIVACY)
                }
            )
        }

        // Organized Settings Hub
        composable(WaveRoutes.SETTINGS) {
            FilteringSettingsScreen(
                uiState = uiState,
                onBack = { navController.popBackStack() },
                onOpenDashboard = { navController.navigate(WaveRoutes.HOME) },
                onOpenWaves = { navController.navigate(WaveRoutes.WAVES) },
                onOpenDemoFeed = { navController.navigate(WaveRoutes.DEMO_FEED) },
                onOpenAssistantMode = { navController.navigate(WaveRoutes.NATIVE_ASSISTANT) },
                onOpenLocalAiPrivacy = { navController.navigate(WaveRoutes.LOCAL_AI_PRIVACY) },
                onOpenWelcomeGuide = { navController.navigate(WaveRoutes.WELCOME) },
                onSelectPreset = viewModel::applyPreset,
                onUpdateTriggerCount = viewModel::updateTriggerCount,
                onUpdateReducedDuration = viewModel::updateReducedDuration,
                onUpdateLimitedCooldown = viewModel::updateLimitedCooldown,
                onUpdateSimilarityThreshold = viewModel::updateSimilarityThreshold,
                onToggleFilterTextAndImages = viewModel::toggleFilterTextAndImages,
                onToggleFilterPatterns = viewModel::toggleFilterContentPatterns,
                onToggleFloatingHints = viewModel::toggleFloatingHints,
                onToggleLowPowerMode = viewModel::toggleLowPowerMode,
                onSelectTheme = viewModel::updateThemePreference,
                onRestoreExcludedTopic = { id -> viewModel.setTopicExcluded(id, false) },
                onTogglePreferredTopic = viewModel::togglePreferredTopic,
                onToggleBlockedTopic = viewModel::toggleBlockedTopic,
                onAddBlockedKeyword = viewModel::addBlockedKeyword,
                onRemoveBlockedKeyword = viewModel::removeBlockedKeyword,
                onAddPreferredKeyword = viewModel::addPreferredKeyword,
                onRemovePreferredKeyword = viewModel::removePreferredKeyword,
                onToggleFocusOnly = viewModel::toggleFocusOnlyOnInterests,
                onResetLearnedAffinities = viewModel::resetLearnedAffinities,
                onOpenInterestPicker = { showInterestPickerManually = true }
            )
        }

        // Dashboard & Stats (accessed cleanly from Settings Hub)
        composable(WaveRoutes.HOME) {
            HomeDashboardScreen(
                uiState = uiState,
                onBack = { navController.popBackStack() },
                onToggleFiltering = viewModel::toggleFilteringEnabled,
                onStartBrowsing = {
                    navController.popBackStack(WaveRoutes.READER, inclusive = false)
                },
                onOpenAssistantMode = { navController.navigate(WaveRoutes.NATIVE_ASSISTANT) },
                onOpenWaveDetail = { waveId -> navController.navigate(WaveRoutes.waveDetail(waveId)) },
                onOpenAllWaves = { navController.navigate(WaveRoutes.WAVES) },
                onOpenPrivacyEngine = { navController.navigate(WaveRoutes.LOCAL_AI_PRIVACY) },
                onCycleTheme = {
                    val next = when (uiState.config.themePreference) {
                        ThemePreference.SYSTEM -> ThemePreference.DARK
                        ThemePreference.DARK -> ThemePreference.LIGHT
                        ThemePreference.LIGHT -> ThemePreference.SYSTEM
                    }
                    viewModel.updateThemePreference(next)
                }
            )
        }

        // Detected Waves List
        composable(WaveRoutes.WAVES) {
            DetectedWavesScreen(
                uiState = uiState,
                onBack = { navController.popBackStack() },
                onSelectWave = { waveId -> navController.navigate(WaveRoutes.waveDetail(waveId)) },
                onStartBrowsing = {
                    navController.popBackStack(WaveRoutes.READER, inclusive = false)
                }
            )
        }

        // Individual Wave Detail
        composable(
            route = WaveRoutes.WAVE_DETAIL,
            arguments = listOf(navArgument("waveId") { type = NavType.StringType })
        ) { entry ->
            val waveId = entry.arguments?.getString("waveId").orEmpty()
            val wave = uiState.waves.firstOrNull { it.id == waveId }
                ?: viewModel.filteringEngine.getWaveById(waveId)
            WaveDetailScreen(
                wave = wave,
                defaultCooldownMinutes = uiState.config.limitedCooldownMinutes,
                onBack = { navController.popBackStack() },
                onAllowTemporarily = viewModel::allowTopicTemporarily,
                onToggleExcluded = viewModel::setTopicExcluded,
                onSetCustomCooldown = { id, mins -> viewModel.setTopicCustomCooldown(id, mins) },
                onResetToDefault = viewModel::resetTopicToDefault
            )
        }

        // Local Demo & Offline Semantic Filtering Test Feed
        composable(WaveRoutes.DEMO_FEED) {
            DemoFeedScreen(
                uiState = uiState,
                onBack = { navController.popBackStack() },
                onToggleCollapsedGroup = viewModel::toggleCollapsedGroupExpanded,
                onAllowTopicTemporarily = viewModel::allowTopicTemporarily,
                onLoadMoreDemo = viewModel::loadMoreDemoPosts,
                onAddCustomPost = viewModel::addCustomTestPost,
                onResetDemo = viewModel::resetDemoFeed,
                onDismissErrorNotice = viewModel::clearPostErrorNotice
            )
        }

        // Native App Assistant (Mode B)
        composable(WaveRoutes.NATIVE_ASSISTANT) {
            NativeAssistantScreen(
                uiState = uiState,
                onBack = { navController.popBackStack() },
                onRefreshPermissions = viewModel::refreshOverlayPermissionStatus,
                onOpenWaveDetail = { waveId -> navController.navigate(WaveRoutes.waveDetail(waveId)) },
                onPreviewFloatingAlert = viewModel::previewFloatingAssistantAlert,
                onToggleFloatingPreview = viewModel::toggleFloatingAlertPreview,
                onDismissFloatingAlert = viewModel::dismissFloatingAlert,
                onPauseAssistant = viewModel::pauseAssistantTemporarily
            )
        }

        // Local AI Engine & Privacy Settings
        composable(WaveRoutes.LOCAL_AI_PRIVACY) {
            LocalAiPrivacyScreen(
                uiState = uiState,
                onBack = { navController.popBackStack() },
                onDownloadFullE5 = viewModel::downloadFullE5Model,
                onCancelDownload = viewModel::cancelModelDownload,
                onImportModelFile = viewModel::importLocalModelFile,
                onRunPaddleOcrSelfTest = viewModel::runPaddleOcrSelfTest,
                onClearImportMessage = viewModel::clearImportMessage,
                onClearWaveHistory = viewModel::clearWaveHistory,
                onStopAllAnalysis = viewModel::stopAllAnalysis,
                onOpenLocalAiLab = { navController.navigate(WaveRoutes.LOCAL_AI_LAB) },
                onOpenEngineDiagnostics = { navController.navigate(WaveRoutes.ENGINE_DIAGNOSTICS) },
                onRetryEngineInit = viewModel::retryInitializeLocalEngine
            )
        }

        // Developer Tool 1 — Local AI Lab ("مختبر الذكاء الاصطناعي المحلي")
        composable(WaveRoutes.LOCAL_AI_LAB) {
            LocalAiLabScreen(
                uiState = uiState,
                onBack = { navController.popBackStack() },
                onRunAnalysis = viewModel::runLocalAiLabAnalysis,
                onCompareTwoTexts = viewModel::compareTwoTextsInLab,
                onClearResults = viewModel::clearLocalAiLabResults,
                onOpenEngineDiagnostics = { navController.navigate(WaveRoutes.ENGINE_DIAGNOSTICS) }
            )
        }

        // Developer Tool 2 — Live Engine & 16KB Compatibility Diagnostics ("حالة محرك التحليل المحلي")
        composable(WaveRoutes.ENGINE_DIAGNOSTICS) {
            EngineDiagnosticsScreen(
                uiState = uiState,
                onBack = { navController.popBackStack() },
                onRunLiveEngineTest = viewModel::runLiveEngineDiagnosticTest,
                onRetryEngineInit = viewModel::retryInitializeLocalEngine,
                onOpenLocalAiLab = { navController.navigate(WaveRoutes.LOCAL_AI_LAB) }
            )
        }

        // Optional Welcome & Privacy Guide (reachable anytime from Settings without gating first launch)
        composable(WaveRoutes.WELCOME) {
            WelcomeScreen(
                onGetStarted = {
                    navController.navigate(WaveRoutes.ONBOARDING_PRIVACY)
                }
            )
        }

        composable(WaveRoutes.ONBOARDING_PRIVACY) {
            OnboardingPrivacyScreen(
                initialMode = uiState.config.preferredMode,
                onContinue = { chosenMode ->
                    viewModel.completeOnboarding(chosenMode)
                    navController.popBackStack(WaveRoutes.READER, inclusive = false)
                }
            )
        }
    }

    // Fast, skippable 1-screen Interest & Restrictions Picker on first launch or from Settings
    if (!uiState.config.hasCompletedInterestSetup || showInterestPickerManually) {
        InterestSetupSheet(
            initialPreferredTopicIds = uiState.config.preferredTopicIds,
            initialBlockedTopicIds = uiState.config.blockedTopicIds,
            onSave = { preferred, blocked ->
                showInterestPickerManually = false
                viewModel.completeInterestSetup(preferred, blocked)
            },
            onSkip = {
                showInterestPickerManually = false
                viewModel.skipInterestSetup()
            }
        )
    }
}
