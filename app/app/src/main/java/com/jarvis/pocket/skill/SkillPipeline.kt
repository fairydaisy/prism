package com.jarvis.pocket.skill

import com.jarvis.pocket.data.ContentHash
import com.jarvis.pocket.data.ItemMeta
import com.jarvis.pocket.data.Recent
import com.jarvis.pocket.data.ScoreCfg
import com.jarvis.pocket.net.CancelToken
import com.jarvis.pocket.net.HtmlUtils
import com.jarvis.pocket.net.LlmError
import com.jarvis.pocket.net.LlmErrorClassifier
import com.jarvis.pocket.net.LlmErrorKind
import com.jarvis.pocket.net.Parsed
import org.json.JSONArray
import org.json.JSONObject

data class Skill(
    val id: String,
    val name: String,
    val emoji: String,
    val desc: String = "",
    val enabled: Boolean,
    val on: List<String>,
    val maxChars: Int,
    val system: String,
    val user: String,
    val outputType: String,
    val model: String,
    val maxTokens: Int,
    val temperature: Double,
    val scoring: ScoreCfg = ScoreCfg(),
    /** 是否参与打分。false = 自由技能：只出内容，不打分、不评级 */
    val scored: Boolean = true
)

data class Result(
    val itemId: Long,
    val skillId: String,
    val skillName: String,
    val oneLine: String,
    val total: Int,
    val grade: String,
    val flags: List<String>,
    val card: JSONObject,
    val local: Boolean,
    val error: String?,
    /** true = 命中去重，直接复用了旧结果，没有重新调模型 */
    val reused: Boolean = false
)

/** 命中去重时给 UI 的上下文：哪条、多久前、当时多少分 */
data class Dup(
    val itemId: Long,
    val agoMs: Long,
    val total: Int,
    val grade: String,
    val oneLine: String
)

data class PipelineCfg(
    val baseUrl: String,
    val apiKey: String,
    val model: String
) {
    val ready: Boolean get() = apiKey.isNotBlank() && baseUrl.isNotBlank()
}

data class PipelineVisionCfg(
    val baseUrl: String,
    val apiKey: String,
    val model: String
) {
    val ready: Boolean get() = apiKey.isNotBlank() && baseUrl.isNotBlank()
}

/**
 * 核心分析管线的外部依赖端口（纯 Kotlin 接口，方便 JVM 单测注入 Fake 实现）。
 */
interface SkillPorts {
    fun loadSkills(): List<Skill>
    fun defaultSkillId(): String
    fun rememberLastSkill(skillId: String)
    fun settings(): PipelineCfg
    fun vision(): PipelineVisionCfg
    fun scoreCfg(): ScoreCfg
    fun ocrImage(mediaPath: String): String
    fun resolveLink(url: String): Parsed
    fun findRecentByHash(sha256: String, legacyHash: String, sinceMs: Long): Recent?
    fun latestCard(itemId: Long): JSONObject?
    fun itemMeta(itemId: Long): ItemMeta?
    fun addItem(
        appName: String,
        pkg: String,
        url: String,
        title: String,
        text: String,
        source: String,
        mediaPath: String,
        author: String
    ): Long
    fun addAnalysis(
        itemId: Long,
        skillId: String,
        total: Int,
        grade: String,
        scoresJson: String,
        flagsJson: String,
        cardJson: String,
        model: String
    )
    fun chat(
        baseUrl: String,
        apiKey: String,
        model: String,
        system: String,
        user: String,
        maxTokens: Int,
        temperature: Double,
        cancelToken: CancelToken?
    ): String
    fun chatVision(
        baseUrl: String,
        apiKey: String,
        model: String,
        system: String,
        user: String,
        mediaPath: String,
        maxTokens: Int,
        temperature: Double,
        cancelToken: CancelToken?
    ): String
    fun onHighNutritionSaved(itemId: Long)
    fun log(msg: String)
    fun nowMs(): Long = System.currentTimeMillis()
}

/**
 * 纯 Kotlin 核心认知分析管线：输入标准化 → OCR/链接解析 → 24h 去重 → 模型调用/重试 → 五维算分 → 落库。
 */
class SkillPipeline(private val ports: SkillPorts) {

    companion object {
        const val DEFAULT_SKILL = "dissect_argument"
        const val DAY_MS = 24L * 3600 * 1000

        private const val CALIB =
            "\n\n【校准】普通自媒体内容通常落在 40–60 分；只有既无来源、又无论证时才低于 35 分。" +
                "不要为了显得严格而压低分数，也不要因为文章长就给高分。"

        private const val SHAPE =
            "\n\nReturn ONLY this JSON shape: {\"oneLine\":\"one-line takeaway, in the content's language\",\"sections\":{\"section title\":\"full body\"}}. " +
                "oneLine is required and must never be empty; put the long answer into sections."

        private const val SCORE_SHAPE =
            "\n\n这是打分技能：JSON 里还必须带 \"scores\":{\"A\":0,\"B\":0,\"C\":0,\"D\":0,\"E\":0}" +
                "（五项各取 0/25/50/75/100；A 论证结构 B 证据质地 C 推理洁净 D 信息密度 E 认知层级），" +
                "以及 \"flags\":[]（从 紧迫稀缺、社会认同堆砌、无源权威、情绪代替论证、信息不对称、假两难、幸存者偏差、绝对化断言 中最多选 3 个证据最确凿的标签；" +
                "没有明显命中就输出空数组 []，不要凑数；每选一个红旗必须在正文或红旗与话术中引用原文片段）。" +
                "就算前面要求只给一个 0-100 的总分，也请改成这五个维度，不要输出别的总分字段。"
    }

    private fun pick(skillId: String?): Skill? {
        val all = ports.loadSkills()
        if (all.isEmpty()) return null
        if (skillId != null) {
            all.firstOrNull { it.id == skillId }?.let { return it }
        }
        val skills = all.filter { it.enabled }.ifEmpty { all }
        val def = ports.defaultSkillId()
        if (def.isNotBlank()) {
            skills.firstOrNull { it.id == def }?.let { return it }
        }
        skills.firstOrNull { it.id == DEFAULT_SKILL }?.let { return it }
        return skills.first()
    }

    fun analyze(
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
        cancelToken?.checkCancelled()
        val cfg = ports.settings()
        val skill = pick(skillId)
        skill?.let { ports.rememberLastSkill(it.id) }

        if (text.isBlank() && !mediaPath.isNullOrBlank()) {
            if (!ports.vision().ready) {
                val ocr = ports.ocrImage(mediaPath)
                if (ocr.length >= 20) {
                    ports.log("OCR：${ocr.length} 字，按正文分析")
                    return analyze(
                        appName, title, url, ocr, source, skillId, mediaPath,
                        onDuplicate = onDuplicate, attachItemId = attachItemId,
                        skipDedupe = skipDedupe, cancelToken = cancelToken
                    )
                }
                ports.log("OCR：只认出 ${ocr.length} 字，交给图片流程")
            }
            return analyzeImage(appName, title, url, source, skill, mediaPath, attachItemId, cancelToken)
        }

        var body = text.trim()
        var finalTitle = title
        val effectiveUrl = url.trim()

        val core = body.replace(Regex("https?://\\S+"), "").replace(Regex("\\s+"), "").trim()
        var linkFail: String? = null
        var parsedAuthor = ""
        if (attachItemId == null && effectiveUrl.isNotBlank() && core.length < 40) {
            val t0 = ports.nowMs()
            val p = ports.resolveLink(effectiveUrl)
            ports.log(
                "链接解析：${ports.nowMs() - t0}ms site=${p.site} ok=${p.ok} " +
                    "字数=${p.text.length} author=${p.author.ifBlank { "-" }} reason=${p.reason.ifBlank { "-" }} final=${p.finalUrl.take(80)}"
            )
            if (p.author.isNotBlank()) parsedAuthor = p.author
            if (p.ok && p.text.isNotBlank()) {
                body = p.text
                if (finalTitle.isBlank()) finalTitle = p.title
            } else {
                linkFail = p.reason.ifBlank { "没抓到正文" }
            }
        }
        val finalAuthor = parsedAuthor.ifBlank {
            if (effectiveUrl.isNotBlank()) HtmlUtils.siteOf(effectiveUrl) else ""
        }

        val autoTitle = autoTitleOf(body)

        if (attachItemId == null && !skipDedupe && body.length >= 50) {
            val hit = ports.findRecentByHash(
                ContentHash.sha256(body),
                ContentHash.legacyHash(body),
                ports.nowMs() - DAY_MS
            )
            if (hit != null) {
                val dup = Dup(hit.itemId, ports.nowMs() - hit.createdAt, hit.total, hit.grade, hit.oneLine)
                val redo = onDuplicate?.invoke(dup) ?: false
                if (!redo) {
                    ports.log("去重命中：item=${hit.itemId} → ${dupLine(dup)}")
                    val old = ports.latestCard(hit.itemId) ?: JSONObject()
                    return Result(
                        hit.itemId, "dedupe", "", dupLine(dup), dup.total, dup.grade,
                        strList(old.optJSONArray("flags")), old, true, null, reused = true
                    )
                }
                ports.log("去重命中但用户选择重嚼：item=${hit.itemId}")
            }
        }

        val itemId = attachItemId ?: ports.addItem(
            appName, "", effectiveUrl,
            finalTitle.ifBlank { autoTitle }, body, source, mediaPath ?: "", finalAuthor
        )

        if (linkFail != null) {
            val card = linkOnlyCard(linkFail)
            ports.addAnalysis(itemId, skill?.id ?: "none", -1, "未分析", "{}", "[]", card.toString(), "local")
            return Result(
                itemId, skill?.id ?: "none", skill?.name ?: "未配置",
                card.optString("oneLine"), -1, "未分析", emptyList(), card, true, null
            )
        }

        val useSkill = skill ?: return noSkill(itemId, body)
        val cut = body.take(useSkill.maxChars)

        if (cut.trim().length < 50) {
            val card = shortCard(cut)
            ports.addAnalysis(itemId, useSkill.id, -1, "未分析", "{}", "[]", card.toString(), "local")
            return Result(
                itemId, useSkill.id, useSkill.name, card.optString("oneLine"),
                -1, "未分析", emptyList(), card, true, null
            )
        }

        if (!cfg.ready) {
            val card = heuristic(cut)
            card.put("oneLine", "还没配模型 Key，这条只记下了原文、还没分析。配好后点卡片页的「重试分析」。")
            val un = ungraded(card)
            ports.addAnalysis(itemId, useSkill.id, -1, "未分析", "{}", "[]", un.toString(), "local")
            return Result(
                itemId, useSkill.id, useSkill.name, card.optString("oneLine"),
                -1, "未分析", emptyList(), un, true, null
            )
        }

        var lastErr = ""
        val scoreCfg = if (useSkill.scored) ports.scoreCfg() else ScoreCfg(0, 0, 0, 0, 0)
        val cfgSet = useSkill.scored && scoreCfg.let { it.wA + it.wB + it.wC + it.wD + it.wE > 0 }
        for (attempt in 0..1) {
            if (cancelToken?.isCancelled == true) {
                return cancelledResult(itemId, useSkill)
            }
            try {
                val retryTip = if (attempt == 0) "" else
                    "\n\n上一次你的输出不是合法 JSON。这一次只输出一个 JSON 对象，" +
                        "不要任何解释、不要 markdown 代码块。"
                val raw = ports.chat(
                    cfg.baseUrl, cfg.apiKey,
                    useSkill.model.ifBlank { cfg.model },
                    useSkill.system + CALIB + SHAPE + (if (cfgSet) SCORE_SHAPE else "") + retryTip,
                    renderPrompt(useSkill.user, appName, finalTitle, effectiveUrl, cut),
                    useSkill.maxTokens, useSkill.temperature, cancelToken
                )
                val card = JsonExtractor.extract(raw) ?: throw LlmError(LlmErrorKind.PARSE, "模型没吐 JSON")
                val flags = ScoreMath.normalizeFlags(card, 3)
                val flagCount = flags.size
                val scores = ScoreMath.normalizeScores(card)
                var total = ScoreMath.computeTotal(scores, flagCount, scoreCfg)
                if (total < 0 && cfgSet) total = ScoreMath.singleScore(card)
                val grade = when {
                    total >= 0 -> ScoreMath.computeGrade(total, flagCount, scoreCfg)
                    cfgSet -> "未分析"
                    else -> "不打分"
                }
                card.put("total", total)
                card.put("grade", grade)
                ports.addAnalysis(
                    itemId, useSkill.id, total, grade,
                    card.optJSONObject("scores")?.toString() ?: "{}",
                    JSONArray(flags).toString(), card.toString(),
                    useSkill.model.ifBlank { cfg.model }
                )
                if (attachItemId == null && total >= scoreCfg.tHigh) {
                    ports.onHighNutritionSaved(itemId)
                }
                return Result(
                    itemId, useSkill.id, useSkill.name, card.optString("oneLine"),
                    total, grade, flags, card, false, null
                )
            } catch (e: LlmError) {
                if (e.kind == LlmErrorKind.CANCELLED) {
                    return cancelledResult(itemId, useSkill)
                }
                lastErr = e.message ?: e.toString()
                if (LlmErrorClassifier.isFatalForJsonRetry(e)) break
            } catch (e: Exception) {
                lastErr = e.message ?: e.toString()
            }
        }
        val card = heuristic(cut)
        card.put("error", lastErr)
        card.put("oneLine", LlmErrorClassifier.humanMessage(lastErr, true))
        val un = ungraded(card)
        ports.addAnalysis(itemId, useSkill.id, -1, "未分析", "{}", "[]", un.toString(), "local")
        return Result(
            itemId, useSkill.id, useSkill.name, card.optString("oneLine"),
            -1, "未分析", emptyList(), un, true, lastErr
        )
    }

    fun reanalyze(itemId: Long, skillId: String?, cancelToken: CancelToken? = null): Result {
        val meta = ports.itemMeta(itemId)
            ?: return Result(
                itemId, skillId ?: "none", "未配置", "这条找不到了，可能已经删了。",
                -1, "未分析", emptyList(), JSONObject(), true, "找不到这条"
            )
        if (meta.text.isBlank() && meta.mediaPath.isBlank()) {
            return Result(
                itemId, skillId ?: "none", "未配置", "这条没有正文，没法重评。",
                -1, "未分析", emptyList(), JSONObject(), true, "没有正文"
            )
        }
        return analyze(
            meta.appName, meta.title, meta.url, meta.text, meta.source,
            skillId, meta.mediaPath.ifBlank { null },
            attachItemId = itemId, skipDedupe = true, cancelToken = cancelToken
        )
    }

    private fun analyzeImage(
        appName: String,
        title: String,
        url: String,
        source: String,
        skill: Skill?,
        mediaPath: String,
        attachItemId: Long?,
        cancelToken: CancelToken?
    ): Result {
        val itemId = attachItemId
            ?: ports.addItem(appName, "", url, title.ifBlank { "一张图片" }, "", source, mediaPath, "")
        val useSkill = skill ?: return noSkill(itemId, "")
        val v = ports.vision()
        if (!v.ready) {
            val card = imageCard("这张图我还没法读：还没配能看图的模型。")
            ports.addAnalysis(itemId, useSkill.id, -1, "未分析", "{}", "[]", card.toString(), "local")
            return Result(
                itemId, useSkill.id, useSkill.name, card.optString("oneLine"),
                -1, "未分析", emptyList(), card, true, null
            )
        }
        val scoreCfg = if (useSkill.scored) ports.scoreCfg() else ScoreCfg(0, 0, 0, 0, 0)
        val cfgSet = useSkill.scored && scoreCfg.let { it.wA + it.wB + it.wC + it.wD + it.wE > 0 }
        try {
            cancelToken?.checkCancelled()
            val raw = ports.chatVision(
                v.baseUrl, v.apiKey, v.model,
                useSkill.system + CALIB + SHAPE + (if (cfgSet) SCORE_SHAPE else ""),
                "这张图里是一段内容（可能是文章截图或笔记）。请先把它读出来，再按同样的 JSON 结构分析。\n" +
                    useSkill.user.replace("{{text}}", "（见图片）"),
                mediaPath, useSkill.maxTokens, useSkill.temperature, cancelToken
            )
            val card = JsonExtractor.extract(raw) ?: throw LlmError(LlmErrorKind.PARSE, "模型没吐 JSON")
            val flags = ScoreMath.normalizeFlags(card, 3)
            val flagCount = flags.size
            val scores = ScoreMath.normalizeScores(card)
            var total = ScoreMath.computeTotal(scores, flagCount, scoreCfg)
            if (total < 0 && cfgSet) total = ScoreMath.singleScore(card)
            val grade = when {
                total >= 0 -> ScoreMath.computeGrade(total, flagCount, scoreCfg)
                cfgSet -> "未分析"
                else -> "不打分"
            }
            card.put("total", total)
            card.put("grade", grade)
            ports.addAnalysis(
                itemId, useSkill.id, total, grade,
                card.optJSONObject("scores")?.toString() ?: "{}",
                JSONArray(flags).toString(), card.toString(), v.model
            )
            if (attachItemId == null && total >= scoreCfg.tHigh) {
                ports.onHighNutritionSaved(itemId)
            }
            return Result(
                itemId, useSkill.id, useSkill.name, card.optString("oneLine"),
                total, grade, flags, card, false, null
            )
        } catch (e: LlmError) {
            if (e.kind == LlmErrorKind.CANCELLED) return cancelledResult(itemId, useSkill)
            return imageErrorResult(itemId, useSkill, e.message ?: "")
        } catch (e: Exception) {
            return imageErrorResult(itemId, useSkill, e.message ?: "")
        }
    }

    private fun imageErrorResult(itemId: Long, useSkill: Skill, err: String): Result {
        val card = imageCard("图存下来了，但看图模型没连上：" + LlmErrorClassifier.humanMessage(err) + "。可以点卡片页的「重试分析」。")
        card.put("error", err)
        ports.addAnalysis(itemId, useSkill.id, -1, "未分析", "{}", "[]", card.toString(), "local")
        return Result(
            itemId, useSkill.id, useSkill.name, card.optString("oneLine"),
            -1, "未分析", emptyList(), card, true, err
        )
    }

    private fun cancelledResult(itemId: Long, useSkill: Skill): Result = Result(
        itemId, useSkill.id, useSkill.name, "已取消分析",
        -1, "未分析", emptyList(), JSONObject(), true, "已取消"
    )

    private fun noSkill(itemId: Long, body: String): Result {
        val card = shortCard(body)
        card.put("oneLine", "没有启用的技能，这条还没分析。去「技能库」启用一个。")
        ports.addAnalysis(itemId, "none", -1, "未分析", "{}", "[]", card.toString(), "local")
        return Result(
            itemId, "none", "未配置", card.optString("oneLine"),
            -1, "未分析", emptyList(), card, true, null
        )
    }

    private fun autoTitleOf(body: String): String {
        val junk = { l: String ->
            l.length < 8 ||
                l.contains("双指") || l.contains("左右滑动") || l.contains("查看更多内容") ||
                l.matches(Regex("^图片[,，].*")) ||
                l.matches(Regex("^(评论|点赞|赞|收藏|浏览|转发|分享|关注|邀请回答|写回答)[\\s:：]*[\\d.]+[万wWkK]?$")) ||
                l.matches(Regex("^[\\d.]+[万wWkK]?$"))
        }
        return body.replace(Regex("https?://\\S+"), " ").trim()
            .lineSequence().map { it.trim() }.filter { it.isNotBlank() }
            .firstOrNull { !junk(it) }?.take(30)?.trim() ?: ""
    }

    private fun renderPrompt(tpl: String, appName: String, title: String, url: String, text: String): String {
        return tpl.replace("{{app}}", appName.ifBlank { "未知来源" })
            .replace("{{title}}", title.ifBlank { "无标题" })
            .replace("{{url}}", url.ifBlank { "无" })
            .replace("{{text}}", text)
    }

    private fun strList(arr: JSONArray?): List<String> {
        val l = ArrayList<String>()
        if (arr != null) for (i in 0 until arr.length()) l.add(arr.optString(i))
        return l
    }

    private fun ungraded(card: JSONObject): JSONObject {
        card.optJSONObject("scores")?.let { card.put("rough", it) }
        card.optJSONArray("flags")?.let { card.put("roughFlags", it) }
        card.put("scores", JSONObject().put("A", -1).put("B", -1).put("C", -1).put("D", -1).put("E", -1))
        card.put("flags", JSONArray())
        card.put("total", -1)
        card.put("grade", "未分析")
        card.put("unanalyzed", true)
        return card
    }

    private fun snap(v: Double): Int = (Math.round(v / 25.0) * 25).toInt().coerceIn(0, 100)

    private fun snap(v: Int): Int = snap(v.toDouble())

    private fun count(t: String, re: Regex): Int = re.findAll(t).count()

    private fun heuristic(t: String): JSONObject {
        val evidence = count(t, Regex("(\\d+(\\.\\d+)?[%％])|(\\d{4}年)|(《[^》]{2,20}》)|(https?://)|(据.{0,8}(研究|报告|数据))"))
        val absolutes = count(t, Regex("一定|必然|绝对|所有人|所有人都|从来没有|唯一|必须|永远|不可能|百分百"))
        val hedges = count(t, Regex("可能|也许|大概|我觉得|不确定|部分|某些|一般|通常"))
        val structure = count(t, Regex("因为|所以|首先|其次|但是|然而|因此|以至于|换句话说"))
        val meta = count(t, Regex("我可能|反例|前提|假设|边界|局限|另一种解释|未必"))

        val a = snap(if (structure == 0) 25 else if (structure >= 3) 75 else 50)
        val b = snap((evidence * 25).coerceAtMost(100).toDouble())
        val c = snap((100 - absolutes * 25 + hedges * 5).coerceIn(0, 100).toDouble())
        val d = snap(when {
            t.length < 200 -> 25.0
            t.length < 600 -> 50.0
            t.length < 1500 -> 75.0
            else -> 75.0
        })
        val e = snap((25 + meta * 25).coerceAtMost(100).toDouble())

        val flags = ArrayList<String>()
        if (absolutes >= 2) flags.add("绝对化断言")
        if (absolutes >= 4) flags.add("情绪代替论证")
        if (evidence == 0 && t.length > 200) flags.add("无源权威")
        if (t.contains("限时") || t.contains("仅剩") || t.contains("最后")) flags.add("紧迫稀缺")
        if (t.contains("大家都在") || t.contains("万人")) flags.add("社会认同堆砌")

        val scores = JSONObject().put("A", a).put("B", b).put("C", c).put("D", d).put("E", e)
        val sections = JSONObject()
            .put("nutrition", "（本地粗评）篇幅 " + t.length + " 字，像一段" + if (t.length > 800) "长文" else "短文" + "。")
            .put("skeleton", "（本地粗评）出现 " + structure + " 处连接词、 " + hedges + " 处留有余地的话。")
            .put("evidence", "（本地粗评）可核查线索约 " + evidence + " 处。")
            .put("rhetoric", "（本地粗评）绝对化表达 " + absolutes + " 处，红旗 " + flags.size + " 个。")
            .put("intent", "（本地粗评）判断不了真实意图，配好 API Key 后我会认真读。")
            .put("rebuttal", "（本地粗评）先问一句：它给出的是可验证的证据，还是只是让你觉得？")
            .put("questions", JSONArray().put("它的结论建立在哪个前提上？").put("有反例吗？").put("如果它错了，谁受益？"))

        val oneLine = if (t.length >= 1500) "看完了，信息不少，但我还没配钥匙，只能数数。" else "很短，我随手记了个大概。"
        return JSONObject()
            .put("oneLine", oneLine)
            .put("scores", scores)
            .put("flags", JSONArray(flags))
            .put("sections", sections)
            .put("action", "挑一句你信的话，去找它的原始出处。")
            .put("local", true)
    }

    private fun linkOnlyCard(reason: String): JSONObject {
        val sections = JSONObject()
            .put("nutrition", "没拿到正文，只有一条链接。")
            .put("skeleton", "无内容可拆。")
            .put("evidence", "无内容可审。")
            .put("rhetoric", "—")
            .put("intent", "那个 App 只肯把标题和链接交出来，正文还留在它自己手里。")
            .put("rebuttal", "—")
            .put("questions", JSONArray()
                .put("这段话到底在讲什么？")
                .put("作者给的是数据还是故事？")
                .put("有没有反面证据被省略？"))
        return JSONObject()
            .put("oneLine", "只拿到一个链接，正文没跟过来")
            .put("scores", JSONObject().put("A", -1).put("B", -1).put("C", -1).put("D", -1).put("E", -1))
            .put("flags", JSONArray())
            .put("sections", sections)
            .put("reason", reason)
            .put("action", "原因：" + reason +
                "\n\n四条路，挑一条：\n① 截图整页 → 分享给大肥鱼（我用本地 OCR 直接读图上的字，不用 Key）；" +
                "\n② 点下面「在浏览器打开」自己看，看完回来喂我正文；" +
                "\n③ 长按选中正文 → 复制 → 点「喂一条」粘贴；" +
                "\n④ 设置 → 链接解析，粘一段站点 Cookie（知乎、小红书都要登录才给正文）。")
    }

    private fun shortCard(t: String): JSONObject {
        val sections = JSONObject()
            .put("nutrition", "太短了，读不出营养。")
            .put("skeleton", "没有论证结构。")
            .put("evidence", "没有证据。")
            .put("rhetoric", "只有一句话或图片。")
            .put("intent", "可能是随手转发。")
            .put("rebuttal", "—")
            .put("questions", JSONArray().put("原文完整版在哪？"))
        return JSONObject()
            .put("oneLine", if (t.isBlank()) "收到一张图片，我还没学会看图。" else "太短了（" + t.length + " 字），我说不上来。")
            .put("scores", JSONObject().put("A", -1).put("B", -1).put("C", -1).put("D", -1).put("E", -1))
            .put("flags", JSONArray())
            .put("sections", sections)
            .put("action", "把正文复制过来再喂我一次。")
    }

    private fun imageCard(reason: String): JSONObject {
        val sections = JSONObject()
            .put("nutrition", "这是一张图，我还没读到里面的字。")
            .put("skeleton", "—")
            .put("evidence", "—")
            .put("rhetoric", "—")
            .put("intent", "—")
            .put("rebuttal", "—")
            .put("questions", JSONArray().put("图里最关键的那句话是什么？"))
        return JSONObject()
            .put("oneLine", reason.take(60))
            .put("scores", JSONObject().put("A", -1).put("B", -1).put("C", -1).put("D", -1).put("E", -1))
            .put("flags", JSONArray())
            .put("sections", sections)
            .put("action", "设置 → 看图模型：填地址、Key、模型名（如 qwen-vl-plus）。")
    }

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
}
