package com.jarvis.pocket.ui

import android.app.AlertDialog
import android.content.DialogInterface
import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.view.View
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast
import androidx.appcompat.app.AppCompatActivity
import com.jarvis.pocket.R
import com.jarvis.pocket.data.AnalysisRecord
import com.jarvis.pocket.data.Db
import com.jarvis.pocket.data.ItemMeta
import com.jarvis.pocket.data.SkillPrefs
import com.jarvis.pocket.net.CancelToken
import com.jarvis.pocket.skill.Engine
import com.jarvis.pocket.skill.Skill
import com.jarvis.pocket.util.AppExecutors
import com.jarvis.pocket.util.ImageSampler
import com.jarvis.pocket.util.NoteSync
import java.io.File
import java.util.concurrent.atomic.AtomicInteger

class CardActivity : AppCompatActivity() {

    companion object {
        private const val COMPARE_ID = "__compare__"
    }

    private lateinit var content: LinearLayout
    private lateinit var btnNote: TextView
    private lateinit var btnFav: TextView
    private lateinit var btnSkill: TextView
    private lateinit var btnCopy: TextView
    private lateinit var btnShare: TextView

    private var currentItemId: Long = -1L
    private var selectedSkillId: String? = null
    private var cachedSnapshot: CardSnapshot? = null
    private val loadSeq = AtomicInteger(0)
    private var activeCancelToken: CancelToken? = null

    private val renderCallbacks = object : CardRenderCallbacks {
        override fun onSelectSkill(skillId: String) {
            selectedSkillId = skillId
            val snap = cachedSnapshot
            if (snap != null) {
                selectedSkillId = CardViewRenderer.renderSnapshot(
                    this@CardActivity, content, snap, selectedSkillId, COMPARE_ID, this
                )
            } else {
                loadAndRender(currentItemId)
            }
        }

        override fun onRetry(skillHint: String?) = retry(currentItemId, skillHint)

        override fun onPickSkill() = pickSkill(currentItemId)

        override fun onOpenUrl(url: String) {
            try {
                startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url)))
            } catch (_: Exception) {
                toast("手机上没找到能打开这个链接的浏览器")
            }
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_card)
        content = findViewById(R.id.content)
        // Android 15 强制边到边后使用 WindowInsetsCompat 适配状态栏 / 导航栏 / 小窗边距
        findViewById<View>(R.id.cardRoot).applySystemBarsPadding()

        val demo = intent.getBooleanExtra("demo", false)
        currentItemId = intent.getLongExtra("itemId", -1L)
        val db = Db.get(this)
        btnNote = findViewById(R.id.btnNote)
        btnFav = findViewById(R.id.btnFav)
        btnSkill = findViewById(R.id.btnSkill)
        btnCopy = findViewById(R.id.btnCopy)
        btnShare = findViewById(R.id.btnShare)
        findViewById<View>(R.id.btnBack).setOnClickListener { finish() }

        if (demo) {
            btnFav.visibility = View.GONE
            btnSkill.visibility = View.GONE
            btnCopy.setOnClickListener { CardExportHelper.copyText(this, ExampleCard.TITLE + "\n\n" + ExampleCard.TEXT) }
            btnNote.setOnClickListener {
                val md = NoteSync.formatCardMarkdown(
                    ItemMeta("", ExampleCard.SOURCE, ExampleCard.TITLE, "", ExampleCard.TEXT, "demo", ""),
                    ExampleCard.card(),
                    "认知解剖"
                )
                CardExportHelper.copyText(this, md)
                toast("已复制示例卡片为 Markdown 笔记")
            }
            btnShare.setOnClickListener { CardExportHelper.shareLongImage(this, content, null, -1L) }
            CardViewRenderer.renderDemo(this, content)
            return
        }

        btnFav.text = "☆"
        btnFav.setOnClickListener { toggleFav(db, currentItemId) }
        btnNote.setOnClickListener { CardExportHelper.pushNote(this, db, currentItemId, selectedSkillId, COMPARE_ID) }
        btnSkill.setOnClickListener { pickSkill(currentItemId) }
        btnCopy.setOnClickListener { CardExportHelper.copyFullAsync(this, db, currentItemId) }
        btnShare.setOnClickListener { CardExportHelper.shareLongImage(this, content, db, currentItemId) }

        loadAndRender(currentItemId)
    }

    override fun onDestroy() {
        activeCancelToken?.cancel()
        activeCancelToken = null
        super.onDestroy()
    }

    private fun loadAndRender(itemId: Long) {
        val seq = loadSeq.incrementAndGet()
        val db = Db.get(this)
        AppExecutors.io.execute {
            val isFav = db.isFav(itemId)
            val meta = db.itemMeta(itemId)
            val mediaPath = meta?.mediaPath.orEmpty().ifBlank { db.itemMedia(itemId) }
            val mediaBmp = if (mediaPath.isNotBlank()) ImageSampler.decodeSampled(File(mediaPath), 1600) else null

            val allRaw = db.allAnalyses(itemId)
            val distinct = LinkedHashMap<String, AnalysisRecord>()
            for (r in allRaw) {
                val key = r.skillId.ifBlank { "default_${r.id}" }
                if (!distinct.containsKey(key)) distinct[key] = r
            }
            val skillsMap = Engine.loadSkills(this).associateBy { it.id }
            val snap = CardSnapshot(
                itemId = itemId,
                isFav = isFav,
                meta = meta,
                analyses = distinct.values.toList(),
                skillsMap = skillsMap,
                mediaBitmap = mediaBmp
            )
            runOnUiThread {
                if (isFinishing || isDestroyed || seq != loadSeq.get()) return@runOnUiThread
                cachedSnapshot = snap
                btnFav.text = if (snap.isFav) "★" else "☆"
                selectedSkillId = CardViewRenderer.renderSnapshot(
                    this, content, snap, selectedSkillId, COMPARE_ID, renderCallbacks
                )
            }
        }
    }

    private fun toggleFav(db: Db, itemId: Long) {
        val cur = cachedSnapshot?.isFav ?: (btnFav.text == "★")
        val now = !cur
        cachedSnapshot = cachedSnapshot?.copy(isFav = now)
        btnFav.text = if (now) "★" else "☆"
        AppExecutors.io.execute { db.setFav(itemId, now) }
        toast(if (now) "已收藏，首页「收藏」里能找到" else "已取消收藏")
    }

    private fun retry(itemId: Long, skillHint: String? = null) {
        val snap = cachedSnapshot
        val sid = skillHint ?: snap?.analyses?.firstOrNull()?.skillId?.takeIf { it != "none" && it != "dedupe" }
        val skill = snap?.skillsMap?.get(sid) ?: Engine.loadSkills(this).firstOrNull { it.id == sid }
        if (skill != null) {
            runReanalyze(itemId, skill)
        } else {
            runReanalyze(itemId, null)
        }
    }

    /** 换技能重评：结果挂回同一条目，历史不会多一条。 */
    private fun pickSkill(itemId: Long) {
        val skills = Engine.loadSkills(this)
        if (skills.isEmpty()) {
            toast("还没有技能，去「技能库」建一个")
            return
        }
        val last = SkillPrefs.lastSkill(this)
        val labels = skills.map { s ->
            s.emoji + " " + s.name +
                (if (s.enabled) " · 当前默认" else "") +
                (if (s.id == last) " · 上次用的" else "")
        }.toTypedArray()
        AlertDialog.Builder(this)
            .setTitle("用哪个技能重评？")
            .setItems(labels) { _, i -> runReanalyze(itemId, skills[i]) }
            .setNegativeButton("算了", null)
            .show()
    }

    private fun runReanalyze(itemId: Long, skill: Skill?) {
        activeCancelToken?.cancel()
        val token = CancelToken()
        activeCancelToken = token

        val titleMsg = if (skill != null) "正在用「${skill.name}」重评…" else "正在重试分析…"
        val dlg = AlertDialog.Builder(this)
            .setMessage(titleMsg)
            .setCancelable(false)
            .setNegativeButton("取消") { _: DialogInterface, _: Int ->
                token.cancel()
                toast("正在取消…")
            }
            .create()
        dlg.show()

        AppExecutors.net.execute {
            var cancelled = false
            val msg = try {
                val r = Engine.reanalyze(this, itemId, skill?.id, cancelToken = token)
                if (token.isCancelled || r.error == "已取消") {
                    cancelled = true
                    "已取消分析"
                } else {
                    selectedSkillId = skill?.id ?: r.skillId
                    if (r.error.isNullOrBlank()) {
                        if (r.total >= 0) "评完了：" + r.total + " 分 · " + r.grade
                        else if (skill != null) "评完了：" + r.grade
                        else "还没评出分数：" + r.oneLine
                    } else {
                        "没评成：" + Engine.humanError(r.error, true)
                    }
                }
            } catch (e: Exception) {
                if (token.isCancelled) {
                    cancelled = true
                    "已取消分析"
                } else {
                    "没评成：" + Engine.humanError(e.message ?: "", true)
                }
            }
            runOnUiThread {
                if (activeCancelToken === token) activeCancelToken = null
                runCatching { dlg.dismiss() }
                if (isFinishing || isDestroyed) return@runOnUiThread
                Toast.makeText(this, msg, if (cancelled) Toast.LENGTH_SHORT else Toast.LENGTH_LONG).show()
                if (!cancelled) {
                    loadAndRender(itemId)
                }
            }
        }
    }

    private fun toast(msg: String) {
        Toast.makeText(this, msg, Toast.LENGTH_SHORT).show()
    }
}
