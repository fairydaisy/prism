package com.jarvis.pocket.skill

import android.content.Context
import java.io.File

/**
 * 技能的存储：一个技能一个纯文本文件，放在 filesDir/skills/ 下。
 * 第一次运行时把 assets 里的预置技能转成纯文本播种进来；
 * 之后用户在 App 里改的、删的，就是最终状态（删掉的文件不会被重新播种）。
 *
 * id 规范沿用 fabric 的 pattern 命名法：动词_名词，全小写蛇形。
 */
object SkillStore {

    private const val DIR = "skills"
    private const val EXT = ".skill"

    /** 旧 id → 新 id（v0.3.0 统一命名法时迁移一次）。 */
    private val idMap = mapOf(
        "cognitive-autopsy" to "dissect_argument",
        "quick-verdict" to "verdict_quick",
        "claim-check" to "analyze_claims",
        "emotion-trace" to "trace_persuasion",
        "shopping-guard" to "audit_pitch"
    )

    private fun dir(ctx: Context): File =
        File(ctx.filesDir, DIR).also { if (!it.exists()) it.mkdirs() }

    private val seedDesc = mapOf(
        "dissect_argument" to "把一段内容拆成八段，给出营养等级和三个追问",
        "verdict_quick" to "不拆骨架，只给一句毒舌 + 一个分数",
        "analyze_claims" to "把观点挑出来，逐个核对它的证据和前提",
        "trace_persuasion" to "找出这段文字想让你产生什么情绪，以及它怎么做到的",
        "audit_pitch" to "种草/带货内容专用：识破促单话术，告诉你真正在卖什么",
        "reframe_models" to "用 28 个心智模型里的 1–3 个，照出这段内容没想到的地方",
        "scan_fallacies" to "逐条比对 24 种逻辑谬误，每条必须能引出原文",
        "rate_cognition" to "只评认知层级：情绪宣泄/站队/就事论事/有元认知/可自我反驳",
        "steelman_check" to "先把对方重建成最强的善意版本，再做压力测试",
        "trace_argument" to "挖出没说出口的前提，指出哪条一倒结论就塌",
        "analyze_universal" to "跨平台去噪滤波 + 4 模式自动路由（排雷/深度/爆款/卡片）"
    )

    fun ensureSeeded(ctx: Context) {
        migrateIds(ctx)
        reseedV2(ctx)
        val seen = readSeeded(ctx)
        try {
            val names = ctx.assets.list("skills") ?: return
            var changed = false
            for (n in names) {
                if (!n.endsWith(".json")) continue
                val raw = ctx.assets.open("skills/$n").bufferedReader().use { it.readText() }
                val s = Engine.parseJson(raw) ?: continue
                // 已经被用户删掉的、或已经存在的，都不覆盖；只补新版本带的预置技能
                if (!exists(ctx, s.id) && s.id !in seen) {
                    val fixed = if (s.desc.isBlank()) s.copy(desc = seedDesc[s.id] ?: "") else s
                    write(ctx, fixed)
                }
                // 老版本已经落盘的技能：说明为空就补一句（只补空，不覆盖用户写的）
                try {
                    val f = java.io.File(java.io.File(ctx.filesDir, "skills"), s.id + ".skill")
                    val d = seedDesc[s.id]
                    if (f.exists() && !d.isNullOrBlank()) {
                        val txt = f.readText()
                        val re = Regex("(?m)^说明:\\s*$")
                        if (re.containsMatchIn(txt)) {
                            f.writeText(txt.replaceFirst(re, "说明: $d"))
                        }
                    }
                } catch (_: Exception) {
                }
                // 老的自定义技能：把当初模板写进去的预设行一次性清掉，让它变成自由技能
                try {
                    if (s.id.startsWith("custom")) {
                        val f = java.io.File(java.io.File(ctx.filesDir, "skills"), s.id + ".skill")
                        if (f.exists()) {
                            val lines = f.readText().replace("\r\n", "\n").split('\n')
                            val drop = Regex(
                                "^(权重[ABCDE]|红旗扣分|红旗封顶|高分线|中分线|低分线|触发|模型|最大输出|温度)\\s*[:：]"
                            )
                            val kept = lines.filterNot { drop.containsMatchIn(it.trim()) }
                            if (kept.size != lines.size) f.writeText(kept.joinToString("\n"))
                        }
                    }
                } catch (_: Exception) {
                }
                if (s.id !in seen) {
                    seen.add(s.id)
                    changed = true
                }
            }
            if (changed) writeSeeded(ctx, seen)
        } catch (_: Exception) {
        }
    }

    /** 6 个内置技能的正文（v0.10.0 重写：去权重、去红旗，只留提示词）。 */
    private val builtinText = mapOf(
        "dissect_argument" to """
名称: 认知解剖
图标: 🔍
说明: 把一段内容拆成八段，给出营养等级和三个追问
启用: 是
评分: 是
[系统提示]
你是认知教练，评的是这段内容的思维质量，不是真伪，也不是智商。
先给一句去掉修辞的大白话结论，再逐层拆：营养标签、论证骨架、证据审计、红旗与话术、它想让你做什么、最强反驳、三个追问、一个今天能验证的动作。
每个判断要能引用原文（不超过 15 字），不编造事实。语言克制，不说教，不用"你应该"。
如果正文太短无法判断，就在 oneLine 里直说"太短，说不上来"。
只输出 json 对象。
[原文]
{{text}}
""".trimIndent(),
        "verdict_quick" to """
名称: 一句点评
图标: 💬
说明: 不拆骨架，只给一句毒舌 + 一个分数
启用: 是
评分: 是
[系统提示]
只说一句，不超过 40 字，像朋友扫一眼随口评价。可以损，但不评价作者本人，只评这段内容。
然后给 0–100 的分数。不要解释、不要分点。
只输出 json 对象。
[原文]
{{text}}
""".trimIndent(),
        "analyze_claims" to """
名称: 观点核查
图标: 🔎
说明: 把观点挑出来，逐个核对它的证据和前提
启用: 是
评分: 是
[系统提示]
把正文里的可核查主张逐条挑出来（最多 5 条），每条给出：原文摘录、它声称什么、证据是什么、缺什么才能成立。
分不清是事实还是观点时，直接说"这是观点，不是事实"。
最后指出：如果哪一条不成立，整篇结论会怎样。
不要上网检索，只用正文判断。
只输出 json 对象。
[原文]
{{text}}
""".trimIndent(),
        "trace_persuasion" to """
名称: 情绪溯源
图标: 🌊
说明: 找出这段文字想让你产生什么情绪，以及它怎么做到的
启用: 是
评分: 是
[系统提示]
先判断它想让你产生哪种情绪（焦虑、愤怒、羡慕、安心、优越感……），再指出用了哪些具体手法：措辞、对比、身份标签、紧迫感、故事。
每一条手法都要引用原文片段。最后说：如果抽掉这些情绪，正文还剩什么。
不做道德评判，只描述机制。
只输出 json 对象。
[原文]
{{text}}
""".trimIndent(),
        "audit_pitch" to """
名称: 剁手守卫
图标: 🛒
说明: 种草/带货内容专用：识破促单话术，告诉你真正在卖什么
启用: 是
评分: 是
[系统提示]
判断这是不是一条带货/种草内容，它真正在卖什么（产品、身份、还是某种感觉）。
列出它用到的促单话术：限时、稀缺、明星同款、亲测、权威背书、对比原价。
指出哪些信息被省略了（真实价格、替代品、缺点）。最后给一句冷静的购买建议。
只输出 json 对象。
[原文]
{{text}}
""".trimIndent(),
        "reframe_models" to """
名称: 心智模型复盘
图标: 🧠
说明: 用 28 个心智模型里的 1–3 个，照出这段内容没想到的地方
启用: 是
评分: 是
[系统提示]
从常见的思维模型里挑 1–3 个最贴切的（如机会成本、复利、幸存者偏差、第二序思维、激励结构、边际、反脆弱、路径依赖、锚定、规模效应），用它们照出这段内容忽略的角度。
每个模型只说两句：这个模型看到什么、原文漏了什么。
不要罗列模型名词凑数，宁少勿多。
只输出 json 对象。
[原文]
{{text}}
""".trimIndent()
    )

    /** 一次性把旧的内置技能换成新正文，旧文件先备份到 skills/_backup/。 */
    private fun reseedV2(ctx: Context) {
        val m = File(dir(ctx), ".seed_v10")
        if (m.exists()) return
        try {
            val base = File(ctx.filesDir, DIR)
            val bak = File(base, "_backup").also { it.mkdirs() }
            for ((id, text) in builtinText) {
                val f = File(base, id + EXT)
                if (f.exists()) {
                    try {
                        f.copyTo(File(bak, id + ".skill"), overwrite = true)
                    } catch (_: Exception) {
                    }
                }
                f.writeText(text + "\n")
            }
            m.writeText("10")
            writeSeeded(ctx, builtinText.keys.toSet())
        } catch (_: Exception) {
        }
    }

    private fun marker(ctx: Context): File = File(dir(ctx), ".seeded")

    private fun readSeeded(ctx: Context): MutableSet<String> {
        val out = HashSet<String>()
        try {
            val f = marker(ctx)
            if (f.exists()) {
                f.readLines().forEach { if (it.isNotBlank()) out.add(it.trim()) }
            }
        } catch (_: Exception) {
        }
        return out
    }

    private fun writeSeeded(ctx: Context, ids: Set<String>) {
        try {
            marker(ctx).writeText(ids.joinToString("\n"))
        } catch (_: Exception) {
        }
    }

    /** 老版本留下的是 kebab-case 文件名，这里一次性改成新 id，内容不变。 */
    private fun migrateIds(ctx: Context) {
        val d = dir(ctx)
        for ((oldId, newId) in idMap) {
            val old = File(d, oldId + EXT)
            if (!old.exists()) continue
            try {
                val text = old.readText()
                val target = File(d, newId + EXT)
                if (!target.exists()) {
                    val s = SkillText.parse(text, newId)
                    if (s != null) target.writeText(SkillText.toText(s))
                }
                old.delete()
            } catch (_: Exception) {
            }
        }
    }

    fun all(ctx: Context): List<Skill> {
        ensureSeeded(ctx)
        val out = ArrayList<Skill>()
        for (f in dir(ctx).listFiles() ?: emptyArray()) {
            if (!f.name.endsWith(EXT)) continue
            try {
                val txt = f.readText()
                val s = SkillText.parse(txt, f.name.removeSuffix(EXT))
                if (s != null) {
                    out.add(s)
                    // 老版本技能文件没有评分那几行：补写一次，让「评分规则」真正落到每个技能里
                    if (!txt.contains("权重A")) {
                        try {
                            f.writeText(SkillText.toText(s))
                        } catch (_: Exception) {
                        }
                    }
                }
            } catch (_: Exception) {
            }
        }
        return out.sortedBy { if (it.id == "dissect_argument") "" else it.name }
    }

    fun get(ctx: Context, id: String): Skill? = all(ctx).firstOrNull { it.id == id }

    fun write(ctx: Context, s: Skill) {
        try {
            File(dir(ctx), s.id + EXT).writeText(SkillText.toText(s))
        } catch (_: Exception) {
        }
    }

    fun delete(ctx: Context, id: String) {
        try {
            File(dir(ctx), id + EXT).delete()
        } catch (_: Exception) {
        }
    }

    fun exists(ctx: Context, id: String): Boolean = File(dir(ctx), id + EXT).exists()

    /** 备份用：id → 技能文件原文，不解析、不改写，原样带走。 */
    fun rawAll(ctx: Context): Map<String, String> {
        ensureSeeded(ctx)
        val out = LinkedHashMap<String, String>()
        for (f in dir(ctx).listFiles() ?: emptyArray()) {
            if (!f.name.endsWith(EXT)) continue
            try {
                out[f.name.removeSuffix(EXT)] = f.readText()
            } catch (_: Exception) {
            }
        }
        return out
    }

    /** 导入：先确认能解析，再原样落盘（保留用户自己写的换行和注释）。 */
    fun writeRaw(ctx: Context, id: String, text: String): Boolean {
        if (SkillText.parse(text, id) == null) return false
        return try {
            File(dir(ctx), id + EXT).writeText(text)
            true
        } catch (_: Exception) {
            false
        }
    }

    fun newId(): String = "custom" + System.currentTimeMillis()
}
