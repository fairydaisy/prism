package com.jarvis.pocket.ui

import android.content.Intent
import android.graphics.Typeface
import android.net.Uri
import android.os.Bundle
import android.text.InputType
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.FileProvider
import com.jarvis.pocket.R
import com.jarvis.pocket.skill.GalleryIndex
import com.jarvis.pocket.skill.GalleryItem
import com.jarvis.pocket.skill.Skill
import com.jarvis.pocket.skill.SkillGallery
import com.jarvis.pocket.skill.SkillStore
import com.jarvis.pocket.skill.SkillText
import com.jarvis.pocket.util.AppExecutors
import com.jarvis.pocket.util.Media
import java.io.File

/**
 * 技能库：每个技能一张卡片，点开是纯文本（人类可读），保存即生效。
 * 不需要用户写 JSON；需要看结构时点「看 JSON」。
 */
class SkillsActivity : AppCompatActivity() {

    private lateinit var box: LinearLayout

    private val REQ_EXPORT = 201
    private val REQ_IMPORT = 202
    private var exporting: Skill? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(getColor(R.color.bg))
            applySystemBarsPadding(
                extraLeft = dp(16),
                extraTop = dp(10),
                extraRight = dp(16),
                extraBottom = dp(12)
            )
        }
        val head = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL }
        head.addView(
            TextView(this).apply {
                text = "←"
                contentDescription = "返回"
                textSize = 22f
                setTextColor(getColor(R.color.ink))
                setPadding(dp(4), 0, dp(14), 0)
                setOnClickListener { finish() }
            }
        )
        head.addView(
            TextView(this).apply {
                text = "技能库"
                textSize = 22f
                setTypeface(null, Typeface.BOLD)
                setTextColor(getColor(R.color.ink))
            },
            LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
        )
        head.addView(
            TextView(this).apply {
                text = "🌐 广场"
                textSize = 14f
                setTextColor(getColor(R.color.accent))
                setPadding(dp(8), dp(4), dp(4), dp(4))
                setOnClickListener { openGallery() }
            }
        )
        head.addView(
            TextView(this).apply {
                text = "＋ 新建"
                textSize = 14f
                setTextColor(getColor(R.color.accent))
                setPadding(dp(8), dp(4), dp(4), dp(4))
                setOnClickListener { create() }
            }
        )
        head.addView(
            TextView(this).apply {
                text = "⇩ 导入"
                textSize = 14f
                setTextColor(getColor(R.color.accent))
                setPadding(dp(8), dp(4), dp(4), dp(4))
                setOnClickListener { pickSkillFile() }
            }
        )
        root.addView(head)

        root.addView(
            TextView(this).apply {
                text = "点卡片改文字，长按可分享 / 导出 / 删除。当前启用 1 个默认技能；手动喂入或卡片重评可随时任选其它技能。"
                textSize = 12f
                setTextColor(getColor(R.color.sub))
                setPadding(dp(4), dp(6), dp(4), dp(8))
            }
        )

        box = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        val sv = ScrollView(this)
        sv.addView(box)
        root.addView(sv, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f))
        setContentView(root)
        render()
    }

    private fun render() {
        box.removeAllViews()
        val list = SkillStore.all(this)
        if (list.isEmpty()) {
            box.addView(
                TextView(this).apply {
                    text = "一个技能都没有了。点右上「＋ 新建」造一个。"
                    textSize = 13f
                    setTextColor(getColor(R.color.sub))
                    setPadding(dp(8), dp(24), dp(8), 0)
                }
            )
            return
        }
        for (s in list) box.addView(card(s))
    }

    /** 当前启用的技能数（可排除某个 id，用于「保存/删除之后还剩几个」）。 */
    private fun enabledCount(excludeId: String? = null): Int =
        SkillStore.all(this).count { it.enabled && it.id != excludeId }

    /** 切换当前使用的默认技能（单选：启用并同步设为默认，停用其余，彻底消除启用与默认概念冲突）。 */
    private fun activate(s: Skill) {
        if (s.enabled && com.jarvis.pocket.data.SkillPrefs.defaultSkill(this) == s.id) {
            toast("「${s.name}」已经是当前默认技能")
            return
        }
        SkillStore.all(this).filter { it.enabled && it.id != s.id }
            .forEach { SkillStore.write(this, it.copy(enabled = false)) }
        if (!s.enabled) SkillStore.write(this, s.copy(enabled = true))
        com.jarvis.pocket.data.SkillPrefs.setDefaultSkill(this, s.id)
        render()
        toast("已切换到「${s.name}」")
    }

    private fun card(s: Skill): View {
        val v = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundResource(R.drawable.bg_card)
            setPadding(dp(14), dp(12), dp(14), dp(12))
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
            ).also { it.bottomMargin = dp(8) }
        }
        val head = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL }
        head.addView(
            TextView(this).apply {
                text = "${s.emoji}  ${s.name}"
                textSize = 16f
                setTypeface(null, Typeface.BOLD)
                setTextColor(getColor(R.color.ink))
            },
            LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
        )
        val isActive = s.enabled
        head.addView(
            TextView(this).apply {
                text = if (isActive) "✓ 当前使用" else "设为当前"
                textSize = 11f
                setTextColor(if (isActive) getColor(R.color.good) else getColor(R.color.accent))
                setBackgroundResource(R.drawable.bg_chip)
                setPadding(dp(10), dp(4), dp(10), dp(4))
                setOnClickListener { activate(s) }
            }
        )
        v.addView(head)
        if (s.desc.isNotBlank()) {
            v.addView(
                TextView(this).apply {
                    text = s.desc
                    textSize = 13f
                    setTextColor(getColor(R.color.sub))
                    setPadding(0, dp(6), 0, 0)
                }
            )
        }
        v.addView(
            TextView(this).apply {
                text = "触发：${s.on.joinToString(", ")} · 最多 ${s.maxChars} 字 · 输出 ${s.outputType}" +
                    if (s.model.isNotBlank()) " · ${s.model}" else ""
                textSize = 11f
                setTextColor(getColor(R.color.sub))
                setPadding(0, dp(6), 0, 0)
            }
        )
        v.setOnClickListener { edit(s) }
        if (!s.enabled) v.alpha = 0.55f
        v.setOnLongClickListener {
            // 守卫①：最后一个启用的技能不许删
            if (s.enabled && enabledCount(excludeId = s.id) == 0) {
                toast("至少留一个技能启用，不能删最后一个")
                return@setOnLongClickListener true
            }
            AlertDialog.Builder(this)
                .setTitle("「${s.name}」")
                .setItems(arrayOf(".skill 分享给朋友", ".skill 导出到文件", "删除这个技能")) { _, i ->
                    when (i) {
                        0 -> shareSkill(s)
                        1 -> exportSkillFile(s)
                        else -> AlertDialog.Builder(this)
                            .setTitle("删掉「${s.name}」？")
                            .setMessage("删了就没了，要恢复只能重新写。")
                            .setPositiveButton("删除") { _, _ ->
                                SkillStore.delete(this, s.id)
                                render()
                                toast("删了")
                            }
                            .setNegativeButton("算了", null)
                            .show()
                    }
                }
                .setNegativeButton("算了", null)
                .show()
            true
        }
        return v
    }

    // ---------- 单个技能：导出 / 分享 / 导入 ----------

    private fun skillFileName(s: Skill): String {
        val base = s.name.replace(Regex("[\\\\/:*?\"<>|\\s]+"), "_").ifBlank { "skill" }
        return base.take(40) + ".skill"
    }

    private fun writeSkillToCache(s: Skill): File {
        val dir = File(cacheDir, "share").apply { mkdirs() }
        val f = File(dir, skillFileName(s))
        f.writeText(SkillText.toText(s), Charsets.UTF_8)
        return f
    }

    /** 走系统分享面板，对方收到的是一个 .skill 文件（可再导入）。 */
    private fun shareSkill(s: Skill) {
        try {
            val f = writeSkillToCache(s)
            val uri = FileProvider.getUriForFile(this, packageName + ".fileprovider", f)
            val i = Intent(Intent.ACTION_SEND).apply {
                type = "application/octet-stream"
                putExtra(Intent.EXTRA_STREAM, uri)
                putExtra(Intent.EXTRA_SUBJECT, "大肥鱼裁判人格：" + s.name)
                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            }
            startActivity(Intent.createChooser(i, "把「${s.name}」发给谁"))
        } catch (e: Exception) {
            toast("分享失败：" + (e.message ?: "").take(30))
        }
    }

    private fun exportSkillFile(s: Skill) {
        exporting = s
        try {
            startActivityForResult(
                Intent(Intent.ACTION_CREATE_DOCUMENT).apply {
                    addCategory(Intent.CATEGORY_OPENABLE)
                    type = "application/octet-stream"
                    putExtra(Intent.EXTRA_TITLE, skillFileName(s))
                },
                REQ_EXPORT
            )
        } catch (e: Exception) {
            toast("这台手机没有文件创建器")
        }
    }

    private fun pickSkillFile() {
        try {
            startActivityForResult(
                Intent(Intent.ACTION_OPEN_DOCUMENT).apply {
                    addCategory(Intent.CATEGORY_OPENABLE)
                    type = "*/*"
                },
                REQ_IMPORT
            )
        } catch (e: Exception) {
            toast("这台手机没有文件选择器")
        }
    }

    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        super.onActivityResult(requestCode, resultCode, data)
        if (resultCode != RESULT_OK) return
        val uri: Uri = data?.data ?: return
        when (requestCode) {
            REQ_EXPORT -> {
                val s = exporting ?: return
                AppExecutors.io.execute {
                    val ok = try {
                        contentResolver.openOutputStream(uri)?.use { out ->
                            out.write(SkillText.toText(s).toByteArray(Charsets.UTF_8))
                        } != null
                    } catch (_: Exception) {
                        false
                    }
                    runOnUiThread { toast(if (ok) "导出了「${s.name}」" else "导出失败") }
                }
            }

            REQ_IMPORT -> {
                AppExecutors.io.execute {
                    val bytes = Media.readSmall(this, uri)
                    val text = bytes?.let { String(it, Charsets.UTF_8).removePrefix("\uFEFF") }
                    var parsed = if (text.isNullOrBlank()) null else SkillText.parse(text, SkillStore.newId())
                    if (parsed == null) {
                        runOnUiThread { toast("这不像是 .skill 文件（要「名称:」那几行）") }
                        return@execute
                    }
                    val names = SkillStore.all(this).map { it.name }
                    if (names.contains(parsed.name)) parsed = parsed.copy(name = parsed.name + " 副本")
                    if (!parsed.enabled && enabledCount() == 0) parsed = parsed.copy(enabled = true)
                    SkillStore.write(this, parsed)
                    runOnUiThread {
                        render()
                        toast("导入了「${parsed.name}」" + if (parsed.enabled) "" else "（停用状态）")
                    }
                }
            }
        }
    }

    private fun create() {
        val id = SkillStore.newId()
        val s = SkillText.parse(SkillText.template(), id) ?: run {
            toast("模板坏了，稍后再试")
            return
        }
        edit(s, isNew = true)
    }

    private fun edit(s: Skill, isNew: Boolean = false) {
        val ed = EditText(this).apply {
            setText(SkillText.toText(s))
            textSize = 12f
            typeface = Typeface.MONOSPACE
            gravity = Gravity.TOP or Gravity.START
            setPadding(dp(12), dp(12), dp(12), dp(12))
            inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_MULTI_LINE
            minLines = 18
        }
        val sv = ScrollView(this).apply { addView(ed) }

        val dlg = AlertDialog.Builder(this)
            .setTitle(if (isNew) "新建技能" else s.name)
            .setView(sv)
            .setPositiveButton("保存", null)
            .setNeutralButton("看 JSON", null)
            .setNegativeButton("取消", null)
            .create()

        dlg.setOnShowListener {
            dlg.getButton(AlertDialog.BUTTON_NEUTRAL).setOnClickListener {
                val parsed = SkillText.parse(ed.text.toString(), s.id)
                if (parsed == null) {
                    toast("解析不了：至少要有「名称: 某某」这一行")
                    return@setOnClickListener
                }
                AlertDialog.Builder(this)
                    .setTitle("它等价的 JSON")
                    .setMessage(SkillText.toJson(parsed))
                    .setPositiveButton("知道了", null)
                    .show()
            }
            dlg.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener {
                val parsed = SkillText.parse(ed.text.toString(), s.id)
                if (parsed == null) {
                    toast("解析失败：检查「名称:」这一行")
                    return@setOnClickListener
                }
                // 守卫①：正文里写了「启用: 否」也不能把最后一个启用的技能关掉
                val keep = if (!parsed.enabled && enabledCount(excludeId = parsed.id) == 0) {
                    toast("至少留一个技能启用，已自动保持启用")
                    parsed.copy(enabled = true)
                } else {
                    parsed
                }
                SkillStore.write(this, keep)
                dlg.dismiss()
                render()
                toast("已保存「${keep.name}」")
            }
        }
        dlg.show()
        dlg.window?.setLayout(
            (resources.displayMetrics.widthPixels * 0.95).toInt(),
            (resources.displayMetrics.heightPixels * 0.76).toInt()
        )
    }

    private fun openGallery() {
        val dlg = AlertDialog.Builder(this).setMessage("正在打开技能广场…").setCancelable(false).create()
        dlg.show()
        AppExecutors.net.execute {
            val idx = SkillGallery.loadIndex(this)
            runOnUiThread {
                runCatching { dlg.dismiss() }
                if (idx.note.isNotBlank()) toast(idx.note)
                showGalleryList(idx)
            }
        }
    }

    private fun showGalleryList(idx: GalleryIndex) {
        if (idx.items.isEmpty()) {
            toast("广场暂无可用技能")
            return
        }
        val labels = idx.items.map { item ->
            "${item.emoji} ${item.name} — ${item.desc}"
        }.toTypedArray()
        val srcTag = if (idx.fromRemote) "在线广场" else "内置广场（离线可用）"
        AlertDialog.Builder(this)
            .setTitle("技能广场 · $srcTag")
            .setItems(labels) { _, which -> previewGallerySkill(idx.items[which], idx.fromRemote) }
            .setNeutralButton("设置索引地址") { _, _ -> editGalleryUrl() }
            .setNegativeButton("关闭", null)
            .show()
    }

    private fun previewGallerySkill(item: GalleryItem, fromRemote: Boolean) {
        AppExecutors.net.execute {
            val raw = SkillGallery.loadSkillText(this, item, fromRemote)
            runOnUiThread {
                if (raw.isNullOrBlank()) {
                    toast("读取「${item.name}」失败")
                    return@runOnUiThread
                }
                val tv = TextView(this).apply {
                    text = raw
                    textSize = 12f
                    typeface = Typeface.MONOSPACE
                    setTextColor(getColor(R.color.ink))
                    setPadding(dp(16), dp(10), dp(16), dp(10))
                }
                val sv = ScrollView(this).apply { addView(tv) }
                AlertDialog.Builder(this)
                    .setTitle("${item.emoji} ${item.name}")
                    .setView(sv)
                    .setPositiveButton("导入到我的技能库") { _, _ -> importGallerySkill(item, raw) }
                    .setNegativeButton("返回", null)
                    .show()
            }
        }
    }

    private fun importGallerySkill(item: GalleryItem, raw: String) {
        val exists = SkillStore.exists(this, item.id)
        val targetId = if (exists) SkillStore.newId() else item.id
        var parsed = SkillText.parse(raw, targetId)
        if (parsed == null) {
            toast("技能格式解析失败")
            return
        }
        // 新导入的广场技能默认设为停用（不覆盖当前默认裁判），可在「喂一条」或「换技能重评」直接选用
        parsed = parsed.copy(enabled = false)
        if (exists) parsed = parsed.copy(name = parsed.name + "（广场）")
        SkillStore.write(this, parsed)
        render()
        toast("已导入「${parsed.name}」，重评或手动喂入时可直接选用")
    }

    private fun editGalleryUrl() {
        val ed = EditText(this).apply {
            hint = "https://.../skills-gallery/index.json（留空使用内置广场）"
            setText(SkillGallery.customUrl(this@SkillsActivity))
            textSize = 13f
        }
        val box = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(18), dp(10), dp(18), 0)
            addView(ed)
        }
        AlertDialog.Builder(this)
            .setTitle("自定义技能广场索引 URL")
            .setView(box)
            .setPositiveButton("保存并刷新") { _, _ ->
                SkillGallery.setCustomUrl(this, ed.text.toString())
                openGallery()
            }
            .setNegativeButton("取消", null)
            .show()
    }

    private fun dp(v: Int): Int = (v * resources.displayMetrics.density).toInt()

    private fun toast(t: String) {
        Toast.makeText(this, t, Toast.LENGTH_SHORT).show()
    }
}
