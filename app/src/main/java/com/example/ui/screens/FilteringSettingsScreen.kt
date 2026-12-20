package com.example.ui.screens

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowForward
import androidx.compose.material.icons.automirrored.outlined.KeyboardArrowLeft
import androidx.compose.material.icons.automirrored.outlined.TrendingUp
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.Dashboard
import androidx.compose.material.icons.outlined.ExpandLess
import androidx.compose.material.icons.outlined.ExpandMore
import androidx.compose.material.icons.outlined.Info
import androidx.compose.material.icons.outlined.Layers
import androidx.compose.material.icons.outlined.Palette
import androidx.compose.material.icons.outlined.Science
import androidx.compose.material.icons.outlined.Shield
import androidx.compose.material.icons.outlined.Tune
import androidx.compose.material.icons.outlined.Waves
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import com.example.domain.model.FilteringPreset
import com.example.domain.model.ThemePreference
import com.example.domain.model.TopicOverride
import com.example.domain.model.WaveTopicCatalog
import com.example.ui.WaveUiState
import kotlin.math.roundToInt

/**
 * Organized Settings Hub (مركز الإعدادات والأدوات)
 *
 * Keeps the primary Facebook Reader completely distraction-free while neatly grouping:
 * 1. المتابعة والموجات (Dashboard stats & Detected Waves)
 * 2. أدوات إضافية (Local Demo Preview & Native App Assistant Mode B)
 * 3. تفضيلات الفلترة والمظهر (Presets, cooldown, switches, theme, excluded topics, advanced controls)
 * 4. الذكاء المحلي والخصوصية (ONNX/PaddleOCR engine, permissions, data deletion, optional guide)
 */
@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun FilteringSettingsScreen(
    uiState: WaveUiState,
    onBack: () -> Unit,
    onOpenDashboard: () -> Unit,
    onOpenWaves: () -> Unit,
    onOpenDemoFeed: () -> Unit,
    onOpenAssistantMode: () -> Unit,
    onOpenLocalAiPrivacy: () -> Unit,
    onOpenWelcomeGuide: () -> Unit,
    onSelectPreset: (FilteringPreset) -> Unit,
    onUpdateTriggerCount: (Int) -> Unit,
    onUpdateReducedDuration: (Int) -> Unit,
    onUpdateLimitedCooldown: (Int) -> Unit,
    onUpdateSimilarityThreshold: (Float) -> Unit,
    onToggleFilterTextAndImages: (Boolean) -> Unit,
    onToggleFilterPatterns: (Boolean) -> Unit,
    onToggleFloatingHints: (Boolean) -> Unit,
    onToggleLowPowerMode: (Boolean) -> Unit,
    onSelectTheme: (ThemePreference) -> Unit,
    onRestoreExcludedTopic: (String) -> Unit,
    onTogglePreferredTopic: (String) -> Unit = {},
    onToggleBlockedTopic: (String) -> Unit = {},
    onAddBlockedKeyword: (String) -> Unit = {},
    onRemoveBlockedKeyword: (String) -> Unit = {},
    onAddPreferredKeyword: (String) -> Unit = {},
    onRemovePreferredKeyword: (String) -> Unit = {},
    onToggleFocusOnly: (Boolean) -> Unit = {},
    onResetLearnedAffinities: () -> Unit = {},
    onOpenInterestPicker: () -> Unit = {},
    modifier: Modifier = Modifier
) {
    val config = uiState.config
    var advancedExpanded by rememberSaveable { mutableStateOf(false) }
    var newBlockedKw by rememberSaveable { mutableStateOf("") }
    var newPreferredKw by rememberSaveable { mutableStateOf("") }

    val excludedWaves = uiState.waves.filter {
        it.overrideState == TopicOverride.EXCLUDED || it.id in config.excludedTopicIds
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
                        modifier = Modifier.testTag("settings_back_button")
                    ) {
                        Icon(
                            imageVector = Icons.AutoMirrored.Outlined.ArrowForward,
                            contentDescription = "العودة إلى القارئ"
                        )
                    }
                },
                title = {
                    Text(
                        text = "الإعدادات والموجات",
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
                contentPadding = PaddingValues(horizontal = 20.dp, vertical = 16.dp),
                verticalArrangement = Arrangement.spacedBy(14.dp)
            ) {
                // Section 1: المتابعة والموجات
                item {
                    SettingsSectionHeader("المتابعة والموجات")
                }
                item {
                    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        SettingsNavigationCard(
                            icon = Icons.Outlined.Dashboard,
                            title = "لوحة المتابعة والإحصائيات",
                            subtitle = "تم تحليل ${uiState.analyzedPostsCount} منشورًا • تقليل ${uiState.collapsedPostsCount} متشابهًا",
                            onClick = onOpenDashboard,
                            testTag = "settings_open_dashboard_screen"
                        )
                        SettingsNavigationCard(
                            icon = Icons.Outlined.Waves,
                            title = "الموجات المرصودة",
                            subtitle = if (uiState.activeWavesCount > 0) {
                                "${uiState.activeWavesCount} موجات نشطة حاليًا — إدارة وتخصيص كل موجة"
                            } else {
                                "استعراض الموضوعات المكتشفة وحالة التعرض لكل موضوع"
                            },
                            onClick = onOpenWaves,
                            testTag = "settings_open_waves_screen"
                        )
                    }
                }

                // Section 2: أدوات إضافية
                item {
                    SettingsSectionHeader("أدوات إضافية")
                }
                item {
                    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        SettingsNavigationCard(
                            icon = Icons.Outlined.Layers,
                            title = "الوضع المساعد للتطبيق الرسمي",
                            subtitle = "جلسة التحليل المرئي والإشارة العائمة مع تطبيق فيسبوك الرسمي بموافقتك",
                            onClick = onOpenAssistantMode,
                            testTag = "settings_open_assistant_screen"
                        )
                        SettingsNavigationCard(
                            icon = Icons.Outlined.Science,
                            title = "المعاينة والاختبار المحلي",
                            subtitle = "تجربة خوارزمية الفلترة الدلالية على عينات محلية دون اتصال",
                            onClick = onOpenDemoFeed,
                            testTag = "settings_open_demo_screen"
                        )
                    }
                }

                // Section 3: التحكم الشخصي في الخلاصة والاهتمامات
                item {
                    SettingsSectionHeader("التحكم الشخصي في الخلاصة والاهتمامات")
                }
                item {
                    Card(
                        shape = RoundedCornerShape(22.dp),
                        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Column(
                            modifier = Modifier.padding(16.dp),
                            verticalArrangement = Arrangement.spacedBy(12.dp)
                        ) {
                            SettingsSwitchRow(
                                title = "اهتماماتي فقط",
                                subtitle = "إخفاء المنشورات خارج اهتماماتك المفضلة مؤقتًا مع زر إظهار سريع",
                                checked = config.focusOnlyOnInterests,
                                onCheckedChange = onToggleFocusOnly,
                                testTag = "switch_focus_only_interests"
                            )

                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Text(
                                    text = "اهتماماتي",
                                    style = MaterialTheme.typography.titleSmall,
                                    color = MaterialTheme.colorScheme.primary
                                )
                                TextButton(
                                    onClick = onOpenInterestPicker,
                                    modifier = Modifier.testTag("settings_open_interest_picker")
                                ) {
                                    Text("اختيار سريع")
                                }
                            }
                            FlowRow(
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                                verticalArrangement = Arrangement.spacedBy(4.dp)
                            ) {
                                WaveTopicCatalog.all.forEach { topic ->
                                    val selected = topic.id in config.preferredTopicIds
                                    FilterChip(
                                        selected = selected,
                                        onClick = { onTogglePreferredTopic(topic.id) },
                                        label = { Text(topic.arabicLabel) },
                                        modifier = Modifier.testTag("settings_prefer_${topic.id}")
                                    )
                                }
                            }

                            Text(
                                text = "مواضيع لا أريد رؤيتها (تُخفي المنشور فقط دون حظر الكاتب)",
                                style = MaterialTheme.typography.titleSmall,
                                color = MaterialTheme.colorScheme.error
                            )
                            FlowRow(
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                                verticalArrangement = Arrangement.spacedBy(4.dp)
                            ) {
                                WaveTopicCatalog.all.forEach { topic ->
                                    val selected = topic.id in config.blockedTopicIds
                                    FilterChip(
                                        selected = selected,
                                        onClick = { onToggleBlockedTopic(topic.id) },
                                        colors = FilterChipDefaults.filterChipColors(
                                            selectedContainerColor = MaterialTheme.colorScheme.errorContainer,
                                            selectedLabelColor = MaterialTheme.colorScheme.onErrorContainer
                                        ),
                                        label = { Text(topic.arabicLabel) },
                                        modifier = Modifier.testTag("settings_block_${topic.id}")
                                    )
                                }
                            }

                            // Custom Preferred Keywords
                            Text(
                                text = "كلمات مفضلة (تُبرز المنشورات المطابقة)",
                                style = MaterialTheme.typography.labelLarge,
                                color = MaterialTheme.colorScheme.onSurface
                            )
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                OutlinedTextField(
                                    value = newPreferredKw,
                                    onValueChange = { newPreferredKw = it },
                                    placeholder = { Text("مثال: كوتلن، روايات") },
                                    singleLine = true,
                                    shape = RoundedCornerShape(12.dp),
                                    modifier = Modifier
                                        .weight(1f)
                                        .testTag("settings_preferred_kw_input")
                                )
                                TextButton(
                                    onClick = {
                                        onAddPreferredKeyword(newPreferredKw)
                                        newPreferredKw = ""
                                    },
                                    enabled = newPreferredKw.trim().length >= 2,
                                    modifier = Modifier.testTag("settings_preferred_kw_add")
                                ) {
                                    Text("إضافة")
                                }
                            }
                            if (config.preferredKeywords.isNotEmpty()) {
                                FlowRow(
                                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                                    verticalArrangement = Arrangement.spacedBy(4.dp)
                                ) {
                                    config.preferredKeywords.forEach { kw ->
                                        FilterChip(
                                            selected = true,
                                            onClick = { onRemovePreferredKeyword(kw) },
                                            label = { Text("$kw ×") }
                                        )
                                    }
                                }
                            }

                            // Custom Blocked Keywords
                            Text(
                                text = "كلمات محظورة (تُخفي المنشور فقط)",
                                style = MaterialTheme.typography.labelLarge,
                                color = MaterialTheme.colorScheme.onSurface
                            )
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                OutlinedTextField(
                                    value = newBlockedKw,
                                    onValueChange = { newBlockedKw = it },
                                    placeholder = { Text("مثال: إشاعة، تسريب") },
                                    singleLine = true,
                                    shape = RoundedCornerShape(12.dp),
                                    modifier = Modifier
                                        .weight(1f)
                                        .testTag("settings_blocked_kw_input")
                                )
                                TextButton(
                                    onClick = {
                                        onAddBlockedKeyword(newBlockedKw)
                                        newBlockedKw = ""
                                    },
                                    enabled = newBlockedKw.trim().length >= 2,
                                    modifier = Modifier.testTag("settings_blocked_kw_add")
                                ) {
                                    Text("إضافة")
                                }
                            }
                            if (config.blockedKeywords.isNotEmpty()) {
                                FlowRow(
                                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                                    verticalArrangement = Arrangement.spacedBy(4.dp)
                                ) {
                                    config.blockedKeywords.forEach { kw ->
                                        FilterChip(
                                            selected = true,
                                            onClick = { onRemoveBlockedKeyword(kw) },
                                            colors = FilterChipDefaults.filterChipColors(
                                                selectedContainerColor = MaterialTheme.colorScheme.errorContainer,
                                                selectedLabelColor = MaterialTheme.colorScheme.onErrorContainer
                                            ),
                                            label = { Text("$kw ×") }
                                        )
                                    }
                                }
                            }

                            // Local learned affinities summary
                            if (config.topicAffinityScores.isNotEmpty()) {
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    val learnedCount = config.topicAffinityScores.size
                                    Text(
                                        text = "التعلم المحلي: تم رصد تفضيلات لـ $learnedCount مواضيع على جهازك",
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        modifier = Modifier.weight(1f)
                                    )
                                    TextButton(
                                        onClick = onResetLearnedAffinities,
                                        modifier = Modifier.testTag("settings_reset_affinities")
                                    ) {
                                        Text("إعادة ضبط التعلم المحلي")
                                    }
                                }
                            }
                        }
                    }
                }

                // Section 4: تفضيلات الفلترة والمظهر
                item {
                    SettingsSectionHeader("تفضيلات الفلترة والمظهر")
                }

                // Presets: Light / Balanced / Advanced
                item {
                    Card(
                        shape = RoundedCornerShape(22.dp),
                        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Column(
                            modifier = Modifier.padding(16.dp),
                            verticalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            Text(
                                text = "مستوى الفلترة",
                                style = MaterialTheme.typography.titleMedium,
                                color = MaterialTheme.colorScheme.onSurface
                            )
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                PresetPillCard(
                                    title = "خفيفة",
                                    subtitle = "تدخل أقل",
                                    selected = config.preset == FilteringPreset.LIGHT,
                                    onClick = { onSelectPreset(FilteringPreset.LIGHT) },
                                    modifier = Modifier
                                        .weight(1f)
                                        .testTag("preset_light")
                                )
                                PresetPillCard(
                                    title = "متوازنة",
                                    subtitle = "الافتراضية",
                                    selected = config.preset == FilteringPreset.BALANCED,
                                    onClick = { onSelectPreset(FilteringPreset.BALANCED) },
                                    modifier = Modifier
                                        .weight(1f)
                                        .testTag("preset_balanced")
                                )
                                PresetPillCard(
                                    title = "متقدمة",
                                    subtitle = "تنويع أعلى",
                                    selected = config.preset == FilteringPreset.ADVANCED,
                                    onClick = { onSelectPreset(FilteringPreset.ADVANCED) },
                                    modifier = Modifier
                                        .weight(1f)
                                        .testTag("preset_advanced")
                                )
                            }
                        }
                    }
                }

                // Limited Exposure Interval
                item {
                    Card(
                        shape = RoundedCornerShape(22.dp),
                        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Column(
                            modifier = Modifier.padding(16.dp),
                            verticalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            Text(
                                text = "معدل ظهور منشور واحد أثناء التعرض المحدود",
                                style = MaterialTheme.typography.titleSmall,
                                color = MaterialTheme.colorScheme.onSurface
                            )
                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                listOf(15, 30, 60).forEach { minutes ->
                                    FilterChip(
                                        selected = config.limitedCooldownMinutes == minutes,
                                        onClick = { onUpdateLimitedCooldown(minutes) },
                                        label = { Text("كل $minutes دقيقة") },
                                        modifier = Modifier.testTag("settings_cooldown_$minutes")
                                    )
                                }
                            }
                        }
                    }
                }

                // Core Toggles
                item {
                    Card(
                        shape = RoundedCornerShape(22.dp),
                        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Column(
                            modifier = Modifier.padding(16.dp),
                            verticalArrangement = Arrangement.spacedBy(14.dp)
                        ) {
                            SettingsSwitchRow(
                                title = "فلترة النصوص والصور المتشابهة",
                                subtitle = "اكتشاف التشابه الدلالي وتحليل نص الصور عبر PaddleOCR محليًا",
                                checked = config.filterTextAndImages,
                                onCheckedChange = onToggleFilterTextAndImages,
                                testTag = "switch_text_images"
                            )
                            SettingsSwitchRow(
                                title = "فلترة تكرار أنماط المحتوى",
                                subtitle = "مثل الإنجازات المهنية المتكررة أو الكوميكس الساخرة",
                                checked = config.filterContentPatterns,
                                onCheckedChange = onToggleFilterPatterns,
                                testTag = "switch_content_patterns"
                            )
                            SettingsSwitchRow(
                                title = "الإشارات العائمة في الوضع المساعد",
                                subtitle = "عرض إشارة صغيرة هادئة عند رصد موجة في التطبيق الرسمي",
                                checked = config.floatingHintsEnabled,
                                onCheckedChange = onToggleFloatingHints,
                                testTag = "switch_floating_hints"
                            )
                        }
                    }
                }

                // Theme Selector
                item {
                    Card(
                        shape = RoundedCornerShape(22.dp),
                        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Column(
                            modifier = Modifier.padding(16.dp),
                            verticalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                Icon(
                                    imageVector = Icons.Outlined.Palette,
                                    contentDescription = null,
                                    tint = MaterialTheme.colorScheme.primary,
                                    modifier = Modifier.size(20.dp)
                                )
                                Text(
                                    text = "مظهر التطبيق",
                                    style = MaterialTheme.typography.titleSmall,
                                    color = MaterialTheme.colorScheme.onSurface
                                )
                            }
                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                FilterChip(
                                    selected = config.themePreference == ThemePreference.SYSTEM,
                                    onClick = { onSelectTheme(ThemePreference.SYSTEM) },
                                    label = { Text("النظام") }
                                )
                                FilterChip(
                                    selected = config.themePreference == ThemePreference.LIGHT,
                                    onClick = { onSelectTheme(ThemePreference.LIGHT) },
                                    label = { Text("فاتح") }
                                )
                                FilterChip(
                                    selected = config.themePreference == ThemePreference.DARK,
                                    onClick = { onSelectTheme(ThemePreference.DARK) },
                                    label = { Text("داكن") }
                                )
                            }
                        }
                    }
                }

                // Excluded Topics
                item {
                    Card(
                        shape = RoundedCornerShape(22.dp),
                        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Column(
                            modifier = Modifier.padding(16.dp),
                            verticalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            Text(
                                text = "الموضوعات المستثناة",
                                style = MaterialTheme.typography.titleSmall,
                                color = MaterialTheme.colorScheme.onSurface
                            )
                            if (excludedWaves.isEmpty() && config.excludedTopicIds.isEmpty()) {
                                Text(
                                    text = "لا توجد موضوعات مستثناة حاليًا. يمكنك استثناء أي موضوع من صفحة تفاصيل الموجة.",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            } else {
                                val displayedIds = (excludedWaves.map { it.id to it.title } +
                                    config.excludedTopicIds
                                        .filter { id -> excludedWaves.none { it.id == id } }
                                        .map { it to it }).distinctBy { it.first }
                                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                    displayedIds.forEach { (id, title) ->
                                        Surface(
                                            shape = RoundedCornerShape(14.dp),
                                            color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.65f),
                                            modifier = Modifier.fillMaxWidth()
                                        ) {
                                            Row(
                                                modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp),
                                                verticalAlignment = Alignment.CenterVertically,
                                                horizontalArrangement = Arrangement.SpaceBetween
                                            ) {
                                                Text(
                                                    text = title,
                                                    style = MaterialTheme.typography.bodyMedium,
                                                    color = MaterialTheme.colorScheme.onSurface
                                                )
                                                IconButton(onClick = { onRestoreExcludedTopic(id) }) {
                                                    Icon(
                                                        imageVector = Icons.Outlined.Close,
                                                        contentDescription = "إزالة الاستثناء",
                                                        modifier = Modifier.size(18.dp)
                                                    )
                                                }
                                            }
                                        }
                                    }
                                }
                            }
                        }
                    }
                }

                // Collapsible Advanced Settings
                item {
                    Card(
                        shape = RoundedCornerShape(22.dp),
                        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Column(modifier = Modifier.padding(16.dp)) {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clickable { advancedExpanded = !advancedExpanded }
                                    .testTag("settings_advanced_toggle"),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.SpaceBetween
                            ) {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                                ) {
                                    Icon(
                                        imageVector = Icons.Outlined.Tune,
                                        contentDescription = null,
                                        tint = MaterialTheme.colorScheme.primary
                                    )
                                    Column {
                                        Text(
                                            text = "إعدادات متقدمة",
                                            style = MaterialTheme.typography.titleMedium,
                                            color = MaterialTheme.colorScheme.onSurface
                                        )
                                        Text(
                                            text = "حساسية الاكتشاف ومدة التقليل التدريجي وتوفير الموارد",
                                            style = MaterialTheme.typography.bodySmall,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant
                                        )
                                    }
                                }
                                Icon(
                                    imageVector = if (advancedExpanded) Icons.Outlined.ExpandLess else Icons.Outlined.ExpandMore,
                                    contentDescription = if (advancedExpanded) "طي" else "توسيع"
                                )
                            }

                            AnimatedVisibility(visible = advancedExpanded) {
                                Column(
                                    modifier = Modifier.padding(top = 16.dp),
                                    verticalArrangement = Arrangement.spacedBy(14.dp)
                                ) {
                                    Column {
                                        Text(
                                            text = "حساسية اكتشاف الموجة: ${config.triggerCountInWindow} منشورات من آخر ${config.rollingWindowSize}",
                                            style = MaterialTheme.typography.bodyMedium,
                                            color = MaterialTheme.colorScheme.onSurface
                                        )
                                        Slider(
                                            value = config.triggerCountInWindow.toFloat(),
                                            onValueChange = { onUpdateTriggerCount(it.roundToInt()) },
                                            valueRange = 2f..7f,
                                            steps = 4
                                        )
                                    }

                                    Column {
                                        Text(
                                            text = "مدة التقليل التدريجي قبل التعرض المحدود: ${config.reducedDurationMinutes} دقائق",
                                            style = MaterialTheme.typography.bodyMedium,
                                            color = MaterialTheme.colorScheme.onSurface
                                        )
                                        Slider(
                                            value = config.reducedDurationMinutes.toFloat(),
                                            onValueChange = { onUpdateReducedDuration(it.roundToInt()) },
                                            valueRange = 5f..25f,
                                            steps = 3
                                        )
                                    }

                                    Column {
                                        val percent = (config.similarityThreshold * 100).roundToInt()
                                        Text(
                                            text = "عتبة الثقة الدلالية المحافظة: $percent%",
                                            style = MaterialTheme.typography.bodyMedium,
                                            color = MaterialTheme.colorScheme.onSurface
                                        )
                                        Slider(
                                            value = config.similarityThreshold,
                                            onValueChange = onUpdateSimilarityThreshold,
                                            valueRange = 0.64f..0.86f
                                        )
                                    }

                                    SettingsSwitchRow(
                                        title = "وضع الأداء المتوازن للأجهزة المتوسطة",
                                        subtitle = "تقليل وتيرة التحليل للحفاظ على سلاسة الجهاز والبطارية",
                                        checked = config.lowPowerMode,
                                        onCheckedChange = onToggleLowPowerMode,
                                        testTag = "switch_low_power"
                                    )
                                }
                            }
                        }
                    }
                }

                // Section 4: الذكاء المحلي والخصوصية
                item {
                    SettingsSectionHeader("الذكاء المحلي والخصوصية")
                }
                item {
                    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        SettingsNavigationCard(
                            icon = Icons.Outlined.Shield,
                            title = "الخصوصية ونماذج ONNX وPaddleOCR",
                            subtitle = "حالة المحرك المحلي، اختبار PaddleOCR، الأذونات، ومسح البيانات",
                            onClick = onOpenLocalAiPrivacy,
                            testTag = "settings_open_privacy_screen"
                        )
                        SettingsNavigationCard(
                            icon = Icons.Outlined.Info,
                            title = "دليل البداية ومبادئ الخصوصية",
                            subtitle = "تعرف على آلية عمل موجة دون سحابة أو تتبع في أي وقت",
                            onClick = onOpenWelcomeGuide,
                            testTag = "settings_open_welcome_guide"
                        )
                    }
                }

                item { Spacer(modifier = Modifier.height(16.dp)) }
            }
        }
    }
}

@Composable
private fun SettingsSectionHeader(title: String) {
    Text(
        text = title,
        style = MaterialTheme.typography.titleSmall,
        color = MaterialTheme.colorScheme.primary,
        modifier = Modifier.padding(top = 6.dp, start = 4.dp)
    )
}

@Composable
private fun PresetPillCard(
    title: String,
    subtitle: String,
    selected: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    Surface(
        modifier = modifier.clickable(onClick = onClick),
        shape = RoundedCornerShape(16.dp),
        color = if (selected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.surfaceContainerLow,
        border = BorderStroke(
            width = if (selected) 1.5.dp else 1.dp,
            color = if (selected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outlineVariant
        )
    ) {
        Column(
            modifier = Modifier.padding(vertical = 12.dp, horizontal = 8.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(2.dp)
        ) {
            Text(
                text = title,
                style = MaterialTheme.typography.titleSmall,
                color = if (selected) MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.onSurface
            )
            Text(
                text = subtitle,
                style = MaterialTheme.typography.labelSmall,
                color = if (selected) MaterialTheme.colorScheme.onPrimary.copy(alpha = 0.85f) else MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
    }
}

@Composable
private fun SettingsSwitchRow(
    title: String,
    subtitle: String,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit,
    testTag: String
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween
    ) {
        Column(
            modifier = Modifier
                .weight(1f)
                .padding(end = 12.dp),
            verticalArrangement = Arrangement.spacedBy(2.dp)
        ) {
            Text(
                text = title,
                style = MaterialTheme.typography.titleSmall,
                color = MaterialTheme.colorScheme.onSurface
            )
            Text(
                text = subtitle,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
        Switch(
            checked = checked,
            onCheckedChange = onCheckedChange,
            modifier = Modifier.testTag(testTag)
        )
    }
}

@Composable
private fun SettingsNavigationCard(
    icon: ImageVector,
    title: String,
    subtitle: String,
    onClick: () -> Unit,
    testTag: String
) {
    Card(
        shape = RoundedCornerShape(20.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick)
            .testTag(testTag)
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(16.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Row(
                modifier = Modifier.weight(1f),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Icon(
                    imageVector = icon,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.primary
                )
                Column {
                    Text(
                        text = title,
                        style = MaterialTheme.typography.titleSmall,
                        color = MaterialTheme.colorScheme.onSurface
                    )
                    Text(
                        text = subtitle,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
            Icon(
                imageVector = Icons.AutoMirrored.Outlined.KeyboardArrowLeft,
                contentDescription = title,
                tint = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
    }
}
