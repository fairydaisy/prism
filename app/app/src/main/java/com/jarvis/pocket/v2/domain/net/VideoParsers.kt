package com.jarvis.pocket.v2.domain.net

import com.jarvis.pocket.v2.domain.clean.ContentCleaner
import org.json.JSONObject
import java.net.URLDecoder

data class YouTubePageInfo(
    val title: String,
    val author: String,
    val description: String,
    val durationSec: Int,
    val captionUrl: String
)

data class BiliVideoInfo(
    val bvid: String,
    val aid: Long,
    val cid: Long,
    val title: String,
    val author: String,
    val description: String,
    val durationSec: Int,
    val chapters: List<String>
)

object VideoTextComposer {

    fun formatDuration(sec: Int): String {
        if (sec <= 0) return ""
        val h = sec / 3600
        val m = (sec % 3600) / 60
        val s = sec % 60
        return if (h > 0) String.format("%d:%02d:%02d", h, m, s) else String.format("%d:%02d", m, s)
    }

    fun groupCuesIntoParagraphs(lines: List<String>, targetChars: Int = 180): String {
        val deduped = ArrayList<String>()
        var last = ""
        for (raw in lines) {
            val clean = raw.replace(Regex("\\s+"), " ").trim()
            if (clean.isBlank()) continue
            if (clean == last) continue
            if (last.isNotEmpty() && clean.startsWith(last) && clean.length - last.length <= 24) {
                deduped[deduped.lastIndex] = clean
            } else {
                deduped.add(clean)
            }
            last = clean
        }
        val paragraphs = ArrayList<String>()
        val buf = StringBuilder()
        for (line in deduped) {
            if (buf.isNotEmpty()) {
                val needSpace = line.firstOrNull()?.code?.let { it < 128 } == true &&
                    buf.lastOrNull()?.code?.let { it < 128 } == true
                if (needSpace) buf.append(' ')
            }
            buf.append(line)
            val endsSentence = line.endsWith('。') || line.endsWith('！') || line.endsWith('？') ||
                line.endsWith('.') || line.endsWith('!') || line.endsWith('?')
            if (buf.length >= targetChars && endsSentence || buf.length >= targetChars + 120) {
                paragraphs.add(buf.toString().trim())
                buf.setLength(0)
            }
        }
        if (buf.isNotEmpty()) paragraphs.add(buf.toString().trim())
        return paragraphs.joinToString("\n\n")
    }

    fun composeVideoText(
        title: String,
        author: String,
        durationSec: Int,
        desc: String,
        chapters: List<String>,
        transcript: String,
        platformHint: String
    ): String {
        val sb = StringBuilder()
        val metaParts = ArrayList<String>()
        if (platformHint.isNotBlank()) metaParts.add("平台：$platformHint")
        if (author.isNotBlank()) metaParts.add("作者：$author")
        val dur = formatDuration(durationSec)
        if (dur.isNotBlank()) metaParts.add("时长：$dur")

        sb.append("【视频信息】\n")
        if (title.isNotBlank()) sb.append("标题：").append(title.trim()).append('\n')
        if (metaParts.isNotEmpty()) sb.append(metaParts.joinToString(" | ")).append('\n')

        val cleanDesc = ContentCleaner.clean(desc, platformHint).cleanText
        if (chapters.size >= 2) {
            sb.append("\n【分P/章节】\n")
            chapters.take(20).forEachIndexed { idx, ch ->
                sb.append(idx + 1).append(". ").append(ch.trim()).append('\n')
            }
        }
        if (cleanDesc.isNotBlank()) {
            sb.append("\n【视频简介】\n").append(cleanDesc.take(1800)).append('\n')
        }
        if (transcript.isNotBlank()) {
            sb.append("\n【字幕逐字稿】\n").append(transcript.trim())
        } else {
            sb.append("\n【解析说明】\n未获取到视频字幕，当前仅基于标题与简介由对话模型分析；如需解析无字幕长视频口播，可在「设置 → 视频解析」配置多模态/转写模型。")
        }
        return sb.toString().trim()
    }
}

object YouTubeParser {

    fun isYouTubeUrl(url: String): Boolean {
        val low = url.lowercase()
        return low.contains("youtube.com/") || low.contains("youtu.be/")
    }

    fun extractVideoId(url: String): String {
        val trimmed = url.trim()
        Regex("youtu\\.be/([A-Za-z0-9_-]{6,})").find(trimmed)?.let { return it.groupValues[1] }
        Regex("[?&]v=([A-Za-z0-9_-]{6,})").find(trimmed)?.let { return it.groupValues[1] }
        Regex("/shorts/([A-Za-z0-9_-]{6,})").find(trimmed)?.let { return it.groupValues[1] }
        Regex("/embed/([A-Za-z0-9_-]{6,})").find(trimmed)?.let { return it.groupValues[1] }
        return ""
    }

    fun parseWatchHtml(html: String, finalUrl: String): YouTubePageInfo? {
        val marker = html.indexOf("ytInitialPlayerResponse")
        if (marker < 0) return null
        val brace = html.indexOf('{', marker)
        if (brace < 0) return null
        val raw = HtmlUtils.balancedBrace(html, brace) ?: return null
        return try {
            val root = JSONObject(raw)
            val details = root.optJSONObject("videoDetails") ?: return null
            val title = details.optString("title").trim()
            val author = details.optString("author").trim()
            val desc = details.optString("shortDescription").trim()
            val durationSec = details.optString("lengthSeconds").toIntOrNull()
                ?: details.optInt("lengthSeconds", 0)
            val tracks = root.optJSONObject("captions")
                ?.optJSONObject("playerCaptionsTracklistRenderer")
                ?.optJSONArray("captionTracks")
            val captionUrl = pickBestCaptionUrl(tracks)
            YouTubePageInfo(title, author, desc, durationSec, captionUrl)
        } catch (_: Exception) {
            null
        }
    }

    private fun pickBestCaptionUrl(tracks: org.json.JSONArray?): String {
        if (tracks == null || tracks.length() == 0) return ""
        val prefs = listOf("zh-Hans", "zh-CN", "zh", "zh-Hant", "zh-TW", "en")
        for (pref in prefs) {
            for (i in 0 until tracks.length()) {
                val t = tracks.optJSONObject(i) ?: continue
                val lang = t.optString("languageCode")
                if (lang.equals(pref, ignoreCase = true) || lang.startsWith("$pref-", ignoreCase = true)) {
                    val base = t.optString("baseUrl")
                    if (base.startsWith("http")) return base
                }
            }
        }
        return tracks.optJSONObject(0)?.optString("baseUrl").orEmpty()
    }

    fun parseCaptionBody(raw: String): String {
        val trimmed = raw.trim()
        if (trimmed.isBlank()) return ""
        if (trimmed.startsWith("{")) {
            return parseJson3(trimmed)
        }
        val lines = ArrayList<String>()
        val re = Regex("<text[^>]*>([\\s\\S]*?)</text>", RegexOption.IGNORE_CASE)
        re.findAll(trimmed).forEach { m ->
            val decoded = HtmlUtils.decode(m.groupValues[1])
                .replace(Regex("<[^>]+>"), "")
                .trim()
            if (decoded.isNotBlank()) lines.add(decoded)
        }
        return VideoTextComposer.groupCuesIntoParagraphs(lines)
    }

    private fun parseJson3(raw: String): String {
        return try {
            val root = JSONObject(raw)
            val events = root.optJSONArray("events") ?: return ""
            val lines = ArrayList<String>()
            for (i in 0 until events.length()) {
                val segs = events.optJSONObject(i)?.optJSONArray("segs") ?: continue
                val sb = StringBuilder()
                for (j in 0 until segs.length()) {
                    sb.append(segs.optJSONObject(j)?.optString("utf8").orEmpty())
                }
                val line = sb.toString().replace('\n', ' ').trim()
                if (line.isNotBlank()) lines.add(line)
            }
            VideoTextComposer.groupCuesIntoParagraphs(lines)
        } catch (_: Exception) {
            ""
        }
    }
}

object BilibiliParser {

    fun isBilibiliUrl(url: String): Boolean {
        val low = url.lowercase()
        return low.contains("bilibili.com/") || low.contains("b23.tv/")
    }

    fun extractBvid(url: String): String =
        Regex("(BV[0-9A-Za-z]{10,})").find(url)?.groupValues?.get(1).orEmpty()

    fun extractAid(url: String): Long =
        Regex("(?i)/av(\\d+)").find(url)?.groupValues?.get(1)?.toLongOrNull() ?: 0L

    fun parseViewApiJson(raw: String): BiliVideoInfo? {
        return try {
            val root = JSONObject(raw)
            if (root.optInt("code", -1) != 0) return null
            val d = root.optJSONObject("data") ?: return null
            val bvid = d.optString("bvid").trim()
            val aid = d.optLong("aid", 0L)
            val cid = d.optLong("cid", 0L)
            val title = d.optString("title").trim()
            val author = d.optJSONObject("owner")?.optString("name").orEmpty().trim()
            val desc = d.optString("desc").trim()
            val duration = d.optInt("duration", 0)
            val chapters = ArrayList<String>()
            val pages = d.optJSONArray("pages")
            if (pages != null) {
                for (i in 0 until pages.length()) {
                    val part = pages.optJSONObject(i)?.optString("part").orEmpty().trim()
                    if (part.isNotBlank()) chapters.add(part)
                }
            }
            BiliVideoInfo(bvid, aid, cid, title, author, desc, duration, chapters)
        } catch (_: Exception) {
            null
        }
    }

    fun extractSubtitleUrl(playerJson: String): String {
        return try {
            val root = JSONObject(playerJson)
            val arr = root.optJSONObject("data")
                ?.optJSONObject("subtitle")
                ?.optJSONArray("subtitles") ?: return ""
            if (arr.length() == 0) return ""
            val prefs = listOf("zh-CN", "ai-zh", "zh-Hans", "zh", "zh-Hant", "en-US", "en")
            var chosen = ""
            for (pref in prefs) {
                for (i in 0 until arr.length()) {
                    val item = arr.optJSONObject(i) ?: continue
                    val lan = item.optString("lan")
                    if (lan.equals(pref, ignoreCase = true) || lan.startsWith(pref, ignoreCase = true)) {
                        val u = item.optString("subtitle_url").trim()
                        if (u.isNotBlank()) {
                            chosen = u
                            break
                        }
                    }
                }
                if (chosen.isNotBlank()) break
            }
            if (chosen.isBlank()) {
                chosen = arr.optJSONObject(0)?.optString("subtitle_url").orEmpty().trim()
            }
            when {
                chosen.startsWith("//") -> "https:$chosen"
                chosen.startsWith("http") -> chosen
                else -> ""
            }
        } catch (_: Exception) {
            ""
        }
    }

    fun parseSubtitleJson(raw: String): String {
        return try {
            val root = JSONObject(raw)
            val body = root.optJSONArray("body") ?: return ""
            val lines = ArrayList<String>()
            for (i in 0 until body.length()) {
                val c = body.optJSONObject(i)?.optString("content").orEmpty().trim()
                if (c.isNotBlank()) lines.add(c)
            }
            VideoTextComposer.groupCuesIntoParagraphs(lines)
        } catch (_: Exception) {
            ""
        }
    }

    fun extractPlayAudioUrl(playUrlJson: String): String {
        return try {
            val root = JSONObject(playUrlJson)
            val data = root.optJSONObject("data") ?: return ""
            val audioArr = data.optJSONObject("dash")?.optJSONArray("audio")
            if (audioArr != null && audioArr.length() > 0) {
                var bestUrl = ""
                var bestBw = Int.MAX_VALUE
                for (i in 0 until audioArr.length()) {
                    val o = audioArr.optJSONObject(i) ?: continue
                    val u = o.optString("baseUrl").ifBlank { o.optString("base_url") }.trim()
                    if (!u.startsWith("http")) continue
                    val bw = o.optInt("bandwidth", Int.MAX_VALUE)
                    if (bw < bestBw) {
                        bestBw = bw
                        bestUrl = u
                    }
                }
                if (bestUrl.isNotBlank()) return bestUrl
            }
            val durl = data.optJSONArray("durl")
            if (durl != null && durl.length() > 0) {
                val u = durl.optJSONObject(0)?.optString("url").orEmpty().trim()
                if (u.startsWith("http")) return u
            }
            ""
        } catch (_: Exception) {
            ""
        }
    }
}

object DouyinParser {

    const val ANTI_CRAWL_REASON =
        "抖音网页端受反爬限制，仅支持短链文案或配合远端解析服务（yt-dlp + ASR）提取完整口播"

    fun isDouyinUrl(url: String): Boolean {
        val low = url.lowercase()
        return low.contains("douyin.com") || low.contains("iesdouyin.com")
    }

    fun parseHtml(html: String, finalUrl: String): ParsedPage {
        val site = HtmlUtils.siteOf(finalUrl).ifBlank { "douyin.com" }
        // 1. 尝试 RENDER_DATA（URL 编码 JSON）
        val renderMatch = Regex("id=[\"']RENDER_DATA[\"'][^>]*>([\\s\\S]*?)</script>", RegexOption.IGNORE_CASE).find(html)
        if (renderMatch != null) {
            val decoded = runCatching { URLDecoder.decode(renderMatch.groupValues[1].trim(), "UTF-8") }.getOrDefault("")
            extractFromDouyinJson(decoded)?.let { (title, author, desc) ->
                if (desc.length >= 12 || title.length >= 12) {
                    val body = VideoTextComposer.composeVideoText(title, author, 0, desc, emptyList(), "", "抖音")
                    return ParsedPage(title.take(80), body, site, true, "", finalUrl, author)
                }
            }
        }
        // 2. 尝试 _ROUTER_DATA
        val routerIdx = html.indexOf("_ROUTER_DATA")
        if (routerIdx >= 0) {
            val brace = html.indexOf('{', routerIdx)
            val json = if (brace >= 0) HtmlUtils.balancedBrace(html, brace) else null
            if (!json.isNullOrBlank()) {
                extractFromDouyinJson(json)?.let { (title, author, desc) ->
                    if (desc.length >= 12 || title.length >= 12) {
                        val body = VideoTextComposer.composeVideoText(title, author, 0, desc, emptyList(), "", "抖音")
                        return ParsedPage(title.take(80), body, site, true, "", finalUrl, author)
                    }
                }
            }
        }
        // 3. 回退 OG / Title
        val ogTitle = HtmlUtils.cleanTitle(HtmlUtils.metaContent(html, "og:title").ifBlank { HtmlUtils.titleTag(html) })
        val ogDesc = HtmlUtils.metaContent(html, "og:description").trim()
        val combined = listOf(ogTitle, ogDesc).filter { it.isNotBlank() && !it.contains("验证码") }.distinct().joinToString("\n\n")
        if (combined.length < 15 || ContentCleaner.isLikelyBoilerplateShell(combined) || html.contains("验证码中间页")) {
            return ParsedPage("", "", site, false, ANTI_CRAWL_REASON, finalUrl)
        }
        val body = VideoTextComposer.composeVideoText(ogTitle, "", 0, ogDesc, emptyList(), "", "抖音")
        return ParsedPage(ogTitle, body, site, true, "", finalUrl)
    }

    private fun extractFromDouyinJson(json: String): Triple<String, String, String>? {
        val descMatch = Regex("\"desc\"\\s*:\\s*\"((?:\\\\.|[^\"\\\\]){8,600})\"").find(json) ?: return null
        val rawDesc = unescapeJsonString(descMatch.groupValues[1]).trim()
        val nickMatch = Regex("\"nickname\"\\s*:\\s*\"((?:\\\\.|[^\"\\\\]){1,80})\"").find(json)
        val author = nickMatch?.let { unescapeJsonString(it.groupValues[1]).trim() }.orEmpty()
        val title = rawDesc.lineSequence().firstOrNull()?.take(50).orEmpty()
        return Triple(title, author, rawDesc)
    }

    private fun unescapeJsonString(s: String): String =
        s.replace("\\n", "\n")
            .replace("\\r", "")
            .replace("\\t", " ")
            .replace("\\\"", "\"")
            .replace("\\\\", "\\")
}
