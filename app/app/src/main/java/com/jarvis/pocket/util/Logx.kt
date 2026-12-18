package com.jarvis.pocket.util

import android.content.Context
import android.util.Log
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * 线程安全的双写日志：adb logcat（tag = Jarvis）+ 应用私有目录 jarvis.log。
 * 真机联调时优先看 logcat；用户反馈问题时让他长按「设置」把日志念给你。
 */
object Logx {

    private const val TAG = "Jarvis"
    private const val MAX_BYTES = 256 * 1024L
    private val lock = Any()
    private var file: File? = null
    private val fmt = SimpleDateFormat("MM-dd HH:mm:ss", Locale.US)

    fun init(ctx: Context) {
        synchronized(lock) {
            if (file == null) file = File(ctx.applicationContext.filesDir, "jarvis.log")
        }
    }

    fun i(msg: String) = write(false, msg)

    fun e(msg: String) = write(true, msg)

    private fun write(isError: Boolean, msg: String) {
        if (isError) Log.e(TAG, msg) else Log.i(TAG, msg)
        synchronized(lock) {
            val f = file ?: return
            try {
                if (f.length() > MAX_BYTES) f.writeText("")
                f.appendText("${fmt.format(Date())} ${if (isError) "E" else "I"} $msg\n")
            } catch (_: Exception) {
            }
        }
    }

    fun tail(lines: Int = 80): String {
        synchronized(lock) {
            val f = file ?: return ""
            return try {
                if (!f.exists()) "" else f.readLines().takeLast(lines).joinToString("\n")
            } catch (e: Exception) {
                "读日志失败：${e.message}"
            }
        }
    }

    fun clear() {
        synchronized(lock) {
            try {
                file?.writeText("")
            } catch (_: Exception) {
            }
        }
    }

    fun path(): String {
        synchronized(lock) {
            return file?.absolutePath ?: "(未初始化)"
        }
    }
}
