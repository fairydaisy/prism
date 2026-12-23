package com.jarvis.pocket.v2.ui.settings

import android.content.Intent
import android.net.Uri
import android.provider.Settings as AndroidSettings
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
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
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.AccessibilityNew
import androidx.compose.material.icons.rounded.AutoMode
import androidx.compose.material.icons.rounded.BugReport
import androidx.compose.material.icons.rounded.Checklist
import androidx.compose.material.icons.rounded.CleaningServices
import androidx.compose.material.icons.rounded.CloudUpload
import androidx.compose.material.icons.rounded.ControlCamera
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.ExpandLess
import androidx.compose.material.icons.rounded.ExpandMore
import androidx.compose.material.icons.rounded.FileUpload
import androidx.compose.material.icons.rounded.Hub
import androidx.compose.material.icons.rounded.ImageSearch
import androidx.compose.material.icons.rounded.Key
import androidx.compose.material.icons.rounded.Link
import androidx.compose.material.icons.rounded.NoteAlt
import androidx.compose.material.icons.rounded.Palette
import androidx.compose.material.icons.rounded.PlayCircleOutline
import androidx.compose.material.icons.rounded.RadioButtonChecked
import androidx.compose.material.icons.rounded.RadioButtonUnchecked
import androidx.compose.material.icons.rounded.SwipeVertical
import androidx.compose.material.icons.rounded.Verified
import androidx.compose.material.icons.rounded.VideoLibrary
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import com.jarvis.pocket.v2.capture.FloatingOrbService
import com.jarvis.pocket.v2.capture.ReadAccessibilityService
import com.jarvis.pocket.v2.domain.importer.ConfigExportMode
import com.jarvis.pocket.v2.domain.model.ModelPreset
import com.jarvis.pocket.v2.domain.model.NoteSyncConfig
import com.jarvis.pocket.v2.domain.model.NoteSyncMode
import com.jarvis.pocket.v2.domain.model.OrbAppearance
import com.jarvis.pocket.v2.domain.model.ReadWhitelistDefaults
import com.jarvis.pocket.v2.domain.model.ScrollDepthPreset
import com.jarvis.pocket.v2.domain.model.UnifiedProviderConfig
import com.jarvis.pocket.v2.domain.model.UnifiedProviderKind
import com.jarvis.pocket.v2.domain.model.VideoAudioMode
import com.jarvis.pocket.v2.domain.model.VideoParseConfig
import com.jarvis.pocket.v2.domain.model.VisionConfig
import com.jarvis.pocket.v2.domain.model.VisionProviderKind
import com.jarvis.pocket.v2.domain.verify.SearchConfig
import com.jarvis.pocket.v2.domain.verify.SearchProviderKind
import com.jarvis.pocket.v2.domain.vision.VisionPresets
import com.jarvis.pocket.v2.net.ProbeResult
import com.jarvis.pocket.v2.ui.AppUiState
import com.jarvis.pocket.v2.ui.AppViewModel
import com.jarvis.pocket.v2.ui.components.HairlineDivider
import com.jarvis.pocket.v2.ui.components.SectionLabel
import com.jarvis.pocket.v2.ui.components.SettingRow
import com.jarvis.pocket.v2.ui.components.StatusDotBar
import com.jarvis.pocket.v2.ui.components.SurfaceCard
import com.jarvis.pocket.v2.ui.theme.JarvisTheme
import com.jarvis.pocket.v2.util.Logx
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

@Composable
fun SettingsScreen(
    ui: AppUiState,
    vm: AppViewModel
) {
    val c = JarvisTheme.colors
    val ctx = LocalContext.current

    var showUnifiedDialog by remember { mutableStateOf(false) }
    var mixExpanded by remember { mutableStateOf(!ui.unifiedProvider.isReady) }
    var showModelsDialog by remember { mutableStateOf(false) }
    var editingPreset by remember { mutableStateOf<ModelPreset?>(null) }
    var showVisionDialog by remember { mutableStateOf(false) }
    var showVideoDialog by remember { mutableStateOf(false) }
    var showSearchDialog by remember { mutableStateOf(false) }
    var showWhitelistDialog by remember { mutableStateOf(false) }
    var showScrollDepthDialog by remember { mutableStateOf(false) }
    var showOrbStyleDialog by remember { mutableStateOf(false) }
    var showCookieDialog by remember { mutableStateOf(false) }
    var showNoteDialog by remember { mutableStateOf(false) }
    var showLogsDialog by remember { mutableStateOf(false) }
    var askExportSecrets by remember { mutableStateOf(false) }
    var pendingExportMode by remember { mutableStateOf(ConfigExportMode.CLEAN_TEMPLATE) }

    val importV1Picker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) vm.importV1Config(uri)
    }
    val exportConfigLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.CreateDocument("application/json")
    ) { uri ->
        if (uri != null) vm.exportConfigTo(uri, pendingExportMode)
    }
    val exportMdLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.CreateDocument("text/markdown")
    ) { uri ->
        if (uri != null) vm.exportMarkdownTo(uri)
    }

    val curPreset = ui.currentPreset
    val modelValue = when {
        curPreset == null || !curPreset.isReady -> "未配置"
        else -> "${curPreset.name} · ${curPreset.model}"
    }
    val visionValue = when (ui.visionConfig.kind) {
        VisionProviderKind.OCR_ONLY -> if (ui.unifiedProvider.isReady) "跟随统一托管" else "仅本地 OCR"
        VisionProviderKind.ZHIPU_FREE -> "智谱 · glm-4v-flash"
        VisionProviderKind.QWEN_VL -> "通义 · qwen-vl-plus"
        VisionProviderKind.SILICONFLOW -> "硅基流动"
        VisionProviderKind.CUSTOM -> ui.visionConfig.model.ifBlank { "自定义" }
    }
    val videoValue = when (ui.videoConfig.mode) {
        VideoAudioMode.SUBTITLE_DEEPSEEK -> {
            when (if (ui.unifiedProvider.isReady) ui.unifiedProvider.kind else UnifiedProviderKind.NONE) {
                UnifiedProviderKind.SILICONFLOW -> "跟随统一 · ASR"
                UnifiedProviderKind.QWEN -> "跟随统一 · Omni"
                else -> "字幕优先"
            }
        }
        VideoAudioMode.GEMINI_DIRECT -> "Gemini 直传"
        VideoAudioMode.SILICONFLOW_ASR -> "硅基流动 ASR"
        VideoAudioMode.QWEN_OMNI -> "通义 Omni"
    }
    val unifiedValue = when {
        ui.unifiedProvider.isReady -> "${ui.unifiedProvider.kind.label} · 已托管"
        else -> "未启用 · 独立混搭"
    }
    val crispSwitchColors = SwitchDefaults.colors(
        uncheckedBorderColor = c.textMuted,
        uncheckedTrackColor = c.cardMuted,
        uncheckedThumbColor = c.textSecondary
    )

    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(start = 20.dp, end = 20.dp, top = 16.dp, bottom = 36.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        item {
            Text(
                text = "设置",
                style = MaterialTheme.typography.headlineMedium,
                color = c.textPrimary,
                modifier = Modifier.padding(horizontal = 4.dp, vertical = 4.dp)
            )
        }

        item {
            StatusDotBar(
                modelReady = ui.effectiveMainReady,
                a11yReady = ui.a11yReady,
                orbReady = ui.orbRunning,
                onFixModel = { showUnifiedDialog = true },
                onFixA11y = { ReadAccessibilityService.openSettings(ctx) },
                onFixOrb = {
                    if (FloatingOrbService.canOverlay(ctx)) vm.toggleOrbService()
                    else runCatching {
                        ctx.startActivity(
                            Intent(AndroidSettings.ACTION_MANAGE_OVERLAY_PERMISSION, Uri.parse("package:${ctx.packageName}"))
                        )
                    }
                }
            )
        }

        item { SectionLabel("模型与能力") }
        item {
            SurfaceCard {
                SettingRow(
                    icon = Icons.Rounded.Hub,
                    title = "统一模型服务",
                    value = unifiedValue,
                    accentValue = ui.unifiedProvider.isReady,
                    onClick = { showUnifiedDialog = true }
                )
                HairlineDivider()
                SettingRow(
                    icon = if (mixExpanded) Icons.Rounded.ExpandLess else Icons.Rounded.ExpandMore,
                    title = "按能力独立混搭",
                    value = if (mixExpanded) "收起" else "展开",
                    onClick = { mixExpanded = !mixExpanded }
                )
                if (mixExpanded) {
                    HairlineDivider()
                    SettingRow(
                        icon = Icons.Rounded.Key,
                        title = "对话模型",
                        value = if (ui.unifiedProvider.isReady) "跟随统一托管" else modelValue,
                        accentValue = ui.unifiedProvider.isReady || curPreset?.isReady == true,
                        onClick = { showModelsDialog = true }
                    )
                    HairlineDivider()
                    SettingRow(
                        icon = Icons.Rounded.ImageSearch,
                        title = "看图解析",
                        value = visionValue,
                        onClick = { showVisionDialog = true }
                    )
                    HairlineDivider()
                    SettingRow(
                        icon = Icons.Rounded.VideoLibrary,
                        title = "视频解析",
                        value = videoValue,
                        accentValue = ui.videoConfig.mode != VideoAudioMode.SUBTITLE_DEEPSEEK && ui.videoConfig.isReady,
                        onClick = { showVideoDialog = true }
                    )
                    HairlineDivider()
                    val searchValue = when (ui.searchConfig.kind) {
                        SearchProviderKind.NONE -> {
                            when (if (ui.unifiedProvider.isReady) ui.unifiedProvider.kind else UnifiedProviderKind.NONE) {
                                UnifiedProviderKind.ZHIPU -> "跟随统一 · 智谱"
                                UnifiedProviderKind.QWEN -> "跟随统一 · 通义"
                                else -> "主模型体检"
                            }
                        }
                        SearchProviderKind.QWEN_SEARCH -> "通义联网"
                        SearchProviderKind.ZHIPU_SEARCH -> "智谱联网"
                        SearchProviderKind.KIMI_SEARCH -> "Kimi 联网"
                        SearchProviderKind.TAVILY -> "Tavily"
                        SearchProviderKind.BOCHA -> "博查"
                        SearchProviderKind.CUSTOM -> "自定义"
                    }
                    SettingRow(
                        icon = Icons.Rounded.Verified,
                        title = "事实核查",
                        value = searchValue,
                        accentValue = ui.searchConfig.isReady ||
                            (ui.unifiedProvider.isReady && ui.unifiedProvider.kind != UnifiedProviderKind.SILICONFLOW),
                        onClick = { showSearchDialog = true }
                    )
                }
            }
        }

        item { SectionLabel("悬浮球") }
        item {
            SurfaceCard {
                SettingRow(
                    icon = Icons.Rounded.ControlCamera,
                    title = "悬浮球开关",
                    value = if (ui.orbRunning) "运行中" else "已关闭",
                    accentValue = ui.orbRunning,
                    onClick = {
                        if (FloatingOrbService.canOverlay(ctx)) vm.toggleOrbService()
                        else runCatching {
                            ctx.startActivity(
                                Intent(AndroidSettings.ACTION_MANAGE_OVERLAY_PERMISSION, Uri.parse("package:${ctx.packageName}"))
                            )
                        }
                    }
                )
                HairlineDivider()
                SettingRow(
                    icon = Icons.Rounded.Palette,
                    title = "悬浮外观",
                    value = ui.orbStyle.label,
                    onClick = { showOrbStyleDialog = true }
                )
                HairlineDivider()
                SettingRow(
                    icon = Icons.Rounded.PlayCircleOutline,
                    title = "启动自动弹悬浮球",
                    value = if (ui.automation.autoOrbOnLaunch) "开启" else "关闭",
                    onClick = { vm.setAutoOrbOnLaunch(!ui.automation.autoOrbOnLaunch) }
                )
            }
        }

        item { SectionLabel("读屏与采集") }
        item {
            SurfaceCard {
                SettingRow(
                    icon = Icons.Rounded.AccessibilityNew,
                    title = "读屏服务",
                    value = if (ui.a11yReady) "已开启" else "未开启",
                    accentValue = ui.a11yReady,
                    onClick = { ReadAccessibilityService.openSettings(ctx) }
                )
                HairlineDivider()
                SettingRow(
                    icon = Icons.Rounded.AutoMode,
                    title = "切入应用自动读",
                    value = if (ui.autoRead) "开启" else "关闭",
                    onClick = { vm.setAutoRead(!ui.autoRead) }
                )
                HairlineDivider()
                SettingRow(
                    icon = Icons.Rounded.AccessibilityNew,
                    title = "启动自动开无障碍",
                    value = if (ui.automation.autoReadOnLaunch) "开启" else "关闭",
                    onClick = { vm.setAutoReadOnLaunch(!ui.automation.autoReadOnLaunch) }
                )
                HairlineDivider()
                val wlEnabledCount = ReadWhitelistDefaults.RULES.count { ui.readWhitelist[it.pkg] == true }
                SettingRow(
                    icon = Icons.Rounded.Checklist,
                    title = "自动读屏白名单",
                    value = "$wlEnabledCount/${ReadWhitelistDefaults.RULES.size} 个应用",
                    onClick = { showWhitelistDialog = true }
                )
                HairlineDivider()
                SettingRow(
                    icon = Icons.Rounded.SwipeVertical,
                    title = "最大滚屏深度",
                    value = ui.scrollDepth.label,
                    onClick = { showScrollDepthDialog = true }
                )
                HairlineDivider()
                SettingRow(
                    icon = Icons.Rounded.CleaningServices,
                    title = "解析后自动清理图片",
                    value = if (ui.autoCleanImages) "开启" else "关闭",
                    onClick = { vm.setAutoCleanImages(!ui.autoCleanImages) }
                )
            }
        }

        item { SectionLabel("数据与同步") }
        item {
            SurfaceCard {
                SettingRow(
                    icon = Icons.Rounded.NoteAlt,
                    title = "笔记联动",
                    value = ui.noteSync.mode.label,
                    accentValue = ui.noteSync.isReady,
                    onClick = { showNoteDialog = true }
                )
                HairlineDivider()
                SettingRow(
                    icon = Icons.Rounded.FileUpload,
                    title = "导入配置备份",
                    value = "V1 / V2 JSON",
                    onClick = { importV1Picker.launch(arrayOf("*/*")) }
                )
                HairlineDivider()
                SettingRow(
                    icon = Icons.Rounded.CloudUpload,
                    title = "导出配置备份",
                    onClick = { askExportSecrets = true }
                )
                HairlineDivider()
                SettingRow(
                    icon = Icons.Rounded.Download,
                    title = "导出历史 Markdown",
                    onClick = {
                        val stamp = SimpleDateFormat("yyyyMMdd", Locale.CHINA).format(Date())
                        exportMdLauncher.launch("prism-v2-$stamp.md")
                    }
                )
            }
        }

        item { SectionLabel("高级与诊断") }
        item {
            SurfaceCard {
                val cookieReady = ui.zhihuCookie.isNotBlank() || ui.xhsCookie.isNotBlank() || ui.biliCookie.isNotBlank() || ui.parseEndpoint.isNotBlank()
                SettingRow(
                    icon = Icons.Rounded.Link,
                    title = "链接解析与 Cookie",
                    value = if (cookieReady) "已配置" else "仅分享链接用",
                    onClick = { showCookieDialog = true }
                )
                HairlineDivider()
                SettingRow(
                    icon = Icons.Rounded.BugReport,
                    title = "运行日志",
                    onClick = { showLogsDialog = true }
                )
            }
        }
    }

    // ---------- 统一国内免 VPN 模型服务（单 Key 托管） ----------
    if (showUnifiedDialog) {
        var uKind by remember { mutableStateOf(ui.unifiedProvider.kind) }
        var uKey by remember { mutableStateOf(ui.unifiedProvider.apiKey) }
        var uTextModel by remember { mutableStateOf(ui.unifiedProvider.textModel) }
        var uVisionModel by remember { mutableStateOf(ui.unifiedProvider.visionModel) }
        var probing by remember { mutableStateOf(false) }
        var probeRes by remember { mutableStateOf<ProbeResult?>(null) }
        AlertDialog(
            onDismissRequest = { showUnifiedDialog = false },
            title = { Text("统一模型服务") },
            text = {
                Column(
                    modifier = Modifier.verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Text(
                        text = "国内直连免 VPN，填 1 个 Key 自动接管文字/看图/联网/音频；独立混搭项优先级更高。",
                        style = MaterialTheme.typography.labelSmall,
                        color = c.textMuted
                    )
                    UnifiedProviderKind.entries.forEach { k ->
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable { uKind = k }
                                .padding(vertical = 3.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            RadioButton(selected = uKind == k, onClick = { uKind = k })
                            Column {
                                Text(k.label, style = MaterialTheme.typography.bodyMedium, color = c.textPrimary)
                                Text(k.badge, style = MaterialTheme.typography.labelSmall, color = c.textMuted)
                            }
                        }
                    }
                    if (uKind != UnifiedProviderKind.NONE) {
                        OutlinedTextField(uKey, { uKey = it }, label = { Text("API Key") }, singleLine = true)
                        OutlinedTextField(uTextModel, { uTextModel = it }, label = { Text("文字模型 (留空用默认)") }, singleLine = true)
                        OutlinedTextField(uVisionModel, { uVisionModel = it }, label = { Text("视觉模型 (留空用默认)") }, singleLine = true)
                        ProbeActionRow(
                            probing = probing,
                            result = probeRes,
                            onTest = {
                                probing = true
                                probeRes = null
                                vm.probeUnifiedProvider(UnifiedProviderConfig(uKind, uKey, uTextModel, uVisionModel)) {
                                    probing = false
                                    probeRes = it
                                }
                            }
                        )
                    }
                }
            },
            confirmButton = {
                Button(onClick = {
                    val saved = UnifiedProviderConfig(uKind, uKey, uTextModel, uVisionModel)
                    vm.saveUnifiedProvider(saved)
                    mixExpanded = !saved.isReady
                    showUnifiedDialog = false
                }) { Text("保存") }
            },
            dismissButton = { TextButton(onClick = { showUnifiedDialog = false }) { Text("取消") } }
        )
    }

    // ---------- 对话模型列表与编辑 ----------
    if (showModelsDialog) {
        AlertDialog(
            onDismissRequest = { showModelsDialog = false },
            title = { Text("对话模型配置") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    for (p in ui.presets) {
                        val selected = p.id == curPreset?.id
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable { vm.selectPreset(p.id) }
                                .padding(vertical = 6.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            androidx.compose.material3.Icon(
                                imageVector = if (selected) Icons.Rounded.RadioButtonChecked else Icons.Rounded.RadioButtonUnchecked,
                                contentDescription = null,
                                tint = if (selected) c.accent else c.textMuted,
                                modifier = Modifier.size(20.dp)
                            )
                            Spacer(Modifier.width(10.dp))
                            Column(Modifier.weight(1f)) {
                                Text(p.name, style = MaterialTheme.typography.titleMedium, color = c.textPrimary)
                                Text(
                                    text = if (p.isReady) "${p.model} · 已就绪" else "${p.model} · 缺 Key",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = if (p.isReady) c.accent else c.textMuted
                                )
                            }
                            TextButton(onClick = { editingPreset = p }) { Text("编辑") }
                        }
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = {
                    editingPreset = ModelPreset("custom_${System.currentTimeMillis()}", "自定义模型", "https://api.openai.com/v1", "", "gpt-4o-mini")
                }) { Text("新增") }
            },
            dismissButton = { TextButton(onClick = { showModelsDialog = false }) { Text("完成") } }
        )
    }

    editingPreset?.let { init ->
        var name by remember(init.id) { mutableStateOf(init.name) }
        var baseUrl by remember(init.id) { mutableStateOf(init.baseUrl) }
        var apiKey by remember(init.id) { mutableStateOf(init.apiKey) }
        var model by remember(init.id) { mutableStateOf(init.model) }
        var probing by remember(init.id) { mutableStateOf(false) }
        var probeRes by remember(init.id) { mutableStateOf<ProbeResult?>(null) }
        AlertDialog(
            onDismissRequest = { editingPreset = null },
            title = { Text(init.name) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(name, { name = it }, label = { Text("名称") }, singleLine = true)
                    OutlinedTextField(baseUrl, { baseUrl = it }, label = { Text("Base URL") }, singleLine = true)
                    OutlinedTextField(apiKey, { apiKey = it }, label = { Text("API Key") }, singleLine = true)
                    OutlinedTextField(model, { model = it }, label = { Text("Model") }, singleLine = true)
                    ProbeActionRow(
                        probing = probing,
                        result = probeRes,
                        onTest = {
                            probing = true
                            probeRes = null
                            vm.probeMainModel(init.copy(name = name, baseUrl = baseUrl, apiKey = apiKey, model = model)) {
                                probing = false
                                probeRes = it
                            }
                        }
                    )
                }
            },
            confirmButton = {
                Button(onClick = {
                    vm.savePreset(init.copy(name = name, baseUrl = baseUrl, apiKey = apiKey, model = model))
                    vm.selectPreset(init.id)
                    editingPreset = null
                }) { Text("保存") }
            },
            dismissButton = {
                Row {
                    if (ui.presets.size > 1 && ui.presets.any { it.id == init.id }) {
                        TextButton(onClick = {
                            vm.removePreset(init.id)
                            editingPreset = null
                        }) { Text("删除", color = c.toneLow) }
                    }
                    TextButton(onClick = { editingPreset = null }) { Text("取消") }
                }
            }
        )
    }

    // ---------- 看图模型配置（默认本地离线 OCR / 智谱免费 / 硅基流动 / 自定义） ----------
    if (showVisionDialog) {
        val templates = remember { VisionPresets.templates() }
        var kind by remember { mutableStateOf(ui.visionConfig.kind) }
        var vBase by remember { mutableStateOf(ui.visionConfig.baseUrl) }
        var vKey by remember { mutableStateOf(ui.visionConfig.apiKey) }
        var vModel by remember { mutableStateOf(ui.visionConfig.model) }
        var probing by remember { mutableStateOf(false) }
        var probeRes by remember { mutableStateOf<ProbeResult?>(null) }

        AlertDialog(
            onDismissRequest = { showVisionDialog = false },
            title = { Text("看图解析配置") },
            text = {
                Column(
                    modifier = Modifier.verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    for (t in templates) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable {
                                    kind = t.kind
                                    if (t.defaultBaseUrl.isNotBlank()) vBase = t.defaultBaseUrl
                                    if (t.defaultModel.isNotBlank()) vModel = t.defaultModel
                                }
                                .padding(vertical = 4.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            RadioButton(selected = kind == t.kind, onClick = {
                                kind = t.kind
                                if (t.defaultBaseUrl.isNotBlank()) vBase = t.defaultBaseUrl
                                if (t.defaultModel.isNotBlank()) vModel = t.defaultModel
                            })
                            Column {
                                Text(t.title, style = MaterialTheme.typography.bodyLarge, color = c.textPrimary)
                                Text(t.subtitle, style = MaterialTheme.typography.labelSmall, color = c.textMuted)
                            }
                        }
                    }

                    val needFields = kind == VisionProviderKind.ZHIPU_FREE ||
                        kind == VisionProviderKind.QWEN_VL ||
                        kind == VisionProviderKind.SILICONFLOW ||
                        kind == VisionProviderKind.CUSTOM
                    if (needFields) {
                        OutlinedTextField(vBase, { vBase = it }, label = { Text("Base URL") }, singleLine = true)
                        OutlinedTextField(vKey, { vKey = it }, label = { Text("API Key") }, singleLine = true)
                        OutlinedTextField(vModel, { vModel = it }, label = { Text("Model") }, singleLine = true)
                    }
                    ProbeActionRow(
                        probing = probing,
                        result = probeRes,
                        onTest = {
                            probing = true
                            probeRes = null
                            vm.probeVision(VisionConfig(kind, vBase, vKey, vModel)) {
                                probing = false
                                probeRes = it
                            }
                        }
                    )
                }
            },
            confirmButton = {
                Button(onClick = {
                    vm.saveVision(VisionConfig(kind, vBase, vKey, vModel))
                    showVisionDialog = false
                }) { Text("保存") }
            },
            dismissButton = { TextButton(onClick = { showVisionDialog = false }) { Text("取消") } }
        )
    }

    if (showOrbStyleDialog) {
        AlertDialog(
            onDismissRequest = { showOrbStyleDialog = false },
            title = { Text("悬浮触发外观") },
            text = {
                Column {
                    OrbAppearance.entries.forEach { st ->
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable {
                                    vm.setOrbStyle(st)
                                    showOrbStyleDialog = false
                                }
                                .padding(vertical = 8.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            RadioButton(selected = ui.orbStyle == st, onClick = {
                                vm.setOrbStyle(st)
                                showOrbStyleDialog = false
                            })
                            Text(st.label, style = MaterialTheme.typography.bodyLarge)
                        }
                    }
                }
            },
            confirmButton = {}
        )
    }

    if (showVideoDialog) {
        var mode by remember { mutableStateOf(ui.videoConfig.mode) }
        var baseUrl by remember { mutableStateOf(ui.videoConfig.baseUrl) }
        var apiKey by remember { mutableStateOf(ui.videoConfig.apiKey) }
        var model by remember { mutableStateOf(ui.videoConfig.model) }
        var probing by remember { mutableStateOf(false) }
        var probeRes by remember { mutableStateOf<ProbeResult?>(null) }
        AlertDialog(
            onDismissRequest = { showVideoDialog = false },
            title = { Text("视频解析配置") },
            text = {
                Column(
                    modifier = Modifier.verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    VideoAudioMode.entries.forEach { m ->
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable {
                                    mode = m
                                    when (m) {
                                        VideoAudioMode.GEMINI_DIRECT -> {
                                            if (baseUrl.isBlank()) baseUrl = "https://generativelanguage.googleapis.com"
                                            if (model.isBlank()) model = "gemini-2.5-flash"
                                        }
                                        VideoAudioMode.SILICONFLOW_ASR -> {
                                            if (baseUrl.isBlank()) baseUrl = "https://api.siliconflow.cn/v1"
                                            if (model.isBlank()) model = "FunAudioLLM/SenseVoiceSmall"
                                        }
                                        VideoAudioMode.QWEN_OMNI -> {
                                            if (baseUrl.isBlank()) baseUrl = "https://dashscope.aliyuncs.com/compatible-mode/v1"
                                            if (model.isBlank()) model = "qwen-omni-turbo"
                                        }
                                        VideoAudioMode.SUBTITLE_DEEPSEEK -> Unit
                                    }
                                }
                                .padding(vertical = 3.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            RadioButton(selected = mode == m, onClick = { mode = m })
                            Column {
                                Text(m.label, style = MaterialTheme.typography.bodyMedium, color = c.textPrimary)
                                Text(m.badge, style = MaterialTheme.typography.labelSmall, color = c.textMuted)
                            }
                        }
                    }
                    if (mode != VideoAudioMode.SUBTITLE_DEEPSEEK) {
                        OutlinedTextField(apiKey, { apiKey = it }, label = { Text("API Key") }, singleLine = true)
                        OutlinedTextField(model, { model = it }, label = { Text("Model (可选)") }, singleLine = true)
                        OutlinedTextField(baseUrl, { baseUrl = it }, label = { Text("Base URL (可选)") }, singleLine = true)
                    }
                    Text(
                        text = "说明：DeepSeek 仅支持文字，有字幕视频默认免费抽字幕给 DeepSeek 分析；抖音无字幕需配合电脑端 parse-server（yt-dlp + ASR）。",
                        style = MaterialTheme.typography.labelSmall,
                        color = c.textMuted
                    )
                    ProbeActionRow(
                        probing = probing,
                        result = probeRes,
                        onTest = {
                            probing = true
                            probeRes = null
                            vm.probeVideo(VideoParseConfig(mode, baseUrl, apiKey, model)) {
                                probing = false
                                probeRes = it
                            }
                        }
                    )
                }
            },
            confirmButton = {
                Button(onClick = {
                    vm.saveVideoConfig(VideoParseConfig(mode, baseUrl, apiKey, model))
                    showVideoDialog = false
                }) { Text("保存") }
            },
            dismissButton = { TextButton(onClick = { showVideoDialog = false }) { Text("取消") } }
        )
    }

    if (showCookieDialog) {
        var ep by remember { mutableStateOf(ui.parseEndpoint) }
        var zk by remember { mutableStateOf(ui.zhihuCookie) }
        var xk by remember { mutableStateOf(ui.xhsCookie) }
        var bk by remember { mutableStateOf(ui.biliCookie) }
        AlertDialog(
            onDismissRequest = { showCookieDialog = false },
            title = { Text("链接解析与 Cookie") },
            text = {
                Column(
                    modifier = Modifier.verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Text(
                        text = "仅在分享/粘贴链接时需要，日常悬浮球读屏无需填写。",
                        style = MaterialTheme.typography.labelSmall,
                        color = c.textMuted
                    )
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        OutlinedButton(
                            onClick = {
                                showCookieDialog = false
                                ctx.startActivity(SiteLoginActivity.createIntent(ctx, SiteLoginActivity.SITE_ZHIHU))
                            },
                            modifier = Modifier.weight(1f)
                        ) {
                            Text(if (ui.zhihuCookie.contains("z_c0=")) "重登知乎" else "登录知乎")
                        }
                        OutlinedButton(
                            onClick = {
                                showCookieDialog = false
                                ctx.startActivity(SiteLoginActivity.createIntent(ctx, SiteLoginActivity.SITE_BILIBILI))
                            },
                            modifier = Modifier.weight(1f)
                        ) {
                            Text(if (ui.biliCookie.contains("SESSDATA=")) "重登 B 站" else "登录 B 站")
                        }
                    }
                    OutlinedTextField(ep, { ep = it }, label = { Text("远端解析端点 (可选)") }, singleLine = true)
                    OutlinedTextField(zk, { zk = it }, label = { Text("知乎 Cookie") }, maxLines = 3)
                    OutlinedTextField(xk, { xk = it }, label = { Text("小红书 Cookie") }, maxLines = 3)
                    OutlinedTextField(bk, { bk = it }, label = { Text("B站 Cookie (选填字幕)") }, maxLines = 3)
                }
            },
            confirmButton = {
                Button(onClick = {
                    vm.saveCookiesAndEndpoint(ep, zk, xk, bk)
                    showCookieDialog = false
                }) { Text("保存") }
            },
            dismissButton = { TextButton(onClick = { showCookieDialog = false }) { Text("取消") } }
        )
    }

    if (showSearchDialog) {
        var kind by remember { mutableStateOf(ui.searchConfig.kind) }
        var baseUrl by remember { mutableStateOf(ui.searchConfig.baseUrl) }
        var apiKey by remember { mutableStateOf(ui.searchConfig.apiKey) }
        var autoCheck by remember { mutableStateOf(ui.searchConfig.autoFactCheck || ui.automation.autoFactCheck) }
        var probing by remember { mutableStateOf(false) }
        var probeRes by remember { mutableStateOf<ProbeResult?>(null) }
        AlertDialog(
            onDismissRequest = { showSearchDialog = false },
            title = { Text("事实核查") },
            text = {
                Column(
                    modifier = Modifier.verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    SearchProviderKind.entries.forEach { k ->
                        Row(
                            modifier = Modifier.fillMaxWidth().clickable { kind = k }.padding(vertical = 2.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            RadioButton(selected = kind == k, onClick = { kind = k })
                            Column {
                                Text(k.label, style = MaterialTheme.typography.bodyMedium)
                                Text(k.badge, style = MaterialTheme.typography.labelSmall, color = c.textMuted)
                            }
                        }
                    }
                    if (kind == SearchProviderKind.CUSTOM) {
                        OutlinedTextField(baseUrl, { baseUrl = it }, label = { Text("搜索接口 URL") }, singleLine = true)
                    }
                    if (kind != SearchProviderKind.NONE) {
                        OutlinedTextField(apiKey, { apiKey = it }, label = { Text("API Key") }, singleLine = true)
                    }
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text("科普/新闻自动核查", Modifier.weight(1f), style = MaterialTheme.typography.bodyMedium)
                        Switch(checked = autoCheck, onCheckedChange = { autoCheck = it }, colors = crispSwitchColors)
                    }
                    ProbeActionRow(
                        probing = probing,
                        result = probeRes,
                        onTest = {
                            probing = true
                            probeRes = null
                            vm.probeSearch(SearchConfig(kind, baseUrl, apiKey, autoCheck)) {
                                probing = false
                                probeRes = it
                            }
                        }
                    )
                }
            },
            confirmButton = {
                Button(onClick = {
                    vm.saveSearchConfig(SearchConfig(kind, baseUrl, apiKey, autoCheck))
                    showSearchDialog = false
                }) { Text("保存") }
            },
            dismissButton = { TextButton(onClick = { showSearchDialog = false }) { Text("取消") } }
        )
    }

    if (showWhitelistDialog) {
        AlertDialog(
            onDismissRequest = { showWhitelistDialog = false },
            title = { Text("自动读屏白名单") },
            text = {
                Column(
                    modifier = Modifier.verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    ReadWhitelistDefaults.RULES.forEach { rule ->
                        val checked = ui.readWhitelist[rule.pkg] == true
                        Row(
                            modifier = Modifier.fillMaxWidth().padding(vertical = 2.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Column(Modifier.weight(1f)) {
                                Text(rule.name, style = MaterialTheme.typography.bodyMedium, color = c.textPrimary)
                                if (rule.note.isNotBlank()) {
                                    Text(rule.note, style = MaterialTheme.typography.labelSmall, color = c.textMuted)
                                }
                            }
                            Switch(
                                checked = checked,
                                onCheckedChange = { vm.setReadWhitelistApp(rule.pkg, it) },
                                colors = crispSwitchColors
                            )
                        }
                    }
                    Spacer(Modifier.height(4.dp))
                    HairlineDivider()
                    Spacer(Modifier.height(4.dp))
                    Text(
                        text = "硬性隐私黑名单：微信聊天/支付/朋友圈、电商订单/地址/支付页、密码与输入框、手机号/身份证/银行卡号。",
                        style = MaterialTheme.typography.labelSmall,
                        color = c.textMuted
                    )
                }
            },
            confirmButton = { TextButton(onClick = { showWhitelistDialog = false }) { Text("完成") } }
        )
    }

    if (showNoteDialog) {
        var mode by remember { mutableStateOf(ui.noteSync.mode) }
        var obsVault by remember { mutableStateOf(ui.noteSync.obsidianVault) }
        var obsFolder by remember { mutableStateOf(ui.noteSync.obsidianFolder) }
        var flomo by remember { mutableStateOf(ui.noteSync.flomoUrl) }
        var whUrl by remember { mutableStateOf(ui.noteSync.webhookUrl) }
        var whTok by remember { mutableStateOf(ui.noteSync.webhookToken) }
        var autoH by remember { mutableStateOf(ui.noteSync.autoHigh) }
        var probing by remember { mutableStateOf(false) }
        var probeRes by remember { mutableStateOf<ProbeResult?>(null) }

        AlertDialog(
            onDismissRequest = { showNoteDialog = false },
            title = { Text("笔记库联动") },
            text = {
                Column(
                    modifier = Modifier.verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    NoteSyncMode.entries.forEach { m ->
                        Row(
                            Modifier.fillMaxWidth().clickable { mode = m },
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            RadioButton(selected = mode == m, onClick = { mode = m })
                            Text(m.label)
                        }
                    }
                    when (mode) {
                        NoteSyncMode.OBSIDIAN -> {
                            OutlinedTextField(obsVault, { obsVault = it }, label = { Text("Vault 名称") }, singleLine = true)
                            OutlinedTextField(obsFolder, { obsFolder = it }, label = { Text("子目录") }, singleLine = true)
                        }
                        NoteSyncMode.FLOMO -> {
                            OutlinedTextField(flomo, { flomo = it }, label = { Text("Flomo API Webhook") }, singleLine = true)
                        }
                        NoteSyncMode.WEBHOOK -> {
                            OutlinedTextField(whUrl, { whUrl = it }, label = { Text("Webhook URL") }, singleLine = true)
                            OutlinedTextField(whTok, { whTok = it }, label = { Text("Bearer Token") }, singleLine = true)
                        }
                        NoteSyncMode.NONE -> Unit
                    }
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text("精选自动同步", Modifier.weight(1f))
                        Switch(checked = autoH, onCheckedChange = { autoH = it }, colors = crispSwitchColors)
                    }
                    ProbeActionRow(
                        probing = probing,
                        result = probeRes,
                        onTest = {
                            probing = true
                            probeRes = null
                            vm.probeNoteSync(NoteSyncConfig(mode, obsVault, obsFolder, flomo, whUrl, whTok, autoH)) {
                                probing = false
                                probeRes = it
                            }
                        }
                    )
                }
            },
            confirmButton = {
                Button(onClick = {
                    vm.saveNoteSync(NoteSyncConfig(mode, obsVault, obsFolder, flomo, whUrl, whTok, autoH))
                    showNoteDialog = false
                }) { Text("保存") }
            },
            dismissButton = { TextButton(onClick = { showNoteDialog = false }) { Text("取消") } }
        )
    }

    if (askExportSecrets) {
        val stamp = remember { SimpleDateFormat("yyyyMMdd", Locale.CHINA).format(Date()) }
        var selectedMode by remember { mutableStateOf(ConfigExportMode.SHARE_WITH_API) }
        AlertDialog(
            onDismissRequest = { askExportSecrets = false },
            title = { Text("导出与分享配置") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    val options = listOf(
                        Triple(
                            ConfigExportMode.SHARE_WITH_API,
                            "亲友免配置分享包",
                            "含模型 API · 自动剔除你的 Cookie 与个人笔记"
                        ),
                        Triple(
                            ConfigExportMode.CLEAN_TEMPLATE,
                            "纯模板分享（零隐私）",
                            "不含任何密钥、Cookie 与个人数据"
                        ),
                        Triple(
                            ConfigExportMode.FULL_BACKUP,
                            "本人换机全量备份",
                            "含全部密钥、站点 Cookie 与笔记配置"
                        )
                    )
                    options.forEach { (mode, label, desc) ->
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable { selectedMode = mode }
                                .padding(vertical = 4.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            RadioButton(selected = selectedMode == mode, onClick = { selectedMode = mode })
                            Column {
                                Text(label, style = MaterialTheme.typography.bodyMedium, color = c.textPrimary)
                                Text(desc, style = MaterialTheme.typography.labelSmall, color = c.textMuted)
                            }
                        }
                    }
                    if (selectedMode == ConfigExportMode.SHARE_WITH_API) {
                        Text(
                            text = "提示：建议使用带消费额度上限的子 Key 分享给信任亲友。",
                            style = MaterialTheme.typography.labelSmall,
                            color = c.accent
                        )
                    }
                }
            },
            confirmButton = {
                Button(onClick = {
                    askExportSecrets = false
                    vm.shareConfigJson(selectedMode)
                }) { Text("直接分享") }
            },
            dismissButton = {
                Row {
                    TextButton(onClick = {
                        askExportSecrets = false
                        pendingExportMode = selectedMode
                        val name = when (selectedMode) {
                            ConfigExportMode.SHARE_WITH_API -> "prism-share-ready-$stamp.json"
                            ConfigExportMode.CLEAN_TEMPLATE -> "prism-template-$stamp.json"
                            ConfigExportMode.FULL_BACKUP -> "prism-backup-full-$stamp.json"
                        }
                        exportConfigLauncher.launch(name)
                    }) { Text("保存文件") }
                    TextButton(onClick = { askExportSecrets = false }) { Text("取消") }
                }
            }
        )
    }

    if (showScrollDepthDialog) {
        AlertDialog(
            onDismissRequest = { showScrollDepthDialog = false },
            title = { Text("最大滚屏深度") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    ScrollDepthPreset.entries.forEach { preset ->
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable {
                                    vm.setScrollDepth(preset)
                                    showScrollDepthDialog = false
                                }
                                .padding(vertical = 6.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            RadioButton(
                                selected = ui.scrollDepth == preset,
                                onClick = {
                                    vm.setScrollDepth(preset)
                                    showScrollDepthDialog = false
                                }
                            )
                            Column {
                                Text(preset.label, style = MaterialTheme.typography.bodyLarge, color = c.textPrimary)
                                Text(preset.summary, style = MaterialTheme.typography.labelSmall, color = c.textMuted)
                            }
                        }
                    }
                }
            },
            confirmButton = { TextButton(onClick = { showScrollDepthDialog = false }) { Text("关闭") } }
        )
    }

    if (showLogsDialog) {
        var logs by remember { mutableStateOf(Logx.tail(120).ifBlank { "暂无运行日志" }) }
        AlertDialog(
            onDismissRequest = { showLogsDialog = false },
            title = { Text("运行日志") },
            text = {
                Text(
                    text = logs,
                    style = MaterialTheme.typography.labelSmall,
                    modifier = Modifier.verticalScroll(rememberScrollState())
                )
            },
            confirmButton = { TextButton(onClick = { showLogsDialog = false }) { Text("关闭") } },
            dismissButton = {
                TextButton(onClick = {
                    Logx.clear()
                    logs = "日志已清空"
                }) {
                    Icon(Icons.Rounded.DeleteOutline, null, Modifier.size(16.dp))
                    Spacer(Modifier.width(4.dp))
                    Text("清空")
                }
            }
        )
    }
}

@Composable
private fun ProbeActionRow(
    probing: Boolean,
    result: ProbeResult?,
    onTest: () -> Unit
) {
    val c = JarvisTheme.colors
    Row(
        modifier = Modifier.fillMaxWidth().padding(top = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        OutlinedButton(
            onClick = onTest,
            enabled = !probing,
            contentPadding = PaddingValues(horizontal = 12.dp, vertical = 4.dp),
            modifier = Modifier.height(34.dp)
        ) {
            if (probing) {
                CircularProgressIndicator(modifier = Modifier.size(13.dp), strokeWidth = 2.dp)
                Spacer(Modifier.width(6.dp))
                Text("测试中", style = MaterialTheme.typography.labelMedium)
            } else {
                Text("测试连接", style = MaterialTheme.typography.labelMedium)
            }
        }
        if (result != null) {
            Text(
                text = result.summary,
                style = MaterialTheme.typography.labelSmall,
                color = if (result.ok) c.toneExcellent else c.toneLow,
                modifier = Modifier.weight(1f)
            )
        }
    }
}
