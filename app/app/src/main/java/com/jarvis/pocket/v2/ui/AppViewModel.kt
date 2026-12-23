package com.jarvis.pocket.v2.ui

import android.app.Application
import android.content.Intent
import android.net.Uri
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.jarvis.pocket.v2.capture.FloatingOrbService
import com.jarvis.pocket.v2.capture.ReadAccessibilityService
import com.jarvis.pocket.v2.data.AppDatabase
import com.jarvis.pocket.v2.data.PipelineHost
import com.jarvis.pocket.v2.data.RubricStore
import com.jarvis.pocket.v2.data.SettingsStore
import com.jarvis.pocket.v2.data.SkillStore
import com.jarvis.pocket.v2.domain.importer.ConfigExportMode
import com.jarvis.pocket.v2.domain.model.AnalysisRecord
import com.jarvis.pocket.v2.domain.model.AnalyzeResult
import com.jarvis.pocket.v2.domain.model.ArchiveItem
import com.jarvis.pocket.v2.domain.model.AutomationConfig
import com.jarvis.pocket.v2.domain.model.DuplicateHit
import com.jarvis.pocket.v2.domain.model.ModelPreset
import com.jarvis.pocket.v2.domain.model.NoteSyncConfig
import com.jarvis.pocket.v2.domain.model.OrbAppearance
import com.jarvis.pocket.v2.domain.model.RadarRow
import com.jarvis.pocket.v2.domain.model.ReadWhitelistDefaults
import com.jarvis.pocket.v2.domain.model.ScrollDepthPreset
import com.jarvis.pocket.v2.domain.model.Skill
import com.jarvis.pocket.v2.domain.model.UnifiedProviderConfig
import com.jarvis.pocket.v2.domain.model.VideoParseConfig
import com.jarvis.pocket.v2.domain.model.VisionConfig
import com.jarvis.pocket.v2.domain.net.CancelToken
import com.jarvis.pocket.v2.domain.net.Sources
import com.jarvis.pocket.v2.domain.scoring.ScoringPluginState
import com.jarvis.pocket.v2.domain.scoring.ScoringRubric
import com.jarvis.pocket.v2.domain.skill.SkillText
import com.jarvis.pocket.v2.domain.verify.SearchConfig
import com.jarvis.pocket.v2.net.ConnectivityTester
import com.jarvis.pocket.v2.net.ProbeResult
import com.jarvis.pocket.v2.util.MediaFiles
import com.jarvis.pocket.v2.util.NoteSyncClient
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONObject

data class CardDetailState(
    val item: ArchiveItem? = null,
    val analyses: List<AnalysisRecord> = emptyList(),
    val loading: Boolean = false,
    val formattingAi: Boolean = false,
    val expandingDeepId: Long? = null
)

data class AppUiState(
    val items: List<ArchiveItem> = emptyList(),
    val skills: List<Skill> = emptyList(),
    val activeSkillId: String = "",
    val presets: List<ModelPreset> = emptyList(),
    val currentPreset: ModelPreset? = null,
    val unifiedProvider: UnifiedProviderConfig = UnifiedProviderConfig(),
    val effectiveMainReady: Boolean = false,
    val autoCleanImages: Boolean = true,
    val scrollDepth: ScrollDepthPreset = ScrollDepthPreset.STANDARD,
    val visionConfig: VisionConfig = VisionConfig(),
    val videoConfig: VideoParseConfig = VideoParseConfig(),
    val scoringState: ScoringPluginState = ScoringPluginState(),
    val rubrics: List<ScoringRubric> = emptyList(),
    val orbStyle: OrbAppearance = OrbAppearance.MINIMAL_ORB,
    val orbRunning: Boolean = false,
    val orbPermitted: Boolean = false,
    val a11yReady: Boolean = false,
    val autoRead: Boolean = false,
    val automation: AutomationConfig = AutomationConfig(),
    val searchConfig: SearchConfig = SearchConfig(),
    val readWhitelist: Map<String, Boolean> = ReadWhitelistDefaults.defaultEnabledMap(),
    val hasSecureWritePerm: Boolean = false,
    val noteSync: NoteSyncConfig = NoteSyncConfig(),
    val zhihuCookie: String = "",
    val xhsCookie: String = "",
    val biliCookie: String = "",
    val parseEndpoint: String = "",
    val radarByApp: List<RadarRow> = emptyList(),
    val radarByAuthor: List<RadarRow> = emptyList(),
    val filterApps: List<String> = emptyList(),
    val filterCategories: List<String> = emptyList(),
    val searchResults: List<ArchiveItem>? = null,
    val busyIngest: Boolean = false,
    val duplicatePrompt: PendingDuplicatePrompt? = null,
    val toastMessage: String? = null
)

data class PendingDuplicatePrompt(
    val hit: DuplicateHit,
    val rawText: String,
    val url: String,
    val skillId: String?
)

class AppViewModel(application: Application) : AndroidViewModel(application) {

    private val ctx = application.applicationContext
    private val db = AppDatabase.get(ctx)

    private val _ui = MutableStateFlow(AppUiState())
    val ui: StateFlow<AppUiState> = _ui.asStateFlow()

    private val _card = MutableStateFlow(CardDetailState())
    val card: StateFlow<CardDetailState> = _card.asStateFlow()

    private var activeCancelToken: CancelToken? = null

    init {
        viewModelScope.launch {
            AppDatabase.revision.collect { reloadAll() }
        }
        viewModelScope.launch {
            SettingsStore.revision.collect { reloadAll() }
        }
        viewModelScope.launch {
            RubricStore.revision.collect { reloadAll() }
        }
        viewModelScope.launch {
            SkillStore.revision.collect { reloadAll() }
        }
        reloadAll()
    }

    fun reloadAll() {
        viewModelScope.launch(Dispatchers.IO) {
            val items = db.feed(500)
            val skills = SkillStore.all(ctx)
            val activeSkill = SettingsStore.activeSkillId(ctx)
            val presets = SettingsStore.presets(ctx)
            val currentPreset = SettingsStore.currentPreset(ctx)
            val unified = SettingsStore.unifiedProvider(ctx)
            val effectiveMainReady = SettingsStore.effectivePreset(ctx).isReady
            val autoClean = SettingsStore.isAutoCleanImages(ctx)
            val scrollDepth = SettingsStore.scrollDepth(ctx)
            val vision = SettingsStore.visionConfig(ctx)
            val video = SettingsStore.videoConfig(ctx)
            val scoringState = RubricStore.pluginState(ctx)
            val rubrics = RubricStore.all(ctx)
            val since30d = System.currentTimeMillis() - 30L * 24 * 3600 * 1000
            val radarApp = db.radar(since30d, byAuthor = false)
            val radarAuthor = db.radar(since30d, byAuthor = true)
            val (filterApps, filterCats) = db.distinctFilterOptions()

            _ui.value = _ui.value.copy(
                items = items,
                skills = skills,
                activeSkillId = activeSkill,
                presets = presets,
                currentPreset = currentPreset,
                unifiedProvider = unified,
                effectiveMainReady = effectiveMainReady,
                autoCleanImages = autoClean,
                scrollDepth = scrollDepth,
                visionConfig = vision,
                videoConfig = video,
                scoringState = scoringState,
                rubrics = rubrics,
                orbStyle = SettingsStore.orbAppearance(ctx),
                orbRunning = FloatingOrbService.instance != null,
                orbPermitted = FloatingOrbService.canOverlay(ctx),
                a11yReady = ReadAccessibilityService.isEnabled(ctx),
                autoRead = SettingsStore.isAutoReadEnabled(ctx),
                automation = SettingsStore.automation(ctx),
                searchConfig = SettingsStore.searchConfig(ctx),
                readWhitelist = SettingsStore.readWhitelist(ctx),
                hasSecureWritePerm = ReadAccessibilityService.hasWriteSecureSettings(ctx),
                noteSync = SettingsStore.noteSync(ctx),
                zhihuCookie = SettingsStore.zhihuCookie(ctx),
                xhsCookie = SettingsStore.xhsCookie(ctx),
                biliCookie = SettingsStore.biliCookie(ctx),
                parseEndpoint = SettingsStore.parseEndpoint(ctx),
                radarByApp = radarApp,
                radarByAuthor = radarAuthor,
                filterApps = filterApps,
                filterCategories = filterCats
            )
        }
    }

    fun refreshRuntimeStatus() {
        _ui.value = _ui.value.copy(
            orbRunning = FloatingOrbService.instance != null,
            orbPermitted = FloatingOrbService.canOverlay(ctx),
            a11yReady = ReadAccessibilityService.isEnabled(ctx),
            hasSecureWritePerm = ReadAccessibilityService.hasWriteSecureSettings(ctx)
        )
    }

    fun consumeToast() {
        _ui.value = _ui.value.copy(toastMessage = null)
    }

    fun showToast(msg: String) {
        _ui.value = _ui.value.copy(toastMessage = msg)
    }

    fun dismissDuplicatePrompt() {
        _ui.value = _ui.value.copy(duplicatePrompt = null)
    }

    fun submitTextOrUrl(raw: String, skillId: String?, forceRedo: Boolean = false, onOpenItem: (Long) -> Unit) {
        val text = raw.trim()
        if (text.isBlank()) return
        val url = Sources.extractFirstUrl(text)
        val appName = Sources.of(text, url)

        viewModelScope.launch {
            _ui.value = _ui.value.copy(busyIngest = true, duplicatePrompt = null)
            val res = withContext(Dispatchers.IO) {
                PipelineHost.analyze(
                    ctx = ctx,
                    appName = appName,
                    title = "",
                    url = url,
                    rawText = text,
                    source = "manual",
                    skillId = skillId,
                    skipDedupe = forceRedo
                )
            }
            _ui.value = _ui.value.copy(busyIngest = false)
            if (res.reusedFromDedupe && res.duplicateHit != null && !forceRedo) {
                _ui.value = _ui.value.copy(
                    duplicatePrompt = PendingDuplicatePrompt(res.duplicateHit, text, url, skillId)
                )
            } else {
                onOpenItem(res.itemId)
            }
        }
    }

    fun submitImages(uris: List<Uri>, skillId: String?, onOpenItem: (Long) -> Unit) {
        if (uris.isEmpty()) return
        viewModelScope.launch {
            _ui.value = _ui.value.copy(busyIngest = true)
            val res: AnalyzeResult? = withContext(Dispatchers.IO) {
                val files = uris.take(6).mapNotNull { u ->
                    runCatching { MediaFiles.saveImage(ctx, u).absolutePath }.getOrNull()
                }
                if (files.isEmpty()) return@withContext null
                PipelineHost.analyze(
                    ctx = ctx,
                    appName = "图片",
                    title = "",
                    url = "",
                    rawText = "",
                    source = "manual_image",
                    skillId = skillId,
                    mediaPaths = files
                )
            }
            _ui.value = _ui.value.copy(busyIngest = false)
            if (res != null) onOpenItem(res.itemId) else showToast("图片读取失败")
        }
    }

    fun submitTextFile(uri: Uri, skillId: String?, onOpenItem: (Long) -> Unit) {
        viewModelScope.launch {
            _ui.value = _ui.value.copy(busyIngest = true)
            val res = withContext(Dispatchers.IO) {
                val pair = MediaFiles.readTextFile(ctx, uri) ?: return@withContext null
                PipelineHost.analyze(
                    ctx = ctx,
                    appName = "文件",
                    title = pair.first,
                    url = "",
                    rawText = pair.second,
                    source = "manual_file",
                    skillId = skillId
                )
            }
            _ui.value = _ui.value.copy(busyIngest = false)
            if (res != null) onOpenItem(res.itemId) else showToast("不支持该文件（限 1MB 内文本/Markdown/HTML）")
        }
    }

    fun loadCard(itemId: Long) {
        viewModelScope.launch(Dispatchers.IO) {
            val item = db.findItem(itemId)
            val list = db.analysesFor(itemId)
            _card.value = _card.value.copy(item = item, analyses = list, loading = false)
        }
    }

    fun reanalyzeCard(itemId: Long, skillId: String) {
        activeCancelToken?.cancel()
        val token = CancelToken()
        activeCancelToken = token
        _card.value = _card.value.copy(loading = true)
        viewModelScope.launch(Dispatchers.IO) {
            PipelineHost.create(ctx).reanalyze(itemId, skillId, token)
            val item = db.findItem(itemId)
            val list = db.analysesFor(itemId)
            _card.value = _card.value.copy(item = item, analyses = list, loading = false)
        }
    }

    fun cancelCardWork() {
        activeCancelToken?.cancel()
        _card.value = _card.value.copy(loading = false)
    }

    fun formatCardRawWithAi(itemId: Long) {
        _card.value = _card.value.copy(formattingAi = true)
        viewModelScope.launch(Dispatchers.IO) {
            val res = PipelineHost.create(ctx).formatRawTextWithAi(itemId)
            val item = db.findItem(itemId)
            _card.value = _card.value.copy(item = item, formattingAi = false)
            if (res.isFailure) showToast(res.exceptionOrNull()?.message ?: "AI 排版失败")
            else showToast("已整理原文排版")
        }
    }

    fun expandDeepAnalysis(itemId: Long, analysisId: Long, skillId: String, onDone: ((Boolean) -> Unit)? = null) {
        if (_card.value.expandingDeepId == analysisId) return
        _card.value = _card.value.copy(expandingDeepId = analysisId)
        viewModelScope.launch(Dispatchers.IO) {
            val res = PipelineHost.create(ctx).expandDeepAnalysis(itemId, analysisId, skillId)
            val list = db.analysesFor(itemId)
            _card.value = _card.value.copy(analyses = list, expandingDeepId = null)
            if (res.isFailure) showToast(res.exceptionOrNull()?.message ?: "展开深度全貌失败")
            withContext(Dispatchers.Main) { onDone?.invoke(res.isSuccess) }
        }
    }

    fun toggleFav(itemId: Long, fav: Boolean) {
        viewModelScope.launch(Dispatchers.IO) {
            db.setFav(itemId, fav)
            if (_card.value.item?.id == itemId) {
                _card.value = _card.value.copy(item = db.findItem(itemId))
            }
        }
    }

    fun deleteItem(itemId: Long) {
        viewModelScope.launch(Dispatchers.IO) {
            val mediaPaths = db.deleteItem(itemId)
            MediaFiles.deletePaths(ctx, mediaPaths)
        }
    }

    fun updateInboxSearch(query: String, appFilter: String, categoryFilter: String) {
        if (query.isBlank() && appFilter.isBlank() && categoryFilter.isBlank()) {
            _ui.value = _ui.value.copy(searchResults = null)
            return
        }
        viewModelScope.launch(Dispatchers.IO) {
            val found = db.search(query, appFilter, categoryFilter, limit = 500)
            _ui.value = _ui.value.copy(searchResults = found)
        }
    }

    fun clearInboxSearch() {
        _ui.value = _ui.value.copy(searchResults = null)
    }

    fun probeMainModel(preset: ModelPreset, onResult: (ProbeResult) -> Unit) {
        viewModelScope.launch(Dispatchers.IO) {
            val res = ConnectivityTester.testMainModel(preset)
            withContext(Dispatchers.Main) { onResult(res) }
        }
    }

    fun probeUnifiedProvider(cfg: UnifiedProviderConfig, onResult: (ProbeResult) -> Unit) {
        viewModelScope.launch(Dispatchers.IO) {
            val res = ConnectivityTester.testUnified(cfg)
            withContext(Dispatchers.Main) { onResult(res) }
        }
    }

    fun probeVision(cfg: VisionConfig, onResult: (ProbeResult) -> Unit) {
        viewModelScope.launch(Dispatchers.IO) {
            val res = ConnectivityTester.testVision(cfg)
            withContext(Dispatchers.Main) { onResult(res) }
        }
    }

    fun probeSearch(cfg: SearchConfig, onResult: (ProbeResult) -> Unit) {
        viewModelScope.launch(Dispatchers.IO) {
            val res = ConnectivityTester.testSearch(cfg)
            withContext(Dispatchers.Main) { onResult(res) }
        }
    }

    fun probeVideo(cfg: VideoParseConfig, onResult: (ProbeResult) -> Unit) {
        viewModelScope.launch(Dispatchers.IO) {
            val res = ConnectivityTester.testVideo(cfg)
            withContext(Dispatchers.Main) { onResult(res) }
        }
    }

    fun probeNoteSync(cfg: NoteSyncConfig, onResult: (ProbeResult) -> Unit) {
        viewModelScope.launch(Dispatchers.IO) {
            val res = ConnectivityTester.testNoteSync(ctx, cfg)
            withContext(Dispatchers.Main) { onResult(res) }
        }
    }

    fun pushToNotes(itemId: Long, skillId: String?) {
        viewModelScope.launch(Dispatchers.IO) {
            val (ok, msg) = NoteSyncClient.push(ctx, itemId, skillId)
            showToast(if (ok) msg else msg)
        }
    }

    // ---------- 技能与评分插件 ----------

    fun activateSkill(id: String) {
        viewModelScope.launch(Dispatchers.IO) { SkillStore.activate(ctx, id) }
    }

    fun setSkillEnabled(id: String, enabled: Boolean) {
        viewModelScope.launch(Dispatchers.IO) {
            if (!SkillStore.setEnabled(ctx, id, enabled)) {
                showToast("至少保留一个启用技能")
            }
        }
    }

    fun saveSkillFromText(id: String, rawText: String): Boolean {
        val parsed = SkillText.parse(rawText, id) ?: return false
        SkillStore.save(ctx, parsed)
        return true
    }

    fun deleteSkill(id: String) {
        viewModelScope.launch(Dispatchers.IO) {
            if (!SkillStore.delete(ctx, id)) showToast("至少保留一个技能")
        }
    }

    fun toggleScoringPlugin(enabled: Boolean) {
        RubricStore.setPluginEnabled(ctx, enabled)
    }

    fun selectRubric(id: String) {
        RubricStore.setActiveRubric(ctx, id)
    }

    fun setRubricEnabled(id: String, enabled: Boolean) {
        if (!RubricStore.setEnabled(ctx, id, enabled)) {
            showToast("至少保留一套启用评分")
        }
    }

    fun saveRubric(rubric: ScoringRubric) {
        RubricStore.save(ctx, rubric)
        RubricStore.setActiveRubric(ctx, rubric.id)
    }

    fun deleteRubric(id: String) {
        if (!RubricStore.delete(ctx, id)) showToast("至少保留一套评分方案")
    }

    fun resetBuiltInRubrics() {
        RubricStore.resetBuiltIns(ctx)
        showToast("已恢复内置评分方案")
    }

    // ---------- 设置与系统 ----------

    fun selectPreset(id: String) = SettingsStore.setCurrentPreset(ctx, id)
    fun savePreset(p: ModelPreset) = SettingsStore.upsertPreset(ctx, p)
    fun removePreset(id: String) {
        if (!SettingsStore.removePreset(ctx, id)) showToast("至少保留一条模型配置")
    }

    fun saveVision(cfg: VisionConfig) = SettingsStore.saveVisionConfig(ctx, cfg)
    fun saveUnifiedProvider(cfg: UnifiedProviderConfig) {
        SettingsStore.saveUnifiedProvider(ctx, cfg)
        showToast("已保存统一模型服务")
    }
    fun setAutoCleanImages(enabled: Boolean) = SettingsStore.setAutoCleanImages(ctx, enabled)
    fun setScrollDepth(preset: ScrollDepthPreset) {
        SettingsStore.setScrollDepth(ctx, preset)
        showToast("已设为「${preset.label}」滚屏深度")
    }
    fun saveVideoConfig(cfg: VideoParseConfig) {
        SettingsStore.saveVideoConfig(ctx, cfg)
        showToast("已保存视频解析配置")
    }
    fun setOrbStyle(style: OrbAppearance) {
        SettingsStore.setOrbAppearance(ctx, style)
        FloatingOrbService.refreshStyleIfRunning(ctx)
    }

    fun toggleOrbService() {
        if (FloatingOrbService.instance != null) {
            SettingsStore.setOrbDismissed(ctx, true)
            ctx.stopService(Intent(ctx, FloatingOrbService::class.java))
        } else if (FloatingOrbService.canOverlay(ctx)) {
            SettingsStore.setOrbDismissed(ctx, false)
            ctx.startService(Intent(ctx, FloatingOrbService::class.java))
        }
        refreshRuntimeStatus()
    }

    fun setAutoRead(enabled: Boolean) = SettingsStore.setAutoReadEnabled(ctx, enabled)

    fun toggleAutopilot(enable: Boolean) {
        SettingsStore.applyAutopilot(ctx, enable)
        if (enable) {
            if (FloatingOrbService.canOverlay(ctx) && FloatingOrbService.instance == null) {
                runCatching { ctx.startService(Intent(ctx, FloatingOrbService::class.java)) }
            }
            if (!ReadAccessibilityService.isEnabled(ctx)) {
                ReadAccessibilityService.autoToggle(ctx, true)
            }
            val a11yOk = ReadAccessibilityService.isEnabled(ctx)
            showToast(if (a11yOk) "已进入无人驾驶" else "已进入无人驾驶（请在系统开启一次无障碍）")
        } else {
            showToast("已切回手动驾驶")
        }
        refreshRuntimeStatus()
    }

    fun setAutoOrbOnLaunch(enabled: Boolean) {
        SettingsStore.saveAutomation(ctx, SettingsStore.automation(ctx).copy(autoOrbOnLaunch = enabled))
        if (enabled && FloatingOrbService.canOverlay(ctx) && FloatingOrbService.instance == null) {
            SettingsStore.setOrbDismissed(ctx, false)
            runCatching { ctx.startService(Intent(ctx, FloatingOrbService::class.java)) }
        }
        refreshRuntimeStatus()
    }

    fun setAutoReadOnLaunch(enabled: Boolean) {
        SettingsStore.saveAutomation(ctx, SettingsStore.automation(ctx).copy(autoReadOnLaunch = enabled))
        if (enabled && !ReadAccessibilityService.isEnabled(ctx)) {
            ReadAccessibilityService.autoToggle(ctx, true)
        }
        refreshRuntimeStatus()
    }

    fun setSmartRouting(enabled: Boolean) {
        val cur = SettingsStore.automation(ctx)
        SettingsStore.saveAutomation(
            ctx,
            cur.copy(
                autoSelectSkill = enabled,
                autoSelectRubric = enabled,
                autopilotEnabled = if (!enabled) false else cur.autopilotEnabled
            )
        )
    }

    fun setAutoSelectSkill(enabled: Boolean) {
        val cur = SettingsStore.automation(ctx)
        SettingsStore.saveAutomation(ctx, cur.copy(autoSelectSkill = enabled, autopilotEnabled = if (!enabled) false else cur.autopilotEnabled))
    }

    fun setAutoSelectRubric(enabled: Boolean) {
        val cur = SettingsStore.automation(ctx)
        SettingsStore.saveAutomation(ctx, cur.copy(autoSelectRubric = enabled, autopilotEnabled = if (!enabled) false else cur.autopilotEnabled))
    }

    fun setAutoFactCheck(enabled: Boolean) {
        val cur = SettingsStore.automation(ctx)
        SettingsStore.saveAutomation(ctx, cur.copy(autoFactCheck = enabled))
    }

    fun saveSearchConfig(cfg: SearchConfig) {
        SettingsStore.saveSearchConfig(ctx, cfg)
        val cur = SettingsStore.automation(ctx)
        if (cur.autoFactCheck != cfg.autoFactCheck) {
            SettingsStore.saveAutomation(ctx, cur.copy(autoFactCheck = cfg.autoFactCheck))
        }
        showToast("已保存联网核查配置")
    }

    fun setReadWhitelistApp(pkg: String, enabled: Boolean) {
        SettingsStore.setReadWhitelistApp(ctx, pkg, enabled)
    }

    fun saveCookiesAndEndpoint(endpoint: String, zhihu: String, xhs: String, bili: String = "") {
        SettingsStore.setParseEndpoint(ctx, endpoint)
        SettingsStore.setZhihuCookie(ctx, zhihu)
        SettingsStore.setXhsCookie(ctx, xhs)
        SettingsStore.setBiliCookie(ctx, bili)
        showToast("已保存解析配置")
    }

    fun saveNoteSync(cfg: NoteSyncConfig) {
        SettingsStore.saveNoteSync(ctx, cfg)
        showToast("笔记联动已保存")
    }

    fun importV1Config(uri: Uri) {
        viewModelScope.launch(Dispatchers.IO) {
            val raw = MediaFiles.readSmallText(ctx, uri)
            if (raw.isNullOrBlank()) {
                showToast("读取配置文件失败")
                return@launch
            }
            val res = PipelineHost.importV1Json(ctx, raw)
            if (res.isSuccess) showToast("导入成功：${res.getOrThrow()}")
            else showToast(res.exceptionOrNull()?.message ?: "导入失败")
        }
    }

    fun importConfigJsonText(raw: String) {
        viewModelScope.launch(Dispatchers.IO) {
            val res = PipelineHost.importV1Json(ctx, raw)
            if (res.isSuccess) showToast("导入成功：${res.getOrThrow()}")
            else showToast(res.exceptionOrNull()?.message ?: "导入失败")
        }
    }

    fun exportConfigTo(uri: Uri, includeSecrets: Boolean) {
        exportConfigTo(
            uri = uri,
            mode = if (includeSecrets) ConfigExportMode.FULL_BACKUP else ConfigExportMode.CLEAN_TEMPLATE
        )
    }

    fun exportConfigTo(uri: Uri, mode: ConfigExportMode) {
        viewModelScope.launch(Dispatchers.IO) {
            val json = PipelineHost.exportV2ConfigJson(ctx, mode)
            val ok = runCatching {
                ctx.contentResolver.openOutputStream(uri, "wt")?.use {
                    it.write(json.toByteArray(Charsets.UTF_8))
                    it.flush()
                } != null
            }.getOrDefault(false)
            showToast(if (ok) "配置已导出" else "导出失败")
        }
    }

    fun shareConfigJson(mode: ConfigExportMode) {
        viewModelScope.launch(Dispatchers.IO) {
            val json = PipelineHost.exportV2ConfigJson(ctx, mode)
            val stamp = java.text.SimpleDateFormat("yyyyMMdd", java.util.Locale.CHINA).format(java.util.Date())
            val fileName = when (mode) {
                ConfigExportMode.SHARE_WITH_API -> "prism-share-ready-$stamp.json"
                ConfigExportMode.CLEAN_TEMPLATE -> "prism-template-$stamp.json"
                ConfigExportMode.FULL_BACKUP -> "prism-backup-full-$stamp.json"
            }
            val dir = java.io.File(ctx.cacheDir, "share").apply { mkdirs() }
            val out = java.io.File(dir, fileName)
            val ok = runCatching {
                out.writeText(json, Charsets.UTF_8)
                val uri = androidx.core.content.FileProvider.getUriForFile(
                    ctx,
                    "${ctx.packageName}.fileprovider",
                    out
                )
                val send = Intent(Intent.ACTION_SEND).apply {
                    type = "application/json"
                    putExtra(Intent.EXTRA_STREAM, uri)
                    putExtra(Intent.EXTRA_TITLE, fileName)
                    addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                }
                val chooser = Intent.createChooser(send, "分享棱镜配置包").apply {
                    addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                }
                ctx.startActivity(chooser)
            }.isSuccess
            if (!ok) showToast("拉起分享失败，请改用保存到本地")
        }
    }

    fun exportMarkdownTo(uri: Uri) {
        viewModelScope.launch(Dispatchers.IO) {
            val md = PipelineHost.exportAllMarkdown(ctx)
            val ok = runCatching {
                ctx.contentResolver.openOutputStream(uri, "wt")?.use {
                    it.write(md.toByteArray(Charsets.UTF_8))
                    it.flush()
                } != null
            }.getOrDefault(false)
            showToast(if (ok) "历史记录已导出" else "导出失败")
        }
    }

    fun createDemoCardJson(): Pair<ArchiveItem, List<AnalysisRecord>> {
        val sampleCard = JSONObject(
            """
            {
              "oneLine": "用具体成本和可证伪指标评估观点，而不是被情绪化金句带节奏。",
              "sections": {
                "核心论点": "作者指出高信息密度的经验帖通常具备「可验证边界」：明确前提、失败成本与反例。",
                "结构拆解": "先定义问题域，再用两组对照数据说明差异，最后给出适用边界。",
                "可执行清单": "1. 提取原文中可量化指标；2. 检查作者是否披露反例与适用门槛。"
              },
              "action": "挑一条收藏夹里的干货帖，用「适用前提 + 反例」两句话做笔记。"
            }
            """.trimIndent()
        )
        val item = ArchiveItem(
            id = -99L,
            appName = "示例",
            title = "示例卡片：如何高效提炼高价值信息",
            url = "",
            canonicalUrl = "",
            cleanText = "这是一张内置示例卡片，用于展示开启评分插件、段落清洗与 Reader 排版后的最终阅读效果。\n\n在配置好 DeepSeek API Key 或开启看图模型后，从知乎、小红书或相册分享任意内容即可生成属于你自己的认知档案卡片。",
            rawText = "",
            contentHash = "",
            source = "demo",
            author = "棱镜 Prism",
            createdAt = System.currentTimeMillis()
        )
        val rec = AnalysisRecord(
            id = -1L,
            itemId = -99L,
            skillId = "analyze_universal",
            rubricId = "daily_balanced",
            total = 84,
            grade = "精选",
            tierTone = com.jarvis.pocket.v2.domain.scoring.TierTone.EXCELLENT,
            dimensionScores = mapOf("I" to 86, "L" to 84, "U" to 85, "E" to 80),
            flags = emptyList(),
            card = sampleCard,
            model = "preview",
            createdAt = System.currentTimeMillis()
        )
        return item to listOf(rec)
    }
}
