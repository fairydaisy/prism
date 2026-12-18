package com.jarvis.pocket.util

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.view.View
import com.jarvis.pocket.R
import java.io.File
import java.io.FileOutputStream
import java.util.UUID

/**
 * 把卡片页整页画成一张长图。
 * 直接量 View（高度 UNSPECIFIED）再 draw，不需要 WebView/截屏权限；
 * 太高的按 8000px 等比缩，避免一张图吃掉几百 MB 内存。
 */
object CardImage {

    private const val MAX_HEIGHT = 8000

    fun render(view: View, widthPx: Int, maxHeight: Int = MAX_HEIGHT): Bitmap {
        val w = if (widthPx > 0) widthPx else view.width.coerceAtLeast(1)
        view.measure(
            View.MeasureSpec.makeMeasureSpec(w, View.MeasureSpec.EXACTLY),
            View.MeasureSpec.makeMeasureSpec(0, View.MeasureSpec.UNSPECIFIED)
        )
        val h = view.measuredHeight.coerceAtLeast(1)
        view.layout(0, 0, w, h)

        val scale = if (h > maxHeight) maxHeight.toFloat() / h else 1f
        val outW = (w * scale).toInt().coerceAtLeast(1)
        val outH = (h * scale).toInt().coerceAtLeast(1)
        val bmp = Bitmap.createBitmap(outW, outH, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bmp)
        canvas.drawColor(view.context.getColor(R.color.bg))
        canvas.scale(scale, scale)
        view.draw(canvas)
        return bmp
    }

    /** 写到 cache/share；每次只留最新一张，别把缓存撑大。 */
    fun save(ctx: Context, bmp: Bitmap): File {
        val dir = File(ctx.cacheDir, "share").apply { mkdirs() }
        dir.listFiles()?.forEach { runCatching { it.delete() } }
        val f = File(dir, "card_" + UUID.randomUUID().toString().take(8) + ".png")
        FileOutputStream(f).use { bmp.compress(Bitmap.CompressFormat.PNG, 100, it) }
        return f
    }
}
