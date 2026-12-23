package com.jarvis.pocket.v2.domain.router

import com.jarvis.pocket.v2.domain.model.Skill
import com.jarvis.pocket.v2.domain.scoring.RubricPresets
import com.jarvis.pocket.v2.domain.verify.FactCheckHelper
import com.jarvis.pocket.v2.domain.verify.SearchEvidence
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ContentRouterTest {

    @Test
    fun parseDecisionExtractsCategoryAndClaims() {
        val raw = """{"category":"science_explainer","reason":"解释多巴胺机制","claims":["多巴胺只负责快乐吗","多巴胺奖励预测误差研究"]}"""
        val d = ContentRouter.parseDecision(raw)
        assertNotNull(d)
        assertEquals(ContentCategory.SCIENCE_EXPLAINER, d!!.category)
        assertTrue(d.usedLlm)
        assertEquals(2, d.verifyClaims.size)
        assertTrue(d.category.needsWebVerify)
    }

    @Test
    fun parseDecisionStripsClaimsWhenWebVerifyNotNeeded() {
        val raw = """{"category":"promo_pitch","reason":"带货种草","claims":["不应保留"]}"""
        val d = ContentRouter.parseDecision(raw)!!
        assertEquals(ContentCategory.PROMO_PITCH, d.category)
        assertTrue(d.verifyClaims.isEmpty())
        assertFalse(d.category.needsWebVerify)
    }

    @Test
    fun heuristicClassifiesAllMajorContentTypes() {
        val atomic = ContentRouter.heuristicClassify("笔记", "概念", "反脆弱指系统在波动与压力中反而变得更强。")
        assertEquals(ContentCategory.ATOMIC_NOTE, atomic.category)

        val promo = ContentRouter.heuristicClassify(
            "小红书", "真香测评",
            "这支精华我回购三次了，今天直播间领券下单超级划算，姐妹们闭眼入，私信我拿优惠链接。".repeat(4)
        )
        assertEquals(ContentCategory.PROMO_PITCH, promo.category)

        val science = ContentRouter.heuristicClassify(
            "知乎", "睡眠与记忆",
            "最新心理学临床研究显示，深度睡眠期间海马体通过神经机制巩固记忆，实验数据发表在权威期刊。".repeat(4)
        )
        assertEquals(ContentCategory.SCIENCE_EXPLAINER, science.category)

        val news = ContentRouter.heuristicClassify(
            "微博", "政策速递",
            "突发通报：今日官方发布会宣布最新监管新规与补贴政策，相关部门已回应公众关切。".repeat(4)
        )
        assertEquals(ContentCategory.NEWS_CURRENT, news.category)

        val story = ContentRouter.heuristicClassify(
            "知乎", "职场吐槽",
            "我朋友上个月刚分手，那天老板让我加班结果前任突然出现，真实经历真的让人哭了。".repeat(4)
        )
        assertEquals(ContentCategory.STORY_ANECDOTE, story.category)

        val essay = ContentRouter.heuristicClassify(
            "公众号", "制度与现代性",
            "本文从认识论与结构主义视角探讨现代制度演进的历史范式，通过博弈论与系统论框架检验核心命题的前提与反例，避免简单演绎导致的盲区。".repeat(5)
        )
        assertEquals(ContentCategory.RIGOROUS_ESSAY, essay.category)

        val daily = ContentRouter.heuristicClassify(
            "知乎", "写作习惯",
            "每天花二十分钟整理自己的笔记和问题，慢慢你会发现表达变得顺畅很多，关键在于坚持记录真实想法而不是堆砌辞藻。".repeat(4)
        )
        assertEquals(ContentCategory.DAILY_OPINION, daily.category)
    }

    @Test
    fun resolveSkillAndRubricAreOrthogonal() {
        val allSkills = listOf(
            Skill("daily_reader", "日常阅读透视", systemPrompt = "s"),
            Skill("science_factcheck", "科普核查专员", systemPrompt = "s")
        )
        val allRubrics = RubricPresets.all()
        val decision = RouteDecision(ContentCategory.SCIENCE_EXPLAINER, "科普")

        // 仅开启自动选技能
        assertEquals(
            "science_factcheck",
            ContentRouter.resolveSkill(decision, allSkills, allSkills.first(), autoSelectSkill = true)?.id
        )
        assertEquals(
            RubricPresets.ID_DAILY_BALANCED,
            ContentRouter.resolveRubric(decision, allRubrics, allRubrics.first(), autoSelectRubric = false)?.id
        )

        // 仅开启自动选评分
        assertEquals(
            "daily_reader",
            ContentRouter.resolveSkill(decision, allSkills, allSkills.first(), autoSelectSkill = false)?.id
        )
        assertEquals(
            RubricPresets.ID_SCIENCE_FACTCHECK,
            ContentRouter.resolveRubric(decision, allRubrics, allRubrics.first(), autoSelectRubric = true)?.id
        )
    }

    @Test
    fun factCheckHelperGuardrailsAgainstFabricatedUrls() {
        val noEvidence = FactCheckHelper.buildPromptBlock(listOf("某统计结论"), emptyList(), attemptedWebSearch = false)
        assertTrue(noEvidence.contains("严禁声称「已联网核查」"))
        assertTrue(noEvidence.contains("待核查清单"))

        val withEvidence = FactCheckHelper.buildPromptBlock(
            listOf("睡眠记忆"),
            listOf(SearchEvidence("Nature 论文", "https://example.org/paper", "实验样本表明深睡巩固记忆")),
            attemptedWebSearch = true
        )
        assertTrue(withEvidence.contains("https://example.org/paper"))
        assertTrue(withEvidence.contains("核查结论"))
    }

    @Test
    fun dynamicRouterIncludesAndPrefersCustomSkillsAndRubrics() {
        val customSkill = Skill("custom_finance", "财报深挖", desc = "专门拆解上市公司财报与现金流", systemPrompt = "s")
        val allSkills = listOf(Skill("daily_reader", "日常阅读", systemPrompt = "s"), customSkill)
        val customRubric = RubricPresets.all().first().copy(
            id = "custom_invest",
            name = "投资尽调标尺",
            description = "用于财报和估值分析"
        )
        val allRubrics = RubricPresets.all() + customRubric

        val prompt = ContentRouter.buildDynamicClassifierSystemPrompt(allSkills, allRubrics, includeRubrics = true)
        assertTrue(prompt.contains("custom_finance"))
        assertTrue(prompt.contains("财报深挖"))
        assertTrue(prompt.contains("custom_invest"))
        assertTrue(prompt.contains("投资尽调标尺"))

        val parsed = ContentRouter.parseDecision(
            """{"category":"rigorous_essay","skillId":"custom_finance","rubricId":"custom_invest","reason":"财报分析","claims":[]}"""
        )
        assertNotNull(parsed)
        assertEquals("custom_finance", ContentRouter.resolveSkill(parsed, allSkills, allSkills.first(), autoSelectSkill = true)?.id)
        assertEquals("custom_invest", ContentRouter.resolveRubric(parsed, allRubrics, allRubrics.first(), autoSelectRubric = true)?.id)
    }

    @Test
    fun resolveRubricAlignsWithSelectedBuiltInSkillUnlessCustomRubricChosen() {
        val allRubrics = RubricPresets.all()
        // 路由器错配了 news_source_verify，但技能已选中 promo_guard -> 应自动对齐 anti_hype
        val mismatch = RouteDecision(
            category = ContentCategory.NEWS_CURRENT,
            reason = "评测含新闻词",
            usedLlm = true,
            selectedSkillId = "promo_guard",
            selectedRubricId = RubricPresets.ID_NEWS_SOURCE_VERIFY
        )
        assertEquals(
            RubricPresets.ID_ANTI_HYPE,
            ContentRouter.resolveRubric(mismatch, allRubrics, allRubrics.first(), autoSelectRubric = true, selectedSkillId = "promo_guard")?.id
        )

        // 若路由器明确命中用户自定义评分方案（builtIn = false），仍优先尊重自定义方案
        val customRubric = RubricPresets.all().first().copy(id = "custom_shop", name = "我的购物标尺", builtIn = false)
        val withCustom = allRubrics + customRubric
        val customDecision = RouteDecision(
            category = ContentCategory.PROMO_PITCH,
            reason = "定制购物分析",
            usedLlm = true,
            selectedSkillId = "promo_guard",
            selectedRubricId = "custom_shop"
        )
        assertEquals(
            "custom_shop",
            ContentRouter.resolveRubric(customDecision, withCustom, allRubrics.first(), autoSelectRubric = true, selectedSkillId = "promo_guard")?.id
        )
    }
}
