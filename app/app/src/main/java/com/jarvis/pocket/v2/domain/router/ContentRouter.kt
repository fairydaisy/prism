package com.jarvis.pocket.v2.domain.router

import com.jarvis.pocket.v2.domain.model.JsonExtractor
import com.jarvis.pocket.v2.domain.model.Skill
import com.jarvis.pocket.v2.domain.scoring.RubricPresets
import com.jarvis.pocket.v2.domain.scoring.ScoringRubric

enum class ContentCategory(
    val id: String,
    val label: String,
    val defaultSkillId: String,
    val defaultRubricId: String,
    val needsWebVerify: Boolean
) {
    PROMO_PITCH("promo_pitch", "推广带货", "promo_guard", RubricPresets.ID_ANTI_HYPE, false),
    STORY_ANECDOTE("story_anecdote", "故事经历", "story_audit", RubricPresets.ID_STORY_CREDIBILITY, false),
    SCIENCE_EXPLAINER("science_explainer", "科普核查", "science_factcheck", RubricPresets.ID_SCIENCE_FACTCHECK, true),
    RIGOROUS_ESSAY("rigorous_essay", "硬核论证", "rigorous_dissect", RubricPresets.ID_RIGOROUS_AUDIT, false),
    DAILY_OPINION("daily_opinion", "日常阅读", "daily_reader", RubricPresets.ID_DAILY_BALANCED, false),
    NEWS_CURRENT("news_current", "新闻热点", "news_verify", RubricPresets.ID_NEWS_SOURCE_VERIFY, true),
    ATOMIC_NOTE("atomic_note", "灵感卡片", "atomic_card", RubricPresets.ID_ATOMIC_INSPIRATION, false);

    companion object {
        fun fromId(raw: String): ContentCategory? {
            val k = raw.trim().lowercase()
            return entries.firstOrNull { it.id == k }
        }
    }
}

data class RouteDecision(
    val category: ContentCategory,
    val reason: String = "",
    val verifyClaims: List<String> = emptyList(),
    val usedLlm: Boolean = false,
    val selectedSkillId: String = "",
    val selectedRubricId: String = ""
)

object ContentRouter {

    private val SKILL_DEFAULT_RUBRIC = mapOf(
        "promo_guard" to RubricPresets.ID_ANTI_HYPE,
        "story_audit" to RubricPresets.ID_STORY_CREDIBILITY,
        "science_factcheck" to RubricPresets.ID_SCIENCE_FACTCHECK,
        "rigorous_dissect" to RubricPresets.ID_RIGOROUS_AUDIT,
        "daily_reader" to RubricPresets.ID_DAILY_BALANCED,
        "news_verify" to RubricPresets.ID_NEWS_SOURCE_VERIFY,
        "atomic_card" to RubricPresets.ID_ATOMIC_INSPIRATION
    )

    fun defaultRubricIdForSkill(skillId: String): String? = SKILL_DEFAULT_RUBRIC[skillId]

    fun buildClassifierSystemPrompt(): String =
        "你是超轻量内容分类器。请根据标题与正文判断内容所属主分类，只输出一个 JSON 对象：\n" +
            "{\"category\":\"<id>\",\"reason\":\"15字内理由\",\"claims\":[\"待联网核查的关键事实或数据\"]}\n" +
            "可选 category 仅限：\n" +
            "- promo_pitch：推广带货、软广种草、测评卖货、卖课引流\n" +
            "- story_anecdote：亲历故事、情感/职场八卦、他人经历叙述\n" +
            "- science_explainer：生物/医学/心理/经济/科技等科普与机制解释\n" +
            "- rigorous_essay：哲学/历史/社会学/方法论等长篇严密论证\n" +
            "- daily_opinion：日常经验贴、观点讨论、职场生活感悟\n" +
            "- news_current：突发新闻、官方通报、政策解读、热点事件\n" +
            "- atomic_note：短摘录、金句、单一概念、工具清单碎片\n" +
            "仅当 category 为 science_explainer 或 news_current 时，在 claims 中最多给出 2 条适合搜索核查的短查询；其他分类输出 []。"

    fun buildDynamicClassifierSystemPrompt(
        skills: List<Skill>,
        rubrics: List<ScoringRubric>,
        includeRubrics: Boolean
    ): String {
        val sb = StringBuilder()
        sb.append("你是超轻量内容分类器。请根据标题与正文判断内容所属主分类，并从下方列表中选出最匹配的分析技能")
        if (includeRubrics) sb.append("与评分方案")
        sb.append("（支持用户新建的自定义技能与方案）。只输出一个 JSON 对象：\n")
        sb.append("{\"category\":\"<cat_id>\",\"skillId\":\"<best_skill_id>\",\"rubricId\":\"<best_rubric_id_or_empty>\",\"reason\":\"15字内理由\",\"claims\":[\"待核查的关键事实或数据\"]}\n\n")
        sb.append("可选 category：\n")
        sb.append("- promo_pitch：推广带货、软广种草、测评卖货、卖课引流\n")
        sb.append("- story_anecdote：亲历故事、情感/职场八卦、他人经历叙述\n")
        sb.append("- science_explainer：生物/医学/心理/经济/科技等科普与机制解释\n")
        sb.append("- rigorous_essay：哲学/历史/社会学/方法论等长篇严密论证\n")
        sb.append("- daily_opinion：日常经验贴、观点讨论、职场生活感悟\n")
        sb.append("- news_current：突发新闻、官方通报、政策解读、热点事件\n")
        sb.append("- atomic_note：短摘录、金句、单一概念、工具清单碎片\n\n")
        if (skills.isNotEmpty()) {
            sb.append("可选 skillId：\n")
            skills.forEach { sk ->
                val hint = sk.desc.trim().ifBlank { "按名称匹配" }.take(60)
                sb.append("- ").append(sk.id).append("：名称「").append(sk.name).append("」｜适用：").append(hint).append('\n')
            }
            sb.append('\n')
        }
        if (includeRubrics && rubrics.isNotEmpty()) {
            sb.append("可选 rubricId：\n")
            rubrics.forEach { rb ->
                val hint = rb.description.trim()
                    .ifBlank { rb.dimensions.joinToString("、") { it.name } }
                    .take(60)
                sb.append("- ").append(rb.id).append("：名称「").append(rb.name).append("」｜适用：").append(hint).append('\n')
            }
            sb.append('\n')
        } else {
            sb.append("本次无需选择评分方案，rubricId 输出空字符串 \"\"。\n")
        }
        sb.append("仅当 category 为 science_explainer 或 news_current 时，在 claims 中最多给出 2 条适合搜索核查的短查询；其他分类输出 []。")
        return sb.toString()
    }

    fun buildClassifierUserPrompt(appName: String, title: String, text: String): String {
        val preview = text.trim().take(1200)
        return buildString {
            if (appName.isNotBlank()) append("来源：").append(appName).append('\n')
            if (title.isNotBlank()) append("标题：").append(title).append('\n')
            append("正文片段：\n").append(preview)
        }
    }

    fun parseDecision(raw: String): RouteDecision? {
        val obj = JsonExtractor.extract(raw) ?: return null
        val cat = ContentCategory.fromId(obj.optString("category")) ?: return null
        val reason = obj.optString("reason").trim().take(60)
        val claims = ArrayList<String>()
        val arr = obj.optJSONArray("claims")
        if (arr != null && cat.needsWebVerify) {
            for (i in 0 until arr.length()) {
                val s = arr.optString(i).trim()
                if (s.length in 3..80) {
                    claims.add(s)
                    if (claims.size >= 2) break
                }
            }
        }
        val selectedSkillId = obj.optString("skillId").trim()
        val selectedRubricId = obj.optString("rubricId").trim()
        return RouteDecision(
            category = cat,
            reason = reason,
            verifyClaims = claims,
            usedLlm = true,
            selectedSkillId = selectedSkillId,
            selectedRubricId = selectedRubricId
        )
    }

    fun heuristicClassify(appName: String, title: String, text: String): RouteDecision {
        val combined = (title + "\n" + text).trim()
        val low = combined.lowercase()
        val compactLen = combined.replace(Regex("\\s+"), "").length

        val promoHits = PROMO_RE.findAll(low).count()
        val scienceHits = SCIENCE_RE.findAll(low).count()
        val newsHits = NEWS_RE.findAll(low).count()
        val storyHits = STORY_RE.findAll(low).count()
        val essayHits = ESSAY_RE.findAll(low).count()

        val cat = when {
            promoHits >= 2 || (promoHits >= 1 && Regex("(链接|下单|领券|私信我|闭眼入|回购)").containsMatchIn(low)) ->
                ContentCategory.PROMO_PITCH
            scienceHits >= 2 || (scienceHits >= 1 && Regex("(研究|实验|论文|期刊|数据|统计|机制)").containsMatchIn(low)) ->
                ContentCategory.SCIENCE_EXPLAINER
            newsHits >= 2 || (newsHits >= 1 && Regex("(日|月).{0,3}(报道|消息|发布|宣布|通报)").containsMatchIn(low)) ->
                ContentCategory.NEWS_CURRENT
            storyHits >= 2 ->
                ContentCategory.STORY_ANECDOTE
            essayHits >= 2 && compactLen >= 300 ->
                ContentCategory.RIGOROUS_ESSAY
            compactLen in 1..140 ->
                ContentCategory.ATOMIC_NOTE
            else ->
                ContentCategory.DAILY_OPINION
        }

        val claims = if (cat.needsWebVerify) {
            listOfNotNull(title.trim().take(40).ifBlank { combined.lineSequence().firstOrNull()?.trim()?.take(40) })
        } else {
            emptyList()
        }
        return RouteDecision(cat, "本地规则判定", claims, usedLlm = false)
    }

    fun resolveSkill(
        decision: RouteDecision?,
        candidateSkills: List<Skill>,
        fallbackSkill: Skill?,
        autoSelectSkill: Boolean
    ): Skill? {
        if (!autoSelectSkill || decision == null) return fallbackSkill
        if (candidateSkills.isEmpty()) return fallbackSkill
        if (candidateSkills.size == 1) return candidateSkills.first()
        if (decision.selectedSkillId.isNotBlank()) {
            candidateSkills.firstOrNull { it.id == decision.selectedSkillId }?.let { return it }
        }
        return candidateSkills.firstOrNull { it.id == decision.category.defaultSkillId }
            ?: candidateSkills.firstOrNull { it.id == fallbackSkill?.id }
            ?: candidateSkills.first()
    }

    fun resolveRubric(
        decision: RouteDecision?,
        candidateRubrics: List<ScoringRubric>,
        fallbackRubric: ScoringRubric?,
        autoSelectRubric: Boolean,
        selectedSkillId: String = ""
    ): ScoringRubric? {
        if (!autoSelectRubric || decision == null) return fallbackRubric
        if (candidateRubrics.isEmpty()) return fallbackRubric
        if (candidateRubrics.size == 1) return candidateRubrics.first()
        // 1. 优先尊重用户自定义评分方案（builtIn = false）
        if (decision.selectedRubricId.isNotBlank()) {
            candidateRubrics.firstOrNull { it.id == decision.selectedRubricId && !it.builtIn }?.let { return it }
        }
        // 2. 未自定义时，优先对齐已选技能配套的默认内置评分方案（防止技能与标尺错位）
        if (selectedSkillId.isNotBlank()) {
            defaultRubricIdForSkill(selectedSkillId)?.let { mappedId ->
                candidateRubrics.firstOrNull { it.id == mappedId }?.let { return it }
            }
        }
        // 3. 兜底回退到路由器指定的方案 / 分类默认方案 / 当前默认方案
        if (decision.selectedRubricId.isNotBlank()) {
            candidateRubrics.firstOrNull { it.id == decision.selectedRubricId }?.let { return it }
        }
        return candidateRubrics.firstOrNull { it.id == decision.category.defaultRubricId }
            ?: candidateRubrics.firstOrNull { it.id == fallbackRubric?.id }
            ?: candidateRubrics.first()
    }

    private val PROMO_RE = Regex("(带货|种草|测评|安利|下单|领券|优惠|促销|直播间|闭眼入|必买|回购|好物|平替|报课|训练营|私信我|转化|开团|卖课)")
    private val SCIENCE_RE = Regex("(科普|生物|医学|临床|心理|心理学|神经|多巴胺|基因|免疫|经济学|边际|概率|统计|实验|论文|研究显示|期刊|效应|机制|定律)")
    private val NEWS_RE = Regex("(突发|官宣|通报|公告|发布会|回应|新规|政策|法案|监管|央行|股价|财报|快讯|报道|新闻|据悉|辟谣)")
    private val STORY_RE = Regex("(我朋友|前任|老公|老婆|婆婆|亲身经历|那天|分手|辞职|相亲|故事|真实经历|哭了|吐槽|老板让我|同事)")
    private val ESSAY_RE = Regex("(哲学|历史|本体论|认识论|结构主义|博弈论|系统论|范式|命题|演绎|归纳|前提|反例|异化|文明|制度|现代性)")
}
