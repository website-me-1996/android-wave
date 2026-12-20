package com.example.ui.screens

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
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
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowForward
import androidx.compose.material.icons.automirrored.outlined.TrendingUp
import androidx.compose.material.icons.outlined.Add
import androidx.compose.material.icons.outlined.AutoAwesome
import androidx.compose.material.icons.outlined.Category
import androidx.compose.material.icons.outlined.Check
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.DeleteOutline
import androidx.compose.material.icons.outlined.Insights
import androidx.compose.material.icons.outlined.Lightbulb
import androidx.compose.material.icons.outlined.LocationOn
import androidx.compose.material.icons.outlined.PeopleOutline
import androidx.compose.material.icons.outlined.ReportProblem
import androidx.compose.material.icons.outlined.Science
import androidx.compose.material.icons.outlined.Tune
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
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
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.domain.model.CustomInterestCategory
import com.example.domain.model.DiscoveredTopicCluster
import com.example.domain.model.ExplicitAudienceCue
import com.example.domain.model.LocationFilterScope
import com.example.domain.model.MarketIntent
import com.example.domain.model.MarketOpportunityItem
import com.example.domain.model.MarketPulseFilter
import com.example.domain.model.MarketTimeHorizon
import com.example.ui.WaveUiState
import com.example.ui.components.GrowingInterestBarRow
import com.example.ui.components.WeeklyBrowsingCanvasChart
import java.util.Locale

/**
 * Screen — «نبض السوق» (Local On-Device Market Intelligence & Weekly Analytics)
 *
 * Presents:
 * - Unique deduplicated post count & detected commercial opportunities
 * - Fastest growing semantic interests (% growth vs. prior horizon)
 * - Ranked Market Opportunities (Demand vs. Supply gap, geographic scope, budget, recurring needs)
 * - Auto-discovered emerging interests (Incremental Clustering) with 1-tap promotion
 * - Native Jetpack Compose Canvas 7-day browsed vs. filtered chart
 * - Dual-scope Location, 8-Intent, and Explicit Audience Cue filters
 * - Custom Semantic Categories manager
 */
@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun MarketPulseScreen(
    uiState: WaveUiState,
    onBack: () -> Unit,
    onUpdateFilter: ((MarketPulseFilter) -> MarketPulseFilter) -> Unit,
    onAddCustomCategory: (String, String) -> Unit,
    onDeleteCustomCategory: (String) -> Unit,
    onPromoteCluster: (DiscoveredTopicCluster, String) -> Unit,
    onDismissCluster: (DiscoveredTopicCluster) -> Unit,
    onRunExplicitTestScenario: () -> Unit,
    onClearAllMarketData: () -> Unit,
    modifier: Modifier = Modifier
) {
    val snapshot = uiState.marketPulse
    val filter = uiState.marketFilter
    var showAddCategoryDialog by remember { mutableStateOf(false) }
    var clusterToPromote by remember { mutableStateOf<DiscoveredTopicCluster?>(null) }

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
                        modifier = Modifier.testTag("market_pulse_back_button")
                    ) {
                        Icon(
                            imageVector = Icons.AutoMirrored.Outlined.ArrowForward,
                            contentDescription = "رجوع"
                        )
                    }
                },
                title = {
                    Column {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Icon(
                                imageVector = Icons.AutoMirrored.Outlined.TrendingUp,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.primary,
                                modifier = Modifier.size(22.dp)
                            )
                            Text(
                                text = "نبض السوق",
                                style = MaterialTheme.typography.titleLarge,
                                fontWeight = FontWeight.Bold
                            )
                        }
                        Text(
                            text = "تحليل دلالي محلي بالكامل على جهازك",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                },
                actions = {
                    IconButton(
                        onClick = { showAddCategoryDialog = true },
                        modifier = Modifier.testTag("market_add_category_button")
                    ) {
                        Icon(
                            imageVector = Icons.Outlined.Add,
                            contentDescription = "إضافة تصنيف مخصص",
                            tint = MaterialTheme.colorScheme.primary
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
                    .widthIn(max = 680.dp),
                contentPadding = PaddingValues(horizontal = 16.dp, vertical = 14.dp),
                verticalArrangement = Arrangement.spacedBy(16.dp)
            ) {
                // 1. Time Horizon Selector (7 / 30 / 90 days)
                item {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        MarketTimeHorizon.entries.forEach { horizon ->
                            val selected = filter.horizon == horizon
                            FilterChip(
                                selected = selected,
                                onClick = { onUpdateFilter { it.copy(horizon = horizon) } },
                                label = {
                                    Text(
                                        text = horizon.arabicLabel,
                                        style = MaterialTheme.typography.labelLarge
                                    )
                                },
                                modifier = Modifier
                                    .weight(1f)
                                    .testTag("horizon_chip_${horizon.days}"),
                                colors = FilterChipDefaults.filterChipColors(
                                    selectedContainerColor = MaterialTheme.colorScheme.primary,
                                    selectedLabelColor = MaterialTheme.colorScheme.onPrimary
                                )
                            )
                        }
                    }
                }

                // 2. Top KPI Cards: Unique Posts & Detected Opportunities
                item {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        MarketKpiCard(
                            label = "المنشورات الفريدة",
                            value = String.format(Locale.US, "%,d", snapshot.uniquePostsCount),
                            subtitle = "بعد منع تضخيم التكرار",
                            accentPrimary = false,
                            modifier = Modifier
                                .weight(1f)
                                .testTag("kpi_unique_posts")
                        )
                        MarketKpiCard(
                            label = "فرص محتملة مكتشفة",
                            value = snapshot.opportunitiesCount.toString(),
                            subtitle = "${snapshot.totalDemandPosts} طلب مقابل ${snapshot.totalSupplyPosts} عرض",
                            accentPrimary = true,
                            modifier = Modifier
                                .weight(1f)
                                .testTag("kpi_opportunities")
                        )
                    }
                }

                // 3. Interactive Multi-Dimensional Filters (Dual Location Scope + Intent + Explicit Audience Cue)
                item {
                    MarketFiltersPanel(
                        filter = filter,
                        availableLocations = snapshot.availableLocations,
                        onUpdateFilter = onUpdateFilter
                    )
                }

                // 4. Empty State (strictly honest — never auto-fakes data, offers explicit offline test button)
                if (snapshot.uniquePostsCount == 0) {
                    item {
                        MarketEmptyStateCard(
                            onRunExplicitTest = onRunExplicitTestScenario
                        )
                    }
                } else {
                    // 5. Fastest Growing Interests ("الاهتمامات الأكثر نموًا")
                    if (snapshot.growingInterests.isNotEmpty()) {
                        item {
                            val maxGrowth = snapshot.growingInterests.maxOfOrNull { it.growthPercent } ?: 100
                            Surface(
                                shape = RoundedCornerShape(18.dp),
                                color = MaterialTheme.colorScheme.surfaceContainerLow,
                                border = BorderStroke(
                                    1.dp,
                                    MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.55f)
                                )
                            ) {
                                Column(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(16.dp),
                                    verticalArrangement = Arrangement.spacedBy(14.dp)
                                ) {
                                    Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                                        Text(
                                            text = "الاهتمامات الأكثر نموًا",
                                            style = MaterialTheme.typography.titleMedium,
                                            fontWeight = FontWeight.Bold
                                        )
                                        Text(
                                            text = "معدل نمو حصة الموضوع مقارنة بالفترة السابقة (${filter.horizon.arabicLabel})",
                                            style = MaterialTheme.typography.bodySmall,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant
                                        )
                                    }
                                    snapshot.growingInterests.forEach { item ->
                                        GrowingInterestBarRow(
                                            item = item,
                                            maxGrowthForScale = maxGrowth
                                        )
                                    }
                                }
                            }
                        }
                    }

                    // 6. Top Potential Commercial Opportunities ("أبرز فرص تجارية محتملة")
                    if (snapshot.topOpportunities.isNotEmpty()) {
                        item {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                Icon(
                                    imageVector = Icons.Outlined.Lightbulb,
                                    contentDescription = null,
                                    tint = MaterialTheme.colorScheme.secondary,
                                    modifier = Modifier.size(20.dp)
                                )
                                Text(
                                    text = "أبرز الفرص التجارية المحتملة",
                                    style = MaterialTheme.typography.titleMedium,
                                    fontWeight = FontWeight.Bold
                                )
                            }
                        }
                        items(snapshot.topOpportunities, key = { it.id }) { opportunity ->
                            MarketOpportunityCard(opportunity = opportunity)
                        }
                    }

                    // 7. Auto-Discovered Emerging Interests (Incremental Clustering)
                    if (snapshot.discoveredClusters.isNotEmpty()) {
                        item {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                Icon(
                                    imageVector = Icons.Outlined.AutoAwesome,
                                    contentDescription = null,
                                    tint = MaterialTheme.colorScheme.primary,
                                    modifier = Modifier.size(20.dp)
                                )
                                Text(
                                    text = "اهتمامات جديدة مكتشفة تلقائيًا",
                                    style = MaterialTheme.typography.titleMedium,
                                    fontWeight = FontWeight.Bold
                                )
                            }
                        }
                        items(snapshot.discoveredClusters, key = { it.clusterId }) { cluster ->
                            DiscoveredClusterCard(
                                cluster = cluster,
                                onPromote = { clusterToPromote = cluster },
                                onDismiss = { onDismissCluster(cluster) }
                            )
                        }
                    }

                    // 8. Top Recurring Pain Points & Intent Breakdown
                    if (snapshot.topPainPoints.isNotEmpty()) {
                        item {
                            PainPointsSummaryCard(
                                painPoints = snapshot.topPainPoints,
                                intentDistribution = snapshot.intentDistribution
                            )
                        }
                    }
                }

                // 9. Native Jetpack Compose Weekly Browsed vs. Filtered Chart
                item {
                    WeeklyBrowsingCanvasChart(points = snapshot.weeklyBrowsingPoints)
                }

                // 10. Custom Semantic Categories Manager
                item {
                    CustomCategoriesCard(
                        categories = uiState.customCategories,
                        onAddClick = { showAddCategoryDialog = true },
                        onDelete = onDeleteCustomCategory
                    )
                }

                // 11. Local Privacy & Test Controls Footer
                item {
                    Surface(
                        shape = RoundedCornerShape(16.dp),
                        color = MaterialTheme.colorScheme.surface,
                        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f))
                    ) {
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(14.dp),
                            verticalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            Text(
                                text = "الخصوصية وبيانات التحليل المحلية",
                                style = MaterialTheme.typography.titleSmall,
                                fontWeight = FontWeight.SemiBold
                            )
                            Text(
                                text = "يُخزَّن فقط ملخص إحصائي مجهّل (النية، النطاق الجغرافي، الميزانية، والمشكلة) داخل Room محليًا على جهازك دون حفظ نصوص المنشورات أو أسماء الحسابات.",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(10.dp)
                            ) {
                                OutlinedButton(
                                    onClick = onRunExplicitTestScenario,
                                    modifier = Modifier
                                        .weight(1f)
                                        .testTag("market_test_scenario_button"),
                                    shape = RoundedCornerShape(12.dp)
                                ) {
                                    Icon(
                                        imageVector = Icons.Outlined.Science,
                                        contentDescription = null,
                                        modifier = Modifier.size(18.dp)
                                    )
                                    Spacer(modifier = Modifier.width(6.dp))
                                    Text("اختبار محلي", maxLines = 1)
                                }
                                OutlinedButton(
                                    onClick = onClearAllMarketData,
                                    modifier = Modifier
                                        .weight(1f)
                                        .testTag("market_clear_data_button"),
                                    shape = RoundedCornerShape(12.dp)
                                ) {
                                    Icon(
                                        imageVector = Icons.Outlined.DeleteOutline,
                                        contentDescription = null,
                                        modifier = Modifier.size(18.dp)
                                    )
                                    Spacer(modifier = Modifier.width(6.dp))
                                    Text("مسح البيانات", maxLines = 1)
                                }
                            }
                        }
                    }
                }
            }
        }
    }

    if (showAddCategoryDialog) {
        AddCustomCategoryDialog(
            onDismiss = { showAddCategoryDialog = false },
            onSave = { name, seeds ->
                onAddCustomCategory(name, seeds)
                showAddCategoryDialog = false
            }
        )
    }

    clusterToPromote?.let { cluster ->
        PromoteClusterDialog(
            cluster = cluster,
            onDismiss = { clusterToPromote = null },
            onConfirm = { finalName ->
                onPromoteCluster(cluster, finalName)
                clusterToPromote = null
            }
        )
    }
}

@Composable
private fun MarketKpiCard(
    label: String,
    value: String,
    subtitle: String,
    accentPrimary: Boolean,
    modifier: Modifier = Modifier
) {
    Surface(
        modifier = modifier,
        shape = RoundedCornerShape(18.dp),
        color = MaterialTheme.colorScheme.surfaceContainerLow,
        border = BorderStroke(
            width = 1.dp,
            color = if (accentPrimary) {
                MaterialTheme.colorScheme.primary.copy(alpha = 0.4f)
            } else {
                MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.55f)
            }
        )
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            Text(
                text = label,
                style = MaterialTheme.typography.labelLarge,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            Text(
                text = value,
                style = MaterialTheme.typography.displaySmall,
                fontWeight = FontWeight.Bold,
                color = if (accentPrimary) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface
            )
            Text(
                text = subtitle,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}

@Composable
private fun MarketFiltersPanel(
    filter: MarketPulseFilter,
    availableLocations: List<String>,
    onUpdateFilter: ((MarketPulseFilter) -> MarketPulseFilter) -> Unit
) {
    Surface(
        shape = RoundedCornerShape(18.dp),
        color = MaterialTheme.colorScheme.surface,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f))
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                Icon(
                    imageVector = Icons.Outlined.Tune,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.size(18.dp)
                )
                Text(
                    text = "فلترة الشرائح والنطاق الجغرافي والنوايا",
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.SemiBold
                )
            }

            // Dual Location Scope selector (Requested Post Location vs. Group/Source Location)
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                LocationFilterScope.entries.forEach { scope ->
                    FilterChip(
                        selected = filter.locationScope == scope,
                        onClick = { onUpdateFilter { it.copy(locationScope = scope) } },
                        label = { Text(scope.arabicLabel, style = MaterialTheme.typography.labelMedium) }
                    )
                }
            }

            // Locations row
            if (availableLocations.isNotEmpty()) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Icon(
                        imageVector = Icons.Outlined.LocationOn,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.size(16.dp)
                    )
                    FilterChip(
                        selected = filter.selectedLocation == null,
                        onClick = { onUpdateFilter { it.copy(selectedLocation = null) } },
                        label = { Text("كل المدن", style = MaterialTheme.typography.labelMedium) }
                    )
                    availableLocations.forEach { city ->
                        FilterChip(
                            selected = filter.selectedLocation == city,
                            onClick = {
                                onUpdateFilter {
                                    it.copy(selectedLocation = if (it.selectedLocation == city) null else city)
                                }
                            },
                            label = { Text(city, style = MaterialTheme.typography.labelMedium) }
                        )
                    }
                }
            }

            // 8-Intent filter row
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                FilterChip(
                    selected = filter.selectedIntent == null,
                    onClick = { onUpdateFilter { it.copy(selectedIntent = null) } },
                    label = { Text("كل النوايا", style = MaterialTheme.typography.labelMedium) }
                )
                MarketIntent.entries.forEach { intent ->
                    FilterChip(
                        selected = filter.selectedIntent == intent,
                        onClick = {
                            onUpdateFilter {
                                it.copy(selectedIntent = if (it.selectedIntent == intent) null else intent)
                            }
                        },
                        label = { Text(intent.arabicLabel, style = MaterialTheme.typography.labelMedium) }
                    )
                }
            }

            // Explicit contextual audience cues ONLY (transparent alternative to unreliable age guessing)
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Icon(
                    imageVector = Icons.Outlined.PeopleOutline,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.size(16.dp)
                )
                FilterChip(
                    selected = filter.selectedAudienceCue == null,
                    onClick = { onUpdateFilter { it.copy(selectedAudienceCue = null) } },
                    label = { Text("كل الشرائح الصريحة", style = MaterialTheme.typography.labelMedium) }
                )
                ExplicitAudienceCue.entries.forEach { cue ->
                    FilterChip(
                        selected = filter.selectedAudienceCue == cue,
                        onClick = {
                            onUpdateFilter {
                                it.copy(selectedAudienceCue = if (it.selectedAudienceCue == cue) null else cue)
                            }
                        },
                        label = { Text(cue.arabicLabel, style = MaterialTheme.typography.labelMedium) }
                    )
                }
            }
        }
    }
}

@Composable
private fun MarketOpportunityCard(
    opportunity: MarketOpportunityItem,
    modifier: Modifier = Modifier
) {
    Surface(
        modifier = modifier
            .fillMaxWidth()
            .testTag("opportunity_card_${opportunity.id}"),
        shape = RoundedCornerShape(18.dp),
        color = MaterialTheme.colorScheme.surfaceContainerLow,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.35f))
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = opportunity.title,
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.Bold,
                        color = MaterialTheme.colorScheme.onSurface
                    )
                    Text(
                        text = opportunity.categoryLabel,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                Surface(
                    shape = RoundedCornerShape(10.dp),
                    color = MaterialTheme.colorScheme.primary.copy(alpha = 0.14f)
                ) {
                    Text(
                        text = "+${opportunity.growthPercent}%",
                        style = MaterialTheme.typography.labelLarge,
                        fontWeight = FontWeight.Bold,
                        color = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp)
                    )
                }
            }

            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.45f))

            OpportunityMetricRow(label = "النطاق الجغرافي", value = opportunity.geographicScope)
            OpportunityMetricRow(
                label = "منشورات ذات نية طلب",
                value = opportunity.demandPostCount.toString(),
                highlightPrimary = true
            )
            OpportunityMetricRow(
                label = "منشورات عروض الخدمة أو البيع",
                value = opportunity.supplyOfferCount.toString()
            )
            OpportunityMetricRow(
                label = "نمو الاهتمام",
                value = "+${opportunity.growthPercent}%",
                highlightPrimary = true
            )
            if (opportunity.averageBudgetEgp != null) {
                OpportunityMetricRow(
                    label = "متوسط الميزانية المرصودة",
                    value = "${String.format(Locale.US, "%,d", opportunity.averageBudgetEgp)} جنيه"
                )
            }

            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.45f))

            Text(
                text = "الاحتياجات والمشكلات المتكررة",
                style = MaterialTheme.typography.labelLarge,
                color = MaterialTheme.colorScheme.onSurface
            )
            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                opportunity.recurringNeeds.forEach { need ->
                    Text(
                        text = "• $need",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
        }
    }
}

@Composable
private fun OpportunityMetricRow(
    label: String,
    value: String,
    highlightPrimary: Boolean = false
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
        Text(
            text = value,
            style = MaterialTheme.typography.titleSmall,
            fontWeight = FontWeight.Bold,
            color = if (highlightPrimary) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface
        )
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun DiscoveredClusterCard(
    cluster: DiscoveredTopicCluster,
    onPromote: () -> Unit,
    onDismiss: () -> Unit
) {
    Surface(
        shape = RoundedCornerShape(18.dp),
        color = MaterialTheme.colorScheme.surface,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.secondary.copy(alpha = 0.4f))
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = cluster.suggestedTitle,
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Bold,
                    modifier = Modifier.weight(1f)
                )
                Surface(
                    shape = RoundedCornerShape(8.dp),
                    color = MaterialTheme.colorScheme.secondary.copy(alpha = 0.14f)
                ) {
                    Text(
                        text = "${cluster.uniquePostCount} منشورات",
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.secondary,
                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp)
                    )
                }
            }

            Text(
                text = "اكتشف التجميع التدريجي المحلي نمطًا متكررًا جديدًا (${cluster.demandPostCount} منها ذات نية طلب). يمكنك اعتماده كتصنيف دائم لمتابعته.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )

            if (cluster.sampleKeywords.isNotEmpty()) {
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    cluster.sampleKeywords.forEach { kw ->
                        Surface(
                            shape = RoundedCornerShape(8.dp),
                            color = MaterialTheme.colorScheme.surfaceContainerHigh
                        ) {
                            Text(
                                text = kw,
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp)
                            )
                        }
                    }
                }
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Button(
                    onClick = onPromote,
                    modifier = Modifier
                        .weight(1f)
                        .testTag("promote_cluster_${cluster.clusterId}"),
                    shape = RoundedCornerShape(12.dp),
                    colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.primary)
                ) {
                    Icon(Icons.Outlined.Check, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(modifier = Modifier.width(6.dp))
                    Text("اعتماد كتصنيف")
                }
                OutlinedButton(
                    onClick = onDismiss,
                    modifier = Modifier.testTag("dismiss_cluster_${cluster.clusterId}"),
                    shape = RoundedCornerShape(12.dp)
                ) {
                    Icon(Icons.Outlined.Close, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(modifier = Modifier.width(4.dp))
                    Text("تجاهل")
                }
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun PainPointsSummaryCard(
    painPoints: List<Pair<String, Int>>,
    intentDistribution: Map<MarketIntent, Int>
) {
    Surface(
        shape = RoundedCornerShape(18.dp),
        color = MaterialTheme.colorScheme.surfaceContainerLow,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.55f))
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Icon(
                    imageVector = Icons.Outlined.ReportProblem,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.secondary,
                    modifier = Modifier.size(18.dp)
                )
                Text(
                    text = "المشكلات المتكررة وتوزيع النوايا",
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Bold
                )
            }

            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                painPoints.forEach { (pain, count) ->
                    Surface(
                        shape = RoundedCornerShape(10.dp),
                        color = MaterialTheme.colorScheme.secondary.copy(alpha = 0.12f)
                    ) {
                        Text(
                            text = "$pain ($count)",
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.secondary,
                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp)
                        )
                    }
                }
            }

            if (intentDistribution.isNotEmpty()) {
                HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.45f))
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    intentDistribution.entries
                        .sortedByDescending { it.value }
                        .forEach { (intent, count) ->
                            Surface(
                                shape = RoundedCornerShape(10.dp),
                                color = MaterialTheme.colorScheme.surface,
                                border = BorderStroke(
                                    1.dp,
                                    MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f)
                                )
                            ) {
                                Text(
                                    text = "${intent.arabicLabel}: $count",
                                    style = MaterialTheme.typography.labelMedium,
                                    color = MaterialTheme.colorScheme.onSurface,
                                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp)
                                )
                            }
                        }
                }
            }
        }
    }
}

@Composable
private fun CustomCategoriesCard(
    categories: List<CustomInterestCategory>,
    onAddClick: () -> Unit,
    onDelete: (String) -> Unit
) {
    Surface(
        shape = RoundedCornerShape(18.dp),
        color = MaterialTheme.colorScheme.surfaceContainerLow,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.55f))
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Icon(
                        imageVector = Icons.Outlined.Category,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.size(18.dp)
                    )
                    Text(
                        text = "التصنيفات المخصصة",
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.Bold
                    )
                }
                TextButton(
                    onClick = onAddClick,
                    modifier = Modifier.testTag("custom_category_add_inline")
                ) {
                    Icon(Icons.Outlined.Add, contentDescription = null, modifier = Modifier.size(16.dp))
                    Spacer(modifier = Modifier.width(4.dp))
                    Text("إضافة")
                }
            }

            if (categories.isEmpty()) {
                Text(
                    text = "أضف تصنيفًا خاصًا بأمثلة دلالية (مثل: «الذكاء الاصطناعي المحلي» أو «شقق التجمع») ليقوم محرك ONNX بمتابعة الطلب عليه تلقائيًا.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            } else {
                categories.forEach { cat ->
                    Surface(
                        shape = RoundedCornerShape(12.dp),
                        color = MaterialTheme.colorScheme.surface,
                        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.45f))
                    ) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 12.dp, vertical = 10.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = cat.name,
                                    style = MaterialTheme.typography.titleSmall,
                                    fontWeight = FontWeight.SemiBold
                                )
                                Text(
                                    text = cat.seedPhrases,
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                            IconButton(
                                onClick = { onDelete(cat.id) },
                                modifier = Modifier.testTag("delete_category_${cat.id}")
                            ) {
                                Icon(
                                    imageVector = Icons.Outlined.DeleteOutline,
                                    contentDescription = "حذف التصنيف",
                                    tint = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun MarketEmptyStateCard(
    onRunExplicitTest: () -> Unit
) {
    Surface(
        shape = RoundedCornerShape(18.dp),
        color = MaterialTheme.colorScheme.surfaceContainerLow,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.55f))
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(20.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Icon(
                imageVector = Icons.Outlined.Insights,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.primary,
                modifier = Modifier.size(38.dp)
            )
            Text(
                text = "لا توجد منشورات مُحللة بعد ضمن هذا النطاق",
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.Bold
            )
            Text(
                text = "أثناء تصفحك في قارئ فيسبوك المبتكر، سيقوم المحرك المحلي تلقائيًا بتحليل النوايا والفرص والمشكلات وتحديث «نبض السوق» دون اتصال خارجي.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            Spacer(modifier = Modifier.height(4.dp))
            Button(
                onClick = onRunExplicitTest,
                modifier = Modifier.testTag("market_empty_run_test_button"),
                shape = RoundedCornerShape(12.dp)
            ) {
                Icon(Icons.Outlined.Science, contentDescription = null, modifier = Modifier.size(18.dp))
                Spacer(modifier = Modifier.width(8.dp))
                Text("تجربة المحرك ببيانات اختبارية (وضع التجربة)")
            }
        }
    }
}

@Composable
private fun AddCustomCategoryDialog(
    onDismiss: () -> Unit,
    onSave: (String, String) -> Unit
) {
    var name by remember { mutableStateOf("") }
    var seeds by remember { mutableStateOf("") }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("إضافة تصنيف دلالي مخصص") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                OutlinedTextField(
                    value = name,
                    onValueChange = { name = it },
                    label = { Text("اسم التصنيف") },
                    placeholder = { Text("مثال: الذكاء الاصطناعي المحلي") },
                    singleLine = true,
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("custom_cat_name_input")
                )
                OutlinedTextField(
                    value = seeds,
                    onValueChange = { seeds = it },
                    label = { Text("عبارات وأمثلة دلالية") },
                    placeholder = { Text("مثال: نموذج بدون نت، بديل ChatGPT محلي، ONNX للموبايل") },
                    minLines = 2,
                    maxLines = 4,
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("custom_cat_seeds_input")
                )
            }
        },
        confirmButton = {
            Button(
                onClick = { onSave(name, seeds) },
                enabled = name.trim().length >= 2,
                modifier = Modifier.testTag("custom_cat_save_button")
            ) {
                Text("حفظ")
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text("إلغاء")
            }
        }
    )
}

@Composable
private fun PromoteClusterDialog(
    cluster: DiscoveredTopicCluster,
    onDismiss: () -> Unit,
    onConfirm: (String) -> Unit
) {
    var title by remember(cluster) { mutableStateOf(cluster.suggestedTitle) }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("اعتماد الاهتمام المكتشف كتصنيف") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text(
                    text = "يمكنك تعديل اسم التصنيف قبل إضافته إلى قائمة التصنيفات المتابعة محليًا:",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                OutlinedTextField(
                    value = title,
                    onValueChange = { title = it },
                    label = { Text("اسم التصنيف الجديد") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
            }
        },
        confirmButton = {
            Button(
                onClick = { onConfirm(title) },
                enabled = title.trim().length >= 2
            ) {
                Text("اعتماد")
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text("إلغاء")
            }
        }
    )
}
