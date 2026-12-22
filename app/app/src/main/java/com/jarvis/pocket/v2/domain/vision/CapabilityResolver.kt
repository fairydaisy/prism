package com.jarvis.pocket.v2.domain.vision

import com.jarvis.pocket.v2.domain.model.EffectiveVisionEndpoint
import com.jarvis.pocket.v2.domain.model.ModelPreset
import com.jarvis.pocket.v2.domain.model.UnifiedProviderConfig
import com.jarvis.pocket.v2.domain.model.UnifiedProviderKind
import com.jarvis.pocket.v2.domain.model.VideoAudioMode
import com.jarvis.pocket.v2.domain.model.VideoParseConfig
import com.jarvis.pocket.v2.domain.model.VisionConfig
import com.jarvis.pocket.v2.domain.verify.SearchConfig
import com.jarvis.pocket.v2.domain.verify.SearchProviderKind

/**
 * 免 VPN 国内直连统一服务商解析器（纯 Kotlin）：
 * - 当配置了统一服务商（智谱 / 通义千问 / 硅基流动）时，自动派生文字、看图、联网、视频能力；
 * - 若某项能力在「按能力独立混搭」中已单独填入有效配置，则优先使用独立覆盖项，兼顾单 Key 省心与零元混搭。
 */
object CapabilityResolver {

    const val ZHIPU_BASE = "https://open.bigmodel.cn/api/paas/v4"
    const val QWEN_BASE = "https://dashscope.aliyuncs.com/compatible-mode/v1"
    const val SILICONFLOW_BASE = "https://api.siliconflow.cn/v1"

    fun resolveMainPreset(unified: UnifiedProviderConfig, manualPreset: ModelPreset): ModelPreset {
        if (!unified.isReady) return manualPreset
        val key = unified.apiKey.trim()
        return when (unified.kind) {
            UnifiedProviderKind.NONE -> manualPreset
            UnifiedProviderKind.ZHIPU -> ModelPreset(
                id = "unified_zhipu",
                name = "智谱（统一）",
                baseUrl = ZHIPU_BASE,
                apiKey = key,
                model = unified.textModel.trim().ifBlank { "glm-4-flash" }
            )
            UnifiedProviderKind.QWEN -> ModelPreset(
                id = "unified_qwen",
                name = "通义千问（统一）",
                baseUrl = QWEN_BASE,
                apiKey = key,
                model = unified.textModel.trim().ifBlank { "qwen-plus" }
            )
            UnifiedProviderKind.SILICONFLOW -> ModelPreset(
                id = "unified_siliconflow",
                name = "硅基流动（统一）",
                baseUrl = SILICONFLOW_BASE,
                apiKey = key,
                model = unified.textModel.trim().ifBlank { "Qwen/Qwen2.5-7B-Instruct" }
            )
        }
    }

    fun resolveVision(
        unified: UnifiedProviderConfig,
        manualVision: VisionConfig,
        presets: List<ModelPreset>,
        currentMain: ModelPreset?
    ): EffectiveVisionEndpoint? {
        VisionPresets.resolve(manualVision, presets, currentMain)?.let { return it }
        if (!unified.isReady) return null
        val key = unified.apiKey.trim()
        return when (unified.kind) {
            UnifiedProviderKind.NONE -> null
            UnifiedProviderKind.ZHIPU -> EffectiveVisionEndpoint(
                baseUrl = ZHIPU_BASE,
                apiKey = key,
                model = unified.visionModel.trim().ifBlank { VisionPresets.ZHIPU_VISION_MODEL }
            )
            UnifiedProviderKind.QWEN -> EffectiveVisionEndpoint(
                baseUrl = QWEN_BASE,
                apiKey = key,
                model = unified.visionModel.trim().ifBlank { VisionPresets.QWEN_VISION_MODEL }
            )
            UnifiedProviderKind.SILICONFLOW -> EffectiveVisionEndpoint(
                baseUrl = SILICONFLOW_BASE,
                apiKey = key,
                model = unified.visionModel.trim().ifBlank { VisionPresets.SILICONFLOW_VISION_MODEL }
            )
        }
    }

    fun resolveSearch(unified: UnifiedProviderConfig, manualSearch: SearchConfig): SearchConfig {
        if (manualSearch.isReady) return manualSearch
        if (!unified.isReady) return manualSearch
        val key = unified.apiKey.trim()
        return when (unified.kind) {
            UnifiedProviderKind.NONE,
            UnifiedProviderKind.SILICONFLOW -> manualSearch
            UnifiedProviderKind.ZHIPU -> SearchConfig(
                kind = SearchProviderKind.ZHIPU_SEARCH,
                baseUrl = ZHIPU_BASE,
                apiKey = key,
                autoFactCheck = manualSearch.autoFactCheck
            )
            UnifiedProviderKind.QWEN -> SearchConfig(
                kind = SearchProviderKind.QWEN_SEARCH,
                baseUrl = QWEN_BASE,
                apiKey = key,
                autoFactCheck = manualSearch.autoFactCheck
            )
        }
    }

    fun resolveVideo(unified: UnifiedProviderConfig, manualVideo: VideoParseConfig): VideoParseConfig {
        if (manualVideo.mode != VideoAudioMode.SUBTITLE_DEEPSEEK && manualVideo.isReady) {
            return manualVideo
        }
        if (!unified.isReady) return manualVideo
        val key = unified.apiKey.trim()
        return when (unified.kind) {
            UnifiedProviderKind.NONE,
            UnifiedProviderKind.ZHIPU -> manualVideo
            UnifiedProviderKind.SILICONFLOW -> VideoParseConfig(
                mode = VideoAudioMode.SILICONFLOW_ASR,
                baseUrl = SILICONFLOW_BASE,
                apiKey = key,
                model = "FunAudioLLM/SenseVoiceSmall"
            )
            UnifiedProviderKind.QWEN -> VideoParseConfig(
                mode = VideoAudioMode.QWEN_OMNI,
                baseUrl = QWEN_BASE,
                apiKey = key,
                model = "qwen-omni-turbo"
            )
        }
    }
}
