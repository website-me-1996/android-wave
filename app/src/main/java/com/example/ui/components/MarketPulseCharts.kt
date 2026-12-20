package com.example.ui.components

import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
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
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.domain.model.DailyBrowsingPoint
import com.example.domain.model.GrowingInterestItem

/**
 * Native Jetpack Compose Canvas dual-bar chart comparing daily unique Browsed vs. Filtered posts
 * across the last 7 days with spring entrance motion, RTL-friendly layout, and day-tap details.
 */
@Composable
fun WeeklyBrowsingCanvasChart(
    points: List<DailyBrowsingPoint>,
    modifier: Modifier = Modifier
) {
    val safePoints = if (points.isEmpty()) {
        listOf(
            DailyBrowsingPoint("0", "سبت", 0, 0),
            DailyBrowsingPoint("1", "أحد", 0, 0),
            DailyBrowsingPoint("2", "إثنين", 0, 0),
            DailyBrowsingPoint("3", "ثلاثاء", 0, 0),
            DailyBrowsingPoint("4", "أربعاء", 0, 0),
            DailyBrowsingPoint("5", "خميس", 0, 0),
            DailyBrowsingPoint("6", "جمعة", 0, 0)
        )
    } else {
        points
    }

    var selectedIndex by remember(safePoints) {
        val lastActive = safePoints.indexOfLast { it.browsedCount > 0 }
        mutableIntStateOf(if (lastActive >= 0) lastActive else safePoints.lastIndex)
    }
    var animatedIn by remember { mutableStateOf(false) }
    LaunchedEffect(safePoints) { animatedIn = true }

    val progress by animateFloatAsState(
        targetValue = if (animatedIn) 1f else 0f,
        animationSpec = spring(
            dampingRatio = Spring.DampingRatioNoBouncy,
            stiffness = Spring.StiffnessMediumLow
        ),
        label = "weekly_chart_reveal"
    )

    val maxVal = safePoints.maxOfOrNull { maxOf(it.browsedCount, it.filteredCount) }?.coerceAtLeast(1) ?: 1
    val selected = safePoints.getOrNull(selectedIndex) ?: safePoints.last()
    val calmRatio = if (selected.browsedCount > 0) {
        ((selected.filteredCount * 100f) / selected.browsedCount).toInt()
    } else {
        0
    }

    val browsedColor = MaterialTheme.colorScheme.primary
    val filteredColor = MaterialTheme.colorScheme.secondary
    val gridColor = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.45f)
    val selectedBg = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.22f)

    Surface(
        modifier = modifier
            .fillMaxWidth()
            .testTag("weekly_browsing_chart"),
        shape = RoundedCornerShape(18.dp),
        color = MaterialTheme.colorScheme.surfaceContainerLow,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.55f))
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    Text(
                        text = "المحتوى المتصفَّح مقابل المُفلتر",
                        style = MaterialTheme.typography.titleMedium,
                        color = MaterialTheme.colorScheme.onSurface
                    )
                    Text(
                        text = "آخر 7 أيام — اضغط على أي يوم لعرض التفاصيل",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }

            // Legend + Selected Day Summary Pill
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(
                    horizontalArrangement = Arrangement.spacedBy(14.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        Box(
                            modifier = Modifier
                                .size(9.dp)
                                .clip(CircleShape)
                                .background(browsedColor)
                        )
                        Text(
                            text = "متصفَّح",
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        Box(
                            modifier = Modifier
                                .size(9.dp)
                                .clip(CircleShape)
                                .background(filteredColor)
                        )
                        Text(
                            text = "مُفلتر",
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }

                Surface(
                    shape = RoundedCornerShape(10.dp),
                    color = MaterialTheme.colorScheme.surface,
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f))
                ) {
                    Text(
                        text = "${selected.dayLabelArabic}: ${selected.browsedCount} متصفَّح • ${selected.filteredCount} مُفلتر ($calmRatio%)",
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onSurface,
                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp)
                    )
                }
            }

            // Canvas Bars
            Canvas(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(156.dp)
            ) {
                val count = safePoints.size
                if (count == 0) return@Canvas
                val topPad = 12.dp.toPx()
                val bottomPad = 6.dp.toPx()
                val chartHeight = (size.height - topPad - bottomPad).coerceAtLeast(24f)
                val dashEffect = PathEffect.dashPathEffect(floatArrayOf(8f, 8f), 0f)

                // 3 dashed horizontal guide lines
                for (step in 0..2) {
                    val y = topPad + chartHeight * (step / 2f)
                    drawLine(
                        color = gridColor,
                        start = Offset(0f, y),
                        end = Offset(size.width, y),
                        strokeWidth = 1.dp.toPx(),
                        pathEffect = dashEffect
                    )
                }

                val slotWidth = size.width / count.toFloat()
                val barWidth = (slotWidth * 0.25f).coerceIn(8.dp.toPx(), 18.dp.toPx())
                val gapBetweenBars = 4.dp.toPx()
                val corner = CornerRadius(6.dp.toPx(), 6.dp.toPx())

                safePoints.forEachIndexed { idx, point ->
                    val slotLeft = idx * slotWidth
                    val slotCenter = slotLeft + slotWidth / 2f

                    if (idx == selectedIndex) {
                        drawRoundRect(
                            color = selectedBg,
                            topLeft = Offset(slotLeft + 3.dp.toPx(), 2.dp.toPx()),
                            size = Size(slotWidth - 6.dp.toPx(), size.height - 4.dp.toPx()),
                            cornerRadius = CornerRadius(10.dp.toPx(), 10.dp.toPx())
                        )
                    }

                    val browsedRatio = (point.browsedCount.toFloat() / maxVal.toFloat()).coerceIn(0f, 1f)
                    val filteredRatio = (point.filteredCount.toFloat() / maxVal.toFloat()).coerceIn(0f, 1f)

                    val browsedHeight = (browsedRatio * chartHeight * progress)
                        .let { h -> if (point.browsedCount > 0) h.coerceAtLeast(6.dp.toPx()) else 2.dp.toPx() }
                    val filteredHeight = (filteredRatio * chartHeight * progress)
                        .let { h -> if (point.filteredCount > 0) h.coerceAtLeast(6.dp.toPx()) else 2.dp.toPx() }

                    val baselineY = topPad + chartHeight

                    drawRoundRect(
                        color = browsedColor,
                        topLeft = Offset(slotCenter - barWidth - gapBetweenBars / 2f, baselineY - browsedHeight),
                        size = Size(barWidth, browsedHeight),
                        cornerRadius = corner
                    )
                    drawRoundRect(
                        color = filteredColor,
                        topLeft = Offset(slotCenter + gapBetweenBars / 2f, baselineY - filteredHeight),
                        size = Size(barWidth, filteredHeight),
                        cornerRadius = corner
                    )
                }
            }

            // Interactive Day Labels Row
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                safePoints.forEachIndexed { idx, point ->
                    val isSelected = idx == selectedIndex
                    Box(
                        modifier = Modifier
                            .weight(1f)
                            .clip(RoundedCornerShape(8.dp))
                            .background(
                                if (isSelected) MaterialTheme.colorScheme.primary.copy(alpha = 0.14f)
                                else MaterialTheme.colorScheme.surfaceContainerLow
                            )
                            .clickable { selectedIndex = idx }
                            .padding(vertical = 6.dp)
                            .testTag("weekly_chart_day_$idx"),
                        contentAlignment = Alignment.Center
                    ) {
                        Text(
                            text = point.dayLabelArabic,
                            style = MaterialTheme.typography.labelSmall,
                            fontWeight = if (isSelected) FontWeight.Bold else FontWeight.Medium,
                            color = if (isSelected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1
                        )
                    }
                }
            }
        }
    }
}

/**
 * Animated horizontal growth bar row for "الاهتمامات الأكثر نموًا" matching the Market Pulse layout.
 */
@Composable
fun GrowingInterestBarRow(
    item: GrowingInterestItem,
    maxGrowthForScale: Int,
    modifier: Modifier = Modifier
) {
    var revealed by remember { mutableStateOf(false) }
    LaunchedEffect(item.label, item.growthPercent) { revealed = true }

    val targetFraction = (item.growthPercent.coerceAtLeast(8).toFloat() / maxGrowthForScale.coerceAtLeast(25).toFloat())
        .coerceIn(0.12f, 1f)
    val animatedFraction by animateFloatAsState(
        targetValue = if (revealed) targetFraction else 0f,
        animationSpec = spring(
            dampingRatio = Spring.DampingRatioNoBouncy,
            stiffness = Spring.StiffnessMediumLow
        ),
        label = "growth_bar_${item.categoryId}"
    )

    val growthColor = if (item.growthPercent >= 0) {
        MaterialTheme.colorScheme.primary
    } else {
        MaterialTheme.colorScheme.secondary
    }
    val growthPrefix = if (item.growthPercent >= 0) "+" else ""

    Column(
        modifier = modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(6.dp)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = item.label,
                    style = MaterialTheme.typography.titleSmall,
                    color = MaterialTheme.colorScheme.onSurface,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                val subtitle = buildString {
                    if (!item.subTopicHighlight.isNullOrBlank()) {
                        append(item.subTopicHighlight)
                        append(" • ")
                    }
                    append("${item.currentCount} منشور فريد")
                    if (item.demandCount > 0) {
                        append(" • ${item.demandCount} طلب")
                    }
                }
                Text(
                    text = subtitle,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
            Spacer(modifier = Modifier.width(12.dp))
            Text(
                text = "$growthPrefix${item.growthPercent}%",
                style = MaterialTheme.typography.titleSmall,
                fontWeight = FontWeight.Bold,
                color = growthColor
            )
        }

        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(8.dp)
                .clip(RoundedCornerShape(999.dp))
                .background(MaterialTheme.colorScheme.surfaceContainerHighest)
        ) {
            Box(
                modifier = Modifier
                    .fillMaxWidth(animatedFraction)
                    .height(8.dp)
                    .clip(RoundedCornerShape(999.dp))
                    .background(growthColor)
            )
        }
    }
}
