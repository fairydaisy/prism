package com.jarvis.pocket.data

import android.content.ContentValues
import android.content.Context
import android.database.sqlite.SQLiteDatabase
import android.database.sqlite.SQLiteOpenHelper
import org.json.JSONArray
import org.json.JSONObject

data class FeedRow(
    val id: Long,
    val appName: String,
    val title: String,
    val oneLine: String,
    val total: Int,
    val grade: String,
    val flags: List<String>,
    val createdAt: Long,
    val mediaPath: String,
    val fav: Boolean = false,
    val text: String = ""
)

/** 一条内容的完整元信息：卡片页重评、复制、导出、笔记同步都要用。 */
data class ItemMeta(
    val pkg: String,
    val appName: String,
    val title: String,
    val url: String,
    val text: String,
    val source: String,
    val mediaPath: String,
    val author: String = ""
)

/** 同一条目下某次技能分析的完整记录（用于多技能切换与同屏对比）。 */
data class AnalysisRecord(
    val id: Long,
    val skillId: String,
    val total: Int,
    val grade: String,
    val flags: List<String>,
    val card: JSONObject,
    val model: String,
    val createdAt: Long
)

/** 来源质量雷达聚合行（按平台或按作者/域名）。 */
data class SourceRadarRow(
    val key: String,
    val appName: String,
    val count: Int,
    val scoredCount: Int,
    val avgScore: Int,
    val highCount: Int,
    val junkCount: Int,
    val topFlag: String
)

/** 「本周报告」用的轻量投影：不读正文，只读统计要的列。 */
data class StatRow(
    val id: Long,
    val appName: String,
    val createdAt: Long,
    val total: Int,
    val grade: String,
    val flags: List<String>
)

/** 去重命中时复用的旧结果 */
data class Recent(
    val itemId: Long,
    val createdAt: Long,
    val total: Int,
    val grade: String,
    val oneLine: String
)

class Db(context: Context) : SQLiteOpenHelper(context.applicationContext, "jarvis.db", null, 5) {

    companion object {
        @Volatile
        private var instance: Db? = null

        fun get(ctx: Context): Db {
            return instance ?: synchronized(this) {
                instance ?: Db(ctx.applicationContext).also { instance = it }
            }
        }
    }

    override fun onConfigure(db: SQLiteDatabase) {
        super.onConfigure(db)
        db.enableWriteAheadLogging()
    }

    override fun onCreate(db: SQLiteDatabase) {
        db.execSQL(
            "CREATE TABLE items (id INTEGER PRIMARY KEY AUTOINCREMENT, pkg TEXT, appName TEXT, " +
                "url TEXT, title TEXT, text TEXT, textHash TEXT, source TEXT, createdAt INTEGER, mediaPath TEXT, " +
                "fav INTEGER DEFAULT 0, author TEXT DEFAULT '')"
        )
        db.execSQL(
            "CREATE TABLE analyses (id INTEGER PRIMARY KEY AUTOINCREMENT, itemId INTEGER, skillId TEXT, " +
                "total INTEGER, grade TEXT, scoresJson TEXT, flagsJson TEXT, cardJson TEXT, model TEXT, createdAt INTEGER)"
        )
        db.execSQL("CREATE INDEX idx_item_created ON items(createdAt DESC)")
        db.execSQL("CREATE INDEX IF NOT EXISTS idx_item_hash ON items(textHash, createdAt DESC)")
        db.execSQL("CREATE INDEX idx_ana_item ON analyses(itemId)")
        db.execSQL("CREATE INDEX IF NOT EXISTS idx_ana_item_id ON analyses(itemId, id DESC)")
    }

    override fun onUpgrade(db: SQLiteDatabase, oldVersion: Int, newVersion: Int) {
        if (oldVersion < 2) {
            try {
                db.execSQL("ALTER TABLE items ADD COLUMN mediaPath TEXT")
            } catch (_: Exception) {
            }
        }
        if (oldVersion < 3) {
            try {
                db.execSQL("ALTER TABLE items ADD COLUMN fav INTEGER DEFAULT 0")
            } catch (_: Exception) {
            }
        }
        if (oldVersion < 4) {
            try {
                db.execSQL("ALTER TABLE items ADD COLUMN author TEXT DEFAULT ''")
            } catch (_: Exception) {
            }
        }
        if (oldVersion < 5) {
            try {
                db.execSQL("CREATE INDEX IF NOT EXISTS idx_item_hash ON items(textHash, createdAt DESC)")
                db.execSQL("CREATE INDEX IF NOT EXISTS idx_ana_item_id ON analyses(itemId, id DESC)")
            } catch (_: Exception) {
            }
        }
    }

    fun addItem(
        appName: String,
        pkg: String,
        url: String,
        title: String,
        text: String,
        source: String,
        mediaPath: String = "",
        author: String = ""
    ): Long {
        val cv = ContentValues()
        cv.put("pkg", pkg)
        cv.put("appName", appName)
        cv.put("url", url)
        cv.put("title", title)
        cv.put("text", text)
        cv.put("textHash", ContentHash.sha256(text))
        cv.put("source", source)
        cv.put("createdAt", System.currentTimeMillis())
        cv.put("mediaPath", mediaPath)
        cv.put("author", author)
        return writableDatabase.insert("items", null, cv)
    }

    fun addAnalysis(
        itemId: Long,
        skillId: String,
        total: Int,
        grade: String,
        scoresJson: String,
        flagsJson: String,
        cardJson: String,
        model: String
    ) {
        val cv = ContentValues()
        cv.put("itemId", itemId)
        cv.put("skillId", skillId)
        cv.put("total", total)
        cv.put("grade", grade)
        cv.put("scoresJson", scoresJson)
        cv.put("flagsJson", flagsJson)
        cv.put("cardJson", cardJson)
        cv.put("model", model)
        cv.put("createdAt", System.currentTimeMillis())
        writableDatabase.insert("analyses", null, cv)
    }

    /**
     * 同一条正文 24 小时内是否已经嚼过。命中就复用旧结果，别再花一次 token。
     * 同时兼容新 SHA-256 指纹与历史 32 位 hashCode，保证版本升级期间无损去重。
     */
    fun recentByHash(hash: String, sinceMs: Long, legacyHash: String? = null): Recent? {
        val useLegacy = !legacyHash.isNullOrBlank() && legacyHash != hash
        val cond = if (useLegacy) "i.textHash IN (?, ?)" else "i.textHash = ?"
        val args = if (useLegacy) arrayOf(hash, legacyHash!!, sinceMs.toString()) else arrayOf(hash, sinceMs.toString())
        val sql = "SELECT i.id, i.createdAt, a.total, a.grade, a.cardJson FROM items i " +
            "LEFT JOIN analyses a ON a.id = " +
            "(SELECT id FROM analyses WHERE itemId = i.id ORDER BY id DESC LIMIT 1) " +
            "WHERE $cond AND i.createdAt >= ? AND a.id IS NOT NULL " +
            "AND a.grade IS NOT NULL AND a.grade != '' AND a.grade != '未分析' " +
            "ORDER BY i.id DESC LIMIT 1"
        readableDatabase.rawQuery(sql, args).use { c ->
            if (!c.moveToFirst()) return null
            var oneLine = ""
            try {
                oneLine = JSONObject(c.getString(4) ?: "{}").optString("oneLine")
            } catch (_: Exception) {
            }
            return Recent(
                itemId = c.getLong(0),
                createdAt = c.getLong(1),
                total = c.getInt(2),
                grade = c.getString(3) ?: "",
                oneLine = oneLine
            )
        }
    }

    fun feed(limit: Int = 100): List<FeedRow> {
        val out = ArrayList<FeedRow>()
        val sql = "SELECT i.id, i.appName, i.title, i.createdAt, a.total, a.grade, a.flagsJson, a.cardJson, i.mediaPath, " +
            "i.fav, substr(i.text, 1, 2000) " +
            "FROM items i LEFT JOIN analyses a ON a.id = " +
            "(SELECT id FROM analyses WHERE itemId = i.id ORDER BY id DESC LIMIT 1) " +
            "ORDER BY i.createdAt DESC LIMIT ?"
        readableDatabase.rawQuery(sql, arrayOf(limit.toString())).use { c ->
            while (c.moveToNext()) {
                val card = c.getString(7)
                var oneLine = ""
                var flags = emptyList<String>()
                if (card != null) {
                    try {
                        val o = JSONObject(card)
                        oneLine = o.optString("oneLine")
                        val arr = o.optJSONArray("flags")
                        if (arr != null) {
                            val l = ArrayList<String>()
                            for (i in 0 until arr.length()) l.add(arr.optString(i))
                            flags = l
                        }
                    } catch (_: Exception) {
                    }
                }
                out.add(
                    FeedRow(
                        id = c.getLong(0),
                        appName = c.getString(1) ?: "",
                        title = c.getString(2) ?: "",
                        oneLine = oneLine,
                        total = c.getInt(4),
                        grade = c.getString(5) ?: "",
                        flags = flags,
                        createdAt = c.getLong(3),
                        mediaPath = c.getString(8) ?: "",
                        fav = c.getInt(9) != 0,
                        text = c.getString(10) ?: ""
                    )
                )
            }
        }
        return out
    }

    fun itemText(itemId: Long): String {
        readableDatabase.rawQuery("SELECT text FROM items WHERE id = ?", arrayOf(itemId.toString())).use { c ->
            return if (c.moveToFirst()) c.getString(0) ?: "" else ""
        }
    }

    fun itemTitle(itemId: Long): String {
        readableDatabase.rawQuery("SELECT title FROM items WHERE id = ?", arrayOf(itemId.toString())).use { c ->
            return if (c.moveToFirst()) c.getString(1 - 1) ?: "" else ""
        }
    }

    fun itemUrl(itemId: Long): String {
        readableDatabase.rawQuery("SELECT url FROM items WHERE id = ?", arrayOf(itemId.toString())).use { c ->
            return if (c.moveToFirst()) c.getString(0) ?: "" else ""
        }
    }

    fun itemMedia(itemId: Long): String {
        readableDatabase.rawQuery("SELECT mediaPath FROM items WHERE id = ?", arrayOf(itemId.toString())).use { c ->
            return if (c.moveToFirst()) c.getString(0) ?: "" else ""
        }
    }

    /** 一条内容的全部元信息：重评、复制全文、导出都要用。 */
    fun itemMeta(itemId: Long): ItemMeta? {
        readableDatabase.rawQuery(
            "SELECT pkg, appName, title, url, text, source, mediaPath, COALESCE(author, '') FROM items WHERE id = ?",
            arrayOf(itemId.toString())
        ).use { c ->
            if (c.moveToFirst()) {
                return ItemMeta(
                    pkg = c.getString(0) ?: "",
                    appName = c.getString(1) ?: "",
                    title = c.getString(2) ?: "",
                    url = c.getString(3) ?: "",
                    text = c.getString(4) ?: "",
                    source = c.getString(5) ?: "",
                    mediaPath = c.getString(6) ?: "",
                    author = c.getString(7) ?: ""
                )
            }
        }
        return null
    }

    fun updateAuthor(itemId: Long, author: String) {
        val cv = ContentValues().apply { put("author", author.trim().take(40)) }
        writableDatabase.update("items", cv, "id = ?", arrayOf(itemId.toString()))
    }

    /** 同一条目的全部历史技能分析记录（最新在前）。 */
    fun allAnalyses(itemId: Long): List<AnalysisRecord> {
        val out = ArrayList<AnalysisRecord>()
        readableDatabase.rawQuery(
            "SELECT id, skillId, total, grade, flagsJson, cardJson, model, createdAt " +
                "FROM analyses WHERE itemId = ? ORDER BY id DESC",
            arrayOf(itemId.toString())
        ).use { c ->
            while (c.moveToNext()) {
                val flags = ArrayList<String>()
                try {
                    val arr = JSONArray(c.getString(4) ?: "[]")
                    for (i in 0 until arr.length()) {
                        val s = arr.optString(i)
                        if (s.isNotBlank()) flags.add(s)
                    }
                } catch (_: Exception) {
                }
                val card = try {
                    JSONObject(c.getString(5) ?: "{}")
                } catch (_: Exception) {
                    JSONObject()
                }
                out.add(
                    AnalysisRecord(
                        id = c.getLong(0),
                        skillId = c.getString(1) ?: "",
                        total = c.getInt(2),
                        grade = c.getString(3) ?: "",
                        flags = flags,
                        card = card,
                        model = c.getString(6) ?: "",
                        createdAt = c.getLong(7)
                    )
                )
            }
        }
        return out
    }

    /** 按平台聚合质量雷达 */
    fun radarByApp(sinceMs: Long): List<SourceRadarRow> =
        aggregateRadar(sinceMs, byAuthor = false)

    /** 按作者（或域名）聚合质量雷达 */
    fun radarByAuthor(sinceMs: Long): List<SourceRadarRow> =
        aggregateRadar(sinceMs, byAuthor = true)

    private fun aggregateRadar(sinceMs: Long, byAuthor: Boolean): List<SourceRadarRow> {
        data class Acc(
            var appName: String = "",
            var count: Int = 0,
            var scored: Int = 0,
            var sumScore: Int = 0,
            var high: Int = 0,
            var junk: Int = 0,
            val flags: HashMap<String, Int> = HashMap()
        )
        val map = LinkedHashMap<String, Acc>()
        val sql = "SELECT i.appName, COALESCE(i.author, ''), i.url, a.total, a.grade, a.flagsJson FROM items i " +
            "LEFT JOIN analyses a ON a.id = " +
            "(SELECT id FROM analyses WHERE itemId = i.id ORDER BY id DESC LIMIT 1) " +
            "WHERE i.createdAt >= ? AND a.id IS NOT NULL AND a.grade IS NOT NULL AND a.grade != '' " +
            "AND a.grade != '未分析' ORDER BY i.createdAt DESC"
        readableDatabase.rawQuery(sql, arrayOf(sinceMs.toString())).use { c ->
            while (c.moveToNext()) {
                val app = c.getString(0)?.trim().orEmpty().ifBlank { "未知" }
                val author = c.getString(1)?.trim().orEmpty()
                val url = c.getString(2)?.trim().orEmpty()
                val total = c.getInt(3)
                val grade = c.getString(4)?.trim().orEmpty()
                val key = if (byAuthor) {
                    author.ifBlank { domainOf(url) }
                } else {
                    app
                }
                if (key.isBlank()) continue
                val acc = map.getOrPut(key) { Acc(appName = app) }
                acc.count++
                if (total >= 0) {
                    acc.scored++
                    acc.sumScore += total
                }
                if (grade == "高营养") acc.high++
                if (grade == "垃圾食品") acc.junk++
                try {
                    val arr = JSONArray(c.getString(5) ?: "[]")
                    for (i in 0 until arr.length()) {
                        val f = arr.optString(i).trim()
                        if (f.isNotBlank()) acc.flags[f] = (acc.flags[f] ?: 0) + 1
                    }
                } catch (_: Exception) {
                }
            }
        }
        return map.entries.map { (k, acc) ->
            val avg = if (acc.scored > 0) acc.sumScore / acc.scored else -1
            val topFlag = acc.flags.entries.maxByOrNull { it.value }?.key.orEmpty()
            SourceRadarRow(
                key = k,
                appName = acc.appName,
                count = acc.count,
                scoredCount = acc.scored,
                avgScore = avg,
                highCount = acc.high,
                junkCount = acc.junk,
                topFlag = topFlag
            )
        }.sortedWith(compareByDescending<SourceRadarRow> { it.count }.thenByDescending { it.avgScore })
    }

    private fun domainOf(url: String): String {
        if (url.isBlank()) return ""
        return try {
            java.net.URL(url).host.removePrefix("www.")
        } catch (_: Exception) {
            ""
        }
    }

    /** 档案流最多取 500 条，搜索/筛选都在内存里做。 */
    fun feedAll(limit: Int = 500): List<FeedRow> = feed(limit)

    /** 筛选用：出现过的来源 App。 */
    fun apps(): List<String> {
        val out = ArrayList<String>()
        readableDatabase.rawQuery(
            "SELECT DISTINCT appName FROM items WHERE appName IS NOT NULL AND appName != '' ORDER BY appName",
            null
        ).use { c ->
            while (c.moveToNext()) out.add(c.getString(0) ?: "")
        }
        return out
    }

    /** 本周报告用：不读正文，只投影统计列。 */
    fun statsSince(sinceMs: Long): List<StatRow> {
        val out = ArrayList<StatRow>()
        val sql = "SELECT i.id, i.appName, i.createdAt, a.total, a.grade, a.flagsJson FROM items i " +
            "LEFT JOIN analyses a ON a.id = " +
            "(SELECT id FROM analyses WHERE itemId = i.id ORDER BY id DESC LIMIT 1) " +
            "WHERE i.createdAt >= ? AND a.id IS NOT NULL AND a.grade IS NOT NULL AND a.grade != '' " +
            "AND a.grade != '未分析' ORDER BY i.createdAt DESC"
        readableDatabase.rawQuery(sql, arrayOf(sinceMs.toString())).use { c ->
            while (c.moveToNext()) {
                val flags = ArrayList<String>()
                try {
                    val arr = JSONArray(c.getString(5) ?: "[]")
                    for (i in 0 until arr.length()) {
                        val s = arr.optString(i)
                        if (s.isNotBlank()) flags.add(s)
                    }
                } catch (_: Exception) {
                }
                out.add(
                    StatRow(
                        id = c.getLong(0),
                        appName = c.getString(1) ?: "",
                        createdAt = c.getLong(2),
                        total = c.getInt(3),
                        grade = c.getString(4) ?: "",
                        flags = flags
                    )
                )
            }
        }
        return out
    }

    /** 多选批量删：一个事务里先删分析再删内容。 */
    fun deleteItems(ids: List<Long>) {
        if (ids.isEmpty()) return
        val inClause = ids.joinToString(",") { it.toString() }
        writableDatabase.beginTransaction()
        try {
            writableDatabase.execSQL("DELETE FROM analyses WHERE itemId IN ($inClause)")
            writableDatabase.execSQL("DELETE FROM items WHERE id IN ($inClause)")
            writableDatabase.setTransactionSuccessful()
        } finally {
            writableDatabase.endTransaction()
        }
    }

    /** 删掉一条内容，连同它的分析结果。 */
    fun deleteItem(itemId: Long) {
        writableDatabase.delete("analyses", "itemId = ?", arrayOf(itemId.toString()))
        writableDatabase.delete("items", "id = ?", arrayOf(itemId.toString()))
    }

    /** 老数据标题是空的，用正文首行补上，别让档案流一水儿「(无标题)」。 */
    fun backfillTitles() {
        val fixes = ArrayList<Pair<Long, String>>()
        readableDatabase.rawQuery(
            "SELECT id, text FROM items WHERE title IS NULL OR title = ''",
            null
        ).use { c ->
            while (c.moveToNext()) {
                val id = c.getLong(0)
                val t = c.getString(1) ?: ""
                val auto = t.replace(Regex("https?://\\S+"), " ").trim()
                    .lineSequence().firstOrNull { it.isNotBlank() }?.take(30)?.trim() ?: ""
                if (auto.isNotBlank()) fixes.add(id to auto)
            }
        }
        for ((id, t) in fixes) {
            val cv = ContentValues()
            cv.put("title", t)
            writableDatabase.update("items", cv, "id = ?", arrayOf(id.toString()))
        }
    }

    fun latestCard(itemId: Long): JSONObject? {
        readableDatabase.rawQuery(
            "SELECT cardJson FROM analyses WHERE itemId = ? ORDER BY id DESC LIMIT 1",
            arrayOf(itemId.toString())
        ).use { c ->
            if (c.moveToFirst()) {
                val s = c.getString(0) ?: return null
                return try {
                    JSONObject(s)
                } catch (_: Exception) {
                    null
                }
            }
        }
        return null
    }

    /** 收藏/取消收藏 */
    fun setFav(itemId: Long, fav: Boolean) {
        writableDatabase.execSQL(
            "UPDATE items SET fav = ? WHERE id = ?",
            arrayOf(if (fav) 1 else 0, itemId)
        )
    }

    fun isFav(itemId: Long): Boolean {
        readableDatabase.rawQuery("SELECT fav FROM items WHERE id = ?", arrayOf(itemId.toString())).use { c ->
            return c.moveToFirst() && c.getInt(0) != 0
        }
    }

    /** 上一次分析用的技能 id（重试时沿用同一个技能）。 */
    fun lastSkill(itemId: Long): String? {
        readableDatabase.rawQuery(
            "SELECT skillId FROM analyses WHERE itemId = ? ORDER BY id DESC LIMIT 1",
            arrayOf(itemId.toString())
        ).use { c ->
            if (c.moveToFirst()) {
                val s = c.getString(0)
                if (!s.isNullOrBlank() && s != "none" && s != "dedupe") return s
            }
        }
        return null
    }

    /** 所有被记录引用的本地媒体路径（清理未引用旧文件时用） */
    fun mediaPaths(): Set<String> {
        val out = HashSet<String>()
        readableDatabase.rawQuery(
            "SELECT mediaPath FROM items WHERE mediaPath IS NOT NULL AND mediaPath != ''",
            null
        ).use { c ->
            while (c.moveToNext()) out.add(c.getString(0) ?: "")
        }
        return out
    }

    /** 老版本把没打分的结果写成了「—」，统一成「未分析」。 */
    fun normalizeLegacy() {
        try {
            writableDatabase.execSQL("UPDATE analyses SET grade = '未分析' WHERE grade IS NULL OR grade = '' OR grade = '—'")
        } catch (_: Exception) {
        }
    }
}
