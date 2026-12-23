package com.jarvis.pocket.v2.data

import android.content.Context
import com.jarvis.pocket.v2.domain.dedupe.DedupeCandidate
import com.jarvis.pocket.v2.domain.importer.ImportedV1Bundle
import com.jarvis.pocket.v2.domain.importer.ConfigExportMode
import com.jarvis.pocket.v2.domain.importer.V1ConfigImporter
import com.jarvis.pocket.v2.domain.model.AnalyzeResult
import com.jarvis.pocket.v2.domain.model.ArchiveItem
import com.jarvis.pocket.v2.domain.model.AutomationConfig
import com.jarvis.pocket.v2.domain.model.DuplicateHit
import com.jarvis.pocket.v2.domain.model.EffectiveVisionEndpoint
import com.jarvis.pocket.v2.domain.model.LlmUsage
import com.jarvis.pocket.v2.domain.model.ModelPreset
import com.jarvis.pocket.v2.domain.model.Skill
import com.jarvis.pocket.v2.domain.net.CancelToken
import com.jarvis.pocket.v2.domain.net.ParsedPage
import com.jarvis.pocket.v2.domain.pipeline.AnalysisPipeline
import com.jarvis.pocket.v2.domain.pipeline.PipelinePorts
import com.jarvis.pocket.v2.domain.scoring.RubricJson
import com.jarvis.pocket.v2.domain.scoring.ScoringPluginState
import com.jarvis.pocket.v2.domain.scoring.ScoringRubric
import com.jarvis.pocket.v2.domain.scoring.TierTone
import com.jarvis.pocket.v2.domain.skill.SkillText
import com.jarvis.pocket.v2.domain.verify.SearchConfig
import com.jarvis.pocket.v2.domain.verify.SearchEvidence
import com.jarvis.pocket.v2.net.LinkFetcher
import com.jarvis.pocket.v2.net.LlmClient
import com.jarvis.pocket.v2.net.WebSearchClient
import com.jarvis.pocket.v2.net.WebViewFetcher
import com.jarvis.pocket.v2.util.Logx
import com.jarvis.pocket.v2.util.MediaFiles
import com.jarvis.pocket.v2.util.NoteSyncClient
import com.jarvis.pocket.v2.util.OcrEngine
import org.json.JSONArray
import org.json.JSONObject

object PipelineHost {

    fun create(ctx: Context): AnalysisPipeline {
        val appCtx = ctx.applicationContext
        val db = AppDatabase.get(appCtx)
        return AnalysisPipeline(object : PipelinePorts {
            override fun loadSkills(): List<Skill> = SkillStore.all(appCtx)
            override fun activeSkillId(): String = SettingsStore.activeSkillId(appCtx)
            override fun currentPreset(): ModelPreset = SettingsStore.effectivePreset(appCtx)
            override fun effectiveVision(): EffectiveVisionEndpoint? = SettingsStore.effectiveVision(appCtx)
            override fun scoringPluginState(): ScoringPluginState = RubricStore.pluginState(appCtx)
            override fun activeRubric(): ScoringRubric = RubricStore.activeRubric(appCtx)
            override fun loadRubrics(): List<ScoringRubric> = RubricStore.all(appCtx)
            override fun automationConfig(): AutomationConfig = SettingsStore.automation(appCtx)
            override fun searchConfig(): SearchConfig = SettingsStore.effectiveSearchConfig(appCtx)
            override fun searchWeb(query: String, config: SearchConfig): List<SearchEvidence> =
                WebSearchClient.search(query, config)
            override fun ocrImages(mediaPaths: List<String>): String = OcrEngine.recognizeBatch(appCtx, mediaPaths)
            override fun resolveLink(url: String): ParsedPage {
                val cookie = SettingsStore.cookieFor(appCtx, url)
                val parsed = LinkFetcher.parse(
                    url,
                    SettingsStore.parseEndpoint(appCtx),
                    cookie,
                    videoConfig = SettingsStore.effectiveVideoConfig(appCtx)
                )
                if (!parsed.ok && url.contains("zhihu.com", ignoreCase = true)) {
                    Logx.i("Zhihu HTTP fetch failed (${parsed.reason}), trying WebView fallback")
                    WebViewFetcher.fetchZhihuPage(appCtx, url, cookie)?.let { wvPage ->
                        if (wvPage.ok) return wvPage
                        if (wvPage.reason.isNotBlank()) return wvPage
                    }
                }
                return parsed
            }

            override fun recentCandidates(sinceMs: Long): List<DedupeCandidate> = db.recentDedupeCandidates(sinceMs)
            override fun findItem(itemId: Long): ArchiveItem? = db.findItem(itemId)
            override fun latestCard(itemId: Long): JSONObject? = db.latestCard(itemId)
            override fun findAnalysisCard(analysisId: Long): JSONObject? = db.findAnalysisCard(analysisId)
            override fun updateAnalysisCard(analysisId: Long, cardJson: String) = db.updateAnalysisCard(analysisId, cardJson)
            override fun saveItem(
                appName: String,
                title: String,
                url: String,
                canonicalUrl: String,
                cleanText: String,
                rawText: String,
                contentHash: String,
                source: String,
                mediaPaths: List<String>,
                author: String
            ): Long = db.insertItem(
                appName, title, url, canonicalUrl, cleanText, rawText, contentHash, source, mediaPaths, author
            )

            override fun updateFormattedText(itemId: Long, formattedText: String) =
                db.updateFormattedText(itemId, formattedText)

            override fun updateTitle(itemId: Long, title: String) =
                db.updateTitle(itemId, title)

            override fun saveAnalysis(
                itemId: Long,
                skillId: String,
                rubricId: String,
                total: Int,
                grade: String,
                tierTone: TierTone,
                dimensionScoresJson: String,
                flagsJson: String,
                cardJson: String,
                model: String
            ) = db.insertAnalysis(
                itemId, skillId, rubricId, total, grade, tierTone, dimensionScoresJson, flagsJson, cardJson, model
            )

            override fun chat(
                baseUrl: String,
                apiKey: String,
                model: String,
                system: String,
                user: String,
                maxTokens: Int,
                temperature: Double,
                cancelToken: CancelToken?
            ): String = LlmClient.chat(baseUrl, apiKey, model, system, user, maxTokens, temperature, cancelToken)

            override fun chatVision(
                baseUrl: String,
                apiKey: String,
                model: String,
                system: String,
                user: String,
                mediaPaths: List<String>,
                maxTokens: Int,
                temperature: Double,
                cancelToken: CancelToken?
            ): String = LlmClient.chatVision(baseUrl, apiKey, model, system, user, mediaPaths, maxTokens, temperature, cancelToken)

            override fun onExcellentSaved(itemId: Long) = NoteSyncClient.pushQuietly(appCtx, itemId)
            override fun markFavorite(itemId: Long) = db.setFav(itemId, true)
            override fun autoCleanImagesAfterAnalyze(): Boolean = SettingsStore.isAutoCleanImages(appCtx)
            override fun onImagesAnalyzedClean(itemId: Long, mediaPaths: List<String>) {
                MediaFiles.deletePaths(appCtx, mediaPaths)
                db.clearMediaPaths(itemId)
            }
            override fun consumeLastUsage(): LlmUsage? = LlmClient.consumeLastUsage()
            override fun log(msg: String) = Logx.i(msg)
        })
    }

    fun analyze(
        ctx: Context,
        appName: String,
        title: String,
        url: String,
        rawText: String,
        source: String,
        skillId: String? = null,
        mediaPaths: List<String> = emptyList(),
        skipDedupe: Boolean = false,
        preferVision: Boolean = false,
        onDuplicate: ((DuplicateHit) -> Boolean)? = null,
        cancelToken: CancelToken? = null
    ): AnalyzeResult = create(ctx).analyze(
        appName, title, url, rawText, source, skillId, mediaPaths, null, skipDedupe, preferVision, onDuplicate, cancelToken
    )

    fun importV1Json(ctx: Context, rawJson: String): Result<String> {
        val parsed = V1ConfigImporter.parse(rawJson)
        if (parsed.isFailure) return Result.failure(parsed.exceptionOrNull()!!)
        val b: ImportedV1Bundle = parsed.getOrThrow()
        val summary = ArrayList<String>()
        if (b.presets.isNotEmpty()) {
            val existing = SettingsStore.presets(ctx).associateBy { it.id }
            val merged = b.presets.map { p ->
                if (p.apiKey.isBlank() && existing[p.id]?.apiKey?.isNotBlank() == true) {
                    p.copy(apiKey = existing[p.id]!!.apiKey)
                } else {
                    p
                }
            }
            SettingsStore.savePresets(ctx, merged)
            if (b.currentPresetId.isNotBlank() && merged.any { it.id == b.currentPresetId }) {
                SettingsStore.setCurrentPreset(ctx, b.currentPresetId)
            }
            summary.add("模型预设 ${merged.size} 条")
        }
        b.vision?.let { v ->
            val existing = SettingsStore.visionConfig(ctx)
            val merged = if (v.apiKey.isBlank() && v.kind == existing.kind && existing.apiKey.isNotBlank()) {
                v.copy(apiKey = existing.apiKey)
            } else v
            SettingsStore.saveVisionConfig(ctx, merged)
            summary.add("看图配置 (${merged.kind.label})")
        }
        if (b.parseEndpoint.isNotBlank()) SettingsStore.setParseEndpoint(ctx, b.parseEndpoint)
        if (b.zhihuCookie.isNotBlank()) SettingsStore.setZhihuCookie(ctx, b.zhihuCookie)
        if (b.xhsCookie.isNotBlank()) SettingsStore.setXhsCookie(ctx, b.xhsCookie)
        if (b.biliCookie.isNotBlank()) SettingsStore.setBiliCookie(ctx, b.biliCookie)
        b.autoRead?.let { SettingsStore.setAutoReadEnabled(ctx, it) }
        b.orbStyle?.let { SettingsStore.setOrbAppearance(ctx, it) }
        b.automation?.let {
            SettingsStore.saveAutomation(ctx, it)
            summary.add("自动化设置")
        }
        b.searchConfig?.let { s ->
            val existing = SettingsStore.searchConfig(ctx)
            val merged = if (s.apiKey.isBlank() && s.kind == existing.kind && existing.apiKey.isNotBlank()) {
                s.copy(apiKey = existing.apiKey)
            } else s
            SettingsStore.saveSearchConfig(ctx, merged)
            summary.add("事实核查")
        }
        b.videoConfig?.let { vc ->
            val existing = SettingsStore.videoConfig(ctx)
            val merged = if (vc.apiKey.isBlank() && vc.mode == existing.mode && existing.apiKey.isNotBlank()) {
                vc.copy(apiKey = existing.apiKey)
            } else vc
            SettingsStore.saveVideoConfig(ctx, merged)
            summary.add("视频解析")
        }
        b.readWhitelist?.let { wl ->
            wl.forEach { (pkg, enabled) -> SettingsStore.setReadWhitelistApp(ctx, pkg, enabled) }
            summary.add("读屏白名单")
        }
        b.noteSync?.let { ns ->
            val existing = SettingsStore.noteSync(ctx)
            val merged = ns.copy(
                flomoUrl = ns.flomoUrl.ifBlank { existing.flomoUrl },
                webhookToken = ns.webhookToken.ifBlank { existing.webhookToken }
            )
            SettingsStore.saveNoteSync(ctx, merged)
            summary.add("笔记联动")
        }
        if (b.skills.isNotEmpty()) {
            for (s in b.skills) SkillStore.save(ctx, s)
            if (b.activeSkillId.isNotBlank()) SkillStore.activate(ctx, b.activeSkillId)
            summary.add("技能 ${b.skills.size} 个")
        }
        b.enabledSkillIds?.let { ids ->
            val valid = ids.filter { id -> SkillStore.all(ctx).any { it.id == id } }.toSet()
            if (valid.isNotEmpty()) SettingsStore.setEnabledSkillIds(ctx, valid)
        }
        if (b.rubrics.isNotEmpty()) {
            for (r in b.rubrics) RubricStore.save(ctx, r)
            summary.add("评分方案 ${b.rubrics.size} 套")
        }
        b.enabledRubricIds?.let { ids ->
            val valid = ids.filter { id -> RubricStore.all(ctx).any { it.id == id } }.toSet()
            if (valid.isNotEmpty()) SettingsStore.setEnabledRubricIds(ctx, valid)
        }
        b.unifiedProvider?.let { u ->
            val existing = SettingsStore.unifiedProvider(ctx)
            val merged = if (u.apiKey.isBlank() && u.kind == existing.kind && existing.apiKey.isNotBlank()) {
                u.copy(apiKey = existing.apiKey)
            } else u
            SettingsStore.saveUnifiedProvider(ctx, merged)
            summary.add("统一模型 (${merged.kind.label})")
        }
        b.autoCleanImages?.let { SettingsStore.setAutoCleanImages(ctx, it) }
        b.scrollDepth?.let { SettingsStore.setScrollDepth(ctx, it) }
        b.scoringPluginEnabled?.let { RubricStore.setPluginEnabled(ctx, it) }
        if (b.activeRubricId.isNotBlank()) RubricStore.setActiveRubric(ctx, b.activeRubricId)
        return Result.success(summary.joinToString(" · ").ifBlank { "配置已导入" })
    }

    fun exportAllMarkdown(ctx: Context): String {
        val db = AppDatabase.get(ctx)
        val rows = db.feed(500)
        val sb = StringBuilder("# 棱镜 Prism · 档案导出\n\n")
        for (item in rows) {
            val full = db.findItem(item.id) ?: item
            val rec = db.analysesFor(item.id).firstOrNull()
            val skillName = rec?.let { SkillStore.get(ctx, it.skillId)?.name.orEmpty() }.orEmpty()
            sb.append(NoteSyncClient.formatMarkdown(full, rec, skillName)).append("\n\n---\n\n")
        }
        return sb.toString()
    }

    fun exportV2ConfigJson(ctx: Context, includeSecrets: Boolean): String =
        exportV2ConfigJson(
            ctx = ctx,
            mode = if (includeSecrets) ConfigExportMode.FULL_BACKUP else ConfigExportMode.CLEAN_TEMPLATE
        )

    fun exportV2ConfigJson(ctx: Context, mode: ConfigExportMode): String {
        val includeApiKeys = mode == ConfigExportMode.SHARE_WITH_API || mode == ConfigExportMode.FULL_BACKUP
        val includePersonal = mode == ConfigExportMode.FULL_BACKUP
        val root = JSONObject().put("schema", "dafeiyu-config/1").put("v2", true)
        val presets = JSONArray()
        for (p in SettingsStore.presets(ctx)) {
            presets.put(
                JSONObject()
                    .put("id", p.id)
                    .put("name", p.name)
                    .put("baseUrl", p.baseUrl)
                    .put("apiKey", if (includeApiKeys) p.apiKey else "")
                    .put("model", p.model)
            )
        }
        root.put("presets", presets)
        root.put("presetCurrent", SettingsStore.currentPresetId(ctx))
        val v = SettingsStore.visionConfig(ctx)
        root.put(
            "vision", JSONObject()
                .put("kind", v.kind.name)
                .put("baseUrl", v.baseUrl)
                .put("apiKey", if (includeApiKeys) v.apiKey else "")
                .put("model", v.model)
                .put("reuseMain", false)
        )
        root.put(
            "resolve", JSONObject()
                .put("endpoint", if (includePersonal) SettingsStore.parseEndpoint(ctx) else "")
                .put("zhihuCookie", if (includePersonal) SettingsStore.zhihuCookie(ctx) else "")
                .put("xhsCookie", if (includePersonal) SettingsStore.xhsCookie(ctx) else "")
                .put("biliCookie", if (includePersonal) SettingsStore.biliCookie(ctx) else "")
        )
        val auto = SettingsStore.automation(ctx)
        root.put(
            "automation", JSONObject()
                .put("autopilotEnabled", auto.autopilotEnabled)
                .put("autoOrbOnLaunch", auto.autoOrbOnLaunch)
                .put("autoReadOnLaunch", auto.autoReadOnLaunch)
                .put("autoSelectSkill", auto.autoSelectSkill)
                .put("autoSelectRubric", auto.autoSelectRubric)
                .put("autoFactCheck", auto.autoFactCheck)
        )
        val sr = SettingsStore.searchConfig(ctx)
        root.put(
            "search", JSONObject()
                .put("kind", sr.kind.name)
                .put("baseUrl", sr.baseUrl)
                .put("apiKey", if (includeApiKeys) sr.apiKey else "")
                .put("autoFactCheck", sr.autoFactCheck)
        )
        val vc = SettingsStore.videoConfig(ctx)
        root.put(
            "video", JSONObject()
                .put("mode", vc.mode.name)
                .put("baseUrl", vc.baseUrl)
                .put("apiKey", if (includeApiKeys) vc.apiKey else "")
                .put("model", vc.model)
        )
        val wlObj = JSONObject()
        SettingsStore.readWhitelist(ctx).forEach { (pkg, enabled) -> wlObj.put(pkg, enabled) }
        root.put("readWhitelist", wlObj)

        val ns = SettingsStore.noteSync(ctx)
        root.put(
            "noteSync", if (includePersonal) {
                JSONObject()
                    .put("mode", ns.mode.name)
                    .put("obsidianVault", ns.obsidianVault)
                    .put("obsidianFolder", ns.obsidianFolder)
                    .put("flomoUrl", ns.flomoUrl)
                    .put("webhookUrl", ns.webhookUrl)
                    .put("webhookToken", ns.webhookToken)
                    .put("autoHigh", ns.autoHigh)
            } else {
                JSONObject()
                    .put("mode", "NONE")
                    .put("obsidianVault", "")
                    .put("obsidianFolder", "棱镜")
                    .put("flomoUrl", "")
                    .put("webhookUrl", "")
                    .put("webhookToken", "")
                    .put("autoHigh", false)
            }
        )

        val allSkills = SkillStore.all(ctx)
        val skillsArr = JSONArray()
        for (s in allSkills) {
            skillsArr.put(JSONObject().put("id", s.id).put("text", SkillText.toText(s)))
        }
        root.put("skills", skillsArr)
        val enabledSkillIds = SettingsStore.enabledSkillIds(ctx, allSkills.map { it.id })
        root.put(
            "skillPrefs", JSONObject()
                .put("default", SettingsStore.activeSkillId(ctx))
                .put("enabledIds", JSONArray(enabledSkillIds.toList()))
        )

        val scoringSt = RubricStore.pluginState(ctx)
        val allRubrics = RubricStore.all(ctx)
        val enabledRubricIds = SettingsStore.enabledRubricIds(ctx, allRubrics.map { it.id })
        root.put(
            "scoringPlugin", JSONObject()
                .put("enabled", scoringSt.enabled)
                .put("activeRubricId", scoringSt.activeRubricId)
                .put("enabledIds", JSONArray(enabledRubricIds.toList()))
        )
        val rubricsArr = JSONArray()
        for (r in allRubrics) {
            rubricsArr.put(RubricJson.toJson(r))
        }
        root.put("rubrics", rubricsArr)
        val unified = SettingsStore.unifiedProvider(ctx)
        root.put(
            "unifiedProvider", JSONObject()
                .put("kind", unified.kind.name)
                .put("apiKey", if (includeApiKeys) unified.apiKey else "")
                .put("textModel", unified.textModel)
                .put("visionModel", unified.visionModel)
        )
        root.put("autoCleanImages", SettingsStore.isAutoCleanImages(ctx))
        root.put("scrollDepth", SettingsStore.scrollDepth(ctx).name)
        root.put("orbStyle", SettingsStore.orbAppearance(ctx).name)
        root.put("autoRead", SettingsStore.isAutoReadEnabled(ctx))
        return root.toString(2)
    }
}
