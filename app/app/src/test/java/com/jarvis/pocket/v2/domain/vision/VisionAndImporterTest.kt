package com.jarvis.pocket.v2.domain.vision

import com.jarvis.pocket.v2.domain.importer.V1ConfigImporter
import com.jarvis.pocket.v2.domain.model.ModelPreset
import com.jarvis.pocket.v2.domain.model.OrbAppearance
import com.jarvis.pocket.v2.domain.model.UnifiedProviderConfig
import com.jarvis.pocket.v2.domain.model.UnifiedProviderKind
import com.jarvis.pocket.v2.domain.model.VideoAudioMode
import com.jarvis.pocket.v2.domain.model.VideoParseConfig
import com.jarvis.pocket.v2.domain.model.VisionConfig
import com.jarvis.pocket.v2.domain.model.VisionProviderKind
import com.jarvis.pocket.v2.domain.verify.SearchConfig
import com.jarvis.pocket.v2.domain.verify.SearchProviderKind
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class VisionAndImporterTest {

    @Test
    fun defaultVisionIsOcrOnlyAndFirstTemplate() {
        assertEquals(VisionProviderKind.OCR_ONLY, VisionConfig().kind)
        assertEquals(VisionProviderKind.OCR_ONLY, VisionPresets.templates().first().kind)
        assertNull(VisionPresets.resolve(VisionConfig(VisionProviderKind.OCR_ONLY), emptyList(), null))
    }

    @Test
    fun zhipuFreePresetUsesOfficialFlashModel() {
        val cfg = VisionConfig(
            kind = VisionProviderKind.ZHIPU_FREE,
            baseUrl = VisionPresets.ZHIPU_VISION_BASE,
            apiKey = "zp-free-key",
            model = VisionPresets.ZHIPU_VISION_MODEL
        )
        val endpoint = VisionPresets.resolve(cfg, emptyList(), null)
        assertNotNull(endpoint)
        assertEquals("https://open.bigmodel.cn/api/paas/v4", endpoint!!.baseUrl)
        assertEquals("glm-4v-flash", endpoint.model)
    }

    @Test
    fun legacyDeepSeekVisionImportMapsSafelyToOcrOnly() {
        val json = """
            {
              "schema": "dafeiyu-config/1",
              "presets": [
                {"id":"deepseek","name":"DeepSeek 官方","baseUrl":"https://api.deepseek.com/v1","apiKey":"sk-abc","model":"deepseek-chat"}
              ],
              "presetCurrent": "deepseek",
              "vision": {"baseUrl":"","apiKey":"","model":"","reuseMain":true},
              "resolve": {"endpoint":"","zhihuCookie":"z_c0=test","xhsCookie":""},
              "autoRead": true,
              "skills": [
                {"id":"custom_1","text":"名称: 测试技能\n说明: 测试\n启用: 是\n\n[系统提示]\n分析这段话。"}
              ],
              "skillPrefs": {"default":"custom_1"}
            }
        """.trimIndent()

        val res = V1ConfigImporter.parse(json)
        assertTrue(res.isSuccess)
        val b = res.getOrThrow()
        assertEquals(1, b.presets.size)
        assertEquals("sk-abc", b.presets[0].apiKey)
        assertEquals(VisionProviderKind.OCR_ONLY, b.vision?.kind)
        assertEquals("z_c0=test", b.zhihuCookie)
        assertEquals("custom_1", b.activeSkillId)
        assertEquals(1, b.skills.size)
    }

    @Test
    fun fullV2BackupJsonRoundTripsAllSections() {
        val json = """
            {
              "schema": "dafeiyu-config/1",
              "v2": true,
              "presets": [
                {"id":"deepseek","name":"DeepSeek","baseUrl":"https://api.deepseek.com/v1","apiKey":"sk-1","model":"deepseek-chat"}
              ],
              "presetCurrent": "deepseek",
              "vision": {"kind":"ZHIPU_FREE","baseUrl":"https://open.bigmodel.cn/api/paas/v4","apiKey":"zp-1","model":"glm-4v-flash"},
              "resolve": {"endpoint":"","zhihuCookie":"z1","xhsCookie":"x1","biliCookie":"b1"},
              "automation": {"autopilotEnabled":true,"autoOrbOnLaunch":true,"autoReadOnLaunch":true,"autoSelectSkill":true,"autoSelectRubric":true,"autoFactCheck":true},
              "search": {"kind":"TAVILY","baseUrl":"","apiKey":"tv-1","autoFactCheck":true},
              "video": {"mode":"SILICONFLOW_ASR","baseUrl":"https://api.siliconflow.cn/v1","apiKey":"sf-1","model":"FunAudioLLM/SenseVoiceSmall"},
              "readWhitelist": {"com.zhihu.android":true,"com.ss.android.ugc.aweme":false},
              "noteSync": {"mode":"WEBHOOK","obsidianVault":"","obsidianFolder":"棱镜","flomoUrl":"","webhookUrl":"https://example.com/hook","webhookToken":"tok-1","autoHigh":true},
              "scoringPlugin": {"enabled":false,"activeRubricId":"daily_balanced"},
              "rubrics": [],
              "orbStyle": "FISH_MASCOT"
            }
        """.trimIndent()

        val b = V1ConfigImporter.parse(json).getOrThrow()
        assertEquals(VisionProviderKind.ZHIPU_FREE, b.vision?.kind)
        assertEquals("b1", b.biliCookie)
        assertEquals(true, b.automation?.autopilotEnabled)
        assertEquals(SearchProviderKind.TAVILY, b.searchConfig?.kind)
        assertEquals(VideoAudioMode.SILICONFLOW_ASR, b.videoConfig?.mode)
        assertEquals(true, b.readWhitelist?.get("com.zhihu.android"))
        assertEquals(false, b.readWhitelist?.get("com.ss.android.ugc.aweme"))
        assertFalse(b.scoringPluginEnabled ?: true)
        assertEquals("daily_balanced", b.activeRubricId)
        assertEquals(OrbAppearance.FISH_MASCOT, b.orbStyle)
        assertEquals("tok-1", b.noteSync?.webhookToken)
    }

    @Test
    fun capabilityResolverDerivesUnifiedAndRespectsMixAndMatchOverrides() {
        val fallbackMain = ModelPreset("deepseek", "DeepSeek", "https://api.deepseek.com/v1", "sk-ds", "deepseek-chat")
        val zhipu = UnifiedProviderConfig(UnifiedProviderKind.ZHIPU, "zp-key")
        assertEquals("glm-4-flash", CapabilityResolver.resolveMainPreset(zhipu, fallbackMain).model)
        assertEquals("glm-4v-flash", CapabilityResolver.resolveVision(zhipu, VisionConfig(), emptyList(), null)?.model)
        assertEquals(SearchProviderKind.ZHIPU_SEARCH, CapabilityResolver.resolveSearch(zhipu, SearchConfig()).kind)

        // 若用户单独配置了 Tavily，则优先使用混搭覆盖
        val customSearch = SearchConfig(SearchProviderKind.TAVILY, "", "tvly-1", autoFactCheck = true)
        assertEquals(SearchProviderKind.TAVILY, CapabilityResolver.resolveSearch(zhipu, customSearch).kind)

        val sf = UnifiedProviderConfig(UnifiedProviderKind.SILICONFLOW, "sf-key")
        assertEquals(VideoAudioMode.SILICONFLOW_ASR, CapabilityResolver.resolveVideo(sf, VideoParseConfig()).mode)
        assertEquals("Qwen/Qwen2.5-VL-72B-Instruct", CapabilityResolver.resolveVision(sf, VisionConfig(), emptyList(), null)?.model)

        val qwen = UnifiedProviderConfig(UnifiedProviderKind.QWEN, "qw-key")
        assertEquals(VideoAudioMode.QWEN_OMNI, CapabilityResolver.resolveVideo(qwen, VideoParseConfig()).mode)
        assertEquals("qwen-vl-plus", CapabilityResolver.resolveVision(qwen, VisionConfig(), emptyList(), null)?.model)
        assertEquals(SearchProviderKind.QWEN_SEARCH, CapabilityResolver.resolveSearch(qwen, SearchConfig()).kind)
    }

    @Test
    fun v2BackupParsesUnifiedProviderEnabledPoolsAndAutoClean() {
        val json = """
            {
              "schema": "dafeiyu-config/1",
              "v2": true,
              "unifiedProvider": {"kind":"ZHIPU","apiKey":"zp-99","textModel":"glm-4-flash","visionModel":"glm-4v-flash"},
              "skillPrefs": {"default":"analyze_universal","enabledIds":["analyze_universal","science_factcheck"]},
              "scoringPlugin": {"enabled":true,"activeRubricId":"daily_balanced","enabledIds":["daily_balanced","anti_hype"]},
              "autoCleanImages": false
            }
        """.trimIndent()
        val b = V1ConfigImporter.parse(json).getOrThrow()
        assertEquals(UnifiedProviderKind.ZHIPU, b.unifiedProvider?.kind)
        assertEquals("zp-99", b.unifiedProvider?.apiKey)
        assertEquals(setOf("analyze_universal", "science_factcheck"), b.enabledSkillIds)
        assertEquals(setOf("daily_balanced", "anti_hype"), b.enabledRubricIds)
        assertEquals(false, b.autoCleanImages)
    }

    @Test
    fun looksLikeConfigJsonAndSummarizeHandleShareVsTemplateBundles() {
        val shareJson = """
            {
              "schema": "dafeiyu-config/1",
              "v2": true,
              "presets": [{"id":"deepseek","name":"DeepSeek","baseUrl":"https://api.deepseek.com/v1","apiKey":"sk-share","model":"deepseek-chat"}],
              "resolve": {"endpoint":"","zhihuCookie":"","xhsCookie":"","biliCookie":""},
              "noteSync": {"mode":"NONE"},
              "skills": [{"id":"daily_reader","text":"名称: 日常阅读透视\n说明: 测试\n启用: 是\n\n[系统提示]\n分析"}],
              "rubrics": []
            }
        """.trimIndent()
        assertTrue(V1ConfigImporter.looksLikeConfigJson(shareJson))
        assertFalse(V1ConfigImporter.looksLikeConfigJson("普通分享文本 https://www.zhihu.com/question/1"))
        val shareSummary = V1ConfigImporter.summarize(V1ConfigImporter.parse(shareJson).getOrThrow())
        assertTrue(shareSummary.contains("含模型 API"))
        assertTrue(shareSummary.contains("DeepSeek"))
        assertTrue(shareSummary.contains("1 个技能"))
        assertTrue(shareSummary.contains("不含 Cookie 与个人笔记"))

        val templateJson = """
            {
              "schema": "dafeiyu-config/1",
              "v2": true,
              "presets": [{"id":"deepseek","name":"DeepSeek","baseUrl":"https://api.deepseek.com/v1","apiKey":"","model":"deepseek-chat"}],
              "resolve": {"endpoint":"","zhihuCookie":"","xhsCookie":"","biliCookie":""},
              "noteSync": {"mode":"NONE"}
            }
        """.trimIndent()
        val tplSummary = V1ConfigImporter.summarize(V1ConfigImporter.parse(templateJson).getOrThrow())
        assertTrue(tplSummary.contains("不含模型 API"))
        assertTrue(tplSummary.contains("不含 Cookie 与个人笔记"))
    }
}
