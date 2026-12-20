package com.jarvis.pocket.v2.domain.net

import com.jarvis.pocket.v2.domain.dedupe.DedupeEngine
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

class VideoParsersTest {

    @Test
    fun youtubeIdExtractionAndWatchHtmlParsing() {
        assertEquals("dQw4w9WgXcQ", YouTubeParser.extractVideoId("https://youtu.be/dQw4w9WgXcQ?si=abc123"))
        assertEquals("dQw4w9WgXcQ", YouTubeParser.extractVideoId("https://www.youtube.com/watch?v=dQw4w9WgXcQ&pp=xyz"))
        assertEquals("abcDEF12345", YouTubeParser.extractVideoId("https://www.youtube.com/shorts/abcDEF12345"))

        val html = """
            <script>var ytInitialPlayerResponse = {
              "videoDetails": {
                "title": "System Thinking 101",
                "author": "TechLab",
                "lengthSeconds": "615",
                "shortDescription": "Feedback loops explained clearly."
              },
              "captions": {
                "playerCaptionsTracklistRenderer": {
                  "captionTracks": [
                    {"languageCode": "en", "baseUrl": "https://www.youtube.com/api/timedtext?lang=en"},
                    {"languageCode": "zh-Hans", "baseUrl": "https://www.youtube.com/api/timedtext?lang=zh-Hans"}
                  ]
                }
              }
            };</script>
        """.trimIndent()
        val info = YouTubeParser.parseWatchHtml(html, "https://www.youtube.com/watch?v=dQw4w9WgXcQ")
        assertNotNull(info)
        assertEquals("System Thinking 101", info!!.title)
        assertEquals("TechLab", info.author)
        assertEquals(615, info.durationSec)
        assertTrue(info.captionUrl.contains("lang=zh-Hans"))
    }

    @Test
    fun youtubeCaptionXmlAndJson3Parsing() {
        val xml = """<transcript><text start="0" dur="2">Hello &amp; welcome.</text><text start="2" dur="2">Today we discuss loops.</text></transcript>"""
        val parsedXml = YouTubeParser.parseCaptionBody(xml)
        assertTrue(parsedXml.contains("Hello & welcome."))
        assertTrue(parsedXml.contains("Today we discuss loops."))

        val json3 = """{"events":[{"segs":[{"utf8":"第一句内容。"}]},{"segs":[{"utf8":"第一句内容。"}]},{"segs":[{"utf8":"第二句核心结论。"}]}]}"""
        val parsedJson = YouTubeParser.parseCaptionBody(json3)
        assertEquals("第一句内容。第二句核心结论。", parsedJson)
    }

    @Test
    fun bilibiliViewAndSubtitleJsonParsing() {
        assertEquals("BV1xx411c7mD", BilibiliParser.extractBvid("https://www.bilibili.com/video/BV1xx411c7mD/?spm_id_from=333.1007"))
        assertEquals(170001L, BilibiliParser.extractAid("https://www.bilibili.com/video/av170001/"))

        val viewJson = """{"code":0,"data":{"bvid":"BV1xx411c7mD","aid":170001,"cid":998877,"title":"深度拆解","owner":{"name":"硬核UP"},"desc":"视频简介内容","duration":420,"pages":[{"part":"引入"},{"part":"机制"}]}}"""
        val info = BilibiliParser.parseViewApiJson(viewJson)
        assertNotNull(info)
        assertEquals("硬核UP", info!!.author)
        assertEquals(998877L, info.cid)
        assertEquals(2, info.chapters.size)

        val playerJson = """{"data":{"subtitle":{"subtitles":[{"lan":"ai-zh","subtitle_url":"//aisubtitle.hdslb.com/sub.json"}]}}}"""
        assertEquals("https://aisubtitle.hdslb.com/sub.json", BilibiliParser.extractSubtitleUrl(playerJson))

        val subJson = """{"body":[{"content":"欢迎来到本期科普。"},{"content":"我们先看核心实验数据。"}]}"""
        val transcript = BilibiliParser.parseSubtitleJson(subJson)
        assertTrue(transcript.contains("我们先看核心实验数据"))

        val playJson = """{"data":{"dash":{"audio":[{"bandwidth":192000,"baseUrl":"https://upos.bilivideo.com/hi.m4s"},{"bandwidth":64000,"base_url":"https://upos.bilivideo.com/low.m4s"}]}}}"""
        assertEquals("https://upos.bilivideo.com/low.m4s", BilibiliParser.extractPlayAudioUrl(playJson))

        val noSub = VideoTextComposer.composeVideoText("无字幕测试", "UP", 120, "这是一段简介", emptyList(), "", "B站")
        assertTrue(noSub.contains("未获取到视频字幕"))
    }

    @Test
    fun douyinDetectsAntiCrawlAndDedupeNormalizesVideoUrls() {
        val blocked = DouyinParser.parseHtml("<html><title>验证码中间页</title><body></body></html>", "https://www.douyin.com/video/123")
        assertFalse(blocked.ok)
        assertTrue(blocked.reason.contains("yt-dlp"))

        val metaOk = DouyinParser.parseHtml(
            """<html><meta property="og:title" content="三分钟讲清楚边际效应的常见误区与真实应用场景"/></html>""",
            "https://www.douyin.com/video/456"
        )
        assertTrue(metaOk.ok)
        assertTrue(metaOk.text.contains("边际效应"))

        assertEquals(
            DedupeEngine.canonicalUrl("https://youtu.be/dQw4w9WgXcQ?si=track123"),
            DedupeEngine.canonicalUrl("https://m.youtube.com/watch?v=dQw4w9WgXcQ&feature=share")
        )
        assertFalse(
            DedupeEngine.canonicalUrl("https://www.youtube.com/watch?v=vidA") ==
                DedupeEngine.canonicalUrl("https://www.youtube.com/watch?v=vidB")
        )
    }
}
