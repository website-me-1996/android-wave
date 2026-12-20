package com.example.ui.screens

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowForward
import androidx.compose.material.icons.automirrored.outlined.Chat
import androidx.compose.material.icons.outlined.Add
import androidx.compose.material.icons.outlined.Info
import androidx.compose.material.icons.outlined.Refresh
import androidx.compose.material.icons.outlined.ThumbUp
import androidx.compose.material.icons.outlined.Verified
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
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
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.example.R
import com.example.domain.model.FeedPost
import com.example.domain.model.FilterAction
import com.example.domain.model.PostFilterDecision
import com.example.ui.FilteredFeedDisplayItem
import com.example.ui.WaveUiState
import com.example.ui.components.CalmStateCard
import com.example.ui.components.CollapsedWaveBannerCard

/**
 * Clearly-labeled Local Demo & Testing Screen moved cleanly into Settings ("أدوات إضافية")
 * so the main Innovative Facebook Reader shows 100% real Facebook content without sample noise.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun DemoFeedScreen(
    uiState: WaveUiState,
    onBack: () -> Unit,
    onToggleCollapsedGroup: (String) -> Unit,
    onAllowTopicTemporarily: (String) -> Unit,
    onLoadMoreDemo: () -> Unit,
    onAddCustomPost: (String, String) -> Unit,
    onResetDemo: () -> Unit,
    onDismissErrorNotice: () -> Unit,
    modifier: Modifier = Modifier
) {
    var showAddPostDialog by rememberSaveable { mutableStateOf(false) }
    val likedPosts = remember { mutableStateMapOf<String, Boolean>() }
    val commentCounts = remember { mutableStateMapOf<String, Int>() }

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
                        modifier = Modifier.testTag("demo_feed_back_button")
                    ) {
                        Icon(
                            imageVector = Icons.AutoMirrored.Outlined.ArrowForward,
                            contentDescription = "رجوع"
                        )
                    }
                },
                title = {
                    Text(
                        text = stringResource(R.string.browsing_tab_demo),
                        style = MaterialTheme.typography.titleLarge
                    )
                },
                actions = {
                    IconButton(
                        onClick = { showAddPostDialog = true },
                        modifier = Modifier.testTag("demo_add_post_button")
                    ) {
                        Icon(
                            imageVector = Icons.Outlined.Add,
                            contentDescription = "إنشاء منشور اختباري",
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
                    .widthIn(max = 640.dp),
                contentPadding = PaddingValues(horizontal = 16.dp, vertical = 14.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                item {
                    Surface(
                        shape = RoundedCornerShape(14.dp),
                        color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.7f),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Outlined.Info,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.primary,
                                modifier = Modifier.size(18.dp)
                            )
                            Text(
                                text = "وضع المعاينة والاختبار المحلي — عينة واقعية لتجربة الفلترة الدلالية دون اتصال.",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                }

                if (uiState.lastPostErrorNotice != null) {
                    item {
                        CalmStateCard(
                            icon = Icons.Outlined.Info,
                            title = "ملاحظة تحليل محلي",
                            description = uiState.lastPostErrorNotice,
                            actionLabel = "إغلاق",
                            onAction = onDismissErrorNotice
                        )
                    }
                }

                items(
                    items = uiState.feedDisplayItems,
                    key = { it.key }
                ) { item ->
                    when (item) {
                        is FilteredFeedDisplayItem.VisiblePost -> {
                            DemoPostCard(
                                post = item.post,
                                decision = item.decision,
                                isLiked = likedPosts[item.post.id] == true,
                                commentCount = commentCounts[item.post.id] ?: 0,
                                onToggleLike = {
                                    likedPosts[item.post.id] = !(likedPosts[item.post.id] ?: false)
                                },
                                onAddComment = {
                                    commentCounts[item.post.id] = (commentCounts[item.post.id] ?: 0) + 1
                                }
                            )
                        }
                        is FilteredFeedDisplayItem.CollapsedGroup -> {
                            CollapsedWaveBannerCard(
                                topicTitle = item.topicTitle,
                                collapsedCount = item.posts.size,
                                isExpanded = item.isExpanded,
                                onToggleExpand = { onToggleCollapsedGroup(item.key) },
                                onAllowTemporarily = { onAllowTopicTemporarily(item.topicId) }
                            ) {
                                item.posts.forEach { (collapsedPost, decision) ->
                                    DemoPostCard(
                                        post = collapsedPost,
                                        decision = decision,
                                        isLiked = likedPosts[collapsedPost.id] == true,
                                        commentCount = commentCounts[collapsedPost.id] ?: 0,
                                        onToggleLike = {
                                            likedPosts[collapsedPost.id] = !(likedPosts[collapsedPost.id] ?: false)
                                        },
                                        onAddComment = {
                                            commentCounts[collapsedPost.id] = (commentCounts[collapsedPost.id] ?: 0) + 1
                                        },
                                        compactNested = true
                                    )
                                }
                            }
                        }
                    }
                }

                item {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(vertical = 8.dp),
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        if (uiState.hasMoreDemoPosts) {
                            Button(
                                onClick = onLoadMoreDemo,
                                shape = RoundedCornerShape(14.dp),
                                modifier = Modifier
                                    .weight(1f)
                                    .testTag("demo_load_more_button")
                            ) {
                                Text(
                                    text = "تحميل منشورات جديدة للتجربة",
                                    style = MaterialTheme.typography.labelLarge
                                )
                            }
                        }
                        OutlinedButton(
                            onClick = onResetDemo,
                            shape = RoundedCornerShape(14.dp),
                            modifier = Modifier.testTag("demo_reset_button")
                        ) {
                            Icon(
                                imageVector = Icons.Outlined.Refresh,
                                contentDescription = null,
                                modifier = Modifier.size(18.dp)
                            )
                            Spacer(modifier = Modifier.width(6.dp))
                            Text(text = "إعادة التجربة")
                        }
                    }
                }
            }
        }
    }

    if (showAddPostDialog) {
        DemoAddPostDialog(
            onDismiss = { showAddPostDialog = false },
            onAdd = { author, text ->
                onAddCustomPost(author, text)
                showAddPostDialog = false
            }
        )
    }
}

@Composable
private fun DemoPostCard(
    post: FeedPost,
    decision: PostFilterDecision,
    isLiked: Boolean,
    commentCount: Int,
    onToggleLike: () -> Unit,
    onAddComment: () -> Unit,
    compactNested: Boolean = false
) {
    val isRepresentative = decision.action == FilterAction.ALLOW_REPRESENTATIVE
    Card(
        shape = RoundedCornerShape(if (compactNested) 14.dp else 18.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        border = BorderStroke(
            width = 1.dp,
            color = if (isRepresentative) {
                MaterialTheme.colorScheme.primary.copy(alpha = 0.35f)
            } else {
                MaterialTheme.colorScheme.outlineVariant
            }
        ),
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(
            modifier = Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Box(
                    modifier = Modifier
                        .size(38.dp)
                        .clip(CircleShape)
                        .background(MaterialTheme.colorScheme.primary.copy(alpha = 0.14f)),
                    contentAlignment = Alignment.Center
                ) {
                    Text(
                        text = post.author.firstOrNull()?.toString() ?: "م",
                        style = MaterialTheme.typography.titleSmall,
                        color = MaterialTheme.colorScheme.primary
                    )
                }
                Column {
                    Text(
                        text = post.author,
                        style = MaterialTheme.typography.titleSmall,
                        color = MaterialTheme.colorScheme.onSurface
                    )
                    Text(
                        text = "${post.sourceLabel} • ${post.timestampLabel}",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }

            Text(
                text = post.text,
                style = MaterialTheme.typography.bodyLarge,
                color = MaterialTheme.colorScheme.onSurface
            )

            if (isRepresentative && !compactNested) {
                Surface(
                    shape = RoundedCornerShape(50),
                    color = MaterialTheme.colorScheme.primary.copy(alpha = 0.12f)
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(5.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Outlined.Verified,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.size(14.dp)
                        )
                        Text(
                            text = stringResource(R.string.browsing_representative_badge),
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.primary
                        )
                    }
                }
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                TextButton(onClick = onToggleLike) {
                    Icon(
                        imageVector = Icons.Outlined.ThumbUp,
                        contentDescription = "إعجاب",
                        tint = if (isLiked) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.size(16.dp)
                    )
                    Spacer(modifier = Modifier.width(5.dp))
                    Text(
                        text = if (isLiked) "أعجبني" else "إعجاب",
                        style = MaterialTheme.typography.labelMedium,
                        color = if (isLiked) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                TextButton(onClick = onAddComment) {
                    Icon(
                        imageVector = Icons.AutoMirrored.Outlined.Chat,
                        contentDescription = "تعليق",
                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.size(16.dp)
                    )
                    Spacer(modifier = Modifier.width(5.dp))
                    Text(
                        text = if (commentCount > 0) "تعليق ($commentCount)" else "تعليق",
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
        }
    }
}

@Composable
private fun DemoAddPostDialog(
    onDismiss: () -> Unit,
    onAdd: (String, String) -> Unit
) {
    var author by remember { mutableStateOf("منشوري الجديد") }
    var text by remember { mutableStateOf("") }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = {
            Text(
                text = "إنشاء منشور في المعاينة المحلية",
                style = MaterialTheme.typography.titleLarge
            )
        },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text(
                    text = "اكتب نصًا عربيًا أو إنجليزيًا لترى كيف يحلّله محرك ONNX المحلي فورًا.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                OutlinedTextField(
                    value = author,
                    onValueChange = { author = it },
                    label = { Text("الاسم") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                OutlinedTextField(
                    value = text,
                    onValueChange = { text = it },
                    label = { Text("بم تفكر؟") },
                    minLines = 3,
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("custom_post_text_input")
                )
            }
        },
        confirmButton = {
            Button(
                onClick = { onAdd(author, text) },
                enabled = text.trim().length >= 8
            ) {
                Text("نشر وتحليل")
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text("إلغاء")
            }
        }
    )
}
