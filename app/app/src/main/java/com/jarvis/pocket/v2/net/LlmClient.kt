package com.jarvis.pocket.v2.net

import android.util.Base64
import com.jarvis.pocket.v2.domain.model.LlmUsage
import com.jarvis.pocket.v2.domain.net.CancelToken
import com.jarvis.pocket.v2.domain.net.LlmError
import com.jarvis.pocket.v2.domain.net.LlmErrorClassifier
import com.jarvis.pocket.v2.domain.net.LlmErrorKind
import com.jarvis.pocket.v2.domain.net.UrlGuard
import com.jarvis.pocket.v2.util.ImageSampler
import com.jarvis.pocket.v2.util.Logx
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.net.HttpURLConnection
import java.net.URL

object LlmClient {

    private const val MAX_TRANSIENT_RETRIES = 2
    private val lastCallUsage = ThreadLocal<LlmUsage?>()

    fun consumeLastUsage(): LlmUsage? {
        val u = lastCallUsage.get()
        lastCallUsage.set(null)
        return u
    }

    fun chat(
        baseUrl: String,
        apiKey: String,
        model: String,
        system: String,
        user: String,
        maxTokens: Int,
        temperature: Double,
        cancelToken: CancelToken? = null
    ): String {
        var lastError: LlmError? = null
        var useJsonMode = true
        var useSeed = temperature <= 0.001
        for (attempt in 0..2) {
            cancelToken?.checkCancelled()
            try {
                return once(baseUrl, apiKey, model, system, user, maxTokens, temperature, useJsonMode, useSeed, cancelToken)
            } catch (e: LlmError) {
                lastError = e
                if (e.kind == LlmErrorKind.CANCELLED) throw e
                val msg = (e.message ?: "").lowercase()
                if (useSeed && (msg.contains("seed") || e.kind == LlmErrorKind.BAD_REQUEST)) {
                    useSeed = false
                    continue
                }
                if (useJsonMode && (e.kind == LlmErrorKind.BAD_REQUEST || msg.contains("response_format"))) {
                    useJsonMode = false
                    continue
                }
                break
            }
        }
        throw lastError ?: LlmError("请求失败")
    }

    fun chatVision(
        baseUrl: String,
        apiKey: String,
        model: String,
        system: String,
        user: String,
        mediaPaths: List<String>,
        maxTokens: Int,
        temperature: Double,
        cancelToken: CancelToken? = null
    ): String {
        cancelToken?.checkCancelled()
        val parts = JSONArray().put(JSONObject().put("type", "text").put("text", user))
        var attached = 0
        for (path in mediaPaths.take(4)) {
            val f = File(path)
            if (!f.exists()) continue
            val (bytes, mime) = ImageSampler.compressForVision(f)
            val b64 = Base64.encodeToString(bytes, Base64.NO_WRAP)
            parts.put(
                JSONObject().put("type", "image_url")
                    .put("image_url", JSONObject().put("url", "data:$mime;base64,$b64"))
            )
            attached++
        }
        if (attached == 0) throw LlmError(LlmErrorKind.PARSE, "图片文件不存在")

        val messages = JSONArray()
            .put(JSONObject().put("role", "system").put("content", system))
            .put(JSONObject().put("role", "user").put("content", parts))

        var useSeed = temperature <= 0.001
        var lastError: LlmError? = null
        for (attempt in 0..1) {
            cancelToken?.checkCancelled()
            val payload = JSONObject()
                .put("model", model)
                .put("messages", messages)
                .put("max_tokens", maxTokens)
                .put("temperature", temperature)
            if (useSeed) payload.put("seed", 42)
            try {
                return postWithRetry(baseUrl, apiKey, payload, cancelToken)
            } catch (e: LlmError) {
                lastError = e
                if (e.kind == LlmErrorKind.CANCELLED) throw e
                val msg = (e.message ?: "").lowercase()
                if (useSeed && (msg.contains("seed") || e.kind == LlmErrorKind.BAD_REQUEST)) {
                    useSeed = false
                    continue
                }
                throw e
            }
        }
        throw lastError ?: LlmError("看图请求失败")
    }

    private fun once(
        baseUrl: String,
        apiKey: String,
        model: String,
        system: String,
        user: String,
        maxTokens: Int,
        temperature: Double,
        jsonMode: Boolean,
        useSeed: Boolean,
        cancelToken: CancelToken?
    ): String {
        val sys = if (jsonMode) system + "\n\n只输出一个 json 对象，不要任何解释文字。" else system
        val payload = JSONObject()
            .put("model", model)
            .put(
                "messages",
                JSONArray()
                    .put(JSONObject().put("role", "system").put("content", sys))
                    .put(JSONObject().put("role", "user").put("content", user))
            )
            .put("max_tokens", maxTokens)
            .put("temperature", temperature)
        if (jsonMode) payload.put("response_format", JSONObject().put("type", "json_object"))
        if (useSeed) payload.put("seed", 42)
        return postWithRetry(baseUrl, apiKey, payload, cancelToken)
    }

    private fun postWithRetry(
        baseUrl: String,
        apiKey: String,
        payload: JSONObject,
        cancelToken: CancelToken?
    ): String {
        if (apiKey.isNotBlank()) {
            UrlGuard.validateCredentialUrl(baseUrl)?.let { err ->
                throw LlmError(LlmErrorKind.SECURITY, err)
            }
        }
        var lastErr: LlmError? = null
        for (attempt in 0..MAX_TRANSIENT_RETRIES) {
            cancelToken?.checkCancelled()
            try {
                return postOnce(baseUrl, apiKey, payload, cancelToken)
            } catch (e: LlmError) {
                lastErr = e
                if (e.kind == LlmErrorKind.CANCELLED) throw e
                if (attempt >= MAX_TRANSIENT_RETRIES || !LlmErrorClassifier.isRetryable(e)) throw e
                val delay = LlmErrorClassifier.backoffDelayMs(attempt, e.retryAfterMs)
                Logx.i("LLM retry #${attempt + 1} (${e.kind}) wait=${delay}ms")
                if (cancelToken != null) cancelToken.sleepCancellable(delay) else Thread.sleep(delay)
            }
        }
        throw lastErr ?: LlmError("请求失败")
    }

    private fun postOnce(
        baseUrl: String,
        apiKey: String,
        payload: JSONObject,
        cancelToken: CancelToken?
    ): String {
        val t0 = System.currentTimeMillis()
        val model = payload.optString("model")
        val endpoint = baseUrl.trimEnd('/') + "/chat/completions"
        val conn = URL(endpoint).openConnection() as HttpURLConnection
        try {
            cancelToken?.attach(conn)
            conn.requestMethod = "POST"
            conn.connectTimeout = 15000
            conn.readTimeout = 90000
            conn.doOutput = true
            conn.setRequestProperty("Content-Type", "application/json; charset=utf-8")
            if (apiKey.isNotBlank()) conn.setRequestProperty("Authorization", "Bearer $apiKey")
            conn.outputStream.use { it.write(payload.toString().toByteArray(Charsets.UTF_8)) }

            val code = try {
                conn.responseCode
            } catch (e: Exception) {
                cancelToken?.checkCancelled()
                throw LlmErrorClassifier.classifyException(e)
            }
            val stream = if (code in 200..299) conn.inputStream else conn.errorStream
            val body = stream?.bufferedReader(Charsets.UTF_8)?.use { it.readText() } ?: ""
            Logx.i("LLM $model HTTP $code in ${System.currentTimeMillis() - t0}ms")
            if (code !in 200..299) {
                throw LlmErrorClassifier.classifyHttp(code, body, conn.getHeaderField("Retry-After"))
            }
            if (body.isBlank()) throw LlmError(LlmErrorKind.PARSE, "空响应")
            return try {
                val root = JSONObject(body)
                root.optJSONObject("usage")?.let { u ->
                    val pt = u.optInt("prompt_tokens", 0)
                    val ct = u.optInt("completion_tokens", 0)
                    val tt = u.optInt("total_tokens", pt + ct)
                    lastCallUsage.set(LlmUsage(pt, ct, tt))
                } ?: lastCallUsage.set(null)
                val choices = root.getJSONArray("choices")
                choices.getJSONObject(0).getJSONObject("message").optString("content")
            } catch (_: Exception) {
                throw LlmError(LlmErrorKind.PARSE, "响应解析失败: " + body.take(180))
            }
        } finally {
            cancelToken?.detach(conn)
            runCatching { conn.disconnect() }
        }
    }
}
