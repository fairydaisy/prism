package com.jarvis.pocket.net

import com.jarvis.pocket.util.Logx
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL
import java.util.concurrent.ConcurrentHashMap

/**
 * 手机端自己抓正文：负责网络抓取、Cookie 记忆与远端解析回退；
 * HTML 抽取逻辑已拆分至纯 Kotlin 的 [SiteAdapterRegistry] 与 [HtmlUtils]。
 */
object LinkResolver {

    private const val UA_DESKTOP =
        "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 " +
            "(KHTML, like Gecko) Chrome/126.0.0.0 Safari/537.36"

    private const val UA_MOBILE =
        "Mozilla/5.0 (iPhone; CPU iPhone OS 17_0 like Mac OS X) AppleWebKit/605.1.15 " +
            "(KHTML, like Gecko) Version/17.0 Mobile/15E148 Safari/604.1"

    private const val UA_WECHAT =
        "Mozilla/5.0 (Linux; Android 13; V2454A) AppleWebKit/537.36 (KHTML, like Gecko) " +
            "Version/4.0 Chrome/116.0.0.0 Mobile Safari/537.36 MicroMessenger/8.0.40.2420(0x28002855) " +
            "WeChat/arm64 Weixin NetType/WIFI Language/zh_CN ABI/arm64"

    /** 同一进程内记住各站点的 Cookie，知乎不给 Cookie 会直接 403。 */
    private val cookieJar = ConcurrentHashMap<String, String>()

    private const val MAX_CHARS = 12000

    fun parse(rawUrl: String, endpoint: String = "", userCookie: String = "", timeoutMs: Int = 8000): Parsed {
        val url = normalize(rawUrl)
        if (url.isBlank()) return Parsed("", "", "", false, "没有链接", "")
        val cookieParam = userCookie.trim()

        if (endpoint.isNotBlank()) {
            val remote = tryRemote(url, endpoint, timeoutMs)
            if (remote != null && remote.ok) return remote
        }

        var finalUrl = url
        var html = ""
        var lastErr: Exception? = null
        val zhihu = siteOf(url).contains("zhihu")
        // 知乎：先带 Cookie 打移动站，再退桌面站；其它站点：桌面 → 手机 → 微信 UA
        val attempts = if (zhihu) {
            if (cookieJar["www.zhihu.com"].isNullOrBlank()) bootstrap("https://www.zhihu.com/", UA_MOBILE)
            listOf(mobilize(url) to UA_MOBILE, url to UA_MOBILE, url to UA_DESKTOP)
        } else {
            listOf(url to UA_DESKTOP, url to UA_MOBILE, url to UA_WECHAT)
        }
        for ((target, ua) in attempts) {
            try {
                html = fetch(target, ua, cookieParam) { finalUrl = it }
                if (html.isNotBlank()) break
            } catch (e: Exception) {
                lastErr = e
            }
        }
        if (html.isBlank()) {
            return Parsed("", "", siteOf(url), false, describe(lastErr ?: IllegalStateException("页面是空的")), url)
        }

        val site = siteOf(finalUrl)
        return SiteAdapterRegistry.parseHtml(html, url, finalUrl, site, MAX_CHARS)
    }

    /** 给卡片页用：把最终 URL 的域名变成人话。 */
    fun siteOf(url: String): String = HtmlUtils.siteOf(url)

    // ---------- 远端解析（可选） ----------

    private fun tryRemote(url: String, endpoint: String, timeoutMs: Int): Parsed? {
        return try {
            val conn = URL(endpoint).openConnection() as HttpURLConnection
            conn.requestMethod = "POST"
            conn.connectTimeout = minOf(timeoutMs, 2500)
            conn.readTimeout = timeoutMs + 4000
            conn.doOutput = true
            conn.setRequestProperty("Content-Type", "application/json; charset=utf-8")
            conn.outputStream.use { it.write(JSONObject().put("url", url).toString().toByteArray()) }
            if (conn.responseCode !in 200..299) return null
            val body = conn.inputStream.bufferedReader().use { it.readText() }
            val o = JSONObject(body)
            val text = o.optString("text")
            if (text.isBlank()) {
                Logx.i("远端解析：返回里没有 text")
                return null
            }
            Logx.i("远端解析：成功 字数=" + text.length + " site=" + o.optString("site"))
            Parsed(
                o.optString("title"), text.take(MAX_CHARS), o.optString("site"), true, "", url,
                o.optString("author", "").trim().take(40)
            )
        } catch (e: Exception) {
            Logx.i("远端解析：失败 " + (e.message ?: e.javaClass.simpleName))
            null
        }
    }

    // ---------- 抓取 ----------

    private fun fetch(start: String, ua: String, userCookie: String, onFinal: (String) -> Unit): String {
        var current = start
        for (hop in 0..4) {
            val conn = URL(current).openConnection() as HttpURLConnection
            conn.instanceFollowRedirects = false
            conn.connectTimeout = 8000
            conn.readTimeout = 15000
            conn.setRequestProperty("User-Agent", ua)
            conn.setRequestProperty("Accept", "text/html,application/xhtml+xml,application/json;q=0.9,*/*;q=0.8")
            conn.setRequestProperty("Accept-Language", "zh-CN,zh;q=0.9,en;q=0.8")
            val host = siteOf(current)
            conn.setRequestProperty("Referer", "https://$host/")
            val cookie = if (host.contains("zhihu") || host.contains("xiaohongshu") || host.contains("xhslink")) {
                userCookie.ifBlank { cookieJar[host] }
            } else {
                cookieJar[host]
            }
            if (!cookie.isNullOrBlank()) conn.setRequestProperty("Cookie", cookie)
            val code = conn.responseCode
            absorb(conn, host)
            if (code in 300..399) {
                val loc = conn.getHeaderField("Location") ?: throw IllegalStateException("HTTP $code 没给跳转地址")
                conn.disconnect()
                current = URL(URL(current), loc).toString()
                continue
            }
            onFinal(current)
            if (code !in 200..299) throw IllegalStateException("HTTP $code")
            val charset = charsetOf(conn.contentType)
            return conn.inputStream.bufferedReader(java.nio.charset.Charset.forName(charset)).use { it.readText() }
        }
        onFinal(current)
        throw IllegalStateException("跳转太多次")
    }

    /** 先访问站点首页拿 Cookie（知乎没有 Cookie 一律 403）。 */
    private fun bootstrap(base: String, ua: String) {
        try {
            val conn = URL(base).openConnection() as HttpURLConnection
            conn.connectTimeout = 6000
            conn.readTimeout = 6000
            conn.instanceFollowRedirects = true
            conn.setRequestProperty("User-Agent", ua)
            conn.setRequestProperty("Accept", "text/html")
            conn.responseCode
            absorb(conn, siteOf(base))
            runCatching { conn.inputStream.close() }
            conn.disconnect()
        } catch (_: Exception) {
        }
    }

    private fun absorb(conn: HttpURLConnection, host: String) {
        if (host.isBlank()) return
        try {
            val fields = conn.headerFields ?: return
            for ((name, values) in fields) {
                if (name == null || !name.equals("Set-Cookie", true)) continue
                for (v in values ?: emptyList()) {
                    val pair = v.split(";").firstOrNull()?.trim() ?: continue
                    if (!pair.contains("=")) continue
                    val key = pair.substringBefore("=")
                    val parts = cookieJar[host].orEmpty()
                        .split("; ")
                        .filter { it.isNotBlank() && !it.startsWith("$key=") }
                        .toMutableList()
                    parts.add(pair)
                    cookieJar[host] = parts.joinToString("; ")
                }
            }
        } catch (_: Exception) {
        }
    }

    private fun charsetOf(contentType: String?): String {
        val m = Regex("charset=([\\w\\-]+)", RegexOption.IGNORE_CASE).find(contentType ?: "")
        return when (m?.groupValues?.get(1)?.lowercase()) {
            "gbk", "gb2312", "gb18030" -> "GB18030"
            null -> "UTF-8"
            else -> "UTF-8"
        }
    }

    private fun normalize(u: String): String {
        val t = u.trim()
        if (t.isEmpty()) return ""
        return if (t.startsWith("http")) t else "https://$t"
    }

    /** 知乎 PC 站对无 Cookie 请求一律 403，移动站配合 Cookie 才给正文。 */
    private fun mobilize(u: String): String {
        if (!u.contains("zhihu.com")) return u
        return u.replace("://www.zhihu.com/question/", "://m.zhihu.com/question/")
            .replace("://zhihu.com/question/", "://m.zhihu.com/question/")
    }

    private fun describe(e: Exception): String = when {
        e.message?.contains("403") == true -> "对方拒绝了抓取（403），多半要登录"
        e.message?.contains("404") == true -> "链接失效了（404）"
        e.message?.contains("timeout", true) == true -> "网络超时"
        e is java.net.UnknownHostException -> "域名解析失败，检查网络"
        else -> "抓取失败：" + (e.message ?: e.javaClass.simpleName).take(40)
    }
}
