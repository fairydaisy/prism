package com.jarvis.pocket.v2.capture

import android.animation.ValueAnimator
import android.annotation.SuppressLint
import android.app.Service
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.PixelFormat
import android.graphics.RectF
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.os.Build
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.provider.Settings
import android.text.TextUtils
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.WindowManager
import android.view.animation.LinearInterpolator
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast
import com.jarvis.pocket.v2.data.PipelineHost
import com.jarvis.pocket.v2.data.SettingsStore
import com.jarvis.pocket.v2.domain.model.AnalyzeResult
import com.jarvis.pocket.v2.domain.model.OrbAppearance
import com.jarvis.pocket.v2.domain.model.ReadWhitelistDefaults
import com.jarvis.pocket.v2.domain.scoring.TierTone
import com.jarvis.pocket.v2.ui.MainActivity
import com.jarvis.pocket.v2.ui.share.ClipActivity
import com.jarvis.pocket.v2.util.Logx
import com.jarvis.pocket.v2.util.MediaFiles
import com.jarvis.pocket.v2.util.Notifier
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicBoolean
import kotlin.math.abs

/**
 * V2 悬浮触发服务：
 * - 默认为现代极简半透明悬浮球（48dp，带旋转进度环、简洁状态胶囊、无 Emoji 菜单）；
 * - 可在设置切换为「大肥鱼皮肤」（保留老版像素 Q 萌形象）；
 * - 严格不静默回退剪贴板：读屏未开启或不在受支持页面时给出明确提示，剪贴板仅由长按菜单主动触发。
 */
class FloatingOrbService : Service() {

    companion object {
        @Volatile
        var instance: FloatingOrbService? = null
            private set

        private val worker = Executors.newSingleThreadExecutor { r ->
            Thread(r, "jarvis-v2-orb").apply { isDaemon = true }
        }

        fun canOverlay(ctx: Context): Boolean =
            Build.VERSION.SDK_INT < 23 || Settings.canDrawOverlays(ctx)

        fun showToastOrBubble(ctx: Context, text: String, itemId: Long = -1L) {
            val s = instance
            if (s != null) {
                s.handler.post { s.showBubble(text, itemId) }
            } else {
                Handler(Looper.getMainLooper()).post {
                    Toast.makeText(ctx.applicationContext, text, Toast.LENGTH_LONG).show()
                }
            }
        }

        fun notifyResult(ctx: Context, res: AnalyzeResult) {
            val prefix = if (res.total >= 0) "${res.total} · ${res.grade}\n" else ""
            val line = res.oneLine.ifBlank { "分析完成" }
            showToastOrBubble(ctx, prefix + line, res.itemId)
            val s = instance ?: return
            s.handler.post { s.flashResultTone(res.tierTone, res.isLocalFallback) }
        }

        fun refreshStyleIfRunning(ctx: Context) {
            val s = instance ?: return
            s.handler.post { s.applyAppearance(SettingsStore.orbAppearance(ctx)) }
        }
    }

    private lateinit var wm: WindowManager
    private var root: LinearLayout? = null
    private var orbFrame: FrameLayout? = null
    private var orbRing: OrbProgressRing? = null
    private var orbCore: HollowOrbView? = null
    private var fishImg: ImageView? = null
    private var bubble: TextView? = null
    private var menuBox: LinearLayout? = null
    private var statusPill: TextView? = null
    private var params: WindowManager.LayoutParams? = null
    private val handler = Handler(Looper.getMainLooper())
    private val fishBitmaps = HashMap<String, Bitmap?>()

    private var userX = 0
    private var userY = 0
    private var bubbleItemId = -1L

    @Volatile
    private var busy = false

    @Volatile
    private var bursting = false
    private val stopBurst = AtomicBoolean(false)

    private val hideBubble = Runnable {
        bubble?.animate()?.alpha(0f)?.setDuration(160)?.withEndAction {
            bubble?.visibility = View.GONE
            bubble?.alpha = 1f
            bubbleItemId = -1L
            applyPosition()
        }?.start()
    }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        instance = this
        wm = getSystemService(Context.WINDOW_SERVICE) as WindowManager
        if (canOverlay(this)) buildOverlay()
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        SettingsStore.setOrbDismissed(this, false)
        if (root == null && canOverlay(this)) buildOverlay()
        applyAppearance(SettingsStore.orbAppearance(this))
        return START_STICKY
    }

    override fun onDestroy() {
        instance = null
        handler.removeCallbacksAndMessages(null)
        root?.let { runCatching { wm.removeView(it) } }
        root = null
        fishBitmaps.clear()
        super.onDestroy()
    }

    @SuppressLint("ClickableViewAccessibility")
    private fun buildOverlay() {
        val dm = resources.displayMetrics
        val container = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER_HORIZONTAL
        }

        val tv = TextView(this).apply {
            background = pillDrawable(Color.parseColor("#EE161B24"), Color.parseColor("#33FFFFFF"), dp(14))
            setPadding(dp(12), dp(8), dp(12), dp(8))
            setTextColor(Color.WHITE)
            textSize = 12f
            maxWidth = dp(220)
            maxLines = 3
            ellipsize = TextUtils.TruncateAt.END
            visibility = View.GONE
            elevation = dp(6).toFloat()
            setOnClickListener {
                handler.removeCallbacks(hideBubble)
                val targetId = bubbleItemId
                visibility = View.GONE
                bubbleItemId = -1L
                applyPosition()
                openMain(targetId)
            }
        }
        container.addView(tv, wrapLp(bottom = dp(6)))

        val menu = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            background = pillDrawable(Color.parseColor("#F2161B24"), Color.parseColor("#2EFFFFFF"), dp(14))
            setPadding(dp(6), dp(4), dp(6), dp(4))
            elevation = dp(8).toFloat()
            visibility = View.GONE
        }
        menu.addView(menuBtn("读取剪贴板") { hideMenu(); launchClipActivity() })
        menu.addView(menuBtn("打开收件箱") { hideMenu(); openMain(-1L) })
        menu.addView(menuBtn("隐藏悬浮球") { hideMenu(); dismissOrb() })
        container.addView(menu, wrapLp(bottom = dp(6)))

        val frame = FrameLayout(this).apply {
            layoutParams = LinearLayout.LayoutParams(dp(56), dp(56))
        }
        val ringView = OrbProgressRing(this).apply { visibility = View.GONE }
        val core = HollowOrbView(this)
        val fish = ImageView(this).apply {
            setImageBitmap(loadAsset("pet/base.png"))
            visibility = View.GONE
        }
        frame.addView(core, FrameLayout.LayoutParams(dp(46), dp(46), Gravity.CENTER))
        frame.addView(fish, FrameLayout.LayoutParams(dp(56), dp(56), Gravity.CENTER))
        frame.addView(ringView, FrameLayout.LayoutParams(dp(56), dp(56), Gravity.CENTER))
        container.addView(frame)

        val sp = TextView(this).apply {
            background = pillDrawable(Color.parseColor("#DE161B24"), Color.parseColor("#26FFFFFF"), dp(10))
            setPadding(dp(8), dp(2), dp(8), dp(2))
            setTextColor(Color.parseColor("#CBD5E1"))
            textSize = 10f
            visibility = View.GONE
        }
        container.addView(sp, wrapLp(top = dp(4)))

        @Suppress("DEPRECATION")
        val overlayType = if (Build.VERSION.SDK_INT >= 26) WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY
        else WindowManager.LayoutParams.TYPE_PHONE
        val lp = WindowManager.LayoutParams(
            WindowManager.LayoutParams.WRAP_CONTENT,
            WindowManager.LayoutParams.WRAP_CONTENT,
            overlayType,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS,
            PixelFormat.TRANSLUCENT
        ).apply {
            gravity = Gravity.TOP or Gravity.START
            userX = dm.widthPixels - dp(72)
            userY = dm.heightPixels / 2
            x = userX
            y = userY
        }

        val slop = dp(6)
        var startX = 0f
        var startY = 0f
        var origX = 0
        var origY = 0
        var dragging = false
        var longPressed = false
        var lastTapAt = 0L
        val longPressTask = Runnable {
            if (!dragging) {
                longPressed = true
                toggleMenu()
            }
        }
        val singleTapTask = Runnable {
            onSingleTap()
        }

        frame.setOnTouchListener { _, ev ->
            when (ev.actionMasked) {
                MotionEvent.ACTION_DOWN -> {
                    startX = ev.rawX
                    startY = ev.rawY
                    origX = userX
                    origY = userY
                    dragging = false
                    longPressed = false
                    frame.animate().scaleX(0.92f).scaleY(0.92f).setDuration(70).start()
                    handler.postDelayed(longPressTask, 450)
                    true
                }
                MotionEvent.ACTION_MOVE -> {
                    val dx = (ev.rawX - startX).toInt()
                    val dy = (ev.rawY - startY).toInt()
                    if (!dragging && (abs(dx) > slop || abs(dy) > slop)) {
                        dragging = true
                        handler.removeCallbacks(longPressTask)
                        handler.removeCallbacks(singleTapTask)
                        hideMenu()
                    }
                    if (dragging) {
                        userX = origX + dx
                        userY = origY + dy
                        applyPosition()
                    }
                    true
                }
                MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                    handler.removeCallbacks(longPressTask)
                    frame.animate().scaleX(1f).scaleY(1f).setDuration(110).start()
                    if (!dragging && !longPressed && ev.actionMasked == MotionEvent.ACTION_UP) {
                        val now = System.currentTimeMillis()
                        if (now - lastTapAt < 260) {
                            handler.removeCallbacks(singleTapTask)
                            lastTapAt = 0L
                            openMain(-1L)
                        } else {
                            lastTapAt = now
                            handler.postDelayed(singleTapTask, 260)
                        }
                    }
                    true
                }
                else -> false
            }
        }

        root = container
        orbFrame = frame
        orbRing = ringView
        orbCore = core
        fishImg = fish
        bubble = tv
        menuBox = menu
        statusPill = sp
        params = lp
        runCatching { wm.addView(container, lp) }.onFailure { root = null }
        applyAppearance(SettingsStore.orbAppearance(this))
    }

    private fun applyAppearance(style: OrbAppearance) {
        val isFish = style == OrbAppearance.FISH_MASCOT
        orbCore?.visibility = if (isFish) View.GONE else View.VISIBLE
        fishImg?.visibility = if (isFish) View.VISIBLE else View.GONE
        orbFrame?.layoutParams = LinearLayout.LayoutParams(dp(if (isFish) 68 else 56), dp(if (isFish) 68 else 56))
        orbRing?.layoutParams = FrameLayout.LayoutParams(dp(if (isFish) 68 else 56), dp(if (isFish) 68 else 56), Gravity.CENTER)
        applyPosition()
    }

    private fun onSingleTap() {
        if (menuBox?.visibility == View.VISIBLE) {
            hideMenu()
            return
        }
        if (busy) {
            if (bursting) {
                stopBurst.set(true)
                setStatus("整理中…")
            }
            return
        }
        if (!ReadAccessibilityService.alive) {
            showBubble("未开启读屏服务：长按可「读取剪贴板」，或前往设置开启", -1L)
            return
        }
        val pkg = ReadAccessibilityService.lastPkg
        if (!ReadAccessibilityService.isWatch(pkg) || pkg == packageName) {
            showBubble("当前页不在读屏支持列表，长按可「读取剪贴板」", -1L)
            return
        }
        if (pkg == "com.tencent.mm" && !ReadAccessibilityService.isWeChatSafeToRead()) {
            showBubble("隐私保护：不读取微信聊天窗口，长按可「读取剪贴板」", -1L)
            return
        }
        if (ReadWhitelistDefaults.isEcommerceApp(pkg) && !ReadAccessibilityService.isEcommerceSafeToRead()) {
            showBubble("隐私保护：不读取订单、地址与支付页面", -1L)
            return
        }

        val app = ReadAccessibilityService.nameOf(pkg)
        busy = true
        bursting = true
        stopBurst.set(false)
        setBusyRing(true)
        setStatus("读屏中…")
        worker.execute {
            val captured = runCatching {
                ReadAccessibilityService.captureCurrentPage(
                    onProgress = { step, total ->
                        val label = when {
                            pkg == "com.xingin.xhs" -> "巡航 $step/$total · 点按停止"
                            pkg == "com.zhihu.android" -> "读全文 $step/$total · 点按停止"
                            ReadWhitelistDefaults.isBrowserApp(pkg) -> "读全文 $step/$total · 点按停止"
                            ReadWhitelistDefaults.isEcommerceApp(pkg) -> "读商品 $step/$total · 点按停止"
                            else -> "连拍 $step/$total · 点按结束"
                        }
                        handler.post { setStatus(label) }
                    },
                    stopBurst = stopBurst,
                    allowAutoScroll = true
                )
            }.getOrDefault(ReadAccessibilityService.CapturedPage("", "", emptyList()))
            bursting = false
            if (captured.text.length < 35 && captured.shots.isEmpty()) {
                MediaFiles.deletePaths(this, captured.shots)
                handler.post {
                    busy = false
                    setBusyRing(false)
                    setStatus(null)
                    showBubble("未能读取到有效正文，建议使用系统分享或截图", -1L)
                }
                return@execute
            }
            handler.post { setStatus("分析中…") }
            val res = runCatching {
                PipelineHost.analyze(
                    this, app, captured.title, "", captured.text, "a11y",
                    mediaPaths = captured.shots, preferVision = captured.shots.isNotEmpty()
                )
            }.getOrNull()
            if (res == null || res.reusedFromDedupe) {
                MediaFiles.deletePaths(this, captured.shots)
            }
            handler.post {
                busy = false
                setBusyRing(false)
                setStatus(null)
                if (res != null) {
                    notifyResult(this, res)
                    Notifier.showResult(this, res, app)
                } else {
                    showBubble("分析请求失败，请检查模型配置", -1L)
                }
            }
        }
    }

    private fun flashResultTone(tone: TierTone, localFallback: Boolean) {
        if (localFallback) return
        val accent = when (tone) {
            TierTone.EXCELLENT -> Color.parseColor("#22C55E")
            TierTone.GOOD -> Color.parseColor("#60A5FA")
            TierTone.NEUTRAL -> Color.parseColor("#4F5BD5")
            TierTone.LOW -> Color.parseColor("#F87171")
        }
        orbCore?.setRingColor(accent)
        handler.postDelayed({
            orbCore?.setRingColor(Color.parseColor("#FF4F5BD5"))
        }, 3500)
    }

    private fun launchClipActivity() {
        runCatching {
            startActivity(
                Intent(this, ClipActivity::class.java).addFlags(
                    Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_NO_ANIMATION
                )
            )
        }
    }

    private fun openMain(itemId: Long) {
        val i = Intent(this, MainActivity::class.java).apply {
            if (itemId > 0) putExtra(Notifier.EXTRA_ITEM_ID, itemId)
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP)
        }
        runCatching { startActivity(i) }
    }

    private fun dismissOrb() {
        SettingsStore.setOrbDismissed(this, true)
        stopSelf()
    }

    private fun setBusyRing(on: Boolean) {
        orbRing?.visibility = if (on) View.VISIBLE else View.GONE
        if (on) orbRing?.startSpin() else orbRing?.stopSpin()
    }

    private fun setStatus(text: String?) {
        val sp = statusPill ?: return
        if (text.isNullOrBlank()) sp.visibility = View.GONE else {
            sp.text = text
            sp.visibility = View.VISIBLE
        }
        handler.post { applyPosition() }
    }

    private fun showBubble(text: String, itemId: Long) {
        val tv = bubble ?: return
        if (text.isBlank()) return
        hideMenu()
        handler.removeCallbacks(hideBubble)
        bubbleItemId = itemId
        tv.text = text.trim()
        tv.alpha = 0f
        tv.visibility = View.VISIBLE
        handler.post {
            applyPosition()
            tv.animate().alpha(1f).setDuration(150).start()
        }
        handler.postDelayed(hideBubble, 5500)
    }

    private fun toggleMenu() {
        val m = menuBox ?: return
        if (m.visibility == View.VISIBLE) hideMenu() else {
            handler.removeCallbacks(hideBubble)
            bubble?.visibility = View.GONE
            m.visibility = View.VISIBLE
            handler.post { applyPosition() }
        }
    }

    private fun hideMenu() {
        val m = menuBox ?: return
        if (m.visibility != View.GONE) {
            m.visibility = View.GONE
            handler.post { applyPosition() }
        }
    }

    private fun applyPosition() {
        val c = root ?: return
        val lp = params ?: return
        val sw = resources.displayMetrics.widthPixels
        val sh = resources.displayMetrics.heightPixels
        runCatching {
            c.measure(
                View.MeasureSpec.makeMeasureSpec(sw, View.MeasureSpec.AT_MOST),
                View.MeasureSpec.makeMeasureSpec(sh, View.MeasureSpec.AT_MOST)
            )
        }
        val w = c.measuredWidth.coerceAtLeast(1)
        val h = c.measuredHeight.coerceAtLeast(1)
        lp.x = userX.coerceIn(0, (sw - w).coerceAtLeast(0))
        lp.y = userY.coerceIn(0, (sh - h).coerceAtLeast(0))
        runCatching { wm.updateViewLayout(c, lp) }
    }

    private fun loadAsset(path: String): Bitmap? {
        if (fishBitmaps.containsKey(path)) return fishBitmaps[path]
        val bmp = runCatching { assets.open(path).use { BitmapFactory.decodeStream(it) } }.getOrNull()
        fishBitmaps[path] = bmp
        return bmp
    }

    private fun pillDrawable(fill: Int, stroke: Int, radius: Int): GradientDrawable =
        GradientDrawable().apply {
            shape = GradientDrawable.RECTANGLE
            cornerRadius = radius.toFloat()
            setColor(fill)
            setStroke(dp(1), stroke)
        }

    private fun orbDrawable(fill: Int, stroke: Int): GradientDrawable =
        GradientDrawable().apply {
            shape = GradientDrawable.OVAL
            setColor(fill)
            setStroke(dp(2), stroke)
        }

    private fun menuBtn(label: String, onClick: () -> Unit): TextView = TextView(this).apply {
        text = label
        textSize = 12f
        typeface = Typeface.DEFAULT_BOLD
        setTextColor(Color.WHITE)
        setPadding(dp(12), dp(8), dp(12), dp(8))
        setOnClickListener { onClick() }
    }

    private fun wrapLp(top: Int = 0, bottom: Int = 0) = LinearLayout.LayoutParams(
        LinearLayout.LayoutParams.WRAP_CONTENT,
        LinearLayout.LayoutParams.WRAP_CONTENT
    ).also { it.topMargin = top; it.bottomMargin = bottom }

    private fun dp(v: Int): Int = (v * resources.displayMetrics.density).toInt()
}

class HollowOrbView(ctx: Context) : View(ctx) {
    private val density = ctx.resources.displayMetrics.density
    private val fillPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.FILL
        color = Color.parseColor("#124F5BD5")
    }
    private val outerShadowPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = 1.2f * density
        color = Color.parseColor("#40000000")
    }
    private val outerWhitePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = 1.0f * density
        color = Color.parseColor("#CCFFFFFF")
    }
    private val mainRingPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = 3.4f * density
        color = Color.parseColor("#FF4F5BD5")
    }
    private val innerWhitePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = 1.0f * density
        color = Color.parseColor("#D9FFFFFF")
    }

    fun setRingColor(color: Int) {
        mainRingPaint.color = color
        invalidate()
    }

    override fun onDraw(canvas: Canvas) {
        val cx = width / 2f
        val cy = height / 2f
        val maxR = minOf(cx, cy) - density * 1.2f
        if (maxR <= 0f) return
        val mainR = maxR - 2.6f * density
        // 中心近乎全透明，仅保留极淡玻璃微染，透过圆心可清晰阅读文字
        canvas.drawCircle(cx, cy, mainR - 1.7f * density, fillPaint)
        // 外圈微影 + 亮白细边，确保在白底/暗底/花图上都有清晰边界
        canvas.drawCircle(cx, cy, maxR, outerShadowPaint)
        canvas.drawCircle(cx, cy, maxR - 0.9f * density, outerWhitePaint)
        // 鲜明蓝紫主环（可随评分结果切绿/蓝/红反馈色）
        canvas.drawCircle(cx, cy, mainR, mainRingPaint)
        // 内圈高光细边
        canvas.drawCircle(cx, cy, mainR - 2.0f * density, innerWhitePaint)
    }
}

class OrbProgressRing(ctx: Context) : View(ctx) {
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeCap = Paint.Cap.ROUND
        color = Color.parseColor("#FF4F5BD5")
    }
    private val rect = RectF()
    private var angle = 0f
    private val anim = ValueAnimator.ofFloat(0f, 360f).apply {
        duration = 1100
        repeatCount = ValueAnimator.INFINITE
        interpolator = LinearInterpolator()
        addUpdateListener {
            angle = it.animatedValue as Float
            invalidate()
        }
    }

    fun startSpin() {
        if (!anim.isRunning) anim.start()
    }

    fun stopSpin() {
        anim.cancel()
    }

    override fun onDetachedFromWindow() {
        anim.cancel()
        super.onDetachedFromWindow()
    }

    override fun onDraw(canvas: Canvas) {
        val stroke = resources.displayMetrics.density * 2.8f
        paint.strokeWidth = stroke
        val pad = stroke / 2f + resources.displayMetrics.density
        rect.set(pad, pad, width - pad, height - pad)
        canvas.drawArc(rect, angle - 90f, 110f, false, paint)
    }
}
