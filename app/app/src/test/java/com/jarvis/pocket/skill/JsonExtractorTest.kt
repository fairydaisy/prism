package com.jarvis.pocket.skill

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Test

class JsonExtractorTest {

    @Test
    fun `extracts fenced markdown json block`() {
        val raw = """
            ```json
            {"oneLine": "核心结论", "scores": {"A": 75, "B": 50, "C": 75, "D": 50, "E": 50}}
            ```
        """.trimIndent()
        val obj = JsonExtractor.extract(raw)
        assertNotNull(obj)
        assertEquals("核心结论", obj!!.getString("oneLine"))
    }

    @Test
    fun `extracts first balanced json surrounded by prose and braces in strings`() {
        val raw = "下面是分析结果：\n{\"oneLine\":\"含{花括号}和\\\"引号\\\"\",\"sections\":{\"a\":\"x\"}} 谢谢使用。"
        val obj = JsonExtractor.extract(raw)
        assertNotNull(obj)
        assertEquals("含{花括号}和\"引号\"", obj!!.getString("oneLine"))
    }

    @Test
    fun `returns null for invalid or incomplete json`() {
        assertNull(JsonExtractor.extract("没有 JSON"))
        assertNull(JsonExtractor.extract("{\"oneLine\": \"未闭合\""))
    }
}
