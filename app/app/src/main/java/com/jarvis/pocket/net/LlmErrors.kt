package com.jarvis.pocket.net

import java.io.IOException
import java.net.ConnectException
import java.net.HttpURLConnection
import java.net.SocketTimeoutException
import java.net.UnknownHostException
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicReference

/**
 * 纯 Kotlin LLM 错误分类、退避重试与请求取消令牌。
 * 不依赖 Android Framework，供 JVM 单测和核心编排层直接复用。
 */
enum class LlmErrorKind {
    AUTH,
    QUOTA,
    RATE_LIMIT,
    FORBIDDEN,
    NOT_FOUND,
    BAD_REQUEST,
    SERVER,
    NETWORK,
    PARSE,
    SECURITY,
    CANCELLED,
    UNKNOWN
}

class LlmError(
    val kind: LlmErrorKind,
    message: String,
    val httpCode: Int = 0,
    val retryAfterMs: Long = 0L
) : RuntimeException(message) {
    constructor(message: String) : this(LlmErrorClassifier.classifyMessage(message), message)
}

/** 可附加到活跃 [HttpURLConnection] 的取消令牌，支持立即断开网络请求和中止退避等待。 */
class CancelToken {

    private val cancelled = AtomicBoolean(false)
    private val activeConn = AtomicReference<HttpURLConnection?>(null)

    val isCancelled: Boolean get() = cancelled.get()

    fun checkCancelled() {
        if (cancelled.get()) throw LlmError(LlmErrorKind.CANCELLED, "已取消")
    }

    fun attach(conn: HttpURLConnection) {
        if (cancelled.get()) {
            runCatching { conn.disconnect() }
            throw LlmError(LlmErrorKind.CANCELLED, "已取消")
        }
        activeConn.set(conn)
        if (cancelled.get()) {
            activeConn.compareAndSet(conn, null)
            runCatching { conn.disconnect() }
            throw LlmError(LlmErrorKind.CANCELLED, "已取消")
        }
    }

    fun detach(conn: HttpURLConnection) {
        activeConn.compareAndSet(conn, null)
    }

    fun cancel() {
        cancelled.set(true)
        val conn = activeConn.getAndSet(null)
        if (conn != null) {
            runCatching { conn.disconnect() }
        }
    }

    fun sleepCancellable(delayMs: Long) {
        var remaining = delayMs
        while (remaining > 0L) {
            checkCancelled()
            val slice = minOf(remaining, 100L)
            try {
                Thread.sleep(slice)
            } catch (_: InterruptedException) {
                throw LlmError(LlmErrorKind.CANCELLED, "已取消")
            }
            remaining -= slice
        }
        checkCancelled()
    }
}

object LlmErrorClassifier {

    fun parseRetryAfterMs(header: String?): Long {
        val sec = header?.trim()?.toLongOrNull() ?: return 0L
        return if (sec > 0L) sec * 1000L else 0L
    }

    fun classifyHttp(code: Int, body: String, retryAfterHeader: String? = null): LlmError {
        val retryAfterMs = parseRetryAfterMs(retryAfterHeader)
        val kind = when {
            code == 401 -> LlmErrorKind.AUTH
            code == 402 -> LlmErrorKind.QUOTA
            code == 403 -> LlmErrorKind.FORBIDDEN
            code == 404 -> LlmErrorKind.NOT_FOUND
            code == 429 -> LlmErrorKind.RATE_LIMIT
            code == 400 || code == 422 -> LlmErrorKind.BAD_REQUEST
            code in 500..599 -> LlmErrorKind.SERVER
            else -> LlmErrorKind.UNKNOWN
        }
        val snippet = body.trim().take(240)
        val msg = if (snippet.isBlank()) "HTTP $code" else "HTTP $code $snippet"
        return LlmError(kind, msg, httpCode = code, retryAfterMs = retryAfterMs)
    }

    fun classifyException(e: Exception): LlmError {
        if (e is LlmError) return e
        val kind = when (e) {
            is SocketTimeoutException, is UnknownHostException, is ConnectException, is IOException ->
                LlmErrorKind.NETWORK
            else -> classifyMessage(e.message ?: e.javaClass.simpleName)
        }
        val msg = "连接失败: ${e.javaClass.simpleName} ${e.message ?: ""}".trim()
        return LlmError(kind, msg)
    }

    fun classifyMessage(msg: String): LlmErrorKind {
        val e = msg.trim()
        return when {
            e.contains("已取消") || e.contains("cancelled", true) -> LlmErrorKind.CANCELLED
            e.contains("安全拦截") -> LlmErrorKind.SECURITY
            e.contains("401") -> LlmErrorKind.AUTH
            e.contains("402") -> LlmErrorKind.QUOTA
            e.contains("403") -> LlmErrorKind.FORBIDDEN
            e.contains("404") -> LlmErrorKind.NOT_FOUND
            e.contains("429") -> LlmErrorKind.RATE_LIMIT
            e.contains("JSON", true) || e.contains("响应解析") -> LlmErrorKind.PARSE
            e.contains("HTTP 5") -> LlmErrorKind.SERVER
            e.contains("timeout", true) || e.contains("timed out", true) ||
                e.contains("Unable to resolve host", true) || e.contains("connect", true) ||
                e.contains("refused", true) || e.contains("连接失败") -> LlmErrorKind.NETWORK
            e.contains("400") || e.contains("422") -> LlmErrorKind.BAD_REQUEST
            else -> LlmErrorKind.UNKNOWN
        }
    }

    fun isRetryable(err: LlmError): Boolean =
        err.kind == LlmErrorKind.RATE_LIMIT ||
            err.kind == LlmErrorKind.SERVER ||
            err.kind == LlmErrorKind.NETWORK

    fun isFatalForJsonRetry(err: LlmError): Boolean =
        err.kind == LlmErrorKind.AUTH ||
            err.kind == LlmErrorKind.QUOTA ||
            err.kind == LlmErrorKind.RATE_LIMIT ||
            err.kind == LlmErrorKind.FORBIDDEN ||
            err.kind == LlmErrorKind.NOT_FOUND ||
            err.kind == LlmErrorKind.SECURITY ||
            err.kind == LlmErrorKind.CANCELLED

    fun backoffDelayMs(attempt: Int, retryAfterMs: Long = 0L): Long {
        if (retryAfterMs > 0L) return retryAfterMs.coerceIn(500L, 10_000L)
        return (1000L shl attempt.coerceAtMost(3)).coerceAtMost(8_000L)
    }

    fun humanMessage(err: String, retryable: Boolean = false): String {
        val e = err.trim()
        val kind = classifyMessage(e)
        if (kind == LlmErrorKind.CANCELLED) return "已取消分析"
        if (kind == LlmErrorKind.SECURITY) return e
        val msg = when (kind) {
            LlmErrorKind.AUTH -> "API Key 不对或已过期"
            LlmErrorKind.QUOTA -> "账户余额不足"
            LlmErrorKind.RATE_LIMIT -> "调用太频繁或额度用完了"
            LlmErrorKind.PARSE -> "模型这次没按格式回答"
            LlmErrorKind.NETWORK -> "连不上模型服务器，检查网络或接口地址"
            LlmErrorKind.FORBIDDEN -> "没有权限访问这个模型"
            LlmErrorKind.NOT_FOUND -> "这个模型名不存在"
            LlmErrorKind.SERVER -> "模型服务端暂时异常，稍后再试"
            else -> "模型没有给出结果"
        }
        return if (retryable) "$msg。这条还没分析，稍后点「重试分析」再试一次。" else msg
    }
}
