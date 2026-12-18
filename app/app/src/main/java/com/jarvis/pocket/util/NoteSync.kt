package com.jarvis.pocket.util

import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.net.Uri
import com.jarvis.pocket.data.Db
import com.jarvis.pocket.data.ItemMeta
import com.jarvis.pocket.data.SecretBox
import com.jarvis.pocket.skill.Engine
import org.json.JSONArray
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

data class NoteCfg(
    val mode: String = "",
    val obsidianVault: String = "",
    val obsidianFolder: String = "大肥鱼",
    val flomoUrl: String = "",
    val webhookUrl: String = "",
    val webhookToken: String = "",
    val autoHigh: Boolean = false
) {
    val ready: Boolean
        get() = when (mode) {
            NoteSync.OBSIDIAN -> obsidianVault.isNotBlank()
            NoteSync.FLOMO -> flomoUrl.startsWith("http")
            NoteSync.WEBHOOK -> webhookUrl.startsWith("http")
            else -> false
        }

    val autoTargetReady: Boolean
        get() = autoHigh && (
            (mode == NoteSync.FLOMO && flomoUrl.startsWith("http")) ||
                (mode == NoteSync.WEBHOOK && webhookUrl.startsWith("http"))
            )
}

/**
 * 个人笔记库联动：支持 Obsidian URI / Flomo Webhook / 通用 Webhook。
 * 敏感链接与 Token 经 SecretBox 加密存储。
 */
object NoteSync {

    const val NONE = ""
    const val OBSIDIAN = "obsidian"
    const val FLOMO = "flomo"
    const val WEBHOOK = "webhook"

    private const val PREF = "jarvis"

    fun get(ctx: Context): NoteCfg {
        val sp = ctx.getSharedPreferences(PREF, Context.MODE_PRIVATE)
        return NoteCfg(
            mode = sp.getString("note_mode", "") ?: "",
            obsidianVault = sp.getString("note_obs_vault", "") ?: "",
            obsidianFolder = sp.getString("note_obs_folder", "大肥鱼") ?: "大肥鱼",
            flomoUrl = SecretBox.unseal(ctx, sp.getString("note_flomo_url", "") ?: ""),
            webhookUrl = sp.getString("note_wh_url", "") ?: "",
            webhookToken = SecretBox.unseal(ctx, sp.getString("note_wh_token", "") ?: ""),
            autoHigh = sp.getBoolean("note_auto_high", false)
        )
    }

    fun save(ctx: Context, c: NoteCfg) {
        ctx.getSharedPreferences(PREF, Context.MODE_PRIVATE).edit()
            .putString("note_mode", c.mode.trim())
            .putString("note_obs_vault", c.obsidianVault.trim())
            .putString("note_obs_folder", c.obsidianFolder.trim())
            .putString("note_flomo_url", SecretBox.seal(ctx, c.flomoUrl.trim()))
            .putString("note_wh_url", c.webhookUrl.trim())
            .putString("note_wh_token", SecretBox.seal(ctx, c.webhookToken.trim()))
            .putBoolean("note_auto_high", c.autoHigh)
            .apply()
    }

    fun modeLabel(mode: String): String = when (mode) {
        OBSIDIAN -> "Obsidian"
        FLOMO -> "Flomo"
        WEBHOOK -> "通用 Webhook"
        else -> "未配置"
    }

    fun isAutoTargetReady(ctx: Context): Boolean = get(ctx).autoTargetReady

    fun formatCardMarkdown(
        meta: ItemMeta,
        card: JSONObject,
        skillName: String = "",
        createdAt: Long = System.currentTimeMillis()
    ): String {
        val total = card.optInt("total", -1)
        val grade = card.optString("grade", "未分析")
        val oneLine = card.optString("oneLine", "")
        val flags = mutableListOf<String>()
        val fArr = card.optJSONArray("flags")
        if (fArr != null) {
            for (i in 0 until fArr.length()) {
                val f = fArr.optString(i).trim()
                if (f.isNotBlank()) flags.add(f)
            }
        }
        val dateStr = SimpleDateFormat("yyyy-MM-dd HH:mm", Locale.CHINA).format(Date(createdAt))
        val title = meta.title.ifBlank { oneLine.take(28).ifBlank { "大肥鱼认知卡片" } }

        val sb = StringBuilder()
        sb.append("---\n")
        sb.append("title: \"").append(title.replace("\"", "'")).append("\"\n")
        sb.append("source: \"").append(meta.appName.ifBlank { "未知" }).append("\"\n")
        if (meta.author.isNotBlank()) sb.append("author: \"").append(meta.author.replace("\"", "'")).append("\"\n")
        if (total >= 0) sb.append("score: ").append(total).append('\n')
        sb.append("grade: \"").append(grade).append("\"\n")
        if (skillName.isNotBlank()) sb.append("skill: \"").append(skillName).append("\"\n")
        if (flags.isNotEmpty()) sb.append("flags: [").append(flags.joinToString(", ") { "\"$it\"" }).append("]\n")
        if (meta.url.isNotBlank()) sb.append("url: \"").append(meta.url).append("\"\n")
        sb.append("date: \"").append(dateStr).append("\"\n")
        sb.append("---\n\n")

        sb.append("# ").append(title).append("\n\n")
        if (total >= 0) sb.append("> **").append(total).append(" 分 · ").append(grade).append("**")
        else sb.append("> **").append(grade).append("**")
        if (skillName.isNotBlank()) sb.append("（").append(skillName).append("）")
        sb.append('\n')
        if (oneLine.isNotBlank()) sb.append("> ").append(oneLine).append('\n')
        sb.append('\n')

        val sc = card.optJSONObject("scores")
        if (sc != null && sc.optInt("A", -1) >= 0) {
            sb.append("- **五维**：")
                .append("论证 ").append(sc.optInt("A", -1)).append(" / ")
                .append("证据 ").append(sc.optInt("B", -1)).append(" / ")
                .append("推理 ").append(sc.optInt("C", -1)).append(" / ")
                .append("密度 ").append(sc.optInt("D", -1)).append(" / ")
                .append("认知 ").append(sc.optInt("E", -1)).append('\n')
        }
        if (flags.isNotEmpty()) sb.append("- **红旗**：").append(flags.joinToString("、")).append('\n')
        if (meta.url.isNotBlank()) sb.append("- **原文链接**：").append(meta.url).append('\n')
        sb.append('\n')

        val sections = card.optJSONObject("sections")
        if (sections != null) {
            val labels = linkedMapOf(
                "nutrition" to "营养标签",
                "skeleton" to "论证骨架",
                "evidence" to "证据审计",
                "rhetoric" to "红旗与话术",
                "intent" to "它想让你做什么",
                "rebuttal" to "最强反驳"
            )
            val keys = sections.keys()
            while (keys.hasNext()) {
                val k = keys.next()
                if (k !in labels.keys && k != "questions") {
                    val v = sections.optString(k).trim()
                    if (v.isNotBlank() && v != "null") sb.append("## ").append(k).append("\n\n").append(v).append("\n\n")
                }
            }
            for ((k, label) in labels) {
                val v = sections.optString(k).trim()
                if (v.isNotBlank() && v != "null") sb.append("## ").append(label).append("\n\n").append(v).append("\n\n")
            }
            val q = sections.optJSONArray("questions")
            if (q != null && q.length() > 0) {
                sb.append("## 三个追问\n\n")
                for (i in 0 until q.length()) {
                    sb.append(i + 1).append(". ").append(q.optString(i)).append('\n')
                }
                sb.append('\n')
            }
        }
        val action = card.optString("action", "").trim()
        if (action.isNotBlank()) sb.append("## 今天能做的一件事\n\n").append(action).append("\n\n")
        return sb.toString().trim()
    }

    /**
     * 推送指定卡片到已配置的笔记工具（可在工作线程调用；Obsidian 模式会自动切主线程拉起 Intent）。
     */
    fun push(ctx: Context, itemId: Long, skillId: String? = null): Pair<Boolean, String> {
        val cfg = get(ctx)
        if (!cfg.ready) return false to "未配置笔记联动"
        val db = Db.get(ctx)
        val meta = db.itemMeta(itemId) ?: return false to "找不到这条记录"
        val records = db.allAnalyses(itemId)
        val rec = if (skillId.isNullOrBlank()) records.firstOrNull()
        else records.firstOrNull { it.skillId == skillId } ?: records.firstOrNull()
        val card = rec?.card ?: return false to "这条还没有分析卡片"
        val skillName = rec.skillId.let { sid ->
            Engine.loadSkills(ctx).firstOrNull { it.id == sid }?.name ?: ""
        }
        val md = formatCardMarkdown(meta, card, skillName, rec.createdAt)
        val title = meta.title.ifBlank { card.optString("oneLine").take(24).ifBlank { "大肥鱼卡片" } }

        return when (cfg.mode) {
            OBSIDIAN -> openObsidian(ctx, cfg, title, md)
            FLOMO -> postFlomo(cfg.flomoUrl, meta, card, skillName)
            WEBHOOK -> postWebhook(cfg.webhookUrl, cfg.webhookToken, meta, card, skillName, md, rec.createdAt)
            else -> false to "未配置笔记联动"
        }
    }

    /** 后台静默自动推送（仅支持 Flomo / Webhook）。 */
    fun pushQuietly(ctx: Context, itemId: Long) {
        if (!isAutoTargetReady(ctx)) return
        val (ok, msg) = push(ctx, itemId)
        Logx.i("高营养自动同步笔记：ok=$ok msg=$msg")
    }

    fun testPush(ctx: Context, cfg: NoteCfg): Pair<Boolean, String> {
        if (!cfg.ready) return false to "请先填完必填项"
        val demoMeta = ItemMeta(
            pkg = "",
            appName = "测试来源",
            title = "大肥鱼笔记联动测试",
            url = "https://example.com",
            text = "这是一条测试笔记。",
            source = "test",
            mediaPath = "",
            author = "Jarvis"
        )
        val demoCard = JSONObject()
            .put("oneLine", "联动通了！高营养内容可以一键沉淀到你的知识库。")
            .put("total", 85)
            .put("grade", "高营养")
            .put("flags", JSONArray())
            .put("action", "去检查笔记软件里是否收到这条测试记录。")
        val md = formatCardMarkdown(demoMeta, demoCard, "认知解剖")
        return when (cfg.mode) {
            OBSIDIAN -> openObsidian(ctx, cfg, demoMeta.title, md)
            FLOMO -> postFlomo(cfg.flomoUrl, demoMeta, demoCard, "认知解剖")
            WEBHOOK -> postWebhook(cfg.webhookUrl, cfg.webhookToken, demoMeta, demoCard, "认知解剖", md, System.currentTimeMillis())
            else -> false to "请选择联动模式"
        }
    }

    private fun openObsidian(ctx: Context, cfg: NoteCfg, title: String, md: String): Pair<Boolean, String> {
        val safeTitle = title.replace(Regex("[\\\\/:*?\"<>|\\r\\n]+"), "_").take(50).ifBlank { "大肥鱼笔记" }
        val stamp = SimpleDateFormat("yyyyMMdd-HHmm", Locale.CHINA).format(Date())
        val folder = cfg.obsidianFolder.trim().trim('/')
        val filePath = if (folder.isNotBlank()) "$folder/$stamp $safeTitle" else "$stamp $safeTitle"
        val enc = { s: String -> URLEncoder.encode(s, "UTF-8").replace("+", "%20") }
        val uri = Uri.parse(
            "obsidian://new?vault=${enc(cfg.obsidianVault)}&file=${enc(filePath)}&content=${enc(md)}"
        )
        var launched = true
        var err = ""
        val latch = java.util.concurrent.CountDownLatch(1)
        AppExecutors.onMain {
            try {
                val i = Intent(Intent.ACTION_VIEW, uri).apply {
                    addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                }
                ctx.startActivity(i)
            } catch (_: ActivityNotFoundException) {
                launched = false
                err = "手机上未安装 Obsidian"
            } catch (e: Exception) {
                launched = false
                err = "打开 Obsidian 失败：${e.message ?: ""}"
            } finally {
                latch.countDown()
            }
        }
        try {
            latch.await(2, java.util.concurrent.TimeUnit.SECONDS)
        } catch (_: InterruptedException) {
        }
        return if (launched) true to "已调起 Obsidian 写入笔记" else false to err
    }

    private fun postFlomo(url: String, meta: ItemMeta, card: JSONObject, skillName: String): Pair<Boolean, String> {
        val total = card.optInt("total", -1)
        val grade = card.optString("grade", "未分析")
        val oneLine = card.optString("oneLine", "")
        val sb = StringBuilder()
        sb.append("#大肥鱼 ")
        if (grade.isNotBlank()) sb.append("#").append(grade).append(' ')
        if (meta.appName.isNotBlank()) sb.append("#").append(meta.appName).append(' ')
        sb.append('\n')
        if (meta.title.isNotBlank()) sb.append("【").append(meta.title).append("】\n")
        if (total >= 0) sb.append("评分：").append(total).append(" 分 · ").append(grade)
        if (skillName.isNotBlank()) sb.append("（").append(skillName).append("）")
        sb.append('\n')
        if (oneLine.isNotBlank()) sb.append("结论：").append(oneLine).append('\n')
        val action = card.optString("action", "").trim()
        if (action.isNotBlank()) sb.append("行动：").append(action).append('\n')
        if (meta.url.isNotBlank()) sb.append("原文：").append(meta.url)

        val payload = JSONObject().put("content", sb.toString().trim()).toString()
        return postJson(url, "", payload, "已推送到 Flomo")
    }

    private fun postWebhook(
        url: String,
        token: String,
        meta: ItemMeta,
        card: JSONObject,
        skillName: String,
        md: String,
        createdAt: Long
    ): Pair<Boolean, String> {
        val payload = JSONObject()
            .put("title", meta.title)
            .put("source", meta.appName)
            .put("author", meta.author)
            .put("url", meta.url)
            .put("score", card.optInt("total", -1))
            .put("grade", card.optString("grade", ""))
            .put("oneLine", card.optString("oneLine", ""))
            .put("flags", card.optJSONArray("flags") ?: JSONArray())
            .put("skill", skillName)
            .put("markdown", md)
            .put("createdAt", createdAt)
            .toString()
        return postJson(url, token, payload, "已推送到 Webhook")
    }

    private fun postJson(url: String, token: String, payload: String, okMsg: String): Pair<Boolean, String> {
        com.jarvis.pocket.net.UrlGuard.validateCredentialUrl(url)?.let { return false to it }
        return try {
            val conn = URL(url).openConnection() as HttpURLConnection
            conn.requestMethod = "POST"
            conn.connectTimeout = 8000
            conn.readTimeout = 15000
            conn.doOutput = true
            conn.setRequestProperty("Content-Type", "application/json; charset=utf-8")
            if (token.isNotBlank()) conn.setRequestProperty("Authorization", "Bearer $token")
            conn.outputStream.use { it.write(payload.toByteArray(Charsets.UTF_8)) }
            val code = conn.responseCode
            if (code in 200..299) {
                true to okMsg
            } else {
                val err = conn.errorStream?.bufferedReader()?.use { it.readText() }.orEmpty().take(80)
                false to "推送失败 HTTP $code $err".trim()
            }
        } catch (e: Exception) {
            false to "推送异常：${(e.message ?: e.javaClass.simpleName).take(50)}"
        }
    }
}
