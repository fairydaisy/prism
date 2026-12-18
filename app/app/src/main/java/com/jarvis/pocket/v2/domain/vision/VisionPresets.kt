package com.jarvis.pocket.v2.domain.vision

import com.jarvis.pocket.v2.domain.model.EffectiveVisionEndpoint
import com.jarvis.pocket.v2.domain.model.ModelPreset
import com.jarvis.pocket.v2.domain.model.VisionConfig
import com.jarvis.pocket.v2.domain.model.VisionProviderKind

data class VisionPresetTemplate(
    val kind: VisionProviderKind,
    val title: String,
    val subtitle: String,
    val defaultBaseUrl: String,
    val defaultModel: String,
    val requiresSeparateKey: Boolean
)

object VisionPresets {

    const val DEEPSEEK_VISION_BASE = "https://api.deepseek.com/v1"
    const val DEEPSEEK_VISION_MODEL = "deepseek-flash"

    const val ZHIPU_VISION_BASE = "https://open.bigmodel.cn/api/paas/v4"
    const val ZHIPU_VISION_MODEL = "glm-4v-flash"

    const val SILICONFLOW_VISION_BASE = "https://api.siliconflow.cn/v1"
    const val SILICONFLOW_VISION_MODEL = "Qwen/Qwen2.5-VL-72B-Instruct"

    fun templates(): List<VisionPresetTemplate> = listOf(
        VisionPresetTemplate(
            kind = VisionProviderKind.DEEPSEEK_REUSE,
            title = "DeepSeek 原生看图",
            subtitle = "复用主 DeepSeek Key · deepseek-flash",
            defaultBaseUrl = DEEPSEEK_VISION_BASE,
            defaultModel = DEEPSEEK_VISION_MODEL,
            requiresSeparateKey = false
        ),
        VisionPresetTemplate(
            kind = VisionProviderKind.ZHIPU_FREE,
            title = "智谱开放平台（免费）",
            subtitle = "glm-4v-flash · 需填智谱免费 Key",
            defaultBaseUrl = ZHIPU_VISION_BASE,
            defaultModel = ZHIPU_VISION_MODEL,
            requiresSeparateKey = true
        ),
        VisionPresetTemplate(
            kind = VisionProviderKind.SILICONFLOW,
            title = "硅基流动视觉",
            subtitle = "Qwen2.5-VL-72B · 需填硅基流动 Key",
            defaultBaseUrl = SILICONFLOW_VISION_BASE,
            defaultModel = SILICONFLOW_VISION_MODEL,
            requiresSeparateKey = true
        ),
        VisionPresetTemplate(
            kind = VisionProviderKind.CUSTOM,
            title = "自定义视觉模型",
            subtitle = "任意 OpenAI 多模态端点",
            defaultBaseUrl = "",
            defaultModel = "",
            requiresSeparateKey = true
        ),
        VisionPresetTemplate(
            kind = VisionProviderKind.OCR_ONLY,
            title = "仅本地离线 OCR",
            subtitle = "不消耗额度，适合纯白底截屏文字",
            defaultBaseUrl = "",
            defaultModel = "",
            requiresSeparateKey = false
        )
    )

    fun defaultModelPresets(): List<ModelPreset> = listOf(
        ModelPreset("deepseek", "DeepSeek", "https://api.deepseek.com/v1", "", "deepseek-chat"),
        ModelPreset("siliconflow", "硅基流动", "https://api.siliconflow.cn/v1", "", "deepseek-ai/DeepSeek-V3"),
        ModelPreset("openrouter", "OpenRouter", "https://openrouter.ai/api/v1", "", "openai/gpt-4o-mini"),
        ModelPreset("moonshot", "Kimi", "https://api.moonshot.cn/v1", "", "moonshot-v1-8k"),
        ModelPreset("qwen", "通义千问", "https://dashscope.aliyuncs.com/compatible-mode/v1", "", "qwen-plus"),
        ModelPreset("ollama", "本机 Ollama", "http://192.168.1.8:11434/v1", "ollama", "qwen2.5:7b")
    )

    /**
     * 解析实际有效的看图端点；若勾选 DeepSeek 复用，则自动查找当前或任意已配的 DeepSeek Key 并切到 deepseek-flash。
     */
    fun resolve(
        cfg: VisionConfig,
        presets: List<ModelPreset>,
        currentMain: ModelPreset?
    ): EffectiveVisionEndpoint? {
        return when (cfg.kind) {
            VisionProviderKind.OCR_ONLY -> null
            VisionProviderKind.DEEPSEEK_REUSE -> {
                val dsPreset = when {
                    currentMain != null && isDeepSeekPreset(currentMain) && currentMain.apiKey.isNotBlank() -> currentMain
                    else -> presets.firstOrNull { isDeepSeekPreset(it) && it.apiKey.isNotBlank() }
                }
                val key = dsPreset?.apiKey?.takeIf { it.isNotBlank() }
                    ?: cfg.apiKey.takeIf { it.isNotBlank() }
                    ?: return null
                val base = cfg.baseUrl.ifBlank { DEEPSEEK_VISION_BASE }
                val model = cfg.model.ifBlank { DEEPSEEK_VISION_MODEL }
                EffectiveVisionEndpoint(base, key, model)
            }
            VisionProviderKind.ZHIPU_FREE,
            VisionProviderKind.SILICONFLOW,
            VisionProviderKind.CUSTOM -> {
                val t = templates().firstOrNull { it.kind == cfg.kind }
                val base = cfg.baseUrl.ifBlank { t?.defaultBaseUrl.orEmpty() }.trim()
                val model = cfg.model.ifBlank { t?.defaultModel.orEmpty() }.trim()
                val key = cfg.apiKey.trim()
                if (base.isBlank() || model.isBlank() || key.isBlank()) null
                else EffectiveVisionEndpoint(base, key, model)
            }
        }
    }

    private fun isDeepSeekPreset(p: ModelPreset): Boolean =
        p.id.contains("deepseek", ignoreCase = true) || p.baseUrl.contains("api.deepseek.com", ignoreCase = true)
}
