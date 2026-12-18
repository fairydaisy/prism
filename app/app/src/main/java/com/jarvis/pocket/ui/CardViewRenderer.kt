package com.jarvis.pocket.ui

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Typeface
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.HorizontalScrollView
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import androidx.core.content.ContextCompat
import com.jarvis.pocket.R
import com.jarvis.pocket.data.AnalysisRecord
import com.jarvis.pocket.data.ItemMeta
import com.jarvis.pocket.skill.Skill
import org.json.JSONObject

data class CardSnapshot(
    val itemId: Long,
    val isFav: Boolean,
    val meta: ItemMeta?,
    val analyses: List<AnalysisRecord>,
    val skillsMap: Map<String, Skill>,
    val mediaBitmap: Bitmap?
)

interface CardRenderCallbacks {
    fun onSelectSkill(skillId: String)
    fun onRetry(skillHint: String?)
    fun onPickSkill()
    fun onOpenUrl(url: String)
}

/**
 * 卡片页纯视图渲染器：消费异步加载完成的 [CardSnapshot]，不在主线程执行数据库或磁盘 I/O。
 */
object CardViewRenderer {

    fun renderSnapshot(
        ctx: Context,
        container: LinearLayout,
        snap: CardSnapshot,
        selectedSkillId: String?,
        compareId: String,
        cb: CardRenderCallbacks
    ): String? {
        container.removeAllViews()
        snap.mediaBitmap?.let { bmp ->
            val iv = ImageView(ctx)
            iv.setImageBitmap(bmp)
            iv.adjustViewBounds = true
            iv.scaleType = ImageView.ScaleType.FIT_CENTER
            iv.setPadding(0, 0, 0, dp(ctx, 12))
            container.addView(iv)
        }

        val analyses = snap.analyses
        if (analyses.isEmpty()) {
            addRetryButton(ctx, container, null, cb)
            addBody(ctx, container, "这张还没嚼完，或者已经丢了。")
            showSource(ctx, container, snap.meta)
            return selectedSkillId
        }

        val curSkillId = selectedSkillId ?: analyses.first().skillId
        if (analyses.size >= 2) {
            renderSkillSwitcher(ctx, container, analyses, snap.skillsMap, curSkillId, compareId, cb)
        }

        if (curSkillId == compareId && analyses.size >= 2) {
            renderCompareView(ctx, container, snap, analyses, cb)
            return curSkillId
        }

        val active = analyses.firstOrNull { it.skillId == curSkillId } ?: analyses.first()
        val resolvedSkillId = active.skillId
        val card = active.card

        val total = card.optInt("total", -1)
        if (card.optBoolean("unanalyzed", false) || total < 0) {
            addRetryButton(ctx, container, active.skillId, cb)
        }

        val meta = snap.meta
        if (meta != null && meta.title.isNotBlank()) addH1(ctx, container, meta.title)
        if (meta != null && (meta.appName.isNotBlank() || meta.author.isNotBlank())) {
            val sub = listOf(meta.appName, meta.author).filter { it.isNotBlank() }.joinToString(" · ")
            if (sub.isNotBlank()) addSubLine(ctx, container, sub)
        }

        val grade = card.optString("grade", "")
        header(ctx, container, total, grade)
        fiveDims(ctx, container, card)
        addBody(ctx, container, "「" + card.optString("oneLine", "") + "」")

        val sections = card.optJSONObject("sections")
        if (sections != null) {
            val known = setOf(
                "nutrition", "skeleton", "evidence", "rhetoric",
                "intent", "rebuttal", "questions"
            )
            val keys = sections.keys()
            while (keys.hasNext()) {
                val k = keys.next()
                if (k !in known) sec(ctx, container, k, sections.optString(k))
            }
            sec(ctx, container, "营养标签", sections.optString("nutrition"))
            sec(ctx, container, "论证骨架", sections.optString("skeleton"))
            sec(ctx, container, "证据审计", sections.optString("evidence"))
            sec(ctx, container, "红旗与话术", sections.optString("rhetoric"))
            sec(ctx, container, "它想让你做什么", sections.optString("intent"))
            sec(ctx, container, "最强反驳", sections.optString("rebuttal"))
            val q = sections.optJSONArray("questions")
            if (q != null && q.length() > 0) {
                val sb = StringBuilder()
                for (i in 0 until q.length()) sb.append((i + 1)).append(". ").append(q.optString(i)).append("\n")
                sec(ctx, container, "三个追问", sb.toString().trim())
            }
        }
        val action = card.optString("action", "")
        if (action.isNotBlank()) sec(ctx, container, "今天能做的一件事", action)

        if (card.optBoolean("unanalyzed", false) || total < 0) {
            addFoot(ctx, container, "未分析：这条没有经过模型分析，所以没有分数，也不计入周报。点上面「重试分析」，配好 Key 后会重新嚼一遍。")
        } else if (card.optBoolean("local", false)) {
            addFoot(ctx, container, "本地粗评：只数了可数特征，没真正读懂。填好 API Key 后点「重试分析」。")
        }
        if (card.has("error")) addFoot(ctx, container, "技术细节已记入日志，可在「设置 → 诊断」查看。")

        openLinkButton(ctx, container, meta?.url.orEmpty(), cb)
        showSource(ctx, container, meta)
        addFoot(ctx, container, "评分针对这段内容的思维质量，不判断事实真伪，也不是智商测试。")
        return resolvedSkillId
    }

    /** 示例卡片：不写历史、不连模型，直接展示成品长什么样。 */
    fun renderDemo(ctx: Context, container: LinearLayout) {
        container.removeAllViews()
        val card = ExampleCard.card()
        addH1(ctx, container, ExampleCard.TITLE)
        header(ctx, container, card.optInt("total", -1), card.optString("grade", "未分析"))
        fiveDims(ctx, container, card)
        addBody(ctx, container, "「" + card.optString("oneLine", "") + "」")
        val sections = card.optJSONObject("sections")
        if (sections != null) {
            sec(ctx, container, "营养标签", sections.optString("nutrition"))
            sec(ctx, container, "论证骨架", sections.optString("skeleton"))
            sec(ctx, container, "证据审计", sections.optString("evidence"))
            sec(ctx, container, "红旗与话术", sections.optString("rhetoric"))
            sec(ctx, container, "它想让你做什么", sections.optString("intent"))
            sec(ctx, container, "最强反驳", sections.optString("rebuttal"))
            val q = sections.optJSONArray("questions")
            if (q != null && q.length() > 0) {
                val sb = StringBuilder()
                for (i in 0 until q.length()) sb.append((i + 1)).append(". ").append(q.optString(i)).append("\n")
                sec(ctx, container, "三个追问", sb.toString().trim())
            }
        }
        val action = card.optString("action", "")
        if (action.isNotBlank()) sec(ctx, container, "今天能做的一件事", action)
        addCollapsibleSource(ctx, container, ExampleCard.TEXT)
        addFoot(ctx, container, "这是示例卡片，不写历史。配好模型 Key 后，你从小红书、知乎分享或点桌宠读屏，就会得到你自己的卡片。")
        addFoot(ctx, container, "评分针对这段内容的思维质量，不判断事实真伪，也不是智商测试。")
    }

    private fun renderSkillSwitcher(
        ctx: Context,
        container: LinearLayout,
        analyses: List<AnalysisRecord>,
        skillsMap: Map<String, Skill>,
        curSkillId: String,
        compareId: String,
        cb: CardRenderCallbacks
    ) {
        val hsv = HorizontalScrollView(ctx).apply {
            isHorizontalScrollBarEnabled = false
            setPadding(0, 0, 0, dp(ctx, 10))
        }
        val row = LinearLayout(ctx).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        for (rec in analyses) {
            val sk = skillsMap[rec.skillId]
            val title = if (sk != null) "${sk.emoji} ${sk.name}" else rec.skillId.ifBlank { "默认" }
            val scoreStr = if (rec.total >= 0) " ${rec.total}分" else ""
            val active = curSkillId == rec.skillId
            row.addView(pill(ctx, title + scoreStr, active) {
                cb.onSelectSkill(rec.skillId)
            })
        }
        row.addView(pill(ctx, "⚖️ 对比视图 (${analyses.size})", curSkillId == compareId) {
            cb.onSelectSkill(compareId)
        })
        hsv.addView(row)
        container.addView(hsv)
    }

    private fun renderCompareView(
        ctx: Context,
        container: LinearLayout,
        snap: CardSnapshot,
        analyses: List<AnalysisRecord>,
        cb: CardRenderCallbacks
    ) {
        val meta = snap.meta
        if (meta != null && meta.title.isNotBlank()) addH1(ctx, container, meta.title)
        addSubLine(ctx, container, "多技能交叉检验 · 共 ${analyses.size} 个视角（点卡片可切回完整报告）")

        for (rec in analyses) {
            val sk = snap.skillsMap[rec.skillId]
            val label = if (sk != null) "${sk.emoji} ${sk.name}" else rec.skillId
            val scoreStr = if (rec.total >= 0) "${rec.total} 分 · ${rec.grade}" else rec.grade.ifBlank { "未打分" }
            val oneLine = rec.card.optString("oneLine", "").trim()
            val secs = rec.card.optJSONObject("sections")
            var snippet = ""
            if (secs != null) {
                val keys = listOf("rebuttal", "intent", "evidence", "nutrition")
                for (k in keys) {
                    val v = secs.optString(k, "").trim()
                    if (v.isNotBlank() && v != "null") {
                        snippet = v.take(120)
                        break
                    }
                }
                if (snippet.isBlank()) {
                    val it = secs.keys()
                    while (it.hasNext()) {
                        val v = secs.optString(it.next(), "").trim()
                        if (v.isNotBlank() && v != "null") {
                            snippet = v.take(120)
                            break
                        }
                    }
                }
            }

            val box = LinearLayout(ctx).apply {
                orientation = LinearLayout.VERTICAL
                setBackgroundResource(R.drawable.bg_card)
                setPadding(dp(ctx, 14), dp(ctx, 12), dp(ctx, 14), dp(ctx, 12))
                layoutParams = LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT,
                    ViewGroup.LayoutParams.WRAP_CONTENT
                ).also { it.bottomMargin = dp(ctx, 10) }
                isClickable = true
                setOnClickListener { cb.onSelectSkill(rec.skillId) }
            }
            val head = LinearLayout(ctx).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
            }
            head.addView(
                TextView(ctx).apply {
                    text = label
                    textSize = 15f
                    setTypeface(null, Typeface.BOLD)
                    setTextColor(ctx.getColor(R.color.ink))
                },
                LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
            )
            head.addView(
                TextView(ctx).apply {
                    text = scoreStr
                    textSize = 13f
                    setTypeface(null, Typeface.BOLD)
                    setTextColor(ctx.getColor(R.color.accent))
                }
            )
            box.addView(head)
            if (oneLine.isNotBlank()) {
                box.addView(
                    TextView(ctx).apply {
                        text = "「$oneLine」"
                        textSize = 14f
                        setTextColor(ctx.getColor(R.color.ink))
                        setPadding(0, dp(ctx, 6), 0, 0)
                        setLineSpacing(dp(ctx, 3).toFloat(), 1f)
                    }
                )
            }
            if (rec.flags.isNotEmpty()) {
                box.addView(
                    TextView(ctx).apply {
                        text = "🚩 " + rec.flags.joinToString(" / ")
                        textSize = 12f
                        setTextColor(ctx.getColor(R.color.bad))
                        setPadding(0, dp(ctx, 4), 0, 0)
                    }
                )
            }
            if (snippet.isNotBlank()) {
                box.addView(
                    TextView(ctx).apply {
                        text = snippet + if (snippet.length >= 120) "…" else ""
                        textSize = 12f
                        setTextColor(ctx.getColor(R.color.sub))
                        setPadding(0, dp(ctx, 6), 0, 0)
                        setLineSpacing(dp(ctx, 2).toFloat(), 1f)
                    }
                )
            }
            container.addView(box)
        }

        val addBtn = TextView(ctx).apply {
            text = "＋ 用另一个技能交叉检验"
            textSize = 13f
            gravity = Gravity.CENTER
            setTextColor(ContextCompat.getColor(ctx, R.color.accent))
            setBackgroundResource(R.drawable.bg_chip)
            setPadding(dp(ctx, 14), dp(ctx, 10), dp(ctx, 14), dp(ctx, 10))
            isClickable = true
            setOnClickListener { cb.onPickSkill() }
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
            ).also { it.topMargin = dp(ctx, 4); it.bottomMargin = dp(ctx, 10) }
        }
        container.addView(addBtn)
        showSource(ctx, container, meta)
    }

    private fun pill(ctx: Context, label: String, active: Boolean, onClick: () -> Unit): TextView {
        return TextView(ctx).apply {
            text = label
            textSize = 12f
            setTextColor(if (active) ctx.getColor(android.R.color.white) else ctx.getColor(R.color.accent))
            if (active) setBackgroundResource(R.drawable.bg_fab) else setBackgroundResource(R.drawable.bg_chip)
            setPadding(dp(ctx, 12), dp(ctx, 6), dp(ctx, 12), dp(ctx, 6))
            isClickable = true
            setOnClickListener { onClick() }
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
            ).also { it.rightMargin = dp(ctx, 8) }
        }
    }

    private fun addRetryButton(ctx: Context, container: LinearLayout, skillHint: String?, cb: CardRenderCallbacks) {
        val b = TextView(ctx)
        b.text = "⟳ 重试分析"
        b.textSize = 13f
        b.gravity = Gravity.CENTER
        b.setTextColor(ContextCompat.getColor(ctx, R.color.accent))
        b.setBackgroundResource(R.drawable.bg_chip)
        b.setPadding(dp(ctx, 14), dp(ctx, 10), dp(ctx, 14), dp(ctx, 10))
        b.isClickable = true
        b.setOnClickListener { cb.onRetry(skillHint) }
        val lp = LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.MATCH_PARENT,
            LinearLayout.LayoutParams.WRAP_CONTENT
        )
        lp.bottomMargin = dp(ctx, 12)
        container.addView(b, lp)
    }

    private fun openLinkButton(ctx: Context, container: LinearLayout, url: String, cb: CardRenderCallbacks) {
        if (url.isBlank()) return
        val b = TextView(ctx)
        b.text = "在浏览器打开这条链接"
        b.textSize = 14f
        b.setTextColor(ContextCompat.getColor(ctx, R.color.accent))
        b.setPadding(dp(ctx, 14), dp(ctx, 9), dp(ctx, 14), dp(ctx, 9))
        b.setBackgroundResource(R.drawable.bg_chip)
        val lp = LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.WRAP_CONTENT,
            LinearLayout.LayoutParams.WRAP_CONTENT
        )
        lp.topMargin = dp(ctx, 10)
        lp.bottomMargin = dp(ctx, 14)
        b.layoutParams = lp
        b.setOnClickListener { cb.onOpenUrl(url) }
        container.addView(b)
    }

    private fun showSource(ctx: Context, container: LinearLayout, meta: ItemMeta?) {
        if (meta == null) return
        if (meta.url.isNotBlank()) sec(ctx, container, "原文链接", meta.url)
        if (meta.text.isNotBlank()) addCollapsibleSource(ctx, container, meta.text)
    }

    private fun addCollapsibleSource(ctx: Context, container: LinearLayout, rawText: String) {
        val clean = rawText.trim()
        if (clean.isBlank()) return
        val len = clean.length
        var expanded = false

        val toggle = TextView(ctx).apply {
            text = "查看抓到的原文（共 $len 字） ▾"
            textSize = 13f
            setTextColor(ContextCompat.getColor(ctx, R.color.accent))
            setBackgroundResource(R.drawable.bg_chip)
            setPadding(dp(ctx, 12), dp(ctx, 8), dp(ctx, 12), dp(ctx, 8))
            isClickable = true
        }
        val body = TextView(ctx).apply {
            text = clean
            textSize = 13f
            setTextColor(ctx.getColor(R.color.sub))
            setLineSpacing(dp(ctx, 3).toFloat(), 1f)
            setBackgroundResource(R.drawable.bg_card)
            setPadding(dp(ctx, 12), dp(ctx, 10), dp(ctx, 12), dp(ctx, 10))
            setTextIsSelectable(true)
            visibility = View.GONE
        }
        toggle.setOnClickListener {
            expanded = !expanded
            body.visibility = if (expanded) View.VISIBLE else View.GONE
            toggle.text = if (expanded) "收起原文（共 $len 字） ▴" else "查看抓到的原文（共 $len 字） ▾"
        }

        val lpToggle = LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.WRAP_CONTENT,
            LinearLayout.LayoutParams.WRAP_CONTENT
        ).also {
            it.topMargin = dp(ctx, 14)
            it.bottomMargin = dp(ctx, 6)
        }
        val lpBody = LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.MATCH_PARENT,
            LinearLayout.LayoutParams.WRAP_CONTENT
        ).also {
            it.bottomMargin = dp(ctx, 6)
        }
        container.addView(toggle, lpToggle)
        container.addView(body, lpBody)
    }

    private fun dp(ctx: Context, v: Int): Int = (v * ctx.resources.displayMetrics.density).toInt()

    private fun addH1(ctx: Context, container: LinearLayout, t: String) {
        val tv = TextView(ctx)
        tv.text = t
        tv.textSize = 19f
        tv.setTextColor(ctx.getColor(R.color.ink))
        tv.setPadding(0, 0, 0, dp(ctx, 4))
        container.addView(tv)
    }

    private fun addSubLine(ctx: Context, container: LinearLayout, t: String) {
        val tv = TextView(ctx)
        tv.text = t
        tv.textSize = 12f
        tv.setTextColor(ctx.getColor(R.color.sub))
        tv.setPadding(0, 0, 0, dp(ctx, 10))
        container.addView(tv)
    }

    private fun header(ctx: Context, container: LinearLayout, total: Int, grade: String) {
        val tv = TextView(ctx)
        tv.text = if (total < 0) (if (grade.isBlank()) "未分析" else grade) else "$total 分 · $grade"
        tv.textSize = 26f
        tv.setTextColor(ctx.getColor(R.color.accent))
        tv.setPadding(0, dp(ctx, 4), 0, dp(ctx, 8))
        container.addView(tv)
    }

    private fun fiveDims(ctx: Context, container: LinearLayout, card: JSONObject) {
        val sc = card.optJSONObject("scores") ?: return
        val keys = listOf(
            "A" to "论证结构", "B" to "证据质地", "C" to "推理洁净",
            "D" to "信息密度", "E" to "认知层级"
        )
        if (keys.none { sc.optInt(it.first, -1) >= 0 }) return
        val row = LinearLayout(ctx)
        row.orientation = LinearLayout.HORIZONTAL
        row.setPadding(0, 0, 0, dp(ctx, 10))
        for ((k, name) in keys) {
            val v = sc.optInt(k, -1)
            val col = LinearLayout(ctx)
            col.orientation = LinearLayout.VERTICAL
            val num = TextView(ctx)
            num.text = if (v >= 0) v.toString() else "—"
            num.textSize = 20f
            num.setTextColor(ctx.getColor(R.color.ink))
            val label = TextView(ctx)
            label.text = name
            label.textSize = 10f
            label.setTextColor(ctx.getColor(R.color.sub))
            col.addView(num)
            col.addView(label)
            row.addView(col, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f))
        }
        container.addView(row)
    }

    private fun sec(ctx: Context, container: LinearLayout, title: String, body: String) {
        if (body.isBlank() || body == "null") return
        val t = TextView(ctx)
        t.text = title
        t.textSize = 12f
        t.setTextColor(ctx.getColor(R.color.sub))
        t.setPadding(0, dp(ctx, 14), 0, dp(ctx, 4))
        container.addView(t)

        val b = TextView(ctx)
        b.text = body.replace("&#10;", "\n").replace("&#xA;", "\n").replace("\\n", "\n")
        b.textSize = 15f
        b.setTextColor(ctx.getColor(R.color.ink))
        b.setLineSpacing(dp(ctx, 4).toFloat(), 1f)
        container.addView(b)
    }

    private fun addBody(ctx: Context, container: LinearLayout, t: String) {
        val b = TextView(ctx)
        b.text = t
        b.textSize = 16f
        b.setTextColor(ctx.getColor(R.color.ink))
        b.setLineSpacing(dp(ctx, 4).toFloat(), 1f)
        b.setPadding(0, 0, 0, dp(ctx, 6))
        container.addView(b)
    }

    private fun addFoot(ctx: Context, container: LinearLayout, t: String) {
        val b = TextView(ctx)
        b.text = t
        b.textSize = 11f
        b.setTextColor(ctx.getColor(R.color.sub))
        b.setPadding(0, dp(ctx, 16), 0, 0)
        container.addView(b)
    }
}
