package com.jarvis.pocket.v2.domain.scoring

import org.json.JSONArray
import org.json.JSONObject
import kotlin.math.pow
import kotlin.math.roundToInt

enum class TierTone(val key: String) {
    EXCELLENT("excellent"),
    GOOD("good"),
    NEUTRAL("neutral"),
    LOW("low");

    companion object {
        fun fromKey(k: String): TierTone = entries.firstOrNull { it.key == k } ?: NEUTRAL
    }
}

data class RubricDimension(
    val key: String,
    val name: String,
    val description: String,
    val weight: Int
)

data class ScoreTier(
    val minScore: Int,
    val label: String,
    val tone: TierTone
)

data class ScoringRubric(
    val id: String,
    val name: String,
    val description: String,
    val dimensions: List<RubricDimension>,
    val redFlagsEnabled: Boolean = true,
    val redFlagList: List<String> = DEFAULT_RED_FLAGS,
    val flagPenalty: Int = 0,
    val flagCap: Int = 3,
    val tiers: List<ScoreTier> = DEFAULT_TIERS,
    val builtIn: Boolean = false,
    val enabled: Boolean = true
) {
    val weightSum: Int get() = dimensions.sumOf { it.weight.coerceAtLeast(0) }

    companion object {
        val DEFAULT_RED_FLAGS = listOf(
            "紧迫稀缺", "社会认同堆砌", "无源权威", "情绪代替论证",
            "信息不对称", "假两难", "幸存者偏差", "绝对化断言"
        )
        val DEFAULT_TIERS = listOf(
            ScoreTier(80, "精选", TierTone.EXCELLENT),
            ScoreTier(68, "推荐", TierTone.GOOD),
            ScoreTier(50, "速览", TierTone.NEUTRAL),
            ScoreTier(0, "低质", TierTone.LOW)
        )
    }
}

data class ScoringPluginState(
    val enabled: Boolean = true,
    val activeRubricId: String = RubricPresets.ID_DAILY_BALANCED
)

data class ScoredEvaluation(
    val total: Int,
    val grade: String,
    val tierTone: TierTone,
    val dimensionScores: Map<String, Int>,
    val flags: List<String>
)

object RubricPresets {
    const val ID_DAILY_BALANCED = "daily_balanced"
    const val ID_RIGOROUS_AUDIT = "rigorous_audit"
    const val ID_ANTI_HYPE = "anti_hype"
    const val ID_STORY_CREDIBILITY = "story_credibility"
    const val ID_SCIENCE_FACTCHECK = "science_factcheck"
    const val ID_NEWS_SOURCE_VERIFY = "news_source_verify"
    const val ID_ATOMIC_INSPIRATION = "atomic_inspiration"

    fun all(): List<ScoringRubric> = listOf(
        ScoringRubric(
            id = ID_DAILY_BALANCED,
            name = "日常阅读均衡",
            description = "贴合日常文章与经验贴：重信息增量与实用启发，红旗仅温和提示不额外扣分",
            dimensions = listOf(
                RubricDimension("I", "信息增量", "提供了新事实、具体做法或反直觉视角", 30),
                RubricDimension("L", "逻辑清晰", "主线明确、论证连贯、表达不兜圈子", 25),
                RubricDimension("U", "实用启发", "能辅助判断或提供可复用的参考框架", 25),
                RubricDimension("E", "证据支撑", "有具体数据、一手经历或可验证案例支撑", 20)
            ),
            redFlagsEnabled = true,
            flagPenalty = 0,
            flagCap = 3,
            tiers = listOf(
                ScoreTier(80, "精选", TierTone.EXCELLENT),
                ScoreTier(68, "推荐", TierTone.GOOD),
                ScoreTier(50, "速览", TierTone.NEUTRAL),
                ScoreTier(0, "低质", TierTone.LOW)
            ),
            builtIn = true
        ),
        ScoringRubric(
            id = ID_RIGOROUS_AUDIT,
            name = "硬核论证审查",
            description = "偏学术与深度长文标准：严谨检验推理洁净度与认知层级",
            dimensions = listOf(
                RubricDimension("A", "论证结构", "前提清晰、推理链完整、正反对比严谨", 25),
                RubricDimension("B", "证据质地", "引用一手数据、论文或可核查客观来源", 25),
                RubricDimension("C", "推理洁净", "无偷换概念、滑坡谬误与情绪替代说理", 20),
                RubricDimension("D", "信息密度", "干货占比高，无注水铺垫与车轱辘话", 15),
                RubricDimension("E", "认知层级", "具备边界意识、元认知与反例审视", 15)
            ),
            redFlagsEnabled = true,
            flagPenalty = 0,
            flagCap = 3,
            tiers = listOf(
                ScoreTier(78, "高营养", TierTone.EXCELLENT),
                ScoreTier(66, "正餐", TierTone.GOOD),
                ScoreTier(50, "快餐", TierTone.NEUTRAL),
                ScoreTier(0, "低质", TierTone.LOW)
            ),
            builtIn = true
        ),
        ScoringRubric(
            id = ID_ANTI_HYPE,
            name = "种草与营销防坑",
            description = "专审测评、安利与知识付费：聚焦客观实测与利益透明度",
            dimensions = listOf(
                RubricDimension("O", "客观实测", "对比参数、真实使用体验与缺点披露是否充分", 35),
                RubricDimension("T", "利益透明", "是否隐瞒恰饭/引流/卖课动机，是否制造焦虑", 30),
                RubricDimension("R", "风险提示", "是否说明适用边界、隐性成本与副作用", 20),
                RubricDimension("P", "可复现性", "经验与结论能否被普通读者独立复现", 15)
            ),
            redFlagsEnabled = true,
            redFlagList = listOf("隐蔽软广", "制造焦虑", "紧迫稀缺", "幸存者偏差", "绝对化断言", "信息不对称"),
            flagPenalty = 0,
            flagCap = 3,
            tiers = listOf(
                ScoreTier(78, "可信", TierTone.EXCELLENT),
                ScoreTier(66, "参考", TierTone.GOOD),
                ScoreTier(50, "存疑", TierTone.NEUTRAL),
                ScoreTier(0, "高风险", TierTone.LOW)
            ),
            builtIn = true
        ),
        ScoringRubric(
            id = ID_STORY_CREDIBILITY,
            name = "故事可信度体检",
            description = "适用亲历、八卦与案例故事：聚焦时间线自洽、细节真实度与情绪煽动",
            dimensions = listOf(
                RubricDimension("D", "细节与时间线", "人物、时间、地点与成本细节是否具体可核对", 35),
                RubricDimension("L", "逻辑与常识自洽", "事件推进与动机是否符合现实常识与利益逻辑", 25),
                RubricDimension("M", "情绪中立度", "是否克制煽情、避免刻意制造愤怒或焦虑", 20),
                RubricDimension("P", "视角客观性", "是否承认局限或保留对方视角而非单边叙事", 20)
            ),
            redFlagsEnabled = true,
            redFlagList = listOf("编造痕迹", "时间线矛盾", "情绪煽动", "幸存者偏差", "单一视角", "绝对化断言"),
            flagPenalty = 0,
            flagCap = 3,
            tiers = listOf(
                ScoreTier(78, "较可信", TierTone.EXCELLENT),
                ScoreTier(66, "待印证", TierTone.GOOD),
                ScoreTier(50, "存疑", TierTone.NEUTRAL),
                ScoreTier(0, "偏编造", TierTone.LOW)
            ),
            builtIn = true
        ),
        ScoringRubric(
            id = ID_SCIENCE_FACTCHECK,
            name = "科普严谨度审查",
            description = "适用生物、心理、经济等科普内容：核验信源、机制准确性与因果边界",
            dimensions = listOf(
                RubricDimension("F", "事实与信源可靠", "核心数据与结论是否来自论文、官方统计或权威综述", 35),
                RubricDimension("M", "机制解释准确", "底层原理是否表述清晰且无明显概念错位", 25),
                RubricDimension("C", "因果与边界严谨", "是否区分相关与因果，并说明适用人群与限制条件", 25),
                RubricDimension("R", "表达清晰度", "能否用准确通俗的语言传递复杂知识", 15)
            ),
            redFlagsEnabled = true,
            redFlagList = listOf("伪科学", "无源权威", "相关当因果", "夸大效果", "断章取义", "以偏概全"),
            flagPenalty = 0,
            flagCap = 3,
            tiers = listOf(
                ScoreTier(80, "严谨", TierTone.EXCELLENT),
                ScoreTier(68, "基本靠谱", TierTone.GOOD),
                ScoreTier(50, "需复核", TierTone.NEUTRAL),
                ScoreTier(0, "失实风险", TierTone.LOW)
            ),
            builtIn = true
        ),
        ScoringRubric(
            id = ID_NEWS_SOURCE_VERIFY,
            name = "资讯信源核验",
            description = "适用新闻热点、政策解读与行业快讯：检查一手信源与事实评论分离度",
            dimensions = listOf(
                RubricDimension("S", "一手信源明确", "是否给出明确公告、原始文件或权威报道出处", 35),
                RubricDimension("O", "事实与评论分离", "客观陈述与记者/博主主观解读是否界限分明", 30),
                RubricDimension("B", "多方视角完整", "是否呈现相关各方的回应或关键反面信息", 20),
                RubricDimension("T", "背景时效清晰", "是否交代前因后果、发布时间与影响范围", 15)
            ),
            redFlagsEnabled = true,
            redFlagList = listOf("标题党", "二手洗稿", "情绪代替事实", "断章取义", "未证实传言"),
            flagPenalty = 0,
            flagCap = 3,
            tiers = listOf(
                ScoreTier(78, "信源扎实", TierTone.EXCELLENT),
                ScoreTier(66, "基本可靠", TierTone.GOOD),
                ScoreTier(50, "二手待核", TierTone.NEUTRAL),
                ScoreTier(0, "易误导", TierTone.LOW)
            ),
            builtIn = true
        ),
        ScoringRubric(
            id = ID_ATOMIC_INSPIRATION,
            name = "灵感卡片收藏",
            description = "适用短摘录、工具清单与金句碎片：重凝练度与跨场景迁移复用价值",
            dimensions = listOf(
                RubricDimension("C", "凝练度与密度", "是否简短精准、信息浓缩无冗余铺垫", 35),
                RubricDimension("U", "迁移复用价值", "能否直接沉淀为笔记或复用到日常工作决策", 35),
                RubricDimension("I", "启发与反直觉", "是否带来新的命名、框架或视角切换", 30)
            ),
            redFlagsEnabled = false,
            flagPenalty = 0,
            flagCap = 0,
            tiers = listOf(
                ScoreTier(80, "珍藏", TierTone.EXCELLENT),
                ScoreTier(68, "值得存", TierTone.GOOD),
                ScoreTier(50, "备查", TierTone.NEUTRAL),
                ScoreTier(0, "一般", TierTone.LOW)
            ),
            builtIn = true
        )
    )
}

object RubricJson {
    fun toJson(r: ScoringRubric): JSONObject {
        val dims = JSONArray()
        for (d in r.dimensions) {
            dims.put(
                JSONObject()
                    .put("key", d.key)
                    .put("name", d.name)
                    .put("description", d.description)
                    .put("weight", d.weight)
            )
        }
        val tiers = JSONArray()
        for (t in r.tiers) {
            tiers.put(
                JSONObject()
                    .put("minScore", t.minScore)
                    .put("label", t.label)
                    .put("tone", t.tone.key)
            )
        }
        return JSONObject()
            .put("schema", "jarvis-rubric/2")
            .put("id", r.id)
            .put("name", r.name)
            .put("description", r.description)
            .put("dimensions", dims)
            .put("redFlagsEnabled", r.redFlagsEnabled)
            .put("redFlagList", JSONArray(r.redFlagList))
            .put("flagPenalty", r.flagPenalty)
            .put("flagCap", r.flagCap)
            .put("tiers", tiers)
            .put("builtIn", r.builtIn)
            .put("enabled", r.enabled)
    }

    fun fromJson(o: JSONObject): ScoringRubric? {
        val id = o.optString("id").trim()
        val name = o.optString("name").trim()
        if (id.isBlank() || name.isBlank()) return null

        val dimsArr = o.optJSONArray("dimensions") ?: return null
        val dims = ArrayList<RubricDimension>()
        for (i in 0 until dimsArr.length()) {
            val d = dimsArr.optJSONObject(i) ?: continue
            val k = d.optString("key").trim()
            val n = d.optString("name").trim()
            if (k.isBlank() || n.isBlank()) continue
            dims.add(
                RubricDimension(
                    key = k,
                    name = n,
                    description = d.optString("description").trim(),
                    weight = d.optInt("weight", 20).coerceIn(0, 100)
                )
            )
        }
        if (dims.isEmpty()) return null

        val flags = ArrayList<String>()
        val fArr = o.optJSONArray("redFlagList")
        if (fArr != null) {
            for (i in 0 until fArr.length()) {
                val f = fArr.optString(i).trim()
                if (f.isNotBlank()) flags.add(f)
            }
        }

        val tiersArr = o.optJSONArray("tiers")
        val tiers = ArrayList<ScoreTier>()
        if (tiersArr != null) {
            for (i in 0 until tiersArr.length()) {
                val t = tiersArr.optJSONObject(i) ?: continue
                val lbl = t.optString("label").trim()
                if (lbl.isBlank()) continue
                tiers.add(
                    ScoreTier(
                        minScore = t.optInt("minScore", 0).coerceIn(0, 100),
                        label = lbl,
                        tone = TierTone.fromKey(t.optString("tone"))
                    )
                )
            }
        }

        return ScoringRubric(
            id = id,
            name = name,
            description = o.optString("description").trim(),
            dimensions = dims,
            redFlagsEnabled = o.optBoolean("redFlagsEnabled", true),
            redFlagList = flags.ifEmpty { ScoringRubric.DEFAULT_RED_FLAGS },
            flagPenalty = o.optInt("flagPenalty", 0).coerceIn(0, 20),
            flagCap = o.optInt("flagCap", 3).coerceIn(0, 10),
            tiers = tiers.ifEmpty { ScoringRubric.DEFAULT_TIERS }.sortedByDescending { it.minScore },
            builtIn = o.optBoolean("builtIn", false),
            enabled = o.optBoolean("enabled", true)
        )
    }
}

object RubricMath {

    /** 温和保序非线性提分校准曲线：raw/100 的 0.75 次幂，抬高正常内容得分同时保留低质区分度。 */
    fun calibrateScore(raw: Int): Int {
        if (raw <= 0) return 0
        if (raw >= 100) return 100
        return (100.0 * (raw / 100.0).pow(0.75)).roundToInt().coerceIn(0, 100)
    }

    fun buildPromptInstruction(rubric: ScoringRubric): String {
        val dimsSpec = rubric.dimensions.joinToString("，") { d ->
            val desc = if (d.description.isNotBlank()) "（${d.description}）" else ""
            "\"${d.key}\":0-100【${d.name}$desc】"
        }
        val sb = StringBuilder()
        sb.append("\n\n【附加评分模块：").append(rubric.name).append("】\n")
        sb.append("请在 JSON 中额外输出 \"scores\":{").append(dimsSpec).append("}。\n")
        sb.append("评分锚点校准（0-100 连续整数，严禁套用 0/25/50/75/100 跳档，按同平台/同体裁相对标准打分，不要拿学术论文门槛苛责日常经验贴或短评）：\n")
        sb.append("- 92–97：极少见的标杆级佳作（一手数据/深度洞察/可直接复用框架）；\n")
        sb.append("- 83–91：优质干货与高质量好文（信息增量大、逻辑清晰、值得收藏）；\n")
        sb.append("- 74–82：正常可读的合格内容（表达完整、有一定参考或娱乐价值，同平台中上水平）；\n")
        sb.append("- 56–73：略显单薄、逻辑偏弱或带一定营销/情绪倾向；\n")
        sb.append("- 0–55：明显水文、纯情绪宣泄、硬广堆砌或严重失实。\n")
        sb.append("按内容对普通读者的实际价值打分，避免批判人设导致的系统性压分，不要输出单独的总分字段。")

        if (rubric.redFlagsEnabled && rubric.redFlagList.isNotEmpty()) {
            sb.append("\n同时输出 \"flags\":[]（从 ")
                .append(rubric.redFlagList.joinToString("、"))
                .append(" 中最多选 3 个证据确凿的标签；无明显命中输出 []，不要凑数）。")
        }
        return sb.toString()
    }

    fun normalizeFlags(card: JSONObject, rubric: ScoringRubric): List<String> {
        if (!rubric.redFlagsEnabled) {
            card.put("flags", JSONArray())
            return emptyList()
        }
        val arr = card.optJSONArray("flags")
        val out = ArrayList<String>()
        val seen = HashSet<String>()
        if (arr != null) {
            for (i in 0 until arr.length()) {
                val f = arr.optString(i).trim()
                if (f.isBlank() || f == "null") continue
                if (seen.add(f)) {
                    out.add(f)
                    if (out.size >= 3) break
                }
            }
        }
        card.put("flags", JSONArray(out))
        return out
    }

    fun extractDimensionScores(card: JSONObject, rubric: ScoringRubric): Map<String, Int> {
        val src = card.optJSONObject("scores") ?: return emptyMap()
        val out = LinkedHashMap<String, Int>()
        val cleanJson = JSONObject()
        for (dim in rubric.dimensions) {
            var v = src.optInt(dim.key, -1)
            if (v < 0) v = src.optInt(dim.key.lowercase(), -1)
            if (v < 0) v = src.optInt(dim.key.uppercase(), -1)
            if (v < 0) v = src.optString(dim.key).trim().toIntOrNull() ?: -1
            if (v < 0) v = src.optString(dim.key.lowercase()).trim().toIntOrNull() ?: -1
            if (v < 0) v = src.optInt(dim.name, -1)
            if (v in 0..100) {
                val cal = calibrateScore(v)
                out[dim.key] = cal
                cleanJson.put(dim.key, cal)
            }
        }
        if (out.isNotEmpty()) card.put("scores", cleanJson)
        return out
    }

    fun evaluate(card: JSONObject, rubric: ScoringRubric): ScoredEvaluation {
        val flags = normalizeFlags(card, rubric)
        val dimScores = extractDimensionScores(card, rubric)

        var weightedSum = 0.0
        var activeWeightSum = 0
        for (dim in rubric.dimensions) {
            val s = dimScores[dim.key] ?: continue
            val w = dim.weight.coerceAtLeast(0)
            weightedSum += s * w
            activeWeightSum += w
        }

        var total = if (activeWeightSum > 0) {
            (weightedSum / activeWeightSum.toDouble()).roundToInt()
        } else {
            fallbackSingleScore(card)
        }

        if (total < 0) {
            return ScoredEvaluation(-1, "未评分", TierTone.NEUTRAL, emptyMap(), flags)
        }

        if (rubric.redFlagsEnabled && rubric.flagPenalty > 0 && rubric.flagCap > 0) {
            val capped = minOf(flags.size, rubric.flagCap)
            total -= rubric.flagPenalty * capped
        }
        total = total.coerceIn(0, 100)

        val sortedTiers = rubric.tiers.sortedByDescending { it.minScore }
        val matched = sortedTiers.firstOrNull { total >= it.minScore }
            ?: sortedTiers.lastOrNull()
            ?: ScoreTier(0, "已评分", TierTone.NEUTRAL)

        return ScoredEvaluation(
            total = total,
            grade = matched.label,
            tierTone = matched.tone,
            dimensionScores = dimScores,
            flags = flags
        )
    }

    private fun fallbackSingleScore(card: JSONObject): Int {
        for (k in listOf("total", "score", "points", "总分", "分数")) {
            val v = card.optInt(k, -1)
            if (v in 0..100) return v
            val s = card.optString(k).trim().toIntOrNull() ?: -1
            if (s in 0..100) return s
        }
        return -1
    }
}
