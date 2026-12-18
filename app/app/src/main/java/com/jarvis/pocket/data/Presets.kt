package com.jarvis.pocket.data

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject

/** 一条模型配置。key 可以为空（比如本机 Ollama 不需要）。 */
data class Preset(
    val id: String,
    val name: String,
    val baseUrl: String,
    val apiKey: String,
    val model: String
)

/**
 * 多条模型配置的仓库：预设几条常用的，用户可以随便加、改、删、切换。
 * 存在 SharedPreferences 的 jarvis/presets 里（JSON 数组），当前选中项在 jarvis/preset_current。
 */
object Presets {

    private const val NAME = "jarvis"
    private const val K_LIST = "presets"
    private const val K_CUR = "preset_current"

    fun defaults(): List<Preset> = listOf(
        Preset("deepseek", "DeepSeek 官方", "https://api.deepseek.com/v1", "", "deepseek-chat"),
        Preset("moonshot", "月之暗面 Kimi", "https://api.moonshot.cn/v1", "", "moonshot-v1-8k"),
        Preset("qwen", "阿里通义千问", "https://dashscope.aliyuncs.com/compatible-mode/v1", "", "qwen-plus"),
        Preset("ollama", "本机 Ollama", "http://192.168.1.8:11434/v1", "ollama", "qwen2.5:7b")
    )

    private fun sp(ctx: Context) = ctx.getSharedPreferences(NAME, Context.MODE_PRIVATE)

    fun list(ctx: Context): MutableList<Preset> {
        val raw = sp(ctx).getString(K_LIST, null)
        if (raw.isNullOrBlank()) return migrate(ctx)
        return try {
            val arr = JSONArray(raw)
            val out = ArrayList<Preset>()
            for (i in 0 until arr.length()) {
                val o = arr.getJSONObject(i)
                val id = o.optString("id")
                if (id.isBlank()) continue
                out.add(
                    Preset(
                        id = id,
                        name = o.optString("name", id),
                        baseUrl = o.optString("baseUrl", ""),
                        apiKey = SecretBox.unseal(ctx, o.optString("apiKey", "")),
                        model = o.optString("model", "")
                    )
                )
            }
            if (out.isEmpty()) migrate(ctx) else out
        } catch (_: Exception) {
            migrate(ctx)
        }
    }

    /** 第一次升级到这个版本时，把旧的单条配置变成一条预设，再补上出厂预设。 */
    private fun migrate(ctx: Context): MutableList<Preset> {
        val old = sp(ctx)
        val out = ArrayList<Preset>()
        val base = old.getString("base_url", "") ?: ""
        val key = old.getString("api_key", "") ?: ""
        val model = old.getString("model", "") ?: ""
        if (key.isNotBlank() || base.isNotBlank()) {
            out.add(
                Preset(
                    "mine",
                    "我的配置",
                    base.ifBlank { "https://api.deepseek.com/v1" },
                    SecretBox.unseal(ctx, key),
                    model.ifBlank { "deepseek-chat" }
                )
            )
        }
        for (d in defaults()) {
            if (out.none { it.id == d.id }) out.add(d)
        }
        saveAll(ctx, out)
        if (old.getString(K_CUR, null).isNullOrBlank() && out.isNotEmpty()) {
            old.edit().putString(K_CUR, out[0].id).apply()
        }
        return out
    }

    fun saveAll(ctx: Context, list: List<Preset>) {
        val arr = JSONArray()
        for (p in list) {
            arr.put(
                JSONObject()
                    .put("id", p.id)
                    .put("name", p.name)
                    .put("baseUrl", p.baseUrl)
                    .put("apiKey", SecretBox.seal(ctx, p.apiKey))
                    .put("model", p.model)
            )
        }
        sp(ctx).edit().putString(K_LIST, arr.toString()).apply()
    }

    fun currentId(ctx: Context): String {
        val l = list(ctx)
        val cur = sp(ctx).getString(K_CUR, null)
        if (cur != null && l.any { it.id == cur }) return cur
        val first = l.firstOrNull()?.id ?: ""
        if (first.isNotBlank()) sp(ctx).edit().putString(K_CUR, first).apply()
        return first
    }

    fun setCurrent(ctx: Context, id: String) {
        sp(ctx).edit().putString(K_CUR, id).apply()
    }

    fun current(ctx: Context): Preset {
        val l = list(ctx)
        val cur = currentId(ctx)
        return l.firstOrNull { it.id == cur } ?: l.firstOrNull() ?: defaults().first()
    }

    fun upsert(ctx: Context, p: Preset) {
        val l = list(ctx)
        val i = l.indexOfFirst { it.id == p.id }
        if (i >= 0) l[i] = p else l.add(p)
        saveAll(ctx, l)
    }

    fun remove(ctx: Context, id: String): Boolean {
        val l = list(ctx)
        l.removeAll { it.id == id }
        if (l.isEmpty()) return false
        saveAll(ctx, l)
        if (currentId(ctx) == id) setCurrent(ctx, l[0].id)
        return true
    }

    fun newId(): String = "p" + System.currentTimeMillis()

    /** 设置页只显示「用户真配过」的：没填 Key，或者还是出厂模板原样，都不列出来（模板在新增里选）。 */
    fun isConfigured(p: Preset): Boolean {
        if (p.apiKey.isBlank()) return false
        val d = defaults().firstOrNull { it.id == p.id } ?: return true
        return !(p.name == d.name && p.baseUrl == d.baseUrl && p.model == d.model && p.apiKey == d.apiKey)
    }
}
