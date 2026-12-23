package com.jarvis.pocket.v2.domain.model

import com.jarvis.pocket.v2.domain.scoring.TierTone
import org.json.JSONObject

data class ModelPreset(
    val id: String,
    val name: String,
    val baseUrl: String,
    val apiKey: String,
    val model: String
) {
    val isReady: Boolean
        get() = baseUrl.isNotBlank() && (apiKey.isNotBlank() || baseUrl.contains("127.0.0.1") || baseUrl.contains("localhost") || baseUrl.contains("192.168."))
}

enum class VisionProviderKind(val label: String, val badge: String) {
    OCR_ONLY("仅本地离线 OCR", "零网络 · ML Kit"),
    ZHIPU_FREE("智谱免费看图", "免费 · glm-4v-flash"),
    QWEN_VL("通义千问视觉", "qwen-vl-plus"),
    SILICONFLOW("硅基流动视觉", "Qwen2.5-VL"),
    CUSTOM("自定义 OpenAI 视觉", "兼容 /chat/completions")
}

enum class UnifiedProviderKind(val label: String, val badge: String) {
    NONE("独立混搭", "按能力分别配置免费接口"),
    ZHIPU("智谱 BigModel", "国内直连 · 免费文字 + 免费看图 + 联网"),
    QWEN("通义千问 DashScope", "国内直连 · 文字 + 看图 + 联网 + 音频"),
    SILICONFLOW("硅基流动 SiliconFlow", "国内直连 · 文字 + 视觉 + 免费 B站语音")
}

data class UnifiedProviderConfig(
    val kind: UnifiedProviderKind = UnifiedProviderKind.NONE,
    val apiKey: String = "",
    val textModel: String = "",
    val visionModel: String = ""
) {
    val isReady: Boolean
        get() = kind != UnifiedProviderKind.NONE && apiKey.isNotBlank()
}

data class VisionConfig(
    val kind: VisionProviderKind = VisionProviderKind.OCR_ONLY,
    val baseUrl: String = "",
    val apiKey: String = "",
    val model: String = ""
)

data class EffectiveVisionEndpoint(
    val baseUrl: String,
    val apiKey: String,
    val model: String
)

enum class OrbAppearance(val label: String) {
    MINIMAL_ORB("极简悬浮球"),
    FISH_MASCOT("大肥鱼复古皮肤")
}

enum class ScrollDepthPreset(
    val label: String,
    val summary: String,
    val ecommerceMax: Int,
    val browserMax: Int,
    val zhihuMax: Int
) {
    COMPACT("精简", "购物 8 · 浏览 10 · 知乎 12 屏", 8, 10, 12),
    STANDARD("标准", "购物 12 · 浏览 15 · 知乎 18 屏", 12, 15, 18),
    DEEP("深度", "购物 20 · 浏览 25 · 知乎 28 屏", 20, 25, 28)
}

enum class NoteSyncMode(val label: String) {
    NONE("未配置"),
    OBSIDIAN("Obsidian"),
    FLOMO("Flomo"),
    WEBHOOK("Webhook")
}

data class NoteSyncConfig(
    val mode: NoteSyncMode = NoteSyncMode.NONE,
    val obsidianVault: String = "",
    val obsidianFolder: String = "棱镜",
    val flomoUrl: String = "",
    val webhookUrl: String = "",
    val webhookToken: String = "",
    val autoHigh: Boolean = false
) {
    val isReady: Boolean
        get() = when (mode) {
            NoteSyncMode.NONE -> false
            NoteSyncMode.OBSIDIAN -> obsidianVault.isNotBlank()
            NoteSyncMode.FLOMO -> flomoUrl.startsWith("http")
            NoteSyncMode.WEBHOOK -> webhookUrl.startsWith("http")
        }
}

data class Skill(
    val id: String,
    val name: String,
    val desc: String = "",
    val enabled: Boolean = false,
    val maxChars: Int = 12000,
    val systemPrompt: String,
    val userTemplate: String = "来源：{{app}}\n标题：{{title}}\n正文：\n{{text}}",
    val model: String = "",
    val maxTokens: Int = 1800,
    val temperature: Double = 0.0,
    val allowScoring: Boolean = true
)

enum class VideoAudioMode(val label: String, val badge: String) {
    SUBTITLE_DEEPSEEK("字幕优先 · DeepSeek", "免费抽字幕/简介交 DeepSeek 分析"),
    GEMINI_DIRECT("Gemini 音视频直传", "YouTube 链接直传 · gemini-2.5-flash"),
    SILICONFLOW_ASR("硅基流动语音转写", "B站音频转文字后交 DeepSeek"),
    QWEN_OMNI("通义千问 Omni", "B站音频理解 · qwen-omni-turbo")
}

data class VideoParseConfig(
    val mode: VideoAudioMode = VideoAudioMode.SUBTITLE_DEEPSEEK,
    val baseUrl: String = "",
    val apiKey: String = "",
    val model: String = ""
) {
    val isReady: Boolean
        get() = mode == VideoAudioMode.SUBTITLE_DEEPSEEK || apiKey.isNotBlank()
}

data class ArchiveItem(
    val id: Long,
    val appName: String,
    val title: String,
    val url: String,
    val canonicalUrl: String,
    val cleanText: String,
    val rawText: String,
    val formattedText: String = "",
    val contentHash: String,
    val source: String,
    val mediaPaths: List<String> = emptyList(),
    val author: String = "",
    val fav: Boolean = false,
    val createdAt: Long = 0L,
    val latestOneLine: String = "",
    val latestTotal: Int = -1,
    val latestGrade: String = "",
    val latestTone: TierTone? = null,
    val latestFlags: List<String> = emptyList(),
    val latestCategory: String = ""
)

data class LlmUsage(
    val promptTokens: Int = 0,
    val completionTokens: Int = 0,
    val totalTokens: Int = 0
) {
    operator fun plus(other: LlmUsage): LlmUsage = LlmUsage(
        promptTokens = promptTokens + other.promptTokens,
        completionTokens = completionTokens + other.completionTokens,
        totalTokens = totalTokens + other.totalTokens
    )
}

data class AnalysisRecord(
    val id: Long,
    val itemId: Long,
    val skillId: String,
    val rubricId: String,
    val total: Int,
    val grade: String,
    val tierTone: TierTone,
    val dimensionScores: Map<String, Int>,
    val flags: List<String>,
    val card: JSONObject,
    val model: String,
    val createdAt: Long
)

data class DuplicateHit(
    val itemId: Long,
    val createdAt: Long,
    val agoMs: Long,
    val title: String,
    val summary: String,
    val matchedByUrl: Boolean
)

data class RadarRow(
    val key: String,
    val appName: String,
    val count: Int,
    val scoredCount: Int,
    val avgScore: Int,
    val excellentCount: Int,
    val lowCount: Int,
    val topFlag: String
)

data class AutomationConfig(
    val autopilotEnabled: Boolean = false,
    val autoOrbOnLaunch: Boolean = true,
    val autoReadOnLaunch: Boolean = false,
    val autoSelectSkill: Boolean = false,
    val autoSelectRubric: Boolean = false,
    val autoFactCheck: Boolean = false
)

data class ReadAppRule(
    val pkg: String,
    val name: String,
    val isImageApp: Boolean,
    val defaultEnabled: Boolean,
    val note: String = "",
    val singleShotImage: Boolean = false,
    val isEcommerce: Boolean = false,
    val isBrowser: Boolean = false,
    val aliasPkgs: List<String> = emptyList()
)

object ReadWhitelistDefaults {
    val RULES: List<ReadAppRule> = listOf(
        ReadAppRule("com.zhihu.android", "知乎", isImageApp = false, defaultEnabled = true),
        ReadAppRule("com.tencent.mm", "微信公众号", isImageApp = false, defaultEnabled = true, note = "仅文章页"),
        ReadAppRule("com.xingin.xhs", "小红书", isImageApp = true, defaultEnabled = true, note = "图文"),
        ReadAppRule("com.sina.weibo", "微博", isImageApp = true, defaultEnabled = true, note = "图文", aliasPkgs = listOf("com.tencent.weibo")),
        ReadAppRule("com.twitter.android", "X", isImageApp = false, defaultEnabled = true),
        ReadAppRule("com.google.android.youtube", "YouTube", isImageApp = false, defaultEnabled = true),
        ReadAppRule("tv.danmaku.bili", "B站", isImageApp = true, defaultEnabled = false, note = "视频防连拍"),
        ReadAppRule("com.ss.android.ugc.aweme", "抖音", isImageApp = true, defaultEnabled = false, note = "视频防连拍"),
        ReadAppRule(
            pkg = "com.android.chrome",
            name = "浏览器",
            isImageApp = false,
            defaultEnabled = false,
            note = "自动读全文 · Chrome/Edge/夸克等",
            isBrowser = true,
            aliasPkgs = listOf(
                "com.microsoft.emmx",
                "org.mozilla.firefox",
                "mark.via",
                "mark.via.gp",
                "com.quark.browser",
                "com.UCMobile",
                "com.brave.browser",
                "com.sec.android.app.sbrowser",
                "com.vivo.browser",
                "com.huawei.browser",
                "com.android.browser",
                "com.heytap.browser",
                "com.coloros.browser",
                "com.opera.browser",
                "com.tencent.mtt",
                "com.kiwibrowser.browser",
                "org.chromium.chrome",
                "com.duckduckgo.mobile.android"
            )
        ),
        ReadAppRule("com.taobao.taobao", "淘宝", isImageApp = false, defaultEnabled = false, note = "多屏图文 · 屏蔽订单支付", singleShotImage = true, isEcommerce = true),
        ReadAppRule("com.jingdong.app.mall", "京东", isImageApp = false, defaultEnabled = false, note = "多屏图文 · 屏蔽订单支付", singleShotImage = true, isEcommerce = true),
        ReadAppRule("com.xunmeng.pinduoduo", "拼多多", isImageApp = false, defaultEnabled = false, note = "多屏图文 · 屏蔽订单支付", singleShotImage = true, isEcommerce = true),
        ReadAppRule("com.shizhuang.duapp", "得物", isImageApp = false, defaultEnabled = false, note = "多屏图文 · 屏蔽订单支付", singleShotImage = true, isEcommerce = true),
        ReadAppRule("com.iherb", "iHerb", isImageApp = false, defaultEnabled = false, note = "多屏图文 · 屏蔽订单支付", singleShotImage = true, isEcommerce = true),
        ReadAppRule(
            pkg = "com.amazon.mShop.android.shopping",
            name = "亚马逊",
            isImageApp = false,
            defaultEnabled = false,
            note = "多屏图文 · 屏蔽订单支付",
            singleShotImage = true,
            isEcommerce = true,
            aliasPkgs = listOf("cn.amazon.mShop.android")
        )
    )

    fun normalizePkg(pkg: String): String {
        val hit = RULES.firstOrNull { it.pkg == pkg || pkg in it.aliasPkgs }
        return hit?.pkg ?: pkg
    }

    fun ruleOf(pkg: String): ReadAppRule? {
        val norm = normalizePkg(pkg)
        return RULES.firstOrNull { it.pkg == norm }
    }

    fun isKnown(pkg: String): Boolean = ruleOf(pkg) != null

    fun nameOf(pkg: String): String = ruleOf(pkg)?.name.orEmpty()

    fun isImageApp(pkg: String): Boolean = ruleOf(pkg)?.isImageApp ?: false

    fun isSingleShotImageApp(pkg: String): Boolean = ruleOf(pkg)?.singleShotImage ?: false

    fun isEcommerceApp(pkg: String): Boolean = ruleOf(pkg)?.isEcommerce ?: false

    fun isBrowserApp(pkg: String): Boolean = ruleOf(pkg)?.isBrowser ?: false

    fun defaultEnabledMap(): Map<String, Boolean> =
        RULES.associate { it.pkg to it.defaultEnabled }
}

data class AnalyzeResult(
    val itemId: Long,
    val skillId: String,
    val skillName: String,
    val oneLine: String,
    val total: Int,
    val grade: String,
    val tierTone: TierTone,
    val flags: List<String>,
    val card: JSONObject,
    val isLocalFallback: Boolean,
    val error: String? = null,
    val reusedFromDedupe: Boolean = false,
    val duplicateHit: DuplicateHit? = null,
    val routedCategory: String = "",
    val rubricName: String = ""
)

object JsonExtractor {
    fun extract(raw: String): JSONObject? {
        var s = raw.trim()
        if (s.startsWith("```")) {
            s = s.removePrefix("```json").removePrefix("```").trim()
            if (s.endsWith("```")) s = s.dropLast(3).trim()
        }
        val start = s.indexOf('{')
        val end = s.lastIndexOf('}')
        if (start < 0 || end <= start) return null
        var depth = 0
        var inStr = false
        var esc = false
        for (i in start until s.length) {
            val ch = s[i]
            if (inStr) {
                if (esc) esc = false
                else if (ch == '\\') esc = true
                else if (ch == '"') inStr = false
            } else {
                when (ch) {
                    '"' -> inStr = true
                    '{' -> depth++
                    '}' -> {
                        depth--
                        if (depth == 0) {
                            return try {
                                JSONObject(s.substring(start, i + 1))
                            } catch (_: Exception) {
                                null
                            }
                        }
                    }
                }
            }
        }
        return null
    }
}
