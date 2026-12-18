package com.jarvis.pocket.skill

import android.content.Context
import java.io.File

/**
 * 一次性迁移：把老模板塞进自定义技能里的预设行清掉，让它变成「自由技能」。
 * 老模板的坑：用户常把提示词写在「模型:」那一行，所以先把长文本救出来，
 * 挪到 [系统提示] 开头，再删掉这行。
 */
object Migrate {

    private val DROP = Regex(
        "^(权重[ABCDE]|红旗扣分|红旗封顶|高分线|中分线|低分线|触发|最大输出|温度|模型)\\s*[:：]"
    )

    fun run(ctx: Context) {
        val dir = File(ctx.filesDir, "skills")
        val files = dir.listFiles() ?: return
        for (f in files) {
            if (!f.name.endsWith(".skill")) continue
            if (!f.name.startsWith("custom")) continue
            try {
                val text = f.readText().replace("\r\n", "\n")
                val lines = text.split('\n')
                var rescue = ""
                val kept = ArrayList<String>(lines.size)
                for (line in lines) {
                    val t = line.trim()
                    if (t.startsWith("模型:") || t.startsWith("模型：")) {
                        val v = t.substring(3).trim()
                        // 值不像模型名（太长/含中文标点）就当提示词救出来
                        if (v.length > 20 || v.contains("请") || v.contains("你")) rescue = v
                        continue
                    }
                    if (DROP.containsMatchIn(t)) continue
                    kept.add(line)
                }
                var out = kept.joinToString("\n")
                if (rescue.isNotBlank()) {
                    out = if (out.contains("[系统提示]")) {
                        out.replaceFirst("[系统提示]", "[系统提示]\n$rescue")
                    } else {
                        "[系统提示]\n$rescue\n\n" + out
                    }
                }
                if (out != text) f.writeText(out)
            } catch (_: Exception) {
            }
        }
    }
}
