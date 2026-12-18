package com.jarvis.pocket.skill

import com.jarvis.pocket.data.ScoreCfg
import org.json.JSONArray
import org.json.JSONObject

/**
 * 纯 Kotlin 评分数学逻辑（无 Android Context 依赖，便于纯 JVM 单元测试）。
 */
object ScoreMath {

    /** 去重、去空并将红旗标签限制在 maxFlags 个以内，写回 card 保证展示与统计一致。 */
    fun normalizeFlags(card: JSONObject, maxFlags: Int = 3): List<String> {
        val arr = card.optJSONArray("flags")
        val out = ArrayList<String>()
        val seen = HashSet<String>()
        if (arr != null) {
            for (i in 0 until arr.length()) {
                val f = arr.optString(i).trim()
                if (f.isBlank() || f == "null") continue
                if (seen.add(f)) {
                    out.add(f)
                    if (out.size >= maxFlags) break
                }
            }
        }
        card.put("flags", JSONArray(out))
        return out
    }

    /** 把 scores 里的 A–E 统一成整数；大小写、字符串数字都兼容。缺项返回 null。 */
    fun normalizeScores(card: JSONObject): JSONObject? {
        val src = card.optJSONObject("scores") ?: return null
        val out = JSONObject()
        for (k in charArrayOf('A', 'B', 'C', 'D', 'E')) {
            val ks = k.toString()
            var v = src.optInt(ks, -1)
            if (v < 0) v = src.optInt(ks.lowercase(), -1)
            if (v < 0) v = src.optString(ks).trim().toIntOrNull() ?: -1
            if (v < 0) v = src.optString(ks.lowercase()).trim().toIntOrNull() ?: -1
            if (v < 0) return null
            out.put(ks, v)
        }
        card.put("scores", out)
        return out
    }

    /** 模型只给了一个总分（老技能提示词常这么要求）时的兜底。 */
    fun singleScore(card: JSONObject): Int {
        for (k in listOf("total", "score", "points", "总分", "分数")) {
            val v = card.optInt(k, -1)
            if (v in 0..100) return v
            val s = card.optString(k).trim().toIntOrNull() ?: -1
            if (s in 0..100) return s
        }
        return -1
    }

    fun computeTotal(scores: JSONObject?, flagCount: Int, cfg: ScoreCfg): Int {
        if (scores == null) return -1
        val a = scores.optInt("A", -1)
        val b = scores.optInt("B", -1)
        val c = scores.optInt("C", -1)
        val d = scores.optInt("D", -1)
        val e = scores.optInt("E", -1)
        if (a < 0 || b < 0 || c < 0 || d < 0 || e < 0) return -1
        val weightSum = cfg.wA + cfg.wB + cfg.wC + cfg.wD + cfg.wE
        if (weightSum <= 0) return -1 // 自由技能：不打分
        val raw = (cfg.wA * a + cfg.wB * b + cfg.wC * c + cfg.wD * d + cfg.wE * e) / weightSum.toDouble()
        val total = Math.round(raw).toInt() - cfg.flagPenalty * Math.min(flagCount, cfg.flagCap)
        return total.coerceIn(0, 100)
    }

    @Suppress("UNUSED_PARAMETER")
    fun computeGrade(total: Int, flagCount: Int, cfg: ScoreCfg): String {
        if (total < 0) return "不打分"
        return when {
            total >= cfg.tHigh -> "高营养"
            total >= cfg.tMid -> "正餐"
            total >= cfg.tLow -> "快餐"
            else -> "垃圾食品"
        }
    }
}
