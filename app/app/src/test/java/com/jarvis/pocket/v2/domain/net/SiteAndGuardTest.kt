package com.jarvis.pocket.v2.domain.net

import com.jarvis.pocket.v2.domain.capture.PrivacyRules
import com.jarvis.pocket.v2.domain.model.ReadWhitelistDefaults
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
    fun zhihuAnswerShortUrlRedirectToCanonicalQuestionUrlSucceeds() {
        val fullContent = "这是从知乎 App 分享出来的短链接 /answer/456，经服务端正常重定向至 /question/123/answer/456 后得到的完整回答正文，包含足够字数和完整论述过程，绝不能被误判为未登录重定向。"
        val html = """
            <html>
              <head><title>问题标题 - 知乎</title></head>
              <body>
                <script id="js-initialData" type="text/json">
                {
                  "initialState": {
                    "entities": {
                      "answers": {
                        "456": {
                          "id": "456",
                          "content": "<p>$fullContent</p>",
                          "question": {"title": "为什么短链接重定向不应被误杀？"},
                          "author": {"name": "答主甲"}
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
            "https://www.zhihu.com/answer/456",
            "https://www.zhihu.com/question/123/answer/456",
            "zhihu.com"
        )
        assertTrue(parsed.ok)
        org.junit.Assert.assertEquals("为什么短链接重定向不应被误杀？", parsed.title)
        assertTrue(parsed.text.contains("完整的回答正文") || parsed.text.contains("完整回答正文"))
    }

    @Test
    fun zhihuSigninRedirectIsRejected() {
        val parsed = SiteAdapterRegistry.parseHtml(
            "<html><title>知乎 - 有问题，就会有答案</title><body>请登录</body></html>",
            "https://www.zhihu.com/question/123/answer/456",
            "https://www.zhihu.com/signin?next=%2Fquestion%2F123%2Fanswer%2F456",
            "zhihu.com"
        )
        assertFalse(parsed.ok)
        assertTrue(parsed.reason.contains("未登录") || parsed.reason.contains("过期"))
    }

    @Test
    fun whitelistIncludesBrowsersAndEcommerceWithSafeDefaults() {
        val defaults = ReadWhitelistDefaults.defaultEnabledMap()
        val browsers = listOf("com.android.chrome", "com.microsoft.emmx", "com.vivo.browser", "com.quark.browser", "mark.via")
        for (pkg in browsers) {
            assertTrue("$pkg should be recognized as browser", ReadWhitelistDefaults.isKnown(pkg))
            assertTrue("$pkg should be browser", ReadWhitelistDefaults.isBrowserApp(pkg))
            org.junit.Assert.assertEquals("com.android.chrome", ReadWhitelistDefaults.normalizePkg(pkg))
        }
        assertFalse(defaults["com.android.chrome"] == true)

        val shops = listOf(
            "com.taobao.taobao",
            "com.jingdong.app.mall",
            "com.xunmeng.pinduoduo",
            "com.shizhuang.duapp",
            "com.iherb",
            "com.amazon.mShop.android.shopping"
        )
        for (pkg in shops) {
            assertTrue("$pkg should be ecommerce", ReadWhitelistDefaults.isEcommerceApp(pkg))
            assertTrue("$pkg should be single-shot image", ReadWhitelistDefaults.isSingleShotImageApp(pkg))
            assertFalse("$pkg auto-read should default OFF", defaults[pkg] == true)
        }
        org.junit.Assert.assertEquals("com.amazon.mShop.android.shopping", ReadWhitelistDefaults.normalizePkg("cn.amazon.mShop.android"))
    }

    @Test
    fun privacyRulesBlockEcommerceCheckoutAndAddress() {
        assertTrue(PrivacyRules.isEcommerceBlockedClass("com.taobao.android.purchase.PayCashierActivity"))
        assertTrue(PrivacyRules.isEcommerceBlockedClass("com.jingdong.app.mall.OrderDetailActivity"))
        assertFalse(PrivacyRules.isEcommerceBlockedClass("com.taobao.tao.detail.activity.DetailActivity"))
        assertTrue(PrivacyRules.hasEcommerceSensitiveMarker(listOf("实付款", "提交订单")))
        assertTrue(PrivacyRules.hasEcommerceSensitiveMarker(listOf("Proceed to checkout")))
        assertFalse(PrivacyRules.hasEcommerceSensitiveMarker(listOf("商品参数", "成分表", "规格")))
    }

    @Test
    fun sourcesExtractFirstUrlStopsBeforeChineseShareSuffix() {
        val shareText = "如何看待xxx？ - 知乎 https://www.zhihu.com/question/123/answer/456?utm_psn=999（分享自知乎网）"
        val extracted = Sources.extractFirstUrl(shareText)
        org.junit.Assert.assertEquals("https://www.zhihu.com/question/123/answer/456?utm_psn=999", extracted)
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
