package com.jarvis.pocket.v2.domain.net

import java.net.URL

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
