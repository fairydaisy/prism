package com.jarvis.pocket.v2.data

import android.content.Context
import com.jarvis.pocket.v2.domain.dedupe.DedupeCandidate
import com.jarvis.pocket.v2.domain.importer.ImportedV1Bundle
import com.jarvis.pocket.v2.domain.importer.V1ConfigImporter
import com.jarvis.pocket.v2.domain.model.AnalyzeResult
import com.jarvis.pocket.v2.domain.model.ArchiveItem
import com.jarvis.pocket.v2.domain.model.AutomationConfig
import com.jarvis.pocket.v2.domain.model.DuplicateHit
import com.jarvis.pocket.v2.domain.model.EffectiveVisionEndpoint
import com.jarvis.pocket.v2.domain.model.ModelPreset
import com.jarvis.pocket.v2.domain.model.Skill
import com.jarvis.pocket.v2.domain.net.CancelToken
import com.jarvis.pocket.v2.domain.net.ParsedPage
import com.jarvis.pocket.v2.domain.pipeline.AnalysisPipeline
import com.jarvis.pocket.v2.domain.pipeline.PipelinePorts
import com.jarvis.pocket.v2.domain.scoring.ScoringPluginState
import com.jarvis.pocket.v2.domain.scoring.ScoringRubric
import com.jarvis.pocket.v2.domain.scoring.TierTone
import com.jarvis.pocket.v2.domain.verify.SearchConfig
import com.jarvis.pocket.v2.domain.verify.SearchEvidence
import com.jarvis.pocket.v2.net.LinkFetcher
import com.jarvis.pocket.v2.net.LlmClient
import com.jarvis.pocket.v2.net.WebSearchClient
import com.jarvis.pocket.v2.util.Logx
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
            override fun currentPreset(): ModelPreset = SettingsStore.currentPreset(appCtx)
            override fun effectiveVision(): EffectiveVisionEndpoint? = SettingsStore.effectiveVision(appCtx)
            override fun scoringPluginState(): ScoringPluginState = RubricStore.pluginState(appCtx)
            override fun activeRubric(): ScoringRubric = RubricStore.activeRubric(appCtx)
            override fun loadRubrics(): List<ScoringRubric> = RubricStore.all(appCtx)
            override fun automationConfig(): AutomationConfig = SettingsStore.automation(appCtx)
            override fun searchConfig(): SearchConfig = SettingsStore.searchConfig(appCtx)
            override fun searchWeb(query: String, config: SearchConfig): List<SearchEvidence> =
                WebSearchClient.search(query, config)
            override fun ocrImages(mediaPaths: List<String>): String = OcrEngine.recognizeBatch(appCtx, mediaPaths)
            override fun resolveLink(url: String): ParsedPage =
                LinkFetcher.parse(
                    url,
                    SettingsStore.parseEndpoint(appCtx),
                    SettingsStore.cookieFor(appCtx, url),
                    videoConfig = SettingsStore.videoConfig(appCtx)
                )

            override fun recentCandidates(sinceMs: Long): List<DedupeCandidate> = db.recentDedupeCandidates(sinceMs)
            override fun findItem(itemId: Long): ArchiveItem? = db.findItem(itemId)
            override fun latestCard(itemId: Long): JSONObject? = db.latestCard(itemId)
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
            SettingsStore.saveVisionConfig(ctx, v)
            summary.add("看图配置 (${v.kind.label})")
        }
        if (b.parseEndpoint.isNotBlank()) SettingsStore.setParseEndpoint(ctx, b.parseEndpoint)
        if (b.zhihuCookie.isNotBlank()) SettingsStore.setZhihuCookie(ctx, b.zhihuCookie)
        if (b.xhsCookie.isNotBlank()) SettingsStore.setXhsCookie(ctx, b.xhsCookie)
        b.autoRead?.let { SettingsStore.setAutoReadEnabled(ctx, it) }
        b.noteSync?.let { SettingsStore.saveNoteSync(ctx, it) }
        if (b.skills.isNotEmpty()) {
            for (s in b.skills) SkillStore.save(ctx, s)
            if (b.activeSkillId.isNotBlank()) SkillStore.activate(ctx, b.activeSkillId)
            summary.add("技能 ${b.skills.size} 个")
        }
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

    fun exportV2ConfigJson(ctx: Context, includeSecrets: Boolean): String {
        val root = JSONObject().put("schema", "dafeiyu-config/1").put("v2", true)
        val presets = JSONArray()
        for (p in SettingsStore.presets(ctx)) {
            presets.put(
                JSONObject()
                    .put("id", p.id)
                    .put("name", p.name)
                    .put("baseUrl", p.baseUrl)
                    .put("apiKey", if (includeSecrets) p.apiKey else "")
                    .put("model", p.model)
            )
        }
        root.put("presets", presets)
        root.put("presetCurrent", SettingsStore.currentPresetId(ctx))
        val v = SettingsStore.visionConfig(ctx)
        root.put(
            "vision", JSONObject()
                .put("baseUrl", v.baseUrl)
                .put("apiKey", if (includeSecrets) v.apiKey else "")
                .put("model", v.model)
                .put("reuseMain", v.kind.name == "DEEPSEEK_REUSE")
        )
        root.put(
            "resolve", JSONObject()
                .put("endpoint", SettingsStore.parseEndpoint(ctx))
                .put("zhihuCookie", if (includeSecrets) SettingsStore.zhihuCookie(ctx) else "")
                .put("xhsCookie", if (includeSecrets) SettingsStore.xhsCookie(ctx) else "")
                .put("biliCookie", if (includeSecrets) SettingsStore.biliCookie(ctx) else "")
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
                .put("apiKey", if (includeSecrets) sr.apiKey else "")
                .put("autoFactCheck", sr.autoFactCheck)
        )
        val vc = SettingsStore.videoConfig(ctx)
        root.put(
            "video", JSONObject()
                .put("mode", vc.mode.name)
                .put("baseUrl", vc.baseUrl)
                .put("apiKey", if (includeSecrets) vc.apiKey else "")
                .put("model", vc.model)
        )
        root.put("autoRead", SettingsStore.isAutoReadEnabled(ctx))
        return root.toString(2)
    }
}
