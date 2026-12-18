package com.jarvis.pocket.skill

import com.jarvis.pocket.data.ContentHash
import com.jarvis.pocket.data.ItemMeta
import com.jarvis.pocket.data.Recent
import com.jarvis.pocket.data.ScoreCfg
import com.jarvis.pocket.net.CancelToken
import com.jarvis.pocket.net.LlmError
import com.jarvis.pocket.net.LlmErrorKind
import com.jarvis.pocket.net.Parsed
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class SkillPipelineTest {

    private class FakeSkillPorts(
        var cfg: PipelineCfg = PipelineCfg("https://api.deepseek.com/v1", "sk-test", "deepseek-chat"),
        var visionCfg: PipelineVisionCfg = PipelineVisionCfg("", "", ""),
        var scoreConfig: ScoreCfg = ScoreCfg()
    ) : SkillPorts {

        data class StoredItem(val id: Long, val meta: ItemMeta, val hash: String, val createdAt: Long)
        data class StoredAna(val itemId: Long, val skillId: String, val total: Int, val grade: String, val card: JSONObject)

        var now = 1_700_000_000_000L
        var nextId = 1L
        val items = LinkedHashMap<Long, StoredItem>()
        val analyses = ArrayList<StoredAna>()
        val highNutritionNotified = ArrayList<Long>()

        var chatCalls = 0
        var ocrResult = ""
        var linkResult = Parsed("", "", "", false, "未配置", "")
        var onChat: (attempt: Int, system: String, user: String) -> String = { _, _, _ ->
            """{"oneLine":"结构清晰","scores":{"A":100,"B":75,"C":75,"D":75,"E":75},"flags":[],"sections":{"nutrition":"高密度"},"action":"复盘一条论证"}"""
        }

        val defaultSkill = Skill(
            id = "dissect_argument",
            name = "认知解剖",
            emoji = "🧠",
            enabled = true,
            on = emptyList(),
            maxChars = 12000,
            system = "分析这段话",
            user = "{{text}}",
            outputType = "card",
            model = "",
            maxTokens = 1600,
            temperature = 0.2,
            scored = true
        )

        override fun loadSkills(): List<Skill> = listOf(
            defaultSkill,
            defaultSkill.copy(id = "one_liner", name = "一句点评", emoji = "💡", scored = false)
        )

        override fun defaultSkillId(): String = "dissect_argument"
        override fun rememberLastSkill(skillId: String) {}
        override fun settings(): PipelineCfg = cfg
        override fun vision(): PipelineVisionCfg = visionCfg
        override fun scoreCfg(): ScoreCfg = scoreConfig
        override fun ocrImage(mediaPath: String): String = ocrResult
        override fun resolveLink(url: String): Parsed = linkResult

        override fun findRecentByHash(sha256: String, legacyHash: String, sinceMs: Long): Recent? {
            val item = items.values.lastOrNull {
                (it.hash == sha256 || it.hash == legacyHash) && it.createdAt >= sinceMs
            } ?: return null
            val ana = analyses.lastOrNull { it.itemId == item.id && it.grade != "未分析" } ?: return null
            return Recent(item.id, item.createdAt, ana.total, ana.grade, ana.card.optString("oneLine"))
        }

        override fun latestCard(itemId: Long): JSONObject? =
            analyses.lastOrNull { it.itemId == itemId }?.card

        override fun itemMeta(itemId: Long): ItemMeta? = items[itemId]?.meta

        override fun addItem(
            appName: String,
            pkg: String,
            url: String,
            title: String,
            text: String,
            source: String,
            mediaPath: String,
            author: String
        ): Long {
            val id = nextId++
            items[id] = StoredItem(
                id,
                ItemMeta(pkg, appName, title, url, text, source, mediaPath, author),
                ContentHash.sha256(text),
                now
            )
            return id
        }

        override fun addAnalysis(
            itemId: Long,
            skillId: String,
            total: Int,
            grade: String,
            scoresJson: String,
            flagsJson: String,
            cardJson: String,
            model: String
        ) {
            analyses.add(StoredAna(itemId, skillId, total, grade, JSONObject(cardJson)))
        }

        override fun chat(
            baseUrl: String,
            apiKey: String,
            model: String,
            system: String,
            user: String,
            maxTokens: Int,
            temperature: Double,
            cancelToken: CancelToken?
        ): String {
            cancelToken?.checkCancelled()
            chatCalls++
            return onChat(chatCalls, system, user)
        }

        override fun chatVision(
            baseUrl: String,
            apiKey: String,
            model: String,
            system: String,
            user: String,
            mediaPath: String,
            maxTokens: Int,
            temperature: Double,
            cancelToken: CancelToken?
        ): String = "{}"

        override fun onHighNutritionSaved(itemId: Long) {
            highNutritionNotified.add(itemId)
        }

        override fun log(msg: String) {}
        override fun nowMs(): Long = now
    }

    @Test
    fun `analyze computes custom weights persists analysis and triggers high nutrition hook`() {
        val ports = FakeSkillPorts(scoreConfig = ScoreCfg(wA = 50, wB = 20, wC = 10, wD = 10, wE = 10, tHigh = 80))
        val pipe = SkillPipeline(ports)
        val longBody = "第一，这是一个有充分实验数据支撑的论点，样本量超过五千例且有双盲对照组；第二，文中清楚列出了实验假设、统计置信区间与结论的适用边界和局限性。"

        val res = pipe.analyze("知乎", "好文章", "https://www.zhihu.com/p/1", longBody, "share")

        assertFalse(res.local)
        assertEquals(88, res.total) // 0.5*100 + 0.2*75 + 0.1*75 + 0.1*75 + 0.1*75 = 87.5 -> 88
        assertEquals("高营养", res.grade)
        assertEquals(1, ports.chatCalls)
        assertEquals(listOf(res.itemId), ports.highNutritionNotified)
    }

    @Test
    fun `24h dedupe reuses previous card with whitespace variations unless user chooses redo`() {
        val ports = FakeSkillPorts()
        val pipe = SkillPipeline(ports)
        val body1 = "研究一个复杂软件系统的关键在于把纯领域逻辑与外部存储和网络依赖彻底隔离开来，这样核心管线既稳定、又能不依赖设备直接在虚拟机上高频跑自动化回归测试。"
        val body2 = "  研究一个复杂软件系统的关键在于把纯领域逻辑与外部存储和网络依赖彻底隔离开来，这样核心管线既稳定、又能不依赖设备直接在虚拟机上高频跑自动化回归测试。\r\n"

        val first = pipe.analyze("公众号", "架构笔记", "", body1, "manual")
        assertEquals(1, ports.chatCalls)

        val dupReuse = pipe.analyze("公众号", "架构笔记", "", body2, "manual")
        assertTrue(dupReuse.reused)
        assertEquals(first.itemId, dupReuse.itemId)
        assertEquals(1, ports.chatCalls)

        val redo = pipe.analyze("公众号", "架构笔记", "", body2, "manual", onDuplicate = { true })
        assertFalse(redo.reused)
        assertEquals(2, ports.chatCalls)
    }

    @Test
    fun `reanalyze attaches new skill to existing item without calling high nutrition auto sync again`() {
        val ports = FakeSkillPorts()
        val pipe = SkillPipeline(ports)
        val first = pipe.analyze(
            "微博", "短评", "",
            "这是一个包含因果逻辑、证据引用和前提边界讨论的完整长段落，足以稳定通过五十字的长度检查并交给大模型做结构化认知分析。",
            "manual"
        )
        ports.highNutritionNotified.clear()

        val second = pipe.reanalyze(first.itemId, "one_liner")
        assertEquals(first.itemId, second.itemId)
        assertEquals("one_liner", second.skillId)
        assertEquals("不打分", second.grade)
        assertTrue(ports.highNutritionNotified.isEmpty())
        assertEquals(1, ports.items.size)
        assertEquals(2, ports.analyses.size)
    }

    @Test
    fun `link only input extracts author and image input falls back to ocr`() {
        val ports = FakeSkillPorts()
        ports.linkResult = Parsed(
            title = "技术演进",
            text = "正文足够长，详细介绍如何通过端口适配器模式拆分 Android 生命周期与纯 Kotlin 领域边界，降低维护成本并提高单元测试覆盖率和系统长期稳定性。",
            site = "mp.weixin.qq.com",
            ok = true,
            reason = "",
            finalUrl = "https://mp.weixin.qq.com/s/xyz",
            author = "架构师老王"
        )
        val pipe = SkillPipeline(ports)

        val linkRes = pipe.analyze("微信", "", "https://mp.weixin.qq.com/s/xyz", "https://mp.weixin.qq.com/s/xyz", "share")
        assertEquals("架构师老王", ports.items[linkRes.itemId]?.meta?.author)
        assertEquals(1, ports.chatCalls)

        ports.ocrResult = "这是从手机截图里离线识别出来的清晰正文内容，系统讨论了实验设计方法、对照组误差控制、统计样本偏差问题以及可复现性验证步骤。"
        val imgRes = pipe.analyze("小红书", "", "", "", "share", mediaPath = "/tmp/shot.png")
        assertEquals(2, ports.chatCalls)
        assertTrue((ports.items[imgRes.itemId]?.meta?.text ?: "").contains("离线识别"))
    }

    @Test
    fun `cancellation does not pollute analysis table and auth error stops json retry`() {
        val ports = FakeSkillPorts()
        val pipe = SkillPipeline(ports)
        val base = pipe.analyze(
            "知乎", "原文", "",
            "这是一段用来测试取消重评和认证失败不再无意义重试的完整正文内容，字数足够长以确保稳定触发大模型推理链路的正常流程。",
            "manual"
        )
        val countBefore = ports.analyses.size

        val token = CancelToken()
        ports.onChat = { _, _, _ ->
            token.cancel()
            throw LlmError(LlmErrorKind.CANCELLED, "已取消")
        }
        val cancelled = pipe.reanalyze(base.itemId, "one_liner", token)
        assertEquals("已取消分析", cancelled.oneLine)
        assertEquals(countBefore, ports.analyses.size)

        ports.chatCalls = 0
        ports.onChat = { _, _, _ -> throw LlmError(LlmErrorKind.AUTH, "HTTP 401 unauthorized") }
        val authFail = pipe.reanalyze(base.itemId, "dissect_argument")
        assertEquals(1, ports.chatCalls)
        assertEquals("未分析", authFail.grade)
        assertTrue(authFail.oneLine.contains("API Key"))
    }
}
