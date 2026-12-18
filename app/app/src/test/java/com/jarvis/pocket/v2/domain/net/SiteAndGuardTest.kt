package com.jarvis.pocket.v2.domain.net

import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class SiteAndGuardTest {

    @Test
    fun zhihuSecurityWallHtmlIsRejected() {
        val html = "<html><title>安全验证 - 知乎</title><body>请完成安全验证后继续浏览</body></html>"
        val parsed = SiteAdapterRegistry.parseHtml(
            html,
            "https://www.zhihu.com/question/123/answer/456",
            "https://www.zhihu.com/account/unhuman?type=123",
            "zhihu.com"
        )
        assertFalse(parsed.ok)
    }

    @Test
    fun urlGuardAllowsHttpsAndLanOllamaButBlocksPublicHttp() {
        assertNull(UrlGuard.validateCredentialUrl("https://api.deepseek.com/v1"))
        assertNull(UrlGuard.validateCredentialUrl("http://192.168.1.8:11434/v1"))
        assertNotNull(UrlGuard.validateCredentialUrl("http://api.deepseek.com/v1"))
    }

    @Test
    fun classifierDetectsAuthAndRateLimit() {
        assertEquals(LlmErrorKind.AUTH, LlmErrorClassifier.classifyHttp(401, "").kind)
        assertEquals(LlmErrorKind.RATE_LIMIT, LlmErrorClassifier.classifyHttp(429, "", "3").kind)
        assertTrue(LlmErrorClassifier.isRetryable(LlmErrorClassifier.classifyHttp(503, "")))
    }

    private fun assertEquals(expected: LlmErrorKind, actual: LlmErrorKind) {
        org.junit.Assert.assertEquals(expected, actual)
    }
}
