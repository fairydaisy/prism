package com.jarvis.pocket.ui

import android.app.Activity
import android.text.InputType
import android.view.View
import android.widget.AdapterView
import android.widget.ArrayAdapter
import android.widget.CheckBox
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.Spinner
import android.widget.TextView
import android.widget.Toast
import androidx.appcompat.app.AlertDialog
import com.jarvis.pocket.R
import com.jarvis.pocket.data.Preset
import com.jarvis.pocket.data.Presets
import com.jarvis.pocket.data.ScoreCfg
import com.jarvis.pocket.data.Scoring
import com.jarvis.pocket.data.Settings
import com.jarvis.pocket.data.Vision
import com.jarvis.pocket.data.VisionCfg
import com.jarvis.pocket.net.Llm
import com.jarvis.pocket.util.AppExecutors
import com.jarvis.pocket.util.NoteCfg
import com.jarvis.pocket.util.NoteSync

/**
 * 设置页各配置弹窗（模型/看图/链接解析/评分规则/笔记库联动）。
 */
object SettingsDialogs {

    private fun dp(act: Activity, v: Int): Int = (v * act.resources.displayMetrics.density).toInt()

    private fun toast(act: Activity, t: String) {
        Toast.makeText(act, t, Toast.LENGTH_SHORT).show()
    }

    private fun field(act: Activity, parent: LinearLayout, label: String, hint: String, value: String): EditText {
        parent.addView(
            TextView(act).apply {
                text = label
                textSize = 12f
                setTextColor(act.getColor(R.color.sub))
                setPadding(0, dp(act, 10), 0, dp(act, 2))
            }
        )
        return EditText(act).apply {
            this.hint = hint
            setText(value)
            textSize = 14f
            setSingleLine(true)
            inputType = InputType.TYPE_CLASS_TEXT
        }.also { parent.addView(it) }
    }

    fun chooseTemplate(act: Activity, onSaved: () -> Unit) {
        val defs = Presets.defaults()
        val labels = defs.map { "${it.name}（${it.model}）" }.toTypedArray() + "自定义（从零开始）"
        AlertDialog.Builder(act)
            .setTitle("选一个模板")
            .setItems(labels) { _, which ->
                if (which < defs.size) {
                    editPreset(act, defs[which].copy(id = Presets.newId()), true, onSaved)
                } else {
                    editPreset(act, null, true, onSaved)
                }
            }
            .setNegativeButton("取消", null)
            .show()
    }

    fun editPreset(act: Activity, p: Preset?, isNew: Boolean = false, onSaved: () -> Unit) {
        val v = LinearLayout(act).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(act, 18), dp(act, 10), dp(act, 18), 0)
        }
        val edName = field(act, v, "名称", "比如 DeepSeek 官方", p?.name ?: "")
        val edBase = field(
            act, v, "接口地址（OpenAI 兼容，一般以 /v1 结尾）",
            "https://api.deepseek.com/v1", p?.baseUrl ?: "https://api.deepseek.com/v1"
        )
        val edKey = field(
            act, v, "API Key（sk- 开头；本机 Ollama 随便填）",
            "sk-xxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxx", p?.apiKey ?: ""
        )
        val edModel = field(act, v, "模型名", "deepseek-chat", p?.model ?: "deepseek-chat")
        val tvRes = TextView(act).apply {
            textSize = 12f
            setTextColor(act.getColor(R.color.sub))
            setPadding(0, dp(act, 10), 0, 0)
        }
        v.addView(tvRes)

        val dlg = AlertDialog.Builder(act)
            .setTitle(if (isNew || p == null) "新增一条模型" else "改「${p.name}」")
            .setView(v)
            .setPositiveButton("保存", null)
            .setNeutralButton("测试连接", null)
            .setNegativeButton("取消", null)
            .create()

        dlg.setOnShowListener {
            dlg.getButton(AlertDialog.BUTTON_NEUTRAL).setOnClickListener {
                testConn(act, tvRes, edBase.text.toString().trim(), edKey.text.toString().trim(), edModel.text.toString().trim())
            }
            dlg.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener {
                val name = edName.text.toString().trim()
                if (name.isBlank()) {
                    toast(act, "给它起个名字，不然列表里分不清")
                    return@setOnClickListener
                }
                val key = edKey.text.toString().trim()
                if ((isNew || p == null) && key.isBlank()) {
                    toast(act, "填上 API Key 才会出现在列表里（本机 Ollama 填 ollama 即可）")
                    return@setOnClickListener
                }
                val np = Preset(
                    id = p?.id ?: Presets.newId(),
                    name = name,
                    baseUrl = edBase.text.toString().trim().ifBlank { "https://api.deepseek.com/v1" },
                    apiKey = key,
                    model = edModel.text.toString().trim().ifBlank { "deepseek-chat" }
                )
                Presets.upsert(act, np)
                if (isNew || p == null) Presets.setCurrent(act, np.id)
                dlg.dismiss()
                onSaved()
                toast(act, "存好了")
            }
        }
        dlg.show()
    }

    private fun testConn(act: Activity, tv: TextView, base: String, key: String, model: String) {
        if (base.isBlank()) {
            tv.text = "接口地址不能空。"
            return
        }
        if (!key.startsWith("sk-") && key != "ollama" && key.isNotBlank()) {
            tv.text = "这不像 API Key（要 sk- 开头）。带横杠的 UUID 是 Tracking ID，不能当密码用。"
            return
        }
        tv.text = "正在连 $base …"
        AppExecutors.net.execute {
            val msg = try {
                val t0 = System.currentTimeMillis()
                val out = Llm.chat(
                    base, key, model.ifBlank { "deepseek-chat" },
                    "你是连通性测试，只输出 JSON。", "输出 {\"ok\":1}", 32, 0.0
                )
                "通了（${System.currentTimeMillis() - t0}ms）\n模型：$model\n返回：${out.take(120)}"
            } catch (e: Exception) {
                "失败：${e.message ?: e.javaClass.simpleName}\n\n常见原因：key 不全 / 地址要带 /v1 / 手机没网"
            }
            act.runOnUiThread { tv.text = msg.take(600) }
        }
    }

    fun editVision(act: Activity, onSaved: () -> Unit) {
        val cur = Vision.raw(act)
        val def = Vision.preset()
        val mainCfg = Settings.get(act)
        val box = LinearLayout(act).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(act, 20), dp(act, 8), dp(act, 20), dp(act, 4))
        }
        val cbReuse = CheckBox(act).apply {
            text = "直接复用当前主模型看图（适合 Qwen-VL / Gemini / GPT-4o）"
            textSize = 13f
            setTextColor(act.getColor(R.color.ink))
            isChecked = cur.reuseMain
            setPadding(0, dp(act, 4), 0, dp(act, 2))
        }
        box.addView(cbReuse)
        box.addView(TextView(act).apply {
            text = if (mainCfg.ready) "当前主模型：${mainCfg.model}（${mainCfg.baseUrl}）"
            else "当前主模型尚未填写 Key"
            textSize = 11f
            setTextColor(act.getColor(R.color.sub))
            setPadding(0, 0, 0, dp(act, 6))
        })

        val fBase = field(act, box, "自定义接口地址", def.baseUrl, cur.baseUrl.ifBlank { def.baseUrl })
        val fKey = field(act, box, "自定义 API Key（要能看图的模型）", "sk-xxxxxxxx", cur.apiKey)
        val fModel = field(act, box, "自定义模型名", def.model, cur.model.ifBlank { def.model })

        fun syncInputs(reuse: Boolean) {
            val enabled = !reuse
            val alpha = if (enabled) 1.0f else 0.45f
            for (ed in listOf(fBase, fKey, fModel)) {
                ed.isEnabled = enabled
                ed.alpha = alpha
            }
        }
        syncInputs(cur.reuseMain)
        cbReuse.setOnCheckedChangeListener { _, checked -> syncInputs(checked) }

        val sv = ScrollView(act).apply { addView(box) }
        AlertDialog.Builder(act)
            .setTitle("看图模型")
            .setView(sv)
            .setPositiveButton("保存") { _, _ ->
                val model = fModel.text.toString().trim().ifBlank { def.model }
                Vision.save(
                    act,
                    VisionCfg(
                        fBase.text.toString().trim().ifBlank { def.baseUrl },
                        fKey.text.toString().trim(),
                        model,
                        reuseMain = cbReuse.isChecked
                    )
                )
                toast(act, "存好了")
                onSaved()
            }
            .setNegativeButton("算了", null)
            .show()
    }

    fun editParse(act: Activity, onSaved: () -> Unit) {
        val box = LinearLayout(act).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(act, 20), dp(act, 8), dp(act, 20), dp(act, 4))
        }
        val f = field(
            act, box,
            "解析服务地址（留空 = 只用本地抓取）",
            "http://192.168.1.8:8787/parse",
            Settings.parseEndpoint(act)
        )
        val fc = field(
            act, box,
            "知乎 Cookie（可选，从浏览器开发者工具复制整段）",
            "z_c0=xxx; d_c0=yyy; _xsrf=zzz",
            Settings.zhihuCookie(act)
        )
        val fx = field(
            act, box,
            "小红书 Cookie（可选，同上）",
            "web_session=xxx; a1=yyy; webId=zzz",
            Settings.xhsCookie(act)
        )
        AlertDialog.Builder(act)
            .setTitle("链接解析")
            .setView(box)
            .setNegativeButton("算了", null)
            .setPositiveButton("保存") { _, _ ->
                Settings.setParseEndpoint(act, f.text.toString().trim())
                Settings.setZhihuCookie(act, fc.text.toString().trim())
                Settings.setXhsCookie(act, fx.text.toString().trim())
                toast(act, "存好了")
                onSaved()
            }
            .show()
    }

    fun editScoring(act: Activity, onSaved: () -> Unit) {
        val cur = Scoring.get(act)
        val box = LinearLayout(act).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(act, 20), dp(act, 8), dp(act, 20), dp(act, 4))
        }
        box.addView(TextView(act).apply {
            text = Scoring.formula(cur)
            textSize = 12f
            setTextColor(act.getColor(R.color.accent))
            setPadding(0, dp(act, 4), 0, dp(act, 6))
        })
        fun numField(label: String, value: Int): EditText {
            return field(act, box, label, value.toString(), value.toString()).apply {
                inputType = InputType.TYPE_CLASS_NUMBER
            }
        }
        val fa = numField("A 论证结构权重（%）", cur.wA)
        val fb = numField("B 证据质地权重（%）", cur.wB)
        val fc = numField("C 推理洁净权重（%）", cur.wC)
        val fd = numField("D 信息密度权重（%）", cur.wD)
        val fe = numField("E 认知层级权重（%）", cur.wE)
        val fPen = numField("每个红旗扣分", cur.flagPenalty)
        val fCap = numField("红旗最多计入个数", cur.flagCap)
        val fHigh = numField("高营养分数线（≥）", cur.tHigh)
        val fMid = numField("正餐分数线（≥）", cur.tMid)
        val fLow = numField("快餐分数线（≥）", cur.tLow)

        val sv = ScrollView(act).apply { addView(box) }
        val dlg = AlertDialog.Builder(act)
            .setTitle("评分权重与分数线")
            .setView(sv)
            .setPositiveButton("保存", null)
            .setNeutralButton("恢复默认") { _, _ ->
                Scoring.reset(act)
                toast(act, "已恢复默认评分规则")
                onSaved()
            }
            .setNegativeButton("算了", null)
            .create()
        dlg.setOnShowListener {
            dlg.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener {
                fun v(ed: EditText, def: Int) = ed.text.toString().trim().toIntOrNull() ?: def
                val cfg = ScoreCfg(
                    wA = v(fa, cur.wA).coerceIn(0, 100),
                    wB = v(fb, cur.wB).coerceIn(0, 100),
                    wC = v(fc, cur.wC).coerceIn(0, 100),
                    wD = v(fd, cur.wD).coerceIn(0, 100),
                    wE = v(fe, cur.wE).coerceIn(0, 100),
                    flagPenalty = v(fPen, cur.flagPenalty).coerceIn(0, 20),
                    flagCap = v(fCap, cur.flagCap).coerceIn(0, 8),
                    tHigh = v(fHigh, cur.tHigh).coerceIn(1, 100),
                    tMid = v(fMid, cur.tMid).coerceIn(1, 99),
                    tLow = v(fLow, cur.tLow).coerceIn(1, 98)
                )
                if (Scoring.weightSum(cfg) != 100) {
                    toast(act, "五项权重加起来要等于 100（现在是 ${Scoring.weightSum(cfg)}）")
                    return@setOnClickListener
                }
                if (!(cfg.tHigh > cfg.tMid && cfg.tMid > cfg.tLow)) {
                    toast(act, "分数线需要满足：高营养 > 正餐 > 快餐")
                    return@setOnClickListener
                }
                Scoring.save(act, cfg)
                dlg.dismiss()
                toast(act, "评分规则已更新")
                onSaved()
            }
        }
        dlg.show()
    }

    fun editNoteSync(act: Activity, onSaved: () -> Unit) {
        val cur = NoteSync.get(act)
        val modes = listOf(
            NoteSync.NONE to "关闭",
            NoteSync.OBSIDIAN to "Obsidian（URI 一键新建）",
            NoteSync.FLOMO to "Flomo（官方 API）",
            NoteSync.WEBHOOK to "通用 Webhook（Memos / Blinko / n8n）"
        )
        var selMode = cur.mode

        val box = LinearLayout(act).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(act, 20), dp(act, 8), dp(act, 20), dp(act, 4))
        }
        val spinner = Spinner(act).apply {
            adapter = ArrayAdapter(act, android.R.layout.simple_spinner_dropdown_item, modes.map { it.second })
            setSelection(modes.indexOfFirst { it.first == cur.mode }.coerceAtLeast(0))
        }
        box.addView(TextView(act).apply {
            text = "联动方式"
            textSize = 12f
            setTextColor(act.getColor(R.color.sub))
        })
        box.addView(spinner)

        val fObsVault = field(act, box, "Obsidian Vault 名称", "例如：MyNotes", cur.obsidianVault)
        val fObsFolder = field(act, box, "Obsidian 子目录（可选）", "大肥鱼", cur.obsidianFolder)
        val fFlomo = field(act, box, "Flomo API 地址（https://flomoapp.com/iwh/...）", "https://flomoapp.com/iwh/...", cur.flomoUrl)
        val fWhUrl = field(act, box, "Webhook URL", "https://your-host/api/memo", cur.webhookUrl)
        val fWhToken = field(act, box, "Webhook Bearer Token（可选）", "sk-...", cur.webhookToken)
        val cbAuto = CheckBox(act).apply {
            text = "高营养卡片自动推送（仅 Flomo / Webhook）"
            textSize = 13f
            setTextColor(act.getColor(R.color.ink))
            isChecked = cur.autoHigh
            setPadding(0, dp(act, 8), 0, dp(act, 4))
        }
        box.addView(cbAuto)
        val tvTest = TextView(act).apply {
            textSize = 12f
            setTextColor(act.getColor(R.color.sub))
            setPadding(0, dp(act, 6), 0, 0)
        }
        box.addView(tvTest)

        fun collect(): NoteCfg = NoteCfg(
            mode = selMode,
            obsidianVault = fObsVault.text.toString().trim(),
            obsidianFolder = fObsFolder.text.toString().trim().ifBlank { "大肥鱼" },
            flomoUrl = fFlomo.text.toString().trim(),
            webhookUrl = fWhUrl.text.toString().trim(),
            webhookToken = fWhToken.text.toString().trim(),
            autoHigh = cbAuto.isChecked
        )

        spinner.onItemSelectedListener = object : AdapterView.OnItemSelectedListener {
            override fun onItemSelected(p: AdapterView<*>?, v: View?, pos: Int, id: Long) {
                selMode = modes[pos].first
            }
            override fun onNothingSelected(p: AdapterView<*>?) {}
        }

        val sv = ScrollView(act).apply { addView(box) }
        val dlg = AlertDialog.Builder(act)
            .setTitle("笔记库联动")
            .setView(sv)
            .setPositiveButton("保存") { _, _ ->
                NoteSync.save(act, collect())
                toast(act, "笔记联动已保存")
                onSaved()
            }
            .setNeutralButton("测试推送", null)
            .setNegativeButton("算了", null)
            .create()
        dlg.setOnShowListener {
            dlg.getButton(AlertDialog.BUTTON_NEUTRAL).setOnClickListener {
                val cfg = collect()
                tvTest.text = "正在测试推送…"
                AppExecutors.net.execute {
                    val (ok, msg) = NoteSync.testPush(act, cfg)
                    act.runOnUiThread {
                        tvTest.setTextColor(act.getColor(if (ok) R.color.good else R.color.bad))
                        tvTest.text = msg
                    }
                }
            }
        }
        dlg.show()
    }
}
