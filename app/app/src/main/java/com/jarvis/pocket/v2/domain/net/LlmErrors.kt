package com.jarvis.pocket.v2.domain.net

import java.io.IOException
import java.net.ConnectException
import java.net.HttpURLConnection
import java.net.SocketTimeoutException
import java.net.UnknownHostException
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicReference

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
            LlmErrorKind.AUTH -> "API Key 无效或已过期"
            LlmErrorKind.QUOTA -> "账户额度或余额不足"
            LlmErrorKind.RATE_LIMIT -> "请求过于频繁或触发限流"
            LlmErrorKind.PARSE -> "模型返回格式异常"
            LlmErrorKind.NETWORK -> "网络连接失败，请检查网络或端点"
            LlmErrorKind.FORBIDDEN -> "无权访问该模型"
            LlmErrorKind.NOT_FOUND -> "模型名称或端点路径不存在"
            LlmErrorKind.SERVER -> "模型服务端暂时异常"
            else -> "分析请求未能完成"
        }
        return if (retryable) "$msg，可在卡片页重试。" else msg
    }
}
