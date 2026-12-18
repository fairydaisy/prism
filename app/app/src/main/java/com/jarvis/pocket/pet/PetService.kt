package com.jarvis.pocket.pet

import android.app.Service
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.PixelFormat
import android.os.Build
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.provider.Settings
import android.text.TextUtils
import android.view.Gravity
import android.view.View
import android.view.WindowManager
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast
import com.jarvis.pocket.R
import com.jarvis.pocket.capture.ReadService
import com.jarvis.pocket.skill.Engine
import com.jarvis.pocket.skill.Result
import com.jarvis.pocket.ui.CardActivity
import com.jarvis.pocket.ui.ClipActivity
import com.jarvis.pocket.ui.MainActivity
import com.jarvis.pocket.util.AppExecutors
import com.jarvis.pocket.util.Logx
import com.jarvis.pocket.util.Notify
import java.util.concurrent.atomic.AtomicBoolean

/**
 * 悬浮桌宠服务：管理悬浮窗生命周期、表情状态机、快捷菜单与读屏/剪贴板调度。
 * 手势消歧由 [PetGestures] 处理，进度圆环由 [PetSpinRing] 绘制。
 */
class PetService : Service() {

    companion object {
        private const val PREF_NAME = "jarvis"
        private const val KEY_DISMISSED = "pet_dismissed"

        @Volatile
        var instance: PetService? = null
            private set

        fun canOverlay(ctx: Context): Boolean =
            Build.VERSION.SDK_INT < 23 || Settings.canDrawOverlays(ctx)

        /** 用户是否主动收起（睡觉/关闭）了桌宠；为 true 时回到主界面不再强行复活。 */
        fun isDismissed(ctx: Context): Boolean =
            ctx.getSharedPreferences(PREF_NAME, Context.MODE_PRIVATE).getBoolean(KEY_DISMISSED, false)

        fun setDismissed(ctx: Context, dismissed: Boolean) {
            ctx.getSharedPreferences(PREF_NAME, Context.MODE_PRIVATE)
                .edit().putBoolean(KEY_DISMISSED, dismissed).apply()
        }

        /** 桌宠说一句话（带表情 + 可点击胶囊气泡）；没起来就退化成 Toast。 */
        fun say(ctx: Context, text: String, meme: String = Mood.NORMAL, itemId: Long = -1L) {
            val s = instance
            if (s != null) {
                s.handler.post { s.react(text, meme, itemId) }
                return
            }
            AppExecutors.onMain {
                Toast.makeText(ctx.applicationContext, text, Toast.LENGTH_LONG).show()
            }
        }

        /** 格式化分析结果并展示悬浮小胶囊（分数 + 等级 + 一句话），点胶囊直达卡片页。 */
        fun sayResult(ctx: Context, res: Result, chars: Int) {
            val line = res.oneLine.ifBlank { "看完了" }
            val msg = if (res.total >= 0) "${res.total}分 · ${res.grade}\n$line" else line
            say(ctx, msg, Mood.pick(res, chars), res.itemId)
        }
    }

    private lateinit var wm: WindowManager
    private var root: LinearLayout? = null
    private var bubble: TextView? = null
    private var menuBox: LinearLayout? = null
    private var statusPill: TextView? = null
    private var img: ImageView? = null
    private var params: WindowManager.LayoutParams? = null
    private var gestures: PetGestures? = null
    private val handler = Handler(Looper.getMainLooper())
    private val bitmaps = HashMap<String, Bitmap?>()

    private var userX = 0
    private var userY = 0
    private var bubbleItemId = -1L
    private var faceToken = 0

    @Volatile
    private var busy = false

    @Volatile
    private var bursting = false
    private val stopBurstFlag = AtomicBoolean(false)

    private var ring: PetSpinRing? = null

    private val hideBubble = Runnable {
        bubble?.animate()?.alpha(0f)?.setDuration(180)?.withEndAction {
            bubble?.visibility = View.GONE
            bubble?.alpha = 1f
            bubbleItemId = -1L
            if (!busy) resetFace()
            handler.post { applyPosition() }
        }?.start()
    }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        instance = this
        wm = getSystemService(Context.WINDOW_SERVICE) as WindowManager
        if (canOverlay(this)) addView()
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        setDismissed(this, false)
        if (root == null && canOverlay(this)) addView()
        return START_STICKY
    }

    private fun onTap() {
        if (menuBox?.visibility == View.VISIBLE) {
            hideMenu()
            return
        }
        if (busy) {
            if (bursting) {
                stopBurstFlag.set(true)
                setStatus("提前结束，分析中…")
                bounce()
                Logx.i("用户单击提前结束连拍")
            } else {
                Logx.i("还在嚼上一条，忽略这次点击")
                shake()
            }
            return
        }
        val pkg = ReadService.lastPkg
        val alive = ReadService.alive
        val watch = ReadService.isWatch(pkg)
        Logx.i("桌宠单击：pkg=$pkg cls=${ReadService.lastClass} alive=$alive watch=$watch")

        if (!alive) {
            openClip("no_a11y")
            return
        }
        if (pkg == ReadService.WECHAT_PKG && !ReadService.isWeChatSafeToRead()) {
            openClip("wechat_chat")
            return
        }
        if (pkg.isBlank() || pkg == packageName || !watch) {
            openClip("non_watch")
            return
        }

        val app = ReadService.nameOf(pkg)
        busy = true
        bursting = true
        stopBurstFlag.set(false)
        hideMenu()
        setMood(Mood.WORKING, 0)
        setStatus("读屏中…")
        AppExecutors.net.execute {
            val text = try {
                ReadService.readNow(
                    onProgress = { step, total -> handler.post { setStatus("连拍 $step/$total · 点我结束") } },
                    stopBurst = stopBurstFlag
                )
            } catch (e: Exception) {
                Logx.e("读页异常：${e.message}")
                ""
            }
            bursting = false
            if (text.length < 40) {
                handler.post {
                    busy = false
                    setStatus(null)
                    toast("这页没读到字，试试截图喂我或复制后长按读剪贴板")
                    setMood(Mood.MEH, 2500)
                }
                return@execute
            }
            handler.post { setStatus("分析中（${text.length}字）…") }
            val res = try {
                Engine.analyze(this, app, "", "", text, "读屏")
            } catch (e: Exception) {
                Logx.e("读屏分析异常：${e.message}")
                null
            }
            handler.post {
                busy = false
                setStatus(null)
                if (res != null && res.error.isNullOrBlank()) {
                    val line = res.oneLine.ifBlank { "看完了" }
                    val msg = if (res.total >= 0) "${res.total}分 · ${res.grade}\n$line" else line
                    react(msg, Mood.pick(res, text.length), res.itemId)
                    Notify.showResult(this, res, app)
                } else {
                    setMood(Mood.FAIL, 3000)
                    if (res != null && !res.error.isNullOrBlank()) {
                        showBubble(Engine.humanError(res.error, true), res.itemId)
                    } else {
                        toast("这次没嚼动，稍后再试")
                    }
                }
            }
        }
    }

    private fun toast(msg: String) {
        handler.post {
            try {
                Toast.makeText(applicationContext, msg, Toast.LENGTH_SHORT).show()
            } catch (e: Exception) {
                Logx.e("Toast 失败：${e.message}")
            }
        }
    }

    private fun openClip(reason: String = "manual") {
        val i = Intent(this, ClipActivity::class.java).apply {
            putExtra("reason", reason)
            addFlags(
                Intent.FLAG_ACTIVITY_NEW_TASK or
                    Intent.FLAG_ACTIVITY_SINGLE_TOP or
                    Intent.FLAG_ACTIVITY_NO_ANIMATION
            )
        }
        try {
            startActivity(i)
        } catch (e: Exception) {
            Logx.e("起 ClipActivity 被拦：${e.message}")
            toast("从剪贴板读不了，帮我打开「喂一条」")
            openApp()
        }
    }

    override fun onTaskRemoved(rootIntent: Intent?) {
        if (!isDismissed(this)) {
            try {
                applicationContext.startService(Intent(applicationContext, PetService::class.java))
            } catch (_: Exception) {
            }
        }
        super.onTaskRemoved(rootIntent)
    }

    override fun onDestroy() {
        instance = null
        gestures?.cancelAll()
        handler.removeCallbacksAndMessages(null)
        root?.let { v ->
            try { wm.removeView(v) } catch (_: Exception) {}
        }
        root = null
        bitmaps.clear()
        super.onDestroy()
    }

    private fun dp(v: Int): Int = (v * resources.displayMetrics.density).toInt()

    private fun applyPosition() {
        val c = root ?: return
        val lp = params ?: return
        val sw = resources.displayMetrics.widthPixels
        val sh = resources.displayMetrics.heightPixels
        try {
            c.measure(
                View.MeasureSpec.makeMeasureSpec(sw, View.MeasureSpec.AT_MOST),
                View.MeasureSpec.makeMeasureSpec(sh, View.MeasureSpec.AT_MOST)
            )
        } catch (_: Exception) {
        }
        val w = c.measuredWidth.coerceAtLeast(1)
        val h = c.measuredHeight.coerceAtLeast(1)
        lp.x = userX.coerceIn(0, (sw - w).coerceAtLeast(0))
        lp.y = userY.coerceIn(0, (sh - h).coerceAtLeast(0))
        try { wm.updateViewLayout(c, lp) } catch (_: Exception) {}
    }

    private fun addView() {
        val density = resources.displayMetrics
        val container = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER_HORIZONTAL
        }

        val tv = TextView(this).apply {
            background = resources.getDrawable(R.drawable.bg_bubble, null)
            setPadding(dp(12), dp(8), dp(12), dp(8))
            setTextColor(resources.getColor(R.color.ink, null))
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
                if (targetId > 0) openCard(targetId) else openApp()
            }
        }
        container.addView(tv, wrapParams(bottom = dp(4)))

        val menu = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            background = resources.getDrawable(R.drawable.bg_bubble, null)
            setPadding(dp(6), dp(4), dp(6), dp(4))
            elevation = dp(8).toFloat()
            visibility = View.GONE
        }
        menu.addView(menuItem("📋 读剪贴板") { hideMenu(); openClip("menu") })
        menu.addView(menuItem("🏠 打开大肥鱼") { hideMenu(); openApp() })
        menu.addView(menuItem("💤 先睡一会儿") { hideMenu(); sleepNow() })
        container.addView(menu, wrapParams(bottom = dp(4)))

        val iv = ImageView(this).apply {
            layoutParams = LinearLayout.LayoutParams(dp(74), dp(74))
            setBackgroundColor(android.graphics.Color.TRANSPARENT)
            setImageBitmap(load("pet/base.png") ?: load("pet/memes/" + Mood.NORMAL))
        }
        container.addView(iv)

        val r = PetSpinRing(this).apply { visibility = View.GONE }
        ring = r
        container.addView(r, LinearLayout.LayoutParams(dp(22), dp(22)).also { it.topMargin = dp(2) })

        val sp = TextView(this).apply {
            background = resources.getDrawable(R.drawable.bg_bubble, null)
            setPadding(dp(8), dp(3), dp(8), dp(3))
            setTextColor(resources.getColor(R.color.accent, null))
            textSize = 10f
            elevation = dp(4).toFloat()
            visibility = View.GONE
        }
        statusPill = sp
        container.addView(sp, wrapParams(top = dp(2)))

        val lp = WindowManager.LayoutParams(
            WindowManager.LayoutParams.WRAP_CONTENT,
            WindowManager.LayoutParams.WRAP_CONTENT,
            if (Build.VERSION.SDK_INT >= 26) WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY
            else WindowManager.LayoutParams.TYPE_PHONE,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS,
            PixelFormat.TRANSLUCENT
        ).apply {
            gravity = Gravity.TOP or Gravity.START
            userX = density.widthPixels - dp(100)
            userY = density.heightPixels / 2
            x = userX
            y = userY
        }

        val g = PetGestures(
            handler = handler,
            touchSlopPx = dp(6),
            currentPos = { userX to userY },
            onDrag = { x, y -> userX = x; userY = y; applyPosition() },
            onDragStart = { if (menuBox?.visibility == View.VISIBLE) hideMenu() },
            onPress = { down -> press(down) },
            onLongPress = { toggleMenu() },
            onSingleTap = { onTap() },
            onDoubleTap = { openApp() },
            isBusyOrMenu = { busy || menuBox?.visibility == View.VISIBLE }
        )
        gestures = g
        iv.setOnTouchListener(g)

        root = container
        params = lp
        img = iv
        bubble = tv
        menuBox = menu
        try { wm.addView(container, lp) } catch (_: Exception) { root = null }
        bob(iv)
    }

    private fun wrapParams(top: Int = 0, bottom: Int = 0) = LinearLayout.LayoutParams(
        LinearLayout.LayoutParams.WRAP_CONTENT,
        LinearLayout.LayoutParams.WRAP_CONTENT
    ).also { it.topMargin = top; it.bottomMargin = bottom }

    private fun menuItem(label: String, onClick: () -> Unit): TextView = TextView(this).apply {
        text = label
        textSize = 12f
        setTextColor(resources.getColor(R.color.ink, null))
        setPadding(dp(10), dp(7), dp(10), dp(7))
        setOnClickListener { onClick() }
    }

    private fun toggleMenu() {
        val m = menuBox ?: return
        if (m.visibility == View.VISIBLE) {
            hideMenu()
        } else {
            handler.removeCallbacks(hideBubble)
            bubble?.visibility = View.GONE
            m.visibility = View.VISIBLE
            bounce()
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

    private fun setStatus(text: String?) {
        val sp = statusPill ?: return
        if (text.isNullOrBlank()) sp.visibility = View.GONE
        else { sp.text = text; sp.visibility = View.VISIBLE }
        handler.post { applyPosition() }
    }

    private fun press(down: Boolean) {
        val v = img ?: return
        v.animate().cancel()
        v.animate().scaleX(if (down) 0.94f else 1f).scaleY(if (down) 0.94f else 1f)
            .setDuration(if (down) 70 else 120).start()
    }

    private fun shake() {
        val v = img ?: return
        v.animate().cancel()
        v.animate().translationX(-dp(4).toFloat()).setDuration(50)
            .withEndAction {
                v.animate().translationX(dp(4).toFloat()).setDuration(50)
                    .withEndAction { v.animate().translationX(0f).setDuration(60).start() }
                    .start()
            }.start()
    }

    private fun sleepNow() {
        gestures?.cancelAll()
        busy = false
        bursting = false
        setRing(false)
        setStatus(null)
        setDismissed(this, true)
        faceToken++
        setMeme(Mood.SLEEP)
        handler.postDelayed({
            root?.animate()?.alpha(0f)?.setDuration(260)?.withEndAction {
                try {
                    Toast.makeText(this, "我先睡一会儿，去「我的 → 桌宠」叫我", Toast.LENGTH_SHORT).show()
                } catch (_: Exception) {
                }
                handler.postDelayed({ stopSelf() }, 60)
            }?.start()
        }, 1200)
    }

    private fun resetFace() {
        setRing(false)
        val iv = img ?: return
        val b = load("pet/base.png") ?: load("pet/memes/" + Mood.NORMAL) ?: return
        iv.setImageBitmap(b)
    }

    private fun load(path: String): Bitmap? {
        if (bitmaps.containsKey(path)) return bitmaps[path]
        val b: Bitmap? = try {
            assets.open(path).use { BitmapFactory.decodeStream(it) }
        } catch (_: Exception) {
            null
        }
        bitmaps[path] = b
        return b
    }

    private fun setMeme(name: String) {
        val iv = img ?: return
        val b = load("pet/memes/" + name) ?: load("pet/base.png") ?: return
        iv.setImageBitmap(b)
    }

    private fun bob(v: View) {
        v.animate().translationY(-dp(6).toFloat()).setDuration(1400).setInterpolator(
            android.view.animation.Interpolator { t ->
                if (t < 0.5f) 4 * t * t * t else 1 - Math.pow(-2 * t + 2.0, 3.0).toFloat() / 2
            }
        ).withEndAction {
            v.animate().translationY(0f).setDuration(1400).withEndAction { bob(v) }.start()
        }.start()
    }

    fun react(text: String, meme: String, itemId: Long = -1L) {
        setMood(meme, 6000)
        showBubble(text, itemId)
    }

    private fun setMood(meme: String, holdMs: Long) {
        faceToken++
        val token = faceToken
        setMeme(meme)
        setRing(meme == Mood.WORKING)
        bounce()
        if (holdMs > 0) {
            handler.postDelayed({ if (token == faceToken && !busy) resetFace() }, holdMs)
        }
    }

    private fun bounce() {
        img?.apply {
            animate().cancel()
            translationY = 0f
            animate().scaleX(1.08f).scaleY(0.92f).setDuration(120).withEndAction {
                animate().scaleX(1f).scaleY(1f).setDuration(160).start()
            }.start()
        }
    }

    private fun setRing(on: Boolean) {
        val r = ring ?: return
        r.visibility = if (on) View.VISIBLE else View.GONE
        if (on) r.startSpin() else r.stopSpin()
    }

    fun showBubble(text: String, itemId: Long = -1L) {
        val tv = bubble ?: return
        val clean = text.trim()
        if (clean.isBlank()) return
        hideMenu()
        handler.removeCallbacks(hideBubble)
        bubbleItemId = itemId
        tv.text = clean
        tv.alpha = 0f
        tv.visibility = View.VISIBLE
        handler.post {
            applyPosition()
            tv.animate().alpha(1f).setDuration(160).start()
        }
        handler.postDelayed(hideBubble, 6000)
    }

    private fun openApp() {
        val i = Intent(this, MainActivity::class.java)
        i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP)
        try { startActivity(i) } catch (_: Exception) {}
    }

    private fun openCard(itemId: Long) {
        val i = Intent(this, CardActivity::class.java).apply {
            putExtra("itemId", itemId)
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP)
        }
        try { startActivity(i) } catch (_: Exception) { openApp() }
    }
}
