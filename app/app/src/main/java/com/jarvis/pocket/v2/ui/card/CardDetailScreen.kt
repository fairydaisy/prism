package com.jarvis.pocket.v2.ui.card

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.graphics.BitmapFactory
import android.net.Uri
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.Bookmark
import androidx.compose.material.icons.rounded.BookmarkBorder
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.ExpandLess
import androidx.compose.material.icons.rounded.ExpandMore
import androidx.compose.material.icons.rounded.Flag
import androidx.compose.material.icons.rounded.MoreVert
import androidx.compose.material.icons.rounded.OpenInBrowser
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Share
import androidx.compose.material.icons.rounded.Sync
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.jarvis.pocket.v2.domain.model.AnalysisRecord
import com.jarvis.pocket.v2.domain.model.ArchiveItem
import com.jarvis.pocket.v2.ui.AppUiState
import com.jarvis.pocket.v2.ui.AppViewModel
import com.jarvis.pocket.v2.ui.components.ScoreBadge
import com.jarvis.pocket.v2.ui.components.SurfaceCard
import com.jarvis.pocket.v2.ui.components.tierToneColor
import com.jarvis.pocket.v2.ui.theme.JarvisTheme
import com.jarvis.pocket.v2.util.CardImageRenderer
import com.jarvis.pocket.v2.util.NoteSyncClient
import java.io.File

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun CardDetailScreen(
    itemId: Long,
    isDemo: Boolean,
    ui: AppUiState,
    vm: AppViewModel,
    onBack: () -> Unit
) {
    val c = JarvisTheme.colors
    val ctx = LocalContext.current
    val cardState by vm.card.collectAsState()

    LaunchedEffect(itemId, isDemo) {
        if (!isDemo) vm.loadCard(itemId)
    }

    val (item, analyses) = if (isDemo) {
        vm.createDemoCardJson()
    } else {
        cardState.item to cardState.analyses
    }

    var selectedSkillId by remember(analyses) { mutableStateOf(analyses.firstOrNull()?.skillId.orEmpty()) }
    var readerTab by remember { mutableIntStateOf(0) } // 0 解读 / 1 原文
    var showRawText by remember { mutableStateOf(false) }
    var showMenu by remember { mutableStateOf(false) }
    var showSkillPicker by remember { mutableStateOf(false) }
    var showDeleteConfirm by remember { mutableStateOf(false) }

    val activeRec = analyses.firstOrNull { it.skillId == selectedSkillId } ?: analyses.firstOrNull()
    val skillMap = remember(ui.skills) { ui.skills.associateBy { it.id } }

    Scaffold(
        containerColor = c.canvas,
        topBar = {
            TopAppBar(
                colors = TopAppBarDefaults.topAppBarColors(containerColor = c.canvas),
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(Icons.AutoMirrored.Rounded.ArrowBack, contentDescription = "返回", tint = c.textPrimary)
                    }
                },
                title = {
                    Text(
                        text = if (isDemo) "示例卡片" else (item?.appName?.ifBlank { "详情" } ?: "详情"),
                        style = MaterialTheme.typography.titleMedium,
                        color = c.textPrimary
                    )
                },
                actions = {
                    if (!isDemo && item != null) {
                        IconButton(onClick = { vm.toggleFav(item.id, !item.fav) }) {
                            Icon(
                                imageVector = if (item.fav) Icons.Rounded.Bookmark else Icons.Rounded.BookmarkBorder,
                                contentDescription = "收藏",
                                tint = if (item.fav) c.accent else c.textPrimary
                            )
                        }
                        IconButton(onClick = { showSkillPicker = true }) {
                            Icon(Icons.Rounded.Refresh, contentDescription = "换技能重评", tint = c.textPrimary)
                        }
                        Box {
                            IconButton(onClick = { showMenu = true }) {
                                Icon(Icons.Rounded.MoreVert, contentDescription = "更多", tint = c.textPrimary)
                            }
                            DropdownMenu(expanded = showMenu, onDismissRequest = { showMenu = false }) {
                                DropdownMenuItem(
                                    text = { Text("复制 Markdown") },
                                    leadingIcon = { Icon(Icons.Rounded.ContentCopy, null) },
                                    onClick = {
                                        showMenu = false
                                        val sName = activeRec?.let { skillMap[it.skillId]?.name.orEmpty() }.orEmpty()
                                        val md = NoteSyncClient.formatMarkdown(item, activeRec, sName)
                                        copyText(ctx, md)
                                        vm.showToast("已复制 Markdown")
                                    }
                                )
                                if (activeRec != null) {
                                    DropdownMenuItem(
                                        text = { Text("分享长图") },
                                        leadingIcon = { Icon(Icons.Rounded.Share, null) },
                                        onClick = {
                                            showMenu = false
                                            CardImageRenderer.shareLongImage(ctx, item, activeRec)
                                        }
                                    )
                                }
                                DropdownMenuItem(
                                    text = { Text("推送到笔记库") },
                                    leadingIcon = { Icon(Icons.Rounded.Sync, null) },
                                    onClick = {
                                        showMenu = false
                                        vm.pushToNotes(item.id, activeRec?.skillId)
                                    }
                                )
                                DropdownMenuItem(
                                    text = { Text("删除", color = c.toneLow) },
                                    leadingIcon = { Icon(Icons.Rounded.DeleteOutline, null, tint = c.toneLow) },
                                    onClick = {
                                        showMenu = false
                                        showDeleteConfirm = true
                                    }
                                )
                            }
                        }
                    }
                }
            )
        }
    ) { padding ->
        if (item == null) {
            Box(Modifier.fillMaxSize().padding(padding), contentAlignment = Alignment.Center) {
                Text("未找到记录", color = c.textMuted)
            }
            return@Scaffold
        }

        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding)
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 18.dp, vertical = 8.dp)
        ) {
            if (cardState.loading) {
                SurfaceCard(modifier = Modifier.padding(bottom = 12.dp)) {
                    Row(
                        modifier = Modifier.padding(14.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        CircularProgressIndicator(Modifier.size(18.dp), strokeWidth = 2.dp, color = c.accent)
                        Spacer(Modifier.width(12.dp))
                        Text("正在重新分析…", style = MaterialTheme.typography.bodyMedium, modifier = Modifier.weight(1f))
                        TextButton(onClick = { vm.cancelCardWork() }) { Text("取消") }
                    }
                }
            }

            // 标题与元信息
            if (item.title.isNotBlank()) {
                Text(
                    text = item.title,
                    style = MaterialTheme.typography.headlineMedium,
                    color = c.textPrimary
                )
                Spacer(Modifier.height(6.dp))
            }
            val subLine = listOf(item.appName, item.author).filter { it.isNotBlank() }.joinToString(" · ")
            if (subLine.isNotBlank()) {
                Text(subLine, style = MaterialTheme.typography.labelMedium, color = c.textMuted)
                Spacer(Modifier.height(6.dp))
            }

            // 路由元数据标签（类型 / 技能 / 评分方案）
            if (activeRec != null) {
                val routedCat = activeRec.card.optString("routedCategory").trim()
                val sName = skillMap[activeRec.skillId]?.name.orEmpty()
                val rName = if (ui.scoringState.enabled) activeRec.card.optString("rubricName").trim() else ""
                val chips = buildList {
                    if (routedCat.isNotBlank()) add("智能识别 · $routedCat")
                    if (sName.isNotBlank()) add(sName)
                    if (rName.isNotBlank()) add(rName)
                }
                if (chips.isNotEmpty()) {
                    LazyRow(
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                        modifier = Modifier.padding(bottom = 12.dp)
                    ) {
                        items(chips) { label ->
                            Surface(
                                shape = RoundedCornerShape(8.dp),
                                color = c.card,
                                border = BorderStroke(1.dp, c.hairline)
                            ) {
                                Text(
                                    text = label,
                                    style = MaterialTheme.typography.labelSmall,
                                    color = c.textSecondary,
                                    modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp)
                                )
                            }
                        }
                    }
                }
            }

            // 切换到多个技能结果
            if (analyses.size >= 2) {
                LazyRow(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    modifier = Modifier.padding(bottom = 12.dp)
                ) {
                    items(analyses, key = { it.id }) { rec ->
                        val sName = skillMap[rec.skillId]?.name ?: rec.skillId
                        val lbl = if (ui.scoringState.enabled && rec.total >= 0) "$sName · ${rec.total}" else sName
                        FilterChip(
                            selected = rec.skillId == activeRec?.skillId,
                            onClick = { selectedSkillId = rec.skillId },
                            label = { Text(lbl) }
                        )
                    }
                }
            }

            // 视图切换：解读 / 原文
            val hasSource = item.cleanText.isNotBlank() || item.rawText.isNotBlank()
            if (hasSource) {
                SingleChoiceSegmentedButtonRow(modifier = Modifier.fillMaxWidth().padding(bottom = 14.dp)) {
                    SegmentedButton(
                        selected = readerTab == 0,
                        onClick = { readerTab = 0 },
                        shape = SegmentedButtonDefaults.itemShape(0, 2)
                    ) { Text("解析结果") }
                    SegmentedButton(
                        selected = readerTab == 1,
                        onClick = { readerTab = 1 },
                        shape = SegmentedButtonDefaults.itemShape(1, 2)
                    ) {
                        val len = item.formattedText.ifBlank { item.cleanText }.length
                        Text("干净原文 ($len 字)")
                    }
                }
            }

            if (readerTab == 0) {
                // 条件评分区（评分插件开启且当前分析包含有效分时展示）
                if (activeRec != null && activeRec.total >= 0 && (ui.scoringState.enabled || isDemo)) {
                    ScoringSummaryBlock(activeRec)
                    Spacer(Modifier.height(14.dp))
                }

                // 截图缩略预览
                item.mediaPaths.firstOrNull()?.let { path ->
                    val bmp = remember(path) {
                        val f = File(path)
                        if (f.exists()) BitmapFactory.decodeFile(f.absolutePath) else null
                    }
                    if (bmp != null) {
                        Image(
                            bitmap = bmp.asImageBitmap(),
                            contentDescription = null,
                            contentScale = ContentScale.FillWidth,
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(14.dp))
                                .padding(bottom = 14.dp)
                        )
                    }
                }

                if (activeRec != null) {
                    AnalysisSectionsBody(activeRec)
                    val verifyArr = activeRec.card.optJSONArray("verifySources")
                    if (verifyArr != null && verifyArr.length() > 0) {
                        Spacer(Modifier.height(12.dp))
                        SurfaceCard {
                            Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                Text("参考来源", style = MaterialTheme.typography.titleMedium, color = c.textPrimary)
                                for (i in 0 until verifyArr.length()) {
                                    val src = verifyArr.optJSONObject(i) ?: continue
                                    val sUrl = src.optString("url").trim()
                                    val sTitle = src.optString("title", sUrl).trim()
                                    if (sUrl.isBlank()) continue
                                    OutlinedButton(
                                        onClick = {
                                            runCatching { ctx.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(sUrl))) }
                                        },
                                        shape = RoundedCornerShape(10.dp),
                                        modifier = Modifier.fillMaxWidth()
                                    ) {
                                        Icon(Icons.Rounded.OpenInBrowser, null, Modifier.size(16.dp))
                                        Spacer(Modifier.width(8.dp))
                                        Text(sTitle, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
                                    }
                                }
                            }
                        }
                    }
                }

                if (item.url.isNotBlank()) {
                    Spacer(Modifier.height(10.dp))
                    OutlinedButton(
                        onClick = {
                            runCatching { ctx.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(item.url))) }
                        },
                        shape = RoundedCornerShape(12.dp)
                    ) {
                        Icon(Icons.Rounded.OpenInBrowser, null, Modifier.size(18.dp))
                        Spacer(Modifier.width(8.dp))
                        Text("在浏览器打开原文")
                    }
                }
                if (activeRec != null) {
                    val meta = activeRec.card.optJSONObject("meta")
                    val modelLabel = meta?.optString("model").orEmpty().ifBlank { activeRec.model }
                    val elapsedMs = meta?.optLong("elapsedMs", 0L) ?: 0L
                    val totalTokens = meta?.optInt("totalTokens", 0) ?: 0
                    val parts = buildList {
                        if (modelLabel.isNotBlank()) add(modelLabel)
                        if (elapsedMs > 0L) add(String.format(java.util.Locale.US, "%.1fs", elapsedMs / 1000.0))
                        if (totalTokens > 0) add(String.format(java.util.Locale.US, "%,d tokens", totalTokens))
                    }
                    if (parts.isNotEmpty()) {
                        Spacer(Modifier.height(14.dp))
                        Text(
                            text = parts.joinToString(" · "),
                            style = MaterialTheme.typography.labelSmall,
                            color = c.textMuted
                        )
                    }
                }
            } else {
                // Reader 模式干净原文 + 按需 AI 精修排版
                SourceReaderTab(
                    item = item,
                    showRaw = showRawText,
                    formattingAi = cardState.formattingAi,
                    onToggleRaw = { showRawText = !showRawText },
                    onAiFormat = { vm.formatCardRawWithAi(item.id) }
                )
            }

            Spacer(Modifier.height(40.dp))
        }
    }

    if (showSkillPicker && item != null) {
        AlertDialog(
            onDismissRequest = { showSkillPicker = false },
            title = { Text("选择分析技能") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    for (s in ui.skills) {
                        TextButton(
                            onClick = {
                                showSkillPicker = false
                                vm.reanalyzeCard(item.id, s.id)
                            },
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Text(s.name, modifier = Modifier.weight(1f), color = c.textPrimary)
                        }
                    }
                }
            },
            confirmButton = {},
            dismissButton = { TextButton(onClick = { showSkillPicker = false }) { Text("关闭") } }
        )
    }

    if (showDeleteConfirm && item != null) {
        AlertDialog(
            onDismissRequest = { showDeleteConfirm = false },
            title = { Text("删除这条归档？") },
            confirmButton = {
                TextButton(onClick = {
                    showDeleteConfirm = false
                    vm.deleteItem(item.id)
                    onBack()
                }) { Text("删除", color = c.toneLow) }
            },
            dismissButton = { TextButton(onClick = { showDeleteConfirm = false }) { Text("取消") } }
        )
    }
}

@Composable
private fun ScoringSummaryBlock(rec: AnalysisRecord) {
    val c = JarvisTheme.colors
    val toneColor = tierToneColor(rec.tierTone)
    val dimNamesJson = rec.card.optJSONObject("dimensionNames")
    val rubricName = rec.card.optString("rubricName")
    var expanded by remember(rec.id) { mutableStateOf(false) }

    SurfaceCard(
        modifier = if (rec.dimensionScores.isNotEmpty()) {
            Modifier.clickable { expanded = !expanded }
        } else Modifier
    ) {
        Column(modifier = Modifier.padding(horizontal = 16.dp, vertical = 12.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    text = "${rec.total}",
                    style = MaterialTheme.typography.headlineMedium,
                    color = toneColor,
                    fontWeight = FontWeight.Bold
                )
                Spacer(Modifier.width(10.dp))
                ScoreBadge(rec.total, rec.grade, rec.tierTone)
                Spacer(Modifier.weight(1f))
                if (rubricName.isNotBlank()) {
                    Text(rubricName, style = MaterialTheme.typography.labelSmall, color = c.textMuted)
                }
                if (rec.dimensionScores.isNotEmpty()) {
                    Spacer(Modifier.width(4.dp))
                    Icon(
                        imageVector = if (expanded) Icons.Rounded.ExpandLess else Icons.Rounded.ExpandMore,
                        contentDescription = if (expanded) "收起维度" else "展开维度",
                        tint = c.textMuted,
                        modifier = Modifier.size(18.dp)
                    )
                }
            }

            if (rec.flags.isNotEmpty()) {
                Spacer(Modifier.height(8.dp))
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Icon(Icons.Rounded.Flag, null, tint = c.flagText, modifier = Modifier.size(14.dp))
                    Spacer(Modifier.width(6.dp))
                    Text(
                        text = rec.flags.joinToString(" · "),
                        style = MaterialTheme.typography.labelMedium,
                        color = c.flagText
                    )
                }
            }

            if (expanded && rec.dimensionScores.isNotEmpty()) {
                Spacer(Modifier.height(12.dp))
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    for ((k, v) in rec.dimensionScores) {
                        val label = dimNamesJson?.optString(k)?.takeIf { it.isNotBlank() } ?: k
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text(
                                text = label,
                                style = MaterialTheme.typography.labelMedium,
                                color = c.textSecondary,
                                modifier = Modifier.width(82.dp)
                            )
                            LinearProgressIndicator(
                                progress = { (v.coerceIn(0, 100) / 100f) },
                                color = toneColor,
                                trackColor = c.cardMuted,
                                modifier = Modifier
                                    .weight(1f)
                                    .height(6.dp)
                                    .clip(RoundedCornerShape(4.dp))
                            )
                            Spacer(Modifier.width(10.dp))
                            Text(
                                text = "$v",
                                style = MaterialTheme.typography.labelMedium,
                                color = c.textPrimary,
                                modifier = Modifier.width(28.dp)
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun AnalysisSectionsBody(rec: AnalysisRecord) {
    val c = JarvisTheme.colors
    val oneLine = rec.card.optString("oneLine").trim()
    if (oneLine.isNotBlank()) {
        Surface(
            shape = RoundedCornerShape(14.dp),
            color = c.accentSoft,
            modifier = Modifier.fillMaxWidth().padding(bottom = 14.dp)
        ) {
            Text(
                text = oneLine,
                style = MaterialTheme.typography.bodyLarge,
                color = c.textPrimary,
                fontWeight = FontWeight.Medium,
                modifier = Modifier.padding(14.dp)
            )
        }
    }

    val secs = rec.card.optJSONObject("sections")
    if (secs != null) {
        val labelMap = linkedMapOf(
            "nutrition" to "信息营养",
            "skeleton" to "论证骨架",
            "evidence" to "证据审计",
            "rhetoric" to "修辞与话术",
            "intent" to "潜在意图",
            "rebuttal" to "最强反驳"
        )
        val keys = secs.keys()
        while (keys.hasNext()) {
            val k = keys.next()
            if (k == "questions") continue
            val valStr = secs.optString(k).trim()
            if (valStr.isBlank() || valStr == "null") continue
            SectionParagraph(labelMap[k] ?: k, valStr)
        }
        val qs = secs.optJSONArray("questions")
        if (qs != null && qs.length() > 0) {
            val qText = buildString {
                for (i in 0 until qs.length()) {
                    append(i + 1).append(". ").append(qs.optString(i)).append('\n')
                }
            }.trim()
            SectionParagraph("延伸追问", qText)
        }
    }
    val action = rec.card.optString("action").trim()
    if (action.isNotBlank() && action != "null") {
        SectionParagraph("可执行动作", action)
    }
}

@Composable
private fun SectionParagraph(title: String, body: String) {
    val c = JarvisTheme.colors
    Column(modifier = Modifier.padding(bottom = 16.dp)) {
        Text(
            text = title,
            style = MaterialTheme.typography.labelMedium,
            color = c.accent,
            fontWeight = FontWeight.SemiBold
        )
        Spacer(Modifier.height(6.dp))
        SelectionContainer {
            Text(
                text = body.replace("&#10;", "\n").replace("\\n", "\n"),
                style = MaterialTheme.typography.bodyLarge,
                color = c.textPrimary
            )
        }
    }
}

@Composable
private fun SourceReaderTab(
    item: ArchiveItem,
    showRaw: Boolean,
    formattingAi: Boolean,
    onToggleRaw: () -> Unit,
    onAiFormat: () -> Unit
) {
    val c = JarvisTheme.colors
    val display = if (showRaw) {
        item.rawText.ifBlank { item.cleanText }
    } else {
        item.formattedText.ifBlank { item.cleanText }
    }

    Row(
        modifier = Modifier.fillMaxWidth().padding(bottom = 12.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        OutlinedButton(
            onClick = onAiFormat,
            enabled = !formattingAi,
            shape = RoundedCornerShape(10.dp)
        ) {
            if (formattingAi) {
                CircularProgressIndicator(Modifier.size(14.dp), strokeWidth = 2.dp)
            } else {
                Icon(Icons.Rounded.AutoAwesome, null, Modifier.size(16.dp))
            }
            Spacer(Modifier.width(6.dp))
            Text(if (item.formattedText.isNotBlank()) "重新 AI 排版" else "AI 精修排版")
        }
        if (item.rawText.isNotBlank()) {
            TextButton(onClick = onToggleRaw) {
                Text(if (showRaw) "查看清洗正文" else "原始抓取", color = c.textSecondary)
            }
        }
    }

    Surface(
        shape = RoundedCornerShape(16.dp),
        color = c.card,
        border = BorderStroke(0.5.dp, c.hairline),
        modifier = Modifier.fillMaxWidth()
    ) {
        SelectionContainer {
            Text(
                text = display.ifBlank { "无原文内容" },
                style = MaterialTheme.typography.bodyLarge,
                color = c.textPrimary,
                modifier = Modifier.padding(18.dp)
            )
        }
    }
}

private fun copyText(ctx: Context, text: String) {
    val cm = ctx.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
    cm.setPrimaryClip(ClipData.newPlainText("jarvis_card", text))
}
