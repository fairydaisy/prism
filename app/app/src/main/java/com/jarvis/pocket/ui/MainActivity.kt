package com.jarvis.pocket.ui

import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.provider.Settings as AndroidSettings
import android.text.Editable
import android.text.TextWatcher
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.view.inputmethod.InputMethodManager
import android.widget.ArrayAdapter
import android.widget.Button
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.Spinner
import android.widget.TextView
import android.widget.Toast
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.app.AppCompatActivity
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import com.jarvis.pocket.R
import com.jarvis.pocket.capture.ReadService
import com.jarvis.pocket.data.AutoRead
import com.jarvis.pocket.data.Db
import com.jarvis.pocket.data.FeedRow
import com.jarvis.pocket.data.Settings
import com.jarvis.pocket.pet.Mood
import com.jarvis.pocket.pet.PetService
import com.jarvis.pocket.skill.Dup
import com.jarvis.pocket.skill.Engine
import com.jarvis.pocket.util.Logx
import com.jarvis.pocket.util.Media
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger

class MainActivity : AppCompatActivity() {

    private lateinit var db: Db
    private val allRows = ArrayList<FeedRow>()
    private val refreshSeq = AtomicInteger(0)
    private val lines = ArrayList<Line>()
    private var q = ""
    /** 0 全部 / 1 高分 / 2 收藏 */
    private var tab = 0
    private var searchOpen = false
    private lateinit var adapter: FeedAdapter
    private lateinit var empty: View
    private lateinit var etSearch: EditText
    private var pendingSkill: String? = null

    private val REQ_IMAGE = 101
    private val REQ_FILE = 102

    /** 列表的一行：要么是「9-12」这种日期抬头，要么是一条记录。 */
    private sealed class Line {
        class Day(val label: String) : Line()
        class It(val row: FeedRow) : Line()
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_main)
        db = Db.get(this)
        empty = findViewById(R.id.empty)
        etSearch = findViewById(R.id.etSearch)

        // 打开 App 自动召唤大肥鱼（仅当有权限且用户未主动收起）
        if (PetService.canOverlay(this) && !PetService.isDismissed(this)) {
            startService(Intent(this, PetService::class.java))
        }

        val rv = findViewById<RecyclerView>(R.id.list)
        rv.layoutManager = LinearLayoutManager(this)
        adapter = FeedAdapter()
        rv.adapter = adapter

        findViewById<View>(R.id.btnSearch).setOnClickListener { toggleSearch() }
        etSearch.addTextChangedListener(object : TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, a: Int, b: Int, c: Int) {}
            override fun onTextChanged(s: CharSequence?, a: Int, b: Int, c: Int) {}
            override fun afterTextChanged(s: Editable?) {
                q = s?.toString()?.trim().orEmpty()
                applyFilters()
            }
        })
        findViewById<View>(R.id.tabAll).setOnClickListener { switchTab(0) }
        findViewById<View>(R.id.tabHigh).setOnClickListener { switchTab(1) }
        findViewById<View>(R.id.tabFav).setOnClickListener { switchTab(2) }
        findViewById<View>(R.id.btnDemo).setOnClickListener {
            startActivity(Intent(this, CardActivity::class.java).putExtra("demo", true))
        }
        findViewById<View>(R.id.btnFix).setOnClickListener { showSetupDialog() }
        findViewById<View>(R.id.btnNavHome).setOnClickListener {
            rv.scrollToPosition(0)
        }
        findViewById<View>(R.id.btnFab).setOnClickListener { showFeedDialog() }
        findViewById<View>(R.id.btnNavMine).setOnClickListener {
            startActivity(Intent(this, SettingsActivity::class.java))
        }

        if (!Settings.get(this).ready) {
            Toast.makeText(this, "先看一张示例卡片，或者一步一步配好模型 Key", Toast.LENGTH_LONG).show()
        }

        com.jarvis.pocket.util.AppExecutors.io.execute {
            try {
                db.backfillTitles()
            } catch (_: Exception) {
            }
            runOnUiThread { refresh() }
        }
    }

    override fun onResume() {
        super.onResume()
        // 尊重用户主动收起状态：只有没收起且服务被系统清掉时才重新拉起
        if (PetService.instance == null && PetService.canOverlay(this) && !PetService.isDismissed(this)) {
            startService(Intent(this, PetService::class.java))
        }
        renderSetup()
        refresh()
    }

    // ---------- 顶栏搜索 / Tab ----------

    private fun toggleSearch() {
        searchOpen = !searchOpen
        etSearch.visibility = if (searchOpen) View.VISIBLE else View.GONE
        if (searchOpen) {
            etSearch.requestFocus()
            val imm = getSystemService(InputMethodManager::class.java)
            imm?.showSoftInput(etSearch, InputMethodManager.SHOW_IMPLICIT)
            findViewById<TextView>(R.id.btnSearch).text = "取消"
        } else {
            etSearch.setText("")
            q = ""
            applyFilters()
            val imm = getSystemService(InputMethodManager::class.java)
            imm?.hideSoftInputFromWindow(etSearch.windowToken, 0)
            findViewById<TextView>(R.id.btnSearch).text = "搜索"
        }
    }

    private fun switchTab(t: Int) {
        tab = t
        val ids = intArrayOf(R.id.tabAll, R.id.tabHigh, R.id.tabFav)
        val unders = intArrayOf(R.id.uAll, R.id.uHigh, R.id.uFav)
        for (i in 0..2) {
            val tv = findViewById<TextView>(ids[i])
            tv.setTextColor(getColor(if (i == t) R.color.accent else R.color.sub))
            tv.paint.isFakeBoldText = i == t
            findViewById<View>(unders[i]).visibility = if (i == t) View.VISIBLE else View.INVISIBLE
        }
        applyFilters()
    }

    // ---------- 3 分钟上手 ----------

    private fun setupStatus(): List<Pair<String, Boolean>> = listOf(
        "模型 Key" to Settings.get(this).ready,
        "读屏服务" to ReadService.isEnabled(this),
        "悬浮窗（桌宠）" to PetService.canOverlay(this),
        "进入 App 自动读（可选，默认关）" to AutoRead.enabled(this)
    )

    private fun renderSetup() {
        val ss = setupStatus()
        val done = ss.take(3).count { it.second }
        val onboard = findViewById<View>(R.id.onboard)
        onboard.visibility = if (done == 3) View.GONE else View.VISIBLE
        if (done < 3) {
            val marks = ss.take(3).joinToString("　") { (if (it.second) "✅ " else "⬜ ") + it.first }
            findViewById<TextView>(R.id.tvSetup).text =
                "3 分钟上手（已完成 $done/3）：$marks"
        }
    }

    private fun showSetupDialog() {
        val ss = setupStatus()
        val labels = ss.map { (name, ok) ->
            (if (ok) "✅ " else "⬜ ") + name + if (ok) "（已好）" else "（点我处理）"
        }
        AlertDialog.Builder(this)
            .setTitle("一步一步配好")
            .setItems(labels.toTypedArray()) { _, i ->
                when (i) {
                    0 -> startActivity(Intent(this, SettingsActivity::class.java))
                    1 -> {
                        if (ReadService.isEnabled(this)) {
                            Toast.makeText(this, "读屏服务已经开了", Toast.LENGTH_SHORT).show()
                        } else {
                            Toast.makeText(this, "在「已下载的服务」里找到大肥鱼读屏并打开", Toast.LENGTH_LONG).show()
                            try {
                                startActivity(Intent(AndroidSettings.ACTION_ACCESSIBILITY_SETTINGS))
                            } catch (_: Exception) {
                            }
                        }
                    }
                    2 -> {
                        if (PetService.canOverlay(this)) {
                            Toast.makeText(this, "悬浮窗权限已经开了", Toast.LENGTH_SHORT).show()
                        } else {
                            Toast.makeText(this, "允许「显示在其他应用上层」，桌宠才能出来", Toast.LENGTH_LONG).show()
                            try {
                                startActivity(
                                    Intent(
                                        AndroidSettings.ACTION_MANAGE_OVERLAY_PERMISSION,
                                        Uri.parse("package:$packageName")
                                    )
                                )
                            } catch (_: Exception) {
                            }
                        }
                    }
                    3 -> {
                        AutoRead.setEnabled(this, !AutoRead.enabled(this))
                        renderSetup()
                    }
                }
            }
            .setNegativeButton("知道了", null)
            .show()
    }

    private fun refresh() {
        val seq = refreshSeq.incrementAndGet()
        com.jarvis.pocket.util.AppExecutors.io.execute {
            val rows = db.feedAll(500)
            runOnUiThread {
                if (isFinishing || isDestroyed || seq != refreshSeq.get()) return@runOnUiThread
                allRows.clear()
                allRows.addAll(rows)
                applyFilters()
            }
        }
    }

    // ---------- 过滤 / 分组 ----------

    private fun dayLabel(ts: Long): String {
        val cal = Calendar.getInstance()
        cal.timeInMillis = ts
        val y = cal.get(Calendar.YEAR)
        val d = cal.get(Calendar.DAY_OF_YEAR)
        val now = Calendar.getInstance()
        val today = now.get(Calendar.YEAR) == y && now.get(Calendar.DAY_OF_YEAR) == d
        now.add(Calendar.DAY_OF_YEAR, -1)
        val yesterday = now.get(Calendar.YEAR) == y && now.get(Calendar.DAY_OF_YEAR) == d
        return when {
            today -> "今天"
            yesterday -> "昨天"
            else -> SimpleDateFormat("M月d日", Locale.CHINA).format(Date(ts))
        }
    }

    private fun applyFilters() {
        val kw = q.lowercase(Locale.CHINA)
        lines.clear()
        var day = ""
        for (r in allRows) {
            when (tab) {
                1 -> if (r.total < 75) continue
                2 -> if (!r.fav) continue
            }
            if (kw.isNotEmpty()) {
                val hay = (r.title + " " + r.oneLine + " " + r.flags.joinToString(" ") + " " + r.text)
                    .lowercase(Locale.CHINA)
                if (!hay.contains(kw)) continue
            }
            val d = dayLabel(r.createdAt)
            if (d != day) {
                day = d
                lines.add(Line.Day(d))
            }
            lines.add(Line.It(r))
        }
        adapter.notifyDataSetChanged()
        val n = lines.count { it is Line.It }
        empty.visibility = if (n == 0) View.VISIBLE else View.GONE
        (empty as? TextView)?.text = when {
            kw.isNotEmpty() -> "没搜到「$q」"
            tab == 1 -> "还没有高分记录（75 分以上）"
            tab == 2 -> "还没收藏过卡片，点开一张按右上 ☆"
            else -> getString(R.string.empty)
        }
    }

    private fun deleteOne(row: FeedRow) {
        AlertDialog.Builder(this)
            .setTitle("删掉这一条？")
            .setMessage("连带它的分析结果一起删，删了找不回来。")
            .setPositiveButton("删除") { _, _ ->
                com.jarvis.pocket.util.AppExecutors.io.execute {
                    try {
                        db.deleteItems(listOf(row.id))
                    } catch (_: Exception) {
                    }
                    runOnUiThread {
                        refresh()
                        Toast.makeText(this, "删了 1 条", Toast.LENGTH_SHORT).show()
                    }
                }
            }
            .setNegativeButton("算了", null)
            .show()
    }

    // ---------- 输入 ----------

    private fun showFeedDialog() {
        val allSkills = Engine.loadSkills(this)
        val curDef = com.jarvis.pocket.data.SkillPrefs.defaultSkill(this)
        val skills = allSkills.sortedByDescending { it.id == curDef || it.enabled }
        val box = LinearLayout(this)
        box.orientation = LinearLayout.VERTICAL
        box.setPadding(dp(20), dp(8), dp(20), dp(4))

        val spinner = Spinner(this)
        val names = if (skills.isEmpty()) listOf("🧠 默认") else skills.map { s ->
            val tag = if (s.enabled) "（当前）" else ""
            s.emoji + " " + s.name + tag
        }
        spinner.adapter = ArrayAdapter(this, android.R.layout.simple_spinner_dropdown_item, names)
        box.addView(spinner)

        val ed = EditText(this)
        ed.hint = "把正文/链接粘进来（只有链接也行，我自己去抓）"
        ed.minLines = 5
        ed.setPadding(0, dp(12), 0, dp(8))
        box.addView(ed)

        val row = LinearLayout(this)
        row.orientation = LinearLayout.HORIZONTAL
        val btnImg = Button(this).apply {
            text = "📷 选图片"
            isAllCaps = false
        }
        val btnFile = Button(this).apply {
            text = "📄 选文件"
            isAllCaps = false
        }
        row.addView(btnImg, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        row.addView(btnFile, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        box.addView(row)

        val dlg = AlertDialog.Builder(this)
            .setTitle("喂我一条")
            .setView(box)
            .setPositiveButton("嚼一下") { _, _ ->
                val t = ed.text.toString()
                val sid = skills.getOrNull(spinner.selectedItemPosition)?.id
                if (t.isNotBlank()) ingest("手动", "", "", t, "manual", sid)
            }
            .setNegativeButton("算了", null)
            .create()

        dlg.setOnShowListener {
            btnImg.setOnClickListener {
                pendingSkill = skills.getOrNull(spinner.selectedItemPosition)?.id
                dlg.dismiss()
                pickImage()
            }
            btnFile.setOnClickListener {
                pendingSkill = skills.getOrNull(spinner.selectedItemPosition)?.id
                dlg.dismiss()
                pickFile()
            }
        }
        dlg.show()
    }

    private fun pickImage() {
        val i = Intent(Intent.ACTION_OPEN_DOCUMENT).apply {
            addCategory(Intent.CATEGORY_OPENABLE)
            type = "image/*"
        }
        try {
            startActivityForResult(i, REQ_IMAGE)
        } catch (_: Exception) {
            Toast.makeText(this, "手机上没有可用的相册选择器", Toast.LENGTH_LONG).show()
        }
    }

    private fun pickFile() {
        val i = Intent(Intent.ACTION_OPEN_DOCUMENT).apply {
            addCategory(Intent.CATEGORY_OPENABLE)
            type = "*/*"
        }
        try {
            startActivityForResult(i, REQ_FILE)
        } catch (_: Exception) {
            Toast.makeText(this, "手机上没有可用的文件选择器", Toast.LENGTH_LONG).show()
        }
    }

    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        super.onActivityResult(requestCode, resultCode, data)
        if (resultCode != RESULT_OK) return
        val uri: Uri = data?.data ?: return
        Toast.makeText(this, "收到，我嚼一下…", Toast.LENGTH_SHORT).show()
        val sid = pendingSkill
        when (requestCode) {
            REQ_IMAGE -> com.jarvis.pocket.util.AppExecutors.ocr.execute {
                try {
                    val f = Media.saveImage(this, uri)
                    val res = Engine.analyze(this, "相册", "", "", "", "image", sid, f.absolutePath)
                    finishOne(res, 0)
                } catch (e: Exception) {
                    toastOnUi("这张图没处理成：" + (e.message ?: "").take(30))
                }
            }

            REQ_FILE -> com.jarvis.pocket.util.AppExecutors.io.execute {
                val pair = Media.saveTextFile(this, uri)
                if (pair == null) {
                    toastOnUi("这个文件读不了（只收 1MB 内的 txt/md/json/csv/log/html）")
                } else {
                    val res = Engine.analyze(this, "文件", Media.displayName(this, uri), "", pair.second, "file", sid)
                    finishOne(res, pair.second.length)
                }
            }
        }
    }

    private fun finishOne(res: com.jarvis.pocket.skill.Result?, chars: Int) {
        Logx.init(this)
        Logx.i("本地喂入：total=${res?.total} skill=${res?.skillId} local=${res?.local} reused=${res?.reused}")
        runOnUiThread {
            if (res != null) {
                PetService.sayResult(this, res, chars)
                refresh()
                // 命中去重：直接打开旧的那张卡，别让用户以为白喂了
                if (res.reused) openCard(res.itemId)
            } else {
                Toast.makeText(this, "这次没嚼动", Toast.LENGTH_SHORT).show()
            }
        }
    }

    /** 去重命中：问一句要不要重嚼。在后台线程调用，会阻塞到用户点完。 */
    private fun askRechew(d: Dup): Boolean {
        val latch = CountDownLatch(1)
        var redo = false
        runOnUiThread {
            if (isFinishing || isDestroyed) {
                latch.countDown()
                return@runOnUiThread
            }
            AlertDialog.Builder(this)
                .setTitle("这条嚼过了")
                .setMessage(Engine.dupLine(d) + "。\n\n要再花一次 token 重嚼，还是直接用旧结果？")
                .setPositiveButton("重嚼一次") { _, _ ->
                    redo = true
                    latch.countDown()
                }
                .setNegativeButton("用旧的") { _, _ -> latch.countDown() }
                .setOnCancelListener { latch.countDown() }
                .show()
        }
        try {
            latch.await(90, TimeUnit.SECONDS)
        } catch (_: InterruptedException) {
        }
        return redo
    }

    private fun toastOnUi(t: String) {
        runOnUiThread { Toast.makeText(this, t, Toast.LENGTH_LONG).show() }
    }

    private fun ingest(
        appName: String,
        title: String,
        url: String,
        text: String,
        source: String,
        skillId: String? = null
    ) {
        if (!Settings.get(this).ready) {
            Toast.makeText(this, "没配 Key，先给你一份本地粗评", Toast.LENGTH_SHORT).show()
        }
        Toast.makeText(this, "收到，我嚼一下…", Toast.LENGTH_SHORT).show()
        com.jarvis.pocket.util.AppExecutors.net.execute {
            val res = try {
                Engine.analyze(this, appName, title, url, text, source, skillId, null,
                    onDuplicate = { d -> askRechew(d) })
            } catch (e: Exception) {
                Logx.init(this)
                Logx.e("本地分析异常：${e.javaClass.simpleName}: ${e.message}")
                null
            }
            finishOne(res, text.length)
        }
    }

    private fun dp(v: Int): Int = (v * resources.displayMetrics.density).toInt()

    private fun openCard(id: Long) {
        startActivity(Intent(this, CardActivity::class.java).putExtra("itemId", id))
    }

    private inner class FeedAdapter : RecyclerView.Adapter<RecyclerView.ViewHolder>() {

        inner class DayVH(view: View) : RecyclerView.ViewHolder(view) {
            val label: TextView = view.findViewById(R.id.dayLabel)
        }

        inner class VH(view: View) : RecyclerView.ViewHolder(view) {
            val app: TextView = view.findViewById(R.id.app)
            val score: TextView = view.findViewById(R.id.score)
            val title: TextView = view.findViewById(R.id.title)
            val oneLine: TextView = view.findViewById(R.id.oneLine)
            val flags: TextView = view.findViewById(R.id.flags)
        }

        override fun getItemCount(): Int = lines.size

        override fun getItemViewType(position: Int): Int =
            if (lines[position] is Line.Day) 0 else 1

        override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): RecyclerView.ViewHolder {
            if (viewType == 0) {
                val v = LayoutInflater.from(parent.context).inflate(R.layout.item_day, parent, false)
                val lp = RecyclerView.LayoutParams(
                    RecyclerView.LayoutParams.MATCH_PARENT,
                    RecyclerView.LayoutParams.WRAP_CONTENT
                )
                lp.setMargins(dp(16), 0, dp(16), 0)
                v.layoutParams = lp
                return DayVH(v)
            }
            val v = LayoutInflater.from(parent.context).inflate(R.layout.item_feed, parent, false)
            val lp = RecyclerView.LayoutParams(
                RecyclerView.LayoutParams.MATCH_PARENT,
                RecyclerView.LayoutParams.WRAP_CONTENT
            )
            lp.setMargins(dp(16), dp(4), dp(16), dp(4))
            v.layoutParams = lp
            return VH(v)
        }

        override fun onBindViewHolder(holder: RecyclerView.ViewHolder, position: Int) {
            val line = lines[position]
            if (line is Line.Day) {
                (holder as DayVH).label.text = line.label
                return
            }
            val r = (line as Line.It).row
            val h = holder as VH
            val fmt = SimpleDateFormat("MM-dd HH:mm", Locale.CHINA)
            val media = if (r.mediaPath.isBlank()) "" else " · 🖼"
            h.app.text = (r.appName.ifBlank { "未知" }) + media + " · " + fmt.format(Date(r.createdAt))
            h.title.text = r.title.ifBlank { "（无标题）" }
            h.oneLine.text = r.oneLine.ifBlank { "这条还没分析，点开卡片重试" }
            val g = if (r.grade == "—") "未分析" else r.grade.ifBlank { "未分析" }
            h.score.text = if (r.total < 0) g else "${r.total} · ${r.grade}"
            h.score.setTextColor(gradeColor(r.grade))
            h.flags.text = if (r.flags.isEmpty()) "" else "🚩 " + r.flags.joinToString(" / ")
            h.itemView.setOnClickListener { openCard(r.id) }
            h.itemView.setOnLongClickListener {
                deleteOne(r)
                true
            }
        }
    }

    private fun gradeColor(g: String): Int = when (g) {
        "高营养" -> getColor(R.color.good)
        "正餐" -> getColor(R.color.ink)
        "快餐" -> getColor(R.color.meh)
        "垃圾食品" -> getColor(R.color.bad)
        else -> getColor(R.color.sub)
    }
}
