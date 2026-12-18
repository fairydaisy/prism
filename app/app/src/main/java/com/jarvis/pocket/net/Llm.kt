package com.jarvis.pocket.net

import android.util.Base64
import com.jarvis.pocket.util.ImageSampler
import com.jarvis.pocket.util.Logx
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.net.HttpURLConnection
import java.net.URL

object Llm {

    private const val MAX_TRANSIENT_RETRIES = 2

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
        for (attempt in 0..1) {
            cancelToken?.checkCancelled()
            val useJsonMode = attempt == 0
            try {
                return once(baseUrl, apiKey, model, system, user, maxTokens, temperature, useJsonMode, cancelToken)
            } catch (e: LlmError) {
                lastError = e
                if (e.kind == LlmErrorKind.CANCELLED) throw e
                if (!useJsonMode) break
                val msg = e.message ?: ""
                // 有些兼容端点不支持 response_format，去掉再试一次
                if (e.kind != LlmErrorKind.BAD_REQUEST && !msg.contains("response_format")) break
            }
        }
        throw lastError ?: LlmError("请求失败")
    }

    /** 看图：OpenAI 兼容的多模态消息（上传前自动缩放并压缩，减少流量与超时）。 */
    fun chatVision(
        baseUrl: String,
        apiKey: String,
        model: String,
        system: String,
        user: String,
        imageFile: File,
        maxTokens: Int,
        temperature: Double,
        cancelToken: CancelToken? = null
    ): String {
        cancelToken?.checkCancelled()
        val origBytes = imageFile.length()
        val (bytes, mime) = try {
            ImageSampler.compressForVision(imageFile)
        } catch (e: IllegalArgumentException) {
            throw LlmError(LlmErrorKind.PARSE, e.message ?: "图片文件不在了")
        }
        Logx.i("看图压缩：${origBytes / 1024}KB → ${bytes.size / 1024}KB ($mime)")
        val b64 = Base64.encodeToString(bytes, Base64.NO_WRAP)

        val parts = JSONArray()
            .put(JSONObject().put("type", "text").put("text", user))
            .put(
                JSONObject().put("type", "image_url")
                    .put("image_url", JSONObject().put("url", "data:$mime;base64,$b64"))
            )
        val messages = JSONArray()
            .put(JSONObject().put("role", "system").put("content", system))
            .put(JSONObject().put("role", "user").put("content", parts))

        val payload = JSONObject()
            .put("model", model)
            .put("messages", messages)
            .put("max_tokens", maxTokens)
            .put("temperature", temperature)
        return postWithRetry(baseUrl, apiKey, payload, cancelToken)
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
        cancelToken: CancelToken?
    ): String {
        // DeepSeek 的 json_object 模式要求提示词里出现 "json" 字样，否则直接 400。
        // 这里统一补一句，避免每次调用都先吃一个 400 再重试。
        val sys = if (jsonMode) system + "\n\n只输出一个 json 对象，不要任何解释文字。" else system
        val payload = JSONObject()
        payload.put("model", model)
        payload.put(
            "messages",
            JSONArray()
                .put(JSONObject().put("role", "system").put("content", sys))
                .put(JSONObject().put("role", "user").put("content", user))
        )
        payload.put("max_tokens", maxTokens)
        payload.put("temperature", temperature)
        if (jsonMode) payload.put("response_format", JSONObject().put("type", "json_object"))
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
                if (attempt >= MAX_TRANSIENT_RETRIES || !LlmErrorClassifier.isRetryable(e)) {
                    throw e
                }
                val delay = LlmErrorClassifier.backoffDelayMs(attempt, e.retryAfterMs)
                Logx.i("LLM↻ 准备第 ${attempt + 1} 次退避重试 (${e.kind}) 等待=${delay}ms")
                if (cancelToken != null) {
                    cancelToken.sleepCancellable(delay)
                } else {
                    Thread.sleep(delay)
                }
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
        val chars = payload.toString().length
        Logx.i("LLM→ model=$model 体积=${chars}字 base=$baseUrl")
        val conn = URL(baseUrl.trimEnd('/') + "/chat/completions").openConnection() as HttpURLConnection
        try {
            cancelToken?.attach(conn)
            conn.requestMethod = "POST"
            conn.connectTimeout = 15000
            conn.readTimeout = 90000
            conn.doOutput = true
            conn.setRequestProperty("Content-Type", "application/json; charset=utf-8")
            conn.setRequestProperty("Authorization", "Bearer $apiKey")
            conn.outputStream.use { it.write(payload.toString().toByteArray(Charsets.UTF_8)) }

            val code = try {
                conn.responseCode
            } catch (e: Exception) {
                cancelToken?.checkCancelled()
                Logx.i("LLM✗ 连接/等待失败 $model ${System.currentTimeMillis() - t0}ms ${e.javaClass.simpleName}: ${e.message}")
                throw LlmErrorClassifier.classifyException(e)
            }
            val stream = if (code in 200..299) conn.inputStream else conn.errorStream
            val body = stream?.bufferedReader(Charsets.UTF_8)?.use { it.readText() } ?: ""
            Logx.i("LLM← HTTP $code ${System.currentTimeMillis() - t0}ms 长度=${body.length}")
            if (code !in 200..299) {
                val retryAfter = conn.getHeaderField("Retry-After")
                throw LlmErrorClassifier.classifyHttp(code, body, retryAfter)
            }
            if (body.isBlank()) throw LlmError(LlmErrorKind.PARSE, "空响应")
            return try {
                val choices = JSONObject(body).getJSONArray("choices")
                choices.getJSONObject(0).getJSONObject("message").optString("content")
            } catch (e: Exception) {
                throw LlmError(LlmErrorKind.PARSE, "响应解析失败: " + body.take(200))
            }
        } finally {
            cancelToken?.detach(conn)
            runCatching { conn.disconnect() }
        }
    }
}
