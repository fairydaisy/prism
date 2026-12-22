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
    fun zhihuInitialDataExtractsExactAnswerAndQuestionTitleOverTruncatedRichText() {
        val fullContent = "这是完整的未折叠知乎回答正文内容，包含详实的论证链条、关键实验数据以及对不同边界条件的深入剖析，字数明显超过预览片段，用来验证适配器会优先读取 js-initialData 里匹配 answerId 的完整内容而不是页面上折叠的摘要。"
        val html = """
            <html>
              <head><title>预览标题 - 知乎</title></head>
              <body>
                <div class="RichText">这是页面上被折叠的一段很短但超过八十个字的预览文本内容用来测试是否错误优先截取了折叠 DOM 片段而非精确匹配内嵌脚本里完整回答对象的真实全文内容</div>
                <script id="js-initialData" type="text/json">
                {
                  "initialState": {
                    "entities": {
                      "answers": {
                        "111": {
                          "id": "111",
                          "content": "<p>错误的其他回答内容，应该被忽略而不是因为更长被误选。${"长文本填充".repeat(40)}</p>",
                          "question": {"title": "错误问题？"},
                          "author": {"name": "无关答主"}
                        },
                        "456": {
                          "id": "456",
                          "content": "<p>$fullContent</p>",
                          "question": {"title": "为什么系统思维比勤奋更重要？"},
                          "author": {"name": "目标答主"}
                        }
                      }
                    }
                  }
                }
                </script>
              </body>
            </html>
        """.trimIndent()
        val parsed = SiteAdapterRegistry.parseHtml(
            html,
            "https://www.zhihu.com/question/123/answer/456",
            "https://www.zhihu.com/question/123/answer/456",
            "zhihu.com"
        )
        assertTrue(parsed.ok)
        org.junit.Assert.assertEquals("为什么系统思维比勤奋更重要？", parsed.title)
        org.junit.Assert.assertEquals("目标答主", parsed.author)
        assertTrue(parsed.text.contains("完整的未折叠知乎回答正文内容"))
        assertFalse(parsed.text.contains("错误的其他回答内容"))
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
