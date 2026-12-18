package com.jarvis.pocket.v2.util

import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Typeface
import android.text.Layout
import android.text.StaticLayout
import android.text.TextPaint
import androidx.core.content.FileProvider
import com.jarvis.pocket.v2.domain.model.AnalysisRecord
import com.jarvis.pocket.v2.domain.model.ArchiveItem
import java.io.File
import java.io.FileOutputStream

/** 极简工具风长图卡片导出（默认隐去作者隐私名称，适合发朋友圈/备忘录）。 */
object CardImageRenderer {

    fun shareLongImage(ctx: Context, item: ArchiveItem, rec: AnalysisRecord): Boolean {
        val bmp = render(item, rec)
        return try {
            val dir = File(ctx.cacheDir, "share").apply { mkdirs() }
            val file = File(dir, "card_${item.id}_${System.currentTimeMillis()}.png")
            FileOutputStream(file).use { bmp.compress(Bitmap.CompressFormat.PNG, 95, it) }
            val uri = FileProvider.getUriForFile(ctx, ctx.packageName + ".fileprovider", file)
            val intent = Intent(Intent.ACTION_SEND).apply {
                type = "image/png"
                putExtra(Intent.EXTRA_STREAM, uri)
                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            }
            ctx.startActivity(Intent.createChooser(intent, "分享认知卡片"))
            true
        } catch (e: Exception) {
            Logx.e("share card image error: ${e.message}")
            false
        } finally {
            if (!bmp.isRecycled) bmp.recycle()
        }
    }

    private fun render(item: ArchiveItem, rec: AnalysisRecord): Bitmap {
        val w = 1080
        val pad = 72
        val innerW = w - pad * 2
        val ink = Color.parseColor("#14171F")
        val sub = Color.parseColor("#5D6475")
        val accent = Color.parseColor("#4F5BD5")
        val bg = Color.parseColor("#F7F8FA")
        val cardBg = Color.WHITE

        val titlePaint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
            color = ink
            textSize = 48f
            typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
        }
        val scorePaint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
            color = accent
            textSize = 56f
            typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
        }
        val leadPaint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
            color = ink
            textSize = 38f
        }
        val labelPaint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
            color = sub
            textSize = 30f
            typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
        }
        val bodyPaint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
            color = ink
            textSize = 34f
        }
        val footPaint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
            color = sub
            textSize = 26f
        }

        val layouts = ArrayList<Pair<StaticLayout, Float>>()
        var y = 110f

        fun push(text: String, paint: TextPaint, gapAfter: Float) {
            if (text.isBlank()) return
            val l = StaticLayout.Builder.obtain(text, 0, text.length, paint, innerW - 48)
                .setLineSpacing(10f, 1f)
                .build()
            layouts.add(l to y)
            y += l.height + gapAfter
        }

        push(item.appName.ifBlank { "内容归档" }, footPaint, 16f)
        push(item.title.ifBlank { rec.card.optString("oneLine").take(24) }, titlePaint, 24f)
        if (rec.total >= 0) {
            push("${rec.total} · ${rec.grade}", scorePaint, 24f)
        }
        val oneLine = rec.card.optString("oneLine").trim()
        if (oneLine.isNotBlank()) push("「$oneLine」", leadPaint, 30f)

        val secs = rec.card.optJSONObject("sections")
        if (secs != null) {
            val it = secs.keys()
            while (it.hasNext()) {
                val k = it.next()
                val v = secs.optString(k).trim()
                if (v.isBlank() || v == "null") continue
                push(k, labelPaint, 8f)
                push(v, bodyPaint, 26f)
            }
        }
        val action = rec.card.optString("action").trim()
        if (action.isNotBlank()) {
            push("行动建议", labelPaint, 8f)
            push(action, bodyPaint, 28f)
        }
        push("Jarvis Pocket · 认知滤镜", footPaint, 60f)

        val totalH = (y + 60f).toInt().coerceAtLeast(800)
        val bmp = Bitmap.createBitmap(w, totalH, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bmp)
        canvas.drawColor(bg)
        val cardPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = cardBg }
        canvas.drawRoundRect(36f, 44f, (w - 36).toFloat(), (totalH - 44).toFloat(), 32f, 32f, cardPaint)
        for ((l, ly) in layouts) {
            canvas.save()
            canvas.translate(pad + 24f, ly)
            l.draw(canvas)
            canvas.restore()
        }
        return bmp
    }
}
