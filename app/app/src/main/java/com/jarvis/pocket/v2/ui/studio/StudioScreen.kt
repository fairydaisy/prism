package com.jarvis.pocket.v2.ui.studio

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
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
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Analytics
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.Edit
import androidx.compose.material.icons.rounded.Explore
import androidx.compose.material.icons.rounded.Psychology
import androidx.compose.material.icons.rounded.RadioButtonUnchecked
import androidx.compose.material.icons.rounded.Restore
import androidx.compose.material.icons.rounded.Tune
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import kotlinx.coroutines.launch
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.jarvis.pocket.v2.data.RubricStore
import com.jarvis.pocket.v2.data.SkillStore
import com.jarvis.pocket.v2.domain.model.RadarRow
import com.jarvis.pocket.v2.domain.model.Skill
import com.jarvis.pocket.v2.domain.scoring.RubricDimension
import com.jarvis.pocket.v2.domain.scoring.ScoreTier
import com.jarvis.pocket.v2.domain.scoring.ScoringRubric
import com.jarvis.pocket.v2.domain.scoring.TierTone
import com.jarvis.pocket.v2.domain.skill.SkillText
import com.jarvis.pocket.v2.ui.AppUiState
import com.jarvis.pocket.v2.ui.AppViewModel
import com.jarvis.pocket.v2.ui.components.EmptyPlaceholder
import com.jarvis.pocket.v2.ui.components.HairlineDivider
import com.jarvis.pocket.v2.ui.components.SectionLabel
import com.jarvis.pocket.v2.ui.components.SurfaceCard
import com.jarvis.pocket.v2.ui.theme.JarvisTheme
import org.json.JSONObject

@Composable
fun StudioScreen(
    ui: AppUiState,
    vm: AppViewModel
) {
    val c = JarvisTheme.colors
    val pagerState = rememberPagerState(initialPage = 0, pageCount = { 3 }) // 0 技能 / 1 评分插件 / 2 雷达
    val scope = rememberCoroutineScope()

    Column(modifier = Modifier.fillMaxSize()) {
        val smartOn = ui.automation.autoSelectSkill || ui.automation.autoSelectRubric
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(start = 20.dp, end = 16.dp, top = 14.dp, bottom = 10.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                text = "工作台",
                style = MaterialTheme.typography.headlineMedium,
                color = c.textPrimary,
                modifier = Modifier.weight(1f)
            )
            Surface(
                shape = RoundedCornerShape(999.dp),
                color = if (smartOn) c.accentSoft else c.cardMuted,
                border = BorderStroke(0.5.dp, if (smartOn) c.accent else c.hairline),
                modifier = Modifier
                    .clip(RoundedCornerShape(999.dp))
                    .clickable { vm.setSmartRouting(!smartOn) }
            ) {
                Row(
                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Icon(
                        imageVector = Icons.Rounded.AutoAwesome,
                        contentDescription = null,
                        tint = if (smartOn) c.accent else c.textMuted,
                        modifier = Modifier.size(14.dp)
                    )
                    Spacer(Modifier.width(4.dp))
                    Text(
                        text = if (smartOn) "智能匹配" else "手动选择",
                        style = MaterialTheme.typography.labelMedium,
                        color = if (smartOn) c.accent else c.textSecondary,
                        fontWeight = if (smartOn) FontWeight.SemiBold else FontWeight.Medium
                    )
                }
            }
        }

        SingleChoiceSegmentedButtonRow(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 4.dp)
        ) {
            listOf("技能", "评分", "雷达").forEachIndexed { idx, title ->
                SegmentedButton(
                    selected = pagerState.currentPage == idx,
                    onClick = { scope.launch { pagerState.animateScrollToPage(idx) } },
                    shape = SegmentedButtonDefaults.itemShape(idx, 3),
                    icon = {}
                ) { Text(title) }
            }
        }

        Spacer(Modifier.height(6.dp))
        HorizontalPager(
            state = pagerState,
            modifier = Modifier.weight(1f).fillMaxWidth()
        ) { page ->
            when (page) {
                0 -> SkillsPane(ui, vm, Modifier.fillMaxSize())
                1 -> ScoringPluginPane(ui, vm, Modifier.fillMaxSize())
                else -> RadarPane(ui, Modifier.fillMaxSize())
            }
        }
    }
}

@Composable
private fun SkillsPane(ui: AppUiState, vm: AppViewModel, modifier: Modifier = Modifier) {
    val c = JarvisTheme.colors
    val ctx = LocalContext.current
    val smartOn = ui.automation.autoSelectSkill || ui.automation.autoSelectRubric
    val enabledCount = ui.skills.count { it.enabled }
    val crispSwitchColors = SwitchDefaults.colors(
        uncheckedBorderColor = c.textMuted,
        uncheckedTrackColor = c.cardMuted,
        uncheckedThumbColor = c.textSecondary
    )
    var editingSkill by remember { mutableStateOf<Pair<String, String>?>(null) }
    var showGallery by remember { mutableStateOf(false) }

    Column(modifier = modifier.fillMaxWidth()) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 6.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            OutlinedButton(
                onClick = { editingSkill = SkillStore.newId() to SkillText.template() },
                shape = RoundedCornerShape(10.dp),
                modifier = Modifier.weight(1f)
            ) {
                Icon(Icons.Rounded.Add, null, Modifier.size(16.dp))
                Spacer(Modifier.width(6.dp))
                Text("新建技能")
            }
            OutlinedButton(
                onClick = { showGallery = true },
                shape = RoundedCornerShape(10.dp),
                modifier = Modifier.weight(1f)
            ) {
                Icon(Icons.Rounded.Explore, null, Modifier.size(16.dp))
                Spacer(Modifier.width(6.dp))
                Text("技能广场")
            }
        }

        if (smartOn && ui.skills.isNotEmpty()) {
            SectionLabel(
                "已启用 $enabledCount/${ui.skills.size} · 参与智能匹配",
                modifier = Modifier.padding(horizontal = 16.dp, vertical = 2.dp)
            )
        }

        LazyColumn(
            modifier = Modifier.weight(1f),
            contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 4.dp, bottom = 24.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            items(ui.skills, key = { it.id }) { skill ->
                val isSelectedManual = skill.id == ui.activeSkillId
                SurfaceCard(onClick = { editingSkill = skill.id to SkillText.toText(skill) }) {
                    Row(
                        modifier = Modifier.padding(14.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = skill.name,
                                style = MaterialTheme.typography.titleMedium,
                                color = c.textPrimary
                            )
                            if (skill.desc.isNotBlank()) {
                                Spacer(Modifier.height(3.dp))
                                Text(
                                    text = skill.desc,
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = c.textMuted,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                        }
                        Spacer(Modifier.width(8.dp))
                        if (smartOn) {
                            Switch(
                                checked = skill.enabled,
                                onCheckedChange = { vm.setSkillEnabled(skill.id, it) },
                                colors = crispSwitchColors
                            )
                        } else {
                            FilterChip(
                                selected = isSelectedManual,
                                onClick = { vm.activateSkill(skill.id) },
                                label = { Text(if (isSelectedManual) "当前" else "选用") }
                            )
                        }
                    }
                }
            }
        }
    }

    editingSkill?.let { (id, initText) ->
        var draft by remember(id) { mutableStateOf(initText) }
        AlertDialog(
            onDismissRequest = { editingSkill = null },
            title = { Text("编辑技能") },
            text = {
                OutlinedTextField(
                    value = draft,
                    onValueChange = { draft = it },
                    textStyle = MaterialTheme.typography.bodyMedium.copy(fontFamily = FontFamily.Monospace),
                    minLines = 12,
                    maxLines = 18,
                    modifier = Modifier.fillMaxWidth()
                )
            },
            confirmButton = {
                TextButton(onClick = {
                    if (vm.saveSkillFromText(id, draft)) editingSkill = null
                    else vm.showToast("至少需要「名称: ...」")
                }) { Text("保存") }
            },
            dismissButton = {
                Row {
                    if (ui.skills.any { it.id == id } && ui.skills.size > 1) {
                        TextButton(onClick = {
                            vm.deleteSkill(id)
                            editingSkill = null
                        }) { Text("删除", color = c.toneLow) }
                    }
                    TextButton(onClick = { editingSkill = null }) { Text("取消") }
                }
            }
        )
    }

    if (showGallery) {
        val galleryItems = remember { loadAssetGallery(ctx) }
        AlertDialog(
            onDismissRequest = { showGallery = false },
            title = { Text("内置技能广场") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    for ((gid, name, rawText) in galleryItems) {
                        SurfaceCard(onClick = {
                            val ok = vm.saveSkillFromText(gid, rawText)
                            if (ok) vm.showToast("已导入「$name」")
                            showGallery = false
                        }) {
                            Row(Modifier.padding(12.dp), verticalAlignment = Alignment.CenterVertically) {
                                Text(name, style = MaterialTheme.typography.titleMedium, modifier = Modifier.weight(1f))
                                Text("导入", color = c.accent, style = MaterialTheme.typography.labelMedium)
                            }
                        }
                    }
                }
            },
            confirmButton = {},
            dismissButton = { TextButton(onClick = { showGallery = false }) { Text("关闭") } }
        )
    }
}

@Composable
private fun ScoringPluginPane(ui: AppUiState, vm: AppViewModel, modifier: Modifier = Modifier) {
    val c = JarvisTheme.colors
    val smartOn = ui.automation.autoSelectSkill || ui.automation.autoSelectRubric
    val enabledCount = ui.rubrics.count { it.enabled }
    val crispSwitchColors = SwitchDefaults.colors(
        uncheckedBorderColor = c.textMuted,
        uncheckedTrackColor = c.cardMuted,
        uncheckedThumbColor = c.textSecondary
    )
    var editingRubric by remember { mutableStateOf<ScoringRubric?>(null) }

    LazyColumn(
        modifier = modifier.fillMaxWidth(),
        contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 6.dp, bottom = 28.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        item {
            SurfaceCard {
                Row(
                    modifier = Modifier.padding(16.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Icon(Icons.Rounded.Tune, null, tint = c.accent, modifier = Modifier.size(22.dp))
                    Spacer(Modifier.width(12.dp))
                    Column(modifier = Modifier.weight(1f)) {
                        Text("启用评分", style = MaterialTheme.typography.titleMedium, color = c.textPrimary)
                        Text(
                            text = if (ui.scoringState.enabled) "已开启 · 附带质量评分" else "已关闭 · 纯内容分析",
                            style = MaterialTheme.typography.labelMedium,
                            color = c.textMuted
                        )
                    }
                    Switch(
                        checked = ui.scoringState.enabled,
                        onCheckedChange = { vm.toggleScoringPlugin(it) },
                        colors = crispSwitchColors
                    )
                }
            }
        }

        if (!ui.scoringState.enabled) {
            item {
                EmptyPlaceholder(
                    icon = Icons.Rounded.Psychology,
                    title = "评分与红旗已关闭",
                    subtitle = "开启开关后可自由切换方案、增删评分维度与自定义权重"
                )
            }
        } else {
            item {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    val label = if (smartOn) "已启用 $enabledCount/${ui.rubrics.size} · 参与智能匹配" else "评分方案"
                    SectionLabel(label, modifier = Modifier.weight(1f))
                    TextButton(onClick = {
                        editingRubric = ScoringRubric(
                            id = RubricStore.newId(),
                            name = "自定义评分方案",
                            description = "",
                            dimensions = listOf(
                                RubricDimension("D1", "核心价值", "是否有明确信息增量", 50),
                                RubricDimension("D2", "可信度", "逻辑与事实依据是否扎实", 50)
                            ),
                            redFlagsEnabled = true,
                            flagPenalty = 0,
                            flagCap = 3,
                            tiers = ScoringRubric.DEFAULT_TIERS,
                            builtIn = false
                        )
                    }) {
                        Icon(Icons.Rounded.Add, null, Modifier.size(16.dp))
                        Spacer(Modifier.width(4.dp))
                        Text("新建方案")
                    }
                }
            }

            items(ui.rubrics, key = { it.id }) { r ->
                val active = r.id == ui.scoringState.activeRubricId
                SurfaceCard(onClick = {
                    if (smartOn) vm.setRubricEnabled(r.id, !r.enabled) else vm.selectRubric(r.id)
                }) {
                    Column(modifier = Modifier.padding(14.dp)) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            if (!smartOn) {
                                Icon(
                                    imageVector = if (active) Icons.Rounded.CheckCircle else Icons.Rounded.RadioButtonUnchecked,
                                    contentDescription = null,
                                    tint = if (active) c.accent else c.textMuted,
                                    modifier = Modifier.size(20.dp)
                                )
                                Spacer(Modifier.width(10.dp))
                            }
                            Text(
                                text = r.name,
                                style = MaterialTheme.typography.titleMedium,
                                color = c.textPrimary,
                                modifier = Modifier.weight(1f)
                            )
                            IconButton(onClick = { editingRubric = r }, modifier = Modifier.size(32.dp)) {
                                Icon(Icons.Rounded.Edit, "编辑", tint = c.textSecondary, modifier = Modifier.size(18.dp))
                            }
                            if (smartOn) {
                                Spacer(Modifier.width(4.dp))
                                Switch(
                                    checked = r.enabled,
                                    onCheckedChange = { vm.setRubricEnabled(r.id, it) },
                                    colors = crispSwitchColors
                                )
                            }
                        }
                        Spacer(Modifier.height(6.dp))
                        val dimsSummary = r.dimensions.joinToString(" · ") { "${it.name} ${it.weight}%" }
                        Text(
                            text = dimsSummary,
                            style = MaterialTheme.typography.bodyMedium,
                            color = c.textSecondary
                        )
                        Spacer(Modifier.height(4.dp))
                        val flagText = when {
                            !r.redFlagsEnabled -> "红旗关闭"
                            r.flagPenalty == 0 -> "红旗仅提示不扣分"
                            else -> "红旗 -${r.flagPenalty}/个"
                        }
                        Text(
                            text = "$flagText · 精选≥${r.tiers.firstOrNull()?.minScore ?: 80}",
                            style = MaterialTheme.typography.labelSmall,
                            color = c.textMuted
                        )
                    }
                }
            }

            item {
                TextButton(onClick = { vm.resetBuiltInRubrics() }) {
                    Icon(Icons.Rounded.Restore, null, Modifier.size(16.dp))
                    Spacer(Modifier.width(6.dp))
                    Text("恢复内置默认方案", color = c.textSecondary)
                }
            }
        }
    }

    editingRubric?.let { rubric ->
        RubricEditorDialog(
            initial = rubric,
            canDelete = !rubric.builtIn && ui.rubrics.size > 1,
            onDismiss = { editingRubric = null },
            onDelete = {
                vm.deleteRubric(rubric.id)
                editingRubric = null
            },
            onSave = { updated ->
                vm.saveRubric(updated)
                editingRubric = null
            }
        )
    }
}

@Composable
private fun RubricEditorDialog(
    initial: ScoringRubric,
    canDelete: Boolean,
    onDismiss: () -> Unit,
    onDelete: () -> Unit,
    onSave: (ScoringRubric) -> Unit
) {
    val c = JarvisTheme.colors
    var name by remember { mutableStateOf(initial.name) }
    var desc by remember { mutableStateOf(initial.description) }
    var redFlagsOn by remember { mutableStateOf(initial.redFlagsEnabled) }
    var penaltyStr by remember { mutableStateOf(initial.flagPenalty.toString()) }
    var highThresholdStr by remember {
        mutableStateOf((initial.tiers.firstOrNull()?.minScore ?: 80).toString())
    }
    val dims = remember { mutableStateListOf<RubricDimension>().apply { addAll(initial.dimensions) } }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("自定义评分方案") },
        text = {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                OutlinedTextField(
                    value = name,
                    onValueChange = { name = it },
                    label = { Text("方案名称") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                OutlinedTextField(
                    value = desc,
                    onValueChange = { desc = it },
                    label = { Text("适用场景（供智能匹配）") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )

                Text(
                    text = "维度与权重（自动按总和归一化，当前合计 ${dims.sumOf { it.weight }}）",
                    style = MaterialTheme.typography.labelMedium,
                    color = c.textSecondary
                )

                dims.forEachIndexed { idx, d ->
                    Surface(
                        shape = RoundedCornerShape(12.dp),
                        border = BorderStroke(0.5.dp, c.hairline),
                        color = c.canvas
                    ) {
                        Column(Modifier.padding(10.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                OutlinedTextField(
                                    value = d.name,
                                    onValueChange = { dims[idx] = d.copy(name = it) },
                                    label = { Text("维度名") },
                                    singleLine = true,
                                    modifier = Modifier.weight(1f)
                                )
                                Spacer(Modifier.width(8.dp))
                                OutlinedTextField(
                                    value = d.weight.toString(),
                                    onValueChange = { v ->
                                        val num = v.filter { it.isDigit() }.toIntOrNull() ?: 0
                                        dims[idx] = d.copy(weight = num.coerceIn(0, 100))
                                    },
                                    label = { Text("权重") },
                                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                                    singleLine = true,
                                    modifier = Modifier.width(74.dp)
                                )
                                if (dims.size > 1) {
                                    IconButton(onClick = { dims.removeAt(idx) }, modifier = Modifier.size(32.dp)) {
                                        Icon(Icons.Rounded.DeleteOutline, "删维度", tint = c.toneLow, modifier = Modifier.size(18.dp))
                                    }
                                }
                            }
                            OutlinedTextField(
                                value = d.description,
                                onValueChange = { dims[idx] = d.copy(description = it) },
                                label = { Text("评价标准") },
                                singleLine = true,
                                modifier = Modifier.fillMaxWidth()
                            )
                        }
                    }
                }

                if (dims.size < 7) {
                    TextButton(onClick = {
                        val n = dims.size + 1
                        dims.add(RubricDimension("D$n", "新维度$n", "评价要点", 20))
                    }) {
                        Icon(Icons.Rounded.Add, null, Modifier.size(16.dp))
                        Spacer(Modifier.width(4.dp))
                        Text("添加评分维度")
                    }
                }

                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text("启用红旗标记", style = MaterialTheme.typography.bodyMedium, modifier = Modifier.weight(1f))
                    Switch(
                        checked = redFlagsOn,
                        onCheckedChange = { redFlagsOn = it },
                        colors = SwitchDefaults.colors(
                            uncheckedBorderColor = c.textMuted,
                            uncheckedTrackColor = c.cardMuted,
                            uncheckedThumbColor = c.textSecondary
                        )
                    )
                }

                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(
                        value = penaltyStr,
                        onValueChange = { penaltyStr = it.filter { ch -> ch.isDigit() } },
                        label = { Text("红旗扣分(0不扣)") },
                        enabled = redFlagsOn,
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                        singleLine = true,
                        modifier = Modifier.weight(1f)
                    )
                    OutlinedTextField(
                        value = highThresholdStr,
                        onValueChange = { highThresholdStr = it.filter { ch -> ch.isDigit() } },
                        label = { Text("精选分数线") },
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                        singleLine = true,
                        modifier = Modifier.weight(1f)
                    )
                }
            }
        },
        confirmButton = {
            Button(onClick = {
                val cleanDims = dims.filter { it.name.isNotBlank() }
                if (name.isBlank() || cleanDims.isEmpty()) return@Button
                val high = (highThresholdStr.toIntOrNull() ?: 80).coerceIn(55, 95)
                val good = (high - 15).coerceIn(35, high - 5)
                val mid = (good - 20).coerceIn(15, good - 5)
                val tiers = listOf(
                    ScoreTier(high, initial.tiers.getOrNull(0)?.label ?: "精选", TierTone.EXCELLENT),
                    ScoreTier(good, initial.tiers.getOrNull(1)?.label ?: "推荐", TierTone.GOOD),
                    ScoreTier(mid, initial.tiers.getOrNull(2)?.label ?: "速览", TierTone.NEUTRAL),
                    ScoreTier(0, initial.tiers.getOrNull(3)?.label ?: "低质", TierTone.LOW)
                )
                onSave(
                    initial.copy(
                        name = name.trim(),
                        description = desc.trim(),
                        dimensions = cleanDims,
                        redFlagsEnabled = redFlagsOn,
                        flagPenalty = (penaltyStr.toIntOrNull() ?: 0).coerceIn(0, 20),
                        tiers = tiers
                    )
                )
            }) { Text("保存") }
        },
        dismissButton = {
            Row {
                if (canDelete) {
                    TextButton(onClick = onDelete) { Text("删除", color = c.toneLow) }
                }
                TextButton(onClick = onDismiss) { Text("取消") }
            }
        }
    )
}

@Composable
private fun RadarPane(ui: AppUiState, modifier: Modifier = Modifier) {
    val c = JarvisTheme.colors
    var byAuthor by remember { mutableIntStateOf(0) }
    val rows = if (byAuthor == 0) ui.radarByApp else ui.radarByAuthor

    Column(modifier = modifier.fillMaxWidth()) {
        Row(
            modifier = Modifier.padding(horizontal = 16.dp, vertical = 6.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            FilterChip(selected = byAuthor == 0, onClick = { byAuthor = 0 }, label = { Text("按平台 (30天)") })
            FilterChip(selected = byAuthor == 1, onClick = { byAuthor = 1 }, label = { Text("按作者 / 站点") })
        }

        if (rows.isEmpty()) {
            EmptyPlaceholder(
                icon = Icons.Rounded.Analytics,
                title = "暂无统计数据",
                subtitle = "累计分析几条内容后自动生成质量分布",
                modifier = Modifier.weight(1f)
            )
        } else {
            LazyColumn(
                modifier = Modifier.weight(1f),
                contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 4.dp, bottom = 24.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                items(rows, key = { it.key }) { r ->
                    RadarItemCard(r, ui.scoringState.enabled)
                }
            }
        }
    }
}

@Composable
private fun RadarItemCard(row: RadarRow, showScoring: Boolean) {
    val c = JarvisTheme.colors
    SurfaceCard {
        Column(modifier = Modifier.padding(14.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    text = row.key,
                    style = MaterialTheme.typography.titleMedium,
                    color = c.textPrimary,
                    modifier = Modifier.weight(1f)
                )
                Text(
                    text = if (showScoring && row.avgScore >= 0) "均分 ${row.avgScore} · ${row.count} 条" else "${row.count} 条",
                    style = MaterialTheme.typography.labelMedium,
                    color = c.accent,
                    fontWeight = FontWeight.SemiBold
                )
            }
            if (showScoring && row.avgScore >= 0) {
                Spacer(Modifier.height(8.dp))
                LinearProgressIndicator(
                    progress = { (row.avgScore.coerceIn(0, 100) / 100f) },
                    color = c.accent,
                    trackColor = c.cardMuted,
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(5.dp)
                        .clip(RoundedCornerShape(3.dp))
                )
            }
            if (row.topFlag.isNotBlank() && showScoring) {
                Spacer(Modifier.height(6.dp))
                Text("高频标记：${row.topFlag}", style = MaterialTheme.typography.labelSmall, color = c.textMuted)
            }
        }
    }
}

private fun loadAssetGallery(ctx: android.content.Context): List<Triple<String, String, String>> {
    return runCatching {
        val raw = ctx.assets.open("gallery/index.json").bufferedReader().use { it.readText() }
        val arr = JSONObject(raw).getJSONArray("skills")
        val out = ArrayList<Triple<String, String, String>>()
        for (i in 0 until arr.length()) {
            val o = arr.getJSONObject(i)
            val id = o.getString("id")
            val name = o.getString("name")
            val file = o.getString("file")
            val txt = ctx.assets.open("gallery/$file").bufferedReader().use { it.readText() }
            out.add(Triple(id, name, txt))
        }
        out
    }.getOrDefault(emptyList())
}
