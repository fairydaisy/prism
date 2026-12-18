package com.jarvis.pocket.util

import android.content.Context
import android.net.Uri
import com.google.mlkit.vision.common.InputImage
import com.google.mlkit.vision.text.TextRecognition
import com.google.mlkit.vision.text.TextRecognizer
import com.google.mlkit.vision.text.chinese.ChineseTextRecognizerOptions
import java.io.File
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger

/**
 * 离线 OCR：把截图/录屏帧里的中文读成文字。
 *
 * 复用同一个 [TextRecognizer] 客户端（闲置 45 秒后自动释放），并统一经由 [AppExecutors.ocr] 串行调度，
 * 避免连拍场景下模型反复冷启动及并发大图触发 OOM。
 */
object Ocr {

    private const val TIMEOUT_SECONDS = 25L
    private const val IDLE_CLOSE_MS = 45_000L

    private val clientLock = Any()
    private var client: TextRecognizer? = null
    private val inFlight = AtomicInteger(0)

    private val idleCloseTask = Runnable {
        synchronized(clientLock) {
            if (inFlight.get() == 0 && client != null) {
                runCatching { client?.close() }
                client = null
                Logx.i("OCR 客户端闲置释放")
            }
        }
    }

    private fun acquireClient(): TextRecognizer = synchronized(clientLock) {
        AppExecutors.main.removeCallbacks(idleCloseTask)
        client ?: TextRecognition.getClient(ChineseTextRecognizerOptions.Builder().build()).also {
            client = it
        }
    }

    private fun scheduleIdleClose() {
        AppExecutors.main.removeCallbacks(idleCloseTask)
        AppExecutors.main.postDelayed(idleCloseTask, IDLE_CLOSE_MS)
    }

    fun release() {
        AppExecutors.main.removeCallbacks(idleCloseTask)
        synchronized(clientLock) {
            runCatching { client?.close() }
            client = null
        }
    }

    fun recognize(ctx: Context, file: File): String {
        if (!file.exists()) return ""
        if (AppExecutors.isOnOcrThread()) {
            return runRecognize(ctx.applicationContext, file)
        }
        val appCtx = ctx.applicationContext
        return try {
            AppExecutors.ocr.submit<String> {
                runRecognize(appCtx, file)
            }.get(TIMEOUT_SECONDS + 5, TimeUnit.SECONDS)
        } catch (e: Exception) {
            Logx.e("OCR 调度失败：${e.javaClass.simpleName}: ${e.message}")
            ""
        }
    }

    private fun runRecognize(ctx: Context, file: File): String {
        inFlight.incrementAndGet()
        return try {
            val image = InputImage.fromFilePath(ctx, Uri.fromFile(file))
            val recognizer = acquireClient()
            val latch = CountDownLatch(1)
            val holder = arrayOf("")
            recognizer.process(image)
                .addOnSuccessListener { result ->
                    holder[0] = result.textBlocks
                        .flatMap { it.lines }
                        .joinToString("\n") { it.text }
                        .trim()
                    latch.countDown()
                }
                .addOnFailureListener { latch.countDown() }
            latch.await(TIMEOUT_SECONDS, TimeUnit.SECONDS)
            holder[0]
        } catch (e: Exception) {
            Logx.e("OCR 失败：${e.javaClass.simpleName}: ${e.message}")
            ""
        } finally {
            if (inFlight.decrementAndGet() <= 0) {
                scheduleIdleClose()
            }
        }
    }
}
