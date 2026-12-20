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
            headerLines = listOf("知乎", "关注", "为什么长期主义在当下变得更稀缺？"),
            bodyText = "某大V签名档\n正经分析开始，首先我们需要定义什么叫长期主义。",
            appHint = "知乎"
        )
        assertEquals("为什么长期主义在当下变得更稀缺？", title)
    }
}
