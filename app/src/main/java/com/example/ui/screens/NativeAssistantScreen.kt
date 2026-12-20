package com.example.ui.screens

import android.Manifest
import android.app.Activity
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.media.projection.MediaProjectionConfig
import android.media.projection.MediaProjectionManager
import android.net.Uri
import android.os.Build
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
import androidx.compose.material.icons.outlined.CheckCircle
import androidx.compose.material.icons.outlined.Info
import androidx.compose.material.icons.outlined.Layers
import androidx.compose.material.icons.outlined.Lock
import androidx.compose.material.icons.outlined.NotificationsActive
import androidx.compose.material.icons.outlined.PlayArrow
import androidx.compose.material.icons.outlined.ScreenShare
import androidx.compose.material.icons.outlined.Stop
import androidx.compose.material.icons.outlined.WarningAmber
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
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
import androidx.core.content.ContextCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.example.assistant.AssistantSessionBus
import com.example.assistant.WaveAssistantService
import com.example.domain.model.AssistantSessionState
import com.example.ui.WaveUiState
import com.example.ui.components.CalmStateCard
import com.example.ui.components.FloatingAssistantPreviewWidget

/**
 * Screen 07 — Native App Assistant Session & Floating Indicator (الوضع المساعد العائم — Mode B)
 *
 * Clearly distinguishes Mode B from Mode A:
 * - Requires explicit Android MediaProjection consent per session.
 * - Never claims to remove or modify posts inside the official Facebook app.
 * - Never automates clicks or scrolling; discards captured frames immediately in RAM.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun NativeAssistantScreen(
    uiState: WaveUiState,
    onBack: () -> Unit,
    onRefreshPermissions: () -> Unit,
    onOpenWaveDetail: (String) -> Unit,
    onPreviewFloatingAlert: () -> Unit,
    onToggleFloatingPreview: () -> Unit,
    onDismissFloatingAlert: () -> Unit,
    onPauseAssistant: (Boolean) -> Unit,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    val assistantState = uiState.assistantState

    var notificationGranted by remember {
        mutableStateOf(
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) ==
                    PackageManager.PERMISSION_GRANTED
            } else {
                true
            }
        )
    }

    // Refresh overlay permission whenever user returns from Android system Settings
    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) {
                onRefreshPermissions()
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                    notificationGranted = ContextCompat.checkSelfPermission(
                        context,
                        Manifest.permission.POST_NOTIFICATIONS
                    ) == PackageManager.PERMISSION_GRANTED
                }
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    val notificationPermissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission()
    ) { granted ->
        notificationGranted = granted
    }

    val mediaProjectionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.StartActivityForResult()
    ) { result ->
        if (result.resultCode == Activity.RESULT_OK && result.data != null) {
            val startIntent = WaveAssistantService.buildStartIntent(
                context = context,
                resultCode = result.resultCode,
                resultData = result.data!!
            )
            ContextCompat.startForegroundService(context, startIntent)
        } else {
            AssistantSessionBus.markPermissionDenied()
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
                        modifier = Modifier.testTag("assistant_back_button")
                    ) {
                        Icon(
                            imageVector = Icons.AutoMirrored.Outlined.ArrowForward,
                            contentDescription = "رجوع"
                        )
                    }
                },
                title = {
                    Text(
                        text = "الوضع المساعد للتطبيقات",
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
                // Clear Mode B Explanation Card (never claims to edit/remove Facebook posts)
                item {
                    Card(
                        shape = RoundedCornerShape(22.dp),
                        colors = CardDefaults.cardColors(
                            containerColor = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.45f)
                        ),
                        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Column(
                            modifier = Modifier.padding(16.dp),
                            verticalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                Icon(
                                    imageVector = Icons.Outlined.Info,
                                    contentDescription = null,
                                    tint = MaterialTheme.colorScheme.primary
                                )
                                Text(
                                    text = "كيف يعمل الوضع المساعد؟",
                                    style = MaterialTheme.typography.titleMedium,
                                    color = MaterialTheme.colorScheme.onSurface
                                )
                            }
                            Text(
                                text = "يعمل هذا الوضع مع تطبيق فيسبوك الرسمي عبر جلسة تحليل مرئي محلية بموافقتك الصريحة. يظهر موجة إشارة عائمة صغيرة عند اكتشاف موجة متكررة فقط — ولا يقوم بحذف أو تعديل منشورات التطبيق الرسمي أو التمرير التلقائي احترامًا لقيود أندرويد وخصوصيتك.",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onPrimaryContainer
                            )
                        }
                    }
                }

                // Special States: Permission Denied / Session Ended / Active Running
                when (assistantState.sessionState) {
                    AssistantSessionState.PERMISSION_DENIED -> {
                        item {
                            CalmStateCard(
                                icon = Icons.Outlined.WarningAmber,
                                title = "لم يتم منح صلاحية جلسة الشاشة",
                                description = "رفضت نافذة أندرويد الرسمية بدء جلسة التحليل. يمكنك المتابعة باستخدام وضع التصفح المفلتر دون أي أذونات، أو إعادة المحاولة هنا وقتما تشاء.",
                                isTechnicalWarning = false
                            )
                        }
                    }
                    AssistantSessionState.ENDED -> {
                        item {
                            CalmStateCard(
                                icon = Icons.Outlined.Info,
                                title = "انتهت جلسة تحليل الشاشة",
                                description = "تم إيقاف التحليل المرئي وإزالة الإشارة العائمة بالكامل دون الاحتفاظ بأي صور."
                            )
                        }
                    }
                    AssistantSessionState.RUNNING -> {
                        item {
                            Card(
                                shape = RoundedCornerShape(20.dp),
                                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                                border = BorderStroke(1.5.dp, MaterialTheme.colorScheme.primary),
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Column(
                                    modifier = Modifier.padding(16.dp),
                                    verticalArrangement = Arrangement.spacedBy(6.dp)
                                ) {
                                    Text(
                                        text = if (assistantState.isPausedTemporarily) {
                                            "الجلسة متوقفة مؤقتًا"
                                        } else {
                                            "جلسة المساعد المحلي نشطة"
                                        },
                                        style = MaterialTheme.typography.titleMedium,
                                        color = MaterialTheme.colorScheme.primary
                                    )
                                    Text(
                                        text = "تم فحص ${assistantState.framesAnalyzedInSession} لقطات في الذاكرة المؤقتة والتخلص منها فورًا.",
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                    if (assistantState.privacyScreenSkipped) {
                                        Text(
                                            text = "تم تخطي شاشة حساسة تلقائيًا حمايةً لخصوصيتك.",
                                            style = MaterialTheme.typography.labelSmall,
                                            color = MaterialTheme.colorScheme.primary
                                        )
                                    }
                                }
                            }
                        }
                    }
                    AssistantSessionState.IDLE -> Unit
                }

                // Gradual Permissions Checklist (explained BEFORE system prompt)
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
                                text = "الأذونات التدريجية المطلوبة",
                                style = MaterialTheme.typography.titleMedium,
                                color = MaterialTheme.colorScheme.onSurface
                            )

                            PermissionStepRow(
                                icon = Icons.Outlined.Layers,
                                title = "إذن الإشارة العائمة (اختياري)",
                                rationale = "يتيح ظهور أيقونة موجة الصغيرة فوق التطبيقات دون حجب أزرار فيسبوك.",
                                granted = assistantState.overlayPermissionGranted,
                                actionLabel = "فتح الإعدادات",
                                onAction = {
                                    runCatching {
                                        val intent = Intent(
                                            Settings.ACTION_MANAGE_OVERLAY_PERMISSION,
                                            Uri.parse("package:${context.packageName}")
                                        )
                                        context.startActivity(intent)
                                    }
                                },
                                testTag = "assistant_grant_overlay_button"
                            )

                            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                                PermissionStepRow(
                                    icon = Icons.Outlined.NotificationsActive,
                                    title = "إذن إشعار الجلسة النشطة",
                                    rationale = "يظهر إشعارًا هادئًا يتيح لك إيقاف الجلسة بضغطة واحدة في أي لحظة.",
                                    granted = notificationGranted,
                                    actionLabel = "منح الإذن",
                                    onAction = {
                                        notificationPermissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
                                    },
                                    testTag = "assistant_grant_notif_button"
                                )
                            }

                            PermissionStepRow(
                                icon = Icons.Outlined.ScreenShare,
                                title = "موافقة جلسة تحليل الشاشة (MediaProjection)",
                                rationale = "تُطلب رسميًا من نظام أندرويد عند كل جلسة جديدة، وتنتهي فور الإيقاف دون تخزين أي صور. على أندرويد 14+ اختر «تطبيق واحد ← فيسبوك».",
                                granted = assistantState.sessionState == AssistantSessionState.RUNNING,
                                actionLabel = null,
                                onAction = null,
                                testTag = "assistant_projection_info"
                            )
                        }
                    }
                }

                // Start / Stop Authorized Session Primary Control
                item {
                    if (assistantState.sessionState == AssistantSessionState.RUNNING) {
                        OutlinedButton(
                            onClick = {
                                runCatching {
                                    context.stopService(Intent(context, WaveAssistantService::class.java))
                                }
                            },
                            shape = RoundedCornerShape(18.dp),
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(54.dp)
                                .testTag("assistant_stop_session_button")
                        ) {
                            Icon(imageVector = Icons.Outlined.Stop, contentDescription = null)
                            Spacer(modifier = Modifier.width(8.dp))
                            Text(
                                text = "إنهاء جلسة التحليل الآن",
                                style = MaterialTheme.typography.titleMedium
                            )
                        }
                    } else {
                        Column(
                            modifier = Modifier.fillMaxWidth(),
                            verticalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Button(
                                onClick = {
                                    val manager = context.getSystemService(Context.MEDIA_PROJECTION_SERVICE) as MediaProjectionManager
                                    val captureIntent = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
                                        manager.createScreenCaptureIntent(MediaProjectionConfig.createConfigForUserChoice())
                                    } else {
                                        manager.createScreenCaptureIntent()
                                    }
                                    mediaProjectionLauncher.launch(captureIntent)
                                },
                                shape = RoundedCornerShape(18.dp),
                                colors = ButtonDefaults.buttonColors(
                                    containerColor = MaterialTheme.colorScheme.primary,
                                    contentColor = MaterialTheme.colorScheme.onPrimary
                                ),
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .height(56.dp)
                                    .testTag("assistant_start_session_button")
                            ) {
                                Icon(imageVector = Icons.Outlined.PlayArrow, contentDescription = null)
                                Spacer(modifier = Modifier.width(8.dp))
                                Text(
                                    text = "بدء جلسة المساعد بموافقتي",
                                    style = MaterialTheme.typography.titleMedium
                                )
                            }
                            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
                                Text(
                                    text = "عند ظهور نافذة النظام اختر «تطبيق واحد ← فيسبوك» لحصر التحليل داخل فيسبوك فقط.",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    modifier = Modifier.padding(horizontal = 4.dp)
                                )
                            }
                        }
                    }
                }

                // Interactive Floating Element Preview (Screen 07 visual showcase & live test)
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
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Text(
                                    text = "معاينة العنصر العائم الهادئ",
                                    style = MaterialTheme.typography.titleMedium,
                                    color = MaterialTheme.colorScheme.onSurface
                                )
                                OutlinedButton(
                                    onClick = onPreviewFloatingAlert,
                                    shape = RoundedCornerShape(12.dp),
                                    modifier = Modifier.testTag("assistant_preview_wave_button")
                                ) {
                                    Text("معاينة موجة", style = MaterialTheme.typography.labelMedium)
                                }
                            }

                            Text(
                                text = "في الوضع الطبيعي تظهر أيقونة موجة فقط. وعند اكتشاف تكرار ملحوظ تتوسع بهدوء لعرض الموضوع وخيارات سريعة:",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )

                            FloatingAssistantPreviewWidget(
                                state = assistantState,
                                onToggleExpand = onToggleFloatingPreview,
                                onDetails = onOpenWaveDetail,
                                onDismiss = onDismissFloatingAlert,
                                onPauseTemporarily = { onPauseAssistant(!assistantState.isPausedTemporarily) }
                            )
                        }
                    }
                }

                // Privacy guard reassurance
                item {
                    Surface(
                        shape = RoundedCornerShape(16.dp),
                        color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.65f),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Row(
                            modifier = Modifier.padding(14.dp),
                            horizontalArrangement = Arrangement.spacedBy(10.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Icon(
                                imageVector = Icons.Outlined.Lock,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.primary,
                                modifier = Modifier.size(18.dp)
                            )
                            Text(
                                text = "لا يتم تحليل الرسائل الخاصة أو شاشات كلمات المرور، وتُحذف الإطارات من الذاكرة المؤقتة فور الانتهاء من تحليلها.",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                }

                item { Spacer(modifier = Modifier.height(12.dp)) }
            }
        }
    }
}

@Composable
private fun PermissionStepRow(
    icon: ImageVector,
    title: String,
    rationale: String,
    granted: Boolean,
    actionLabel: String?,
    onAction: (() -> Unit)?,
    testTag: String
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.Top,
        horizontalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        Icon(
            imageVector = if (granted) Icons.Outlined.CheckCircle else icon,
            contentDescription = null,
            tint = if (granted) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier
                .padding(top = 2.dp)
                .size(20.dp)
        )
        Column(
            modifier = Modifier.weight(1f),
            verticalArrangement = Arrangement.spacedBy(4.dp)
        ) {
            Text(
                text = title,
                style = MaterialTheme.typography.titleSmall,
                color = MaterialTheme.colorScheme.onSurface
            )
            Text(
                text = rationale,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            if (!granted && actionLabel != null && onAction != null) {
                OutlinedButton(
                    onClick = onAction,
                    shape = RoundedCornerShape(10.dp),
                    modifier = Modifier
                        .padding(top = 4.dp)
                        .testTag(testTag)
                ) {
                    Text(text = actionLabel, style = MaterialTheme.typography.labelMedium)
                }
            }
        }
    }
}
