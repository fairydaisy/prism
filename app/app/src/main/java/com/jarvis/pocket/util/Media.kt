package com.jarvis.pocket.util

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import java.io.File

/** 把用户选的图片/文件落到私有目录：图片压到 ≤1024px 的 JPEG，文件原样拷。 */
object Media {

    private const val MAX_FILE = 1024 * 1024

    fun dir(ctx: Context): File = File(ctx.filesDir, "media").apply { mkdirs() }

    fun saveImage(ctx: Context, uri: Uri): File {
        val raw = readBytes(ctx, uri) ?: throw IllegalStateException("读不到这张图")
        val opts = BitmapFactory.Options()
        opts.inJustDecodeBounds = true
        BitmapFactory.decodeByteArray(raw, 0, raw.size, opts)
        var sample = 1
        while (opts.outWidth / (sample * 2) >= 1024 || opts.outHeight / (sample * 2) >= 1024) sample *= 2
        val real = BitmapFactory.Options().apply { inSampleSize = sample }
        val bmp: Bitmap = BitmapFactory.decodeByteArray(raw, 0, raw.size, real)
            ?: throw IllegalStateException("这张图解不出来")
        val out = File(dir(ctx), "img_" + System.currentTimeMillis() + ".jpg")
        out.outputStream().use { bmp.compress(Bitmap.CompressFormat.JPEG, 86, it) }
        if (!bmp.isRecycled) bmp.recycle()
        return out
    }

    /** 返回 null 表示不支持或太大。 */
    fun saveTextFile(ctx: Context, uri: Uri): Pair<File, String>? {
        val bytes = readBytes(ctx, uri) ?: return null
        if (bytes.size > MAX_FILE) return null
        val name = displayName(ctx, uri)
        val lower = name.lowercase()
        val content = try {
            String(bytes, Charsets.UTF_8)
        } catch (_: Exception) {
            return null
        }
        if (lower.endsWith(".html") || lower.endsWith(".htm")) {
            val text = content
                .replace(Regex("<script[\\s\\S]*?</script>", RegexOption.IGNORE_CASE), " ")
                .replace(Regex("<style[\\s\\S]*?</style>", RegexOption.IGNORE_CASE), " ")
                .replace(Regex("<[^>]+>"), " ")
                .replace(Regex("\\s+"), " ")
                .trim()
            val out = File(dir(ctx), "txt_" + System.currentTimeMillis() + ".txt")
            out.writeText(text)
            return out to text
        }
        val out = File(dir(ctx), "txt_" + System.currentTimeMillis() + ".txt")
        out.writeText(content)
        return out to content
    }

    /** 读一个小的纯文本文件（技能文件等），超过 max 字节返回 null。 */
    fun readSmall(ctx: Context, uri: Uri, max: Int = 512 * 1024): ByteArray? {
        val bytes = readBytes(ctx, uri) ?: return null
        return if (bytes.size > max) null else bytes
    }

    fun displayName(ctx: Context, uri: Uri): String {
        return try {
            ctx.contentResolver.query(uri, null, null, null, null)?.use { c ->
                val idx = c.getColumnIndex(android.provider.OpenableColumns.DISPLAY_NAME)
                if (idx >= 0 && c.moveToFirst()) c.getString(idx) else null
            } ?: "file"
        } catch (_: Exception) {
            "file"
        }
    }

    private fun readBytes(ctx: Context, uri: Uri): ByteArray? {
        try {
            ctx.contentResolver.openInputStream(uri)?.use { return it.readBytes() }
            Logx.e("读文件：openInputStream 返回 null，uri=$uri")
        } catch (e: Exception) {
            Logx.e("读文件失败：${e.javaClass.simpleName}: ${e.message}，uri=$uri")
        }
        // 兜底：content 打不开时按真实路径读（有些 ROM 的分享不带读权限）
        val path = uri.path ?: return null
        return try {
            File(path).takeIf { it.isFile }?.readBytes()
        } catch (_: Exception) {
            null
        }
    }

    /** 清理超过 days 天、且没有被任何记录引用的本地媒体文件（自己留的截图）。 */
    fun cleanupOld(ctx: Context, days: Int = 7) {
        try {
            val cutoff = System.currentTimeMillis() - days * 24L * 3600 * 1000
            val keep = com.jarvis.pocket.data.Db.get(ctx).mediaPaths()
            dir(ctx).listFiles()?.forEach { f ->
                if (f.isFile && f.lastModified() < cutoff && f.absolutePath !in keep) f.delete()
            }
        } catch (_: Exception) {
        }
    }
}
