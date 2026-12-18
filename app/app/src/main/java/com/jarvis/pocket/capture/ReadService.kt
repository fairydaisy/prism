package com.jarvis.pocket.capture

import android.accessibilityservice.AccessibilityService
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.provider.Settings
import android.view.accessibility.AccessibilityEvent
import android.view.accessibility.AccessibilityNodeInfo
import android.view.accessibility.AccessibilityWindowInfo
import com.jarvis.pocket.data.Vision
import com.jarvis.pocket.net.Llm
import com.jarvis.pocket.util.Logx
import com.jarvis.pocket.util.Ocr

/**
 * 读屏服务：把当前页面上的文字读出来，交给认知引擎打分。
 *
 * 入口：用户点桌宠（只在白名单 App 里生效，一次一读，不常驻后台偷看）。
 * 文字太少、或在小红书这类图文 App 里，会自动截屏 + OCR，最多连拍 5 页。
 *
 * 只读结构 + 一张本地截图，不上传、不常驻。
 */
class ReadService : AccessibilityService() {

    companion object {
        @Volatile private var self: ReadService? = null

        val alive: Boolean get() = self != null

        @Volatile var lastPkg: String = ""
            private set

        @Volatile var lastClass: String = ""
            private set

        const val WECHAT_PKG = PrivacyRules.WECHAT_PKG

        private val WATCH = linkedMapOf(
            "com.xingin.xhs" to "小红书",
            "com.zhihu.android" to "知乎",
            "com.tencent.weibo" to "微博",
            "com.sina.weibo" to "微博",
            "tv.danmaku.bili" to "B站",
            WECHAT_PKG to "公众号",
            "com.taobao.taobao" to "淘宝",
            "com.jingdong.app.mall" to "京东",
            "com.ss.android.ugc.aweme" to "抖音",
            "com.twitter.android" to "X",
            "com.google.android.youtube" to "YouTube",
            "org.telegram.messenger" to "Telegram",
            "com.xunmeng.pinduoduo" to "拼多多"
        )

        fun isWeChatArticleClass(cls: String): Boolean = PrivacyRules.isWeChatArticleClass(cls)

        /** 判断当前微信前台是不是可安全读取的公众号文章页（非聊天页）。 */
        fun isWeChatSafeToRead(): Boolean {
            val s = self ?: return false
            if (lastPkg != WECHAT_PKG) return true
            if (PrivacyRules.isWeChatBlockedClass(lastClass)) {
                Logx.i("微信隐私拦截：命中非文章页面 class=$lastClass")
                return false
            }
            val root = try { s.rootInActiveWindow } catch (_: Exception) { null }
            if (root != null && s.pkgOf(root) == WECHAT_PKG) {
                if (s.hasWeChatChatUi(root)) {
                    Logx.i("微信隐私拦截：检测到聊天界面特征，拒绝读屏")
                    return false
                }
                if (s.hasWebViewNode(root)) return true
            }
            val ok = isWeChatArticleClass(lastClass)
            if (!ok) Logx.i("微信隐私拦截：未检测到公众号文章 WebView，class=$lastClass")
            return ok
        }

        /** 主要内容在图里的 App：文字再多也连拍几页 */
        private val IMAGE_APPS = setOf(
            "com.xingin.xhs", "com.ss.android.ugc.aweme", "tv.danmaku.bili", "com.sina.weibo"
        )

        /** 连拍页数与间隔：6 秒窗口内最多 5 张 */
        private const val PAGES = 5
        private const val PAGE_GAP_MS = 900L

        fun isWatch(pkg: String): Boolean = WATCH.containsKey(pkg)

        /**
         * 随 App 开关自动启停无障碍服务。
         * 需要一次性授权：adb shell pm grant com.jarvis.pocket android.permission.WRITE_SECURE_SETTINGS
         * 没有权限时静默失败，只在日志里留一行。
         */
        fun autoOn(ctx: Context) = switch(ctx, true)

        fun autoOff(ctx: Context) = switch(ctx, false)

        private fun switch(ctx: Context, on: Boolean) {
            try {
                val cr = ctx.contentResolver
                val me = android.content.ComponentName(ctx, ReadService::class.java).flattenToString()
                val key = android.provider.Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES
                val cur = android.provider.Settings.Secure.getString(cr, key) ?: ""
                val list = cur.split(':').filter { it.isNotBlank() }.toMutableList()
                if (on) {
                    if (!list.contains(me)) list.add(me)
                } else {
                    list.removeAll { it == me }
                }
                android.provider.Settings.Secure.putString(cr, key, list.joinToString(":"))
                android.provider.Settings.Secure.putInt(
                    cr, android.provider.Settings.Secure.ACCESSIBILITY_ENABLED,
                    if (list.isNotEmpty()) 1 else 0
                )
            } catch (e: Exception) {
                Logx.e("自动开关读屏失败：${e.message}")
            }
        }

        fun nameOf(pkg: String): String = WATCH[pkg] ?: ""

        fun isEnabled(ctx: Context): Boolean {
            val flat = Settings.Secure.getString(
                ctx.contentResolver,
                Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES
            ) ?: return false
            val me = ComponentName(ctx, ReadService::class.java).flattenToString()
            return flat.split(':').any { it.equals(me, ignoreCase = true) }
        }

        fun openSettings(ctx: Context) {
            val i = Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS)
            i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            try {
                ctx.startActivity(i)
            } catch (e: Exception) {
                Logx.e("打不开无障碍设置：${e.message}")
            }
        }

        /**
         * 读一屏：先读文字结构；文字少或图文 App 再截屏，连拍最多 5 页各自 OCR，
         * 合并成正文。必须在子线程调用（OCR 会阻塞几秒）。
         */
        fun readNow(
            onProgress: ((step: Int, total: Int) -> Unit)? = null,
            stopBurst: java.util.concurrent.atomic.AtomicBoolean? = null
        ): String {
            val s = self ?: return ""
            // 前台不是白名单 App 就直接拒绝：宁可读不到，也不要把系统弹窗/选择器当成正文记进历史
            if (!isWatch(lastPkg)) {
                Logx.i("读屏拒绝：前台不是白名单 App（pkg=$lastPkg）")
                return ""
            }
            if (lastPkg == WECHAT_PKG && !isWeChatSafeToRead()) {
                return ""
            }
            val text = try {
                s.readScreen()
            } catch (e: Exception) {
                Logx.e("读屏失败：${e.javaClass.simpleName}: ${e.message}")
                ""
            }
            return text + readPicture(s, text.length, lastPkg, onProgress, stopBurst)
        }

        private fun readPicture(
            s: ReadService,
            textLen: Int,
            pkg: String,
            onProgress: ((step: Int, total: Int) -> Unit)? = null,
            stopBurst: java.util.concurrent.atomic.AtomicBoolean? = null
        ): String {
            val imageApp = IMAGE_APPS.contains(pkg)
            if (textLen >= 200 && !imageApp) return ""

            val ctx = s.applicationContext
            val pages = if (imageApp) PAGES else 1
            val parts = mutableListOf<String>()
            var lastOcrNorm = ""
            var lastFile: java.io.File? = null

            for (i in 0 until pages) {
                if (i > 0 && stopBurst?.get() == true) {
                    Logx.i("连拍提前结束：已拍 $i 页")
                    break
                }
                if (i > 0) {
                    try {
                        // 分片睡眠，让「点一下提前结束」反应更快
                        var waited = 0L
                        while (waited < PAGE_GAP_MS) {
                            if (stopBurst?.get() == true) break
                            Thread.sleep(150)
                            waited += 150
                        }
                        if (stopBurst?.get() == true) {
                            Logx.i("连拍提前结束：已拍 $i 页")
                            break
                        }
                    } catch (e: InterruptedException) {
                        break
                    }
                }
                if (pages > 1) onProgress?.invoke(i + 1, pages)
                val bmp = ScreenShot.grab(s, force = i > 0) ?: continue
                val file = try {
                    ScreenShot.save(ctx, bmp)
                } finally {
                    if (!bmp.isRecycled) bmp.recycle()
                } ?: continue
                lastFile = file
                val one = try {
                    Ocr.recognize(ctx, file)
                } catch (e: Exception) {
                    Logx.e("OCR 失败：${e.message}")
                    ""
                }
                if (one.length < 10) continue
                // 连续两页 OCR 文本几乎一样（用户没翻页）：跳过重复，避免浪费 token
                val norm = one.replace(Regex("\\s+"), "")
                if (lastOcrNorm.isNotEmpty() && isNearlySame(lastOcrNorm, norm)) {
                    Logx.i("OCR 第${i + 1}页与上一页重复，跳过")
                    continue
                }
                lastOcrNorm = norm
                Logx.i("OCR 第${i + 1}页：${one.length} 字")
                parts.add(if (pages > 1) "【第 ${parts.size + 1} 页】\n$one" else one)
            }

            if (parts.isEmpty()) return ""
            var t = parts.joinToString("\n\n")

            val vc = Vision.get(ctx)
            if (vc.ready && lastFile != null) {
                try {
                    val seen = Llm.chatVision(
                        vc.baseUrl, vc.apiKey, vc.model,
                        "你是 OCR 助手。把这张手机截图里的主要文字原样抄下来，" +
                            "保留标题/正文/评论的先后顺序，不要评论、不要总结。",
                        "请抄写截图里的文字",
                        lastFile, 1500, 0.0
                    ).trim()
                    if (seen.length > t.length) {
                        Logx.i("看图模型：${seen.length} 字，采用看图结果")
                        t = seen
                    }
                } catch (e: Exception) {
                    Logx.e("看图失败：${e.message}")
                }
            }

            if (t.length < 10) return ""
            return "\n【截图内容】\n" + t
        }

        private fun isNearlySame(a: String, b: String): Boolean = PrivacyRules.isNearlySame(a, b)
    }

    override fun onServiceConnected() {
        super.onServiceConnected()
        self = this
        Logx.i("读屏服务已连接")
    }

    /** 上次「自动读」的时间戳，用来限流 */
    private var lastAutoAt = 0L
    private val AUTO_GAP_MS = 60_000L

    override fun onAccessibilityEvent(event: AccessibilityEvent?) {
        val pkg = event?.packageName?.toString() ?: return
        if (pkg == applicationContext.packageName) return
        if (pkg.startsWith("com.android.systemui")) return
        val cls = event.className?.toString().orEmpty()
        if (pkg != lastPkg) {
            lastPkg = pkg
            lastClass = if (event.eventType == AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED) cls else ""
        } else if (event.eventType == AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED && cls.isNotBlank()) {
            // 只记录真正的 Activity/窗口类名，忽略 Toast/Dialog/RecyclerView 噪声
            if (cls.contains(".") && !cls.startsWith("android.widget.") && !cls.startsWith("android.view.")) {
                lastClass = cls
            }
        }

        // 进入白名单 App 时自动读一次（默认关闭）：只认「切到前台」这一个事件，
        // 微信只认公众号文章窗口（绝不读聊天窗口）；同一台手机 60 秒内最多自动读一次。
        if (event.eventType != AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED) return
        if (!isWatch(pkg)) return
        if (pkg == WECHAT_PKG && !isWeChatArticleClass(lastClass)) return
        if (!com.jarvis.pocket.data.AutoRead.enabled(this)) return
        val now = System.currentTimeMillis()
        if (now - lastAutoAt < AUTO_GAP_MS) return
        lastAutoAt = now
        com.jarvis.pocket.util.AppExecutors.net.execute {
            try {
                Thread.sleep(1200) // 给页面一点渲染时间
                if (lastPkg == WECHAT_PKG && !isWeChatSafeToRead()) return@execute
                val text = readNow()
                val app = nameOf(pkg)
                if (text.length < 80) {
                    Logx.i("自动读：$app 字数太少(${text.length})，跳过")
                    return@execute
                }
                Logx.i("自动读：$app 字数=${text.length}")
                val res = com.jarvis.pocket.skill.Engine.analyze(
                    this, app, "", "", text, "读屏"
                )
                com.jarvis.pocket.pet.PetService.sayResult(this, res, text.length)
                com.jarvis.pocket.util.Notify.showResult(this, res, app)
            } catch (e: Exception) {
                Logx.e("自动读失败：${e.message}")
            }
        }
    }

    override fun onInterrupt() {}

    override fun onUnbind(intent: Intent?): Boolean {
        self = null
        Logx.i("读屏服务已断开")
        return super.onUnbind(intent)
    }

    override fun onDestroy() {
        self = null
        super.onDestroy()
    }

    /** 节点所属包名；取不到就当「不在白名单」，宁可不读 */
    private fun pkgOf(node: AccessibilityNodeInfo): String {
        return try {
            node.packageName?.toString().orEmpty()
        } catch (_: Exception) {
            ""
        }
    }

    /** 把当前所有应用窗口里的文字按出现顺序拼起来（去重、去空白） */
    private fun readScreen(): String {
        val seen = LinkedHashSet<String>()
        val budget = 4000

        try {
            val list = windows
            if (list != null && list.isNotEmpty()) {
                val apps = list.filter {
                    it.type == AccessibilityWindowInfo.TYPE_APPLICATION
                }.sortedByDescending { it.layer }
                for (w in apps) {
                    val root = try {
                        w.root
                    } catch (e: Exception) {
                        null
                    } ?: continue
                    // 只读白名单 App 自己的窗口：系统 UI、文件选择器、桌面、别的 App 一律跳过
                    if (!isWatch(pkgOf(root))) continue
                    walk(root, seen, budget)
                }
            }
        } catch (e: Exception) {
            Logx.e("遍历窗口失败：${e.message}")
        }

        if (seen.isEmpty()) {
            val root = rootInActiveWindow
            if (root != null && isWatch(pkgOf(root))) walk(root, seen, budget)
        }

        val text = seen.joinToString("\n").trim()
        Logx.i("读屏：pkg=$lastPkg 字数=${text.length}")
        return text.take(12000)
    }

    private fun walk(node: AccessibilityNodeInfo?, out: MutableSet<String>, budget: Int) {
        if (node == null) return
        var count = 0
        val stack = ArrayDeque<AccessibilityNodeInfo>()
        stack.addLast(node)
        while (stack.isNotEmpty() && count < budget) {
            val n = stack.removeLast()
            count++
            val t = n.text?.toString()?.trim().orEmpty()
            val skip = sensitiveNode(n)
            if (!skip && t.length >= 2 && !t.startsWith("http") && !sensitiveText(t)) out.add(t)
            val d = n.contentDescription?.toString()?.trim().orEmpty()
            if (!skip && d.length >= 4 && d != t && !sensitiveText(d)) out.add(d)
            for (i in 0 until n.childCount) {
                val c = try {
                    n.getChild(i)
                } catch (e: Exception) {
                    null
                }
                // 用 addFirst + removeLast 组合，弹栈顺序才和「屏幕上从上到下」一致
                if (c != null) stack.addFirst(c)
            }
        }
    }

    // ---------- 读屏脱敏：密码框、验证码、卡号、手机号、身份证不进正文 ----------

    private fun sensitiveNode(n: AccessibilityNodeInfo): Boolean {
        return try {
            if (n.isPassword) return true
            val cls = n.className?.toString().orEmpty()
            if (cls.contains("EditText") || cls.contains("AutoCompleteTextView")) return true
            val id = n.viewIdResourceName.orEmpty()
            if (PrivacyRules.isSensitiveViewId(id)) return true
            false
        } catch (_: Exception) {
            false
        }
    }

    private fun sensitiveText(t: String): Boolean = PrivacyRules.isSensitiveText(t)

    /** 检查微信窗口是否带有明显聊天/支付特征，命中一律不读。 */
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
                val c = try { n.getChild(i) } catch (_: Exception) { null }
                if (c != null) stack.addFirst(c)
            }
        }
        return false
    }

    /** 检查微信窗口里是否包含 WebView / XWeb 网页渲染节点（公众号文章特征）。 */
    private fun hasWebViewNode(root: AccessibilityNodeInfo): Boolean {
        var count = 0
        val stack = ArrayDeque<AccessibilityNodeInfo>()
        stack.addLast(root)
        while (stack.isNotEmpty() && count < 400) {
            val n = stack.removeLast()
            count++
            val cls = n.className?.toString().orEmpty()
            if (cls.contains("WebView", ignoreCase = true) ||
                cls.contains("XWeb", ignoreCase = true) ||
                cls.contains("XWalk", ignoreCase = true)
            ) {
                return true
            }
            for (i in 0 until n.childCount) {
                val c = try { n.getChild(i) } catch (_: Exception) { null }
                if (c != null) stack.addFirst(c)
            }
        }
        return false
    }
}
