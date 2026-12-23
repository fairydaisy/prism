package com.jarvis.pocket.v2.ui.share

import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.widget.Toast
import androidx.activity.ComponentActivity
import com.jarvis.pocket.v2.capture.FloatingOrbService
import com.jarvis.pocket.v2.data.PipelineHost
import com.jarvis.pocket.v2.domain.importer.V1ConfigImporter
import com.jarvis.pocket.v2.domain.net.Sources
import com.jarvis.pocket.v2.ui.MainActivity
import com.jarvis.pocket.v2.util.Logx
import com.jarvis.pocket.v2.util.MediaFiles
import com.jarvis.pocket.v2.util.Notifier
import java.io.File
import java.util.concurrent.Executors

/**
 * 透明无阻塞系统分享入口：
 * 支持纯文本 / HTML / 链接 / 单图 / 多图（最多 6 张），拷贝临时媒体权限后立即释放前台窗口。
 */
class ShareActivity : ComponentActivity() {

    companion object {
        private const val MAX_IMAGES = 6
        private const val MAX_CONFIG_BYTES = 512 * 1024
        private val shareExecutor = Executors.newSingleThreadExecutor { r ->
            Thread(r, "jarvis-v2-share").apply { isDaemon = true }
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val appCtx = applicationContext
        Logx.init(appCtx)

        // 优先识别配置文件分享（application/json / octet-stream 或 JSON 文本）
        val configJson = extractConfigJson(intent)
        if (configJson != null) {
            forwardConfigToMain(configJson)
            finish()
            return
        }

        val images = extractImageUris(intent)
        if (images.isNotEmpty()) {
            val limited = images.take(MAX_IMAGES)
            FloatingOrbService.showToastOrBubble(appCtx, "收到 ${limited.size} 张图片，正在解析…")
            shareExecutor.execute {
                val saved = ArrayList<File>()
                for (uri in limited) {
                    runCatching { MediaFiles.saveImage(this, uri) }.getOrNull()?.let { saved.add(it) }
                }
                runOnUiThread { if (!isFinishing && !isDestroyed) finish() }
                if (saved.isEmpty()) {
                    FloatingOrbService.showToastOrBubble(appCtx, "图片读取失败，请改用应用内「+」选择")
                    return@execute
                }
                val paths = saved.map { it.absolutePath }
                val res = runCatching {
                    PipelineHost.analyze(appCtx, "图片", "", "", "", "share_image", mediaPaths = paths)
                }.getOrNull()
                if (res == null || res.reusedFromDedupe) {
                    MediaFiles.deletePaths(appCtx, paths)
                }
                if (res != null) {
                    FloatingOrbService.notifyResult(appCtx, res)
                    Notifier.showResult(appCtx, res, "图片")
                } else {
                    FloatingOrbService.showToastOrBubble(appCtx, "图片解析失败，请稍后重试")
                }
            }
            return
        }

        val text = extractText(intent)
        if (text.isBlank()) {
            Toast.makeText(this, "未检测到文本或图片内容", Toast.LENGTH_SHORT).show()
            finish()
            return
        }

        val url = Sources.extractFirstUrl(text)
        val appName = Sources.of(text, url)
        FloatingOrbService.showToastOrBubble(appCtx, "收到来自$appName，正在分析…")
        finish()

        shareExecutor.execute {
            val res = runCatching {
                PipelineHost.analyze(appCtx, appName, "", url, text, "share")
            }.getOrNull()
            if (res != null) {
                FloatingOrbService.notifyResult(appCtx, res)
                Notifier.showResult(appCtx, res, appName)
            } else {
                FloatingOrbService.showToastOrBubble(appCtx, "分析失败，请检查模型设置")
            }
        }
    }

    override fun finish() {
        super.finish()
        overridePendingTransition(0, 0)
    }

    private fun extractConfigJson(intent: Intent?): String? {
        if (intent == null || intent.action != Intent.ACTION_SEND) return null
        val type = intent.type.orEmpty().lowercase()
        if (type == "application/json" || type == "application/octet-stream") {
            @Suppress("DEPRECATION")
            val uri = intent.getParcelableExtra<Uri>(Intent.EXTRA_STREAM)
            if (uri != null) {
                val raw = readBoundedText(uri)
                if (raw != null && V1ConfigImporter.looksLikeConfigJson(raw)) return raw
            }
        }
        val plain = intent.getStringExtra(Intent.EXTRA_TEXT).orEmpty()
        if (V1ConfigImporter.looksLikeConfigJson(plain)) return plain
        return null
    }

    private fun readBoundedText(uri: Uri): String? {
        return runCatching {
            contentResolver.openInputStream(uri)?.use { input ->
                val buf = ByteArray(MAX_CONFIG_BYTES + 1)
                var total = 0
                while (total < buf.size) {
                    val n = input.read(buf, total, buf.size - total)
                    if (n <= 0) break
                    total += n
                }
                if (total > MAX_CONFIG_BYTES) return null
                String(buf, 0, total, Charsets.UTF_8)
            }
        }.getOrNull()
    }

    private fun forwardConfigToMain(rawJson: String) {
        val i = Intent(this, MainActivity::class.java).apply {
            putExtra(MainActivity.EXTRA_IMPORT_CONFIG_JSON, rawJson)
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP)
        }
        runCatching { startActivity(i) }
    }

    private fun extractImageUris(intent: Intent?): List<Uri> {
        if (intent == null) return emptyList()
        val type = intent.type ?: ""
        if (!type.startsWith("image/")) return emptyList()
        return runCatching {
            when (intent.action) {
                Intent.ACTION_SEND_MULTIPLE -> @Suppress("DEPRECATION")
                intent.getParcelableArrayListExtra<Uri>(Intent.EXTRA_STREAM).orEmpty()
                Intent.ACTION_SEND -> @Suppress("DEPRECATION")
                listOfNotNull(intent.getParcelableExtra<Uri>(Intent.EXTRA_STREAM))
                else -> emptyList()
            }
        }.getOrDefault(emptyList())
    }

    private fun extractText(intent: Intent?): String {
        if (intent == null) return ""
        val plain = intent.getStringExtra(Intent.EXTRA_TEXT).orEmpty().trim()
        if (plain.isNotBlank()) return plain
        val html = intent.getStringExtra(Intent.EXTRA_HTML_TEXT).orEmpty()
        if (html.isNotBlank()) {
            return html.replace(Regex("<script[\\s\\S]*?</script>"), " ")
                .replace(Regex("<style[\\s\\S]*?</style>"), " ")
                .replace(Regex("<[^>]+>"), " ")
                .replace("&nbsp;", " ")
                .replace(Regex("\\s+"), " ")
                .trim()
        }
        return ""
    }
}
