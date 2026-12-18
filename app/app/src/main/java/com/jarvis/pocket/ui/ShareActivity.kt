package com.jarvis.pocket.ui

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.widget.Toast
import androidx.appcompat.app.AppCompatActivity
import com.jarvis.pocket.capture.PrivacyRules
import com.jarvis.pocket.net.Sources
import com.jarvis.pocket.pet.Mood
import com.jarvis.pocket.pet.PetService
import com.jarvis.pocket.skill.Engine
import com.jarvis.pocket.skill.Result
import com.jarvis.pocket.util.AppExecutors
import com.jarvis.pocket.util.Logx
import com.jarvis.pocket.util.Media
import com.jarvis.pocket.util.Notify
import com.jarvis.pocket.util.Ocr
import java.io.File

/**
 * 系统分享入口：立即释放前台透明窗口，后台完成分析并由桌宠/通知回传结果。
 * 支持：纯文本 / HTML / 单图（SEND）/ 多图（SEND_MULTIPLE）/ 纯链接。
 */
class ShareActivity : AppCompatActivity() {

    companion object {
        private const val MAX_SHARED_IMAGES = 6
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val appCtx = applicationContext
        Logx.init(appCtx)

        val images = imageUris(intent)
        if (images.isNotEmpty()) {
            shareImages(appCtx, images)
            return
        }

        val text = extractText(intent)
        Logx.i("share 收到：type=${intent?.type} action=${intent?.action} len=${text.length}")
        if (text.isBlank()) {
            Logx.e("share 空文本：EXTRA_TEXT 与 EXTRA_HTML_TEXT 都没有内容")
            Toast.makeText(this, "这条没带文字，先「复制正文」再分享给我", Toast.LENGTH_LONG).show()
            finish()
            return
        }

        val url = Regex("https?://\\S+").find(text)?.value ?: ""
        val appName = Sources.of(text, url)
        Logx.i("share 识别：app=$appName url=${url.ifBlank { "(无)" }} 正文头=${text.take(50)}")

        if (PetService.instance != null) {
            PetService.say(appCtx, "收到，我嚼一下…", Mood.WORKING)
        } else {
            Toast.makeText(this, "收到，我嚼一下…", Toast.LENGTH_SHORT).show()
        }
        // 立刻退掉透明 Activity，避免阻塞原 App 前台操作
        finish()

        AppExecutors.net.execute {
            safeAnalyze(appCtx, "share", appName, "", url, text, "share", null)
        }
    }

    private fun shareImages(appCtx: Context, uris: List<Uri>) {
        val limited = uris.take(MAX_SHARED_IMAGES)
        Logx.i("share 收到图片：${limited.size} 张")
        val hint = if (limited.size > 1) "收到 ${limited.size} 张图，逐页识别中…" else "收到一张图，我看看…"
        if (PetService.instance != null) {
            PetService.say(appCtx, hint, Mood.WORKING)
        } else {
            Toast.makeText(this, hint, Toast.LENGTH_SHORT).show()
        }

        // 先趁着临时 URI 读权限有效，在后台 I/O 线程完成拷贝后立刻关闭 Activity，不阻塞 OCR/LLM 等待
        AppExecutors.io.execute {
            val saved = ArrayList<File>()
            for (uri in limited) {
                try {
                    saved.add(Media.saveImage(this, uri))
                } catch (e: Exception) {
                    Logx.e("share 图片拷贝异常：${e.javaClass.simpleName}: ${e.message}")
                }
            }
            runOnUiThread {
                if (!isFinishing && !isDestroyed) finish()
            }
            if (saved.isEmpty()) {
                PetService.say(appCtx, "图片没读出来（分享可能没给权限），用「喂一条 → 选图片」更稳", Mood.FAIL)
                return@execute
            }

            AppExecutors.ocr.execute {
                if (saved.size == 1) {
                    safeAnalyze(appCtx, "share", "图片", "", "", "", "image", saved[0].absolutePath)
                } else {
                    val parts = ArrayList<String>()
                    var lastNorm = ""
                    for ((idx, f) in saved.withIndex()) {
                        val one = Ocr.recognize(appCtx, f)
                        if (one.length < 10) continue
                        val norm = one.replace(Regex("\\s+"), "")
                        if (lastNorm.isNotEmpty() && PrivacyRules.isNearlySame(lastNorm, norm)) {
                            Logx.i("分享多图第 ${idx + 1} 张与上一张重复，跳过")
                            continue
                        }
                        lastNorm = norm
                        parts.add("【第 ${parts.size + 1} 页】\n$one")
                    }
                    val combined = parts.joinToString("\n\n").trim()
                    if (combined.length >= 20) {
                        safeAnalyze(appCtx, "share", "图片", "", "", combined, "image", saved[0].absolutePath)
                    } else {
                        safeAnalyze(appCtx, "share", "图片", "", "", "", "image", saved[0].absolutePath)
                    }
                }
            }
        }
    }

    private fun safeAnalyze(
        ctx: Context,
        who: String,
        appName: String,
        title: String,
        url: String,
        text: String,
        source: String,
        mediaPath: String?
    ): Result? {
        return try {
            val t0 = System.currentTimeMillis()
            val res = Engine.analyze(ctx, appName, title, url, text, source, null, mediaPath)
            Logx.i(
                "$who 出结果：${System.currentTimeMillis() - t0}ms skill=${res.skillId} " +
                    "total=${res.total} grade=${res.grade} local=${res.local} " +
                    "flags=${res.flags.size} err=${res.error?.ifBlank { "-" } ?: "-"}"
            )
            PetService.sayResult(ctx, res, text.length)
            Notify.showResult(ctx, res, appName)
            res
        } catch (e: Exception) {
            Logx.e("$who 分析异常：${e.javaClass.simpleName}: ${e.message}")
            PetService.say(ctx, "这条我没嚼动：" + (e.message ?: "").take(24), Mood.FAIL)
            null
        }
    }

    override fun finish() {
        super.finish()
        overridePendingTransition(0, 0)
    }

    private fun imageUris(intent: Intent?): List<Uri> {
        if (intent == null) return emptyList()
        val type = intent.type ?: ""
        if (!type.startsWith("image/")) return emptyList()
        return try {
            when (intent.action) {
                Intent.ACTION_SEND_MULTIPLE -> {
                    @Suppress("DEPRECATION")
                    intent.getParcelableArrayListExtra<Uri>(Intent.EXTRA_STREAM).orEmpty()
                }
                Intent.ACTION_SEND -> {
                    @Suppress("DEPRECATION")
                    listOfNotNull(intent.getParcelableExtra(Intent.EXTRA_STREAM))
                }
                else -> emptyList()
            }
        } catch (_: Exception) {
            emptyList()
        }
    }

    private fun extractText(intent: Intent?): String {
        if (intent == null) return ""
        val plain = intent.getStringExtra(Intent.EXTRA_TEXT) ?: ""
        if (plain.isNotBlank()) return plain.trim()
        val html = intent.getStringExtra(Intent.EXTRA_HTML_TEXT) ?: ""
        if (html.isNotBlank()) {
            return html.replace(Regex("<script[\\s\\S]*?</script>"), " ")
                .replace(Regex("<style[\\s\\S]*?</style>"), " ")
                .replace(Regex("<[^>]+>"), " ")
                .replace(Regex("&nbsp;"), " ")
                .replace(Regex("\\s+"), " ")
                .trim()
        }
        return ""
    }
}
