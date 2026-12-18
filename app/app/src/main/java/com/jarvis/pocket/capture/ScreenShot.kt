package com.jarvis.pocket.capture

import android.accessibilityservice.AccessibilityService
import android.accessibilityservice.AccessibilityService.ScreenshotResult
import android.content.Context
import android.graphics.Bitmap
import android.os.Build
import android.view.WindowInsets
import android.view.WindowManager
import com.jarvis.pocket.util.Logx
import java.io.File
import java.io.FileOutputStream
import java.util.concurrent.CountDownLatch
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit

/**
 * 无障碍截图：Android 11（API 30）起，AccessibilityService 可以直接截当前屏，
 * 不需要录屏授权、不需要悬浮窗。
 *
 * 只在用户点桌宠时截一张，不常驻、不后台截屏。
 */
object ScreenShot {

    private const val MIN_GAP_MS = 1000L

    @Volatile
    private var lastAt = 0L

    private val shotExecutor = Executors.newSingleThreadExecutor { r ->
        Thread(r, "jarvis-shot").apply { isDaemon = true }
    }

    /**
     * 截当前显示（已裁掉状态栏与底部导航条）。调用方使用完毕应主动 recycle 返回的 Bitmap。
     */
    fun grab(service: AccessibilityService, force: Boolean = false): Bitmap? {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.R) {
            Logx.e("截图：Android 11 以下不支持，请手动截图分享")
            return null
        }

        val now = System.currentTimeMillis()
        if (!force && now - lastAt < MIN_GAP_MS) {
            try {
                Thread.sleep(MIN_GAP_MS - (now - lastAt))
            } catch (_: InterruptedException) {
            }
        }

        val out = try {
            takeIt(service)
        } catch (e: Exception) {
            Logx.e("截图异常：${e.javaClass.simpleName}: ${e.message}")
            null
        } ?: return null

        val cropped = crop(out, service)
        if (cropped !== out && !out.isRecycled) out.recycle()
        lastAt = System.currentTimeMillis()
        Logx.i("截图 ${cropped.width}x${cropped.height}")
        return cropped
    }

    private fun takeIt(service: AccessibilityService): Bitmap? {
        val latch = CountDownLatch(1)
        var result: Bitmap? = null
        service.takeScreenshot(
            android.view.Display.DEFAULT_DISPLAY,
            shotExecutor,
            object : AccessibilityService.TakeScreenshotCallback {
                override fun onSuccess(screenshot: ScreenshotResult) {
                    try {
                        val hb = screenshot.hardwareBuffer
                        val cs = screenshot.colorSpace
                        val wrapped = Bitmap.wrapHardwareBuffer(hb, cs)
                        result = wrapped?.copy(Bitmap.Config.ARGB_8888, false)
                        hb.close()
                    } catch (e: Exception) {
                        Logx.e("截图转换失败：${e.message}")
                    } finally {
                        latch.countDown()
                    }
                }

                override fun onFailure(errorCode: Int) {
                    Logx.e("截图失败：errorCode=$errorCode")
                    latch.countDown()
                }
            }
        )
        latch.await(4, TimeUnit.SECONDS)
        return result
    }

    /** 裁掉状态栏和底部导航条 */
    private fun crop(src: Bitmap, service: AccessibilityService): Bitmap {
        var top = 0
        var bottom = 0
        try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                val wm = service.getSystemService(Context.WINDOW_SERVICE) as WindowManager
                val insets = wm.currentWindowMetrics.windowInsets
                    .getInsetsIgnoringVisibility(WindowInsets.Type.systemBars())
                top = insets.top
                bottom = insets.bottom
            }
        } catch (e: Exception) {
            Logx.e("取系统栏高度失败：${e.message}")
        }

        val h = src.height
        val w = src.width
        // 兜底：拿不到 insets 时按 4.5% / 3% 估
        val t = if (top in 0 until h / 4) top else (h * 0.045f).toInt()
        val b = if (bottom in 0 until h / 4) bottom else (h * 0.03f).toInt()
        val safeTop = t.coerceIn(0, h - 2)
        val safeBottom = b.coerceIn(0, h - safeTop - 2)
        return try {
            Bitmap.createBitmap(src, 0, safeTop, w, h - safeTop - safeBottom)
        } catch (e: Exception) {
            Logx.e("裁图失败：${e.message}")
            src
        }
    }

    /** 存成 jpg，返回文件；失败返回 null */
    fun save(ctx: Context, bmp: Bitmap): File? {
        return try {
            val dir = File(ctx.filesDir, "media").apply { mkdirs() }
            val f = File(dir, "shot_${System.currentTimeMillis()}.jpg")
            FileOutputStream(f).use { bmp.compress(Bitmap.CompressFormat.JPEG, 82, it) }
            Logx.i("截图已存：${f.name} ${f.length() / 1024}KB")
            f
        } catch (e: Exception) {
            Logx.e("存图失败：${e.message}")
            null
        }
    }
}
