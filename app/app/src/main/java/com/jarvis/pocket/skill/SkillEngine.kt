package com.jarvis.pocket.skill

import android.content.Context
import com.jarvis.pocket.data.Db
import com.jarvis.pocket.data.ItemMeta
import com.jarvis.pocket.data.Recent
import com.jarvis.pocket.data.ScoreCfg
import com.jarvis.pocket.data.Scoring
import com.jarvis.pocket.data.Settings
import com.jarvis.pocket.data.SkillPrefs
import com.jarvis.pocket.data.Vision
import com.jarvis.pocket.net.CancelToken
import com.jarvis.pocket.net.LinkResolver
import com.jarvis.pocket.net.Llm
import com.jarvis.pocket.net.LlmErrorClassifier
import com.jarvis.pocket.net.Parsed
import com.jarvis.pocket.util.AppExecutors
import com.jarvis.pocket.util.Logx
import com.jarvis.pocket.util.NoteSync
import com.jarvis.pocket.util.Ocr
import org.json.JSONObject
import java.io.File

/**
 * Android 门面：将 [SkillPipeline] 绑定到真实数据库、OCR、LinkResolver、Llm 与 NoteSync 实现。
 */
object Engine {

    const val DEFAULT_SKILL = SkillPipeline.DEFAULT_SKILL

    fun loadSkills(ctx: Context): List<Skill> = SkillStore.all(ctx)

    fun parseJson(raw: String): Skill? {
        val o = try {
            JSONObject(raw)
        } catch (_: Exception) {
            return null
        }
        val id = o.optString("id")
        if (id.isBlank()) return null
        val trig = o.optJSONObject("trigger")
        val onArr = trig?.optJSONArray("on")
        val on = ArrayList<String>()
        if (onArr != null) for (i in 0 until onArr.length()) on.add(onArr.optString(i))
        val input = o.optJSONObject("input")
        val prompt = o.optJSONObject("prompt")
        val out = o.optJSONObject("output")
        val budget = o.optJSONObject("budget")
        return Skill(
            id = id,
            name = o.optString("name", id),
            emoji = o.optString("emoji", "🧠"),
            desc = o.optString("description", o.optString("desc", "")),
            enabled = o.optBoolean("enabled", true),
            on = on,
            maxChars = input?.optInt("maxChars", 12000) ?: 12000,
            system = prompt?.optString("system", "") ?: "",
            user = prompt?.optString("user", "{{text}}") ?: "{{text}}",
            outputType = out?.optString("type", "card") ?: "card",
            model = budget?.optString("model", "") ?: "",
            maxTokens = budget?.optInt("maxTokens", 1600) ?: 1600,
            temperature = budget?.optDouble("temperature", 0.2) ?: 0.2
        )
    }

    fun analyze(
        ctx: Context,
        appName: String,
        title: String,
        url: String,
        text: String,
        source: String,
        skillId: String? = null,
        mediaPath: String? = null,
        onDuplicate: ((Dup) -> Boolean)? = null,
        attachItemId: Long? = null,
        skipDedupe: Boolean = false,
        cancelToken: CancelToken? = null
    ): Result {
        Logx.init(ctx)
        return SkillPipeline(AndroidSkillPorts(ctx.applicationContext)).analyze(
            appName = appName,
            title = title,
            url = url,
            text = text,
            source = source,
            skillId = skillId,
            mediaPath = mediaPath,
            onDuplicate = onDuplicate,
            attachItemId = attachItemId,
            skipDedupe = skipDedupe,
            cancelToken = cancelToken
        )
    }

    fun reanalyze(
        ctx: Context,
        itemId: Long,
        skillId: String?,
        cancelToken: CancelToken? = null
    ): Result {
        Logx.init(ctx)
        return SkillPipeline(AndroidSkillPorts(ctx.applicationContext)).reanalyze(
            itemId = itemId,
            skillId = skillId,
            cancelToken = cancelToken
        )
    }

    fun extractJson(raw: String): JSONObject? = JsonExtractor.extract(raw)

    fun totalOf(
        ctx: Context,
        scores: JSONObject?,
        flagCount: Int,
        cfg: ScoreCfg = Scoring.get(ctx)
    ): Int = ScoreMath.computeTotal(scores, flagCount, cfg)

    fun gradeOf(
        ctx: Context,
        total: Int,
        flagCount: Int,
        cfg: ScoreCfg = Scoring.get(ctx)
    ): String = ScoreMath.computeGrade(total, flagCount, cfg)

    fun humanError(err: String, retryable: Boolean = false): String =
        LlmErrorClassifier.humanMessage(err, retryable)

    fun agoText(ms: Long): String {
        val s = (ms / 1000).coerceAtLeast(0)
        return when {
            s < 60 -> "刚刚"
            s < 3600 -> "${s / 60} 分钟前"
            else -> "${s / 3600} 小时前"
        }
    }

    fun dupLine(d: Dup): String {
        val ago = agoText(d.agoMs)
        return if (d.total < 0) "这条 $ago 嚼过（当时没打分）"
        else "这条 $ago 嚼过：${d.total} 分 · ${d.grade}"
    }

    private class AndroidSkillPorts(private val appCtx: Context) : SkillPorts {
        private val db = Db.get(appCtx)

        override fun loadSkills(): List<Skill> = SkillStore.all(appCtx)

        override fun defaultSkillId(): String = SkillPrefs.defaultSkill(appCtx)

        override fun rememberLastSkill(skillId: String) = SkillPrefs.setLastSkill(appCtx, skillId)

        override fun settings(): PipelineCfg {
            val cfg = Settings.get(appCtx)
            return PipelineCfg(cfg.baseUrl, cfg.apiKey, cfg.model)
        }

        override fun vision(): PipelineVisionCfg {
            val v = Vision.get(appCtx)
            return PipelineVisionCfg(v.baseUrl, v.apiKey, v.model)
        }

        override fun scoreCfg(): ScoreCfg = Scoring.get(appCtx)

        override fun ocrImage(mediaPath: String): String = Ocr.recognize(appCtx, File(mediaPath))

        override fun resolveLink(url: String): Parsed = LinkResolver.parse(
            url,
            Settings.parseEndpoint(appCtx),
            Settings.cookieFor(appCtx, url)
        )

        override fun findRecentByHash(sha256: String, legacyHash: String, sinceMs: Long): Recent? =
            db.recentByHash(sha256, sinceMs, legacyHash)

        override fun latestCard(itemId: Long): JSONObject? = db.latestCard(itemId)

        override fun itemMeta(itemId: Long): ItemMeta? = db.itemMeta(itemId)

        override fun addItem(
            appName: String,
            pkg: String,
            url: String,
            title: String,
            text: String,
            source: String,
            mediaPath: String,
            author: String
        ): Long = db.addItem(appName, pkg, url, title, text, source, mediaPath, author)

        override fun addAnalysis(
            itemId: Long,
            skillId: String,
            total: Int,
            grade: String,
            scoresJson: String,
            flagsJson: String,
            cardJson: String,
            model: String
        ) = db.addAnalysis(itemId, skillId, total, grade, scoresJson, flagsJson, cardJson, model)

        override fun chat(
            baseUrl: String,
            apiKey: String,
            model: String,
            system: String,
            user: String,
            maxTokens: Int,
            temperature: Double,
            cancelToken: CancelToken?
        ): String = Llm.chat(baseUrl, apiKey, model, system, user, maxTokens, temperature, cancelToken)

        override fun chatVision(
            baseUrl: String,
            apiKey: String,
            model: String,
            system: String,
            user: String,
            mediaPath: String,
            maxTokens: Int,
            temperature: Double,
            cancelToken: CancelToken?
        ): String = Llm.chatVision(baseUrl, apiKey, model, system, user, File(mediaPath), maxTokens, temperature, cancelToken)

        override fun onHighNutritionSaved(itemId: Long) {
            if (NoteSync.isAutoTargetReady(appCtx)) {
                AppExecutors.net.execute { NoteSync.pushQuietly(appCtx, itemId) }
            }
        }

        override fun log(msg: String) = Logx.i(msg)
    }
}
