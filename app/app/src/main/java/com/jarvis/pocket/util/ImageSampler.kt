package com.jarvis.pocket.util

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import java.io.ByteArrayOutputStream
import java.io.File
import kotlin.math.max

/**
 * 图片采样与多模态上传压缩：
 * 1. 卡片页展示截图时按 maxEdge 采样，避免长截图原尺寸解码触发 OOM；
 * 2. 看图模型上传前缩放超大图并压缩 JPEG，减少体积与等待时间。
 */
object ImageSampler {

    fun decodeSampled(file: File, maxEdge: Int = 1600): Bitmap? {
        if (!file.exists() || file.length() == 0L) return null
        return try {
            val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            BitmapFactory.decodeFile(file.absolutePath, bounds)
            val w = bounds.outWidth
            val h = bounds.outHeight
            if (w <= 0 || h <= 0) return null
            var sample = 1
            while (max(w / sample, h / sample) > maxEdge) {
                sample *= 2
            }
            val opts = BitmapFactory.Options().apply {
                inSampleSize = sample
                inPreferredConfig = Bitmap.Config.RGB_565
            }
            BitmapFactory.decodeFile(file.absolutePath, opts)
        } catch (_: OutOfMemoryError) {
            null
        } catch (_: Exception) {
            null
        }
    }

    /** 返回 Pair(图片字节, MIME 类型)。 */
    fun compressForVision(file: File, maxEdge: Int = 1600, quality: Int = 82): Pair<ByteArray, String> {
        if (!file.exists() || file.length() == 0L) {
            throw IllegalArgumentException("图片文件不在了")
        }
        val origMime = if (file.name.endsWith(".png", true)) "image/png" else "image/jpeg"
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeFile(file.absolutePath, bounds)
        val w = bounds.outWidth
        val h = bounds.outHeight
        if (file.length() <= 300 * 1024L && w > 0 && h > 0 && max(w, h) <= maxEdge) {
            return file.readBytes() to origMime
        }

        val sampled = decodeSampled(file, maxEdge) ?: return file.readBytes() to origMime
        var target = sampled
        try {
            val curMax = max(sampled.width, sampled.height)
            if (curMax > maxEdge && curMax > 0) {
                val scale = maxEdge.toFloat() / curMax.toFloat()
                val nw = (sampled.width * scale).toInt().coerceAtLeast(1)
                val nh = (sampled.height * scale).toInt().coerceAtLeast(1)
                target = Bitmap.createScaledBitmap(sampled, nw, nh, true)
                if (target !== sampled) sampled.recycle()
            }
            val out = ByteArrayOutputStream()
            target.compress(Bitmap.CompressFormat.JPEG, quality, out)
            val compressed = out.toByteArray()
            return if (compressed.isNotEmpty() && compressed.size < file.length()) {
                compressed to "image/jpeg"
            } else {
                file.readBytes() to origMime
            }
        } catch (_: Exception) {
            return file.readBytes() to origMime
        } finally {
            if (!target.isRecycled) target.recycle()
        }
    }
}
