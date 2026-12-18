package com.jarvis.pocket.v2.ui.share

import android.content.ClipboardManager
import android.content.Context
import android.os.Bundle
import androidx.activity.ComponentActivity
import com.jarvis.pocket.v2.capture.FloatingOrbService
import com.jarvis.pocket.v2.data.PipelineHost
import com.jarvis.pocket.v2.domain.net.Sources
import com.jarvis.pocket.v2.util.Notifier
import java.util.concurrent.Executors

/** 显式剪贴板读取入口（仅由悬浮球长按菜单主动触发）。 */
class ClipActivity : ComponentActivity() {

    private var handled = false
    private val clipExecutor = Executors.newSingleThreadExecutor { r ->
        Thread(r, "jarvis-v2-clip").apply { isDaemon = true }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
    }

    override fun onWindowFocusChanged(hasFocus: Boolean) {
        super.onWindowFocusChanged(hasFocus)
        if (!hasFocus || handled) return
        handled = true
        val text = readClip()
        finish()
        if (text.isBlank()) {
            FloatingOrbService.showToastOrBubble(applicationContext, "剪贴板为空，请先复制文章或链接")
            return
        }
        val appCtx = applicationContext
        val url = Sources.extractFirstUrl(text)
        val appName = Sources.of(text, url)
        FloatingOrbService.showToastOrBubble(appCtx, "正在分析剪贴板内容…")
        clipExecutor.execute {
            val res = runCatching {
                PipelineHost.analyze(appCtx, appName, "", url, text, "clipboard")
            }.getOrNull()
            if (res != null) {
                FloatingOrbService.notifyResult(appCtx, res)
                Notifier.showResult(appCtx, res, appName)
            } else {
                FloatingOrbService.showToastOrBubble(appCtx, "剪贴板分析失败")
            }
        }
    }

    override fun finish() {
        super.finish()
        overridePendingTransition(0, 0)
    }

    private fun readClip(): String = runCatching {
        val cm = getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
        val c = cm.primaryClip
        if (c == null || c.itemCount == 0) "" else c.getItemAt(0).coerceToText(this).toString().trim()
    }.getOrDefault("")
}
