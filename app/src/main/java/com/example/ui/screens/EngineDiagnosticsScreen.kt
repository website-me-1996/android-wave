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
import androidx.compose.material.icons.outlined.CheckCircle
import androidx.compose.material.icons.outlined.Info
import androidx.compose.material.icons.outlined.Memory
import androidx.compose.material.icons.outlined.PlayArrow
import androidx.compose.material.icons.outlined.Refresh
import androidx.compose.material.icons.outlined.Science
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import com.example.ui.WaveUiState
import java.util.Locale

/**
 * Developer Tool 2 — Live Engine & 16KB Compatibility Diagnostics ("حالة محرك التحليل المحلي").
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun EngineDiagnosticsScreen(
    uiState: WaveUiState,
    onBack: () -> Unit,
    onRunLiveEngineTest: () -> Unit,
    onRetryEngineInit: () -> Unit,
    onOpenLocalAiLab: () -> Unit
) {
    val telemetry = uiState.engineTelemetry
    val pageSizeKb = if (telemetry.systemPageSizeBytes > 0L) telemetry.systemPageSizeBytes / 1024L else 0L

    CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Rtl) {
        Scaffold(
            topBar = {
                TopAppBar(
                    title = {
                        Text(
                            text = "حالة محرك التحليل المحلي",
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
                if (uiState.isLabRunning || uiState.engineStatus.isPreparing) {
                    item(key = "diag_loading") {
                        LinearProgressIndicator(
                            modifier = Modifier.fillMaxWidth(),
                            color = MaterialTheme.colorScheme.primary
                        )
                    }
                }

                // Engine runtime summary
                item(key = "diag_runtime_card") {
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
                                    imageVector = if (telemetry.isModelLoaded) {
                                        Icons.Outlined.CheckCircle
                                    } else {
                                        Icons.Outlined.Info
                                    },
                                    contentDescription = null,
                                    tint = if (telemetry.isModelLoaded) {
                                        MaterialTheme.colorScheme.primary
                                    } else {
                                        MaterialTheme.colorScheme.secondary
                                    },
                                    modifier = Modifier.size(20.dp)
                                )
                                Text(
                                    text = "${telemetry.analysisMode.arabicLabel} (${telemetry.analysisMode.codeLabel})",
                                    style = MaterialTheme.typography.titleSmall,
                                    fontWeight = FontWeight.SemiBold
                                )
                            }
                            HorizontalDivider()
                            DiagRow("النموذج محمّل", boolArabic(telemetry.isModelLoaded))
                            DiagRow("ONNX Runtime متاح", boolArabic(telemetry.isOrtRuntimeAvailable))
                            DiagRow("التحليل الدلالي نشط", boolArabic(telemetry.isSemanticAnalysisActive))
                            DiagRow("اسم النموذج", telemetry.modelName)
                            DiagRow("الإصدار", telemetry.modelVersion)
                            DiagRow("حجم الملف", formatBytes(telemetry.modelSizeBytes))
                            if (telemetry.modelSha256.isNotBlank()) {
                                DiagRow("SHA-256", telemetry.modelSha256.take(16) + "…")
                            }
                            if (telemetry.tokenizerInfo.isNotBlank()) {
                                DiagRow("Tokenizer", telemetry.tokenizerInfo)
                            }
                            DiagRow("أقصى طول / الأبعاد", "${telemetry.maxSeqLength} / ${telemetry.embeddingDimension}")
                            if (telemetry.modelFilePath.isNotBlank()) {
                                DiagRow("المسار المحلي", telemetry.modelFilePath)
                            }
                        }
                    }
                }

                // Performance counters
                item(key = "diag_perf_card") {
                    Surface(
                        shape = RoundedCornerShape(18.dp),
                        color = MaterialTheme.colorScheme.surface,
                        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Column(
                            modifier = Modifier.padding(14.dp),
                            verticalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Text(
                                text = "قياسات الأداء الفعلية",
                                style = MaterialTheme.typography.titleSmall,
                                fontWeight = FontWeight.SemiBold
                            )
                            HorizontalDivider()
                            DiagRow("زمن تحميل النموذج", "${telemetry.modelLoadTimeMs} م.ث")
                            DiagRow("الاستدلالات الناجحة", telemetry.successfulInferences.toString())
                            DiagRow("الاستدلالات الفاشلة", telemetry.failedInferences.toString())
                            DiagRow("آخر زمن استدلال", "${telemetry.lastInferenceLatencyMs} م.ث")
                            DiagRow(
                                "متوسط زمن الاستدلال",
                                String.format(Locale.US, "%.1f م.ث", telemetry.averageInferenceLatencyMs)
                            )
                        }
                    }
                }

                // 16KB page-size compatibility
                item(key = "diag_page_size_card") {
                    Surface(
                        shape = RoundedCornerShape(18.dp),
                        color = MaterialTheme.colorScheme.surface,
                        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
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
                                    imageVector = Icons.Outlined.Memory,
                                    contentDescription = null,
                                    tint = MaterialTheme.colorScheme.primary,
                                    modifier = Modifier.size(20.dp)
                                )
                                Text(
                                    text = "توافق حجم صفحة الذاكرة (Android 15+ / 16KB)",
                                    style = MaterialTheme.typography.titleSmall,
                                    fontWeight = FontWeight.SemiBold
                                )
                            }
                            DiagRow(
                                "حجم صفحة النظام الفعلي",
                                if (pageSizeKb > 0L) "$pageSizeKb KB" else "غير متاح"
                            )
                            Text(
                                text = if (pageSizeKb >= 16L) {
                                    "الجهاز يعمل بصفحات ذاكرة 16KB أو أعلى. تأكد من أن حزم ONNX Runtime والمكتبات الأصلية محاذية لصفحات 16KB."
                                } else {
                                    "الجهاز يعمل بصفحة ذاكرة قياسية (${if (pageSizeKb > 0L) "$pageSizeKb KB" else "غير محددة"})."
                                },
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                }

                // Failure reason card (if any)
                telemetry.lastFailureReason?.takeIf { it.isNotBlank() }?.let { reason ->
                    item(key = "diag_failure_card") {
                        Surface(
                            shape = RoundedCornerShape(18.dp),
                            color = MaterialTheme.colorScheme.surface,
                            border = BorderStroke(1.dp, MaterialTheme.colorScheme.error.copy(alpha = 0.55f)),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Column(
                                modifier = Modifier.padding(14.dp),
                                verticalArrangement = Arrangement.spacedBy(6.dp)
                            ) {
                                Text(
                                    text = "آخر سبب توقف أو خطأ",
                                    style = MaterialTheme.typography.titleSmall,
                                    fontWeight = FontWeight.SemiBold,
                                    color = MaterialTheme.colorScheme.error
                                )
                                Text(
                                    text = reason,
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurface
                                )
                            }
                        }
                    }
                }

                // Diagnostic live test summary (if run)
                uiState.diagnosticTestSummary?.takeIf { it.isNotBlank() }?.let { summary ->
                    item(key = "diag_summary_card") {
                        Surface(
                            shape = RoundedCornerShape(18.dp),
                            color = MaterialTheme.colorScheme.surface,
                            border = BorderStroke(1.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.55f)),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Column(
                                modifier = Modifier.padding(14.dp),
                                verticalArrangement = Arrangement.spacedBy(6.dp)
                            ) {
                                Text(
                                    text = "نتيجة الاختبار التشخيصي المباشر",
                                    style = MaterialTheme.typography.titleSmall,
                                    fontWeight = FontWeight.SemiBold,
                                    color = MaterialTheme.colorScheme.primary
                                )
                                Text(
                                    text = summary,
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurface
                                )
                            }
                        }
                    }
                }

                // Actions card
                item(key = "diag_actions_card") {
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
                            Button(
                                onClick = onRunLiveEngineTest,
                                enabled = !uiState.isLabRunning,
                                shape = RoundedCornerShape(12.dp),
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Icon(
                                    imageVector = Icons.Outlined.PlayArrow,
                                    contentDescription = null,
                                    modifier = Modifier.size(18.dp)
                                )
                                Spacer(modifier = Modifier.width(6.dp))
                                Text("اختبار المحرك الآن")
                            }
                            OutlinedButton(
                                onClick = onRetryEngineInit,
                                shape = RoundedCornerShape(12.dp),
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Icon(
                                    imageVector = Icons.Outlined.Refresh,
                                    contentDescription = null,
                                    modifier = Modifier.size(18.dp)
                                )
                                Spacer(modifier = Modifier.width(6.dp))
                                Text("إعادة تهيئة المحرك")
                            }
                            TextButton(
                                onClick = onOpenLocalAiLab,
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Icon(
                                    imageVector = Icons.Outlined.Science,
                                    contentDescription = null,
                                    modifier = Modifier.size(18.dp)
                                )
                                Spacer(modifier = Modifier.width(6.dp))
                                Text("فتح مختبر الذكاء الاصطناعي")
                            }
                        }
                    }
                }

                item(key = "diag_bottom_spacer") {
                    Spacer(modifier = Modifier.height(12.dp))
                }
            }
        }
    }
}

@Composable
private fun DiagRow(label: String, value: String) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.Top
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.weight(0.45f)
        )
        Spacer(modifier = Modifier.width(8.dp))
        Text(
            text = value,
            style = MaterialTheme.typography.bodySmall,
            fontWeight = FontWeight.Medium,
            color = MaterialTheme.colorScheme.onSurface,
            modifier = Modifier.weight(0.55f)
        )
    }
}

private fun boolArabic(value: Boolean): String = if (value) "نعم" else "لا"

private fun formatBytes(bytes: Long): String {
    if (bytes <= 0L) return "0 بايت"
    val mb = bytes.toDouble() / (1024.0 * 1024.0)
    return if (mb >= 1.0) {
        String.format(Locale.US, "%.1f م.ب", mb)
    } else {
        String.format(Locale.US, "%.1f ك.ب", bytes.toDouble() / 1024.0)
    }
}
