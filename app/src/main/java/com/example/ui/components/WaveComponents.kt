package com.example.ui.components

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.ExpandLess
import androidx.compose.material.icons.outlined.ExpandMore
import androidx.compose.material.icons.outlined.Info
import androidx.compose.material.icons.outlined.Layers
import androidx.compose.material.icons.outlined.PauseCircleOutline
import androidx.compose.material.icons.outlined.Tune
import androidx.compose.material.icons.outlined.Visibility
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.example.domain.model.FilteringPhase
import com.example.domain.model.FloatingAssistantState
import com.example.domain.model.TopicOverride
import com.example.domain.model.TopicWave
import kotlin.math.PI
import kotlin.math.sin

/**
 * Custom serene interlocking waves brand emblem drawn cleanly in Compose Canvas.
 */
@Composable
fun WaveLogoMark(
    modifier: Modifier = Modifier,
    size: Dp = 40.dp,
    tint: Color = MaterialTheme.colorScheme.primary
) {
    val accent = MaterialTheme.colorScheme.primaryContainer
    Box(
        modifier = modifier
            .size(size)
            .clip(RoundedCornerShape(size * 0.3f))
            .background(accent),
        contentAlignment = Alignment.Center
    ) {
        Canvas(modifier = Modifier.size(size * 0.68f)) {
            val w = this.size.width
            val h = this.size.height

            val path1 = Path().apply {
                moveTo(0f, h * 0.42f)
                cubicTo(w * 0.28f, h * 0.14f, w * 0.54f, h * 0.70f, w, h * 0.36f)
            }
            val path2 = Path().apply {
                moveTo(0f, h * 0.68f)
                cubicTo(w * 0.30f, h * 0.42f, w * 0.56f, h * 0.92f, w, h * 0.62f)
            }

            drawPath(
                path = path1,
                color = tint,
                style = Stroke(width = w * 0.13f, cap = StrokeCap.Round)
            )
            drawPath(
                path = path2,
                color = tint.copy(alpha = 0.52f),
                style = Stroke(width = w * 0.11f, cap = StrokeCap.Round)
            )
        }
    }
}

/**
 * Serene animated waveform visually conveying current feed repetition density
 * without charts clutter or alarming red cues.
 */
@Composable
fun AnimatedRepetitionWave(
    intensity: Float,
    isActive: Boolean,
    modifier: Modifier = Modifier
) {
    val primary = MaterialTheme.colorScheme.primary
    val secondary = MaterialTheme.colorScheme.secondary
    val container = MaterialTheme.colorScheme.primaryContainer

    val transition = rememberInfiniteTransition(label = "wave_motion")
    val phaseShift by transition.animateFloat(
        initialValue = 0f,
        targetValue = (2f * PI).toFloat(),
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = if (isActive) 5200 else 11000, easing = LinearEasing),
            repeatMode = RepeatMode.Restart
        ),
        label = "wave_phase"
    )

    val clampedIntensity = if (isActive) intensity.coerceIn(0.14f, 0.95f) else 0.08f

    Canvas(
        modifier = modifier
            .fillMaxWidth()
            .height(92.dp)
            .clip(RoundedCornerShape(20.dp))
            .background(
                Brush.verticalGradient(
                    colors = listOf(
                        container.copy(alpha = 0.55f),
                        container.copy(alpha = 0.15f)
                    )
                )
            )
    ) {
        val w = size.width
        val h = size.height
        val centerY = h * 0.54f

        fun drawSineLayer(
            amplitudeFactor: Float,
            frequency: Float,
            offset: Float,
            strokeWidth: Float,
            color: Color
        ) {
            val path = Path()
            val amp = h * amplitudeFactor * (0.28f + clampedIntensity * 0.72f)
            val steps = 64
            for (i in 0..steps) {
                val x = (i.toFloat() / steps) * w
                val normX = i.toFloat() / steps
                // Smooth envelope tapering at edges for calm organic shape
                val envelope = sin(normX * PI).toFloat()
                val y = centerY + sin(normX * frequency * 2f * PI + phaseShift + offset).toFloat() * amp * envelope
                if (i == 0) path.moveTo(x, y) else path.lineTo(x, y)
            }
            drawPath(
                path = path,
                color = color,
                style = Stroke(width = strokeWidth, cap = StrokeCap.Round)
            )
        }

        drawSineLayer(
            amplitudeFactor = 0.30f,
            frequency = 1.6f + clampedIntensity * 0.9f,
            offset = 0f,
            strokeWidth = 5.5f,
            color = if (isActive) primary else secondary.copy(alpha = 0.45f)
        )
        drawSineLayer(
            amplitudeFactor = 0.22f,
            frequency = 1.25f + clampedIntensity * 0.5f,
            offset = 1.3f,
            strokeWidth = 3.5f,
            color = (if (isActive) primary else secondary).copy(alpha = 0.36f)
        )
        drawSineLayer(
            amplitudeFactor = 0.14f,
            frequency = 2.0f,
            offset = 2.4f,
            strokeWidth = 2.2f,
            color = primary.copy(alpha = 0.20f)
        )
    }
}

/**
 * Arabic display label & calm tonal badge for each wave phase.
 */
fun FilteringPhase.arabicLabel(isEnded: Boolean = false): String = when {
    isEnded && this == FilteringPhase.NORMAL -> "انتهت الموجة"
    this == FilteringPhase.NORMAL -> "تصفح طبيعي"
    this == FilteringPhase.REDUCED -> "تقليل تدريجي"
    this == FilteringPhase.LIMITED -> "تعرض محدود"
    else -> "التعافي التدريجي"
}

fun TopicWave.exposureRateDescription(defaultCooldownMinutes: Int): String {
    if (overrideState == TopicOverride.EXCLUDED) return "مستثنى من الفلترة"
    if (overrideState == TopicOverride.TEMPORARILY_ALLOWED) return "مسموح مؤقتًا"
    return when {
        isEnded && phase == FilteringPhase.NORMAL -> "معدل الظهور الطبيعي"
        phase == FilteringPhase.NORMAL -> "يعرض بشكل طبيعي"
        phase == FilteringPhase.REDUCED -> "تقليل نحو ثلثي التكرار مؤقتًا"
        phase == FilteringPhase.LIMITED -> "منشور واحد كل ${effectiveCooldownMinutes(defaultCooldownMinutes)} دقيقة"
        else -> "عودة تدريجية للمعدل الطبيعي"
    }
}

@Composable
fun WavePhaseBadge(
    phase: FilteringPhase,
    isEnded: Boolean = false,
    overrideState: TopicOverride = TopicOverride.NONE,
    modifier: Modifier = Modifier
) {
    val label = when (overrideState) {
        TopicOverride.EXCLUDED -> "مستثنى"
        TopicOverride.TEMPORARILY_ALLOWED -> "مسموح مؤقتًا"
        TopicOverride.NONE -> phase.arabicLabel(isEnded)
    }

    val (bg, fg) = when {
        overrideState != TopicOverride.NONE -> MaterialTheme.colorScheme.secondaryContainer to MaterialTheme.colorScheme.onSecondaryContainer
        phase == FilteringPhase.LIMITED -> MaterialTheme.colorScheme.primaryContainer to MaterialTheme.colorScheme.onPrimaryContainer
        phase == FilteringPhase.REDUCED -> MaterialTheme.colorScheme.tertiaryContainer to MaterialTheme.colorScheme.onTertiaryContainer
        else -> MaterialTheme.colorScheme.surfaceVariant to MaterialTheme.colorScheme.onSurfaceVariant
    }

    Surface(
        modifier = modifier,
        shape = RoundedCornerShape(50),
        color = bg
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.labelMedium,
            color = fg,
            modifier = Modifier.padding(horizontal = 12.dp, vertical = 5.dp)
        )
    }
}

/**
 * Calm inline collapsed-wave card replacing repetitive posts inside Screen 04 (Filtered Browsing).
 * Never uses intrusive popups or removes user access.
 */
@Composable
fun CollapsedWaveBannerCard(
    topicTitle: String,
    collapsedCount: Int,
    isExpanded: Boolean,
    onToggleExpand: () -> Unit,
    onAllowTemporarily: () -> Unit,
    modifier: Modifier = Modifier,
    expandedContent: @Composable () -> Unit
) {
    Card(
        modifier = modifier.fillMaxWidth(),
        shape = RoundedCornerShape(18.dp),
        colors = CardDefaults.cardColors(
            containerColor = MaterialTheme.colorScheme.surface
        ),
        border = BorderStroke(1.5.dp, MaterialTheme.colorScheme.secondary.copy(alpha = 0.65f))
    ) {
        Column(modifier = Modifier.padding(14.dp)) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Box(
                    modifier = Modifier
                        .size(34.dp)
                        .clip(CircleShape)
                        .background(MaterialTheme.colorScheme.surface),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        imageVector = Icons.Outlined.Layers,
                        contentDescription = "مجموعة منشورات مطوية",
                        tint = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.size(18.dp)
                    )
                }

                Column(modifier = Modifier.weight(1f)) {
                    val countPhrase = when (collapsedCount) {
                        1 -> "تم طي منشور متشابه عن"
                        2 -> "تم طي منشورين متشابهين عن"
                        in 3..10 -> "تم طي $collapsedCount منشورات متشابهة عن"
                        else -> "تم طي $collapsedCount منشورًا متشابهًا عن"
                    }
                    Text(
                        text = "$countPhrase $topicTitle",
                        style = MaterialTheme.typography.titleSmall,
                        color = MaterialTheme.colorScheme.onSurface,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis
                    )
                    Text(
                        text = "لتنويع التصفح — يمكنك عرضها أو السماح بالموضوع في أي وقت",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }

            Spacer(modifier = Modifier.height(10.dp))

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                OutlinedButton(
                    onClick = onToggleExpand,
                    shape = RoundedCornerShape(12.dp),
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.4f)),
                    colors = ButtonDefaults.outlinedButtonColors(
                        containerColor = MaterialTheme.colorScheme.surface,
                        contentColor = MaterialTheme.colorScheme.primary
                    ),
                    modifier = Modifier.testTag("toggle_collapsed_content_button")
                ) {
                    Icon(
                        imageVector = if (isExpanded) Icons.Outlined.ExpandLess else Icons.Outlined.ExpandMore,
                        contentDescription = null,
                        modifier = Modifier.size(18.dp)
                    )
                    Spacer(modifier = Modifier.width(6.dp))
                    Text(
                        text = if (isExpanded) "إخفاء المحتوى" else "عرض المحتوى",
                        style = MaterialTheme.typography.labelMedium
                    )
                }

                TextButton(
                    onClick = onAllowTemporarily,
                    modifier = Modifier.testTag("allow_topic_temporarily_button")
                ) {
                    Text(
                        text = "السماح بهذا الموضوع مؤقتًا",
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }

            AnimatedVisibility(
                visible = isExpanded,
                enter = fadeIn() + expandVertically(),
                exit = fadeOut() + shrinkVertically()
            ) {
                Column(
                    modifier = Modifier.padding(top = 12.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    expandedContent()
                }
            }
        }
    }
}

/**
 * Interactive preview of Screen 07's non-intrusive Floating Assistant Element.
 */
@Composable
fun FloatingAssistantPreviewWidget(
    state: FloatingAssistantState,
    onToggleExpand: () -> Unit,
    onDetails: (String) -> Unit,
    onDismiss: () -> Unit,
    onPauseTemporarily: () -> Unit,
    modifier: Modifier = Modifier
) {
    Column(
        modifier = modifier.fillMaxWidth(),
        horizontalAlignment = Alignment.Start
    ) {
        if (!state.isAlertExpanded || state.detectedTopicTitle.isNullOrBlank()) {
            // Compact Wave-icon-only indicator during normal state
            Surface(
                shape = CircleShape,
                color = if (state.isPausedTemporarily) {
                    MaterialTheme.colorScheme.secondary
                } else {
                    MaterialTheme.colorScheme.primary
                },
                shadowElevation = 6.dp,
                border = BorderStroke(2.dp, MaterialTheme.colorScheme.primaryContainer),
                modifier = Modifier
                    .size(52.dp)
                    .clickable(onClick = onToggleExpand)
                    .testTag("floating_assistant_bubble")
            ) {
                Box(contentAlignment = Alignment.Center) {
                    WaveLogoMark(
                        size = 36.dp,
                        tint = MaterialTheme.colorScheme.onPrimary
                    )
                }
            }
        } else {
            // Gently expanded floating card when a wave is detected
            Card(
                shape = RoundedCornerShape(20.dp),
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                elevation = CardDefaults.cardElevation(defaultElevation = 6.dp),
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("floating_assistant_expanded_card")
            ) {
                Column(modifier = Modifier.padding(16.dp)) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        WaveLogoMark(size = 34.dp)
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = "موجة متكررة: ${state.detectedTopicTitle}",
                                style = MaterialTheme.typography.titleSmall,
                                color = MaterialTheme.colorScheme.onSurface
                            )
                            Text(
                                text = "إشارة مساعدة محلية فقط — لا يتم تعديل منشورات التطبيق الرسمي",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }

                    Spacer(modifier = Modifier.height(12.dp))

                    Row(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Surface(
                            shape = RoundedCornerShape(12.dp),
                            color = MaterialTheme.colorScheme.primary,
                            modifier = Modifier
                                .clickable {
                                    state.detectedTopicId?.let(onDetails)
                                }
                                .testTag("floating_details_action")
                        ) {
                            Text(
                                text = "تفاصيل",
                                style = MaterialTheme.typography.labelMedium,
                                color = MaterialTheme.colorScheme.onPrimary,
                                modifier = Modifier.padding(horizontal = 14.dp, vertical = 8.dp)
                            )
                        }
                        Surface(
                            shape = RoundedCornerShape(12.dp),
                            color = MaterialTheme.colorScheme.primaryContainer,
                            modifier = Modifier
                                .clickable(onClick = onDismiss)
                                .testTag("floating_dismiss_action")
                        ) {
                            Text(
                                text = "تجاهل",
                                style = MaterialTheme.typography.labelMedium,
                                color = MaterialTheme.colorScheme.onPrimaryContainer,
                                modifier = Modifier.padding(horizontal = 14.dp, vertical = 8.dp)
                            )
                        }
                        Surface(
                            shape = RoundedCornerShape(12.dp),
                            color = MaterialTheme.colorScheme.surfaceVariant,
                            modifier = Modifier
                                .clickable(onClick = onPauseTemporarily)
                                .testTag("floating_pause_action")
                        ) {
                            Text(
                                text = "إيقاف المساعدة مؤقتًا",
                                style = MaterialTheme.typography.labelMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp)
                            )
                        }
                    }
                }
            }
        }
    }
}

/**
 * Calm state card used across special UI states (empty, preparing, paused, permission denied, session ended, low performance, error).
 */
@Composable
fun CalmStateCard(
    icon: ImageVector,
    title: String,
    description: String,
    actionLabel: String? = null,
    onAction: (() -> Unit)? = null,
    isTechnicalWarning: Boolean = false,
    modifier: Modifier = Modifier
) {
    val containerColor = if (isTechnicalWarning) {
        MaterialTheme.colorScheme.errorContainer.copy(alpha = 0.55f)
    } else {
        MaterialTheme.colorScheme.surface
    }
    val iconTint = if (isTechnicalWarning) {
        MaterialTheme.colorScheme.error
    } else {
        MaterialTheme.colorScheme.primary
    }

    Card(
        modifier = modifier.fillMaxWidth(),
        shape = RoundedCornerShape(20.dp),
        colors = CardDefaults.cardColors(containerColor = containerColor),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)
    ) {
        Column(
            modifier = Modifier.padding(18.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Icon(
                    imageVector = icon,
                    contentDescription = title,
                    tint = iconTint,
                    modifier = Modifier.size(22.dp)
                )
                Text(
                    text = title,
                    style = MaterialTheme.typography.titleMedium,
                    color = MaterialTheme.colorScheme.onSurface
                )
            }
            Text(
                text = description,
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            if (actionLabel != null && onAction != null) {
                Spacer(modifier = Modifier.height(2.dp))
                OutlinedButton(
                    onClick = onAction,
                    shape = RoundedCornerShape(12.dp),
                    border = BorderStroke(1.dp, iconTint.copy(alpha = 0.5f))
                ) {
                    Text(
                        text = actionLabel,
                        style = MaterialTheme.typography.labelLarge,
                        color = iconTint
                    )
                }
            }
        }
    }
}
