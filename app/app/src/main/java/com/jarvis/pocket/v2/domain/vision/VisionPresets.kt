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

    const val ZHIPU_VISION_BASE = "https://open.bigmodel.cn/api/paas/v4"
    const val ZHIPU_VISION_MODEL = "glm-4v-flash"

    const val QWEN_VISION_BASE = "https://dashscope.aliyuncs.com/compatible-mode/v1"
    const val QWEN_VISION_MODEL = "qwen-vl-plus"

    const val SILICONFLOW_VISION_BASE = "https://api.siliconflow.cn/v1"
    const val SILICONFLOW_VISION_MODEL = "Qwen/Qwen2.5-VL-72B-Instruct"

    fun templates(): List<VisionPresetTemplate> = listOf(
        VisionPresetTemplate(
            kind = VisionProviderKind.OCR_ONLY,
            title = "仅本地离线 OCR（推荐默认）",
            subtitle = "零报错零额外 Key，适合截图与图文",
            defaultBaseUrl = "",
            defaultModel = "",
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
            kind = VisionProviderKind.QWEN_VL,
            title = "通义千问视觉",
            subtitle = "qwen-vl-plus · 国内直连",
            defaultBaseUrl = QWEN_VISION_BASE,
            defaultModel = QWEN_VISION_MODEL,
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
        )
    )

    fun defaultModelPresets(): List<ModelPreset> = listOf(
        ModelPreset("deepseek", "DeepSeek", "https://api.deepseek.com/v1", "", "deepseek-chat"),
        ModelPreset("zhipu", "智谱 GLM-4-Flash (免费)", "https://open.bigmodel.cn/api/paas/v4", "", "glm-4-flash"),
        ModelPreset("siliconflow", "硅基流动", "https://api.siliconflow.cn/v1", "", "deepseek-ai/DeepSeek-V3"),
        ModelPreset("openrouter", "OpenRouter", "https://openrouter.ai/api/v1", "", "openai/gpt-4o-mini"),
        ModelPreset("moonshot", "Kimi", "https://api.moonshot.cn/v1", "", "moonshot-v1-8k"),
        ModelPreset("qwen", "通义千问", "https://dashscope.aliyuncs.com/compatible-mode/v1", "", "qwen-plus"),
        ModelPreset("ollama", "本机 Ollama", "http://192.168.1.8:11434/v1", "ollama", "qwen2.5:7b")
    )

    /**
     * 解析实际有效的看图端点；默认 OCR_ONLY 返回 null，仅在用户配置有效视觉模型时走多模态。
     */
    fun resolve(
        cfg: VisionConfig,
        @Suppress("UNUSED_PARAMETER") presets: List<ModelPreset>,
        @Suppress("UNUSED_PARAMETER") currentMain: ModelPreset?
    ): EffectiveVisionEndpoint? {
        return when (cfg.kind) {
            VisionProviderKind.OCR_ONLY -> null
            VisionProviderKind.ZHIPU_FREE,
            VisionProviderKind.QWEN_VL,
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
}
