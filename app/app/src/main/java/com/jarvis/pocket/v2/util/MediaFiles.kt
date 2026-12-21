package com.jarvis.pocket.v2.util

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import android.provider.OpenableColumns
import com.jarvis.pocket.v2.data.AppDatabase
import java.io.File

object MediaFiles {

    private const val MAX_TEXT_BYTES = 1024 * 1024

    fun dir(ctx: Context): File = File(ctx.applicationContext.filesDir, "media").apply { mkdirs() }

    fun saveImage(ctx: Context, uri: Uri): File {
        val raw = readBytes(ctx, uri) ?: throw IllegalStateException("无法读取图片")
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeByteArray(raw, 0, raw.size, bounds)
        var sample = 1
        while (bounds.outWidth / (sample * 2) >= 1440 || bounds.outHeight / (sample * 2) >= 1440) sample *= 2
        val bmp = BitmapFactory.decodeByteArray(raw, 0, raw.size, BitmapFactory.Options().apply {
            inSampleSize = sample
        }) ?: throw IllegalStateException("图片解码失败")
        val out = File(dir(ctx), "img_${System.currentTimeMillis()}_${(100..999).random()}.jpg")
        out.outputStream().use { bmp.compress(Bitmap.CompressFormat.JPEG, 86, it) }
        if (!bmp.isRecycled) bmp.recycle()
        return out
    }

    fun readTextFile(ctx: Context, uri: Uri): Pair<String, String>? {
        val bytes = readBytes(ctx, uri) ?: return null
        if (bytes.size > MAX_TEXT_BYTES) return null
        val name = displayName(ctx, uri)
        val raw = runCatching { String(bytes, Charsets.UTF_8) }.getOrNull() ?: return null
        val text = if (name.lowercase().endsWith(".html") || name.lowercase().endsWith(".htm")) {
            raw.replace(Regex("<script[\\s\\S]*?</script>", RegexOption.IGNORE_CASE), " ")
                .replace(Regex("<style[\\s\\S]*?</style>", RegexOption.IGNORE_CASE), " ")
                .replace(Regex("<[^>]+>"), " ")
                .replace(Regex("\\s+"), " ")
                .trim()
        } else {
            raw
        }
        return name to text
    }

    fun readSmallText(ctx: Context, uri: Uri, maxBytes: Int = 512 * 1024): String? {
        val bytes = readBytes(ctx, uri) ?: return null
        if (bytes.size > maxBytes) return null
        return runCatching { String(bytes, Charsets.UTF_8).removePrefix("\uFEFF") }.getOrNull()
    }

    fun displayName(ctx: Context, uri: Uri): String {
        return runCatching {
            ctx.contentResolver.query(uri, null, null, null, null)?.use { c ->
                val idx = c.getColumnIndex(OpenableColumns.DISPLAY_NAME)
                if (idx >= 0 && c.moveToFirst()) c.getString(idx) else null
            }
        }.getOrNull().orEmpty().ifBlank { "file" }
    }

    private fun readBytes(ctx: Context, uri: Uri): ByteArray? {
        runCatching {
            ctx.contentResolver.openInputStream(uri)?.use { return it.readBytes() }
        }
        val p = uri.path ?: return null
        return runCatching { File(p).takeIf { it.isFile }?.readBytes() }.getOrNull()
    }

    fun deletePaths(ctx: Context, paths: Collection<String>) {
        if (paths.isEmpty()) return
        runCatching {
            val base = dir(ctx).canonicalPath + File.separator
            for (raw in paths) {
                if (raw.isBlank()) continue
                val f = File(raw)
                val canon = runCatching { f.canonicalPath }.getOrNull() ?: continue
                if (canon.startsWith(base) && f.isFile) {
                    runCatching { f.delete() }
                }
            }
        }
    }

    fun cleanupUnreferenced(ctx: Context, days: Int = 7) {
        runCatching {
            val cutoff = System.currentTimeMillis() - days * 24L * 3600L * 1000L
            val keep = AppDatabase.get(ctx).mediaPaths()
            dir(ctx).listFiles()?.forEach { f ->
                if (f.isFile && f.lastModified() < cutoff && f.absolutePath !in keep) f.delete()
            }
        }
    }
}
