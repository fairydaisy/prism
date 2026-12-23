package com.jarvis.pocket.v2.domain.clean

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ContentCleanerTest {

    @Test
    fun stripsSocialMetricsAndNavigationBoilerplate() {
        val raw = """
            首页
            关注
            推荐
            为什么多数人做不好复盘？
            作者：小明
            编辑于 2026-12-01 · IP 属地北京
            复盘的核心不是把日记写成流水账，
            而是把每一次失败拆成「假设-动作-偏差」三个部分。
            赞同 2.4k
            收藏 839
            评论 124
            写回答
            邀请回答
            查看全部 42 个回答
            1.2万
            点击放大
            打开App阅读全文
        """.trimIndent()

        val cleaned = ContentCleaner.clean(raw, "知乎")
        assertTrue(cleaned.cleanText.contains("为什么多数人做不好复盘？"))
        assertTrue(cleaned.cleanText.contains("复盘的核心不是把日记写成流水账，而是把每一次失败拆成「假设-动作-偏差」三个部分。"))
        assertFalse(cleaned.cleanText.contains("赞同"))
        assertFalse(cleaned.cleanText.contains("收藏 839"))
        assertFalse(cleaned.cleanText.contains("写回答"))
        assertFalse(cleaned.cleanText.contains("IP 属地"))
        assertFalse(cleaned.cleanText.contains("查看全部"))
        assertTrue(cleaned.removedNoiseCount >= 8)
    }

    @Test
    fun mergesBrokenOcrLinesWhilePreservingLists() {
        val raw = """
            在构建个人知识系统时，很多人一上来就折腾双链和标签，
            却忽略了一个最基本的事实：如果输入源本身信噪比极低，
            再精巧的笔记结构也只是垃圾堆。

            1. 先筛选信源，宁缺毋滥
            2. 用统一框架提炼可复用结论
        """.trimIndent()

        val cleaned = ContentCleaner.clean(raw)
        assertTrue(cleaned.cleanText.contains("再精巧的笔记结构也只是垃圾堆。"))
        assertTrue(cleaned.cleanText.contains("1. 先筛选信源，宁缺毋滥"))
        assertTrue(cleaned.cleanText.contains("2. 用统一框架提炼可复用结论"))
    }

    @Test
    fun boundsFilterSkipsTopAndBottomChrome() {
        assertFalse(ContentCleaner.isWithinReadingBounds(10, 90, 2400))
        assertFalse(ContentCleaner.isWithinReadingBounds(2250, 2380, 2400))
        assertTrue(ContentCleaner.isWithinReadingBounds(400, 1200, 2400))
    }

    @Test
    fun detectsLoginAndVerificationShell() {
        assertTrue(ContentCleaner.isLikelyBoilerplateShell("安全验证\n请完成安全验证后继续\n滑动拼图完成验证"))
        assertFalse(
            ContentCleaner.isLikelyBoilerplateShell(
                "这是一篇完整的长文分析，讨论人工智能在移动端知识整理中的应用与局限性，" +
                    "首先我们需要区分端侧离线 OCR 与云端多模态视觉模型在不同图文排版下的表现差异，" +
                    "然后才能结合实际带宽与密钥成本做出合理的技术选型。"
            )
        )
    }

    @Test
    fun headerBoundsAndTitlePickerPreferZhihuQuestionTitle() {
        assertTrue(ContentCleaner.isWithinHeaderTitleBounds(180, 260, 2400))
        assertFalse(ContentCleaner.isWithinHeaderTitleBounds(800, 900, 2400))

        val title = ContentCleaner.pickBestTitle(
            headerLines = listOf("知乎", "关注", "大家都在搜：手机降价", "为什么长期主义在当下变得更稀缺？"),
            bodyText = "某大V签名档\n正经分析开始，首先我们需要定义什么叫长期主义。",
            appHint = "知乎"
        )
        assertEquals("为什么长期主义在当下变得更稀缺？", title)
    }

    @Test
    fun overlapBoundsKeepCrossScreenParagraphsAndBlockOffscreenViewPager() {
        // 顶部已滑出屏幕但下半截仍在阅读区内的长段落必须保留
        assertTrue(ContentCleaner.isWithinReadingBounds(-200, 900, 2400))
        // 横向 ViewPager 屏外相邻回答必须剔除
        assertFalse(ContentCleaner.isWithinHorizontalViewport(1080, 2160, 1080))
        assertFalse(ContentCleaner.isWithinHorizontalViewport(-1080, 0, 1080))
        assertTrue(ContentCleaner.isWithinHorizontalViewport(48, 1032, 1080))
    }

    @Test
    fun detectsTruncatedAndMismatchedTitlesForAiBackfill() {
        val body = "心理学研究表明长期睡眠不足会显著影响前额叶的执行功能与情绪调节能力，同时增加记忆提取失败的概率，这些结论在多项随机对照实验中均得到重复，而且在连续七天限制睡眠后，被试对风险收益的评估会出现系统性偏差，恢复睡眠后才会逐渐回落到基线水平。"
        assertTrue(ContentCleaner.isLikelyWeakOrTruncatedTitle("为什么现代人总觉得…", body))
        assertTrue(ContentCleaner.isLikelyWeakOrTruncatedTitle("大家都在搜二手车", body))
        assertTrue(ContentCleaner.isLikelyWeakOrTruncatedTitle("完全无关的棒球赛事", body))
        assertFalse(ContentCleaner.isLikelyWeakOrTruncatedTitle("睡眠不足如何影响情绪与记忆", body))
    }

    @Test
    fun xhsTitleSkipsHeaderAuthorAndMergePreservesBodyAndOcr() {
        val body = "【笔记正文】\n30天搭建低摩擦阅读习惯的真实复盘\n每天只需留出15分钟，先砍掉推荐流再做结构化摘录，效果非常明显。"
        val title = ContentCleaner.pickBestTitle(
            headerLines = listOf("爱生活的喵酱", "关注"),
            bodyText = body,
            appHint = "小红书"
        )
        assertEquals("30天搭建低摩擦阅读习惯的真实复盘", title)

        val tree = "这是图片下方完整的小红书笔记正文，描述了具体的预算分配、踩坑总结以及三个可执行步骤。"
        val ocr = "第1步：列清固定支出\n第2步：保留弹性预算"
        val merged = ContentCleaner.mergeBodyAndOcr(tree, ocr, "小红书")
        assertTrue(merged.contains("【笔记正文】"))
        assertTrue(merged.contains("这是图片下方完整的小红书笔记正文"))
        assertTrue(merged.contains("【图片文字】"))
        assertTrue(merged.contains("第1步：列清固定支出"))
    }

    @Test
    fun stripsEcommerceAccessibilityButtonNoiseFromTitleAndBody() {
        val raw = """
            宝贝按钮已选中
            评价按钮未选中
            详情选项卡
            厚底老爹鞋增高6cm免系带男女同款

            真实上脚脚感偏软，鞋底增高明显，建议按日常尺码选大一码。
            加入购物车
            立即购买
        """.trimIndent()
        val cleaned = ContentCleaner.clean(raw, "淘宝")
        assertFalse(cleaned.cleanText.contains("宝贝按钮已选中"))
        assertFalse(cleaned.cleanText.contains("评价按钮未选中"))
        assertFalse(cleaned.cleanText.contains("详情选项卡"))
        assertTrue(cleaned.cleanText.contains("厚底老爹鞋增高6cm免系带男女同款"))

        val picked = ContentCleaner.pickBestTitle(
            headerLines = listOf("宝贝按钮已选中", "评价按钮未选中"),
            bodyText = cleaned.cleanText,
            appHint = "淘宝"
        )
        assertEquals("厚底老爹鞋增高6cm免系带男女同款", picked)
        assertTrue(ContentCleaner.isLikelyWeakOrTruncatedTitle("宝贝按钮已选中", cleaned.cleanText))
        assertTrue(ContentCleaner.isLikelyWeakOrTruncatedTitle("评价选项卡", cleaned.cleanText))
    }
}
