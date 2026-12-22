package com.jarvis.pocket.v2.domain.dedupe

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class DedupeEngineTest {

    private val now = 1_700_000_000_000L

    @Test
    fun differentZhihuArticlesNeverFalsePositiveEvenWithSimilarShellText() {
        val articleAText = "这是一段知乎默认占位文本，用于模拟未完整抓到正文但字数勉强达标的情况。"
        val candidateA = DedupeCandidate(
            itemId = 101L,
            canonicalUrl = DedupeEngine.canonicalUrl("https://www.zhihu.com/question/11111/answer/22222?utm_source=wechat_session"),
            contentHash = DedupeEngine.fingerprint(articleAText),
            title = "知乎文章A",
            summary = "关于A的一句话总结",
            createdAt = now - 10 * 60_000L
        )

        val hit = DedupeEngine.match(
            rawUrl = "https://www.zhihu.com/question/99999/answer/88888?utm_source=copy_link",
            cleanText = articleAText, // 即便正文碰巧相同或接近
            candidates = listOf(candidateA),
            nowMs = now
        )
        assertNull("不同知乎 URL 绝不能误判重复", hit)
    }

    @Test
    fun sameZhihuArticleWithDifferentTrackingParamsMatchesByUrl() {
        val urlA = "https://www.zhihu.com/question/11111/answer/22222?utm_source=wechat_session&utm_id=999"
        val urlB = "https://m.zhihu.com/question/11111/answer/22222?share_code=abc"
        assertEquals(DedupeEngine.canonicalUrl(urlA), DedupeEngine.canonicalUrl(urlB))

        val candidate = DedupeCandidate(
            itemId = 102L,
            canonicalUrl = DedupeEngine.canonicalUrl(urlA),
            contentHash = "s2:old",
            title = "知乎文章A",
            summary = "之前分析过",
            createdAt = now - 10 * 60_000L
        )
        val hit = DedupeEngine.match(urlB, "短正文", listOf(candidate), now)
        assertNotNull(hit)
        assertTrue(hit!!.matchedByUrl)
        assertEquals(102L, hit.itemId)
    }

    @Test
    fun shortTextWithoutUrlDoesNotTriggerHashCollision() {
        val shortText = "只有五十来个字的一段短内容，不足一百二十个有效汉字所以不参与全文指纹去重判定。"
        val candidate = DedupeCandidate(
            itemId = 201L,
            canonicalUrl = "",
            contentHash = DedupeEngine.fingerprint(shortText),
            title = "短文本",
            summary = "短总结",
            createdAt = now - 60_000L
        )
        val hit = DedupeEngine.match("", shortText, listOf(candidate), now)
        assertNull(hit)
    }

    @Test
    fun longTextWithoutUrlMatchesByContentFingerprintWithinWindow() {
        val longText = "这是一篇没有附带链接但包含完整论述逻辑的长文剪藏内容。".repeat(8)
        val candidate = DedupeCandidate(
            itemId = 301L,
            canonicalUrl = "",
            contentHash = DedupeEngine.fingerprint(longText),
            title = "纯文本长文",
            summary = "总结",
            createdAt = now - 3600_000L
        )
        val hit = DedupeEngine.match("", longText, listOf(candidate), now)
        assertNotNull(hit)
        assertEquals(301L, hit!!.itemId)
    }

    @Test
    fun urlLessNearDuplicateMatchesByOcrTextAndRejectsTitleOnlyCollision() {
        val textA = "尊界V800发布后引发广泛讨论，从底盘架构、主动悬架到座舱交互体验都做了大幅升级，同时售价与交付周期成为车主关注焦点，本文拆解核心参数与真实竞争格局。"
        val textB = "尊界V800发布后引发广泛讨论，从底盘架构、主动悬架到座舱交互体验都做了大幅升级，同时售价与交付周期成为车主关注焦点，本文拆解核心参数与竞争格局！"
        val cand = DedupeCandidate(
            itemId = 401L,
            canonicalUrl = "",
            contentHash = DedupeEngine.fingerprint(textA),
            title = "尊界V800实测深度解析：参数与竞争格局",
            summary = "已解析",
            createdAt = now - 5 * 60_000L,
            textSample = textA
        )
        val hitByText = DedupeEngine.match("", textB, listOf(cand), now, title = "图片内容")
        assertNotNull(hitByText)
        assertEquals(401L, hitByText!!.itemId)

        val noHitByTitleOnly = DedupeEngine.match("", "不同短ocr文本", listOf(cand), now, title = "尊界V800实测深度解析：参数与竞争格局")
        assertNull("不能仅凭标题相同判重", noHitByTitleOnly)
    }

    @Test
    fun sameZhihuQuestionDifferentAnswersNeverCollideWithoutUrl() {
        val questionTitle = "如何评价当下大模型在个人知识管理领域的真实落地效果？"
        val answerA = "$questionTitle 从工程师视角看，目前最大瓶颈不在总结能力，而在于长期上下文检索的召回准确率与噪音控制，本地 SQLite FTS 加语义重排仍然是最稳妥的底座方案，单纯堆提示词收益很快见顶。"
        val answerB = "$questionTitle 我作为高校人文研究者用了半年后的体感完全不同，真正省下时间的是跨语种论文初筛与引文对照，至于核心观点的提炼与论证链条构建，依然必须靠人自己反复读写卡片才能内化。"
        val candA = DedupeCandidate(
            itemId = 501L,
            canonicalUrl = "",
            contentHash = DedupeEngine.fingerprint(answerA),
            title = questionTitle,
            summary = "工程师视角分析",
            createdAt = now - 5 * 60_000L,
            textSample = answerA
        )
        val hit = DedupeEngine.match("", answerB, listOf(candA), now, title = questionTitle)
        assertNull("知乎同问题下的不同回答绝不能误判重", hit)
    }

    @Test
    fun sameTitleWithPartialOverlappingBodyStillDeduplicates() {
        val title = "为什么大多数人的深度阅读笔记最终都会吃灰？"
        val shared = "核心问题在于收藏行为本身会制造虚假的掌握感，当我们把整篇文章一字不漏地存进知识库却从不做二次压缩和情境调用时，大脑会把它归档为已完成任务，从而彻底丧失复读动力。"
        val first = "$shared 第一条补充建议是强制用自己的话写出三句反例，第二条建议是每周固定二十分钟做主题串讲。"
        val second = "前面几句导语略有不同。$shared 末尾增加了一段读者评论区的互动思考作为收尾。"
        val cand = DedupeCandidate(
            itemId = 502L,
            canonicalUrl = "",
            contentHash = DedupeEngine.fingerprint(first),
            title = title,
            summary = "笔记吃灰原因",
            createdAt = now - 5 * 60_000L,
            textSample = first
        )
        val hit = DedupeEngine.match("", second, listOf(cand), now, title = title)
        assertNotNull("同标题且正文重合达 38% 以上应判重", hit)
        assertEquals(502L, hit!!.itemId)
    }

    @Test
    fun highBodyOverlapWithDifferentTitleStillDeduplicates() {
        val textA = "底层系统稳定性依赖于清晰的模块边界和可观测性指标，当链路出现异常时优先定位根因而不是用重试掩盖错误，这能显著降低长尾故障率。"
        val textB = "底层系统稳定性依赖于清晰的模块边界和可观测性指标，当链路出现异常时优先定位根因而不是用重试掩盖错误，这能显著降低长尾故障率！"
        val cand = DedupeCandidate(
            itemId = 503L,
            canonicalUrl = "",
            contentHash = DedupeEngine.fingerprint(textA),
            title = "标题甲：架构稳定性心得",
            summary = "架构心得",
            createdAt = now - 5 * 60_000L,
            textSample = textA
        )
        val hit = DedupeEngine.match("", textB, listOf(cand), now, title = "完全不同的标题乙")
        assertNotNull("不同标题但正文重合 >=70% 应判重", hit)
        assertEquals(503L, hit!!.itemId)
    }
}
