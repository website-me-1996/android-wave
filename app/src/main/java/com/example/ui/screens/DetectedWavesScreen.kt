package com.example.ui.screens

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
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
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowForward
import androidx.compose.material.icons.automirrored.outlined.KeyboardArrowLeft
import androidx.compose.material.icons.outlined.Waves
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.domain.model.FilteringPhase
import com.example.domain.model.TopicOverride
import com.example.domain.model.TopicWave
import com.example.ui.WaveUiState
import com.example.ui.components.CalmStateCard
import com.example.ui.components.WavePhaseBadge
import com.example.ui.components.exposureRateDescription

private enum class WaveListFilter(val arabicLabel: String) {
    ALL("الكل"),
    ACTIVE("نشطة"),
    EXCLUDED("مستثناة"),
    ENDED("انتهت")
}

/**
 * Screen 05 — Detected Waves & Topics (الموجات المكتشفة)
 * Light, rapidly scannable topic list without heavy charts.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun DetectedWavesScreen(
    uiState: WaveUiState,
    onBack: () -> Unit,
    onSelectWave: (String) -> Unit,
    onStartBrowsing: () -> Unit,
    modifier: Modifier = Modifier
) {
    var selectedFilter by rememberSaveable { mutableStateOf(WaveListFilter.ALL) }

    val filteredWaves = uiState.waves.filter { wave ->
        when (selectedFilter) {
            WaveListFilter.ALL -> true
            WaveListFilter.ACTIVE ->
                (wave.phase == FilteringPhase.REDUCED || wave.phase == FilteringPhase.LIMITED) &&
                    wave.overrideState == TopicOverride.NONE
            WaveListFilter.EXCLUDED -> wave.overrideState == TopicOverride.EXCLUDED
            WaveListFilter.ENDED -> wave.isEnded && wave.phase == FilteringPhase.NORMAL
        }
    }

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
                        modifier = Modifier.testTag("waves_back_button")
                    ) {
                        Icon(
                            imageVector = Icons.AutoMirrored.Outlined.ArrowForward,
                            contentDescription = "رجوع"
                        )
                    }
                },
                title = {
                    Text(
                        text = "الموجات المكتشفة",
                        style = MaterialTheme.typography.titleLarge
                    )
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
            contentPadding = PaddingValues(horizontal = 20.dp, vertical = 18.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            item {
                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text(
                        text = "الموجات المكتشفة",
                        style = MaterialTheme.typography.headlineMedium,
                        color = MaterialTheme.colorScheme.onBackground
                    )
                    Text(
                        text = "الموضوعات التي رصدها التحليل المحلي تلقائيًا مع حالة كل موجة بشكل مستقل.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }

            item {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    WaveListFilter.entries.forEach { filter ->
                        FilterChip(
                            selected = selectedFilter == filter,
                            onClick = { selectedFilter = filter },
                            label = {
                                Text(
                                    text = filter.arabicLabel,
                                    style = MaterialTheme.typography.labelMedium
                                )
                            },
                            modifier = Modifier.testTag("waves_filter_${filter.name.lowercase()}")
                        )
                    }
                }
            }

            if (filteredWaves.isEmpty()) {
                item {
                    CalmStateCard(
                        icon = Icons.Outlined.Waves,
                        title = if (selectedFilter == WaveListFilter.ALL) {
                            "لا توجد موجات متكررة حاليًا"
                        } else {
                            "لا توجد موضوعات في هذا التصنيف"
                        },
                        description = "يكتشف موجة الموجات الجديدة تلقائيًا أثناء التصفح دون الحاجة لتحديد كلمات مفتاحية مسبقًا.",
                        actionLabel = if (selectedFilter == WaveListFilter.ALL) "فتح التصفح المفلتر" else null,
                        onAction = if (selectedFilter == WaveListFilter.ALL) onStartBrowsing else null
                    )
                }
            } else {
                items(
                    items = filteredWaves,
                    key = { it.id }
                ) { wave ->
                    DetectedWaveListCard(
                        wave = wave,
                        defaultCooldownMinutes = uiState.config.limitedCooldownMinutes,
                        onClick = { onSelectWave(wave.id) }
                    )
                }
            }

            item { Spacer(modifier = Modifier.height(12.dp)) }
        }
        }
    }
}

@Composable
private fun DetectedWaveListCard(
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
            .testTag("detected_wave_item_${wave.id}")
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(16.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Column(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Text(
                        text = wave.title,
                        style = MaterialTheme.typography.titleMedium,
                        color = MaterialTheme.colorScheme.onSurface,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f, fill = false)
                    )
                    WavePhaseBadge(
                        phase = wave.phase,
                        isEnded = wave.isEnded,
                        overrideState = wave.overrideState
                    )
                }

                Text(
                    text = "${wave.similarPostCount} منشورات متشابهة • ${wave.exposureRateDescription(defaultCooldownMinutes)}",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }

            Spacer(modifier = Modifier.width(8.dp))

            Icon(
                imageVector = Icons.AutoMirrored.Outlined.KeyboardArrowLeft,
                contentDescription = "عرض تفاصيل الموجة",
                tint = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
    }
}
