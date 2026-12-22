package com.jarvis.pocket.v2.domain.net

import java.net.URL

object Sources {

    private val DOMAINS = listOf(
        listOf("xhslink.com", "xiaohongshu.com") to "小红书",
        listOf("zhihu.com", "zhi.hu") to "知乎",
        listOf("weibo.com", "weibo.cn") to "微博",
        listOf("douyin.com", "iesdouyin.com") to "抖音",
        listOf("bilibili.com", "b23.tv") to "B站",
        listOf("mp.weixin.qq.com", "weixin.qq.com") to "公众号",
        listOf("x.com", "twitter.com") to "X",
        listOf("youtube.com", "youtu.be") to "YouTube"
    )

    private val KEYWORDS = listOf(
        "小红书" to "小红书",
        "知乎" to "知乎",
        "微博" to "微博",
        "抖音" to "抖音",
        "B站" to "B站"
    )

    private val URL_RE = Regex("https?://[A-Za-z0-9\\-._~:/?#\\[\\]@!$&'()*+,;=%]+")

    fun extractFirstUrl(text: String): String =
        URL_RE.find(text)?.value
            ?.trimEnd(',', '.', ';', ':', ')', ']', '\'', '"', '!')
            .orEmpty()

    fun of(text: String, url: String = ""): String {
        val candidate = url.ifBlank { extractFirstUrl(text) }
        var host = hostOf(candidate)
        if (host.isBlank()) host = hostOf(text)
        if (host.isNotBlank()) {
            for ((domains, name) in DOMAINS) {
                if (domains.any { host == it || host.endsWith(".$it") }) return name
            }
        }
        for ((kw, name) in KEYWORDS) {
            if (text.contains(kw)) return name
        }
        return "分享"
    }

    fun hostOf(s: String): String {
        if (s.isBlank()) return ""
        val candidate = URL_RE.find(s)?.value ?: s.trim()
        val full = when {
            candidate.startsWith("http://") || candidate.startsWith("https://") -> candidate
            candidate.contains('.') && !candidate.contains(' ') -> "https://$candidate"
            else -> return ""
        }
        return try {
            URL(full).host.orEmpty()
        } catch (_: Exception) {
            ""
        }
    }
}
