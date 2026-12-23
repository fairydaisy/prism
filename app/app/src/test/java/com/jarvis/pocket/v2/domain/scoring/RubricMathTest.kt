package com.jarvis.pocket.v2.domain.scoring

import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

class RubricMathTest {

    @Test
    fun calibrateScoreIsMonotonicAndLiftsNormalContentFairly() {
        assertEquals(0, RubricMath.calibrateScore(0))
        assertEquals(35, RubricMath.calibrateScore(25))
        assertEquals(59, RubricMath.calibrateScore(50))
        assertEquals(72, RubricMath.calibrateScore(65))
        assertEquals(77, RubricMath.calibrateScore(70))
        assertEquals(81, RubricMath.calibrateScore(75))
        assertEquals(89, RubricMath.calibrateScore(85))
        assertEquals(96, RubricMath.calibrateScore(95))
        assertEquals(100, RubricMath.calibrateScore(100))

        var prev = -1
        for (raw in 0..100) {
            val cur = RubricMath.calibrateScore(raw)
            assertTrue("monotonic failed at $raw: $prev -> $cur", cur >= prev)
            prev = cur
        }
    }

    @Test
    fun allBuiltInRubricsDisableRedFlagDoublePenalty() {
        val all = RubricPresets.all()
        assertEquals(7, all.size)
        for (r in all) {
            assertEquals("rubric ${r.id} should have flagPenalty == 0", 0, r.flagPenalty)
        }
    }

    @Test
    fun defaultBalancedRubricCalibratesDimensionsAndTotalConsistently() {
        val rubric = RubricPresets.all().first { it.id == RubricPresets.ID_DAILY_BALANCED }
        // 典型正常自媒体经验贴：68/72/65/60 => 校准后 75/78/72/68 => 加权约 74 推荐档
        val card = JSONObject()
            .put("scores", JSONObject().put("I", 68).put("L", 72).put("U", 65).put("E", 60))
            .put("flags", JSONArray().put("绝对化断言").put("无源权威"))

        val eval = RubricMath.evaluate(card, rubric)
        assertEquals(74, eval.total)
        assertEquals(RubricMath.calibrateScore(68), eval.dimensionScores["I"])
        assertEquals(RubricMath.calibrateScore(60), eval.dimensionScores["E"])
        assertEquals("推荐", eval.grade)
        assertEquals(TierTone.GOOD, eval.tierTone)
        assertEquals(2, eval.flags.size)
    }

    @Test
    fun customRubricSupportsArbitraryDimensionsAndPenalty() {
        val custom = ScoringRubric(
            id = "custom_code",
            name = "技术文章审查",
            description = "自定义 3 维度",
            dimensions = listOf(
                RubricDimension("D1", "可复现代码", "有完整可跑示例", 50),
                RubricDimension("D2", "原理深度", "讲清底层机制", 30),
                RubricDimension("D3", "避坑价值", "标注常见陷阱", 20)
            ),
            redFlagsEnabled = true,
            flagPenalty = 4,
            flagCap = 2,
            tiers = listOf(
                ScoreTier(85, "必读", TierTone.EXCELLENT),
                ScoreTier(60, "可读", TierTone.GOOD),
                ScoreTier(0, "略过", TierTone.LOW)
            )
        )
        val card = JSONObject()
            .put("scores", JSONObject().put("d1", 90).put("d2", 80).put("d3", 85))
            .put("flags", JSONArray().put("过时API").put("缺少版本说明").put("第三条超上限"))

        val eval = RubricMath.evaluate(card, custom)
        // 校准后: 90->92, 80->85, 85->89; weighted = 92*0.5 + 85*0.3 + 89*0.2 = 89.3 -> 89; penalty = 4 * min(3, 2) = 8 => 81
        assertEquals(81, eval.total)
        assertEquals("可读", eval.grade)
        assertEquals(TierTone.GOOD, eval.tierTone)
    }

    @Test
    fun redFlagsCanBeCompletelyDisabledInRubric() {
        val rubric = RubricPresets.all().first().copy(redFlagsEnabled = false)
        val card = JSONObject()
            .put("scores", JSONObject().put("I", 82).put("L", 80).put("U", 84).put("E", 78))
            .put("flags", JSONArray().put("情绪代替论证"))

        val eval = RubricMath.evaluate(card, rubric)
        assertTrue(eval.flags.isEmpty())
        assertEquals("精选", eval.grade)
    }

    @Test
    fun rubricJsonRoundTripPreservesCustomStructure() {
        val orig = RubricPresets.all()[2]
        val parsed = RubricJson.fromJson(RubricJson.toJson(orig))
        assertNotNull(parsed)
        assertEquals(orig.id, parsed!!.id)
        assertEquals(orig.dimensions.size, parsed.dimensions.size)
        assertEquals(orig.flagPenalty, parsed.flagPenalty)
        assertEquals(orig.tiers.first().label, parsed.tiers.first().label)
    }
}
