package com.jarvis.pocket.v2.domain.scoring

import org.json.JSONArray
import org.json.JSONObject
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
    val builtIn: Boolean = false
) {
    val weightSum: Int get() = dimensions.sumOf { it.weight.coerceAtLeast(0) }

    companion object {
        val DEFAULT_RED_FLAGS = listOf(
            "紧迫稀缺", "社会认同堆砌", "无源权威", "情绪代替论证",
            "信息不对称", "假两难", "幸存者偏差", "绝对化断言"
        )
        val DEFAULT_TIERS = listOf(
            ScoreTier(80, "精选", TierTone.EXCELLENT),
            ScoreTier(65, "推荐", TierTone.GOOD),
            ScoreTier(45, "速览", TierTone.NEUTRAL),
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
                ScoreTier(65, "推荐", TierTone.GOOD),
                ScoreTier(45, "速览", TierTone.NEUTRAL),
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
            flagPenalty = 2,
            flagCap = 3,
            tiers = listOf(
                ScoreTier(78, "高营养", TierTone.EXCELLENT),
                ScoreTier(62, "正餐", TierTone.GOOD),
                ScoreTier(42, "快餐", TierTone.NEUTRAL),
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
            flagPenalty = 3,
            flagCap = 3,
            tiers = listOf(
                ScoreTier(78, "可信", TierTone.EXCELLENT),
                ScoreTier(60, "参考", TierTone.GOOD),
                ScoreTier(42, "存疑", TierTone.NEUTRAL),
                ScoreTier(0, "高风险", TierTone.LOW)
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
            builtIn = o.optBoolean("builtIn", false)
        )
    }
}

object RubricMath {

    fun buildPromptInstruction(rubric: ScoringRubric): String {
        val dimsSpec = rubric.dimensions.joinToString("，") { d ->
            val desc = if (d.description.isNotBlank()) "（${d.description}）" else ""
            "\"${d.key}\":0-100【${d.name}$desc】"
        }
        val sb = StringBuilder()
        sb.append("\n\n【附加评分模块：").append(rubric.name).append("】\n")
        sb.append("请在 JSON 中额外输出 \"scores\":{").append(dimsSpec).append("}。\n")
        sb.append("评分校准（0-100 连续整数，严禁套用 0/25/50/75/100 跳档）：\n")
        sb.append("- 正常可读的经验贴/科普/讨论通常落在 60–75 分；\n")
        sb.append("- 有扎实数据、一手实战经验或独到洞察的内容 78–92 分；\n")
        sb.append("- 只有逻辑混乱、纯情绪宣泄或明显水文时才低于 45 分。\n")
        sb.append("不要为了显得严格而刻意压低分数，也不要输出单独的总分字段。")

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
                out[dim.key] = v
                cleanJson.put(dim.key, v)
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
