package com.example.ui.screens

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowForward
import androidx.compose.material.icons.automirrored.outlined.KeyboardArrowLeft
import androidx.compose.material.icons.outlined.AutoAwesome
import androidx.compose.material.icons.outlined.BatterySaver
import androidx.compose.material.icons.outlined.DarkMode
import androidx.compose.material.icons.outlined.HourglassTop
import androidx.compose.material.icons.outlined.Layers
import androidx.compose.material.icons.outlined.LightMode
import androidx.compose.material.icons.outlined.PauseCircleOutline
import androidx.compose.material.icons.outlined.PlayArrow
import androidx.compose.material.icons.outlined.Shield
import androidx.compose.material.icons.outlined.Waves
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedCard
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.R
import com.example.domain.model.ThemePreference
import com.example.domain.model.TopicWave
import com.example.ui.WaveUiState
import com.example.ui.components.AnimatedRepetitionWave
import com.example.ui.components.CalmStateCard
import com.example.ui.components.WaveLogoMark
import com.example.ui.components.WavePhaseBadge
import com.example.ui.components.exposureRateDescription

/**
 * Screen 03 — Home Dashboard & Filtering Status (الصفحة الرئيسية)
 * Calm, spacious, uncluttered hub centered on filtering status and primary browsing entry.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun HomeDashboardScreen(
    uiState: WaveUiState,
    onBack: () -> Unit,
    onToggleFiltering: (Boolean) -> Unit,
    onStartBrowsing: () -> Unit,
    onOpenAssistantMode: () -> Unit,
    onOpenWaveDetail: (String) -> Unit,
    onOpenAllWaves: () -> Unit,
    onOpenPrivacyEngine: () -> Unit,
    onCycleTheme: () -> Unit,
    modifier: Modifier = Modifier
) {
    val isDarkIcon = uiState.config.themePreference == ThemePreference.DARK

    Scaffold(
        modifier = modifier.fillMaxSize(),
        containerColor = MaterialTheme.colorScheme.background,
        topBar = {
            TopAppBar(
                colors = TopAppBarDefaults.topAppBarColors(
                    containerColor = MaterialTheme.colorScheme.surface
                ),
                navigationIcon = {
                    IconButton(
                        onClick = onBack,
                        modifier = Modifier.testTag("dashboard_back_button")
                    ) {
                        Icon(
                            imageVector = Icons.AutoMirrored.Outlined.ArrowForward,
                            contentDescription = "رجوع"
                        )
                    }
                },
                title = {
                    Text(
                        text = "لوحة المتابعة والإحصائيات",
                        style = MaterialTheme.typography.titleLarge
                    )
                },
                actions = {
                    IconButton(
                        onClick = onOpenPrivacyEngine,
                        modifier = Modifier.testTag("home_privacy_button")
                    ) {
                        Icon(
                            imageVector = Icons.Outlined.Shield,
                            contentDescription = "الخصوصية والمحرك المحلي",
                            tint = MaterialTheme.colorScheme.primary
                        )
                    }
                    IconButton(
                        onClick = onCycleTheme,
                        modifier = Modifier.testTag("home_theme_toggle_button")
                    ) {
                        Icon(
                            imageVector = if (isDarkIcon) Icons.Outlined.LightMode else Icons.Outlined.DarkMode,
                            contentDescription = "تبديل المظهر الفاتح والداكن",
                            tint = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
            )
        }
    ) { innerPadding ->
        Box(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding),
            contentAlignment = Alignment.TopCenter
        ) {
        LazyColumn(
            modifier = Modifier
                .fillMaxSize()
                .widthIn(max = 640.dp),
            contentPadding = PaddingValues(horizontal = 20.dp, vertical = 16.dp),
            verticalArrangement = Arrangement.spacedBy(18.dp)
        ) {
            // 1. Compact Brand Header
            item {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    WaveLogoMark(size = 40.dp)
                    Column {
                        Text(
                            text = stringResource(R.string.app_name),
                            style = MaterialTheme.typography.titleLarge,
                            color = MaterialTheme.colorScheme.onBackground
                        )
                        Text(
                            text = stringResource(R.string.app_tagline),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
            }

            // Special State: Preparing Local Engine
            if (uiState.engineStatus.isPreparing) {
                item {
                    CalmStateCard(
                        icon = Icons.Outlined.HourglassTop,
                        title = stringResource(R.string.status_engine_preparing),
                        description = "يتم التحقق من محرك التحليل المحلي على جهازك الآن. يمكنك الاستمرار في التصفح بشكل طبيعي."
                    )
                }
            }

            // Special State: Mid-range / Low RAM Device Notice
            if (uiState.engineStatus.performanceConstrained || uiState.config.lowPowerMode) {
                item {
                    CalmStateCard(
                        icon = Icons.Outlined.BatterySaver,
                        title = "وضع الأداء المتوازن مفعّل",
                        description = "يعمل التحليل المحلي بذاكرة محدودة ووتيرة هادئة للحفاظ على سلاسة الجهاز وعمر البطارية."
                    )
                }
            }

            // 2. Hero Filtering Status + Animated Wave + Primary CTA
            item {
                Card(
                    shape = RoundedCornerShape(26.dp),
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(
                        modifier = Modifier.padding(20.dp),
                        verticalArrangement = Arrangement.spacedBy(16.dp)
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = if (uiState.config.filteringEnabled) {
                                        stringResource(R.string.status_filtering_active)
                                    } else {
                                        stringResource(R.string.status_filtering_paused)
                                    },
                                    style = MaterialTheme.typography.titleLarge,
                                    color = MaterialTheme.colorScheme.onSurface
                                )
                                Text(
                                    text = if (uiState.config.filteringEnabled) {
                                        "التحليل المحلي الذكي يعمل بصمت على جهازك"
                                    } else {
                                        "جميع المنشورات تظهر الآن دون أي طي أو فلترة"
                                    },
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                            Spacer(modifier = Modifier.width(12.dp))
                            Switch(
                                checked = uiState.config.filteringEnabled,
                                onCheckedChange = onToggleFiltering,
                                modifier = Modifier.testTag("home_filtering_switch")
                            )
                        }

                        // Calm Wave Visual reflecting repetition level
                        AnimatedRepetitionWave(
                            intensity = uiState.repetitionIntensity,
                            isActive = uiState.config.filteringEnabled
                        )

                        // Large Primary Action: Start Filtered Browsing
                        Button(
                            onClick = onStartBrowsing,
                            shape = RoundedCornerShape(18.dp),
                            colors = ButtonDefaults.buttonColors(
                                containerColor = MaterialTheme.colorScheme.primary,
                                contentColor = MaterialTheme.colorScheme.onPrimary
                            ),
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(56.dp)
                                .testTag("home_start_browsing_button")
                        ) {
                            Icon(
                                imageVector = Icons.Outlined.PlayArrow,
                                contentDescription = null,
                                modifier = Modifier.size(22.dp)
                            )
                            Spacer(modifier = Modifier.width(8.dp))
                            Text(
                                text = stringResource(R.string.home_start_browsing),
                                style = MaterialTheme.typography.titleMedium
                            )
                        }

                        // Calm Secondary Mode B Entry
                        OutlinedCard(
                            onClick = onOpenAssistantMode,
                            shape = RoundedCornerShape(16.dp),
                            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                            colors = CardDefaults.outlinedCardColors(
                                containerColor = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.45f)
                            ),
                            modifier = Modifier
                                .fillMaxWidth()
                                .testTag("home_open_assistant_button")
                        ) {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = 14.dp, vertical = 12.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.SpaceBetween
                            ) {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                                ) {
                                    Icon(
                                        imageVector = Icons.Outlined.Layers,
                                        contentDescription = null,
                                        tint = MaterialTheme.colorScheme.primary,
                                        modifier = Modifier.size(20.dp)
                                    )
                                    Column {
                                        Text(
                                            text = stringResource(R.string.home_open_assistant),
                                            style = MaterialTheme.typography.titleSmall,
                                            color = MaterialTheme.colorScheme.onSurface
                                        )
                                        Text(
                                            text = "إشارة هادئة أثناء استخدام فيسبوك الرسمي بموافقتك",
                                            style = MaterialTheme.typography.bodySmall,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant
                                        )
                                    }
                                }
                                Icon(
                                    imageVector = Icons.AutoMirrored.Outlined.KeyboardArrowLeft,
                                    contentDescription = "فتح الوضع المساعد",
                                    tint = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                        }
                    }
                }
            }

            // Special State: Paused banner
            if (!uiState.config.filteringEnabled) {
                item {
                    CalmStateCard(
                        icon = Icons.Outlined.PauseCircleOutline,
                        title = "الفلترة متوقفة مؤقتًا",
                        description = "يمكنك إعادة تشغيلها في أي لحظة من المفتاح أعلاه لمتابعة تنويع التصفح بهدوء.",
                        actionLabel = "إعادة التفعيل",
                        onAction = { onToggleFiltering(true) }
                    )
                }
            }

            // 3. Compact Calm 3-Metric Summary (no cluttered dashboard charts)
            item {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    CompactSummaryPill(
                        value = uiState.analyzedPostsCount.toString(),
                        label = "منشورًا تم تحليله",
                        modifier = Modifier.weight(1f)
                    )
                    CompactSummaryPill(
                        value = uiState.collapsedPostsCount.toString(),
                        label = "متشابهًا تم تقليله",
                        modifier = Modifier.weight(1f)
                    )
                    CompactSummaryPill(
                        value = uiState.activeWavesCount.toString(),
                        label = when (uiState.activeWavesCount) {
                            1 -> "موجة نشطة"
                            2 -> "موجتان نشطتان"
                            else -> "موجات نشطة"
                        },
                        modifier = Modifier.weight(1f)
                    )
                }
            }

            // 4. Current Waves Section
            item {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Text(
                        text = stringResource(R.string.home_current_waves),
                        style = MaterialTheme.typography.titleLarge,
                        color = MaterialTheme.colorScheme.onBackground
                    )
                    if (uiState.waves.isNotEmpty()) {
                        TextButton(onClick = onOpenAllWaves) {
                            Text(
                                text = "عرض الكل",
                                style = MaterialTheme.typography.labelLarge
                            )
                        }
                    }
                }
            }

            if (uiState.waves.isEmpty()) {
                item {
                    CalmStateCard(
                        icon = Icons.Outlined.Waves,
                        title = stringResource(R.string.home_no_waves_title),
                        description = stringResource(R.string.home_no_waves_desc),
                        actionLabel = "جرّب التصفح المفلتر",
                        onAction = onStartBrowsing
                    )
                }
            } else {
                items(
                    items = uiState.waves.take(3),
                    key = { it.id }
                ) { wave ->
                    HomeWaveSummaryCard(
                        wave = wave,
                        defaultCooldownMinutes = uiState.config.limitedCooldownMinutes,
                        onClick = { onOpenWaveDetail(wave.id) }
                    )
                }
            }

            item { Spacer(modifier = Modifier.height(12.dp)) }
        }
        }
    }
}

@Composable
private fun CompactSummaryPill(
    value: String,
    label: String,
    modifier: Modifier = Modifier
) {
    Surface(
        modifier = modifier,
        shape = RoundedCornerShape(18.dp),
        color = MaterialTheme.colorScheme.surface,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)
    ) {
        Column(
            modifier = Modifier.padding(horizontal = 12.dp, vertical = 14.dp),
            verticalArrangement = Arrangement.spacedBy(2.dp)
        ) {
            Text(
                text = value,
                style = MaterialTheme.typography.headlineSmall,
                color = MaterialTheme.colorScheme.primary
            )
            Text(
                text = label,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}

@Composable
private fun HomeWaveSummaryCard(
    wave: TopicWave,
    defaultCooldownMinutes: Int,
    onClick: () -> Unit
) {
    Card(
        shape = RoundedCornerShape(20.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick)
            .testTag("home_wave_card_${wave.id}")
    ) {
        Column(
            modifier = Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Text(
                    text = wave.title,
                    style = MaterialTheme.typography.titleMedium,
                    color = MaterialTheme.colorScheme.onSurface,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f)
                )
                Spacer(modifier = Modifier.width(8.dp))
                WavePhaseBadge(
                    phase = wave.phase,
                    isEnded = wave.isEnded,
                    overrideState = wave.overrideState
                )
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = "${wave.similarPostCount} منشورات متشابهة",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Text(
                    text = wave.exposureRateDescription(defaultCooldownMinutes),
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.primary
                )
            }
        }
    }
}
