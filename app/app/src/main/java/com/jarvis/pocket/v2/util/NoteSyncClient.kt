package com.jarvis.pocket.v2.util

import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Handler
import android.os.Looper
import com.jarvis.pocket.v2.data.AppDatabase
import com.jarvis.pocket.v2.data.SettingsStore
import com.jarvis.pocket.v2.data.SkillStore
import com.jarvis.pocket.v2.domain.model.AnalysisRecord
import com.jarvis.pocket.v2.domain.model.ArchiveItem
import com.jarvis.pocket.v2.domain.model.NoteSyncConfig
import com.jarvis.pocket.v2.domain.model.NoteSyncMode
import com.jarvis.pocket.v2.domain.net.UrlGuard
import org.json.JSONArray
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit

object NoteSyncClient {

    fun formatMarkdown(item: ArchiveItem, rec: AnalysisRecord?, skillName: String): String {
        val dateStr = SimpleDateFormat("yyyy-MM-dd HH:mm", Locale.CHINA).format(Date(rec?.createdAt ?: item.createdAt))
        val title = item.title.ifBlank { rec?.card?.optString("oneLine").orEmpty().take(28) }.ifBlank { "认知卡片" }
        val sb = StringBuilder()
        sb.append("---\n")
        sb.append("title: \"").append(title.replace("\"", "'")).append("\"\n")
        sb.append("source: \"").append(item.appName.ifBlank { "分享" }).append("\"\n")
        if (item.author.isNotBlank()) sb.append("author: \"").append(item.author.replace("\"", "'")).append("\"\n")
        if (rec != null && rec.total >= 0) {
            sb.append("score: ").append(rec.total).append('\n')
            sb.append("grade: \"").append(rec.grade).append("\"\n")
        }
        if (skillName.isNotBlank()) sb.append("skill: \"").append(skillName).append("\"\n")
        if (rec != null && rec.flags.isNotEmpty()) {
            sb.append("flags: [").append(rec.flags.joinToString(", ") { "\"$it\"" }).append("]\n")
        }
        if (item.url.isNotBlank()) sb.append("url: \"").append(item.url).append("\"\n")
        sb.append("date: \"").append(dateStr).append("\"\n")
        sb.append("---\n\n")
        sb.append("# ").append(title).append("\n\n")
        if (rec != null) {
            if (rec.total >= 0) sb.append("> **").append(rec.total).append(" · ").append(rec.grade).append("**\n")
            val oneLine = rec.card.optString("oneLine").trim()
            if (oneLine.isNotBlank()) sb.append("> ").append(oneLine).append("\n\n")
            val secs = rec.card.optJSONObject("sections")
            if (secs != null) {
                val it = secs.keys()
                while (it.hasNext()) {
                    val k = it.next()
                    val v = secs.optString(k).trim()
                    if (v.isNotBlank() && v != "null") sb.append("## ").append(k).append("\n\n").append(v).append("\n\n")
                }
            }
            val action = rec.card.optString("action").trim()
            if (action.isNotBlank()) sb.append("## 行动建议\n\n").append(action).append("\n\n")
            val deepSecs = rec.card.optJSONObject("deepSections")
            if (deepSecs != null && deepSecs.length() > 0) {
                sb.append("## 深度全貌\n\n")
                val dit = deepSecs.keys()
                while (dit.hasNext()) {
                    val dk = dit.next()
                    val dv = deepSecs.optString(dk).trim()
                    if (dv.isNotBlank() && dv != "null") {
                        sb.append("### ").append(dk).append("\n\n").append(dv).append("\n\n")
                    }
                }
                val dqs = rec.card.optJSONArray("deepQuestions")
                if (dqs != null && dqs.length() > 0) {
                    sb.append("### 延伸追问\n\n")
                    for (i in 0 until dqs.length()) {
                        sb.append("- ").append(dqs.optString(i)).append('\n')
                    }
                    sb.append('\n')
                }
            }
        }
        val clean = item.formattedText.ifBlank { item.cleanText }
        if (clean.isNotBlank()) {
            sb.append("## 原文摘录\n\n").append(clean.take(4000)).append('\n')
        }
        return sb.toString().trim()
    }

    fun push(ctx: Context, itemId: Long, skillId: String? = null): Pair<Boolean, String> {
        val cfg = SettingsStore.noteSync(ctx)
        if (!cfg.isReady) return false to "未配置笔记联动"
        val db = AppDatabase.get(ctx)
        val item = db.findItem(itemId) ?: return false to "条目不存在"
        val records = db.analysesFor(itemId)
        val rec = if (skillId.isNullOrBlank()) records.firstOrNull()
        else records.firstOrNull { it.skillId == skillId } ?: records.firstOrNull()
        val skillName = rec?.let { SkillStore.get(ctx, it.skillId)?.name.orEmpty() }.orEmpty()
        val md = formatMarkdown(item, rec, skillName)
        val title = item.title.ifBlank { "认知卡片" }

        return when (cfg.mode) {
            NoteSyncMode.NONE -> false to "未配置笔记联动"
            NoteSyncMode.OBSIDIAN -> openObsidian(ctx, cfg, title, md)
            NoteSyncMode.FLOMO -> postFlomo(cfg.flomoUrl, item, rec, skillName)
            NoteSyncMode.WEBHOOK -> postWebhook(cfg.webhookUrl, cfg.webhookToken, item, rec, skillName, md)
        }
    }

    fun pushQuietly(ctx: Context, itemId: Long) {
        val cfg = SettingsStore.noteSync(ctx)
        if (!cfg.autoHigh || (cfg.mode != NoteSyncMode.FLOMO && cfg.mode != NoteSyncMode.WEBHOOK)) return
        val (ok, msg) = push(ctx, itemId)
        Logx.i("auto note sync: ok=$ok msg=$msg")
    }

    private fun openObsidian(ctx: Context, cfg: NoteSyncConfig, title: String, md: String): Pair<Boolean, String> {
        val safeTitle = title.replace(Regex("[\\\\/:*?\"<>|\\r\\n]+"), "_").take(50).ifBlank { "认知卡片" }
        val stamp = SimpleDateFormat("yyyyMMdd-HHmm", Locale.CHINA).format(Date())
        val folder = cfg.obsidianFolder.trim().trim('/')
        val path = if (folder.isNotBlank()) "$folder/$stamp $safeTitle" else "$stamp $safeTitle"
        val enc = { s: String -> URLEncoder.encode(s, "UTF-8").replace("+", "%20") }
        val uri = Uri.parse("obsidian://new?vault=${enc(cfg.obsidianVault)}&file=${enc(path)}&content=${enc(md)}")
        var launched = true
        var err = ""
        val latch = CountDownLatch(1)
        Handler(Looper.getMainLooper()).post {
            try {
                ctx.startActivity(Intent(Intent.ACTION_VIEW, uri).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
            } catch (_: ActivityNotFoundException) {
                launched = false
                err = "未安装 Obsidian"
            } catch (e: Exception) {
                launched = false
                err = e.message ?: "启动 Obsidian 失败"
            } finally {
                latch.countDown()
            }
        }
        runCatching { latch.await(2, TimeUnit.SECONDS) }
        return if (launched) true to "已发送至 Obsidian" else false to err
    }

    private fun postFlomo(url: String, item: ArchiveItem, rec: AnalysisRecord?, skillName: String): Pair<Boolean, String> {
        val sb = StringBuilder()
        sb.append("#棱镜 ")
        if (item.appName.isNotBlank()) sb.append("#").append(item.appName).append(' ')
        if (rec != null && rec.grade.isNotBlank()) sb.append("#").append(rec.grade)
        sb.append('\n')
        if (item.title.isNotBlank()) sb.append("【").append(item.title).append("】\n")
        if (rec != null && rec.total >= 0) sb.append("${rec.total} · ${rec.grade} ($skillName)\n")
        val oneLine = rec?.card?.optString("oneLine").orEmpty()
        if (oneLine.isNotBlank()) sb.append(oneLine).append('\n')
        if (item.url.isNotBlank()) sb.append(item.url)
        return postJson(url, "", JSONObject().put("content", sb.toString().trim()).toString(), "已同步至 Flomo")
    }

    private fun postWebhook(
        url: String,
        token: String,
        item: ArchiveItem,
        rec: AnalysisRecord?,
        skillName: String,
        md: String
    ): Pair<Boolean, String> {
        val payload = JSONObject()
            .put("title", item.title)
            .put("source", item.appName)
            .put("author", item.author)
            .put("url", item.url)
            .put("score", rec?.total ?: -1)
            .put("grade", rec?.grade.orEmpty())
            .put("oneLine", rec?.card?.optString("oneLine").orEmpty())
            .put("flags", JSONArray(rec?.flags ?: emptyList<String>()))
            .put("skill", skillName)
            .put("markdown", md)
            .put("createdAt", rec?.createdAt ?: item.createdAt)
            .toString()
        return postJson(url, token, payload, "已推送至 Webhook")
    }

    private fun postJson(url: String, token: String, payload: String, okMsg: String): Pair<Boolean, String> {
        UrlGuard.validateCredentialUrl(url)?.let { return false to it }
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
            if (code in 200..299) true to okMsg else false to "HTTP $code"
        } catch (e: Exception) {
            false to (e.message ?: "推送失败")
        }
    }
}
