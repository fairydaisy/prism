package com.jarvis.pocket.skill

import com.jarvis.pocket.data.ScoreCfg
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Test

class ScoreMathTest {

    @Test
    fun `default weights compute expected total and grade`() {
        val scores = JSONObject().put("A", 100).put("B", 75).put("C", 75).put("D", 50).put("E", 50)
        // 0.25*100 + 0.25*75 + 0.20*75 + 0.15*50 + 0.15*50 = 25 + 18.75 + 15 + 7.5 + 7.5 = 73.75 -> 74
        val cfg = ScoreCfg()
        val total = ScoreMath.computeTotal(scores, flagCount = 0, cfg = cfg)
        assertEquals(74, total)
        assertEquals("正餐", ScoreMath.computeGrade(total, flagCount = 0, cfg = cfg))
    }

    @Test
    fun `custom weights and thresholds take effect`() {
        val scores = JSONObject().put("A", 100).put("B", 0).put("C", 0).put("D", 0).put("E", 0)
        val cfg = ScoreCfg(wA = 80, wB = 5, wC = 5, wD = 5, wE = 5, tHigh = 80, tMid = 60, tLow = 40)
        val total = ScoreMath.computeTotal(scores, flagCount = 0, cfg = cfg)
        assertEquals(80, total)
        assertEquals("高营养", ScoreMath.computeGrade(total, flagCount = 0, cfg = cfg))
    }

    @Test
    fun `flag penalty caps cleanly without double grade downgrade`() {
        val scores = JSONObject().put("A", 100).put("B", 100).put("C", 75).put("D", 75).put("E", 50)
        // raw = 25 + 25 + 15 + 11.25 + 7.5 = 83.75 -> 84; 4 flags capped at 3 * 2 = 6 -> 78
        val cfg = ScoreCfg(flagPenalty = 2, flagCap = 3, tHigh = 75, tMid = 60, tLow = 35)
        val total = ScoreMath.computeTotal(scores, flagCount = 4, cfg = cfg)
        assertEquals(78, total)
        // 78 >= 75 stays "高营养" (no double-penalty forced tier drop)
        assertEquals("高营养", ScoreMath.computeGrade(total, flagCount = 4, cfg = cfg))
        assertEquals("快餐", ScoreMath.computeGrade(40, flagCount = 2, cfg = cfg))
        assertEquals("垃圾食品", ScoreMath.computeGrade(34, flagCount = 0, cfg = cfg))
    }

    @Test
    fun `normalizeFlags deduplicates drops blanks and caps at 3`() {
        val card = JSONObject().put(
            "flags",
            JSONArray().put("无源权威").put("").put("无源权威").put("情绪代替论证").put("假两难").put("紧迫稀缺")
        )
        val flags = ScoreMath.normalizeFlags(card, maxFlags = 3)
        assertEquals(listOf("无源权威", "情绪代替论证", "假两难"), flags)
        assertEquals(3, card.getJSONArray("flags").length())
    }

    @Test
    fun `free skill with zero weights returns -1 and ungraded`() {
        val scores = JSONObject().put("A", 75).put("B", 75).put("C", 75).put("D", 75).put("E", 75)
        val freeCfg = ScoreCfg(wA = 0, wB = 0, wC = 0, wD = 0, wE = 0)
        val total = ScoreMath.computeTotal(scores, flagCount = 0, cfg = freeCfg)
        assertEquals(-1, total)
        assertEquals("不打分", ScoreMath.computeGrade(total, flagCount = 0, cfg = freeCfg))
    }

    @Test
    fun `normalizeScores handles lowercase and string numbers and rejects missing dims`() {
        val okCard = JSONObject().put(
            "scores",
            JSONObject().put("a", 50).put("B", "75").put("c", " 100 ").put("D", 25).put("E", 0)
        )
        val norm = ScoreMath.normalizeScores(okCard)
        assertNotNull(norm)
        assertEquals(50, norm!!.getInt("A"))
        assertEquals(75, norm.getInt("B"))
        assertEquals(100, norm.getInt("C"))

        val badCard = JSONObject().put("scores", JSONObject().put("A", 50).put("B", 50))
        assertNull(ScoreMath.normalizeScores(badCard))
    }

    @Test
    fun `singleScore reads fallback keys`() {
        assertEquals(66, ScoreMath.singleScore(JSONObject().put("总分", "66")))
        assertEquals(-1, ScoreMath.singleScore(JSONObject().put("score", 150)))
    }
}
