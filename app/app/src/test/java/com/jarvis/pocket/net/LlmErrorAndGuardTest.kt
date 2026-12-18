package com.jarvis.pocket.net

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test
import java.net.SocketTimeoutException

class LlmErrorAndGuardTest {

    @Test
    fun `url guard allows https and private lan http only`() {
        assertNull(UrlGuard.validateCredentialUrl("https://api.deepseek.com/v1"))
        assertNull(UrlGuard.validateCredentialUrl("http://192.168.1.8:11434/v1"))
        assertNull(UrlGuard.validateCredentialUrl("http://127.0.0.1:8080"))
        assertNull(UrlGuard.validateCredentialUrl("http://localhost:11434/v1"))
        assertNull(UrlGuard.validateCredentialUrl("http://10.0.0.5:8080"))
        assertNull(UrlGuard.validateCredentialUrl("http://172.20.0.1:8080"))
        assertNull(UrlGuard.validateCredentialUrl("http://nas.local:11434/v1"))

        assertNotNull(UrlGuard.validateCredentialUrl("http://api.deepseek.com/v1"))
        assertNotNull(UrlGuard.validateCredentialUrl("http://172.32.0.1/v1"))
        assertNotNull(UrlGuard.validateCredentialUrl("ftp://example.com"))
        assertNotNull(UrlGuard.validateCredentialUrl("not-a-url"))
    }

    @Test
    fun `http status classifier maps auth rate limit and server errors`() {
        val e401 = LlmErrorClassifier.classifyHttp(401, "invalid key")
        assertEquals(LlmErrorKind.AUTH, e401.kind)
        assertFalse(LlmErrorClassifier.isRetryable(e401))
        assertTrue(LlmErrorClassifier.isFatalForJsonRetry(e401))

        val e402 = LlmErrorClassifier.classifyHttp(402, "insufficient balance")
        assertEquals(LlmErrorKind.QUOTA, e402.kind)
        assertFalse(LlmErrorClassifier.isRetryable(e402))

        val e429 = LlmErrorClassifier.classifyHttp(429, "too many requests", "3")
        assertEquals(LlmErrorKind.RATE_LIMIT, e429.kind)
        assertEquals(3000L, e429.retryAfterMs)
        assertTrue(LlmErrorClassifier.isRetryable(e429))
        assertEquals(3000L, LlmErrorClassifier.backoffDelayMs(0, e429.retryAfterMs))

        val e503 = LlmErrorClassifier.classifyHttp(503, "busy")
        assertEquals(LlmErrorKind.SERVER, e503.kind)
        assertTrue(LlmErrorClassifier.isRetryable(e503))
        assertEquals(1000L, LlmErrorClassifier.backoffDelayMs(0))
        assertEquals(2000L, LlmErrorClassifier.backoffDelayMs(1))
    }

    @Test
    fun `timeout exception maps to retryable network error and human message`() {
        val err = LlmErrorClassifier.classifyException(SocketTimeoutException("read timed out"))
        assertEquals(LlmErrorKind.NETWORK, err.kind)
        assertTrue(LlmErrorClassifier.isRetryable(err))
        assertTrue(LlmErrorClassifier.humanMessage(err.message ?: "").contains("连不上模型服务器"))
    }

    @Test
    fun `cancel token throws cancelled error once cancelled`() {
        val token = CancelToken()
        assertFalse(token.isCancelled)
        token.checkCancelled()

        token.cancel()
        assertTrue(token.isCancelled)
        try {
            token.checkCancelled()
            fail("Expected CANCELLED LlmError")
        } catch (e: LlmError) {
            assertEquals(LlmErrorKind.CANCELLED, e.kind)
            assertEquals("已取消分析", LlmErrorClassifier.humanMessage(e.message ?: ""))
        }
    }
}
