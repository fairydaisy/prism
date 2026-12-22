package com.jarvis.pocket.v2.ui.settings

import android.annotation.SuppressLint
import android.content.Context
import android.content.Intent
import android.graphics.Color
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.view.Gravity
import android.view.ViewGroup
import android.webkit.CookieManager
import android.webkit.WebChromeClient
import android.webkit.WebView
import android.webkit.WebViewClient
import android.widget.Button
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast
import androidx.activity.ComponentActivity
import com.jarvis.pocket.v2.data.SettingsStore

/**
 * 手机端应用内站点登录页：
 * 用户正常登录后自动读取 CookieManager 中对应域名的登录态 Cookie（知乎 z_c0 / B站 SESSDATA），
 * 全程不注入脚本、不额外发起后台请求，拿到即保存并关闭。
 */
class SiteLoginActivity : ComponentActivity() {

    companion object {
        const val EXTRA_SITE = "site"
        const val SITE_ZHIHU = "zhihu"
        const val SITE_BILIBILI = "bilibili"

        fun createIntent(ctx: Context, site: String): Intent =
            Intent(ctx, SiteLoginActivity::class.java).putExtra(EXTRA_SITE, site)
    }

    private val handler = Handler(Looper.getMainLooper())
    private var webView: WebView? = null
    private var finished = false
    private lateinit var site: String

    private val cookieUrl: String
        get() = if (site == SITE_BILIBILI) "https://www.bilibili.com" else "https://www.zhihu.com"

    private val loginUrl: String
        get() = if (site == SITE_BILIBILI) "https://passport.bilibili.com/login" else "https://www.zhihu.com/signin"

    private val requiredCookieKey: String
        get() = if (site == SITE_BILIBILI) "SESSDATA" else "z_c0"

    private val titleLabel: String
        get() = if (site == SITE_BILIBILI) "登录 B 站" else "登录知乎"

    private val pollTask = object : Runnable {
        override fun run() {
            if (finished || isFinishing || isDestroyed) return
            if (tryHarvestCookie(manual = false)) return
            handler.postDelayed(this, 1200L)
        }
    }

    @SuppressLint("SetJavaScriptEnabled")
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        site = intent?.getStringExtra(EXTRA_SITE) ?: SITE_ZHIHU

        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(Color.WHITE)
            layoutParams = ViewGroup.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.MATCH_PARENT
            )
        }

        val pad = (resources.displayMetrics.density * 12).toInt()
        val topBar = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setBackgroundColor(Color.parseColor("#F8FAFC"))
            setPadding(pad, pad, pad, pad)
        }

        val backBtn = Button(this).apply {
            text = "返回"
            textSize = 13f
            setBackgroundColor(Color.TRANSPARENT)
            setTextColor(Color.parseColor("#334155"))
            setOnClickListener { finish() }
        }
        val titleTv = TextView(this).apply {
            text = titleLabel
            textSize = 16f
            setTextColor(Color.parseColor("#0F172A"))
            gravity = Gravity.CENTER
            layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
        }
        val doneBtn = Button(this).apply {
            text = "提取 Cookie"
            textSize = 13f
            setBackgroundColor(Color.TRANSPARENT)
            setTextColor(Color.parseColor("#4F46E5"))
            setOnClickListener {
                if (!tryHarvestCookie(manual = true)) {
                    Toast.makeText(
                        this@SiteLoginActivity,
                        "未检测到有效登录态（缺少 $requiredCookieKey），请先完成登录",
                        Toast.LENGTH_SHORT
                    ).show()
                }
            }
        }
        topBar.addView(backBtn)
        topBar.addView(titleTv)
        topBar.addView(doneBtn)
        root.addView(topBar, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))

        val wv = WebView(this).apply {
            settings.javaScriptEnabled = true
            settings.domStorageEnabled = true
            settings.userAgentString = settings.userAgentString
                .replace("; wv", "")
                .replace("wv)", ")")
            val cm = CookieManager.getInstance()
            cm.setAcceptCookie(true)
            cm.setAcceptThirdPartyCookies(this, true)
            webChromeClient = WebChromeClient()
            webViewClient = object : WebViewClient() {
                override fun onPageFinished(view: WebView?, url: String?) {
                    super.onPageFinished(view, url)
                    tryHarvestCookie(manual = false)
                }
            }
        }
        webView = wv
        root.addView(wv, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f))
        setContentView(root)

        wv.loadUrl(loginUrl)
        handler.postDelayed(pollTask, 1200L)
    }

    private fun tryHarvestCookie(manual: Boolean): Boolean {
        if (finished) return true
        val cm = CookieManager.getInstance()
        val raw = cm.getCookie(cookieUrl).orEmpty().trim()
        val hasRequired = hasNonEmptyCookie(raw, requiredCookieKey)
        if (!hasRequired) {
            return if (manual && raw.isNotBlank()) {
                // 允许用户手动提取时给出明确缺失提示
                false
            } else {
                false
            }
        }
        finished = true
        handler.removeCallbacks(pollTask)
        runCatching { cm.flush() }
        if (site == SITE_BILIBILI) {
            SettingsStore.setBiliCookie(this, raw)
        } else {
            SettingsStore.setZhihuCookie(this, raw)
        }
        Toast.makeText(this, "登录成功，已保存 Cookie", Toast.LENGTH_SHORT).show()
        finish()
        return true
    }

    private fun hasNonEmptyCookie(cookieHeader: String, key: String): Boolean {
        if (cookieHeader.isBlank()) return false
        val target = "$key="
        return cookieHeader.split(';').any { part ->
            val p = part.trim()
            p.startsWith(target) && p.length > target.length
        }
    }

    override fun onDestroy() {
        handler.removeCallbacksAndMessages(null)
        webView?.let { wv ->
            runCatching {
                wv.stopLoading()
                (wv.parent as? ViewGroup)?.removeView(wv)
                wv.destroy()
            }
        }
        webView = null
        super.onDestroy()
    }
}
