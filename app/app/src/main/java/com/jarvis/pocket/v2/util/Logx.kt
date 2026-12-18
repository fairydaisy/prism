package com.jarvis.pocket.v2.util

import android.content.Context
import android.util.Log
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

object Logx {

    private const val TAG = "JarvisV2"
    private const val MAX_BYTES = 192 * 1024L
    private val lock = Any()

    @Volatile
    private var file: File? = null

    fun init(ctx: Context) {
        if (file == null) {
            synchronized(lock) {
                if (file == null) {
                    val dir = File(ctx.applicationContext.filesDir, "logs").apply { mkdirs() }
                    file = File(dir, "jarvis-v2.log")
                }
            }
        }
    }

    fun i(msg: String) = append("I", msg)
    fun e(msg: String) = append("E", msg)

    private fun append(level: String, msg: String) {
        if (level == "E") Log.e(TAG, msg) else Log.i(TAG, msg)
        val f = file ?: return
        val ts = SimpleDateFormat("MM-dd HH:mm:ss", Locale.CHINA).format(Date())
        val line = "$ts $level $msg\n"
        synchronized(lock) {
            try {
                if (f.exists() && f.length() > MAX_BYTES) {
                    val kept = f.readLines().takeLast(200).joinToString("\n") + "\n"
                    f.writeText(kept, Charsets.UTF_8)
                }
                f.appendText(line, Charsets.UTF_8)
            } catch (_: Exception) {
            }
        }
    }

    fun tail(lines: Int = 120): String {
        val f = file ?: return ""
        return synchronized(lock) {
            try {
                if (!f.exists()) "" else f.readLines().takeLast(lines).joinToString("\n")
            } catch (_: Exception) {
                ""
            }
        }
    }

    fun clear() {
        val f = file ?: return
        synchronized(lock) {
            runCatching { f.writeText("", Charsets.UTF_8) }
        }
    }
}
