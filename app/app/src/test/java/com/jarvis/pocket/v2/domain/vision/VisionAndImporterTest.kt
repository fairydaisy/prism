package com.jarvis.pocket.v2.domain.vision

import com.jarvis.pocket.v2.domain.importer.V1ConfigImporter
import com.jarvis.pocket.v2.domain.model.OrbAppearance
import com.jarvis.pocket.v2.domain.model.VideoAudioMode
import com.jarvis.pocket.v2.domain.model.VisionConfig
import com.jarvis.pocket.v2.domain.model.VisionProviderKind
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
}
