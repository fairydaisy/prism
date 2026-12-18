package com.jarvis.pocket.v2.util

import android.content.Context
import android.net.Uri
import android.os.Handler
import android.os.Looper
import com.google.mlkit.vision.common.InputImage
import com.google.mlkit.vision.text.TextRecognition
import com.google.mlkit.vision.text.TextRecognizer
import com.google.mlkit.vision.text.chinese.ChineseTextRecognizerOptions
import com.jarvis.pocket.v2.domain.capture.PrivacyRules
import java.io.File
import java.util.concurrent.CountDownLatch
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger

object OcrEngine {

    private const val TIMEOUT_SECONDS = 25L
    private const val IDLE_CLOSE_MS = 45_000L

    private val ocrExecutor = Executors.newSingleThreadExecutor { r ->
        Thread(r, "jarvis-v2-ocr").apply { isDaemon = true }
    }
    private val mainHandler = Handler(Looper.getMainLooper())
    private val clientLock = Any()
    private var client: TextRecognizer? = null
    private val inFlight = AtomicInteger(0)

    private val idleCloseTask = Runnable {
        synchronized(clientLock) {
            if (inFlight.get() == 0 && client != null) {
                runCatching { client?.close() }
                client = null
            }
        }
    }

    private fun acquire(): TextRecognizer = synchronized(clientLock) {
        mainHandler.removeCallbacks(idleCloseTask)
        client ?: TextRecognition.getClient(ChineseTextRecognizerOptions.Builder().build()).also {
            client = it
        }
    }

    fun recognizeSingle(ctx: Context, file: File): String {
        if (!file.exists()) return ""
        val appCtx = ctx.applicationContext
        return try {
            ocrExecutor.submit<String> { runOnce(appCtx, file) }.get(TIMEOUT_SECONDS + 5, TimeUnit.SECONDS)
        } catch (e: Exception) {
            Logx.e("OCR failed: ${e.message}")
            ""
        }
    }

    fun recognizeBatch(ctx: Context, paths: List<String>): String {
        val parts = ArrayList<String>()
        var lastNorm = ""
        for (p in paths) {
            val one = recognizeSingle(ctx, File(p))
            if (one.length < 10) continue
            val norm = one.replace(Regex("\\s+"), "")
            if (lastNorm.isNotEmpty() && PrivacyRules.isNearlySame(lastNorm, norm)) continue
            lastNorm = norm
            parts.add(one)
        }
        return parts.joinToString("\n\n").trim()
    }

    private fun runOnce(ctx: Context, file: File): String {
        inFlight.incrementAndGet()
        return try {
            val image = InputImage.fromFilePath(ctx, Uri.fromFile(file))
            val latch = CountDownLatch(1)
            val holder = arrayOf("")
            acquire().process(image)
                .addOnSuccessListener { res ->
                    holder[0] = res.textBlocks.flatMap { it.lines }.joinToString("\n") { it.text }.trim()
                    latch.countDown()
                }
                .addOnFailureListener { latch.countDown() }
            latch.await(TIMEOUT_SECONDS, TimeUnit.SECONDS)
            holder[0]
        } catch (e: Exception) {
            Logx.e("OCR error: ${e.message}")
            ""
        } finally {
            if (inFlight.decrementAndGet() <= 0) {
                mainHandler.removeCallbacks(idleCloseTask)
                mainHandler.postDelayed(idleCloseTask, IDLE_CLOSE_MS)
            }
        }
    }
}
