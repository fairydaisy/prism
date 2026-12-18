package com.jarvis.pocket.ui

import android.content.ClipboardManager
import android.content.Context
import android.os.Bundle
import android.widget.Toast
import androidx.appcompat.app.AppCompatActivity
import com.jarvis.pocket.net.Sources
import com.jarvis.pocket.pet.Mood
import com.jarvis.pocket.pet.PetService
import com.jarvis.pocket.skill.Engine
import com.jarvis.pocket.util.Logx
import com.jarvis.pocket.util.Notify

/**
 * 剪贴板兜底入口：
 * 在非白名单 App、微信聊天页或未开读屏时点桌宠，或长按桌宠选「读剪贴板」时走到这里。
 * Android 10+ 必须在 Activity 拿到窗口焦点后才能读剪贴板，因此在 onWindowFocusChanged 里执行。
 */
class ClipActivity : AppCompatActivity() {

    private var handled = false

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
    }

    override fun onWindowFocusChanged(hasFocus: Boolean) {
        super.onWindowFocusChanged(hasFocus)
        if (!hasFocus || handled) return
        handled = true

        val reason = intent?.getStringExtra("reason").orEmpty()
        val text = readClip()
        if (text.isBlank()) {
            val tip = when (reason) {
                "wechat_chat" -> "不读微信聊天（保护隐私）；请点开公众号文章，或复制文字后再点我"
                "no_a11y" -> "剪贴板是空的：复制内容后再点我，或在「我的 → 读屏服务」开启读屏"
                "non_watch" -> "当前页不支持读屏且剪贴板为空，先复制内容再点我"
                else -> "剪贴板是空的：先复制链接或正文，再点我"
            }
            Toast.makeText(this, tip, Toast.LENGTH_LONG).show()
            finish()
            return
        }

        val url = Regex("https?://\\S+").find(text)?.value ?: ""
        val app = Sources.of(text, url)
        Logx.i("clip 收到：reason=$reason len=${text.length} app=$app url=${url.ifBlank { "(无)" }}")
        val hint = if (reason == "wechat_chat") "不读微信聊天，改为嚼剪贴板…" else "收到剪贴板，我嚼一下…"
        PetService.say(this, hint, Mood.WORKING)
        finish()

        val ctx = applicationContext
        com.jarvis.pocket.util.AppExecutors.net.execute {
            val r = try {
                Engine.analyze(ctx, app, "", url, text, "clipboard")
            } catch (e: Exception) {
                Logx.e("clip 分析异常：${e.message}")
                null
            }
            if (r != null) {
                Logx.i("clip 出结果：total=${r.total} grade=${r.grade} local=${r.local}")
                PetService.sayResult(ctx, r, text.length)
                Notify.showResult(ctx, r, app)
            } else {
                PetService.say(ctx, "剪贴板这条没嚼动，稍后再试", Mood.FAIL)
            }
        }
    }

    override fun finish() {
        super.finish()
        overridePendingTransition(0, 0)
    }

    private fun readClip(): String {
        return try {
            val cm = getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
            val c = cm.primaryClip
            if (c == null || c.itemCount == 0) "" else c.getItemAt(0).coerceToText(this).toString().trim()
        } catch (e: Exception) {
            ""
        }
    }
}
