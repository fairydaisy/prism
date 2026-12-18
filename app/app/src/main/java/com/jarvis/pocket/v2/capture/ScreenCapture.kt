package com.jarvis.pocket.v2.capture

import android.accessibilityservice.AccessibilityService
import android.accessibilityservice.AccessibilityService.ScreenshotResult
import android.content.Context
import android.graphics.Bitmap
import android.os.Build
import android.view.Display
import android.view.WindowInsets
import android.view.WindowManager
import com.jarvis.pocket.v2.util.Logx
import java.io.File
import java.io.FileOutputStream
import java.util.concurrent.CountDownLatch
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit

object ScreenCapture {

    private const val MIN_GAP_MS = 950L

    @Volatile
    private var lastAt = 0L

    private val shotExecutor = Executors.newSingleThreadExecutor { r ->
        Thread(r, "jarvis-v2-shot").apply { isDaemon = true }
    }

    fun grab(service: AccessibilityService, force: Boolean = false): Bitmap? {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.R) return null
        val now = System.currentTimeMillis()
        if (!force && now - lastAt < MIN_GAP_MS) {
            runCatching { Thread.sleep(MIN_GAP_MS - (now - lastAt)) }
        }
        val raw = runCatching { takeOnce(service) }.getOrNull() ?: return null
        val cropped = cropSystemBars(raw, service)
        if (cropped !== raw && !raw.isRecycled) raw.recycle()
        lastAt = System.currentTimeMillis()
        return cropped
    }

    private fun takeOnce(service: AccessibilityService): Bitmap? {
        val latch = CountDownLatch(1)
        var result: Bitmap? = null
        service.takeScreenshot(
            Display.DEFAULT_DISPLAY,
            shotExecutor,
            object : AccessibilityService.TakeScreenshotCallback {
                override fun onSuccess(screenshot: ScreenshotResult) {
                    try {
                        val hb = screenshot.hardwareBuffer
                        val wrapped = Bitmap.wrapHardwareBuffer(hb, screenshot.colorSpace)
                        result = wrapped?.copy(Bitmap.Config.ARGB_8888, false)
                        hb.close()
                    } catch (e: Exception) {
                        Logx.e("screenshot convert error: ${e.message}")
                    } finally {
                        latch.countDown()
                    }
                }

                override fun onFailure(errorCode: Int) {
                    Logx.e("screenshot failed: code=$errorCode")
                    latch.countDown()
                }
            }
        )
        latch.await(4, TimeUnit.SECONDS)
        return result
    }

    private fun cropSystemBars(src: Bitmap, service: AccessibilityService): Bitmap {
        var top = 0
        var bottom = 0
        runCatching {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                val wm = service.getSystemService(Context.WINDOW_SERVICE) as WindowManager
                val insets = wm.currentWindowMetrics.windowInsets
                    .getInsetsIgnoringVisibility(WindowInsets.Type.systemBars())
                top = insets.top
                bottom = insets.bottom
            }
        }
        val h = src.height
        val w = src.width
        val t = if (top in 0 until h / 4) top else (h * 0.045f).toInt()
        val b = if (bottom in 0 until h / 4) bottom else (h * 0.03f).toInt()
        val safeTop = t.coerceIn(0, h - 2)
        val safeBottom = b.coerceIn(0, h - safeTop - 2)
        return runCatching { Bitmap.createBitmap(src, 0, safeTop, w, h - safeTop - safeBottom) }
            .getOrDefault(src)
    }

    fun saveJpeg(ctx: Context, bmp: Bitmap): File? {
        return try {
            val dir = File(ctx.filesDir, "media").apply { mkdirs() }
            val f = File(dir, "shot_${System.currentTimeMillis()}.jpg")
            FileOutputStream(f).use { bmp.compress(Bitmap.CompressFormat.JPEG, 84, it) }
            f
        } catch (e: Exception) {
            Logx.e("save shot error: ${e.message}")
            null
        }
    }
}
