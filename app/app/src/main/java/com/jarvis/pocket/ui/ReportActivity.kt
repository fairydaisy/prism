package com.jarvis.pocket.ui

import android.graphics.Typeface
import android.os.Bundle
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.LinearLayout
import android.widget.TextView
import androidx.appcompat.app.AppCompatActivity
import com.jarvis.pocket.R
import com.jarvis.pocket.data.Db
import com.jarvis.pocket.data.SourceRadarRow
import com.jarvis.pocket.data.StatRow
import com.jarvis.pocket.util.AppExecutors
import java.util.Calendar
import java.util.Date
import java.util.Locale

/**
 * 认知雷达与阅读报告：只读统计，不发网络请求。
 * 支持切换「本周 / 近 30 天 / 全部」，按平台与作者/域名聚合平均分与垃圾占比。
 */
class ReportActivity : AppCompatActivity() {

    private val GRADES = listOf("高营养", "正餐", "快餐", "垃圾食品")
    private var rangeIdx = 0 // 0=本周, 1=近30天, 2=全部
    private lateinit var box: LinearLayout

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_report)
        findViewById<View>(R.id.btnBack).setOnClickListener { finish() }
        box = findViewById(R.id.box)
        loadAndRender()
    }

    private fun sinceMsFor(idx: Int): Long = when (idx) {
        0 -> weekStartMs()
        1 -> System.currentTimeMillis() - 30L * 86400000L
        else -> 0L
    }

    private fun rangeLabel(idx: Int): String = when (idx) {
        0 -> "这周"
        1 -> "近 30 天"
        else -> "全部"
    }

    private fun loadAndRender() {
        val since = sinceMsFor(rangeIdx)
        AppExecutors.io.execute {
            val db = Db.get(this)
            val rows: List<StatRow> = try { db.statsSince(since) } catch (_: Exception) { emptyList() }
            val byApp: List<SourceRadarRow> = try { db.radarByApp(since) } catch (_: Exception) { emptyList() }
            val byAuthor: List<SourceRadarRow> = try { db.radarByAuthor(since) } catch (_: Exception) { emptyList() }
            runOnUiThread {
                try {
                    render(rows, byApp, byAuthor)
                } catch (e: Exception) {
                    box.removeAllViews()
                    addRangeTabs()
                    box.addView(line("报告没算出来：" + (e.message ?: "").take(60), R.color.bad, 13))
                }
            }
        }
    }

    private fun addRangeTabs() {
        val bar = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(0, 0, 0, dp(10))
        }
        val labels = listOf("本周", "近 30 天", "全部")
        labels.forEachIndexed { idx, label ->
            val active = idx == rangeIdx
            val chip = TextView(this).apply {
                text = label
                textSize = 12f
                setTextColor(getColor(if (active) android.R.color.white else R.color.accent))
                setBackgroundResource(if (active) R.drawable.bg_fab else R.drawable.bg_chip)
                setPadding(dp(14), dp(6), dp(14), dp(6))
                isClickable = true
                setOnClickListener {
                    if (rangeIdx != idx) {
                        rangeIdx = idx
                        loadAndRender()
                    }
                }
                layoutParams = LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.WRAP_CONTENT,
                    ViewGroup.LayoutParams.WRAP_CONTENT
                ).also { it.rightMargin = dp(8) }
            }
            bar.addView(chip)
        }
        box.addView(bar)
    }

    private fun render(rows: List<StatRow>, byApp: List<SourceRadarRow>, byAuthor: List<SourceRadarRow>) {
        box.removeAllViews()
        addRangeTabs()

        val label = rangeLabel(rangeIdx)
        if (rows.isEmpty()) {
            box.addView(line("${label}还没读东西。", R.color.ink, 16))
            box.addView(line("分享一条内容给我，或者点桌面上的我读一屏。", R.color.sub, 13))
            return
        }
        val n = rows.size
        val scored = rows.filter { it.total >= 0 }
        val avg = if (scored.isEmpty()) 0 else scored.sumOf { it.total } / scored.size

        // 概览大数字卡片
        val card = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundResource(R.drawable.bg_card)
            setPadding(dp(18), dp(16), dp(18), dp(14))
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
            ).also { it.bottomMargin = dp(8) }
        }
        val numRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        numRow.addView(
            TextView(this).apply {
                text = "$n"
                textSize = 44f
                setTypeface(null, Typeface.BOLD)
                setTextColor(getColor(R.color.accent))
                setPadding(0, 0, dp(10), 0)
            }
        )
        val col = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        col.addView(
            TextView(this).apply {
                text = "${label}读了 $n 条"
                textSize = 14f
                setTextColor(getColor(R.color.ink))
            }
        )
        col.addView(
            TextView(this).apply {
                text = if (scored.isEmpty()) "还没评出分数" else "平均 $avg 分"
                textSize = 13f
                setTextColor(getColor(R.color.accent))
                setPadding(0, dp(2), 0, 0)
            }
        )
        numRow.addView(col)
        card.addView(numRow)
        card.addView(
            TextView(this).apply {
                text = verdict(n, avg)
                textSize = 13f
                setTextColor(getColor(R.color.sub))
                setPadding(0, dp(10), 0, 0)
                setLineSpacing(dp(2).toFloat(), 1f)
            }
        )
        box.addView(card)

        // 等级分布
        box.addView(section("营养分布"))
        val maxG = GRADES.maxOfOrNull { g -> rows.count { it.grade == g } } ?: 0
        for (g in GRADES) {
            bar(box, g, rows.count { it.grade == g }, maxG, gradeColor(g))
        }
        val noScore = rows.count { it.total < 0 }
        if (noScore > 0) {
            box.addView(line("另有 $noScore 条用的是不打分技能，不计等级。", R.color.sub, 11))
        }

        // 来源质量雷达（平台维度：条数 + 平均分 + 垃圾占比）
        box.addView(section("来源质量雷达"))
        if (byApp.isEmpty()) {
            box.addView(line("暂无来源统计。", R.color.sub, 12))
        } else {
            val maxA = byApp.maxOfOrNull { it.count } ?: 0
            for (r in byApp.take(6)) {
                val junkPct = if (r.count > 0) r.junkCount * 100 / r.count else 0
                val avgStr = if (r.avgScore >= 0) "${r.avgScore}分" else "未计分"
                val color = when {
                    r.avgScore >= 75 -> R.color.good
                    r.avgScore in 0..49 -> R.color.bad
                    else -> R.color.accent
                }
                bar(box, r.key, r.count, maxA, color, "${r.count}条 · 均$avgStr · 垃圾$junkPct%")
            }
        }

        // 作者 / 域名信源榜
        box.addView(section("高营养信源 vs 高频踩坑榜"))
        if (byAuthor.isEmpty()) {
            box.addView(line("通过链接/公众号/小红书读入的内容会自动归档作者与域名。", R.color.sub, 12))
        } else {
            val ranked = byAuthor.filter { it.scoredCount > 0 }.sortedByDescending { it.avgScore }
            val shown = (ranked.take(4) + ranked.takeLast(4).reversed()).distinctBy { it.key }.take(8)
            if (shown.isEmpty()) {
                box.addView(line("已记录 ${byAuthor.size} 个信源，暂无带分记录。", R.color.sub, 12))
            } else {
                for (r in shown) {
                    val color = when {
                        r.avgScore >= 70 -> R.color.good
                        r.avgScore < 50 -> R.color.bad
                        else -> R.color.ink
                    }
                    val flagPart = if (r.topFlag.isNotBlank()) " · 常踩「${r.topFlag}」" else ""
                    box.addView(
                        line(
                            "${r.key.take(18)}（${r.appName}）· ${r.count}条 · 均分 ${r.avgScore}$flagPart",
                            color,
                            12
                        )
                    )
                }
            }
        }

        // 红旗
        val flags = HashMap<String, Int>()
        for (r in rows) for (f in r.flags) flags[f] = (flags[f] ?: 0) + 1
        val topFlags = flags.entries.sortedByDescending { it.value }.take(5)
        box.addView(section("最常踩的红旗"))
        if (topFlags.isEmpty()) {
            box.addView(line("${label}一条红旗都没踩到，稳。", R.color.good, 13))
        } else {
            val maxF = topFlags.first().value
            for (e in topFlags) bar(box, e.key.take(14), e.value, maxF, R.color.bad)
        }

        // 按天（仅本周展示 7 天分布）
        if (rangeIdx == 0) {
            box.addView(section("每天读了多少"))
            val days = dayBuckets()
            val counts = IntArray(7)
            for (r in rows) {
                val idx = days.indexOfFirst { it.second > 0 && isSameDay(it.second, r.createdAt) }
                if (idx >= 0) counts[idx]++
            }
            val maxD = counts.maxOrNull() ?: 0
            for (i in 0 until 7) bar(box, days[i].first, counts[i], maxD, R.color.good)
        }

        box.addView(section("一句话"))
        val topApp = byApp.firstOrNull()
        box.addView(line(tip(rows, topApp, topFlags), R.color.ink, 13))
    }

    private fun verdict(n: Int, avg: Int): String = when {
        n >= 30 -> "读得不少，但别光吞不嚼。挑两条写进笔记才算真正吃到。"
        avg >= 75 -> "质量偏好，这段时间喂进来的东西基本有干货。"
        avg < 55 -> "踩的坑偏多，先少刷点情绪营销号。"
        else -> "中规中矩的一段阅读。"
    }

    private fun tip(
        rows: List<StatRow>,
        topApp: SourceRadarRow?,
        flags: List<Map.Entry<String, Int>>
    ): String {
        val sb = StringBuilder()
        if (topApp != null) {
            sb.append("主要在「").append(topApp.key).append("」读，占 ")
                .append(topApp.count * 100 / rows.size).append("%")
            if (topApp.avgScore >= 0) sb.append("（均分 ").append(topApp.avgScore).append("）")
            sb.append("。")
        }
        if (flags.isNotEmpty()) {
            sb.append("出现最多的红旗是「").append(flags[0].key).append("」，")
                .append(flags[0].value).append(" 次。")
        }
        if (sb.isEmpty()) sb.append("这段时间没什么可挑剔的。")
        return sb.toString()
    }

    private fun dayBuckets(): List<Pair<String, Long>> {
        val fm = java.text.SimpleDateFormat("E", Locale.CHINA)
        val out = ArrayList<Pair<String, Long>>()
        val start = weekStartMs()
        for (i in 0 until 7) {
            val cal = Calendar.getInstance()
            cal.timeInMillis = start + i * 86400000L
            out.add(Pair(fm.format(Date(cal.timeInMillis)), cal.timeInMillis))
        }
        return out
    }

    private fun isSameDay(dayStart: Long, ts: Long): Boolean {
        val a = Calendar.getInstance().apply { timeInMillis = dayStart }
        val b = Calendar.getInstance().apply { timeInMillis = ts }
        return a.get(Calendar.YEAR) == b.get(Calendar.YEAR) &&
            a.get(Calendar.DAY_OF_YEAR) == b.get(Calendar.DAY_OF_YEAR)
    }

    private fun section(t: String): TextView {
        val tv = TextView(this)
        tv.text = t
        tv.setTextColor(getColor(R.color.ink))
        tv.textSize = 14f
        tv.setTypeface(null, Typeface.BOLD)
        tv.setPadding(0, dp(18), 0, dp(6))
        return tv
    }

    private fun line(t: String, colorRes: Int, size: Int): TextView {
        val tv = TextView(this)
        tv.text = t
        tv.setTextColor(getColor(colorRes))
        tv.textSize = size.toFloat()
        tv.setPadding(0, dp(3), 0, dp(3))
        return tv
    }

    private fun bar(
        box: LinearLayout,
        label: String,
        count: Int,
        max: Int,
        colorRes: Int,
        suffix: String? = null
    ) {
        val row = LinearLayout(this)
        row.orientation = LinearLayout.HORIZONTAL
        row.gravity = Gravity.CENTER_VERTICAL
        row.setPadding(0, dp(3), 0, dp(3))

        val name = TextView(this)
        name.text = label
        name.setTextColor(getColor(R.color.ink))
        name.textSize = 12f
        name.width = dp(76)
        row.addView(name)

        val track = LinearLayout(this)
        track.orientation = LinearLayout.HORIZONTAL
        track.setBackgroundColor(getColor(R.color.line))
        val w = if (max <= 0) 0 else (dp(110) * count / max).coerceAtLeast(if (count > 0) dp(4) else 0)
        val fill = View(this)
        fill.setBackgroundColor(getColor(colorRes))
        track.addView(fill, LinearLayout.LayoutParams(w, dp(10)))
        row.addView(track, LinearLayout.LayoutParams(0, dp(10), 1f))

        val num = TextView(this)
        num.text = " " + (suffix ?: count.toString())
        num.setTextColor(getColor(R.color.sub))
        num.textSize = 11f
        if (suffix == null) num.width = dp(38) else num.setPadding(dp(4), 0, 0, 0)
        row.addView(num)

        box.addView(row)
    }

    private fun gradeColor(g: String): Int = when (g) {
        "高营养" -> R.color.good
        "正餐" -> R.color.ink
        "快餐" -> R.color.meh
        "垃圾食品" -> R.color.bad
        else -> R.color.sub
    }

    private fun weekStartMs(): Long {
        val cal = Calendar.getInstance()
        val dow = cal.get(Calendar.DAY_OF_WEEK)
        val back = if (dow == Calendar.SUNDAY) 6 else dow - 2
        cal.add(Calendar.DAY_OF_YEAR, -back)
        cal.set(Calendar.HOUR_OF_DAY, 0)
        cal.set(Calendar.MINUTE, 0)
        cal.set(Calendar.SECOND, 0)
        cal.set(Calendar.MILLISECOND, 0)
        return cal.timeInMillis
    }

    private fun dp(v: Int): Int = (v * resources.displayMetrics.density).toInt()
}
