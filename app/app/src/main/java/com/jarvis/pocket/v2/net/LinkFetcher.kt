package com.jarvis.pocket.v2.net

import com.jarvis.pocket.v2.domain.model.VideoAudioMode
import com.jarvis.pocket.v2.domain.model.VideoParseConfig
import com.jarvis.pocket.v2.domain.net.BilibiliParser
import com.jarvis.pocket.v2.domain.net.DouyinParser
import com.jarvis.pocket.v2.domain.net.HtmlUtils
import com.jarvis.pocket.v2.domain.net.ParsedPage
import com.jarvis.pocket.v2.domain.net.SiteAdapterRegistry
import com.jarvis.pocket.v2.domain.net.VideoTextComposer
import com.jarvis.pocket.v2.domain.net.YouTubeParser
import com.jarvis.pocket.v2.util.Logx
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL
import java.util.concurrent.ConcurrentHashMap

object LinkFetcher {

    private const val UA_DESKTOP =
        "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/126.0.0.0 Safari/537.36"
    private const val UA_MOBILE =
        "Mozilla/5.0 (iPhone; CPU iPhone OS 17_0 like Mac OS X) AppleWebKit/605.1.15 (KHTML, like Gecko) Version/17.0 Mobile/15E148 Safari/604.1"
    private const val UA_WECHAT =
        "Mozilla/5.0 (Linux; Android 13; V2454A) AppleWebKit/537.36 (KHTML, like Gecko) Version/4.0 Chrome/116.0.0.0 Mobile Safari/537.36 MicroMessenger/8.0.40"

    private val cookieJar = ConcurrentHashMap<String, String>()
    private const val MAX_CHARS = 12000

    fun parse(
        rawUrl: String,
        endpoint: String = "",
        userCookie: String = "",
        timeoutMs: Int = 8000,
        videoConfig: VideoParseConfig = VideoParseConfig()
    ): ParsedPage {
        val url = normalize(rawUrl)
        if (url.isBlank()) return ParsedPage("", "", "", false, "缺少链接", "")

        if (endpoint.isNotBlank()) {
            tryRemote(url, endpoint, timeoutMs)?.let { if (it.ok) return it }
        }

        // 原生端侧视频解析（B站 / YouTube / 抖音）
        if (BilibiliParser.isBilibiliUrl(url)) {
            fetchBilibiliVideo(url, userCookie, videoConfig)?.let { return it }
        }
        if (YouTubeParser.isYouTubeUrl(url)) {
            fetchYouTubeVideo(url, videoConfig)?.let { return it }
        }
        if (DouyinParser.isDouyinUrl(url)) {
            fetchDouyinVideo(url)?.let { return it }
        }

        var finalUrl = url
        var lastErr: Exception? = null
        var bestFailure: ParsedPage? = null
        val zhihu = HtmlUtils.siteOf(url).contains("zhihu")
        val attempts = if (zhihu) {
            if (userCookie.isBlank() && cookieJar["www.zhihu.com"].isNullOrBlank()) {
                bootstrap("https://www.zhihu.com/", UA_DESKTOP)
            }
            listOf(demobilizeZhihu(url) to UA_DESKTOP, url to UA_DESKTOP, mobilize(url) to UA_MOBILE)
        } else {
            listOf(url to UA_DESKTOP, url to UA_MOBILE, url to UA_WECHAT)
        }

        for ((target, ua) in attempts) {
            try {
                finalUrl = target
                val html = fetch(target, ua, userCookie.trim()) { finalUrl = it }
                if (html.isNotBlank()) {
                    val parsed = SiteAdapterRegistry.parseHtml(html, url, finalUrl, HtmlUtils.siteOf(finalUrl), MAX_CHARS)
                    if (parsed.ok) return parsed
                    if (bestFailure == null || (!bestFailure.reason.contains("验证") && parsed.reason.contains("验证"))) {
                        bestFailure = parsed
                    }
                }
            } catch (e: Exception) {
                lastErr = e
            }
        }
        return bestFailure ?: ParsedPage("", "", HtmlUtils.siteOf(url), false, describe(lastErr), url)
    }

    /** 校验知乎登录态 Cookie 是否有效（优先 api/v4/me，降级检查首页是否跳转登录墙）。 */
    fun verifyZhihuCookie(cookie: String): Pair<Boolean, String> {
        val clean = cookie.trim()
        if (!clean.contains("z_c0=")) return false to "缺少 z_c0"
        return try {
            val meJson = fetchTextSimple(
                "https://www.zhihu.com/api/v4/me?include=url_token,name",
                UA_DESKTOP,
                clean,
                "https://www.zhihu.com/"
            )
            if (meJson.isNotBlank()) {
                val obj = runCatching { JSONObject(meJson) }.getOrNull()
                val name = obj?.optString("name").orEmpty().ifBlank { obj?.optString("url_token").orEmpty() }
                if (name.isNotBlank()) return true to name
            }
            var finalUrl = "https://www.zhihu.com/"
            val html = fetch("https://www.zhihu.com/", UA_DESKTOP, clean) { finalUrl = it }
            if (finalUrl.contains("/signin", ignoreCase = true) || finalUrl.contains("/login", ignoreCase = true)) {
                return false to "跳转到登录页"
            }
            if (finalUrl.contains("/account/unhuman", ignoreCase = true)) {
                return false to "触发安全验证"
            }
            if (html.contains("js-initialData") || html.contains("urlToken")) {
                return true to "已登录"
            }
            false to "未识别到登录信息"
        } catch (e: Exception) {
            false to describe(e)
        }
    }

    private fun fetchBilibiliVideo(
        rawUrl: String,
        userCookie: String,
        videoConfig: VideoParseConfig
    ): ParsedPage? {
        return try {
            var resolvedUrl = rawUrl
            if (resolvedUrl.contains("b23.tv", ignoreCase = true)) {
                resolvedUrl = resolveFinalUrl(resolvedUrl, UA_MOBILE) ?: resolvedUrl
            }
            val bvid = BilibiliParser.extractBvid(resolvedUrl)
            val aid = BilibiliParser.extractAid(resolvedUrl)
            val viewApi = when {
                bvid.isNotBlank() -> "https://api.bilibili.com/x/web-interface/view?bvid=$bvid"
                aid > 0L -> "https://api.bilibili.com/x/web-interface/view?aid=$aid"
                else -> return null
            }
            val viewJson = fetchTextSimple(viewApi, UA_DESKTOP, userCookie, "https://www.bilibili.com/")
            val info = BilibiliParser.parseViewApiJson(viewJson) ?: return null

            var transcript = ""
            if (info.cid > 0L && info.bvid.isNotBlank()) {
                val playerUrls = listOf(
                    "https://api.bilibili.com/x/player/wbi/v2?bvid=${info.bvid}&cid=${info.cid}",
                    "https://api.bilibili.com/x/player/v2?bvid=${info.bvid}&cid=${info.cid}"
                )
                for (pu in playerUrls) {
                    val subUrl = runCatching {
                        val pj = fetchTextSimple(pu, UA_DESKTOP, userCookie, "https://www.bilibili.com/")
                        BilibiliParser.extractSubtitleUrl(pj)
                    }.getOrDefault("")
                    if (subUrl.isNotBlank()) {
                        transcript = runCatching {
                            val sj = fetchTextSimple(subUrl, UA_DESKTOP, userCookie, "https://www.bilibili.com/")
                            BilibiliParser.parseSubtitleJson(sj)
                        }.getOrDefault("")
                        if (transcript.isNotBlank()) break
                    }
                }
            }
            if (transcript.isBlank() &&
                info.cid > 0L && info.bvid.isNotBlank() &&
                videoConfig.isReady &&
                (videoConfig.mode == VideoAudioMode.SILICONFLOW_ASR || videoConfig.mode == VideoAudioMode.QWEN_OMNI)
            ) {
                val playApi = "https://api.bilibili.com/x/player/playurl?bvid=${info.bvid}&cid=${info.cid}&fnval=16"
                val audioUrl = runCatching {
                    val pj = fetchTextSimple(playApi, UA_DESKTOP, userCookie, "https://www.bilibili.com/")
                    BilibiliParser.extractPlayAudioUrl(pj)
                }.getOrDefault("")
                if (audioUrl.isNotBlank()) {
                    transcript = when (videoConfig.mode) {
                        VideoAudioMode.SILICONFLOW_ASR ->
                            AudioVideoClient.transcribeAudioUrlWithSiliconFlow(audioUrl, "https://www.bilibili.com/", userCookie, videoConfig)
                        VideoAudioMode.QWEN_OMNI ->
                            AudioVideoClient.transcribeAudioUrlWithQwenOmni(audioUrl, "https://www.bilibili.com/", userCookie, videoConfig)
                        else -> ""
                    }
                }
            }
            val composed = VideoTextComposer.composeVideoText(
                title = info.title,
                author = info.author,
                durationSec = info.durationSec,
                desc = info.description,
                chapters = info.chapters,
                transcript = transcript,
                platformHint = "B站"
            )
            ParsedPage(
                title = info.title.take(80),
                text = composed.take(MAX_CHARS),
                site = "bilibili.com",
                ok = composed.length >= 20,
                reason = if (composed.length < 20) "未获取到 B站视频简介或字幕" else "",
                finalUrl = if (info.bvid.isNotBlank()) "https://www.bilibili.com/video/${info.bvid}" else resolvedUrl,
                author = info.author.take(40)
            )
        } catch (e: Exception) {
            Logx.i("bilibili video parse fallback: ${e.message}")
            null
        }
    }

    private fun fetchYouTubeVideo(rawUrl: String, videoConfig: VideoParseConfig): ParsedPage? {
        return try {
            val vid = YouTubeParser.extractVideoId(rawUrl)
            val target = if (vid.isNotBlank()) "https://www.youtube.com/watch?v=$vid" else rawUrl
            var finalUrl = target
            val html = fetch(target, UA_DESKTOP, "") { finalUrl = it }
            val info = YouTubeParser.parseWatchHtml(html, finalUrl) ?: return null
            var transcript = if (info.captionUrl.isNotBlank()) {
                runCatching {
                    val xml = fetchTextSimple(info.captionUrl, UA_DESKTOP, "", "https://www.youtube.com/")
                    YouTubeParser.parseCaptionBody(xml)
                }.getOrDefault("")
            } else ""
            if (transcript.isBlank() && videoConfig.mode == VideoAudioMode.GEMINI_DIRECT && videoConfig.isReady) {
                transcript = AudioVideoClient.transcribeYouTubeWithGemini(finalUrl, videoConfig)
            }
            val composed = VideoTextComposer.composeVideoText(
                title = info.title,
                author = info.author,
                durationSec = info.durationSec,
                desc = info.description,
                chapters = emptyList(),
                transcript = transcript,
                platformHint = "YouTube"
            )
            ParsedPage(
                title = info.title.take(80),
                text = composed.take(MAX_CHARS),
                site = "youtube.com",
                ok = composed.length >= 20,
                reason = if (composed.length < 20) "未获取到 YouTube 视频字幕或简介" else "",
                finalUrl = finalUrl,
                author = info.author.take(40)
            )
        } catch (e: Exception) {
            Logx.i("youtube video parse fallback: ${e.message}")
            null
        }
    }

    private fun fetchDouyinVideo(rawUrl: String): ParsedPage? {
        return try {
            var finalUrl = rawUrl
            val html = fetch(rawUrl, UA_MOBILE, "") { finalUrl = it }
            DouyinParser.parseHtml(html, finalUrl)
        } catch (e: Exception) {
            Logx.i("douyin video parse failed: ${e.message}")
            ParsedPage("", "", "douyin.com", false, DouyinParser.ANTI_CRAWL_REASON, rawUrl)
        }
    }

    private fun resolveFinalUrl(start: String, ua: String): String? {
        var current = start
        return try {
            for (hop in 0..4) {
                val conn = URL(current).openConnection() as HttpURLConnection
                conn.instanceFollowRedirects = false
                conn.connectTimeout = 6000
                conn.readTimeout = 6000
                conn.setRequestProperty("User-Agent", ua)
                val code = conn.responseCode
                if (code in 300..399) {
                    val loc = conn.getHeaderField("Location")
                    conn.disconnect()
                    if (loc.isNullOrBlank()) return current
                    current = URL(URL(current), loc).toString()
                    continue
                }
                conn.disconnect()
                return current
            }
            current
        } catch (_: Exception) {
            null
        }
    }

    private fun fetchTextSimple(url: String, ua: String, cookie: String, referer: String): String {
        val conn = URL(url).openConnection() as HttpURLConnection
        return try {
            conn.instanceFollowRedirects = true
            conn.connectTimeout = 7000
            conn.readTimeout = 10000
            conn.setRequestProperty("User-Agent", ua)
            conn.setRequestProperty("Referer", referer)
            conn.setRequestProperty("Accept", "application/json,text/xml,*/*")
            if (cookie.isNotBlank()) conn.setRequestProperty("Cookie", cookie)
            if (conn.responseCode !in 200..299) return ""
            conn.inputStream.bufferedReader(Charsets.UTF_8).use { it.readText() }
        } finally {
            conn.disconnect()
        }
    }

    private fun tryRemote(url: String, endpoint: String, timeoutMs: Int): ParsedPage? {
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
            if (text.isBlank()) return null
            ParsedPage(
                title = o.optString("title"),
                text = text.take(MAX_CHARS),
                site = o.optString("site"),
                ok = true,
                reason = "",
                finalUrl = url,
                author = o.optString("author", "").trim().take(40)
            )
        } catch (e: Exception) {
            Logx.i("remote parse skipped: ${e.message}")
            null
        }
    }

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
            val host = HtmlUtils.siteOf(current)
            conn.setRequestProperty(
                "Referer",
                if (host.contains("zhihu")) "https://www.zhihu.com/" else "https://$host/"
            )
            if (ua == UA_DESKTOP) {
                conn.setRequestProperty("Sec-Fetch-Dest", "document")
                conn.setRequestProperty("Sec-Fetch-Mode", "navigate")
                conn.setRequestProperty("Sec-Fetch-Site", "same-origin")
            }
            val jarCookie = cookieJar[host].orEmpty()
            val cookie = if (host.contains("zhihu") || host.contains("xiaohongshu") || host.contains("xhslink")) {
                mergeCookies(userCookie, jarCookie)
            } else {
                jarCookie
            }
            if (cookie.isNotBlank()) conn.setRequestProperty("Cookie", cookie)
            val code = conn.responseCode
            absorb(conn, host)
            if (code in 300..399) {
                val loc = conn.getHeaderField("Location") ?: throw IllegalStateException("HTTP $code")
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
        throw IllegalStateException("跳转过多")
    }

    private fun bootstrap(base: String, ua: String) {
        runCatching {
            val conn = URL(base).openConnection() as HttpURLConnection
            conn.connectTimeout = 6000
            conn.readTimeout = 6000
            conn.instanceFollowRedirects = true
            conn.setRequestProperty("User-Agent", ua)
            conn.responseCode
            absorb(conn, HtmlUtils.siteOf(base))
            conn.inputStream?.close()
            conn.disconnect()
        }
    }

    private fun absorb(conn: HttpURLConnection, host: String) {
        if (host.isBlank()) return
        runCatching {
            for ((name, values) in conn.headerFields ?: return) {
                if (name == null || !name.equals("Set-Cookie", true)) continue
                for (v in values ?: emptyList()) {
                    val pair = v.split(";").firstOrNull()?.trim() ?: continue
                    if (!pair.contains("=")) continue
                    val key = pair.substringBefore("=")
                    val parts = cookieJar[host].orEmpty().split("; ")
                        .filter { it.isNotBlank() && !it.startsWith("$key=") }
                        .toMutableList()
                    parts.add(pair)
                    cookieJar[host] = parts.joinToString("; ")
                }
            }
        }
    }

    private fun charsetOf(contentType: String?): String {
        val m = Regex("charset=([\\w\\-]+)", RegexOption.IGNORE_CASE).find(contentType ?: "")
        return when (m?.groupValues?.get(1)?.lowercase()) {
            "gbk", "gb2312", "gb18030" -> "GB18030"
            else -> "UTF-8"
        }
    }

    private fun normalize(u: String): String {
        val t = u.trim()
        if (t.isEmpty()) return ""
        return if (t.startsWith("http")) t else "https://$t"
    }

    private fun mergeCookies(base: String, overlay: String): String {
        if (base.isBlank()) return overlay.trim()
        if (overlay.isBlank()) return base.trim()
        val map = LinkedHashMap<String, String>()
        fun putAll(raw: String, overwrite: Boolean) {
            for (part in raw.split(';')) {
                val p = part.trim()
                val eq = p.indexOf('=')
                if (eq <= 0) continue
                val key = p.substring(0, eq).trim()
                val value = p.substring(eq + 1).trim()
                if (key.isEmpty() || value.isEmpty()) continue
                if (overwrite || !map.containsKey(key)) map[key] = value
            }
        }
        putAll(overlay, overwrite = true)
        putAll(base, overwrite = true)
        return map.entries.joinToString("; ") { "${it.key}=${it.value}" }
    }

    private fun demobilizeZhihu(u: String): String =
        if (!u.contains("zhihu.com")) u
        else u.replace("://m.zhihu.com/", "://www.zhihu.com/")
            .replace("://zhihu.com/", "://www.zhihu.com/")

    private fun mobilize(u: String): String =
        if (!u.contains("zhihu.com")) u
        else u.replace("://www.zhihu.com/question/", "://m.zhihu.com/question/")
            .replace("://zhihu.com/question/", "://m.zhihu.com/question/")

    private fun describe(e: Exception?): String = when {
        e?.message?.contains("403") == true -> "对方拒绝抓取（403），需要登录态 Cookie 或截图分享"
        e?.message?.contains("404") == true -> "链接已失效（404）"
        e?.message?.contains("timeout", true) == true -> "请求超时"
        e is java.net.UnknownHostException -> "域名解析失败"
        else -> "抓取失败：" + (e?.message ?: "页面为空").take(40)
    }
}
