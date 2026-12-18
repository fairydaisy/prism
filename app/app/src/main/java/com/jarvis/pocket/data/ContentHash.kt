package com.jarvis.pocket.data

import java.security.MessageDigest

/**
 * 纯 Kotlin 内容去重指纹：先做轻量空白规范化，再取 SHA-256 前 128 位（32 hex）。
 * 不依赖 Android Framework，方便 JVM 单元测试直接验证。
 */
object ContentHash {

    private const val PREFIX = "s1:"

    /** 统一换行与连续空白，避免不同渠道复制多一个空格或 CRLF 就逃过去重。 */
    fun normalize(text: String): String = text
        .replace("\r\n", "\n")
        .replace('\r', '\n')
        .replace(Regex("[ \\t\\u00A0]+"), " ")
        .trim()

    fun sha256(text: String): String {
        val norm = normalize(text)
        val digest = MessageDigest.getInstance("SHA-256")
            .digest(norm.toByteArray(Charsets.UTF_8))
        val sb = StringBuilder(PREFIX.length + 32)
        sb.append(PREFIX)
        for (i in 0 until minOf(16, digest.size)) {
            val b = digest[i].toInt() and 0xFF
            sb.append(Character.forDigit(b ushr 4, 16))
            sb.append(Character.forDigit(b and 0x0F, 16))
        }
        return sb.toString()
    }

    /** 兼容 DB v4 及更早历史条目的 32 位 Java hashCode 查询。 */
    fun legacyHash(text: String): String = text.hashCode().toString()
}
