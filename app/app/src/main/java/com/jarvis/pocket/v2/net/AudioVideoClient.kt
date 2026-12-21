package com.jarvis.pocket.v2.net

import android.util.Base64
import com.jarvis.pocket.v2.domain.model.VideoParseConfig
import com.jarvis.pocket.v2.domain.net.UrlGuard
import com.jarvis.pocket.v2.util.Logx
import org.json.JSONArray
import org.json.JSONObject
import java.io.ByteArrayOutputStream
import java.io.DataOutputStream
import java.io.File
import java.net.HttpURLConnection
import java.net.URL
import java.util.UUID

/**
 * 可选的无字幕音视频多模态/语音转写客户端：
 * - Gemini：YouTube 公开链接直传（无需下载视频）
 * - SiliconFlow ASR：B站音频流转写为逐字稿（SenseVoiceSmall）
 * - Qwen Omni：B站音频流 Base64 理解
 */
object AudioVideoClient {

    private const val MAX_ASR_BYTES = 12 * 1024 * 1024
    private const val MAX_OMNI_BYTES = 8 * 1024 * 1024
    private const val UA_DESKTOP =
        "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/126.0.0.0 Safari/537.36"

    fun transcribeYouTubeWithGemini(youtubeUrl: String, cfg: VideoParseConfig): String {
        if (cfg.apiKey.isBlank() || youtubeUrl.isBlank()) return ""
        val model = cfg.model.trim().ifBlank { "gemini-2.5-flash" }
        val base = cfg.baseUrl.trim().ifBlank { "https://generativelanguage.googleapis.com" }.trimEnd('/')
        val endpoint = "$base/v1beta/models/$model:generateContent"
        return try {
            val parts = JSONArray()
                .put(
                    JSONObject().put(
                        "fileData",
                        JSONObject().put("fileUri", youtubeUrl.trim())
                    )
                )
                .put(
                    JSONObject().put(
                        "text",
                        "请完整提取这段视频的中文口播要点与关键逐字论据，剔除口癖与寒暄，按逻辑分段输出纯文本。"
                    )
                )
            val body = JSONObject()
                .put("contents", JSONArray().put(JSONObject().put("parts", parts)))
                .put("generationConfig", JSONObject().put("temperature", 0.0).put("maxOutputTokens", 2400))
                .toString()
            val resp = postJson(
                endpoint,
                body,
                bearer = null,
                readTimeoutMs = 45000,
                extraHeaders = mapOf("x-goog-api-key" to cfg.apiKey.trim())
            ) ?: return ""
            val candidates = JSONObject(resp).optJSONArray("candidates") ?: return ""
            val outParts = candidates.optJSONObject(0)
                ?.optJSONObject("content")
                ?.optJSONArray("parts") ?: return ""
            buildString {
                for (i in 0 until outParts.length()) {
                    val t = outParts.optJSONObject(i)?.optString("text").orEmpty()
                    if (t.isNotBlank()) append(t).append('\n')
                }
            }.trim()
        } catch (e: Exception) {
            Logx.i("gemini youtube parse failed: ${e.message}")
            ""
        }
    }

    fun transcribeAudioUrlWithSiliconFlow(
        audioUrl: String,
        referer: String,
        cookie: String,
        cfg: VideoParseConfig
    ): String {
        if (cfg.apiKey.isBlank() || audioUrl.isBlank()) return ""
        val model = cfg.model.trim().ifBlank { "FunAudioLLM/SenseVoiceSmall" }
        val base = cfg.baseUrl.trim().ifBlank { "https://api.siliconflow.cn/v1" }.trimEnd('/')
        val endpoint = "$base/audio/transcriptions"
        var tmpFile: File? = null
        return try {
            val bytes = downloadAudio(audioUrl, referer, cookie, MAX_ASR_BYTES) ?: return ""
            tmpFile = File.createTempFile("prism_asr_", ".m4a")
            tmpFile.writeBytes(bytes)
            postMultipartAudio(endpoint, cfg.apiKey.trim(), model, tmpFile)
        } catch (e: Exception) {
            Logx.i("siliconflow asr failed: ${e.message}")
            ""
        } finally {
            runCatching { tmpFile?.delete() }
        }
    }

    fun transcribeAudioUrlWithQwenOmni(
        audioUrl: String,
        referer: String,
        cookie: String,
        cfg: VideoParseConfig
    ): String {
        if (cfg.apiKey.isBlank() || audioUrl.isBlank()) return ""
        val model = cfg.model.trim().ifBlank { "qwen-omni-turbo" }
        val base = cfg.baseUrl.trim().ifBlank { "https://dashscope.aliyuncs.com/compatible-mode/v1" }.trimEnd('/')
        val endpoint = "$base/chat/completions"
        return try {
            val bytes = downloadAudio(audioUrl, referer, cookie, MAX_OMNI_BYTES) ?: return ""
            val b64 = Base64.encodeToString(bytes, Base64.NO_WRAP)
            val parts = JSONArray()
                .put(
                    JSONObject()
                        .put("type", "input_audio")
                        .put(
                            "input_audio",
                            JSONObject()
                                .put("data", "data:audio/mp4;base64,$b64")
                                .put("format", "mp4")
                        )
                )
                .put(
                    JSONObject()
                        .put("type", "text")
                        .put("text", "请将这段音频转写为干净通顺的中文逐字稿，保留核心论点与数据，去除口癖。")
                )
            val body = JSONObject()
                .put("model", model)
                .put(
                    "messages",
                    JSONArray().put(JSONObject().put("role", "user").put("content", parts))
                )
                .put("temperature", 0.0)
                .put("max_tokens", 2400)
                .toString()
            val resp = postJson(endpoint, body, cfg.apiKey.trim(), readTimeoutMs = 45000) ?: return ""
            JSONObject(resp).optJSONArray("choices")?.optJSONObject(0)
                ?.optJSONObject("message")?.optString("content").orEmpty().trim()
        } catch (e: Exception) {
            Logx.i("qwen omni audio failed: ${e.message}")
            ""
        }
    }

    private fun downloadAudio(url: String, referer: String, cookie: String, maxBytes: Int): ByteArray? {
        val conn = URL(url).openConnection() as HttpURLConnection
        return try {
            conn.instanceFollowRedirects = true
            conn.connectTimeout = 8000
            conn.readTimeout = 25000
            conn.setRequestProperty("User-Agent", UA_DESKTOP)
            if (referer.isNotBlank()) conn.setRequestProperty("Referer", referer)
            if (cookie.isNotBlank()) conn.setRequestProperty("Cookie", cookie)
            if (conn.responseCode !in 200..299) {
                Logx.i("audio download HTTP ${conn.responseCode}")
                return null
            }
            val len = conn.contentLengthLong
            if (len > maxBytes) {
                Logx.i("audio too large ($len > $maxBytes), skipping download")
                return null
            }
            val bos = ByteArrayOutputStream()
            val buf = ByteArray(16 * 1024)
            conn.inputStream.use { input ->
                var total = 0
                while (true) {
                    val n = input.read(buf)
                    if (n <= 0) break
                    total += n
                    if (total > maxBytes) {
                        Logx.i("audio stream exceeded $maxBytes bytes, aborting")
                        return null
                    }
                    bos.write(buf, 0, n)
                }
            }
            bos.toByteArray().takeIf { it.isNotEmpty() }
        } finally {
            conn.disconnect()
        }
    }

    private fun postJson(
        endpoint: String,
        body: String,
        bearer: String?,
        readTimeoutMs: Int = 25000,
        extraHeaders: Map<String, String> = emptyMap()
    ): String? {
        if (!bearer.isNullOrBlank() || extraHeaders.isNotEmpty()) {
            UrlGuard.validateCredentialUrl(endpoint)?.let { err ->
                Logx.i("audio/video API blocked unsafe url: $err")
                return null
            }
        }
        val conn = URL(endpoint).openConnection() as HttpURLConnection
        return try {
            conn.requestMethod = "POST"
            conn.connectTimeout = 8000
            conn.readTimeout = readTimeoutMs
            conn.doOutput = true
            conn.setRequestProperty("Content-Type", "application/json; charset=utf-8")
            if (!bearer.isNullOrBlank()) conn.setRequestProperty("Authorization", "Bearer $bearer")
            extraHeaders.forEach { (k, v) -> if (v.isNotBlank()) conn.setRequestProperty(k, v) }
            conn.outputStream.use { it.write(body.toByteArray(Charsets.UTF_8)) }
            if (conn.responseCode !in 200..299) {
                Logx.i("audio/video API HTTP ${conn.responseCode}")
                return null
            }
            conn.inputStream.bufferedReader(Charsets.UTF_8).use { it.readText() }
        } finally {
            conn.disconnect()
        }
    }

    private fun postMultipartAudio(endpoint: String, apiKey: String, model: String, file: File): String {
        UrlGuard.validateCredentialUrl(endpoint)?.let { err ->
            Logx.i("ASR API blocked unsafe url: $err")
            return ""
        }
        val boundary = "----PrismBoundary${UUID.randomUUID().toString().replace("-", "")}"
        val crlf = "\r\n"
        val conn = URL(endpoint).openConnection() as HttpURLConnection
        return try {
            conn.requestMethod = "POST"
            conn.connectTimeout = 8000
            conn.readTimeout = 45000
            conn.doOutput = true
            conn.setRequestProperty("Authorization", "Bearer $apiKey")
            conn.setRequestProperty("Content-Type", "multipart/form-data; boundary=$boundary")
            DataOutputStream(conn.outputStream).use { out ->
                out.writeBytes("--$boundary$crlf")
                out.writeBytes("Content-Disposition: form-data; name=\"model\"$crlf$crlf")
                out.writeBytes("$model$crlf")
                out.writeBytes("--$boundary$crlf")
                out.writeBytes("Content-Disposition: form-data; name=\"file\"; filename=\"audio.m4a\"$crlf")
                out.writeBytes("Content-Type: audio/mp4$crlf$crlf")
                file.inputStream().use { it.copyTo(out) }
                out.writeBytes("$crlf--$boundary--$crlf")
                out.flush()
            }
            if (conn.responseCode !in 200..299) {
                Logx.i("ASR HTTP ${conn.responseCode}")
                return ""
            }
            val resp = conn.inputStream.bufferedReader(Charsets.UTF_8).use { it.readText() }
            JSONObject(resp).optString("text").trim()
        } finally {
            conn.disconnect()
        }
    }
}
