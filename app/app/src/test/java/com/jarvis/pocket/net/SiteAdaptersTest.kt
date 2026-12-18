package com.jarvis.pocket.net

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class SiteAdaptersTest {

    @Test
    fun `wechat adapter extracts nickname author and body`() {
        val html = """
            <html><head><title>深度复盘方法论 - 微信公众平台</title></head>
            <body>
            <script>var nickname = htmlDecode("晚点LatePost");</script>
            <div id="js_content" class="rich_media_content">
              <p>第一段正文：研究一个公司要看它的单位经济模型和现金流结构，而不是只看宣传故事与短期营收波动，必须拆解获客成本、留存率与毛利空间。</p>
              <p>第二段正文：当行业进入存量竞争阶段，组织效率、供应链控制力与复利能力决定长期结果，这才是真正可验证的护城河来源。</p>
            </div>
            </body></html>
        """.trimIndent()
        val res = SiteAdapterRegistry.parseHtml(
            html,
            "https://mp.weixin.qq.com/s/abc",
            "https://mp.weixin.qq.com/s/abc",
            "mp.weixin.qq.com"
        )
        assertTrue(res.ok)
        assertEquals("晚点LatePost", res.author)
        assertEquals("深度复盘方法论", res.title)
        assertTrue(res.text.contains("单位经济模型"))
    }

    @Test
    fun `zhihu adapter rejects login redirect to homepage and parses embedded answer`() {
        val redirected = SiteAdapterRegistry.parseHtml(
            "<html><body>首页推荐流</body></html>",
            "https://www.zhihu.com/question/12345/answer/67890",
            "https://www.zhihu.com/",
            "zhihu.com"
        )
        assertFalse(redirected.ok)
        assertTrue(redirected.reason.contains("知乎要登录"))

        val html = """
            <html><head><title>如何判断一条观点的证据强度 - 知乎</title></head>
            <body>
            <script id="js-initialData" type="text/json">
            {"initialState":{"entities":{"answers":{"1":{"author":{"name":"理性派作者"},"content":"<p>判断观点可靠性首先要看证据链是否完整，样本量是否充足，是否存在反向对照实验来排除混杂因素，还要核对原始数据来源与统计口径是否一致。只凭个案故事和情绪渲染很难得出长期可靠的结论。</p>"}}}}}
            </script>
            </body></html>
        """.trimIndent()
        val okRes = SiteAdapterRegistry.parseHtml(
            html,
            "https://www.zhihu.com/question/12345/answer/67890",
            "https://www.zhihu.com/question/12345/answer/67890",
            "zhihu.com"
        )
        assertTrue(okRes.ok)
        assertEquals("理性派作者", okRes.author)
        assertEquals("如何判断一条观点的证据强度", okRes.title)
        assertTrue(okRes.text.contains("反向对照实验"))
    }

    @Test
    fun `xiaohongshu adapter extracts initial state note author and tags`() {
        val html = """
            <html><head><title>小红书笔记 - 小红书</title></head>
            <body>
            <script>
            window.__INITIAL_STATE__ = {"note":{"noteDetailMap":{"abc":{"note":{"title":"高效阅读清单","desc":"每天花三十分钟读一手资料和论文综述，比刷十条二手短视频总结更有长期复利，关键是自己做批注。","user":{"nickname":"认知工具人"},"tagList":[{"name":"深度阅读"},{"name":"方法论"}]}}}}}
            </script>
            </body></html>
        """.trimIndent()
        val res = SiteAdapterRegistry.parseHtml(
            html,
            "https://www.xiaohongshu.com/explore/abc",
            "https://www.xiaohongshu.com/explore/abc",
            "xiaohongshu.com"
        )
        assertTrue(res.ok)
        assertEquals("认知工具人", res.author)
        assertTrue(res.text.contains("【作者】认知工具人"))
        assertTrue(res.text.contains("#深度阅读"))
    }

    @Test
    fun `generic html adapter extracts paragraphs and meta author`() {
        val html = """
            <html><head>
              <title>Engineering Notes</title>
              <meta name="author" content="Alice Chen" />
            </head><body>
              <p>Architecture evolves by isolating I/O boundaries from pure domain logic so tests remain fast.</p>
              <p>Separating parsing adapters makes community contributions safer and much easier to verify.</p>
            </body></html>
        """.trimIndent()
        val res = SiteAdapterRegistry.parseHtml(
            html,
            "https://example.com/post/1",
            "https://example.com/post/1",
            "example.com"
        )
        assertTrue(res.ok)
        assertEquals("Alice Chen", res.author)
        assertTrue(res.text.contains("isolating I/O boundaries"))
    }
}
