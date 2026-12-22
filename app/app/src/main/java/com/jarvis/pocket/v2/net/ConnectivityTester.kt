package com.jarvis.pocket.v2.net

import android.content.Context
import android.content.Intent
import android.net.Uri
import com.jarvis.pocket.v2.domain.model.ModelPreset
import com.jarvis.pocket.v2.domain.model.NoteSyncConfig
import com.jarvis.pocket.v2.domain.model.NoteSyncMode
import com.jarvis.pocket.v2.domain.model.UnifiedProviderConfig
import com.jarvis.pocket.v2.domain.model.UnifiedProviderKind
import com.jarvis.pocket.v2.domain.model.VideoAudioMode
import com.jarvis.pocket.v2.domain.model.VideoParseConfig
import com.jarvis.pocket.v2.domain.model.VisionConfig
import com.jarvis.pocket.v2.domain.model.VisionProviderKind
import com.jarvis.pocket.v2.domain.net.LlmErrorClassifier
import com.jarvis.pocket.v2.domain.net.UrlGuard
import com.jarvis.pocket.v2.domain.verify.SearchConfig
import com.jarvis.pocket.v2.domain.verify.SearchProviderKind
import com.jarvis.pocket.v2.domain.vision.CapabilityResolver
import com.jarvis.pocket.v2.domain.vision.VisionPresets
import java.net.HttpURLConnection
import java.net.URL

data class ProbeResult(
    val ok: Boolean,
    val summary: String
)

object ConnectivityTester {

    fun testUnified(cfg: UnifiedProviderConfig): ProbeResult {
        if (cfg.kind == UnifiedProviderKind.NONE) {
            return ProbeResult(true, "当前为独立混搭模式")
        }
        if (!cfg.isReady) {
            return ProbeResult(false, "请先填写 API Key")
        }
        val derived = CapabilityResolver.resolveMainPreset(cfg, ModelPreset("fallback", "", "", "", ""))
        return testMainModel(derived)
    }

    fun testMainModel(preset: ModelPreset): ProbeResult {
        if (!preset.isReady) return ProbeResult(false, "请先填写 Base URL 与 API Key")
        val t0 = System.currentTimeMillis()
        return try {
            LlmClient.chat(
                baseUrl = preset.baseUrl.trim(),
                apiKey = preset.apiKey.trim(),
                model = preset.model.trim(),
                system = "只回复一个 JSON 对象：{\"ok\":true}",
                user = "ping",
                maxTokens = 16,
                temperature = 0.0
            )
            val ms = System.currentTimeMillis() - t0
            ProbeResult(true, "连接正常 · ${ms}ms")
        } catch (e: Exception) {
            ProbeResult(false, LlmErrorClassifier.humanMessage(e.message ?: "连接失败", retryable = false))
        }
    }

    fun testVision(cfg: VisionConfig): ProbeResult {
        if (cfg.kind == VisionProviderKind.OCR_ONLY) {
            return ProbeResult(true, "本地离线 OCR 就绪（零网络消耗）")
        }
        val ep = VisionPresets.resolve(cfg, emptyList(), null)
            ?: return ProbeResult(false, "请先填写完整的 Base URL、Model 与 API Key")
        val t0 = System.currentTimeMillis()
        return try {
            LlmClient.chat(
                baseUrl = ep.baseUrl,
                apiKey = ep.apiKey,
                model = ep.model,
                system = "只回复 {\"ok\":true}",
                user = "ping",
                maxTokens = 16,
                temperature = 0.0
            )
            val ms = System.currentTimeMillis() - t0
            ProbeResult(true, "视觉端点正常 · ${ms}ms")
        } catch (e: Exception) {
            ProbeResult(false, LlmErrorClassifier.humanMessage(e.message ?: "视觉测试失败", retryable = false))
        }
    }

    fun testSearch(cfg: SearchConfig): ProbeResult {
        if (cfg.kind == SearchProviderKind.NONE) {
            return ProbeResult(true, "离线常识体检模式就绪（无需额外 Key）")
        }
        if (!cfg.isReady) return ProbeResult(false, "请先填写 API Key（自定义模式还需 URL）")
        val t0 = System.currentTimeMillis()
        return try {
            val hits = WebSearchClient.search("地球平均半径", cfg)
            val ms = System.currentTimeMillis() - t0
            if (hits.isNotEmpty()) ProbeResult(true, "联网正常 · ${hits.size} 条结果 · ${ms}ms")
            else ProbeResult(false, "接口未返回有效结果，请核对 Key 或额度")
        } catch (e: Exception) {
            ProbeResult(false, "联网失败：${e.message?.take(48) ?: "未知错误"}")
        }
    }

    fun testVideo(cfg: VideoParseConfig): ProbeResult {
        if (cfg.mode == VideoAudioMode.SUBTITLE_DEEPSEEK) {
            return ProbeResult(true, "字幕优先模式就绪（免额外 Key）")
        }
        if (cfg.apiKey.isBlank()) return ProbeResult(false, "请先填写 API Key")
        val probeUrl = when (cfg.mode) {
            VideoAudioMode.GEMINI_DIRECT -> {
                val base = cfg.baseUrl.trim().ifBlank { "https://generativelanguage.googleapis.com" }.trimEnd('/')
                "$base/v1beta/models"
            }
            VideoAudioMode.SILICONFLOW_ASR -> {
                val base = cfg.baseUrl.trim().ifBlank { "https://api.siliconflow.cn/v1" }.trimEnd('/')
                "$base/models"
            }
            VideoAudioMode.QWEN_OMNI -> {
                val base = cfg.baseUrl.trim().ifBlank { "https://dashscope.aliyuncs.com/compatible-mode/v1" }.trimEnd('/')
                "$base/models"
            }
            VideoAudioMode.SUBTITLE_DEEPSEEK -> return ProbeResult(true, "字幕优先模式就绪")
        }
        UrlGuard.validateCredentialUrl(probeUrl)?.let { return ProbeResult(false, it) }
        val t0 = System.currentTimeMillis()
        return try {
            val conn = URL(probeUrl).openConnection() as HttpURLConnection
            try {
                conn.requestMethod = "GET"
                conn.connectTimeout = 7000
                conn.readTimeout = 9000
                if (cfg.mode == VideoAudioMode.GEMINI_DIRECT) {
                    conn.setRequestProperty("x-goog-api-key", cfg.apiKey.trim())
                } else {
                    conn.setRequestProperty("Authorization", "Bearer ${cfg.apiKey.trim()}")
                }
                val code = conn.responseCode
                val ms = System.currentTimeMillis() - t0
                when (code) {
                    in 200..299 -> ProbeResult(true, "鉴权与网络正常 · ${ms}ms")
                    401, 403 -> ProbeResult(false, "API Key 无效或无权限 (HTTP $code)")
                    else -> ProbeResult(false, "端点返回 HTTP $code")
                }
            } finally {
                conn.disconnect()
            }
        } catch (e: Exception) {
            ProbeResult(false, "连接失败：${e.message?.take(48) ?: "网络异常"}")
        }
    }

    fun testNoteSync(ctx: Context, cfg: NoteSyncConfig): ProbeResult {
        return when (cfg.mode) {
            NoteSyncMode.NONE -> ProbeResult(true, "未启用笔记联动")
            NoteSyncMode.OBSIDIAN -> {
                if (cfg.obsidianVault.isBlank()) return ProbeResult(false, "请先填写 Vault 名称")
                val intent = Intent(Intent.ACTION_VIEW, Uri.parse("obsidian://open"))
                val ok = intent.resolveActivity(ctx.packageManager) != null
                if (ok) ProbeResult(true, "已检测到 Obsidian 应用")
                else ProbeResult(false, "未检测到 Obsidian 应用")
            }
            NoteSyncMode.FLOMO -> {
                UrlGuard.validateCredentialUrl(cfg.flomoUrl.trim())?.let { return ProbeResult(false, it) }
                headOrOptionsCheck(cfg.flomoUrl.trim(), "")
            }
            NoteSyncMode.WEBHOOK -> {
                UrlGuard.validateCredentialUrl(cfg.webhookUrl.trim())?.let { return ProbeResult(false, it) }
                headOrOptionsCheck(cfg.webhookUrl.trim(), cfg.webhookToken.trim())
            }
        }
    }

    private fun headOrOptionsCheck(url: String, token: String): ProbeResult {
        val t0 = System.currentTimeMillis()
        return try {
            val conn = URL(url).openConnection() as HttpURLConnection
            try {
                conn.requestMethod = "HEAD"
                conn.connectTimeout = 6000
                conn.readTimeout = 8000
                if (token.isNotBlank()) conn.setRequestProperty("Authorization", "Bearer $token")
                val code = conn.responseCode
                val ms = System.currentTimeMillis() - t0
                if (code in 200..405) ProbeResult(true, "端点可达 (HTTP $code) · ${ms}ms")
                else ProbeResult(false, "端点异常 (HTTP $code)")
            } finally {
                conn.disconnect()
            }
        } catch (e: Exception) {
            ProbeResult(false, "不可达：${e.message?.take(48) ?: "网络错误"}")
        }
    }
}
