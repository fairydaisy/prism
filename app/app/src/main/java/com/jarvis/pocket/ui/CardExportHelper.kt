package com.jarvis.pocket.ui

import android.app.AlertDialog
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.widget.LinearLayout
import android.widget.Toast
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.FileProvider
import com.jarvis.pocket.data.Db
import com.jarvis.pocket.skill.Engine
import com.jarvis.pocket.util.AppExecutors
import com.jarvis.pocket.util.CardImage
import com.jarvis.pocket.util.NoteSync

/**
 * 卡片页导出与同步辅助：复制全文/Markdown、推送笔记库、长图分享（全部避开主线程数据库 I/O）。
 */
object CardExportHelper {

    fun copyText(ctx: Context, text: String) {
        if (text.isBlank()) {
            Toast.makeText(ctx, "这条没有可复制的正文", Toast.LENGTH_SHORT).show()
            return
        }
        val cm = ctx.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
        cm.setPrimaryClip(ClipData.newPlainText("大肥鱼", text))
        Toast.makeText(ctx, "全文已复制（" + text.length + " 字）", Toast.LENGTH_SHORT).show()
    }

    fun copyFullAsync(activity: AppCompatActivity, db: Db, itemId: Long) {
        AppExecutors.io.execute {
            val meta = db.itemMeta(itemId)
            val card = if (meta != null && meta.text.isBlank()) db.latestCard(itemId) else null
            activity.runOnUiThread {
                if (activity.isFinishing || activity.isDestroyed) return@runOnUiThread
                if (meta == null) {
                    Toast.makeText(activity, "这条找不到了", Toast.LENGTH_SHORT).show()
                    return@runOnUiThread
                }
                val body = StringBuilder()
                body.append(meta.title.ifBlank { "（无标题）" }).append("\n\n")
                if (meta.text.isNotBlank()) {
                    body.append(meta.text)
                } else if (card != null) {
                    body.append("【").append(card.optString("oneLine")).append("】\n")
                    body.append(card.optInt("total", -1)).append(" 分 · ").append(card.optString("grade")).append("\n")
                }
                if (meta.url.isNotBlank()) body.append("\n\n原文：").append(meta.url)
                copyText(activity, body.toString().trim())
            }
        }
    }

    fun pushNote(
        activity: AppCompatActivity,
        db: Db,
        itemId: Long,
        selectedSkillId: String?,
        compareId: String
    ) {
        val cfg = NoteSync.get(activity)
        if (!cfg.ready) {
            AlertDialog.Builder(activity)
                .setTitle("保存到笔记库")
                .setItems(arrayOf("复制为 Markdown 笔记", "去配置 Obsidian / Flomo / Webhook")) { _, which ->
                    if (which == 0) {
                        AppExecutors.io.execute {
                            val meta = db.itemMeta(itemId)
                            val all = db.allAnalyses(itemId)
                            val rec = all.firstOrNull { it.skillId == selectedSkillId } ?: all.firstOrNull()
                            val skName = if (rec != null) {
                                Engine.loadSkills(activity).firstOrNull { it.id == rec.skillId }?.name ?: ""
                            } else {
                                ""
                            }
                            val md = if (meta != null && rec != null) {
                                NoteSync.formatCardMarkdown(meta, rec.card, skName, rec.createdAt)
                            } else {
                                ""
                            }
                            activity.runOnUiThread {
                                if (activity.isFinishing || activity.isDestroyed) return@runOnUiThread
                                if (md.isBlank()) {
                                    Toast.makeText(activity, "没有可导出的卡片内容", Toast.LENGTH_SHORT).show()
                                } else {
                                    copyText(activity, md)
                                }
                            }
                        }
                    } else {
                        activity.startActivity(Intent(activity, SettingsActivity::class.java))
                    }
                }
                .setNegativeButton("算了", null)
                .show()
            return
        }
        Toast.makeText(activity, "正在推送到 ${NoteSync.modeLabel(cfg.mode)}…", Toast.LENGTH_SHORT).show()
        val skill = if (selectedSkillId == compareId) null else selectedSkillId
        AppExecutors.net.execute {
            val (_, msg) = NoteSync.push(activity.applicationContext, itemId, skill)
            activity.runOnUiThread {
                if (!activity.isFinishing && !activity.isDestroyed) {
                    Toast.makeText(activity, msg, Toast.LENGTH_LONG).show()
                }
            }
        }
    }

    fun shareLongImage(
        activity: AppCompatActivity,
        container: LinearLayout,
        db: Db?,
        itemId: Long
    ) {
        val dlg = AlertDialog.Builder(activity)
            .setMessage("正在生成长图…")
            .setCancelable(false)
            .create()
        dlg.show()
        container.post {
            val bmp: Bitmap? = try {
                CardImage.render(container, container.width.coerceAtLeast(1))
            } catch (_: Exception) {
                null
            }
            if (bmp == null) {
                runCatching { dlg.dismiss() }
                Toast.makeText(activity, "长图生成失败", Toast.LENGTH_SHORT).show()
                return@post
            }
            AppExecutors.io.execute {
                try {
                    val f = CardImage.save(activity, bmp)
                    val uri = FileProvider.getUriForFile(activity, activity.packageName + ".fileprovider", f)
                    val title = if (db == null) ExampleCard.TITLE else db.itemTitle(itemId)
                    activity.runOnUiThread {
                        runCatching { dlg.dismiss() }
                        if (activity.isFinishing || activity.isDestroyed) return@runOnUiThread
                        val send = Intent(Intent.ACTION_SEND).apply {
                            type = "image/png"
                            putExtra(Intent.EXTRA_STREAM, uri)
                            if (title.isNotBlank()) putExtra(Intent.EXTRA_TEXT, title)
                            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                        }
                        try {
                            activity.startActivity(Intent.createChooser(send, "分享长图"))
                        } catch (_: Exception) {
                            Toast.makeText(activity, "没有能分享的 App", Toast.LENGTH_SHORT).show()
                        }
                    }
                } catch (e: Exception) {
                    activity.runOnUiThread {
                        runCatching { dlg.dismiss() }
                        if (!activity.isFinishing && !activity.isDestroyed) {
                            Toast.makeText(activity, "分享失败：" + (e.message ?: ""), Toast.LENGTH_SHORT).show()
                        }
                    }
                }
            }
        }
    }
}
