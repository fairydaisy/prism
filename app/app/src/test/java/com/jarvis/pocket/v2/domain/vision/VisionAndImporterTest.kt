package com.jarvis.pocket.v2.domain.vision

import com.jarvis.pocket.v2.domain.importer.V1ConfigImporter
import com.jarvis.pocket.v2.domain.model.ModelPreset
import com.jarvis.pocket.v2.domain.model.VisionConfig
import com.jarvis.pocket.v2.domain.model.VisionProviderKind
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class VisionAndImporterTest {

    @Test
    fun deepSeekReuseResolvesKeyToDeepSeekFlashModel() {
        val deepSeekMain = ModelPreset("deepseek", "DeepSeek", "https://api.deepseek.com/v1", "sk-test-ds-123", "deepseek-chat")
        val cfg = VisionConfig(kind = VisionProviderKind.DEEPSEEK_REUSE)
        val endpoint = VisionPresets.resolve(cfg, listOf(deepSeekMain), deepSeekMain)
        assertNotNull(endpoint)
        assertEquals("sk-test-ds-123", endpoint!!.apiKey)
        assertEquals(VisionPresets.DEEPSEEK_VISION_MODEL, endpoint.model)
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
    fun ocrOnlyReturnsNullVisionEndpoint() {
        val endpoint = VisionPresets.resolve(VisionConfig(VisionProviderKind.OCR_ONLY), emptyList(), null)
        assertNull(endpoint)
    }

    @Test
    fun importsV1ConfigJsonCleanly() {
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
        assertEquals(VisionProviderKind.DEEPSEEK_REUSE, b.vision?.kind)
        assertEquals("z_c0=test", b.zhihuCookie)
        assertEquals("custom_1", b.activeSkillId)
        assertEquals(1, b.skills.size)
    }
}
