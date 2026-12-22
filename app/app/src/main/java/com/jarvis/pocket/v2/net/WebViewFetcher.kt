package com.jarvis.pocket.v2.net

import android.annotation.SuppressLint
import android.content.Context
import android.os.Handler
import android.os.Looper
import android.webkit.CookieManager
import android.webkit.WebView
import android.webkit.WebViewClient
import com.jarvis.pocket.v2.domain.clean.ContentCleaner
import com.jarvis.pocket.v2.domain.net.HtmlUtils
import com.jarvis.pocket.v2.domain.net.ParsedPage
import com.jarvis.pocket.v2.domain.net.SiteAdapterRegistry
import com.jarvis.pocket.v2.util.Logx
import org.json.JSONObject
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicReference

/**
 * 知乎链接 Chromium 渲染兜底抓取器：
 * - 仅在 HttpURLConnection 失败（如 403 / WAF / JS 挑战）时由后台线程触发；
 * - 复用应用内 WebView CookieManager 登录态并同步 userCookie 中的 z_c0；
 * - 全程不绕过验证码：若落在 /signin 或 /account/unhuman，诚实返回原因提示。
 */
object WebViewFetcher {

    private const val UA_DESKTOP =
        "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/126.0.0.0 Safari/537.36"
    private const val MAX_CHARS = 12000

    @SuppressLint("SetJavaScriptEnabled")
    fun fetchZhihuPage(
        ctx: Context,
        rawUrl: String,
        userCookie: String,
        timeoutMs: Long = 9000L
    ): ParsedPage? {
        if (Looper.myLooper() == Looper.getMainLooper()) return null
        val targetUrl = normalizeZhihuUrl(rawUrl)
        val mainHandler = Handler(Looper.getMainLooper())
        val latch = CountDownLatch(1)
        val done = AtomicBoolean(false)
        val resultRef = AtomicReference<ParsedPage?>(null)
        val webViewRef = AtomicReference<WebView?>(null)
        var extractTask: Runnable? = null

        fun finish(page: ParsedPage?) {
            if (done.compareAndSet(false, true)) {
                resultRef.set(page)
                latch.countDown()
            }
        }

        mainHandler.post {
            try {
                val cm = CookieManager.getInstance()
                cm.setAcceptCookie(true)
                syncCookieIfMissing(cm, userCookie)

                val wv = WebView(ctx.applicationContext).apply {
                    settings.javaScriptEnabled = true
                    settings.domStorageEnabled = true
                    settings.loadsImagesAutomatically = false
                    settings.blockNetworkImage = true
                    settings.userAgentString = UA_DESKTOP
                    cm.setAcceptThirdPartyCookies(this, true)
                }
                webViewRef.set(wv)

                wv.webViewClient = object : WebViewClient() {
                    override fun onPageFinished(view: WebView?, url: String?) {
                        super.onPageFinished(view, url)
                        if (done.get() || view == null) return
                        extractTask?.let { mainHandler.removeCallbacks(it) }
                        val task = Runnable {
                            if (done.get()) return@Runnable
                            val js = """
                                (function(){
                                  var s = document.getElementById('js-initialData');
                                  var bodyEl = document.querySelector('.RichContent-inner, .Post-RichTextContainer, article');
                                  return JSON.stringify({
                                    href: location.href || '',
                                    title: document.title || '',
                                    initialData: s ? s.textContent : '',
                                    domText: bodyEl ? (bodyEl.innerText || '') : ''
                                  });
                                })()
                            """.trimIndent()
                            runCatching {
                                view.evaluateJavascript(js) { raw ->
                                    finish(parseJsPayload(raw, rawUrl))
                                }
                            }.onFailure { finish(null) }
                        }
                        extractTask = task
                        mainHandler.postDelayed(task, 1200L)
                    }
                }
                wv.loadUrl(targetUrl)
            } catch (e: Exception) {
                Logx.i("WebViewFetcher init failed: ${e.message}")
                finish(null)
            }
        }

        try {
            latch.await(timeoutMs, TimeUnit.MILLISECONDS)
        } finally {
            mainHandler.post {
                extractTask?.let { mainHandler.removeCallbacks(it) }
                webViewRef.getAndSet(null)?.let { wv ->
                    runCatching {
                        wv.stopLoading()
                        wv.destroy()
                    }
                }
            }
        }
        return resultRef.get()
    }

    private fun parseJsPayload(rawJsResult: String?, originalUrl: String): ParsedPage? {
        if (rawJsResult.isNullOrBlank() || rawJsResult == "null") return null
        val jsonStr = runCatching {
            val wrapped = JSONObject("{\"v\":$rawJsResult}")
            wrapped.optString("v")
        }.getOrNull() ?: return null
        return runCatching {
            val obj = JSONObject(jsonStr)
            val href = obj.optString("href").ifBlank { originalUrl }
            val title = obj.optString("title")
            val initialData = obj.optString("initialData")
            val domText = obj.optString("domText")
            val site = HtmlUtils.siteOf(href).ifBlank { "zhihu.com" }

            if (href.contains("/signin", true) ||
                href.contains("/login", true) ||
                href.contains("/account/unhuman", true)
            ) {
                return@runCatching SiteAdapterRegistry.parseHtml(
                    "<html><head><title>${escapeHtml(title)}</title></head><body></body></html>",
                    originalUrl,
                    href,
                    site,
                    MAX_CHARS
                )
            }

            if (initialData.isNotBlank()) {
                val synthetic = "<html><head><title>${escapeHtml(title)}</title></head>" +
                    "<body><script id=\"js-initialData\" type=\"text/json\">$initialData</script></body></html>"
                val parsed = SiteAdapterRegistry.parseHtml(synthetic, originalUrl, href, site, MAX_CHARS)
                if (parsed.ok) return@runCatching parsed
            }

            val cleanedDom = ContentCleaner.clean(domText, "知乎").cleanText
            if (cleanedDom.length >= 80 && !ContentCleaner.isLikelyBoilerplateShell(cleanedDom)) {
                return@runCatching ParsedPage(
                    title = HtmlUtils.cleanTitle(title),
                    text = cleanedDom.take(MAX_CHARS),
                    site = site,
                    ok = true,
                    reason = "",
                    finalUrl = href
                )
            }
            null
        }.getOrNull()
    }

    private fun syncCookieIfMissing(cm: CookieManager, userCookie: String) {
        if (userCookie.isBlank() || !userCookie.contains("z_c0=")) return
        val existing = runCatching { cm.getCookie("https://www.zhihu.com").orEmpty() }.getOrDefault("")
        if (existing.contains("z_c0=")) return
        val targets = listOf("https://www.zhihu.com", "https://zhuanlan.zhihu.com")
        for (part in userCookie.split(';')) {
            val pair = part.trim()
            if (!pair.contains('=')) continue
            for (domain in targets) {
                runCatching { cm.setCookie(domain, pair) }
            }
        }
        runCatching { cm.flush() }
    }

    private fun normalizeZhihuUrl(rawUrl: String): String {
        val u = rawUrl.trim().let { if (it.startsWith("http")) it else "https://$it" }
        return u.replace("://m.zhihu.com/", "://www.zhihu.com/")
            .replace("://zhihu.com/", "://www.zhihu.com/")
    }

    private fun escapeHtml(s: String): String =
        s.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;")
}
