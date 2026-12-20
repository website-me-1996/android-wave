package com.example.ui.screens

import android.content.Intent
import android.net.Uri
import android.provider.Settings
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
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
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowForward
import androidx.compose.material.icons.outlined.AutoFixHigh
import androidx.compose.material.icons.outlined.CheckCircle
import androidx.compose.material.icons.outlined.CleaningServices
import androidx.compose.material.icons.outlined.CloudOff
import androidx.compose.material.icons.outlined.DataObject
import androidx.compose.material.icons.outlined.DeleteOutline
import androidx.compose.material.icons.outlined.DocumentScanner
import androidx.compose.material.icons.outlined.Download
import androidx.compose.material.icons.outlined.FolderOpen
import androidx.compose.material.icons.outlined.Info
import androidx.compose.material.icons.outlined.Memory
import androidx.compose.material.icons.outlined.NoPhotography
import androidx.compose.material.icons.outlined.PlayArrow
import androidx.compose.material.icons.outlined.PowerSettingsNew
import androidx.compose.material.icons.outlined.Refresh
import androidx.compose.material.icons.outlined.Science
import androidx.compose.material.icons.outlined.Security
import androidx.compose.material.icons.outlined.Storage
import androidx.compose.material.icons.outlined.TableChart
import androidx.compose.material.icons.outlined.Troubleshoot
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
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
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import com.example.assistant.WaveAssistantService
import com.example.engine.LocalModelRegistry
import com.example.ui.WaveUiState

/**
 * Screen 09 — Local AI Engine & Privacy Settings (الخصوصية والذكاء المحلي)
 * Shows active bundled Wave Lite ONNX model, bundled Arabic/English PaddleOCR ONNX engine
 * with live LocalPostOcrProcessor stats + offline self-test, Full E5 upgrade, permissions, and kill switch.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun LocalAiPrivacyScreen(
    uiState: WaveUiState,
    onBack: () -> Unit,
    onDownloadFullE5: () -> Unit,
    onCancelDownload: () -> Unit,
    onImportModelFile: (Uri, String) -> Unit,
    onRunPaddleOcrSelfTest: () -> Unit,
    onClearImportMessage: () -> Unit,
    onExportDatabaseJson: (Uri) -> Unit,
    onExportDatabaseCsv: (Uri) -> Unit,
    onReclassifyDatabase: () -> Unit,
    onPruneExpiredDatabase: () -> Unit,
    onClearDatabaseMessage: () -> Unit,
    onClearWaveHistory: () -> Unit,
    onStopAllAnalysis: () -> Unit,
    onOpenLocalAiLab: () -> Unit = {},
    onOpenEngineDiagnostics: () -> Unit = {},
    onRetryEngineInit: () -> Unit = {},
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val engine = uiState.engineStatus
    val dbStats = uiState.localDatabaseStats

    var showClearConfirm by remember { mutableStateOf(false) }
    var showEngineInfoDialog by remember { mutableStateOf(false) }
    var pendingImportTarget by remember { mutableStateOf(LocalModelRegistry.E5_MODEL_FILE) }

    val modelPickerLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument()
    ) { uri ->
        if (uri != null) {
            onImportModelFile(uri, pendingImportTarget)
        }
    }

    val jsonExportLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.CreateDocument("application/json")
    ) { uri ->
        if (uri != null) {
            onExportDatabaseJson(uri)
        }
    }

    val csvExportLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.CreateDocument("text/csv")
    ) { uri ->
        if (uri != null) {
            onExportDatabaseCsv(uri)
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
                        modifier = Modifier.testTag("privacy_back_button")
                    ) {
                        Icon(
                            imageVector = Icons.AutoMirrored.Outlined.ArrowForward,
                            contentDescription = "رجوع"
                        )
                    }
                },
                title = {
                    Text(
                        text = "الخصوصية والذكاء المحلي",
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
                verticalArrangement = Arrangement.spacedBy(16.dp)
            ) {
                // 1. Core Privacy & Local Analysis Status
                item {
                    Card(
                        shape = RoundedCornerShape(22.dp),
                        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Column(
                            modifier = Modifier.padding(18.dp),
                            verticalArrangement = Arrangement.spacedBy(14.dp)
                        ) {
                            Text(
                                text = "حالة الخصوصية والتحليل المحلي",
                                style = MaterialTheme.typography.titleMedium,
                                color = MaterialTheme.colorScheme.onSurface
                            )

                            StatusDetailRow(
                                icon = Icons.Outlined.Memory,
                                label = "التحليل المحلي",
                                value = if (uiState.config.filteringEnabled) "نشط" else "متوقف مؤقتًا",
                                highlight = uiState.config.filteringEnabled
                            )
                            StatusDetailRow(
                                icon = Icons.Outlined.CloudOff,
                                label = "الاتصال بخدمات AI خارجية",
                                value = "غير مستخدم",
                                highlight = true
                            )
                            StatusDetailRow(
                                icon = Icons.Outlined.NoPhotography,
                                label = "تخزين صور الشاشة",
                                value = "معطل",
                                highlight = true
                            )
                            StatusDetailRow(
                                icon = Icons.Outlined.Storage,
                                label = "البيانات المحفوظة",
                                value = "مؤشرات منظمة ومتجهات INT8 محليًا (Room v3)",
                                highlight = false
                            )
                        }
                    }
                }

                // 1A. Developer & Verification Tools (Local AI Lab + Live Engine & 16KB Diagnostics)
                item {
                    Card(
                        shape = RoundedCornerShape(22.dp),
                        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                        border = BorderStroke(1.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.35f)),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Column(
                            modifier = Modifier.padding(18.dp),
                            verticalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            Text(
                                text = "أدوات المطور والتشخيص المحلي",
                                style = MaterialTheme.typography.titleMedium,
                                color = MaterialTheme.colorScheme.onSurface
                            )
                            Text(
                                text = "اختبر مسار التحليل الفعلي مباشرة على أي نص عربي أو مصري، وراقب حالة ONNX Runtime وقياس 16KB الحقيقي دون حفظ نصوص شخصية.",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                            Button(
                                onClick = onOpenLocalAiLab,
                                shape = RoundedCornerShape(14.dp),
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .height(48.dp)
                                    .testTag("open_local_ai_lab_button")
                            ) {
                                Icon(Icons.Outlined.Science, contentDescription = null, modifier = Modifier.size(18.dp))
                                Spacer(modifier = Modifier.width(8.dp))
                                Text("مختبر الذكاء الاصطناعي المحلي (Local AI Lab)")
                            }
                            OutlinedButton(
                                onClick = onOpenEngineDiagnostics,
                                shape = RoundedCornerShape(14.dp),
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .height(48.dp)
                                    .testTag("open_engine_diagnostics_button")
                            ) {
                                Icon(Icons.Outlined.Troubleshoot, contentDescription = null, modifier = Modifier.size(18.dp))
                                Spacer(modifier = Modifier.width(8.dp))
                                Text("حالة محرك التحليل المحلي والتوافق (16KB)")
                            }
                        }
                    }
                }

                // 1B. Local Room Semantic Database Diagnostics & JSON/CSV Export
                item {
                    Card(
                        shape = RoundedCornerShape(22.dp),
                        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("room_database_stats_card")
                    ) {
                        Column(
                            modifier = Modifier.padding(18.dp),
                            verticalArrangement = Arrangement.spacedBy(12.dp)
                        ) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.SpaceBetween
                            ) {
                                Text(
                                    text = "قاعدة بيانات Room الدلالية",
                                    style = MaterialTheme.typography.titleMedium,
                                    color = MaterialTheme.colorScheme.onSurface
                                )
                                Surface(
                                    shape = RoundedCornerShape(50),
                                    color = MaterialTheme.colorScheme.primary.copy(alpha = 0.12f)
                                ) {
                                    Text(
                                        text = "احتفاظ ${dbStats.retentionDays} يومًا",
                                        style = MaterialTheme.typography.labelSmall.copy(fontFeatureSettings = "tnum"),
                                        color = MaterialTheme.colorScheme.primary,
                                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp)
                                    )
                                }
                            }

                            Text(
                                text = "تحفظ المؤشرات المنظمة ومتجهات التضمين المضغوطة (384 بايت/منشور) دون نص المنشور الخام، لتتبع نمو الاهتمامات والفرص عبر 7 إلى 90 يومًا.",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )

                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(10.dp)
                            ) {
                                DbStatTile(
                                    label = "سجلات فريدة",
                                    value = dbStats.uniqueRecordsCount.toString(),
                                    modifier = Modifier.weight(1f)
                                )
                                DbStatTile(
                                    label = "متجهات INT8",
                                    value = dbStats.storedVectorsCount.toString(),
                                    modifier = Modifier.weight(1f)
                                )
                            }

                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(10.dp)
                            ) {
                                DbStatTile(
                                    label = "مجموعات ناشئة",
                                    value = dbStats.discoveredClustersCount.toString(),
                                    modifier = Modifier.weight(1f)
                                )
                                DbStatTile(
                                    label = "حجم القاعدة",
                                    value = formatDbSizeArabic(dbStats.databaseSizeBytes),
                                    modifier = Modifier.weight(1f)
                                )
                            }

                            val spanText = if (dbStats.oldestRecordMs != null && dbStats.newestRecordMs != null) {
                                "النطاق الزمني المسجل: ${formatShortDate(dbStats.oldestRecordMs)} — ${formatShortDate(dbStats.newestRecordMs)}"
                            } else {
                                "القاعدة جاهزة وتبدأ بالتسجيل الصامت تلقائيًا أثناء التصفح."
                            }
                            Text(
                                text = spanText,
                                style = MaterialTheme.typography.labelSmall.copy(fontFeatureSettings = "tnum"),
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )

                            if (uiState.isDatabaseOperationBusy) {
                                LinearProgressIndicator(
                                    modifier = Modifier.fillMaxWidth(),
                                    color = MaterialTheme.colorScheme.primary
                                )
                            }

                            if (uiState.databaseActionMessage != null) {
                                Surface(
                                    shape = RoundedCornerShape(12.dp),
                                    color = MaterialTheme.colorScheme.primary.copy(alpha = 0.09f),
                                    modifier = Modifier.fillMaxWidth()
                                ) {
                                    Row(
                                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.SpaceBetween
                                    ) {
                                        Text(
                                            text = uiState.databaseActionMessage,
                                            style = MaterialTheme.typography.bodySmall,
                                            color = MaterialTheme.colorScheme.onSurface,
                                            modifier = Modifier.weight(1f)
                                        )
                                        TextButton(onClick = onClearDatabaseMessage) {
                                            Text("حسنًا")
                                        }
                                    }
                                }
                            }

                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                Button(
                                    onClick = { jsonExportLauncher.launch("wave_market_pulse.json") },
                                    enabled = !uiState.isDatabaseOperationBusy,
                                    shape = RoundedCornerShape(12.dp),
                                    modifier = Modifier
                                        .weight(1f)
                                        .height(48.dp)
                                        .testTag("export_room_json_button")
                                ) {
                                    Icon(
                                        imageVector = Icons.Outlined.DataObject,
                                        contentDescription = null,
                                        modifier = Modifier.size(16.dp)
                                    )
                                    Spacer(modifier = Modifier.width(6.dp))
                                    Text("تصدير JSON", style = MaterialTheme.typography.labelMedium)
                                }
                                OutlinedButton(
                                    onClick = { csvExportLauncher.launch("wave_market_pulse.csv") },
                                    enabled = !uiState.isDatabaseOperationBusy,
                                    shape = RoundedCornerShape(12.dp),
                                    modifier = Modifier
                                        .weight(1f)
                                        .height(48.dp)
                                        .testTag("export_room_csv_button")
                                ) {
                                    Icon(
                                        imageVector = Icons.Outlined.TableChart,
                                        contentDescription = null,
                                        modifier = Modifier.size(16.dp)
                                    )
                                    Spacer(modifier = Modifier.width(6.dp))
                                    Text("تصدير CSV", style = MaterialTheme.typography.labelMedium)
                                }
                            }

                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                OutlinedButton(
                                    onClick = onReclassifyDatabase,
                                    enabled = !uiState.isDatabaseOperationBusy && dbStats.storedVectorsCount > 0,
                                    shape = RoundedCornerShape(12.dp),
                                    modifier = Modifier
                                        .weight(1f)
                                        .height(48.dp)
                                        .testTag("reclassify_room_button")
                                ) {
                                    Icon(
                                        imageVector = Icons.Outlined.AutoFixHigh,
                                        contentDescription = null,
                                        modifier = Modifier.size(16.dp)
                                    )
                                    Spacer(modifier = Modifier.width(4.dp))
                                    Text("إعادة تصنيف", style = MaterialTheme.typography.labelMedium)
                                }
                                OutlinedButton(
                                    onClick = onPruneExpiredDatabase,
                                    enabled = !uiState.isDatabaseOperationBusy,
                                    shape = RoundedCornerShape(12.dp),
                                    modifier = Modifier
                                        .weight(1f)
                                        .height(48.dp)
                                        .testTag("prune_room_button")
                                ) {
                                    Icon(
                                        imageVector = Icons.Outlined.CleaningServices,
                                        contentDescription = null,
                                        modifier = Modifier.size(16.dp)
                                    )
                                    Spacer(modifier = Modifier.width(4.dp))
                                    Text("تنظيف 180 يوم", style = MaterialTheme.typography.labelMedium)
                                }
                            }
                        }
                    }
                }

                // 2. Bundled ONNX Models + Bundled PaddleOCR Arabic/English ONNX + Full E5 Upgrade
                item {
                    Card(
                        shape = RoundedCornerShape(22.dp),
                        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Column(
                            modifier = Modifier.padding(18.dp),
                            verticalArrangement = Arrangement.spacedBy(12.dp)
                        ) {
                            Text(
                                text = "نماذج ONNX المحلية على جهازك",
                                style = MaterialTheme.typography.titleMedium,
                                color = MaterialTheme.colorScheme.onSurface
                            )

                            Text(
                                text = "المحرك النشط حاليًا: ${engine.activeAnalyzerLabel}",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.primary
                            )

                            // Bundled Wave Lite ONNX Model — explicitly disabled in production
                            Surface(
                                shape = RoundedCornerShape(14.dp),
                                color = MaterialTheme.colorScheme.surfaceContainerLow,
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Row(
                                    modifier = Modifier.padding(12.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                                ) {
                                    Icon(
                                        imageVector = Icons.Outlined.Info,
                                        contentDescription = null,
                                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                        modifier = Modifier.size(20.dp)
                                    )
                                    Column(modifier = Modifier.weight(1f)) {
                                        Text(
                                            text = "Wave Lite Semantic ONNX (معطّل في الإنتاج)",
                                            style = MaterialTheme.typography.titleSmall,
                                            color = MaterialTheme.colorScheme.onSurface
                                        )
                                        Text(
                                            text = "معطّل بقرار صريح لمنع أي بديل خفيف أو تحليل وهمي؛ يعتمد الإنتاج فقط على Multilingual E5 الكامل.",
                                            style = MaterialTheme.typography.bodySmall,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant
                                        )
                                    }
                                }
                            }

                            // Bundled PaddleOCR Arabic/English ONNX + Live Processor Metrics & Self-Test
                            Surface(
                                shape = RoundedCornerShape(14.dp),
                                color = if (engine.onnxPaddleOcrAvailable) {
                                    MaterialTheme.colorScheme.primary.copy(alpha = 0.1f)
                                } else {
                                    MaterialTheme.colorScheme.surfaceContainerLow
                                },
                                border = BorderStroke(
                                    1.dp,
                                    if (engine.onnxPaddleOcrAvailable) {
                                        MaterialTheme.colorScheme.primary.copy(alpha = 0.3f)
                                    } else {
                                        MaterialTheme.colorScheme.outlineVariant
                                    }
                                ),
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Column(
                                    modifier = Modifier.padding(12.dp),
                                    verticalArrangement = Arrangement.spacedBy(8.dp)
                                ) {
                                    Row(
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                                    ) {
                                        Icon(
                                            imageVector = if (engine.onnxPaddleOcrAvailable) {
                                                Icons.Outlined.CheckCircle
                                            } else {
                                                Icons.Outlined.DocumentScanner
                                            },
                                            contentDescription = null,
                                            tint = MaterialTheme.colorScheme.primary,
                                            modifier = Modifier.size(20.dp)
                                        )
                                        Column(modifier = Modifier.weight(1f)) {
                                            Text(
                                                text = "PaddleOCR العربي والإنجليزي (ONNX مدمج)",
                                                style = MaterialTheme.typography.titleSmall,
                                                color = MaterialTheme.colorScheme.onSurface
                                            )
                                            Text(
                                                text = if (engine.onnxPaddleOcrAvailable) {
                                                    "مضمّن ونشط محليًا (Apache 2.0) — يحلّل صور منشورات فيسبوك في الذاكرة دون سحابة"
                                                } else {
                                                    "جاري تهيئة ملف النموذج أو يمكنك استيراده يدويًا"
                                                },
                                                style = MaterialTheme.typography.bodySmall,
                                                color = MaterialTheme.colorScheme.onSurfaceVariant
                                            )
                                        }
                                    }

                                    Text(
                                        text = "صور مفحوصة محليًا: ${engine.ocrImagesScanned} • نصوص مستخرجة: ${engine.ocrTextsExtracted}" +
                                            if (engine.lastOcrLatencyMs > 0L) " • آخر زمن: ${engine.lastOcrLatencyMs} م.ث" else "",
                                        style = MaterialTheme.typography.labelSmall.copy(fontFeatureSettings = "tnum"),
                                        color = MaterialTheme.colorScheme.primary
                                    )

                                    if (!engine.ocrSelfTestMessage.isNullOrBlank()) {
                                        Surface(
                                            shape = RoundedCornerShape(10.dp),
                                            color = MaterialTheme.colorScheme.surface
                                        ) {
                                            Text(
                                                text = engine.ocrSelfTestMessage,
                                                style = MaterialTheme.typography.bodySmall,
                                                color = MaterialTheme.colorScheme.onSurface,
                                                modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp)
                                            )
                                        }
                                    }

                                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                        Button(
                                            onClick = onRunPaddleOcrSelfTest,
                                            shape = RoundedCornerShape(10.dp),
                                            modifier = Modifier
                                                .weight(1f)
                                                .testTag("test_paddle_ocr_button")
                                        ) {
                                            Icon(
                                                imageVector = Icons.Outlined.PlayArrow,
                                                contentDescription = null,
                                                modifier = Modifier.size(16.dp)
                                            )
                                            Spacer(modifier = Modifier.width(4.dp))
                                            Text("اختبار PaddleOCR محليًا", style = MaterialTheme.typography.labelMedium)
                                        }
                                        OutlinedButton(
                                            onClick = {
                                                pendingImportTarget = LocalModelRegistry.PADDLE_OCR_REC_FILE
                                                modelPickerLauncher.launch(arrayOf("*/*"))
                                            },
                                            shape = RoundedCornerShape(10.dp),
                                            modifier = Modifier.testTag("import_ocr_onnx_button")
                                        ) {
                                            Icon(
                                                imageVector = Icons.Outlined.FolderOpen,
                                                contentDescription = null,
                                                modifier = Modifier.size(16.dp)
                                            )
                                            Spacer(modifier = Modifier.width(4.dp))
                                            Text("استيراد", style = MaterialTheme.typography.labelMedium)
                                        }
                                    }
                                }
                            }

                            // Full Multilingual E5 Small INT8 ONNX (Optional Upgrade)
                            Surface(
                                shape = RoundedCornerShape(14.dp),
                                color = MaterialTheme.colorScheme.surfaceContainerLow,
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Column(
                                    modifier = Modifier.padding(12.dp),
                                    verticalArrangement = Arrangement.spacedBy(10.dp)
                                ) {
                                    Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                                        Text(
                                            text = "Multilingual E5 Small INT8 (إلزامي للتحليل الدلالي)",
                                            style = MaterialTheme.typography.titleSmall,
                                            color = MaterialTheme.colorScheme.onSurface
                                        )
                                        Text(
                                            text = if (engine.onnxE5Available) {
                                                "مثبّت محليًا ونشط بالكامل عبر ONNX Runtime دون إنترنت"
                                            } else {
                                                uiState.engineTelemetry.lastFailureReason
                                                    ?: "مطلوب لتفعيل التحليل الدلالي الحقيقي (~118 م.ب — مفتوح المصدر MIT). القارئ والإحصائيات السابقة تظل متاحة بدونه."
                                            },
                                            style = MaterialTheme.typography.bodySmall,
                                            color = if (engine.onnxE5Available) {
                                                MaterialTheme.colorScheme.primary
                                            } else {
                                                MaterialTheme.colorScheme.secondary
                                            }
                                        )
                                    }

                                    if (engine.isDownloadingFullE5) {
                                        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                                            LinearProgressIndicator(
                                                progress = { (engine.downloadProgressPercent / 100f).coerceIn(0f, 1f) },
                                                modifier = Modifier.fillMaxWidth(),
                                                color = MaterialTheme.colorScheme.primary
                                            )
                                            Row(
                                                modifier = Modifier.fillMaxWidth(),
                                                horizontalArrangement = Arrangement.SpaceBetween,
                                                verticalAlignment = Alignment.CenterVertically
                                            ) {
                                                Text(
                                                    text = engine.downloadProgressDetail
                                                        ?: "${engine.downloadProgressPercent}%",
                                                    style = MaterialTheme.typography.labelSmall,
                                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                                )
                                                TextButton(onClick = onCancelDownload) {
                                                    Text("إلغاء")
                                                }
                                            }
                                        }
                                    } else if (!engine.onnxE5Available) {
                                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                            Button(
                                                onClick = onDownloadFullE5,
                                                shape = RoundedCornerShape(10.dp),
                                                modifier = Modifier
                                                    .weight(1f)
                                                    .height(48.dp)
                                                    .testTag("download_full_e5_button")
                                            ) {
                                                Icon(
                                                    imageVector = Icons.Outlined.Download,
                                                    contentDescription = null,
                                                    modifier = Modifier.size(16.dp)
                                                )
                                                Spacer(modifier = Modifier.width(6.dp))
                                                Text("تنزيل الآن", style = MaterialTheme.typography.labelMedium)
                                            }
                                            OutlinedButton(
                                                onClick = {
                                                    pendingImportTarget = LocalModelRegistry.E5_MODEL_FILE
                                                    modelPickerLauncher.launch(arrayOf("*/*"))
                                                },
                                                shape = RoundedCornerShape(10.dp),
                                                modifier = Modifier
                                                    .height(48.dp)
                                                    .testTag("import_e5_onnx_button")
                                            ) {
                                                Icon(
                                                    imageVector = Icons.Outlined.FolderOpen,
                                                    contentDescription = null,
                                                    modifier = Modifier.size(16.dp)
                                                )
                                                Spacer(modifier = Modifier.width(4.dp))
                                                Text("استيراد", style = MaterialTheme.typography.labelMedium)
                                            }
                                            OutlinedButton(
                                                onClick = onRetryEngineInit,
                                                shape = RoundedCornerShape(10.dp),
                                                modifier = Modifier
                                                    .height(48.dp)
                                                    .testTag("retry_e5_init_button")
                                            ) {
                                                Icon(
                                                    imageVector = Icons.Outlined.Refresh,
                                                    contentDescription = "إعادة المحاولة",
                                                    modifier = Modifier.size(16.dp)
                                                )
                                            }
                                        }
                                    }
                                }
                            }

                            if (uiState.modelImportMessage != null) {
                                Surface(
                                    shape = RoundedCornerShape(12.dp),
                                    color = MaterialTheme.colorScheme.surfaceVariant,
                                    modifier = Modifier.fillMaxWidth()
                                ) {
                                    Row(
                                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.SpaceBetween
                                    ) {
                                        Text(
                                            text = uiState.modelImportMessage,
                                            style = MaterialTheme.typography.bodySmall,
                                            modifier = Modifier.weight(1f)
                                        )
                                        TextButton(onClick = onClearImportMessage) {
                                            Text("حسنًا")
                                        }
                                    }
                                }
                            }
                        }
                    }
                }

                // 3. Control Actions
                item {
                    Card(
                        shape = RoundedCornerShape(22.dp),
                        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Column(
                            modifier = Modifier.padding(18.dp),
                            verticalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            Text(
                                text = "التحكم والبيانات المحلية",
                                style = MaterialTheme.typography.titleMedium,
                                color = MaterialTheme.colorScheme.onSurface
                            )

                            OutlinedButton(
                                onClick = {
                                    runCatching {
                                        val intent = Intent(
                                            Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
                                            Uri.parse("package:${context.packageName}")
                                        )
                                        context.startActivity(intent)
                                    }
                                },
                                shape = RoundedCornerShape(14.dp),
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .testTag("privacy_manage_permissions_button")
                            ) {
                                Icon(Icons.Outlined.Security, contentDescription = null, modifier = Modifier.size(18.dp))
                                Spacer(modifier = Modifier.width(8.dp))
                                Text("إدارة الأذونات")
                            }

                            OutlinedButton(
                                onClick = { showClearConfirm = true },
                                shape = RoundedCornerShape(14.dp),
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .testTag("privacy_clear_history_button")
                            ) {
                                Icon(Icons.Outlined.DeleteOutline, contentDescription = null, modifier = Modifier.size(18.dp))
                                Spacer(modifier = Modifier.width(8.dp))
                                Text("مسح سجل الموجات والمحفوظات")
                            }

                            OutlinedButton(
                                onClick = { showEngineInfoDialog = true },
                                shape = RoundedCornerShape(14.dp),
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .testTag("privacy_engine_info_button")
                            ) {
                                Icon(Icons.Outlined.Info, contentDescription = null, modifier = Modifier.size(18.dp))
                                Spacer(modifier = Modifier.width(8.dp))
                                Text("معلومات المحرك والتراخيص")
                            }

                            Button(
                                onClick = {
                                    onStopAllAnalysis()
                                    runCatching {
                                        context.stopService(Intent(context, WaveAssistantService::class.java))
                                    }
                                },
                                shape = RoundedCornerShape(14.dp),
                                colors = ButtonDefaults.buttonColors(
                                    containerColor = MaterialTheme.colorScheme.secondary.copy(alpha = 0.14f),
                                    contentColor = MaterialTheme.colorScheme.secondary
                                ),
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .height(50.dp)
                                    .testTag("privacy_stop_all_button")
                            ) {
                                Icon(Icons.Outlined.PowerSettingsNew, contentDescription = null, modifier = Modifier.size(18.dp))
                                Spacer(modifier = Modifier.width(8.dp))
                                Text("إيقاف جميع عمليات التحليل")
                            }
                        }
                    }
                }

                item { Spacer(modifier = Modifier.height(12.dp)) }
            }
        }
    }

    if (showClearConfirm) {
        AlertDialog(
            onDismissRequest = { showClearConfirm = false },
            title = { Text("مسح سجل الموجات المحلي") },
            text = {
                Text("سيتم حذف جميع الإحصائيات المختصرة وحالات الموجات والمحفوظات والموضوعات المستثناة المخزنة محليًا على جهازك فورًا.")
            },
            confirmButton = {
                Button(
                    onClick = {
                        onClearWaveHistory()
                        showClearConfirm = false
                    },
                    modifier = Modifier.testTag("confirm_clear_history_button")
                ) {
                    Text("مسح الآن")
                }
            },
            dismissButton = {
                TextButton(onClick = { showClearConfirm = false }) {
                    Text("إلغاء")
                }
            }
        )
    }

    if (showEngineInfoDialog) {
        AlertDialog(
            onDismissRequest = { showEngineInfoDialog = false },
            title = { Text("معلومات المحرك المحلي") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(
                        text = "يعمل موجة دون تتبع أو إعلانات أو خدمات ذكاء اصطناعي سحابية.",
                        style = MaterialTheme.typography.bodyMedium
                    )
                    Text(
                        text = "• ONNX Runtime Mobile (ترخيص MIT)\n• نموذج Wave Lite Semantic ONNX مدمج محليًا (384 بُعدًا)\n• نموذج PaddleOCR PP-OCRv3 للغة العربية والإنجليزية مدمج محليًا (ترخيص Apache 2.0)\n• دعم ترقية Multilingual E5 Small INT8 (ترخيص MIT)\n• Perceptual Hashing محلي (dHash 64-bit)\n• قاعدة بيانات Room SQLite محلية مفهرسة بمتجهات INT8 المضغوطة وسياسة احتفاظ 180 يومًا\n• تخزين التفضيلات عبر Android DataStore محليًا",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            },
            confirmButton = {
                TextButton(onClick = { showEngineInfoDialog = false }) {
                    Text("إغلاق")
                }
            }
        )
    }
}

@Composable
private fun StatusDetailRow(
    icon: ImageVector,
    label: String,
    value: String,
    highlight: Boolean
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp),
            modifier = Modifier.weight(1f)
        ) {
            Icon(
                imageVector = icon,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.primary,
                modifier = Modifier.size(20.dp)
            )
            Text(
                text = label,
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurface
            )
        }
        Surface(
            shape = RoundedCornerShape(50),
            color = if (highlight) {
                MaterialTheme.colorScheme.primary.copy(alpha = 0.14f)
            } else {
                MaterialTheme.colorScheme.surfaceVariant
            }
        ) {
            Text(
                text = value,
                style = MaterialTheme.typography.labelMedium,
                color = if (highlight) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp)
            )
        }
    }
}

@Composable
private fun DbStatTile(
    label: String,
    value: String,
    modifier: Modifier = Modifier
) {
    Surface(
        shape = RoundedCornerShape(14.dp),
        color = MaterialTheme.colorScheme.surfaceContainerLow,
        modifier = modifier
    ) {
        Column(
            modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
            verticalArrangement = Arrangement.spacedBy(2.dp)
        ) {
            Text(
                text = label,
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            Text(
                text = value,
                style = MaterialTheme.typography.titleMedium.copy(fontFeatureSettings = "tnum"),
                color = MaterialTheme.colorScheme.onSurface
            )
        }
    }
}

private fun formatDbSizeArabic(bytes: Long): String {
    if (bytes <= 0L) return "0 ك.ب"
    val kb = bytes / 1024.0
    return if (kb < 1024.0) {
        String.format(java.util.Locale.US, "%.1f ك.ب", kb)
    } else {
        String.format(java.util.Locale.US, "%.2f م.ب", kb / 1024.0)
    }
}

private fun formatShortDate(epochMs: Long): String {
    val sdf = java.text.SimpleDateFormat("yyyy/MM/dd", java.util.Locale.US)
    return sdf.format(java.util.Date(epochMs))
}

