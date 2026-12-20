package com.example.ui.screens

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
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
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowForward
import androidx.compose.material.icons.outlined.DeleteOutline
import androidx.compose.material.icons.outlined.PlayArrow
import androidx.compose.material.icons.outlined.Science
import androidx.compose.material.icons.outlined.Troubleshoot
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import com.example.domain.model.AnalysisMode
import com.example.domain.model.LocalAiLabResult
import com.example.domain.model.TextPairSimilarityResult
import com.example.ui.WaveUiState
import java.util.Locale

/**
 * Developer Tool 1 — Local AI Lab ("مختبر الذكاء الاصطناعي المحلي").
 *
 * Lets the user transparently test the exact offline ONNX + Arabic rules pipeline
 * without writing test text to disk or transmitting anything externally.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun LocalAiLabScreen(
    uiState: WaveUiState,
    onBack: () -> Unit,
    onRunAnalysis: (rawText: String, sourceName: String?) -> Unit,
    onCompareTwoTexts: (textA: String, textB: String) -> Unit,
    onClearResults: () -> Unit,
    onOpenEngineDiagnostics: () -> Unit
) {
    var rawText by remember { mutableStateOf("") }
    var sourceName by remember { mutableStateOf("") }
    var textA by remember { mutableStateOf("") }
    var textB by remember { mutableStateOf("") }

    val telemetry = uiState.engineTelemetry

    CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Rtl) {
        Scaffold(
            topBar = {
                TopAppBar(
                    title = {
                        Text(
                            text = "مختبر الذكاء الاصطناعي المحلي",
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.SemiBold
                        )
                    },
                    navigationIcon = {
                        IconButton(onClick = onBack) {
                            Icon(
                                imageVector = Icons.AutoMirrored.Outlined.ArrowForward,
                                contentDescription = "رجوع"
                            )
                        }
                    },
                    colors = TopAppBarDefaults.topAppBarColors(
                        containerColor = MaterialTheme.colorScheme.surface
                    )
                )
            }
        ) { innerPadding ->
            LazyColumn(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(innerPadding),
                contentPadding = PaddingValues(16.dp),
                verticalArrangement = Arrangement.spacedBy(14.dp)
            ) {
                // Status header card
                item(key = "lab_status_header") {
                    Surface(
                        shape = RoundedCornerShape(18.dp),
                        color = MaterialTheme.colorScheme.surface,
                        border = BorderStroke(
                            1.dp,
                            if (telemetry.isModelLoaded) {
                                MaterialTheme.colorScheme.primary.copy(alpha = 0.45f)
                            } else {
                                MaterialTheme.colorScheme.secondary.copy(alpha = 0.55f)
                            }
                        ),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Column(
                            modifier = Modifier.padding(14.dp),
                            verticalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                Icon(
                                    imageVector = Icons.Outlined.Science,
                                    contentDescription = null,
                                    tint = if (telemetry.isModelLoaded) {
                                        MaterialTheme.colorScheme.primary
                                    } else {
                                        MaterialTheme.colorScheme.secondary
                                    },
                                    modifier = Modifier.size(20.dp)
                                )
                                Text(
                                    text = "الحالة الحالية: ${telemetry.analysisMode.arabicLabel}",
                                    style = MaterialTheme.typography.titleSmall,
                                    fontWeight = FontWeight.SemiBold,
                                    color = MaterialTheme.colorScheme.onSurface
                                )
                            }
                            Text(
                                text = "تُعالج النصوص محليًا في الذاكرة فقط ولا تُحفظ أو تُرسل لأي خادم خارجي.",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                            TextButton(onClick = onOpenEngineDiagnostics) {
                                Icon(
                                    imageVector = Icons.Outlined.Troubleshoot,
                                    contentDescription = null,
                                    modifier = Modifier.size(18.dp)
                                )
                                Spacer(modifier = Modifier.width(6.dp))
                                Text("عرض حالة المحرك والتشخيص")
                            }
                        }
                    }
                }

                if (uiState.isLabRunning) {
                    item(key = "lab_loading") {
                        LinearProgressIndicator(
                            modifier = Modifier.fillMaxWidth(),
                            color = MaterialTheme.colorScheme.primary
                        )
                    }
                }

                // Single-post analysis section
                item(key = "lab_single_input") {
                    Surface(
                        shape = RoundedCornerShape(18.dp),
                        color = MaterialTheme.colorScheme.surface,
                        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Column(
                            modifier = Modifier.padding(14.dp),
                            verticalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            Text(
                                text = "تحليل منشور تجريبي",
                                style = MaterialTheme.typography.titleSmall,
                                fontWeight = FontWeight.SemiBold
                            )
                            OutlinedTextField(
                                value = rawText,
                                onValueChange = { rawText = it },
                                label = { Text("نص المنشور") },
                                placeholder = { Text("اكتب أو الصق منشورًا عربيًا أو فرانكو لاختبار التحليل...") },
                                minLines = 3,
                                maxLines = 6,
                                modifier = Modifier.fillMaxWidth()
                            )
                            OutlinedTextField(
                                value = sourceName,
                                onValueChange = { sourceName = it },
                                label = { Text("اسم المصدر أو المجموعة (اختياري)") },
                                singleLine = true,
                                modifier = Modifier.fillMaxWidth()
                            )
                            Row(
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Button(
                                    onClick = { onRunAnalysis(rawText, sourceName.ifBlank { null }) },
                                    enabled = !uiState.isLabRunning && rawText.isNotBlank(),
                                    shape = RoundedCornerShape(12.dp),
                                    modifier = Modifier.weight(1f)
                                ) {
                                    Icon(
                                        imageVector = Icons.Outlined.PlayArrow,
                                        contentDescription = null,
                                        modifier = Modifier.size(18.dp)
                                    )
                                    Spacer(modifier = Modifier.width(6.dp))
                                    Text("تحليل محلي الآن")
                                }
                                OutlinedButton(
                                    onClick = onClearResults,
                                    enabled = !uiState.isLabRunning &&
                                        (uiState.labAnalysisResult != null || uiState.labPairSimilarityResult != null),
                                    shape = RoundedCornerShape(12.dp)
                                ) {
                                    Icon(
                                        imageVector = Icons.Outlined.DeleteOutline,
                                        contentDescription = null,
                                        modifier = Modifier.size(18.dp)
                                    )
                                    Spacer(modifier = Modifier.width(4.dp))
                                    Text("مسح النتائج")
                                }
                            }
                        }
                    }
                }

                // Single-post result card
                uiState.labAnalysisResult?.let { result ->
                    item(key = "lab_single_result") {
                        LabAnalysisResultCard(result = result)
                    }
                }

                // Two-text similarity section
                item(key = "lab_pair_input") {
                    Surface(
                        shape = RoundedCornerShape(18.dp),
                        color = MaterialTheme.colorScheme.surface,
                        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Column(
                            modifier = Modifier.padding(14.dp),
                            verticalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            Text(
                                text = "مقارنة التشابه الدلالي بين نصّين",
                                style = MaterialTheme.typography.titleSmall,
                                fontWeight = FontWeight.SemiBold
                            )
                            OutlinedTextField(
                                value = textA,
                                onValueChange = { textA = it },
                                label = { Text("النص الأول") },
                                minLines = 2,
                                maxLines = 4,
                                modifier = Modifier.fillMaxWidth()
                            )
                            OutlinedTextField(
                                value = textB,
                                onValueChange = { textB = it },
                                label = { Text("النص الثاني") },
                                minLines = 2,
                                maxLines = 4,
                                modifier = Modifier.fillMaxWidth()
                            )
                            Button(
                                onClick = { onCompareTwoTexts(textA, textB) },
                                enabled = !uiState.isLabRunning && textA.isNotBlank() && textB.isNotBlank(),
                                shape = RoundedCornerShape(12.dp),
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Text("مقارنة النصين")
                            }
                        }
                    }
                }

                uiState.labPairSimilarityResult?.let { pairResult ->
                    item(key = "lab_pair_result") {
                        PairSimilarityResultCard(result = pairResult)
                    }
                }

                item(key = "lab_bottom_spacer") {
                    Spacer(modifier = Modifier.height(12.dp))
                }
            }
        }
    }
}

@Composable
private fun LabAnalysisResultCard(result: LocalAiLabResult) {
    Surface(
        shape = RoundedCornerShape(18.dp),
        color = MaterialTheme.colorScheme.surface,
        border = BorderStroke(
            1.dp,
            if (result.analysisMode == AnalysisMode.UNAVAILABLE) {
                MaterialTheme.colorScheme.error.copy(alpha = 0.5f)
            } else {
                MaterialTheme.colorScheme.primary.copy(alpha = 0.45f)
            }
        ),
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(
            modifier = Modifier.padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Text(
                text = "نتيجة التحليل المحلي",
                style = MaterialTheme.typography.titleSmall,
                fontWeight = FontWeight.SemiBold
            )
            LabKeyValueRow("الوضع", "${result.analysisMode.arabicLabel} (${result.analysisMode.codeLabel})")
            LabKeyValueRow("النموذج", "${result.modelName} • ${result.modelVersion}")
            LabKeyValueRow("الرموز / الزمن / الأبعاد", "${result.tokenCount} • ${result.inferenceLatencyMs} م.ث • ${result.embeddingDimensions}")
            HorizontalDivider()

            val primaryScore = result.primarySimilarityScore?.let { formatScore(it) } ?: "—"
            LabKeyValueRow("التصنيف الأساسي", "${result.primaryCategoryLabel} ($primaryScore)")
            if (!result.secondaryCategoryLabel.isNullOrBlank()) {
                val secondaryScore = result.secondarySimilarityScore?.let { formatScore(it) } ?: "—"
                LabKeyValueRow("التصنيف الثانوي", "${result.secondaryCategoryLabel} ($secondaryScore)")
            }
            LabKeyValueRow(
                "النية",
                if (result.isNegatedIntent) "${result.intentLabel} (منفية)" else result.intentLabel
            )
            LabKeyValueRow("النبرة", result.sentimentLabel)
            result.extractedEntity?.takeIf { it.isNotBlank() }?.let {
                LabKeyValueRow("الكيان المستخرج", it)
            }
            result.extractedPurpose?.takeIf { it.isNotBlank() }?.let {
                LabKeyValueRow("الغرض", it)
            }
            result.painPointTag?.takeIf { it.isNotBlank() }?.let {
                LabKeyValueRow("نقطة الألم", it)
            }
            result.budgetAmountEgp?.let {
                LabKeyValueRow("الميزانية المقدّرة", "$it جنيه")
            }
            result.topicLocation?.takeIf { it.isNotBlank() }?.let {
                LabKeyValueRow("موقع الطلب", it)
            }
            result.sourceLocation?.takeIf { it.isNotBlank() }?.let {
                LabKeyValueRow("موقع المصدر", it)
            }
            LabKeyValueRow("الشريحة السياقية", result.explicitAudienceLabel)

            if (result.similarityRankings.isNotEmpty()) {
                HorizontalDivider()
                Text(
                    text = "ترتيب التشابه (Cosine Similarity)",
                    style = MaterialTheme.typography.labelLarge,
                    fontWeight = FontWeight.Medium
                )
                result.similarityRankings.forEach { (label, score) ->
                    LabKeyValueRow(label, formatScore(score))
                }
            }

            if (result.componentAttribution.isNotEmpty()) {
                HorizontalDivider()
                Text(
                    text = "مصدر كل مكون في النتيجة",
                    style = MaterialTheme.typography.labelLarge,
                    fontWeight = FontWeight.Medium
                )
                result.componentAttribution.forEach { (component, source) ->
                    LabKeyValueRow(component, source)
                }
            }

            val issue = result.errorReason ?: result.rejectionReason
            if (!issue.isNullOrBlank()) {
                HorizontalDivider()
                Text(
                    text = issue,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.error
                )
            }
        }
    }
}

@Composable
private fun PairSimilarityResultCard(result: TextPairSimilarityResult) {
    Surface(
        shape = RoundedCornerShape(18.dp),
        color = MaterialTheme.colorScheme.surface,
        border = BorderStroke(
            1.dp,
            if (result.analysisMode == AnalysisMode.UNAVAILABLE) {
                MaterialTheme.colorScheme.error.copy(alpha = 0.5f)
            } else {
                MaterialTheme.colorScheme.primary.copy(alpha = 0.45f)
            }
        ),
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(
            modifier = Modifier.padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Text(
                text = "نتيجة مقارنة النصين",
                style = MaterialTheme.typography.titleSmall,
                fontWeight = FontWeight.SemiBold
            )
            LabKeyValueRow(
                "درجة التشابه (Cosine)",
                result.cosineSimilarity?.let { formatScore(it) } ?: "—"
            )
            LabKeyValueRow("الوضع", "${result.analysisMode.arabicLabel} (${result.analysisMode.codeLabel})")
            LabKeyValueRow("الزمن", "${result.latencyMs} م.ث")
            Text(
                text = result.interpretationArabic,
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurface
            )
            result.errorReason?.takeIf { it.isNotBlank() }?.let { err ->
                Text(
                    text = err,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.error
                )
            }
        }
    }
}

@Composable
private fun LabKeyValueRow(label: String, value: String) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.Top
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.weight(0.42f)
        )
        Spacer(modifier = Modifier.width(8.dp))
        Text(
            text = value,
            style = MaterialTheme.typography.bodySmall,
            fontWeight = FontWeight.Medium,
            color = MaterialTheme.colorScheme.onSurface,
            modifier = Modifier.weight(0.58f)
        )
    }
}

private fun formatScore(score: Float): String = String.format(Locale.US, "%.3f", score)
