package com.jarvis.pocket.ui

import android.app.Activity
import android.content.Context
import android.net.Uri
import android.widget.Toast
import androidx.appcompat.app.AlertDialog
import com.jarvis.pocket.data.AutoRead
import com.jarvis.pocket.data.Db
import com.jarvis.pocket.data.Preset
import com.jarvis.pocket.data.Presets
import com.jarvis.pocket.data.ScoreCfg
import com.jarvis.pocket.data.Scoring
import com.jarvis.pocket.data.Settings
import com.jarvis.pocket.data.SkillPrefs
import com.jarvis.pocket.data.Vision
import com.jarvis.pocket.data.VisionCfg
import com.jarvis.pocket.skill.SkillStore
import com.jarvis.pocket.util.AppExecutors
import com.jarvis.pocket.util.NoteCfg
import com.jarvis.pocket.util.NoteSync
import org.json.JSONArray
import org.json.JSONObject
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * 配置导入/导出（dafeiyu-config.json）与全量历史 Markdown 导出。
 */
object ConfigBackup {

    fun askExport(act: Activity, onPick: (includeSecrets: Boolean) -> Unit) {
        AlertDialog.Builder(act)
            .setTitle("导出 dafeiyu-config.json")
            .setItems(
                arrayOf(
                    "不含密钥（推荐，换机/发给朋友）",
                    "包含 API Key 和 Cookie（自己备份用）"
                )
            ) { _, i -> onPick(i == 1) }
            .setNegativeButton("算了", null)
            .show()
    }

    fun writeConfig(ctx: Context, uri: Uri, includeSecrets: Boolean) {
        try {
            val text = buildConfigJson(ctx, includeSecrets)
            val bytes = text.toByteArray(Charsets.UTF_8)
            val out = ctx.contentResolver.openOutputStream(uri, "wt")
                ?: throw IllegalStateException("系统没给写权限，换个目录再试")
            out.use {
                it.write(bytes)
                it.flush()
            }
            AlertDialog.Builder(ctx)
                .setTitle("已导出")
                .setMessage(
                    "dafeiyu-config.json 写好了，${bytes.size} 字节。" +
                        (if (includeSecrets) "\n注意：文件里含 API Key 和 Cookie，别随便发人。"
                        else "\n文件里不含密钥（API Key / Cookie），可以放心换机或发给朋友。") +
                        "\n\n$uri"
                )
                .setPositiveButton("知道了", null)
                .show()
        } catch (e: Exception) {
            AlertDialog.Builder(ctx)
                .setTitle("导出失败")
                .setMessage(e.message ?: e.javaClass.simpleName)
                .setPositiveButton("知道了", null)
                .show()
        }
    }

    fun confirmImport(act: Activity, uri: Uri, onDone: () -> Unit) {
        Toast.makeText(act, "正在读文件…", Toast.LENGTH_SHORT).show()
        val text = try {
            act.contentResolver.openInputStream(uri)?.use { String(it.readBytes(), Charsets.UTF_8) }
                ?: throw IllegalStateException("系统没给读权限")
        } catch (e: Exception) {
            AlertDialog.Builder(act)
                .setTitle("读取失败")
                .setMessage(e.message ?: e.javaClass.simpleName)
                .setPositiveButton("知道了", null)
                .show()
            return
        }
        val root = try {
            JSONObject(text)
        } catch (e: Exception) {
            AlertDialog.Builder(act)
                .setTitle("不是有效 JSON")
                .setMessage("这个文件不是 dafeiyu-config.json：\n" + (e.message ?: ""))
                .setPositiveButton("知道了", null)
                .show()
            return
        }
        val schema = root.optString("schema")
        if (!schema.startsWith("dafeiyu")) {
            AlertDialog.Builder(act)
                .setTitle("不是本 App 的配置")
                .setMessage("文件里的 schema 是「$schema」，认不出来。")
                .setPositiveButton("知道了", null)
                .show()
            return
        }
        val nPresets = root.optJSONArray("presets")?.length() ?: 0
        val nSkills = root.optJSONArray("skills")?.length() ?: 0
        val noSecrets = root.optString("secrets") == "omitted" ||
            (root.optJSONArray("presets")?.let { arr ->
                var any = false
                for (i in 0 until arr.length()) {
                    if (arr.optJSONObject(i)?.optString("apiKey", "")?.isNotBlank() == true) any = true
                }
                !any
            } ?: false)
        AlertDialog.Builder(act)
            .setTitle("导入配置？")
            .setMessage(
                "文件里有 $nPresets 条模型配置、$nSkills 个技能。\n\n" +
                    (if (noSecrets) "文件未包含 API Key / Cookie，导入后沿用本机已填的密钥。\n\n" else "") +
                    "导入会覆盖现在的模型配置、看图模型、链接解析、读屏开关、评分规则、笔记联动和技能库，" +
                    "替换前建议先导出一份。"
            )
            .setPositiveButton("导入") { _, _ -> applyConfig(act, root, onDone) }
            .setNegativeButton("算了", null)
            .show()
    }

    fun writeMarkdown(act: Activity, uri: Uri) {
        Toast.makeText(act, "正在整理…", Toast.LENGTH_SHORT).show()
        AppExecutors.io.execute {
            val md = try {
                buildHistoryMarkdown(act)
            } catch (e: Exception) {
                act.runOnUiThread {
                    Toast.makeText(act, "整理失败：" + (e.message ?: "").take(40), Toast.LENGTH_SHORT).show()
                }
                return@execute
            }
            val ok = try {
                act.contentResolver.openOutputStream(uri, "wt")?.use {
                    it.write(md.toByteArray(Charsets.UTF_8))
                    it.flush()
                } != null
            } catch (_: Exception) {
                false
            }
            act.runOnUiThread {
                AlertDialog.Builder(act)
                    .setTitle(if (ok) "导好了" else "没导成")
                    .setMessage(
                        if (ok) "共 ${md.length} 字。\n\n$uri"
                        else "写文件失败，换个目录再试。\n\n$uri"
                    )
                    .setPositiveButton("知道了", null)
                    .show()
            }
        }
    }

    fun buildConfigJson(ctx: Context, includeSecrets: Boolean): String {
        val root = JSONObject()
        root.put("schema", "dafeiyu-config/1")
        root.put("exportedAt", System.currentTimeMillis())
        root.put("secrets", if (includeSecrets) "included" else "omitted")
        val pi = ctx.packageManager.getPackageInfo(ctx.packageName, 0)
        root.put(
            "app", JSONObject()
                .put("package", ctx.packageName)
                .put("versionName", pi.versionName ?: "")
                .put("versionCode", pi.longVersionCode)
        )

        val presets = JSONArray()
        for (p in Presets.list(ctx)) {
            presets.put(
                JSONObject()
                    .put("id", p.id)
                    .put("name", p.name)
                    .put("baseUrl", p.baseUrl)
                    .put("apiKey", if (includeSecrets) p.apiKey else "")
                    .put("model", p.model)
            )
        }
        root.put("presets", presets)
        root.put("presetCurrent", Presets.currentId(ctx))

        val v = Vision.raw(ctx)
        root.put(
            "vision",
            JSONObject().put("baseUrl", v.baseUrl)
                .put("apiKey", if (includeSecrets) v.apiKey else "")
                .put("model", v.model)
                .put("reuseMain", v.reuseMain)
        )
        root.put(
            "resolve", JSONObject()
                .put("endpoint", Settings.parseEndpoint(ctx))
                .put("zhihuCookie", if (includeSecrets) Settings.zhihuCookie(ctx) else "")
                .put("xhsCookie", if (includeSecrets) Settings.xhsCookie(ctx) else "")
        )
        root.put("autoRead", AutoRead.enabled(ctx))

        val sc = Scoring.get(ctx)
        root.put(
            "scoring", JSONObject()
                .put("wA", sc.wA).put("wB", sc.wB).put("wC", sc.wC).put("wD", sc.wD).put("wE", sc.wE)
                .put("flagPenalty", sc.flagPenalty).put("flagCap", sc.flagCap)
                .put("tHigh", sc.tHigh).put("tMid", sc.tMid).put("tLow", sc.tLow)
        )

        val nc = NoteSync.get(ctx)
        root.put(
            "noteSync", JSONObject()
                .put("mode", nc.mode)
                .put("obsidianVault", nc.obsidianVault)
                .put("obsidianFolder", nc.obsidianFolder)
                .put("flomoUrl", if (includeSecrets) nc.flomoUrl else "")
                .put("webhookUrl", nc.webhookUrl)
                .put("webhookToken", if (includeSecrets) nc.webhookToken else "")
                .put("autoHigh", nc.autoHigh)
        )

        val skills = JSONArray()
        for ((id, text) in SkillStore.rawAll(ctx)) {
            skills.put(JSONObject().put("id", id).put("text", text))
        }
        root.put("skills", skills)
        root.put(
            "skillPrefs", JSONObject()
                .put("default", SkillPrefs.defaultSkill(ctx))
                .put("last", SkillPrefs.lastSkill(ctx))
        )
        return root.toString(2)
    }

    private fun applyConfig(act: Activity, root: JSONObject, onDone: () -> Unit) {
        val log = StringBuilder()
        try {
            val arr = root.optJSONArray("presets")
            if (arr != null) {
                val old = HashMap<String, Preset>()
                for (p in Presets.list(act)) old[p.id] = p
                val list = ArrayList<Preset>()
                var keptKey = 0
                for (i in 0 until arr.length()) {
                    val o = arr.optJSONObject(i) ?: continue
                    val id = o.optString("id")
                    if (id.isBlank()) continue
                    val incomingKey = o.optString("apiKey", "")
                    val apiKey = if (incomingKey.isNotBlank()) incomingKey
                    else (old[id]?.apiKey ?: "").also { if (it.isNotBlank()) keptKey++ }
                    list.add(
                        Preset(
                            id = id,
                            name = o.optString("name", id),
                            baseUrl = o.optString("baseUrl", ""),
                            apiKey = apiKey,
                            model = o.optString("model", "")
                        )
                    )
                }
                if (list.isNotEmpty()) {
                    Presets.saveAll(act, list)
                    val cur = root.optString("presetCurrent")
                    Presets.setCurrent(act, if (list.any { it.id == cur }) cur else list[0].id)
                    log.append("模型配置：${list.size} 条" + (if (keptKey > 0) "（$keptKey 条沿用本机 Key）" else "") + "\n")
                }
            }

            root.optJSONObject("vision")?.let { o ->
                val oldV = Vision.raw(act)
                val inBase = o.optString("baseUrl")
                val inKey = o.optString("apiKey")
                val keep = inKey.isBlank() && oldV.apiKey.isNotBlank() &&
                    (oldV.baseUrl == inBase || inBase.isBlank())
                val cfg = VisionCfg(
                    inBase,
                    if (keep) oldV.apiKey else inKey,
                    o.optString("model"),
                    o.optBoolean("reuseMain", false)
                )
                Vision.save(act, cfg)
                log.append("看图模型：" + (if (keep) "已恢复（Key 沿用本机）" else "已恢复") + "\n")
            }

            root.optJSONObject("resolve")?.let { o ->
                Settings.setParseEndpoint(act, o.optString("endpoint"))
                val inZhihu = o.optString("zhihuCookie")
                val inXhs = o.optString("xhsCookie")
                Settings.setZhihuCookie(act, inZhihu.ifBlank { Settings.zhihuCookie(act) })
                Settings.setXhsCookie(act, inXhs.ifBlank { Settings.xhsCookie(act) })
                log.append("链接解析：已恢复\n")
            }

            if (root.has("autoRead")) {
                val on = root.optBoolean("autoRead", false)
                AutoRead.setEnabled(act, on)
                log.append("进入 App 自动读：${if (on) "开" else "关"}\n")
            }

            root.optJSONObject("scoring")?.let { o ->
                Scoring.save(
                    act, ScoreCfg(
                        wA = o.optInt("wA", 25), wB = o.optInt("wB", 25), wC = o.optInt("wC", 20),
                        wD = o.optInt("wD", 15), wE = o.optInt("wE", 15),
                        flagPenalty = o.optInt("flagPenalty", 2), flagCap = o.optInt("flagCap", 3),
                        tHigh = o.optInt("tHigh", 75), tMid = o.optInt("tMid", 60), tLow = o.optInt("tLow", 35)
                    )
                )
                log.append("评分规则：已恢复\n")
            }

            root.optJSONObject("noteSync")?.let { o ->
                val old = NoteSync.get(act)
                NoteSync.save(
                    act, NoteCfg(
                        mode = o.optString("mode"),
                        obsidianVault = o.optString("obsidianVault"),
                        obsidianFolder = o.optString("obsidianFolder", "大肥鱼"),
                        flomoUrl = o.optString("flomoUrl").ifBlank { old.flomoUrl },
                        webhookUrl = o.optString("webhookUrl"),
                        webhookToken = o.optString("webhookToken").ifBlank { old.webhookToken },
                        autoHigh = o.optBoolean("autoHigh", false)
                    )
                )
                log.append("笔记联动：已恢复\n")
            }

            val skills = root.optJSONArray("skills")
            if (skills != null) {
                var done = 0
                var bad = 0
                for (i in 0 until skills.length()) {
                    val o = skills.optJSONObject(i) ?: continue
                    val id = o.optString("id")
                    val txt = o.optString("text")
                    if (id.isBlank() || txt.isBlank() || !SkillStore.writeRaw(act, id, txt)) bad++ else done++
                }
                log.append("技能：$done 个已恢复" + if (bad > 0) "（$bad 个解析失败，跳过）" else "").append('\n')
            }

            root.optJSONObject("skillPrefs")?.let { o ->
                val def = o.optString("default")
                if (def.isBlank() || SkillStore.exists(act, def)) SkillPrefs.setDefaultSkill(act, def)
                val last = o.optString("last")
                if (last.isBlank() || SkillStore.exists(act, last)) SkillPrefs.setLastSkill(act, last)
            }

            val all = SkillStore.all(act)
            if (all.isNotEmpty() && all.none { it.enabled }) {
                SkillStore.write(act, all[0].copy(enabled = true))
                log.append("没有启用的技能，已把「${all[0].name}」重新启用\n")
            }

            onDone()
            AlertDialog.Builder(act)
                .setTitle("导入完成")
                .setMessage(log.toString().trim().ifBlank { "文件里没有可导入的内容。" })
                .setPositiveButton("知道了", null)
                .show()
        } catch (e: Exception) {
            AlertDialog.Builder(act)
                .setTitle("导入出错")
                .setMessage(log.toString() + "\n" + (e.message ?: e.javaClass.simpleName))
                .setPositiveButton("知道了", null)
                .show()
        }
    }

    private fun buildHistoryMarkdown(ctx: Context): String {
        val db = Db.get(ctx)
        val rows = db.feedAll(500)
        val sb = StringBuilder()
        val now = SimpleDateFormat("yyyy-MM-dd HH:mm", Locale.CHINA).format(Date())
        sb.append("# 大肥鱼 · 阅读记录\n\n")
        sb.append("导出时间：").append(now).append(" ｜ 共 ").append(rows.size).append(" 条\n\n")
        val dayFmt = SimpleDateFormat("yyyy-MM-dd", Locale.CHINA)
        val timeFmt = SimpleDateFormat("HH:mm", Locale.CHINA)
        var day = ""
        for (r in rows) {
            val d = dayFmt.format(Date(r.createdAt))
            if (d != day) {
                day = d
                sb.append("\n## ").append(d).append("\n\n")
            }
            val score = if (r.total < 0) "未分析" else "${r.total} · ${r.grade}"
            val head = r.title.ifBlank { r.oneLine.take(30).ifBlank { "（无标题）" } }
            sb.append("### ").append(if (r.total < 0) "" else "[$score] ").append(head).append("\n\n")
            sb.append("- 来源：").append(r.appName.ifBlank { "未知" })
                .append(" · ").append(timeFmt.format(Date(r.createdAt)))
            if (r.mediaPath.isNotBlank()) sb.append(" · 带图")
            sb.append("\n")
            if (r.total >= 0) sb.append("- 评分：").append(score).append("\n")
            if (r.oneLine.isNotBlank()) sb.append("- 一句话：").append(r.oneLine).append("\n")
            if (r.flags.isNotEmpty()) sb.append("- 🚩 红旗：").append(r.flags.joinToString(" / ")).append("\n")
            val meta = try { db.itemMeta(r.id) } catch (_: Exception) { null }
            if (meta != null) {
                if (meta.author.isNotBlank()) sb.append("- 作者/站点：").append(meta.author).append("\n")
                if (meta.url.isNotBlank()) sb.append("- 原文：").append(meta.url).append("\n")
                if (meta.text.isNotBlank()) {
                    sb.append("\n> ").append(meta.text.replace("\n", "\n> ").take(2000)).append("\n")
                }
            }
            sb.append("\n---\n")
        }
        return sb.toString()
    }
}
