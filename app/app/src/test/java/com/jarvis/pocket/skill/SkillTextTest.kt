package com.jarvis.pocket.skill

import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

class SkillTextTest {

    @Test
    fun `round trip preserves key metadata and scored flag`() {
        val src = """
            名称: 测试侦探
            图标: 🕵️
            说明：找出漏洞
            启用: 否
            评分: 是

            [系统提示]
            你是一个严苛的审稿人。
        """.trimIndent()
        val parsed = SkillText.parse(src, "test_detective")
        assertNotNull(parsed)
        assertEquals("测试侦探", parsed!!.name)
        assertEquals("🕵️", parsed.emoji)
        assertEquals("找出漏洞", parsed.desc)
        assertFalse(parsed.enabled)
        assertTrue(parsed.scored)

        val serialized = SkillText.toText(parsed)
        val reparsed = SkillText.parse(serialized, "test_detective")
        assertNotNull(reparsed)
        assertEquals(parsed.name, reparsed!!.name)
        assertEquals(parsed.enabled, reparsed.enabled)
        assertEquals(parsed.scored, reparsed.scored)
    }

    @Test
    fun `loose plain text without headers becomes usable scored skill`() {
        val plain = "帮我检查这篇文章有没有贩卖焦虑，只用大白话告诉我结论。"
        val parsed = SkillText.parse(plain, "custom1")
        assertNotNull(parsed)
        assertTrue(parsed!!.name.isNotBlank())
        assertTrue(parsed.system.contains(plain))
        assertTrue(parsed.system.contains("【输出 JSON】"))
    }

    @Test
    fun `free skill without score keywords marks scored false`() {
        val freeText = """
            名称: 纯翻译
            图标: 🌐
            说明: 翻译成大白话

            [系统提示]
            把学术腔翻译成日常口语。
        """.trimIndent()
        val parsed = SkillText.parse(freeText, "translate")
        assertNotNull(parsed)
        assertFalse(parsed!!.scored)
        assertEquals(0, parsed.scoring.wA)
    }

    @Test
    fun `blank text returns null`() {
        assertNull(SkillText.parse("   \n  ", "empty"))
    }

    @Test
    fun `universal skill asset survives SkillText round trip without truncation`() {
        val asset = listOf(
            "src/main/assets/skills/analyze_universal.json",
            "app/src/main/assets/skills/analyze_universal.json",
            "app/app/src/main/assets/skills/analyze_universal.json"
        ).map { File(it) }.firstOrNull { it.exists() }
        assertNotNull("analyze_universal.json asset not found", asset)

        val o = JSONObject(asset!!.readText(Charsets.UTF_8))
        val prompt = o.getJSONObject("prompt")
        val input = o.getJSONObject("input")
        val budget = o.getJSONObject("budget")
        val skill = Skill(
            id = o.getString("id"),
            name = o.getString("name"),
            emoji = o.getString("emoji"),
            desc = o.getString("description"),
            enabled = o.getBoolean("enabled"),
            on = listOf("share", "clipboard", "manual"),
            maxChars = input.getInt("maxChars"),
            system = prompt.getString("system"),
            user = prompt.getString("user"),
            outputType = o.getJSONObject("output").getString("type"),
            model = budget.optString("model", ""),
            maxTokens = budget.getInt("maxTokens"),
            temperature = budget.getDouble("temperature")
        )

        val serialized = SkillText.toText(skill)
        val reparsed = SkillText.parse(serialized, "analyze_universal")
        assertNotNull(reparsed)
        assertEquals("通用深度解析", reparsed!!.name)
        assertEquals("🧪", reparsed.emoji)
        assertFalse(reparsed.enabled)
        assertTrue(reparsed.scored)
        assertTrue(reparsed.system.contains("模式 1：信息提纯与防坑"))
        assertTrue(reparsed.system.contains("模式 2：底层逻辑与思维模型"))
        assertTrue(reparsed.system.contains("模式 3：爆款拆解与流量密码"))
        assertTrue(reparsed.system.contains("模式 4：原子化知识卡片"))
        assertTrue(reparsed.system.contains("/排雷"))
        assertTrue(reparsed.system.contains("/深度"))
        assertTrue(reparsed.system.contains("/爆款"))
        assertTrue(reparsed.system.contains("/卡片"))
        assertTrue(reparsed.system.contains("# JSON 字段映射"))
    }
}
