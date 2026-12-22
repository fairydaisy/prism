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
import com.jarvis.pocket.v2.net.LinkFetcher
import java.util.concurrent.Executors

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
    private val verifyExecutor = Executors.newSingleThreadExecutor { r ->
        Thread(r, "jarvis-v2-login-verify").apply { isDaemon = true }
    }
    private var webView: WebView? = null
    private var finished = false
    private var verifying = false
    private var waitingFlush = false
    private lateinit var site: String

    private val cookieUrls: List<String>
        get() = if (site == SITE_BILIBILI) {
            listOf("https://www.bilibili.com", "https://api.bilibili.com")
        } else {
            listOf("https://www.zhihu.com", "https://m.zhihu.com", "https://zhuanlan.zhihu.com")
        }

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

        val cm = CookieManager.getInstance()
        cm.setAcceptCookie(true)
        cm.setAcceptThirdPartyCookies(wv, true)
        cm.removeAllCookies {
            runCatching { cm.flush() }
            if (!isFinishing && !isDestroyed) {
                wv.loadUrl(loginUrl)
                handler.postDelayed(pollTask, 1200L)
            }
        }
    }

    private fun harvestMergedCookie(): String {
        val cm = CookieManager.getInstance()
        val map = LinkedHashMap<String, String>()
        for (u in cookieUrls) {
            val raw = runCatching { cm.getCookie(u).orEmpty() }.getOrDefault("")
            for (part in raw.split(';')) {
                val p = part.trim()
                val eq = p.indexOf('=')
                if (eq <= 0) continue
                val key = p.substring(0, eq).trim()
                val value = p.substring(eq + 1).trim()
                if (key.isEmpty() || value.isEmpty()) continue
                map[key] = value
            }
        }
        return map.entries.joinToString("; ") { "${it.key}=${it.value}" }
    }

    private fun tryHarvestCookie(manual: Boolean): Boolean {
        if (finished || verifying) return true
        val raw = harvestMergedCookie()
        val hasRequired = hasNonEmptyCookie(raw, requiredCookieKey)
        if (!hasRequired) {
            return false
        }
        if (!manual && !waitingFlush) {
            // 等待 800ms 让页面伴随 Cookie（如 d_c0 / KLBRSID）写入完成再统一收割
            waitingFlush = true
            handler.removeCallbacks(pollTask)
            handler.postDelayed({ finalizeHarvest() }, 800L)
            return true
        }
        finalizeHarvest()
        return true
    }

    private fun finalizeHarvest() {
        if (finished || verifying) return
        val cm = CookieManager.getInstance()
        runCatching { cm.flush() }
        val merged = harvestMergedCookie()
        if (!hasNonEmptyCookie(merged, requiredCookieKey)) {
            waitingFlush = false
            handler.postDelayed(pollTask, 1200L)
            return
        }
        handler.removeCallbacks(pollTask)
        if (site == SITE_BILIBILI) {
            finished = true
            SettingsStore.setBiliCookie(this, merged)
            Toast.makeText(this, "登录成功，已保存 Cookie", Toast.LENGTH_SHORT).show()
            finish()
            return
        }
        verifying = true
        SettingsStore.setZhihuCookie(this, merged)
        Toast.makeText(this, "检测到知乎登录态，正在校验…", Toast.LENGTH_SHORT).show()
        verifyExecutor.execute {
            val (ok, msg) = LinkFetcher.verifyZhihuCookie(merged)
            runOnUiThread {
                if (isFinishing || isDestroyed) return@runOnUiThread
                verifying = false
                finished = true
                val tip = if (ok) {
                    "知乎登录成功（$msg），已保存 Cookie"
                } else {
                    "已提取 Cookie，校验提示：$msg（若抓取失败可改用悬浮球自动读屏）"
                }
                Toast.makeText(this, tip, Toast.LENGTH_LONG).show()
                finish()
            }
        }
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
        verifyExecutor.shutdownNow()
        super.onDestroy()
    }
}
