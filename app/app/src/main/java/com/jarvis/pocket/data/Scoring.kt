package com.jarvis.pocket.data

import android.content.Context
import org.json.JSONObject

/**
 * 评分规则：五个维度的权重（百分比）+ 红旗扣分 + 分数线。
 * 全部可改，改完 Engine 立刻按新规则算。
 */
data class ScoreCfg(
    val wA: Int = 25,
    val wB: Int = 25,
    val wC: Int = 20,
    val wD: Int = 15,
    val wE: Int = 15,
    val flagPenalty: Int = 2,
    val flagCap: Int = 3,
    val tHigh: Int = 75,
    val tMid: Int = 60,
    val tLow: Int = 35
)

object Scoring {

    private const val NAME = "jarvis"
    private const val K = "scoring"

    fun get(ctx: Context): ScoreCfg {
        val raw = ctx.getSharedPreferences(NAME, Context.MODE_PRIVATE).getString(K, null)
        if (raw.isNullOrBlank()) return ScoreCfg()
        // 旧版本内置的那套权重（25/25/20/15/15、红旗扣 3 封顶 4）直接作废，
        // 不再让历史配置覆盖新的「五维均权、红旗不扣分」规则。
        if (raw.contains("\"pen\":3") && raw.contains("\"cap\":4")) return ScoreCfg()
        return try {
            val o = JSONObject(raw)
            ScoreCfg(
                wA = o.optInt("wA", 25),
                wB = o.optInt("wB", 25),
                wC = o.optInt("wC", 20),
                wD = o.optInt("wD", 15),
                wE = o.optInt("wE", 15),
                flagPenalty = o.optInt("pen", 2),
                flagCap = o.optInt("cap", 3),
                tHigh = o.optInt("tHigh", 75),
                tMid = o.optInt("tMid", 60),
                tLow = o.optInt("tLow", 35)
            )
        } catch (_: Exception) {
            ScoreCfg()
        }
    }

    fun save(ctx: Context, c: ScoreCfg) {
        val o = JSONObject()
            .put("wA", c.wA).put("wB", c.wB).put("wC", c.wC).put("wD", c.wD).put("wE", c.wE)
            .put("pen", c.flagPenalty).put("cap", c.flagCap)
            .put("tHigh", c.tHigh).put("tMid", c.tMid).put("tLow", c.tLow)
        ctx.getSharedPreferences(NAME, Context.MODE_PRIVATE).edit().putString(K, o.toString()).apply()
    }

    fun reset(ctx: Context) = save(ctx, ScoreCfg())

    /** 给人看的一句话公式。 */
    fun formula(c: ScoreCfg): String {
        val w = { v: Int -> if (v % 5 == 0) (v / 100.0).toString() else String.format("%.2f", v / 100.0) }
        return "总分 = ${w(c.wA)}·A + ${w(c.wB)}·B + ${w(c.wC)}·C + ${w(c.wD)}·D + ${w(c.wE)}·E" +
            " − ${c.flagPenalty} × min(红旗数, ${c.flagCap})" +
            "\n等级：≥${c.tHigh} 高营养 / ${c.tMid}–${c.tHigh - 1} 正餐 / ${c.tLow}–${c.tMid - 1} 快餐 / <${c.tLow} 垃圾食品"
    }

    fun weightSum(c: ScoreCfg): Int = c.wA + c.wB + c.wC + c.wD + c.wE
}
