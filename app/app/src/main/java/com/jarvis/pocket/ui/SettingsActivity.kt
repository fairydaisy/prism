package com.jarvis.pocket.ui

import android.content.Intent
import android.graphics.BitmapFactory
import android.graphics.Typeface
import android.net.Uri
import android.os.Bundle
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.Button
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.app.AppCompatActivity
import com.jarvis.pocket.R
import com.jarvis.pocket.capture.ReadService
import com.jarvis.pocket.data.AutoRead
import com.jarvis.pocket.data.Preset
import com.jarvis.pocket.data.Presets
import com.jarvis.pocket.data.Scoring
import com.jarvis.pocket.data.Settings
import com.jarvis.pocket.data.Vision
import com.jarvis.pocket.pet.PetService
import com.jarvis.pocket.skill.SkillStore
import com.jarvis.pocket.util.Logx
import com.jarvis.pocket.util.NoteSync
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * 设置页主视图：多条模型配置、桌宠与读屏、技能库与雷达入口、高级设置、配置备份与诊断。
 * 具体弹窗与导入导出逻辑由 [SettingsDialogs] 与 [ConfigBackup] 承担。
 */
class SettingsActivity : AppCompatActivity() {

    private lateinit var box: LinearLayout
    private var pendingIncludeSecrets = false

    private val exportJson =
        registerForActivityResult(ActivityResultContracts.CreateDocument("application/json")) { uri ->
            if (uri != null) ConfigBackup.writeConfig(this, uri, pendingIncludeSecrets)
        }

    private val importJson =
        registerForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
            if (uri != null) ConfigBackup.confirmImport(this, uri) { render() }
        }

    private val exportMd =
        registerForActivityResult(ActivityResultContracts.CreateDocument("text/markdown")) { uri ->
            if (uri != null) ConfigBackup.writeMarkdown(this, uri)
        }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(getColor(R.color.bg))
            applySystemBarsPadding(
                extraLeft = dp(16),
                extraTop = dp(18),
                extraRight = dp(16),
                extraBottom = dp(12)
            )
        }

        val head = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        head.addView(TextView(this).apply {
            text = "‹"
            contentDescription = "返回"
            textSize = 22f
            setTextColor(getColor(R.color.ink))
            setPadding(dp(4), 0, dp(14), 0)
            setOnClickListener { finish() }
        })
        head.addView(TextView(this).apply {
            text = "设置"
            textSize = 22f
            setTypeface(null, Typeface.BOLD)
            setTextColor(getColor(R.color.ink))
        })
        root.addView(head)

        box = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        val sv = ScrollView(this).apply { addView(box) }
        root.addView(sv, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f))
        setContentView(root)
        render()
    }

    override fun onResume() {
        super.onResume()
        render()
    }

    private fun render() {
        box.removeAllViews()

        val sReady = Settings.get(this).ready
        val sA11y = ReadService.isEnabled(this)
        val sOverlay = PetService.canOverlay(this)
        val sAuto = AutoRead.enabled(this)
        val ver = try {
            packageManager.getPackageInfo(packageName, 0).versionName.orEmpty()
        } catch (_: Exception) {
            ""
        }

        box.addView(
            TextView(this).apply {
                text = "模型 Key " + (if (sReady) "✅" else "⬜") +
                    "　读屏 " + (if (sA11y) "✅" else "⬜") +
                    "　桌宠 " + (if (sOverlay) "✅" else "⬜")
                textSize = 12f
                setTextColor(if (sReady && sA11y && sOverlay) getColor(R.color.good) else getColor(R.color.sub))
                setPadding(dp(4), dp(8), 0, dp(6))
            },
            gap(6)
        )

        // 模型配置
        box.addView(section("模型配置"))
        val curId = Presets.currentId(this)
        val configured = Presets.list(this).filter { Presets.isConfigured(it) }
        if (configured.isEmpty()) {
            box.addView(TextView(this).apply {
                text = "还没配置模型。点下面「新增一条配置」，从模板里挑一个填上 Key。"
                textSize = 13f
                setTextColor(getColor(R.color.sub))
                setPadding(dp(4), 0, 0, dp(8))
            })
        }
        for (p in configured) box.addView(presetRow(p, p.id == curId))
        box.addView(button("＋ 新增一条配置") { SettingsDialogs.chooseTemplate(this) { render() } })

        // 桌宠与读屏
        box.addView(section("桌宠与读屏"))
        val petOn = PetService.instance != null
        box.addView(
            entryRowIcon(
                petIcon(),
                if (petOn) "桌宠：在屏幕上（点我收起）" else "桌宠：已收起（点我召唤）",
                if (petOn) "单击读屏/剪贴板 · 双击打开 · 长按快捷菜单 · 拖动换位" else "需要悬浮窗权限，没有会跳到系统设置"
            ) {
                if (PetService.instance != null) {
                    PetService.setDismissed(this, true)
                    stopService(Intent(this, PetService::class.java))
                    toast("桌宠已收起，回到首页不会自动复活")
                } else if (!PetService.canOverlay(this)) {
                    toast("先允许「显示在其他应用上层」，桌宠才能出来")
                    try {
                        startActivity(
                            Intent(
                                android.provider.Settings.ACTION_MANAGE_OVERLAY_PERMISSION,
                                Uri.parse("package:$packageName")
                            )
                        )
                    } catch (_: Exception) {
                    }
                    return@entryRowIcon
                } else {
                    PetService.setDismissed(this, false)
                    startService(Intent(this, PetService::class.java))
                    toast("桌宠出来了")
                }
                render()
            }
        )
        box.addView(
            entryRowIcon(
                ImageView(this).apply {
                    setImageResource(R.drawable.ic_eye)
                    scaleType = ImageView.ScaleType.FIT_CENTER
                    setPadding(dp(7), dp(7), dp(7), dp(7))
                },
                if (sA11y) "读屏服务：已开（点我去系统设置）" else "读屏服务：未开（点我去开启）",
                "只读白名单内容页，微信绝不读聊天窗口"
            ) { ReadService.openSettings(this) }
        )
        box.addView(
            entryRow(
                "👀",
                if (sAuto) "进入 App 自动读：开（点我关掉）" else "进入 App 自动读：关（默认，点我打开）",
                "默认关闭以省 token；打开后切入小红书/知乎自动读一次"
            ) {
                AutoRead.setEnabled(this, !sAuto)
                render()
                toast(if (sAuto) "已关闭自动读，仍可点桌宠手动读" else "已打开：进入小红书/知乎自动读一次（不读微信聊天）")
            }
        )

        // 更多入口
        box.addView(section("更多"))
        val skillCount = SkillStore.all(this).size
        box.addView(
            entryRow("🧠", "技能库", "共 $skillCount 个技能（含自定义与广场导入），点卡片改文字") {
                startActivity(Intent(this, SkillsActivity::class.java))
            }
        )
        box.addView(
            entryRow("📊", "认知雷达", "本周/30天/全部统计、来源质量雷达与信源榜") {
                startActivity(Intent(this, ReportActivity::class.java))
            }
        )
        val nc = NoteSync.get(this)
        box.addView(
            entryRow(
                "📝",
                "笔记库联动",
                if (nc.ready) "已连：${NoteSync.modeLabel(nc.mode)}" + if (nc.autoHigh) " · 高营养自动推" else ""
                else "未配置（支持 Obsidian / Flomo / Webhook）"
            ) { SettingsDialogs.editNoteSync(this) { render() } }
        )

        // 高级设置
        box.addView(section("高级设置"))
        val vc = Vision.get(this)
        val visionDesc = when {
            vc.reuseMain && vc.ready -> "复用主模型：${vc.model}"
            vc.reuseMain -> "已开启复用主模型（请先配好主模型 Key）"
            vc.ready -> "已配：${vc.model}"
            else -> "未配（默认使用本地免费离线 OCR）"
        }
        box.addView(
            entryRow(
                "👁",
                "看图模型",
                visionDesc
            ) { SettingsDialogs.editVision(this) { render() } }
        )
        val hasParse = Settings.parseEndpoint(this).isNotBlank() ||
            Settings.zhihuCookie(this).isNotBlank() || Settings.xhsCookie(this).isNotBlank()
        box.addView(
            entryRow(
                "🔗",
                "链接解析与 Cookie",
                if (hasParse) "已配置远程服务或站点 Cookie" else "可选：填远程解析地址或知乎/小红书 Cookie"
            ) { SettingsDialogs.editParse(this) { render() } }
        )
        val sc = Scoring.get(this)
        box.addView(
            entryRow(
                "⚖️",
                "评分权重与分数线",
                "高营养 ≥${sc.tHigh} / 正餐 ≥${sc.tMid} / 快餐 ≥${sc.tLow} · 权重 ${sc.wA}/${sc.wB}/${sc.wC}/${sc.wD}/${sc.wE}"
            ) { SettingsDialogs.editScoring(this) { render() } }
        )

        // 配置备份
        box.addView(section("配置备份"))
        box.addView(
            entryRow("⬇", "导出配置", "存成 dafeiyu-config.json（可不带密钥）") {
                ConfigBackup.askExport(this) { inc ->
                    pendingIncludeSecrets = inc
                    exportJson.launch("dafeiyu-config.json")
                }
            }
        )
        box.addView(
            entryRow("⬆", "导入配置", "从 dafeiyu-config.json 还原") {
                importJson.launch(arrayOf("*/*"))
            }
        )
        box.addView(
            entryRow("📝", "导出全部历史", "Markdown，按天分组") {
                val name = "大肥鱼-历史-" + SimpleDateFormat("yyyyMMdd", Locale.CHINA).format(Date()) + ".md"
                exportMd.launch(name)
            }
        )

        // 诊断
        box.addView(section("诊断"))
        box.addView(
            entryRow("🩺", "查看最近日志", "出问题时截图给我") {
                AlertDialog.Builder(this)
                    .setTitle("最近日志")
                    .setMessage(Logx.tail(120).ifBlank { "还没有日志。" })
                    .setPositiveButton("知道了", null)
                    .setNeutralButton("清空") { _, _ -> Logx.clear() }
                    .show()
            }
        )
        box.addView(TextView(this).apply {
            text = "大肥鱼 v$ver · 评分针对思维质量，不判断事实真伪"
            textSize = 11f
            setTextColor(getColor(R.color.sub))
            gravity = Gravity.CENTER
            setPadding(0, dp(20), 0, dp(4))
        })
    }

    private fun presetRow(p: Preset, active: Boolean): View {
        val v = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundResource(R.drawable.bg_card)
            setPadding(dp(14), dp(12), dp(14), dp(12))
            layoutParams = gap(8)
        }
        val head = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL }
        head.addView(
            TextView(this).apply {
                text = p.name
                textSize = 16f
                setTypeface(null, Typeface.BOLD)
                setTextColor(getColor(R.color.ink))
            },
            LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
        )
        if (active) head.addView(chip("在用"))
        head.addView(
            chip("编辑").apply {
                setTextColor(getColor(R.color.sub))
                layoutParams = LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.WRAP_CONTENT,
                    ViewGroup.LayoutParams.WRAP_CONTENT
                ).also { it.leftMargin = dp(6) }
                setOnClickListener { SettingsDialogs.editPreset(this@SettingsActivity, p) { render() } }
            }
        )
        v.addView(head)
        v.addView(TextView(this).apply {
            text = "${p.model} · ${p.baseUrl}"
            textSize = 12f
            setTextColor(getColor(R.color.sub))
            setPadding(0, dp(4), 0, 0)
        })
        v.addView(TextView(this).apply {
            text = "Key：" + mask(p.apiKey)
            textSize = 12f
            setTextColor(getColor(R.color.sub))
            setPadding(0, dp(2), 0, 0)
        })
        v.setOnClickListener {
            Presets.setCurrent(this, p.id)
            render()
            toast("切到「${p.name}」")
        }
        v.setOnLongClickListener {
            AlertDialog.Builder(this)
                .setTitle("「${p.name}」")
                .setItems(arrayOf("修改这条配置", "删除这条配置")) { _, which ->
                    if (which == 0) {
                        SettingsDialogs.editPreset(this, p) { render() }
                    } else {
                        AlertDialog.Builder(this)
                            .setTitle("删除「${p.name}」？")
                            .setMessage("只是从列表里去掉，不会影响别的东西。")
                            .setPositiveButton("删除") { _, _ ->
                                if (!Presets.remove(this, p.id)) toast("至少留一条配置")
                                render()
                            }
                            .setNegativeButton("算了", null)
                            .show()
                    }
                }
                .show()
            true
        }
        return v
    }

    private fun entryRow(icon: String, title: String, desc: String, onClick: () -> Unit): View {
        return entryRowIcon(
            TextView(this).apply {
                text = icon
                textSize = 20f
                gravity = Gravity.CENTER
            },
            title, desc, onClick
        )
    }

    private fun entryRowIcon(iconView: View, title: String, desc: String, onClick: () -> Unit): View {
        val v = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setBackgroundResource(R.drawable.bg_card)
            setPadding(dp(14), dp(12), dp(14), dp(12))
            layoutParams = gap(8)
            isClickable = true
            setOnClickListener { onClick() }
        }
        iconView.layoutParams = LinearLayout.LayoutParams(dp(38), dp(38))
        v.addView(iconView)
        val col = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(8), 0, 0, 0)
            layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
        }
        col.addView(TextView(this).apply {
            text = title
            textSize = 15f
            setTextColor(getColor(R.color.ink))
        })
        if (desc.isNotBlank()) {
            col.addView(TextView(this).apply {
                text = desc
                textSize = 12f
                setTextColor(getColor(R.color.sub))
                setPadding(0, dp(2), 0, 0)
            })
        }
        v.addView(col)
        v.addView(TextView(this).apply {
            text = "›"
            textSize = 20f
            setTextColor(getColor(R.color.sub))
        })
        return v
    }

    private fun petIcon(): View {
        val iv = ImageView(this)
        try {
            assets.open("pet/base.png").use { iv.setImageBitmap(BitmapFactory.decodeStream(it)) }
        } catch (_: Exception) {
        }
        iv.scaleType = ImageView.ScaleType.CENTER_CROP
        iv.setBackgroundResource(R.drawable.bg_circle_accent)
        iv.clipToOutline = true
        return iv
    }

    private fun dp(v: Int): Int = (v * resources.displayMetrics.density).toInt()

    private fun gap(bottom: Int) = LinearLayout.LayoutParams(
        ViewGroup.LayoutParams.MATCH_PARENT,
        ViewGroup.LayoutParams.WRAP_CONTENT
    ).also { it.bottomMargin = dp(bottom) }

    private fun section(t: String): TextView = TextView(this).apply {
        text = t
        textSize = 13f
        setTypeface(null, Typeface.BOLD)
        setTextColor(getColor(R.color.sub))
        setPadding(dp(4), dp(16), dp(4), dp(6))
    }

    private fun chip(t: String): TextView = TextView(this).apply {
        text = t
        textSize = 11f
        setTextColor(getColor(R.color.accent))
        setBackgroundResource(R.drawable.bg_chip)
        setPadding(dp(8), dp(3), dp(8), dp(3))
    }

    private fun button(t: String, onClick: () -> Unit): Button = Button(this).apply {
        text = t
        textSize = 14f
        isAllCaps = false
        layoutParams = gap(8)
        backgroundTintList = android.content.res.ColorStateList.valueOf(getColor(R.color.accent))
        setTextColor(getColor(android.R.color.white))
        setOnClickListener { onClick() }
    }

    private fun mask(key: String): String = when {
        key.isBlank() -> "未填（只能本地粗评）"
        key.length <= 8 -> key
        else -> key.take(5) + "…" + key.takeLast(4)
    }

    private fun toast(t: String) {
        Toast.makeText(this, t, Toast.LENGTH_SHORT).show()
    }
}
