package com.jarvis.pocket.net

import java.net.URL

/**
 * 判断这条内容是「从哪来的」。
 *
 * 分享进来的东西经常只有一个链接（`https://xhslink.com/a/xxxx`），
 * 里面一个中文都没有，所以必须先看域名，再看关键词。
 */
object Sources {

    private val DOMAINS = listOf(
        listOf("xhslink.com", "xiaohongshu.com") to "小红书",
        listOf("zhihu.com", "zhi.hu") to "知乎",
        listOf("weibo.com", "weibo.cn") to "微博",
        listOf("douyin.com", "iesdouyin.com") to "抖音",
        listOf("bilibili.com", "b23.tv") to "B站",
        listOf("taobao.com", "tmall.com") to "淘宝",
        listOf("mp.weixin.qq.com", "weixin.qq.com") to "公众号"
    )

    private val KEYWORDS = listOf(
        "小红书" to "小红书",
        "知乎" to "知乎",
        "微博" to "微博",
        "抖音" to "抖音",
        "B站" to "B站",
        "淘宝" to "淘宝"
    )

    private val URL_RE = Regex("https?://[^\\s\"'<>）】]+")

    fun of(text: String, url: String = ""): String {
        val candidate = url.ifBlank { URL_RE.find(text)?.value.orEmpty() }
        var host = hostOf(candidate)
        if (host.isBlank()) host = hostOf(text)
        if (host.isNotBlank()) {
            for ((domains, name) in DOMAINS) {
                if (domains.any { host == it || host.endsWith("." + it) }) return name
            }
        }
        for ((kw, name) in KEYWORDS) {
            if (text.contains(kw)) return name
        }
        return "分享"
    }

    /** 从 URL 或整段文字里抠出域名；抠不到返回空串。 */
    fun hostOf(s: String): String {
        if (s.isBlank()) return ""
        val candidate = URL_RE.find(s)?.value ?: s.trim()
        val full = when {
            candidate.startsWith("http://") || candidate.startsWith("https://") -> candidate
            candidate.contains('.') && !candidate.contains(' ') -> "https://" + candidate
            else -> return ""
        }
        return try {
            URL(full).host.orEmpty()
        } catch (_: Exception) {
            ""
        }
    }
}
