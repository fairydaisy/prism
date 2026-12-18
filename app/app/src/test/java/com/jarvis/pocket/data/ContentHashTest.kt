package com.jarvis.pocket.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class ContentHashTest {

    @Test
    fun `normalize collapses whitespace and CRLF`() {
        val a = "  第一行\t这里有很多   空格  \r\n第二行\u00A0测试  "
        val b = "第一行 这里有很多 空格 \n第二行 测试"
        assertEquals(ContentHash.sha256(a), ContentHash.sha256(b))
    }

    @Test
    fun `sha256 has version prefix and 32 hex chars`() {
        val h = ContentHash.sha256("hello jarvis")
        assertTrue(h.startsWith("s1:"))
        assertEquals(35, h.length)
        assertEquals(h, ContentHash.sha256("hello jarvis"))
    }

    @Test
    fun `distinct texts produce distinct hashes`() {
        assertNotEquals(ContentHash.sha256("文章A的内容"), ContentHash.sha256("文章B的内容"))
    }
}
