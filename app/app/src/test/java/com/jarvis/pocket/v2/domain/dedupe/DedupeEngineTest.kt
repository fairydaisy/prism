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
}
