package com.jarvis.pocket.net

import java.net.URL

/**
 * 纯 Kotlin URL 安全守卫：携带 API Key / Token 时禁止向公网发送明文 HTTP，
 * 同时保留局域网（192.168.x.x / 10.x.x.x / 172.16-31.x.x / 127.0.0.1 / localhost / .local）对本机 Ollama 的支持。
 */
object UrlGuard {

    fun isPrivateOrLoopbackHost(rawHost: String): Boolean {
        val host = rawHost.trim().trimStart('[').trimEnd(']').lowercase()
        if (host.isBlank()) return false
        if (host == "localhost" || host == "::1" || host == "0.0.0.0") return true
        if (host.endsWith(".local") || host.endsWith(".lan") || host.endsWith(".home")) return true
        val parts = host.split('.')
        if (parts.size == 4) {
            val octets = parts.map { it.toIntOrNull() ?: return false }
            if (octets.any { it !in 0..255 }) return false
            val a = octets[0]
            val b = octets[1]
            if (a == 127 || a == 10) return true
            if (a == 192 && b == 168) return true
            if (a == 172 && b in 16..31) return true
        }
        return false
    }

    /**
     * 校验带凭证请求的目标 URL：合法返回 null；否则返回可直接展示给用户的拦截说明。
     */
    fun validateCredentialUrl(rawUrl: String): String? {
        val trimmed = rawUrl.trim()
        val u = try {
            URL(trimmed)
        } catch (_: Exception) {
            return "接口地址格式不正确，请使用 https:// 或局域网 http://"
        }
        val scheme = u.protocol.lowercase()
        return when {
            scheme == "https" && u.host.isNotBlank() -> null
            scheme == "http" && isPrivateOrLoopbackHost(u.host) -> null
            scheme == "http" -> "安全拦截：公网地址禁止用明文 HTTP 发送密钥，请改为 https://"
            else -> "接口地址格式不正确，请使用 https:// 或局域网 http://"
        }
    }
}
