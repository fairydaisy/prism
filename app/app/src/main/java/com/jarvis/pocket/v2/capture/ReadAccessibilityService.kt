package com.jarvis.pocket.v2.capture

import android.accessibilityservice.AccessibilityService
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Rect
import android.provider.Settings
import android.view.accessibility.AccessibilityEvent
import android.view.accessibility.AccessibilityNodeInfo
import android.view.accessibility.AccessibilityWindowInfo
import com.jarvis.pocket.v2.data.PipelineHost
import com.jarvis.pocket.v2.data.SettingsStore
import com.jarvis.pocket.v2.domain.capture.PrivacyRules
import com.jarvis.pocket.v2.domain.clean.ContentCleaner
import com.jarvis.pocket.v2.domain.model.ReadWhitelistDefaults
import com.jarvis.pocket.v2.util.Logx
import com.jarvis.pocket.v2.util.MediaFiles
import com.jarvis.pocket.v2.util.Notifier
import com.jarvis.pocket.v2.util.OcrEngine
import java.io.File
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicBoolean

/**
 * V2 无障碍读屏服务：
 * - 微信仅限公众号文章页（绝不读取聊天界面与输入框）
 * - 使用屏幕坐标边界过滤顶栏/底栏 + ContentCleaner 剔除点赞/收藏/评论区杂音
 * - 连拍及时回收 Bitmap 并做去重合并
 */
class ReadAccessibilityService : AccessibilityService() {

    data class CapturedPage(
        val title: String,
        val text: String,
        val shots: List<String>
    )

    private data class NodeText(
        val text: String,
        val top: Int,
        val left: Int
    )

    companion object {
        @Volatile
        private var self: ReadAccessibilityService? = null

        val alive: Boolean get() = self != null

        @Volatile
        var lastPkg: String = ""
            private set

        @Volatile
        var lastClass: String = ""
            private set

        private val bgExecutor = Executors.newSingleThreadExecutor { r ->
            Thread(r, "jarvis-v2-autoread").apply { isDaemon = true }
        }

        private const val PAGES = 5
        private const val PAGE_GAP_MS = 850L
        private const val AUTO_READ_DWELL_MS = 3500L
        private const val AUTO_READ_SAME_PAGE_WINDOW_MS = 10L * 60_000L

        fun isWatch(pkg: String): Boolean = ReadWhitelistDefaults.isKnown(pkg)
        fun nameOf(pkg: String): String = ReadWhitelistDefaults.nameOf(pkg)

        fun hasWriteSecureSettings(ctx: Context): Boolean =
            ctx.checkSelfPermission(android.Manifest.permission.WRITE_SECURE_SETTINGS) ==
                PackageManager.PERMISSION_GRANTED

        fun isEnabled(ctx: Context): Boolean {
            val flat = Settings.Secure.getString(
                ctx.contentResolver,
                Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES
            ) ?: return false
            val me = ComponentName(ctx, ReadAccessibilityService::class.java).flattenToString()
            return flat.split(':').any { it.equals(me, ignoreCase = true) }
        }

        fun autoToggle(ctx: Context, on: Boolean) {
            runCatching {
                val cr = ctx.contentResolver
                val me = ComponentName(ctx, ReadAccessibilityService::class.java).flattenToString()
                val key = Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES
                val list = (Settings.Secure.getString(cr, key) ?: "")
                    .split(':').filter { it.isNotBlank() }.toMutableList()
                if (on) {
                    if (!list.contains(me)) list.add(me)
                } else {
                    list.removeAll { it == me }
                }
                Settings.Secure.putString(cr, key, list.joinToString(":"))
                Settings.Secure.putInt(cr, Settings.Secure.ACCESSIBILITY_ENABLED, if (list.isNotEmpty()) 1 else 0)
            }
        }

        fun openSettings(ctx: Context) {
            runCatching {
                ctx.startActivity(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
            }
        }

        fun isWeChatSafeToRead(): Boolean {
            val s = self ?: return false
            if (lastPkg != PrivacyRules.WECHAT_PKG) return true
            if (PrivacyRules.isWeChatBlockedClass(lastClass)) return false
            val root = runCatching { s.rootInActiveWindow }.getOrNull()
            if (root != null && s.pkgOf(root) == PrivacyRules.WECHAT_PKG) {
                if (s.hasWeChatChatUi(root)) return false
                if (s.hasWebViewNode(root)) return true
            }
            return PrivacyRules.isWeChatArticleClass(lastClass)
        }

        /** 返回 CapturedPage(智能识别标题, 清洗后的干净正文, 截屏文件路径列表) */
        fun captureCurrentPage(
            onProgress: ((step: Int, total: Int) -> Unit)? = null,
            stopBurst: AtomicBoolean? = null
        ): CapturedPage {
            val s = self ?: return CapturedPage("", "", emptyList())
            if (!isWatch(lastPkg)) return CapturedPage("", "", emptyList())
            if (lastPkg == PrivacyRules.WECHAT_PKG && !isWeChatSafeToRead()) return CapturedPage("", "", emptyList())

            val appHint = nameOf(lastPkg)
            val (headerLines, rawTree) = runCatching { s.readScreenTree() }.getOrDefault(emptyList<String>() to "")
            val cleanedTree = ContentCleaner.clean(rawTree, appHint).cleanText
            var bestTitle = ContentCleaner.pickBestTitle(headerLines, cleanedTree, appHint)

            val isImageApp = ReadWhitelistDefaults.isImageApp(lastPkg)
            if (cleanedTree.length >= 220 && !isImageApp) {
                return CapturedPage(bestTitle, cleanedTree, emptyList())
            }

            val ctx = s.applicationContext
            val pages = if (isImageApp) PAGES else 1
            val shotFiles = ArrayList<File>()
            val ocrParts = ArrayList<String>()
            var lastNorm = ""

            for (i in 0 until pages) {
                if (i > 0 && stopBurst?.get() == true) break
                if (i > 0) {
                    var waited = 0L
                    while (waited < PAGE_GAP_MS) {
                        if (stopBurst?.get() == true) break
                        runCatching { Thread.sleep(150) }
                        waited += 150
                    }
                    if (stopBurst?.get() == true) break
                }
                if (pages > 1) onProgress?.invoke(i + 1, pages)
                val bmp = ScreenCapture.grab(s, force = i > 0) ?: continue
                val file = try {
                    ScreenCapture.saveJpeg(ctx, bmp)
                } finally {
                    if (!bmp.isRecycled) bmp.recycle()
                } ?: continue
                shotFiles.add(file)

                val ocrText = OcrEngine.recognizeSingle(ctx, file)
                val cleanedOcr = ContentCleaner.clean(ocrText, appHint).cleanText
                if (cleanedOcr.length < 15) continue
                val norm = cleanedOcr.replace(Regex("\\s+"), "")
                if (lastNorm.isNotEmpty() && PrivacyRules.isNearlySame(lastNorm, norm)) continue
                lastNorm = norm
                ocrParts.add(cleanedOcr)
            }

            val combinedOcr = ocrParts.joinToString("\n\n").trim()
            val merged = when {
                cleanedTree.isNotBlank() && combinedOcr.length > cleanedTree.length ->
                    "$cleanedTree\n\n$combinedOcr".trim()
                combinedOcr.isNotBlank() -> combinedOcr
                else -> cleanedTree
            }
            if (bestTitle.isBlank()) {
                bestTitle = ContentCleaner.pickBestTitle(headerLines, merged, appHint)
            }
            return CapturedPage(bestTitle, merged, shotFiles.map { it.absolutePath })
        }
    }

    private var lastAutoAt = 0L
    private val autoDwellPending = AtomicBoolean(false)
    private var lastAutoPkg = ""
    private var lastAutoSignature = ""
    private var lastAutoSigAt = 0L

    override fun onServiceConnected() {
        super.onServiceConnected()
        self = this
        Logx.i("Accessibility service connected")
    }

    override fun onAccessibilityEvent(event: AccessibilityEvent?) {
        val pkg = event?.packageName?.toString() ?: return
        if (pkg == applicationContext.packageName || pkg.startsWith("com.android.systemui")) return
        val cls = event.className?.toString().orEmpty()
        if (pkg != lastPkg) {
            lastPkg = pkg
            lastClass = if (event.eventType == AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED) cls else ""
        } else if (event.eventType == AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED && cls.isNotBlank()) {
            if (cls.contains('.') && !cls.startsWith("android.widget.") && !cls.startsWith("android.view.")) {
                lastClass = cls
            }
        }

        if (event.eventType != AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED) return
        if (!isWatch(pkg)) return
        if (!SettingsStore.isPackageWhitelisted(this, pkg)) return
        if (pkg == PrivacyRules.WECHAT_PKG && !PrivacyRules.isWeChatArticleClass(lastClass)) return
        if (!SettingsStore.isAutoReadEnabled(this)) return

        val now = System.currentTimeMillis()
        if (now - lastAutoAt < 60_000L) return
        if (!autoDwellPending.compareAndSet(false, true)) return

        bgExecutor.execute {
            try {
                runCatching { Thread.sleep(AUTO_READ_DWELL_MS) }
                if (lastPkg != pkg) return@execute
                if (!SettingsStore.isAutoReadEnabled(this) || !SettingsStore.isPackageWhitelisted(this, pkg)) return@execute
                if (pkg == PrivacyRules.WECHAT_PKG && !isWeChatSafeToRead()) return@execute
                val captured = captureCurrentPage()
                if (captured.text.length < 80 && captured.shots.isEmpty()) {
                    MediaFiles.deletePaths(this, captured.shots)
                    return@execute
                }
                val sig = (captured.title + "|" + captured.text.take(240)).replace(Regex("\\s+"), "")
                val finishedAt = System.currentTimeMillis()
                if (sig.length >= 20 &&
                    lastAutoPkg == pkg &&
                    finishedAt - lastAutoSigAt < AUTO_READ_SAME_PAGE_WINDOW_MS &&
                    lastAutoSignature.isNotBlank() &&
                    PrivacyRules.isNearlySame(lastAutoSignature, sig)
                ) {
                    Logx.i("Auto-read skipped duplicate page on $pkg")
                    MediaFiles.deletePaths(this, captured.shots)
                    return@execute
                }
                // 仅在确认要执行有效分析时才刷新冷却时间，避免误切应用锁死 60 秒
                lastAutoAt = finishedAt
                lastAutoPkg = pkg
                lastAutoSignature = sig
                lastAutoSigAt = finishedAt
                val app = nameOf(pkg)
                val res = PipelineHost.analyze(
                    this, app, captured.title, "", captured.text, "a11y",
                    mediaPaths = captured.shots, preferVision = captured.shots.isNotEmpty()
                )
                if (res.reusedFromDedupe) {
                    MediaFiles.deletePaths(this, captured.shots)
                }
                FloatingOrbService.notifyResult(this, res)
                Notifier.showResult(this, res, app)
            } finally {
                autoDwellPending.set(false)
            }
        }
    }

    override fun onInterrupt() {}

    override fun onUnbind(intent: Intent?): Boolean {
        self = null
        return super.onUnbind(intent)
    }

    override fun onDestroy() {
        self = null
        super.onDestroy()
    }

    private fun pkgOf(node: AccessibilityNodeInfo): String =
        runCatching { node.packageName?.toString().orEmpty() }.getOrDefault("")

    private fun readScreenTree(): Pair<List<String>, String> {
        val headerNodes = ArrayList<NodeText>()
        val bodyNodes = ArrayList<NodeText>()
        val budget = 8000
        val dm = resources.displayMetrics
        val screenHeight = dm.heightPixels
        val screenWidth = dm.widthPixels

        runCatching {
            val apps = windows?.filter { it.type == AccessibilityWindowInfo.TYPE_APPLICATION }
                ?.sortedByDescending { it.layer }
                ?: emptyList()
            for (w in apps) {
                val root = runCatching { w.root }.getOrNull() ?: continue
                if (!isWatch(pkgOf(root))) continue
                walk(root, headerNodes, bodyNodes, budget, screenHeight, screenWidth)
                if (bodyNodes.isNotEmpty() || headerNodes.isNotEmpty()) break
            }
        }
        if (bodyNodes.isEmpty() && headerNodes.isEmpty()) {
            val root = rootInActiveWindow
            if (root != null && isWatch(pkgOf(root))) walk(root, headerNodes, bodyNodes, budget, screenHeight, screenWidth)
        }
        val headers = headerNodes
            .sortedWith(compareBy<NodeText> { it.top / 24 }.thenBy { it.left })
            .map { it.text }
            .distinct()
        val bodyText = bodyNodes
            .sortedWith(compareBy<NodeText> { it.top / 24 }.thenBy { it.left })
            .map { it.text }
            .distinct()
            .joinToString("\n")
            .take(14000)
        return headers to bodyText
    }

    private fun walk(
        node: AccessibilityNodeInfo?,
        headers: MutableList<NodeText>,
        body: MutableList<NodeText>,
        budget: Int,
        screenH: Int,
        screenW: Int
    ) {
        if (node == null) return
        var count = 0
        val rect = Rect()
        val stack = ArrayDeque<AccessibilityNodeInfo>()
        stack.addLast(node)
        while (stack.isNotEmpty() && count < budget) {
            val n = stack.removeLast()
            count++
            if (!runCatching { n.isVisibleToUser }.getOrDefault(true)) continue
            val isHardSkip = hardSensitiveNode(n)
            if (!isHardSkip) {
                n.getBoundsInScreen(rect)
                val inHoriz = ContentCleaner.isWithinHorizontalViewport(rect.left, rect.right, screenW)
                if (inHoriz) {
                    val inHeader = ContentCleaner.isWithinHeaderTitleBounds(rect.top, rect.bottom, screenH)
                    val inBounds = ContentCleaner.isWithinReadingBounds(rect.top, rect.bottom, screenH)
                    val isButton = runCatching { n.className?.toString()?.contains("Button") == true }.getOrDefault(false)
                    if (inHeader || (inBounds && !isButton)) {
                        val t = n.text?.toString()?.trim().orEmpty()
                        val minLen = if (isButton) 6 else 2
                        if (t.length >= minLen && !t.startsWith("http") && !PrivacyRules.isSensitiveText(t) && !ContentCleaner.isLikelyNoiseLine(t)) {
                            val nt = NodeText(t, rect.top, rect.left)
                            if (inHeader) headers.add(nt)
                            if (inBounds && !isButton) body.add(nt)
                        }
                        val d = n.contentDescription?.toString()?.trim().orEmpty()
                        val minDescLen = if (isButton) 6 else 4
                        if (d.length >= minDescLen && d != t && !PrivacyRules.isSensitiveText(d) && !ContentCleaner.isLikelyNoiseLine(d)) {
                            val nt = NodeText(d, rect.top, rect.left)
                            if (inHeader) headers.add(nt)
                            if (inBounds && !isButton) body.add(nt)
                        }
                    }
                }
            }
            for (i in n.childCount - 1 downTo 0) {
                runCatching { n.getChild(i) }.getOrNull()?.let { stack.addLast(it) }
            }
        }
    }

    private fun hardSensitiveNode(n: AccessibilityNodeInfo): Boolean {
        return try {
            if (n.isPassword) return true
            val cls = n.className?.toString().orEmpty()
            if (cls.contains("EditText") || cls.contains("AutoCompleteTextView")) return true
            PrivacyRules.isSensitiveViewId(n.viewIdResourceName.orEmpty())
        } catch (_: Exception) {
            false
        }
    }

    private fun hasWeChatChatUi(root: AccessibilityNodeInfo): Boolean {
        var count = 0
        val stack = ArrayDeque<AccessibilityNodeInfo>()
        stack.addLast(root)
        while (stack.isNotEmpty() && count < 400) {
            val n = stack.removeLast()
            count++
            val t = n.text?.toString()?.trim().orEmpty()
            val d = n.contentDescription?.toString()?.trim().orEmpty()
            if (t in PrivacyRules.WECHAT_CHAT_MARKERS || d in PrivacyRules.WECHAT_CHAT_MARKERS) return true
            for (i in 0 until n.childCount) {
                runCatching { n.getChild(i) }.getOrNull()?.let { stack.addFirst(it) }
            }
        }
        return false
    }

    private fun hasWebViewNode(root: AccessibilityNodeInfo): Boolean {
        var count = 0
        val stack = ArrayDeque<AccessibilityNodeInfo>()
        stack.addLast(root)
        while (stack.isNotEmpty() && count < 400) {
            val n = stack.removeLast()
            count++
            val cls = n.className?.toString().orEmpty()
            if (cls.contains("WebView", true) || cls.contains("XWeb", true) || cls.contains("XWalk", true)) {
                return true
            }
            for (i in 0 until n.childCount) {
                runCatching { n.getChild(i) }.getOrNull()?.let { stack.addFirst(it) }
            }
        }
        return false
    }
}
