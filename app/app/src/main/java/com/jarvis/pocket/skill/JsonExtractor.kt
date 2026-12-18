package com.jarvis.pocket.skill

import org.json.JSONObject

/**
 * 纯 Kotlin 模型输出 JSON 容错提取器（剥离 Markdown 围栏与前后废话，支持字符串内转义花括号）。
 */
object JsonExtractor {

    fun extract(raw: String): JSONObject? {
        var s = raw.trim()
        if (s.startsWith("```")) {
            s = s.removePrefix("```json").removePrefix("```").trim()
            if (s.endsWith("```")) s = s.dropLast(3).trim()
        }
        val start = s.indexOf('{')
        val end = s.lastIndexOf('}')
        if (start < 0 || end <= start) return null
        // 模型可能在 JSON 前后夹了文字或示例：从第一个 { 起按括号配对截取
        var depth = 0
        var inStr = false
        var esc = false
        for (i in start until s.length) {
            val ch = s[i]
            if (inStr) {
                if (esc) esc = false
                else if (ch == '\\') esc = true
                else if (ch == '"') inStr = false
            } else {
                when (ch) {
                    '"' -> inStr = true
                    '{' -> depth++
                    '}' -> {
                        depth--
                        if (depth == 0) {
                            return try {
                                JSONObject(s.substring(start, i + 1))
                            } catch (_: Exception) {
                                null
                            }
                        }
                    }
                }
            }
        }
        return null
    }
}
