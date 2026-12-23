package com.jarvis.pocket.v2.ui.inbox

import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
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
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.Bookmark
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Description
import androidx.compose.material.icons.rounded.Image
import androidx.compose.material.icons.rounded.Inbox
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.TouchApp
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FloatingActionButton
import androidx.compose.material3.FloatingActionButtonDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.jarvis.pocket.v2.domain.model.ArchiveItem
import com.jarvis.pocket.v2.ui.AppUiState
import com.jarvis.pocket.v2.ui.AppViewModel
import com.jarvis.pocket.v2.ui.components.EditorialScoreColumn
import com.jarvis.pocket.v2.ui.components.EditorialTabStrip
import com.jarvis.pocket.v2.ui.components.EmptyPlaceholder
import com.jarvis.pocket.v2.ui.components.StatusDotBar
import com.jarvis.pocket.v2.ui.theme.JarvisTheme
import kotlinx.coroutines.launch
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun InboxScreen(
    ui: AppUiState,
    vm: AppViewModel,
    onOpenCard: (Long) -> Unit,
    onOpenDemo: () -> Unit,
    onGoSettings: () -> Unit
) {
    val c = JarvisTheme.colors
    var searchOpen by remember { mutableStateOf(false) }
    var query by remember { mutableStateOf("") }
    var selectedApp by remember { mutableStateOf("") }
    var selectedCategory by remember { mutableStateOf("") }
    var showFeedSheet by remember { mutableStateOf(false) }
    var deleteCandidate by remember { mutableStateOf<ArchiveItem?>(null) }

    LaunchedEffect(searchOpen, query, selectedApp, selectedCategory, ui.items) {
        if (!searchOpen || (query.isBlank() && selectedApp.isBlank() && selectedCategory.isBlank())) {
            vm.clearInboxSearch()
        } else {
            vm.updateInboxSearch(query, selectedApp, selectedCategory)
        }
    }

    val scoringEnabled = ui.scoringState.enabled
    val pagerState = rememberPagerState(initialPage = 0, pageCount = { 2 })
    val scope = rememberCoroutineScope()

    val modelReady = ui.effectiveMainReady
    val showDots = !modelReady || !ui.a11yReady || !ui.orbReadySafe()
    val autopilotOn = ui.automation.autopilotEnabled

    Box(modifier = Modifier.fillMaxSize()) {
        Column(modifier = Modifier.fillMaxSize()) {
            // 极简画廊顶栏：大号标题 + 克制文字式驾驶模式切换 + 搜索
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(start = 20.dp, end = 12.dp, top = 16.dp, bottom = 6.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = "收件箱",
                    style = MaterialTheme.typography.headlineMedium,
                    color = c.textPrimary,
                    modifier = Modifier.weight(1f)
                )
                if (ui.busyIngest) {
                    CircularProgressIndicator(
                        modifier = Modifier.size(16.dp),
                        strokeWidth = 2.dp,
                        color = c.accent
                    )
                    Spacer(Modifier.width(10.dp))
                }
                Row(
                    modifier = Modifier
                        .clip(RoundedCornerShape(8.dp))
                        .clickable { vm.toggleAutopilot(!autopilotOn) }
                        .padding(horizontal = 8.dp, vertical = 6.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Icon(
                        imageVector = if (autopilotOn) Icons.Rounded.AutoAwesome else Icons.Rounded.TouchApp,
                        contentDescription = null,
                        tint = if (autopilotOn) c.accent else c.textMuted,
                        modifier = Modifier.size(15.dp)
                    )
                    Spacer(Modifier.width(5.dp))
                    Text(
                        text = if (autopilotOn) "无人驾驶" else "手动",
                        style = MaterialTheme.typography.labelMedium,
                        fontWeight = if (autopilotOn) FontWeight.SemiBold else FontWeight.Medium,
                        color = if (autopilotOn) c.accent else c.textSecondary
                    )
                }
                IconButton(onClick = {
                    searchOpen = !searchOpen
                    if (!searchOpen) {
                        query = ""
                        selectedApp = ""
                        selectedCategory = ""
                        vm.clearInboxSearch()
                    }
                }) {
                    Icon(
                        imageVector = if (searchOpen) Icons.Rounded.Close else Icons.Rounded.Search,
                        contentDescription = "搜索",
                        tint = c.textPrimary
                    )
                }
            }

            AnimatedVisibility(
                visible = searchOpen,
                enter = expandVertically(tween(200, easing = FastOutSlowInEasing)) + fadeIn(tween(180)),
                exit = shrinkVertically(tween(160)) + fadeOut(tween(120))
            ) {
                Column(modifier = Modifier.fillMaxWidth()) {
                    OutlinedTextField(
                        value = query,
                        onValueChange = { query = it },
                        placeholder = { Text("搜索标题、结论或正文", style = MaterialTheme.typography.bodyMedium) },
                        singleLine = true,
                        shape = RoundedCornerShape(12.dp),
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 20.dp, vertical = 4.dp)
                    )
                    if (ui.filterApps.isNotEmpty() || ui.filterCategories.isNotEmpty()) {
                        LazyRow(
                            modifier = Modifier.fillMaxWidth(),
                            contentPadding = PaddingValues(horizontal = 20.dp, vertical = 4.dp),
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            items(ui.filterApps, key = { "app_$it" }) { app ->
                                FilterChip(
                                    selected = selectedApp == app,
                                    onClick = { selectedApp = if (selectedApp == app) "" else app },
                                    label = { Text(app, style = MaterialTheme.typography.labelSmall) }
                                )
                            }
                            items(ui.filterCategories, key = { "cat_$it" }) { cat ->
                                FilterChip(
                                    selected = selectedCategory == cat,
                                    onClick = { selectedCategory = if (selectedCategory == cat) "" else cat },
                                    label = { Text(cat, style = MaterialTheme.typography.labelSmall) }
                                )
                            }
                        }
                    }
                }
            }

            // 杂志下划线标签栏（与 HorizontalPager 双向联动）
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.Bottom
            ) {
                EditorialTabStrip(
                    tabs = listOf("全部", "收藏"),
                    selectedIndex = pagerState.currentPage,
                    onSelect = { idx -> scope.launch { pagerState.animateScrollToPage(idx) } },
                    modifier = Modifier.weight(1f)
                )
            }

            if (showDots) {
                StatusDotBar(
                    modelReady = modelReady,
                    a11yReady = ui.a11yReady,
                    orbReady = ui.orbRunning,
                    onFixModel = onGoSettings,
                    onFixA11y = onGoSettings,
                    onFixOrb = {
                        if (ui.orbPermitted) vm.toggleOrbService() else onGoSettings()
                    },
                    modifier = Modifier.padding(horizontal = 20.dp, vertical = 10.dp)
                )
            }

            HorizontalPager(
                state = pagerState,
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth()
            ) { page ->
                val searchActive = searchOpen && (query.isNotBlank() || selectedApp.isNotBlank() || selectedCategory.isNotBlank())
                val baseList = if (searchActive) (ui.searchResults ?: emptyList()) else ui.items
                val pageFiltered = remember(baseList, page) {
                    if (page == 1) baseList.filter { it.fav } else baseList
                }
                val pageGrouped = remember(pageFiltered) { groupByDay(pageFiltered) }

                if (pageGrouped.isEmpty()) {
                    val emptyTitle = when {
                        searchActive -> "未找到匹配内容"
                        page == 1 -> "暂无收藏"
                        else -> "收件箱为空"
                    }
                    Column(
                        modifier = Modifier.fillMaxSize(),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.Center
                    ) {
                        EmptyPlaceholder(
                            icon = Icons.Rounded.Inbox,
                            title = emptyTitle,
                            subtitle = if (searchActive) "换个关键词或筛选条件试试" else "点右下角 + 添加，或从其他应用分享进来"
                        )
                        if (ui.items.isEmpty() && !searchActive) {
                            TextButton(onClick = onOpenDemo) {
                                Text("浏览示例卡片", color = c.accent, style = MaterialTheme.typography.labelMedium)
                            }
                        }
                    }
                } else {
                    LazyColumn(
                        modifier = Modifier.fillMaxSize(),
                        contentPadding = PaddingValues(top = 6.dp, bottom = 96.dp)
                    ) {
                        for ((dayLabel, dayItems) in pageGrouped) {
                            item(key = "day_${page}_$dayLabel") {
                                Text(
                                    text = dayLabel,
                                    style = MaterialTheme.typography.labelMedium,
                                    color = c.textMuted,
                                    modifier = Modifier.padding(start = 20.dp, end = 20.dp, top = 18.dp, bottom = 4.dp)
                                )
                            }
                            itemsIndexed(dayItems, key = { _, it -> "${page}_${it.id}" }) { idx, item ->
                                EditorialFeedRow(
                                    item = item,
                                    showScoring = scoringEnabled,
                                    onClick = { onOpenCard(item.id) },
                                    onLongClick = { deleteCandidate = item }
                                )
                                if (idx < dayItems.lastIndex) {
                                    HorizontalDivider(
                                        thickness = 0.5.dp,
                                        color = c.hairline,
                                        modifier = Modifier.padding(horizontal = 20.dp)
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }

        FloatingActionButton(
            onClick = { showFeedSheet = true },
            shape = CircleShape,
            containerColor = c.accent,
            contentColor = MaterialTheme.colorScheme.onPrimary,
            elevation = FloatingActionButtonDefaults.elevation(defaultElevation = 2.dp, pressedElevation = 4.dp),
            modifier = Modifier
                .align(Alignment.BottomEnd)
                .padding(end = 20.dp, bottom = 20.dp)
        ) {
            Icon(Icons.Rounded.Add, contentDescription = "添加内容")
        }
    }

    if (showFeedSheet) {
        FeedInputSheet(
            ui = ui,
            onDismiss = { showFeedSheet = false },
            onSubmitText = { text, sid ->
                showFeedSheet = false
                vm.submitTextOrUrl(text, sid, forceRedo = false, onOpenItem = onOpenCard)
            },
            onSubmitImages = { uris, sid ->
                showFeedSheet = false
                vm.submitImages(uris, sid, onOpenItem = onOpenCard)
            },
            onSubmitFile = { uri, sid ->
                showFeedSheet = false
                vm.submitTextFile(uri, sid, onOpenItem = onOpenCard)
            }
        )
    }

    ui.duplicatePrompt?.let { dup ->
        AlertDialog(
            onDismissRequest = { vm.dismissDuplicatePrompt() },
            title = { Text("24 小时内已分析过") },
            text = {
                Text(
                    buildString {
                        append(if (dup.hit.matchedByUrl) "检测到相同文章链接" else "检测到相同正文内容")
                        if (dup.hit.summary.isNotBlank()) append("：\n${dup.hit.summary}")
                    }
                )
            },
            confirmButton = {
                TextButton(onClick = {
                    val target = dup.hit.itemId
                    vm.dismissDuplicatePrompt()
                    onOpenCard(target)
                }) { Text("查看旧卡片") }
            },
            dismissButton = {
                TextButton(onClick = {
                    vm.submitTextOrUrl(dup.rawText, dup.skillId, forceRedo = true, onOpenItem = onOpenCard)
                }) { Text("重新分析") }
            }
        )
    }

    deleteCandidate?.let { target ->
        AlertDialog(
            onDismissRequest = { deleteCandidate = null },
            title = { Text("删除这条归档？") },
            text = { Text(target.title.ifBlank { target.latestOneLine }.take(40)) },
            confirmButton = {
                TextButton(onClick = {
                    vm.deleteItem(target.id)
                    deleteCandidate = null
                }) { Text("删除", color = c.toneLow) }
            },
            dismissButton = {
                TextButton(onClick = { deleteCandidate = null }) { Text("取消") }
            }
        )
    }
}

private fun AppUiState.orbReadySafe(): Boolean = orbRunning

/**
 * 画廊编辑风目录行：去框套框，高留白 + 发丝分隔线 + 右侧等宽大数字评分。
 */
@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun EditorialFeedRow(
    item: ArchiveItem,
    showScoring: Boolean,
    onClick: () -> Unit,
    onLongClick: () -> Unit
) {
    val c = JarvisTheme.colors
    val timeStr = remember(item.createdAt) {
        SimpleDateFormat("HH:mm", Locale.CHINA).format(Date(item.createdAt))
    }

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .combinedClickable(onClick = onClick, onLongClick = onLongClick)
            .padding(horizontal = 20.dp, vertical = 16.dp),
        verticalAlignment = Alignment.Top
    ) {
        Column(modifier = Modifier.weight(1f)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    text = item.title.ifBlank { "无标题内容" },
                    style = MaterialTheme.typography.titleMedium,
                    color = c.textPrimary,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f)
                )
                if (item.fav) {
                    Spacer(Modifier.width(6.dp))
                    Icon(
                        imageVector = Icons.Rounded.Bookmark,
                        contentDescription = null,
                        tint = c.accent,
                        modifier = Modifier.size(15.dp)
                    )
                }
            }

            if (item.latestOneLine.isNotBlank()) {
                Spacer(Modifier.height(6.dp))
                Text(
                    text = item.latestOneLine,
                    style = MaterialTheme.typography.bodyMedium,
                    color = c.textSecondary,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )
            }

            Spacer(Modifier.height(8.dp))
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Text(
                    text = buildString {
                        append(item.appName.ifBlank { "分享" })
                        if (item.mediaPaths.isNotEmpty()) append(" · 图")
                        append(" · ").append(timeStr)
                    },
                    style = MaterialTheme.typography.labelSmall,
                    color = c.textMuted,
                    maxLines = 1
                )
                if (showScoring && item.latestFlags.isNotEmpty()) {
                    Text(
                        text = item.latestFlags.first(),
                        style = MaterialTheme.typography.labelSmall,
                        color = c.flagText,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }
        }

        if (showScoring && item.latestTotal >= 0) {
            Spacer(Modifier.width(16.dp))
            EditorialScoreColumn(
                score = item.latestTotal,
                grade = item.latestGrade,
                tone = item.latestTone,
                modifier = Modifier.padding(top = 2.dp)
            )
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun FeedInputSheet(
    ui: AppUiState,
    onDismiss: () -> Unit,
    onSubmitText: (String, String?) -> Unit,
    onSubmitImages: (List<Uri>, String?) -> Unit,
    onSubmitFile: (Uri, String?) -> Unit
) {
    val c = JarvisTheme.colors
    var text by remember { mutableStateOf("") }
    var selectedSkillId by remember(ui.activeSkillId) {
        mutableStateOf(ui.activeSkillId.ifBlank { ui.skills.firstOrNull()?.id })
    }

    val imagePicker = rememberLauncherForActivityResult(
        ActivityResultContracts.GetMultipleContents()
    ) { uris ->
        if (uris.isNotEmpty()) onSubmitImages(uris, selectedSkillId)
    }

    val filePicker = rememberLauncherForActivityResult(
        ActivityResultContracts.OpenDocument()
    ) { uri ->
        if (uri != null) onSubmitFile(uri, selectedSkillId)
    }

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        containerColor = c.canvas
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 20.dp)
                .padding(bottom = 28.dp)
        ) {
            Text(
                text = "新增分析",
                style = MaterialTheme.typography.titleLarge,
                color = c.textPrimary
            )
            Spacer(Modifier.height(10.dp))

            if (ui.skills.isNotEmpty()) {
                LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    items(ui.skills, key = { it.id }) { s ->
                        FilterChip(
                            selected = selectedSkillId == s.id,
                            onClick = { selectedSkillId = s.id },
                            label = { Text(s.name, maxLines = 1) }
                        )
                    }
                }
                Spacer(Modifier.height(10.dp))
            }

            OutlinedTextField(
                value = text,
                onValueChange = { text = it },
                placeholder = { Text("粘贴文章链接或正文") },
                minLines = 4,
                maxLines = 8,
                shape = RoundedCornerShape(12.dp),
                modifier = Modifier.fillMaxWidth()
            )
            Spacer(Modifier.height(14.dp))

            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                OutlinedButton(
                    onClick = { imagePicker.launch("image/*") },
                    modifier = Modifier.weight(1f),
                    shape = RoundedCornerShape(10.dp)
                ) {
                    Icon(Icons.Rounded.Image, null, Modifier.size(18.dp))
                    Spacer(Modifier.width(6.dp))
                    Text("选图片")
                }
                OutlinedButton(
                    onClick = { filePicker.launch(arrayOf("text/*", "application/json")) },
                    modifier = Modifier.weight(1f),
                    shape = RoundedCornerShape(10.dp)
                ) {
                    Icon(Icons.Rounded.Description, null, Modifier.size(18.dp))
                    Spacer(Modifier.width(6.dp))
                    Text("选文件")
                }
                Button(
                    onClick = { if (text.isNotBlank()) onSubmitText(text, selectedSkillId) },
                    enabled = text.isNotBlank(),
                    modifier = Modifier.weight(1f),
                    shape = RoundedCornerShape(10.dp)
                ) {
                    Text("分析")
                }
            }
        }
    }
}

private fun groupByDay(items: List<ArchiveItem>): List<Pair<String, List<ArchiveItem>>> {
    val map = LinkedHashMap<String, MutableList<ArchiveItem>>()
    val fmt = SimpleDateFormat("M月d日", Locale.CHINA)
    val now = Calendar.getInstance()
    val todayY = now.get(Calendar.YEAR)
    val todayD = now.get(Calendar.DAY_OF_YEAR)
    now.add(Calendar.DAY_OF_YEAR, -1)
    val yestY = now.get(Calendar.YEAR)
    val yestD = now.get(Calendar.DAY_OF_YEAR)

    val cal = Calendar.getInstance()
    for (item in items) {
        cal.timeInMillis = item.createdAt
        val y = cal.get(Calendar.YEAR)
        val d = cal.get(Calendar.DAY_OF_YEAR)
        val label = when {
            y == todayY && d == todayD -> "今天"
            y == yestY && d == yestD -> "昨天"
            else -> fmt.format(Date(item.createdAt))
        }
        map.getOrPut(label) { ArrayList() }.add(item)
    }
    return map.entries.map { it.key to it.value }
}
