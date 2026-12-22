package com.jarvis.pocket.v2.domain.net

import com.jarvis.pocket.v2.domain.clean.ContentCleaner
import org.json.JSONObject
import java.net.URL

data class ParsedPage(
    val title: String,
    val text: String,
    val site: String,
    val ok: Boolean,
    val reason: String,
    val finalUrl: String,
    val author: String = ""
)

object HtmlUtils {

    fun siteOf(url: String): String = try {
        URL(url).host.removePrefix("www.")
    } catch (_: Exception) {
        ""
    }

    fun balancedTag(html: String, anchor: Int): String? {
        val start = html.lastIndexOf('<', anchor)
        if (start < 0) return null
        val head = html.substring(start, minOf(html.length, start + 40))
        val nameMatch = Regex("^<([a-zA-Z][\\w-]*)").find(head) ?: return null
        val name = nameMatch.groupValues[1]
        val open = Regex("<" + Regex.escape(name) + "\\b", RegexOption.IGNORE_CASE)
        val close = Regex("</" + Regex.escape(name) + "\\s*>", RegexOption.IGNORE_CASE)
        var i = start
        var depth = 0
        while (i < html.length) {
            val o = open.find(html, i)
            val c = close.find(html, i)
            if (c == null) return null
            if (o != null && o.range.first < c.range.first) {
                depth++
                i = o.range.last + 1
            } else {
                depth--
                i = c.range.last + 1
                if (depth == 0) return html.substring(start, c.range.last + 1)
            }
        }
        return null
    }

    fun balancedBrace(s: String, start: Int): String? {
        if (start < 0 || start >= s.length || s[start] != '{') return null
        var depth = 0
        var inStr = false
        var esc = false
        var i = start
        while (i < s.length) {
            val c = s[i]
            if (inStr) {
                when {
                    esc -> esc = false
                    c == '\\' -> esc = true
                    c == '"' -> inStr = false
                }
            } else {
                when (c) {
                    '"' -> inStr = true
                    '{' -> depth++
                    '}' -> {
                        depth--
                        if (depth == 0) return s.substring(start, i + 1)
                    }
                }
            }
            i++
        }
        return null
    }

    fun genericParagraphs(html: String): String {
        val sb = StringBuilder()
        Regex("<p[^>]*>([\\s\\S]*?)</p>", RegexOption.IGNORE_CASE).findAll(html).forEach {
            val t = strip(it.groupValues[1])
            if (t.length > 12) sb.append(t).append("\n")
        }
        return sb.toString()
    }

    fun strip(html: String): String = html
        .replace(Regex("<script[\\s\\S]*?</script>", RegexOption.IGNORE_CASE), " ")
        .replace(Regex("<style[\\s\\S]*?</style>", RegexOption.IGNORE_CASE), " ")
        .replace(Regex("<br\\s*/?>", RegexOption.IGNORE_CASE), "\n")
        .replace(Regex("</p>", RegexOption.IGNORE_CASE), "\n")
        .replace(Regex("<[^>]+>"), " ")
        .let { decode(it) }

    fun tidy(s: String): String = s
        .replace('\u00A0', ' ')
        .replace(Regex("[ \\t\\x0B\\f\\r]+"), " ")
        .replace(Regex(" ?\\n ?"), "\n")
        .replace(Regex("\\n{3,}"), "\n\n")
        .trim()

    fun decode(s: String): String {
        var t = s
            .replace("&nbsp;", " ").replace("&amp;", "&").replace("&lt;", "<")
            .replace("&gt;", ">").replace("&quot;", "\"").replace("&#39;", "'")
            .replace("&mdash;", "—").replace("&ldquo;", "“").replace("&rdquo;", "”")
        t = Regex("&#x([0-9a-fA-F]+);").replace(t) { m ->
            try { String(Character.toChars(m.groupValues[1].toInt(16))) } catch (_: Exception) { "" }
        }
        t = Regex("&#(\\d+);").replace(t) { m ->
            try { String(Character.toChars(m.groupValues[1].toInt())) } catch (_: Exception) { "" }
        }
        return t
    }

    fun metaContent(html: String, prop: String): String {
        val re = Regex(
            "<meta[^>]+(?:property|name)=[\"']" + Regex.escape(prop) + "[\"'][^>]*>",
            RegexOption.IGNORE_CASE
        )
        val tag = re.find(html)?.value ?: return ""
        return Regex("content=[\"']([\\s\\S]*?)[\"']", RegexOption.IGNORE_CASE)
            .find(tag)?.groupValues?.get(1)?.let { decode(it) } ?: ""
    }

    fun titleTag(html: String): String =
        Regex("<title[^>]*>([\\s\\S]*?)</title>", RegexOption.IGNORE_CASE)
            .find(html)?.groupValues?.get(1)?.let { decode(it) }?.trim() ?: ""

    fun cleanTitle(t: String): String = t
        .replace(Regex("\\s*[-_|]\\s*知乎.*$"), "")
        .replace(Regex("\\s*[-_|]\\s*微信公众平台.*$"), "")
        .replace(Regex("\\s*[-_|]\\s*小红书.*$"), "")
        .replace(Regex("\\s*[-_|]\\s*哔哩哔哩.*$"), "")
        .replace(Regex("\\s*[-_|]\\s*YouTube\\s*$", RegexOption.IGNORE_CASE), "")
        .replace(Regex("\\s*[-_|]\\s*抖音.*$"), "")
        .replace(Regex("\\s*(评论|点赞|赞|收藏|浏览|转发|分享)\\s*[:：]?\\s*[\\d.]+\\s*[万wWkK]?\\s*$"), "")
        .replace(Regex("\\s*[\\d.]+\\s*[万wWkK]?\\s*(评论|点赞|收藏|浏览)\\s*$"), "")
        .replace(Regex("^\\s*(评论|点赞|收藏|浏览)\\s*[:：]?\\s*[\\d.]+.*$"), "")
        .replace(Regex("[\\s\\-|·]+$"), "")
        .trim()
        .take(80)
}

interface SiteAdapter {
    val name: String
    fun matches(site: String): Boolean
    fun parse(
        html: String,
        url: String,
        finalUrl: String,
        site: String,
        title: String,
        ogDesc: String,
        maxChars: Int
    ): ParsedPage?
}

object XiaohongshuAdapter : SiteAdapter {
    override val name = "xiaohongshu"

    override fun matches(site: String): Boolean =
        site.contains("xiaohongshu") || site.contains("xhslink")

    override fun parse(
        html: String,
        url: String,
        finalUrl: String,
        site: String,
        title: String,
        ogDesc: String,
        maxChars: Int
    ): ParsedPage {
        val note = extractNote(html)
        if (note != null && note.first.length >= 40) {
            return ParsedPage(title, note.first.take(maxChars), site, true, "", finalUrl, note.second)
        }
        val d = ogDesc.trim()
        if (d.length >= 60) {
            return ParsedPage(title, d.take(maxChars), site, true, "", finalUrl, note?.second ?: "")
        }
        val reason = if (d.isBlank()) {
            "小红书需要登录态 Cookie，或该笔记为纯图/视频。建议直接截图分享。"
        } else {
            "小红书仅返回摘要，建议复制正文或截图分享。"
        }
        return ParsedPage(title, "", site, false, reason, finalUrl)
    }

    private fun extractNote(html: String): Pair<String, String>? {
        val key = "window.__INITIAL_STATE__"
        var at = html.indexOf(key)
        if (at < 0) return null
        at = html.indexOf('{', at)
        if (at < 0) return null
        val raw = HtmlUtils.balancedBrace(html, at) ?: return null
        val json = raw.replace("undefined", "null")
        return try {
            val root = JSONObject(json)
            val map = root.optJSONObject("note")?.optJSONObject("noteDetailMap")
                ?: root.optJSONObject("noteDetailMap")
                ?: return null
            var note: JSONObject? = null
            val keys = map.keys()
            while (keys.hasNext()) {
                val box = map.optJSONObject(keys.next()) ?: continue
                note = box.optJSONObject("note")
                if (note != null) break
            }
            val n = note ?: return null
            val nick = n.optJSONObject("user")?.optString("nickname").orEmpty().trim()
            val desc = n.optString("desc").ifBlank { n.optString("content") }.trim()
            if (desc.isBlank()) return null
            val cleaned = ContentCleaner.clean(desc, "小红书").cleanText
            cleaned to nick.take(40)
        } catch (_: Exception) {
            null
        }
    }
}

object ZhihuAdapter : SiteAdapter {
    override val name = "zhihu"

    override fun matches(site: String): Boolean = site.contains("zhihu.com")

    override fun parse(
        html: String,
        url: String,
        finalUrl: String,
        site: String,
        title: String,
        ogDesc: String,
        maxChars: Int
    ): ParsedPage {
        // 拦截知乎未登录重定向、登录墙与安全验证页（防止壳子内容进入正文和去重库）
        if (finalUrl.contains("/account/unhuman", ignoreCase = true) || (html.contains("安全验证") && html.length < 15_000)) {
            return ParsedPage("", "", site, false, "知乎触发安全验证，请使用悬浮球直接读屏或截图分析", finalUrl)
        }
        if (finalUrl.contains("/signin", ignoreCase = true) || finalUrl.contains("/login", ignoreCase = true)) {
            return ParsedPage("", "", site, false, "知乎未登录或登录态已过期，请在设置中重新登录知乎，或使用悬浮球直接读屏", finalUrl)
        }

        val askedAnswer = Regex("/answer/(\\d+)").find(url)?.groupValues?.get(1).orEmpty()
        val gotAnswer = Regex("/answer/(\\d+)").find(finalUrl)?.groupValues?.get(1).orEmpty()
        val askedArticle = Regex("/p/(\\d+)").find(url)?.groupValues?.get(1).orEmpty()
        val gotArticle = Regex("/p/(\\d+)").find(finalUrl)?.groupValues?.get(1).orEmpty()
        val askedZvideo = Regex("/zvideo/(\\d+)").find(url)?.groupValues?.get(1).orEmpty()
        val gotZvideo = Regex("/zvideo/(\\d+)").find(finalUrl)?.groupValues?.get(1).orEmpty()
        val askedQuestion = Regex("/question/(\\d+)").find(url)?.groupValues?.get(1).orEmpty()
        val gotQuestion = Regex("/question/(\\d+)").find(finalUrl)?.groupValues?.get(1).orEmpty()

        val redirectedMismatch = when {
            askedAnswer.isNotBlank() -> gotAnswer != askedAnswer
            askedArticle.isNotBlank() -> gotArticle != askedArticle
            askedZvideo.isNotBlank() -> gotZvideo != askedZvideo
            askedQuestion.isNotBlank() -> gotQuestion != askedQuestion
            else -> false
        }
        if (redirectedMismatch) {
            return ParsedPage(
                "", "", site, false,
                "知乎未登录被重定向，请在设置中重新登录知乎，或使用悬浮球直接读屏",
                finalUrl
            )
        }

        val answerId = gotAnswer.ifBlank { askedAnswer }
        val articleId = gotArticle.ifBlank { askedArticle }

        // 优先走 SSR 页面内嵌 js-initialData，精确按 answerId/articleId 提取完整正文与原问题标题
        val emb = extractEmbedded(html, answerId, articleId)
        val embTitle = emb?.first.orEmpty().let { HtmlUtils.cleanTitle(it) }
        val embBody = emb?.second.orEmpty()
        var author = emb?.third?.take(40).orEmpty()

        val rawBody = if (embBody.length >= 80) {
            embBody
        } else {
            val sb = StringBuilder()
            var idx = html.indexOf("class=\"RichText")
            var n = 0
            while (idx >= 0 && n < 3 && sb.length < 8000) {
                val chunk = HtmlUtils.balancedTag(html, idx)
                if (!chunk.isNullOrBlank()) sb.append(HtmlUtils.strip(chunk)).append("\n\n")
                idx = html.indexOf("class=\"RichText", idx + 16)
                n++
            }
            if (sb.length >= embBody.length) sb.toString() else embBody
        }
        val finalTitle = embTitle.ifBlank { title }
        return finishText(rawBody, ogDesc, finalTitle, site, finalUrl, author, maxChars, "知乎")
    }

    private fun extractEmbedded(
        html: String,
        answerId: String,
        articleId: String
    ): Triple<String, String, String>? {
        val m = Regex("<script[^>]+id=[\"']js-initialData[\"'][^>]*>([\\s\\S]*?)</script>", RegexOption.IGNORE_CASE)
            .find(html) ?: return null
        return try {
            val root = JSONObject(m.groupValues[1].trim())
            val ents = root.optJSONObject("initialState")?.optJSONObject("entities")

            // 1) 精确匹配 URL 指向的 answerId 或 articleId
            if (answerId.isNotBlank() && ents != null) {
                ents.optJSONObject("answers")?.optJSONObject(answerId)?.let { item ->
                    val c = item.optString("content")
                    if (c.isNotBlank()) {
                        val t = item.optJSONObject("question")?.optString("title").orEmpty().trim()
                        val a = item.optJSONObject("author")?.optString("name").orEmpty().trim()
                        return Triple(t, HtmlUtils.strip(c), a.take(40))
                    }
                }
            }
            if (articleId.isNotBlank() && ents != null) {
                ents.optJSONObject("articles")?.optJSONObject(articleId)?.let { item ->
                    val c = item.optString("content")
                    if (c.isNotBlank()) {
                        val t = item.optString("title").orEmpty().trim()
                        val a = item.optJSONObject("author")?.optString("name").orEmpty().trim()
                        return Triple(t, HtmlUtils.strip(c), a.take(40))
                    }
                }
            }

            // 2) 有界递归兜底查找（适配结构微调）
            if (answerId.isNotBlank()) {
                findTypedObject(root, "answer", answerId, 0)?.let { item ->
                    val c = item.optString("content")
                    if (c.isNotBlank()) {
                        val t = item.optJSONObject("question")?.optString("title").orEmpty().trim()
                        val a = item.optJSONObject("author")?.optString("name").orEmpty().trim()
                        return Triple(t, HtmlUtils.strip(c), a.take(40))
                    }
                }
            }
            if (articleId.isNotBlank()) {
                findTypedObject(root, "article", articleId, 0)?.let { item ->
                    val c = item.optString("content")
                    if (c.isNotBlank()) {
                        val t = item.optString("title").orEmpty().trim()
                        val a = item.optJSONObject("author")?.optString("name").orEmpty().trim()
                        return Triple(t, HtmlUtils.strip(c), a.take(40))
                    }
                }
            }

            // 3) 最终兜底：取 answers / articles 中正文最长项
            if (ents == null) return null
            var best = ""
            var bestTitle = ""
            var bestAuthor = ""
            for (kind in listOf("answers", "articles")) {
                val obj = ents.optJSONObject(kind) ?: continue
                val keys = obj.keys()
                while (keys.hasNext()) {
                    val item = obj.optJSONObject(keys.next()) ?: continue
                    val c = item.optString("content")
                    if (c.length > best.length) {
                        best = c
                        bestTitle = if (kind == "answers") {
                            item.optJSONObject("question")?.optString("title").orEmpty().trim()
                        } else {
                            item.optString("title").orEmpty().trim()
                        }
                        bestAuthor = item.optJSONObject("author")?.optString("name").orEmpty().trim()
                    }
                }
            }
            if (best.isBlank()) null else Triple(bestTitle, HtmlUtils.strip(best), bestAuthor.take(40))
        } catch (_: Exception) {
            null
        }
    }

    private fun findTypedObject(node: Any?, type: String, targetId: String, depth: Int): JSONObject? {
        if (node == null || depth > 10) return null
        if (node is JSONObject) {
            val t = node.optString("type")
            val id = node.optString("id")
            if (t == type && id == targetId && node.optString("content").isNotBlank()) {
                return node
            }
            val keys = node.keys()
            while (keys.hasNext()) {
                val child = node.opt(keys.next())
                if (child is JSONObject || child is org.json.JSONArray) {
                    findTypedObject(child, type, targetId, depth + 1)?.let { return it }
                }
            }
        } else if (node is org.json.JSONArray) {
            for (i in 0 until node.length()) {
                val child = node.opt(i)
                if (child is JSONObject || child is org.json.JSONArray) {
                    findTypedObject(child, type, targetId, depth + 1)?.let { return it }
                }
            }
        }
        return null
    }
}

object WeChatAdapter : SiteAdapter {
    override val name = "wechat"

    override fun matches(site: String): Boolean = site.contains("mp.weixin.qq.com")

    override fun parse(
        html: String,
        url: String,
        finalUrl: String,
        site: String,
        title: String,
        ogDesc: String,
        maxChars: Int
    ): ParsedPage {
        val author = extractAuthor(html)
        val anchor = html.indexOf("rich_media_content")
        val rawBody = if (anchor >= 0) HtmlUtils.strip(HtmlUtils.balancedTag(html, anchor) ?: "") else ""
        return finishText(rawBody, ogDesc, title, site, finalUrl, author, maxChars, "公众号")
    }

    private fun extractAuthor(html: String): String {
        Regex("var\\s+nickname\\s*=\\s*htmlDecode\\([\"']([^\"']+)[\"']\\)").find(html)?.groupValues?.get(1)?.let {
            val dec = HtmlUtils.decode(it).trim()
            if (dec.isNotBlank()) return dec.take(40)
        }
        Regex("<a[^>]*id=[\"']js_name[\"'][^>]*>([\\s\\S]*?)</a>", RegexOption.IGNORE_CASE).find(html)
            ?.groupValues?.get(1)?.let {
                val dec = HtmlUtils.strip(it).trim()
                if (dec.isNotBlank()) return dec.take(40)
            }
        return HtmlUtils.metaContent(html, "author").trim().take(40)
    }
}

object GenericHtmlAdapter : SiteAdapter {
    override val name = "generic"

    override fun matches(site: String): Boolean = true

    override fun parse(
        html: String,
        url: String,
        finalUrl: String,
        site: String,
        title: String,
        ogDesc: String,
        maxChars: Int
    ): ParsedPage {
        val author = HtmlUtils.metaContent(html, "author").trim().take(40)
        val rawBody = HtmlUtils.genericParagraphs(html)
        return finishText(rawBody, ogDesc, title, site, finalUrl, author, maxChars, "")
    }
}

private fun finishText(
    rawBody: String,
    ogDesc: String,
    title: String,
    site: String,
    finalUrl: String,
    author: String,
    maxChars: Int,
    sourceHint: String
): ParsedPage {
    val body = ContentCleaner.clean(HtmlUtils.tidy(rawBody), sourceHint).cleanText
    val usable = if (body.length >= 80) body else ogDesc.trim()
    if (usable.length < 60 || ContentCleaner.isLikelyBoilerplateShell(usable)) {
        return ParsedPage(title, "", site, false, "页面未返回正文（可能需要登录或属于验证页）", finalUrl, author)
    }
    return ParsedPage(title, usable.take(maxChars), site, true, "", finalUrl, author)
}

object SiteAdapterRegistry {

    val adapters: List<SiteAdapter> = listOf(
        XiaohongshuAdapter,
        ZhihuAdapter,
        WeChatAdapter,
        GenericHtmlAdapter
    )

    fun parseHtml(
        html: String,
        url: String,
        finalUrl: String,
        site: String,
        maxChars: Int = 12000
    ): ParsedPage {
        val ogTitle = HtmlUtils.metaContent(html, "og:title")
        val ogDesc = HtmlUtils.metaContent(html, "og:description")
        val pageTitle = ogTitle.ifBlank { HtmlUtils.titleTag(html) }
        val title = HtmlUtils.cleanTitle(pageTitle)

        for (adapter in adapters) {
            if (adapter.matches(site)) {
                adapter.parse(html, url, finalUrl, site, title, ogDesc, maxChars)?.let { return it }
            }
        }
        return GenericHtmlAdapter.parse(html, url, finalUrl, site, title, ogDesc, maxChars)
    }
}
