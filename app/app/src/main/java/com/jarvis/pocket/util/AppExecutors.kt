package com.jarvis.pocket.util

import android.os.Handler
import android.os.Looper
import java.util.concurrent.ExecutorService
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicInteger

/**
 * 统一有界线程池，避免裸 Thread 泛滥与并发 OCR 内存峰值。
 */
object AppExecutors {

    const val OCR_THREAD_PREFIX = "jarvis-ocr-"

    private fun namedFactory(prefix: String): (Runnable) -> Thread {
        val seq = AtomicInteger(1)
        return { r ->
            Thread(r, "$prefix${seq.getAndIncrement()}").apply { isDaemon = false }
        }
    }

    /** 数据库读写、文件与导出任务 */
    val io: ExecutorService = Executors.newFixedThreadPool(3, namedFactory("jarvis-io-"))

    /** 大模型请求、网页抓取、笔记 Webhook 与技能广场网络请求 */
    val net: ExecutorService = Executors.newFixedThreadPool(3, namedFactory("jarvis-net-"))

    /** 离线中文 OCR 串行队列，避免多图并发识别触发 OOM */
    val ocr: ExecutorService = Executors.newSingleThreadExecutor(namedFactory(OCR_THREAD_PREFIX))

    /** 主线程 Handler */
    val main: Handler = Handler(Looper.getMainLooper())

    fun isOnOcrThread(): Boolean = Thread.currentThread().name.startsWith(OCR_THREAD_PREFIX)

    fun onMain(block: () -> Unit) {
        if (Looper.myLooper() == Looper.getMainLooper()) {
            block()
        } else {
            main.post(block)
        }
    }
}
