package com.jarvis.pocket.v2.util

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import java.io.ByteArrayOutputStream
import java.io.File

object ImageSampler {

    fun decodeSampled(file: File, maxSidePx: Int = 1440): Bitmap? {
        if (!file.exists()) return null
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeFile(file.absolutePath, bounds)
        val w = bounds.outWidth
        val h = bounds.outHeight
        if (w <= 0 || h <= 0) return null
        var sample = 1
        while (w / (sample * 2) >= maxSidePx || h / (sample * 2) >= maxSidePx) {
            sample *= 2
        }
        val opts = BitmapFactory.Options().apply {
            inSampleSize = sample
            inPreferredConfig = Bitmap.Config.RGB_565
        }
        return BitmapFactory.decodeFile(file.absolutePath, opts)
    }

    fun compressForVision(file: File, maxBytes: Int = 750 * 1024): Pair<ByteArray, String> {
        if (!file.exists()) throw IllegalArgumentException("图片文件不存在")
        val rawLen = file.length()
        if (rawLen in 1..maxBytes.toLong()) {
            val mime = if (file.name.lowercase().endsWith(".png")) "image/png" else "image/jpeg"
            return file.readBytes() to mime
        }
        val bmp = decodeSampled(file, 1440) ?: throw IllegalArgumentException("图片解码失败")
        return try {
            var q = 84
            var bytes: ByteArray
            do {
                val out = ByteArrayOutputStream()
                bmp.compress(Bitmap.CompressFormat.JPEG, q, out)
                bytes = out.toByteArray()
                q -= 12
            } while (bytes.size > maxBytes && q >= 40)
            bytes to "image/jpeg"
        } finally {
            if (!bmp.isRecycled) bmp.recycle()
        }
    }
}
