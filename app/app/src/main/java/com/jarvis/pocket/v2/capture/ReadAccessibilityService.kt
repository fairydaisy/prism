package com.jarvis.pocket.v2.capture

import android.accessibilityservice.AccessibilityService
import android.accessibilityservice.GestureDescription
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.graphics.Path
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
import java.util.concurrent.CountDownLatch
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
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

        fun isEcommerceSafeToRead(): Boolean {
            val s = self ?: return false
            if (!ReadWhitelistDefaults.isEcommerceApp(lastPkg)) return true
            if (PrivacyRules.isEcommerceBlockedClass(lastClass)) return false
            val root = runCatching { s.rootInActiveWindow }.getOrNull()
            if (root != null && ReadWhitelistDefaults.normalizePkg(s.pkgOf(root)) == ReadWhitelistDefaults.normalizePkg(lastPkg)) {
                if (s.hasEcommerceSensitiveUi(root)) return false
            }
            return true
        }

        /** 返回 CapturedPage(智能识别标题, 清洗后的干净正文, 截屏文件路径列表) */
        fun captureCurrentPage(
            onProgress: ((step: Int, total: Int) -> Unit)? = null,
            stopBurst: AtomicBoolean? = null,
            allowAutoScroll: Boolean = true
        ): CapturedPage {
            val s = self ?: return CapturedPage("", "", emptyList())
            if (!isWatch(lastPkg)) return CapturedPage("", "", emptyList())
            if (lastPkg == PrivacyRules.WECHAT_PKG && !isWeChatSafeToRead()) return CapturedPage("", "", emptyList())
            if (ReadWhitelistDefaults.isEcommerceApp(lastPkg) && !isEcommerceSafeToRead()) return CapturedPage("", "", emptyList())

            val appHint = nameOf(lastPkg)
            if (lastPkg == "com.xingin.xhs" && allowAutoScroll) {
                return captureXiaohongshuPage(s, onProgress, stopBurst)
            }
            if (lastPkg == "com.zhihu.android" && allowAutoScroll) {
                return captureZhihuPage(s, onProgress, stopBurst)
            }
            if (ReadWhitelistDefaults.isBrowserApp(lastPkg) && allowAutoScroll) {
                return captureBrowserPage(s, onProgress, stopBurst)
            }
            if (ReadWhitelistDefaults.isEcommerceApp(lastPkg) && allowAutoScroll) {
                return captureEcommercePage(s, onProgress, stopBurst)
            }
            val (headerLines, rawTree) = runCatching { s.readScreenTree() }.getOrDefault(emptyList<String>() to "")
            val cleanedTree = ContentCleaner.clean(rawTree, appHint).cleanText
            var bestTitle = ContentCleaner.pickBestTitle(headerLines, cleanedTree, appHint)

            val isImageApp = ReadWhitelistDefaults.isImageApp(lastPkg)
            val isSingleShot = ReadWhitelistDefaults.isSingleShotImageApp(lastPkg)
            if (cleanedTree.length >= 220 && !isImageApp && !isSingleShot) {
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
                    if (!interruptibleSleep(PAGE_GAP_MS, stopBurst)) break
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
            val merged = ContentCleaner.mergeBodyAndOcr(cleanedTree, combinedOcr, appHint)
            if (bestTitle.isBlank()) {
                bestTitle = ContentCleaner.pickBestTitle(headerLines, merged, appHint)
            }
            return CapturedPage(bestTitle, merged, shotFiles.map { it.absolutePath })
        }

        private fun interruptibleSleep(ms: Long, stopBurst: AtomicBoolean?): Boolean {
            var waited = 0L
            while (waited < ms) {
                if (stopBurst?.get() == true) return false
                val step = minOf(120L, ms - waited)
                runCatching { Thread.sleep(step) }
                waited += step
            }
            return stopBurst?.get() != true
        }

        private fun captureSlowScrollText(
            s: ReadAccessibilityService,
            appHint: String,
            maxPages: Int,
            cutRegex: Regex,
            endMarkers: List<String>,
            onProgress: ((step: Int, total: Int) -> Unit)?,
            stopBurst: AtomicBoolean?,
            safetyCheck: (() -> Boolean)? = null,
            staleLimit: Int = 2
        ): Pair<List<String>, String> {
            val dm = s.resources.displayMetrics
            val sw = dm.widthPixels.toFloat()
            val sh = dm.heightPixels.toFloat()

            val (firstHeaders, firstBody) = runCatching { s.readScreenTree() }.getOrDefault(emptyList<String>() to "")
            val mergedHeaders = ArrayList<String>(firstHeaders)
            val collectedLines = ArrayList<String>()
            val seenNorm = HashSet<String>()
            var totalChars = 0
            var staleCount = 0

            fun appendScreen(rawBody: String): Pair<Int, Boolean> {
                var addedChars = 0
                var shouldStop = false
                for (rawLine in rawBody.lineSequence()) {
                    val line = rawLine.trim()
                    if (line.isEmpty()) continue
                    if (cutRegex.containsMatchIn(line)) {
                        shouldStop = true
                        break
                    }
                    if (totalChars >= 100 && endMarkers.any { line.contains(it) }) {
                        shouldStop = true
                        continue
                    }
                    val norm = line.replace(Regex("\\s+"), "")
                    if (norm.length >= 2 && seenNorm.add(norm)) {
                        collectedLines.add(line)
                        addedChars += norm.length
                        totalChars += norm.length
                    }
                }
                return addedChars to shouldStop
            }

            onProgress?.invoke(1, maxPages)
            var (_, hitEnd) = appendScreen(firstBody)
            var step = 1
            while (!hitEnd && step < maxPages && stopBurst?.get() != true) {
                if (safetyCheck != null && !safetyCheck()) break
                // 平滑慢拖约 44% 屏高，避免触发惯性飞滑跳过中间段落
                if (!s.performSwipe(sw * 0.50f, sh * 0.74f, sw * 0.50f, sh * 0.30f, 580L)) break
                if (!interruptibleSleep(420L, stopBurst)) break
                if (safetyCheck != null && !safetyCheck()) break
                step++
                onProgress?.invoke(step, maxPages)
                val (nextHeaders, nextBody) = runCatching { s.readScreenTree() }.getOrDefault(emptyList<String>() to "")
                if (step == 2) {
                    nextHeaders.forEach { if (it !in mergedHeaders) mergedHeaders.add(it) }
                }
                val (added, endFlag) = appendScreen(nextBody)
                if (endFlag) {
                    hitEnd = true
                    break
                }
                if (added < 35) {
                    staleCount++
                    if (staleCount >= staleLimit) break
                } else {
                    staleCount = 0
                }
            }

            val mergedRaw = collectedLines.joinToString("\n")
            val cleaned = ContentCleaner.clean(mergedRaw, appHint).cleanText
            return mergedHeaders to cleaned
        }

        private fun captureSingleFallbackOcr(
            s: ReadAccessibilityService,
            appHint: String,
            force: Boolean
        ): Pair<File, String>? {
            val ctx = s.applicationContext
            val bmp = ScreenCapture.grab(s, force = force) ?: return null
            val file = try {
                ScreenCapture.saveJpeg(ctx, bmp)
            } finally {
                if (!bmp.isRecycled) bmp.recycle()
            } ?: return null
            val ocr = OcrEngine.recognizeSingle(ctx, file)
            val cleanedOcr = ContentCleaner.clean(ocr, appHint).cleanText
            return file to cleanedOcr
        }

        /**
         * 知乎「自动滚屏读全文」：
         * - 仅在悬浮球主动点按时触发（allowAutoScroll = true），纯文本不截图、零视觉 Token 消耗；
         * - 自动识别评论区 / 下一个回答 / 文末编辑时间并及时刹停，避免杂音混入。
         */
        private fun captureZhihuPage(
            s: ReadAccessibilityService,
            onProgress: ((step: Int, total: Int) -> Unit)?,
            stopBurst: AtomicBoolean?
        ): CapturedPage {
            val appHint = "知乎"
            val maxPages = SettingsStore.scrollDepth(s).zhihuMax
            val cutRegex = Regex("^(全部评论|查看全部\\s*\\d*\\s*条评论|写下你的评论|还没有评论|下一个回答|继续浏览下一个回答|相关推荐|推荐阅读|广告\\s*$|知乎广告)")
            val endMarkers = listOf("编辑于 ", "发布于 ", "著作权归作者所有", "禁止转载")
            val (mergedHeaders, cleaned) = captureSlowScrollText(
                s = s,
                appHint = appHint,
                maxPages = maxPages,
                cutRegex = cutRegex,
                endMarkers = endMarkers,
                onProgress = onProgress,
                stopBurst = stopBurst
            )
            if (cleaned.length < 40) {
                val shot = captureSingleFallbackOcr(s, appHint, force = true)
                if (shot != null) {
                    val merged = ContentCleaner.mergeBodyAndOcr(cleaned, shot.second, appHint)
                    val title = ContentCleaner.pickBestTitle(mergedHeaders, merged, appHint)
                    return CapturedPage(title, merged, listOf(shot.first.absolutePath))
                }
            }
            val bestTitle = ContentCleaner.pickBestTitle(mergedHeaders, cleaned, appHint)
            return CapturedPage(bestTitle, cleaned, emptyList())
        }

        /**
         * 浏览器「自动滚屏读全文」：完整复用知乎平滑慢拖，上限跟随设置中的滚屏深度，遇评论/推荐/版权行刹停。
         */
        private fun captureBrowserPage(
            s: ReadAccessibilityService,
            onProgress: ((step: Int, total: Int) -> Unit)?,
            stopBurst: AtomicBoolean?
        ): CapturedPage {
            val appHint = "浏览器"
            val maxPages = SettingsStore.scrollDepth(s).browserMax
            val cutRegex = Regex("^(全部评论|热门评论|写评论|发表评论|相关推荐|推荐阅读|猜你喜欢|延伸阅读|广告\\s*$|Copyright|©\\s*\\d{4})")
            val endMarkers = listOf("本文来自", "原文链接", "责任编辑", "著作权归作者所有", "禁止转载", "阅读原文")
            val (mergedHeaders, cleaned) = captureSlowScrollText(
                s = s,
                appHint = appHint,
                maxPages = maxPages,
                cutRegex = cutRegex,
                endMarkers = endMarkers,
                onProgress = onProgress,
                stopBurst = stopBurst
            )
            if (cleaned.length < 40) {
                val shot = captureSingleFallbackOcr(s, appHint, force = true)
                if (shot != null) {
                    val merged = ContentCleaner.mergeBodyAndOcr(cleaned, shot.second, appHint)
                    val title = ContentCleaner.pickBestTitle(mergedHeaders, merged, appHint)
                    return CapturedPage(title, merged, listOf(shot.first.absolutePath))
                }
            }
            val bestTitle = ContentCleaner.pickBestTitle(mergedHeaders, cleaned, appHint)
            return CapturedPage(bestTitle, cleaned, emptyList())
        }

        /**
         * 购物软件「多屏图文 + 隐私硬拦截」：
         * - 每次滚屏前实时校验 isEcommerceSafeToRead()，严禁读取订单/地址/支付/结算界面；
         * - 首屏仅抓取 1 张图做 OCR/视觉互补（绝不连拍多张）；
         * - 遇“猜你喜欢/看了又看/为你推荐”立即刹停，staleLimit = 3 以越过商品纯图分割带。
         */
        private fun captureEcommercePage(
            s: ReadAccessibilityService,
            onProgress: ((step: Int, total: Int) -> Unit)?,
            stopBurst: AtomicBoolean?
        ): CapturedPage {
            if (!isEcommerceSafeToRead()) return CapturedPage("", "", emptyList())
            val appHint = nameOf(lastPkg).ifBlank { "购物" }
            val maxPages = SettingsStore.scrollDepth(s).ecommerceMax
            val firstShot = captureSingleFallbackOcr(s, appHint, force = false)
            val cutRegex = Regex("^(猜你喜欢|看了又看|为你推荐|店铺推荐|同类推荐|相关推荐|更多推荐|本店热销|大家都在买|逛逛更多)")
            val endMarkers = listOf("已经到底了", "没有更多了", "到底啦")
            val (mergedHeaders, cleanedDom) = captureSlowScrollText(
                s = s,
                appHint = appHint,
                maxPages = maxPages,
                cutRegex = cutRegex,
                endMarkers = endMarkers,
                onProgress = onProgress,
                stopBurst = stopBurst,
                safetyCheck = { isEcommerceSafeToRead() },
                staleLimit = 3
            )
            val merged = ContentCleaner.mergeBodyAndOcr(cleanedDom, firstShot?.second.orEmpty(), appHint)
            val bestTitle = ContentCleaner.pickBestTitle(mergedHeaders, merged, appHint)
            val shotPaths = if (firstShot != null) listOf(firstShot.first.absolutePath) else emptyList()
            return CapturedPage(bestTitle, merged, shotPaths)
        }

        /**
         * 小红书「全自动巡航」采集：
         * 1) 自动读取轮播页码（如 1/6），左滑翻拍图片并做 8x8 均值哈希防重复末页刹停（上限 9 张）；
         * 2) 拍完后自动上滑 1~2 屏读取图片下方的完整标题与笔记正文；
         * 3) 互补合并正文与图片文字，标题严格跳过顶部作者昵称栏。
         */
        private fun captureXiaohongshuPage(
            s: ReadAccessibilityService,
            onProgress: ((step: Int, total: Int) -> Unit)?,
            stopBurst: AtomicBoolean?
        ): CapturedPage {
            val ctx = s.applicationContext
            val appHint = "小红书"
            val dm = s.resources.displayMetrics
            val sw = dm.widthPixels.toFloat()
            val sh = dm.heightPixels.toFloat()

            val (_, initialTree) = runCatching { s.readScreenTree() }.getOrDefault(emptyList<String>() to "")
            val maxSlides = (s.detectXhsCarouselTotal() ?: 9).coerceIn(1, 9)

            val shotFiles = ArrayList<File>()
            val ocrParts = ArrayList<String>()
            var lastHash: Long? = null
            var lastOcrNorm = ""

            for (i in 0 until maxSlides) {
                if (i > 0 && stopBurst?.get() == true) break
                onProgress?.invoke(i + 1, maxSlides)
                val bmp = ScreenCapture.grab(s, force = i > 0) ?: continue
                val imgHash = computeImageHash(bmp)
                val file = try {
                    ScreenCapture.saveJpeg(ctx, bmp)
                } finally {
                    if (!bmp.isRecycled) bmp.recycle()
                } ?: continue

                val ocrText = OcrEngine.recognizeSingle(ctx, file)
                val cleanedOcr = ContentCleaner.clean(ocrText, appHint).cleanText
                val normOcr = cleanedOcr.replace(Regex("\\s+"), "")

                val sameVisual = lastHash != null && hammingDistance(lastHash, imgHash) <= 4
                val sameText = normOcr.isEmpty() || lastOcrNorm.isEmpty() || PrivacyRules.isNearlySame(lastOcrNorm, normOcr)
                if (i > 0 && sameVisual && sameText) {
                    runCatching { file.delete() }
                    break
                }

                shotFiles.add(file)
                lastHash = imgHash
                if (cleanedOcr.length >= 10 && (lastOcrNorm.isEmpty() || !PrivacyRules.isNearlySame(lastOcrNorm, normOcr))) {
                    lastOcrNorm = normOcr
                    ocrParts.add(cleanedOcr)
                }

                if (i < maxSlides - 1 && stopBurst?.get() != true) {
                    val swiped = s.performSwipe(sw * 0.82f, sh * 0.36f, sw * 0.18f, sh * 0.36f, 260L)
                    if (!swiped) break
                    if (!interruptibleSleep(650L, stopBurst)) break
                }
            }

            // 自动上滑读取图片下方的标题与完整笔记正文
            var scrolledTree1 = ""
            var scrolledTree2 = ""
            if (stopBurst?.get() != true) {
                if (s.performSwipe(sw * 0.50f, sh * 0.78f, sw * 0.50f, sh * 0.24f, 320L)) {
                    interruptibleSleep(550L, stopBurst)
                    scrolledTree1 = runCatching { s.readScreenTree().second }.getOrDefault("")
                    val initSet = initialTree.lineSequence().map { it.trim() }.filter { it.isNotBlank() }.toSet()
                    val newChars = scrolledTree1.lineSequence()
                        .map { it.trim() }
                        .filter { it.isNotBlank() && it !in initSet }
                        .sumOf { it.length }
                    if (newChars >= 80 && stopBurst?.get() != true) {
                        if (s.performSwipe(sw * 0.50f, sh * 0.78f, sw * 0.50f, sh * 0.30f, 320L)) {
                            interruptibleSleep(500L, stopBurst)
                            scrolledTree2 = runCatching { s.readScreenTree().second }.getOrDefault("")
                        }
                    }
                }
            }

            val mergedRawTree = listOf(initialTree, scrolledTree1, scrolledTree2)
                .flatMap { it.lineSequence().map(String::trim) }
                .filter { it.isNotBlank() }
                .distinct()
                .joinToString("\n")
            val cleanedTree = ContentCleaner.clean(mergedRawTree, appHint).cleanText
            val combinedOcr = ocrParts.joinToString("\n\n").trim()
            val merged = ContentCleaner.mergeBodyAndOcr(cleanedTree, combinedOcr, appHint)
            val bestTitle = ContentCleaner.pickBestTitle(emptyList(), cleanedTree.ifBlank { merged }, appHint)
            return CapturedPage(bestTitle, merged, shotFiles.map { it.absolutePath })
        }

        private fun computeImageHash(bmp: Bitmap): Long {
            val w = bmp.width
            val h = bmp.height
            if (w <= 0 || h <= 0) return 0L
            val left = (w * 0.05f).toInt().coerceIn(0, w - 1)
            val right = (w * 0.95f).toInt().coerceIn(left + 1, w)
            val top = (h * 0.12f).toInt().coerceIn(0, h - 1)
            val bottom = (h * 0.62f).toInt().coerceIn(top + 1, h)
            val roiW = right - left
            val roiH = bottom - top
            val vals = IntArray(64)
            var sum = 0L
            for (r in 0 until 8) {
                val py = top + (roiH * (r + 0.5f) / 8f).toInt().coerceIn(0, roiH - 1)
                for (c in 0 until 8) {
                    val px = left + (roiW * (c + 0.5f) / 8f).toInt().coerceIn(0, roiW - 1)
                    val color = bmp.getPixel(px, py)
                    val gray = (((color shr 16) and 0xFF) * 30 + ((color shr 8) and 0xFF) * 59 + (color and 0xFF) * 11) / 100
                    vals[r * 8 + c] = gray
                    sum += gray
                }
            }
            val avg = sum / 64L
            var hash = 0L
            for (i in 0 until 64) {
                if (vals[i] >= avg) hash = hash or (1L shl i)
            }
            return hash
        }

        private fun hammingDistance(a: Long, b: Long): Int = java.lang.Long.bitCount(a xor b)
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
                if (ReadWhitelistDefaults.isEcommerceApp(pkg) && !isEcommerceSafeToRead()) return@execute
                val captured = captureCurrentPage(allowAutoScroll = false)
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

    private fun performSwipe(x1: Float, y1: Float, x2: Float, y2: Float, durationMs: Long): Boolean {
        return try {
            val path = Path().apply {
                moveTo(x1, y1)
                lineTo(x2, y2)
            }
            val stroke = GestureDescription.StrokeDescription(path, 0L, durationMs.coerceIn(100L, 1200L))
            val gesture = GestureDescription.Builder().addStroke(stroke).build()
            val latch = CountDownLatch(1)
            var ok = false
            val dispatched = dispatchGesture(gesture, object : GestureResultCallback() {
                override fun onCompleted(gestureDescription: GestureDescription?) {
                    ok = true
                    latch.countDown()
                }

                override fun onCancelled(gestureDescription: GestureDescription?) {
                    ok = false
                    latch.countDown()
                }
            }, null)
            if (!dispatched) return false
            latch.await(1500L, TimeUnit.MILLISECONDS)
            ok
        } catch (e: Exception) {
            Logx.i("swipe gesture failed: ${e.message}")
            false
        }
    }

    private fun detectXhsCarouselTotal(): Int? {
        val ratioRe = Regex("^(\\d{1,2})/(\\d{1,2})$")
        val root = runCatching {
            windows?.filter { it.type == AccessibilityWindowInfo.TYPE_APPLICATION }
                ?.sortedByDescending { it.layer }
                ?.firstOrNull { w -> w.root?.let { pkgOf(it) == "com.xingin.xhs" } == true }
                ?.root
        }.getOrNull() ?: rootInActiveWindow ?: return null
        if (pkgOf(root) != "com.xingin.xhs") return null
        var count = 0
        val stack = ArrayDeque<AccessibilityNodeInfo>()
        stack.addLast(root)
        while (stack.isNotEmpty() && count < 600) {
            val n = stack.removeLast()
            count++
            val t = n.text?.toString()?.trim().orEmpty()
            val d = n.contentDescription?.toString()?.trim().orEmpty()
            for (cand in listOf(t, d)) {
                val m = ratioRe.matchEntire(cand) ?: continue
                val cur = m.groupValues[1].toIntOrNull() ?: continue
                val total = m.groupValues[2].toIntOrNull() ?: continue
                if (cur in 1..total && total in 2..15) return total
            }
            for (i in n.childCount - 1 downTo 0) {
                runCatching { n.getChild(i) }.getOrNull()?.let { stack.addLast(it) }
            }
        }
        return null
    }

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

    private fun hasEcommerceSensitiveUi(root: AccessibilityNodeInfo): Boolean {
        var count = 0
        val stack = ArrayDeque<AccessibilityNodeInfo>()
        stack.addLast(root)
        val texts = ArrayList<String>(64)
        while (stack.isNotEmpty() && count < 400) {
            val n = stack.removeLast()
            count++
            val t = n.text?.toString()?.trim().orEmpty()
            val d = n.contentDescription?.toString()?.trim().orEmpty()
            if (t.isNotEmpty()) texts.add(t)
            if (d.isNotEmpty()) texts.add(d)
            for (i in 0 until n.childCount) {
                runCatching { n.getChild(i) }.getOrNull()?.let { stack.addFirst(it) }
            }
        }
        return PrivacyRules.hasEcommerceSensitiveMarker(texts)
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
