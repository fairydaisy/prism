package com.jarvis.pocket.skill

import android.content.Context
import com.jarvis.pocket.util.Logx
import org.json.JSONArray
import java.net.HttpURLConnection
import java.net.URL

data class GalleryItem(
    val id: String,
    val name: String,
    val emoji: String,
    val desc: String,
    val tags: List<String>,
    val author: String,
    val file: String
)

data class GalleryIndex(
    val items: List<GalleryItem>,
    val fromRemote: Boolean,
    val note: String = ""
)

/**
 * 开源 `.skill` 技能广场：
 * 支持用户填入自定义静态索引 URL（如 GitHub Raw / jsDelivr / 局域网地址）；
 * 默认或拉取失败时自动回退到安装包内置的 `assets/gallery/`，保证离线可用。
 */
object SkillGallery {

    private const val PREF = "jarvis"
    private const val KEY_URL = "gallery_index_url"
    private const val ASSET_DIR = "gallery"

    fun customUrl(ctx: Context): String =
        ctx.getSharedPreferences(PREF, Context.MODE_PRIVATE).getString(KEY_URL, "") ?: ""

    fun setCustomUrl(ctx: Context, url: String) {
        ctx.getSharedPreferences(PREF, Context.MODE_PRIVATE).edit()
            .putString(KEY_URL, url.trim()).apply()
    }

    fun loadIndex(ctx: Context): GalleryIndex {
        val url = customUrl(ctx)
        if (url.startsWith("http")) {
            try {
                val raw = fetchText(url)
                val items = parseIndex(raw)
                if (items.isNotEmpty()) return GalleryIndex(items, fromRemote = true)
            } catch (e: Exception) {
                Logx.i("技能广场远程拉取失败，回退内置广场：${e.message}")
                val local = loadBundledIndex(ctx)
                return GalleryIndex(local, fromRemote = false, note = "远程不可达，已切换内置广场")
            }
        }
        return GalleryIndex(loadBundledIndex(ctx), fromRemote = false)
    }

    fun loadSkillText(ctx: Context, item: GalleryItem, fromRemote: Boolean): String? {
        if (fromRemote) {
            val base = customUrl(ctx)
            if (base.startsWith("http")) {
                try {
                    val resolved = URL(URL(base), item.file).toString()
                    val txt = fetchText(resolved)
                    if (txt.isNotBlank()) return txt
                } catch (e: Exception) {
                    Logx.e("下载广场技能失败：${e.message}")
                }
            }
        }
        return try {
            ctx.assets.open("$ASSET_DIR/${item.file}").bufferedReader(Charsets.UTF_8).use { it.readText() }
        } catch (_: Exception) {
            null
        }
    }

    private fun loadBundledIndex(ctx: Context): List<GalleryItem> {
        return try {
            val raw = ctx.assets.open("$ASSET_DIR/index.json").bufferedReader(Charsets.UTF_8).use { it.readText() }
            parseIndex(raw)
        } catch (_: Exception) {
            emptyList()
        }
    }

    private fun parseIndex(raw: String): List<GalleryItem> {
        val arr = JSONArray(raw)
        val out = ArrayList<GalleryItem>()
        for (i in 0 until arr.length()) {
            val o = arr.optJSONObject(i) ?: continue
            val id = o.optString("id").trim()
            val file = o.optString("file").trim()
            if (id.isBlank() || file.isBlank()) continue
            val tags = ArrayList<String>()
            val ta = o.optJSONArray("tags")
            if (ta != null) for (j in 0 until ta.length()) {
                val t = ta.optString(j).trim()
                if (t.isNotBlank()) tags.add(t)
            }
            out.add(
                GalleryItem(
                    id = id,
                    name = o.optString("name", id),
                    emoji = o.optString("emoji", "🧠"),
                    desc = o.optString("desc", ""),
                    tags = tags,
                    author = o.optString("author", ""),
                    file = file
                )
            )
        }
        return out
    }

    private fun fetchText(url: String): String {
        val conn = URL(url).openConnection() as HttpURLConnection
        conn.connectTimeout = 6000
        conn.readTimeout = 10000
        conn.setRequestProperty("Accept", "application/json,text/plain,*/*")
        if (conn.responseCode !in 200..299) throw IllegalStateException("HTTP ${conn.responseCode}")
        return conn.inputStream.bufferedReader(Charsets.UTF_8).use { it.readText() }
    }
}
