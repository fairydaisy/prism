package com.jarvis.pocket.v2.data

import android.content.ContentValues
import android.content.Context
import android.database.sqlite.SQLiteDatabase
import android.database.sqlite.SQLiteOpenHelper
import com.jarvis.pocket.v2.domain.dedupe.DedupeCandidate
import com.jarvis.pocket.v2.domain.model.AnalysisRecord
import com.jarvis.pocket.v2.domain.model.ArchiveItem
import com.jarvis.pocket.v2.domain.model.RadarRow
import com.jarvis.pocket.v2.domain.scoring.TierTone
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import org.json.JSONArray
import org.json.JSONObject
import java.net.URL

class AppDatabase private constructor(ctx: Context) :
    SQLiteOpenHelper(ctx.applicationContext, "jarvis_v2.db", null, 2) {

    @Volatile
    private var ftsReady: Boolean = false

    companion object {
        @Volatile
        private var instance: AppDatabase? = null

        private val _revision = MutableStateFlow(0L)
        val revision: StateFlow<Long> = _revision.asStateFlow()

        fun get(ctx: Context): AppDatabase {
            return instance ?: synchronized(this) {
                instance ?: AppDatabase(ctx).also { instance = it }
            }
        }
    }

    private fun bump() {
        _revision.value = System.nanoTime()
    }

    override fun onConfigure(db: SQLiteDatabase) {
        super.onConfigure(db)
        db.enableWriteAheadLogging()
    }

    override fun onCreate(db: SQLiteDatabase) {
        db.execSQL(
            "CREATE TABLE items (" +
                "id INTEGER PRIMARY KEY AUTOINCREMENT, " +
                "appName TEXT NOT NULL, " +
                "title TEXT NOT NULL, " +
                "url TEXT NOT NULL, " +
                "canonicalUrl TEXT NOT NULL, " +
                "cleanText TEXT NOT NULL, " +
                "rawText TEXT NOT NULL, " +
                "formattedText TEXT NOT NULL DEFAULT '', " +
                "contentHash TEXT NOT NULL, " +
                "source TEXT NOT NULL, " +
                "mediaPathsJson TEXT NOT NULL DEFAULT '[]', " +
                "author TEXT NOT NULL DEFAULT '', " +
                "fav INTEGER NOT NULL DEFAULT 0, " +
                "createdAt INTEGER NOT NULL)"
        )
        db.execSQL(
            "CREATE TABLE analyses (" +
                "id INTEGER PRIMARY KEY AUTOINCREMENT, " +
                "itemId INTEGER NOT NULL, " +
                "skillId TEXT NOT NULL, " +
                "rubricId TEXT NOT NULL DEFAULT '', " +
                "total INTEGER NOT NULL, " +
                "grade TEXT NOT NULL, " +
                "tierTone TEXT NOT NULL DEFAULT 'neutral', " +
                "dimensionScoresJson TEXT NOT NULL DEFAULT '{}', " +
                "flagsJson TEXT NOT NULL DEFAULT '[]', " +
                "cardJson TEXT NOT NULL, " +
                "model TEXT NOT NULL, " +
                "createdAt INTEGER NOT NULL)"
        )
        db.execSQL("CREATE INDEX idx_v2_item_created ON items(createdAt DESC)")
        db.execSQL("CREATE INDEX idx_v2_item_canonical ON items(canonicalUrl, createdAt DESC)")
        db.execSQL("CREATE INDEX idx_v2_item_hash ON items(contentHash, createdAt DESC)")
        db.execSQL("CREATE INDEX idx_v2_ana_item_id ON analyses(itemId, id DESC)")
        ensureFtsTable(db, rebuild = false)
    }

    override fun onUpgrade(db: SQLiteDatabase, oldVersion: Int, newVersion: Int) {
        if (oldVersion < 2) {
            ensureFtsTable(db, rebuild = true)
        }
    }

    override fun onOpen(db: SQLiteDatabase) {
        super.onOpen(db)
        if (!ftsReady) {
            ftsReady = runCatching {
                db.rawQuery("SELECT 1 FROM items_fts LIMIT 1", null).use { }
                true
            }.getOrDefault(false)
            if (!ftsReady) {
                ensureFtsTable(db, rebuild = true)
            }
        }
    }

    private fun ensureFtsTable(db: SQLiteDatabase, rebuild: Boolean) {
        val created = runCatching {
            db.execSQL(
                "CREATE VIRTUAL TABLE IF NOT EXISTS items_fts USING fts5(" +
                    "itemId UNINDEXED, title, cleanText, formattedText, appName, author, oneLine, " +
                    "tokenize='trigram')"
            )
            true
        }.getOrDefault(false)
        ftsReady = created
        if (created && rebuild) {
            runCatching {
                db.execSQL("DELETE FROM items_fts")
                db.execSQL(
                    "INSERT INTO items_fts(itemId, title, cleanText, formattedText, appName, author, oneLine) " +
                        "SELECT i.id, i.title, i.cleanText, i.formattedText, i.appName, i.author, " +
                        "COALESCE((SELECT json_extract(a.cardJson, '$.oneLine') FROM analyses a WHERE a.itemId = i.id ORDER BY a.id DESC LIMIT 1), '') " +
                        "FROM items i"
                )
            }.onFailure {
                // 部分精简 SQLite 可能未编译 json1，回退不带 json_extract 的基础回填
                runCatching {
                    db.execSQL("DELETE FROM items_fts")
                    db.execSQL(
                        "INSERT INTO items_fts(itemId, title, cleanText, formattedText, appName, author, oneLine) " +
                            "SELECT i.id, i.title, i.cleanText, i.formattedText, i.appName, i.author, '' FROM items i"
                    )
                }
            }
        }
    }

    private fun syncFtsRow(db: SQLiteDatabase, itemId: Long) {
        if (!ftsReady) return
        runCatching {
            db.execSQL("DELETE FROM items_fts WHERE itemId = ?", arrayOf(itemId.toString()))
            var oneLine = ""
            db.rawQuery(
                "SELECT cardJson FROM analyses WHERE itemId = ? ORDER BY id DESC LIMIT 1",
                arrayOf(itemId.toString())
            ).use { c ->
                if (c.moveToFirst()) {
                    oneLine = runCatching { JSONObject(c.getString(0) ?: "{}").optString("oneLine") }.getOrDefault("")
                }
            }
            db.rawQuery(
                "SELECT title, cleanText, formattedText, appName, author FROM items WHERE id = ?",
                arrayOf(itemId.toString())
            ).use { c ->
                if (c.moveToFirst()) {
                    val cv = ContentValues().apply {
                        put("itemId", itemId)
                        put("title", c.getString(0) ?: "")
                        put("cleanText", c.getString(1) ?: "")
                        put("formattedText", c.getString(2) ?: "")
                        put("appName", c.getString(3) ?: "")
                        put("author", c.getString(4) ?: "")
                        put("oneLine", oneLine)
                    }
                    db.insert("items_fts", null, cv)
                }
            }
        }
    }

    fun insertItem(
        appName: String,
        title: String,
        url: String,
        canonicalUrl: String,
        cleanText: String,
        rawText: String,
        contentHash: String,
        source: String,
        mediaPaths: List<String>,
        author: String
    ): Long {
        val cv = ContentValues().apply {
            put("appName", appName)
            put("title", title)
            put("url", url)
            put("canonicalUrl", canonicalUrl)
            put("cleanText", cleanText)
            put("rawText", rawText)
            put("formattedText", "")
            put("contentHash", contentHash)
            put("source", source)
            put("mediaPathsJson", JSONArray(mediaPaths).toString())
            put("author", author)
            put("fav", 0)
            put("createdAt", System.currentTimeMillis())
        }
        val id = writableDatabase.insert("items", null, cv)
        if (id > 0L) syncFtsRow(writableDatabase, id)
        bump()
        return id
    }

    fun insertAnalysis(
        itemId: Long,
        skillId: String,
        rubricId: String,
        total: Int,
        grade: String,
        tierTone: TierTone,
        dimensionScoresJson: String,
        flagsJson: String,
        cardJson: String,
        model: String
    ) {
        val cv = ContentValues().apply {
            put("itemId", itemId)
            put("skillId", skillId)
            put("rubricId", rubricId)
            put("total", total)
            put("grade", grade)
            put("tierTone", tierTone.key)
            put("dimensionScoresJson", dimensionScoresJson)
            put("flagsJson", flagsJson)
            put("cardJson", cardJson)
            put("model", model)
            put("createdAt", System.currentTimeMillis())
        }
        writableDatabase.insert("analyses", null, cv)
        syncFtsRow(writableDatabase, itemId)
        bump()
    }

    fun updateFormattedText(itemId: Long, formatted: String) {
        val cv = ContentValues().apply { put("formattedText", formatted) }
        writableDatabase.update("items", cv, "id = ?", arrayOf(itemId.toString()))
        syncFtsRow(writableDatabase, itemId)
        bump()
    }

    fun updateTitle(itemId: Long, title: String) {
        val clean = title.trim()
        if (clean.isBlank()) return
        val cv = ContentValues().apply { put("title", clean.take(60)) }
        writableDatabase.update("items", cv, "id = ?", arrayOf(itemId.toString()))
        syncFtsRow(writableDatabase, itemId)
        bump()
    }

    fun clearMediaPaths(itemId: Long) {
        val cv = ContentValues().apply { put("mediaPathsJson", "[]") }
        writableDatabase.update("items", cv, "id = ?", arrayOf(itemId.toString()))
        bump()
    }

    fun findAnalysisCard(analysisId: Long): JSONObject? {
        return readableDatabase.rawQuery(
            "SELECT cardJson FROM analyses WHERE id = ? LIMIT 1",
            arrayOf(analysisId.toString())
        ).use { c ->
            if (!c.moveToFirst()) return null
            runCatching { JSONObject(c.getString(0) ?: "{}") }.getOrNull()
        }
    }

    fun updateAnalysisCard(analysisId: Long, cardJson: String) {
        val cv = ContentValues().apply { put("cardJson", cardJson) }
        writableDatabase.update("analyses", cv, "id = ?", arrayOf(analysisId.toString()))
        bump()
    }

    fun setFav(itemId: Long, fav: Boolean) {
        writableDatabase.execSQL(
            "UPDATE items SET fav = ? WHERE id = ?",
            arrayOf(if (fav) 1 else 0, itemId)
        )
        bump()
    }

    fun deleteItem(itemId: Long): List<String> {
        var mediaPaths: List<String> = emptyList()
        writableDatabase.beginTransaction()
        try {
            writableDatabase.rawQuery(
                "SELECT mediaPathsJson FROM items WHERE id = ?",
                arrayOf(itemId.toString())
            ).use { c ->
                if (c.moveToFirst()) mediaPaths = parseStrArray(c.getString(0))
            }
            if (ftsReady) {
                runCatching { writableDatabase.execSQL("DELETE FROM items_fts WHERE itemId = ?", arrayOf(itemId.toString())) }
            }
            writableDatabase.delete("analyses", "itemId = ?", arrayOf(itemId.toString()))
            writableDatabase.delete("items", "id = ?", arrayOf(itemId.toString()))
            writableDatabase.setTransactionSuccessful()
        } finally {
            writableDatabase.endTransaction()
        }
        bump()
        return mediaPaths
    }

    fun recentDedupeCandidates(sinceMs: Long): List<DedupeCandidate> {
        val out = ArrayList<DedupeCandidate>()
        val sql = "SELECT i.id, i.canonicalUrl, i.contentHash, i.title, a.cardJson, i.createdAt, a.grade, substr(i.cleanText, 1, 600) " +
            "FROM items i LEFT JOIN analyses a ON a.id = " +
            "(SELECT id FROM analyses WHERE itemId = i.id ORDER BY id DESC LIMIT 1) " +
            "WHERE i.createdAt >= ? AND a.id IS NOT NULL AND a.grade != '未分析' " +
            "ORDER BY i.id DESC LIMIT 200"
        readableDatabase.rawQuery(sql, arrayOf(sinceMs.toString())).use { c ->
            while (c.moveToNext()) {
                val summary = runCatching {
                    JSONObject(c.getString(4) ?: "{}").optString("oneLine")
                }.getOrDefault("")
                out.add(
                    DedupeCandidate(
                        itemId = c.getLong(0),
                        canonicalUrl = c.getString(1) ?: "",
                        contentHash = c.getString(2) ?: "",
                        title = c.getString(3) ?: "",
                        summary = summary,
                        createdAt = c.getLong(5),
                        textSample = c.getString(7) ?: ""
                    )
                )
            }
        }
        return out
    }

    fun latestCard(itemId: Long): JSONObject? {
        readableDatabase.rawQuery(
            "SELECT cardJson FROM analyses WHERE itemId = ? ORDER BY id DESC LIMIT 1",
            arrayOf(itemId.toString())
        ).use { c ->
            if (!c.moveToFirst()) return null
            return runCatching { JSONObject(c.getString(0) ?: "{}") }.getOrNull()
        }
    }

    fun feed(limit: Int = 500): List<ArchiveItem> {
        val out = ArrayList<ArchiveItem>()
        val sql = "SELECT i.id, i.appName, i.title, i.url, i.canonicalUrl, " +
            "substr(i.cleanText, 1, 1200), '', i.formattedText, i.contentHash, i.source, " +
            "i.mediaPathsJson, i.author, i.fav, i.createdAt, " +
            "COALESCE(a.total, -1), COALESCE(a.grade, ''), COALESCE(a.tierTone, 'neutral'), " +
            "COALESCE(a.flagsJson, '[]'), COALESCE(a.cardJson, '{}') " +
            "FROM items i LEFT JOIN analyses a ON a.id = " +
            "(SELECT id FROM analyses WHERE itemId = i.id ORDER BY id DESC LIMIT 1) " +
            "ORDER BY i.createdAt DESC LIMIT ?"
        readableDatabase.rawQuery(sql, arrayOf(limit.toString())).use { c ->
            while (c.moveToNext()) {
                out.add(readArchiveRow(c))
            }
        }
        return out
    }

    fun search(query: String, appFilter: String = "", categoryFilter: String = "", limit: Int = 500): List<ArchiveItem> {
        val kw = query.trim()
        val app = appFilter.trim()
        val cat = categoryFilter.trim()
        if (kw.isEmpty() && app.isEmpty() && cat.isEmpty()) return feed(limit)

        val rawRows = if (kw.length >= 3 && ftsReady) {
            runCatching { searchWithFts(kw, app, limit) }.getOrElse { searchWithLike(kw, app, limit) }
        } else {
            searchWithLike(kw, app, limit)
        }
        return if (cat.isEmpty()) rawRows else rawRows.filter { it.latestCategory == cat }
    }

    private fun searchWithFts(kw: String, app: String, limit: Int): List<ArchiveItem> {
        val escaped = "\"" + kw.replace("\"", "\"\"") + "\""
        val where = StringBuilder("WHERE f.items_fts MATCH ?")
        val args = ArrayList<String>().apply { add(escaped) }
        if (app.isNotBlank()) {
            where.append(" AND i.appName = ?")
            args.add(app)
        }
        args.add(limit.toString())
        val sql = "SELECT i.id, i.appName, i.title, i.url, i.canonicalUrl, " +
            "substr(i.cleanText, 1, 1200), '', i.formattedText, i.contentHash, i.source, " +
            "i.mediaPathsJson, i.author, i.fav, i.createdAt, " +
            "COALESCE(a.total, -1), COALESCE(a.grade, ''), COALESCE(a.tierTone, 'neutral'), " +
            "COALESCE(a.flagsJson, '[]'), COALESCE(a.cardJson, '{}') " +
            "FROM items_fts f JOIN items i ON i.id = f.itemId " +
            "LEFT JOIN analyses a ON a.id = (SELECT id FROM analyses WHERE itemId = i.id ORDER BY id DESC LIMIT 1) " +
            "$where ORDER BY i.createdAt DESC LIMIT ?"
        val out = ArrayList<ArchiveItem>()
        readableDatabase.rawQuery(sql, args.toTypedArray()).use { c ->
            while (c.moveToNext()) out.add(readArchiveRow(c))
        }
        return out
    }

    private fun searchWithLike(kw: String, app: String, limit: Int): List<ArchiveItem> {
        val clauses = ArrayList<String>()
        val args = ArrayList<String>()
        if (app.isNotBlank()) {
            clauses.add("i.appName = ?")
            args.add(app)
        }
        if (kw.isNotBlank()) {
            val like = "%$kw%"
            clauses.add("(i.title LIKE ? OR i.cleanText LIKE ? OR i.formattedText LIKE ? OR i.appName LIKE ? OR i.author LIKE ? OR COALESCE(a.cardJson, '') LIKE ?)")
            repeat(6) { args.add(like) }
        }
        val where = if (clauses.isEmpty()) "" else "WHERE " + clauses.joinToString(" AND ")
        args.add(limit.toString())
        val sql = "SELECT i.id, i.appName, i.title, i.url, i.canonicalUrl, " +
            "substr(i.cleanText, 1, 1200), '', i.formattedText, i.contentHash, i.source, " +
            "i.mediaPathsJson, i.author, i.fav, i.createdAt, " +
            "COALESCE(a.total, -1), COALESCE(a.grade, ''), COALESCE(a.tierTone, 'neutral'), " +
            "COALESCE(a.flagsJson, '[]'), COALESCE(a.cardJson, '{}') " +
            "FROM items i LEFT JOIN analyses a ON a.id = " +
            "(SELECT id FROM analyses WHERE itemId = i.id ORDER BY id DESC LIMIT 1) " +
            "$where ORDER BY i.createdAt DESC LIMIT ?"
        val out = ArrayList<ArchiveItem>()
        readableDatabase.rawQuery(sql, args.toTypedArray()).use { c ->
            while (c.moveToNext()) out.add(readArchiveRow(c))
        }
        return out
    }

    fun distinctFilterOptions(): Pair<List<String>, List<String>> {
        val apps = ArrayList<String>()
        readableDatabase.rawQuery(
            "SELECT DISTINCT appName FROM items WHERE appName != '' ORDER BY appName ASC",
            null
        ).use { c ->
            while (c.moveToNext()) apps.add(c.getString(0))
        }
        val cats = LinkedHashSet<String>()
        readableDatabase.rawQuery(
            "SELECT a.cardJson FROM analyses a " +
                "WHERE a.id IN (SELECT MAX(id) FROM analyses GROUP BY itemId) LIMIT 1000",
            null
        ).use { c ->
            while (c.moveToNext()) {
                val cat = runCatching { JSONObject(c.getString(0) ?: "{}").optString("routedCategory").trim() }.getOrDefault("")
                if (cat.isNotBlank()) cats.add(cat)
            }
        }
        return apps to cats.toList()
    }

    private fun readArchiveRow(c: android.database.Cursor): ArchiveItem {
        val card = runCatching { JSONObject(c.getString(18)) }.getOrNull()
        return ArchiveItem(
            id = c.getLong(0),
            appName = c.getString(1) ?: "",
            title = c.getString(2) ?: "",
            url = c.getString(3) ?: "",
            canonicalUrl = c.getString(4) ?: "",
            cleanText = c.getString(5) ?: "",
            rawText = c.getString(6) ?: "",
            formattedText = c.getString(7) ?: "",
            contentHash = c.getString(8) ?: "",
            source = c.getString(9) ?: "",
            mediaPaths = parseStrArray(c.getString(10)),
            author = c.getString(11) ?: "",
            fav = c.getInt(12) != 0,
            createdAt = c.getLong(13),
            latestOneLine = card?.optString("oneLine").orEmpty(),
            latestTotal = c.getInt(14),
            latestGrade = c.getString(15) ?: "",
            latestTone = TierTone.fromKey(c.getString(16) ?: "neutral"),
            latestFlags = parseStrArray(c.getString(17)),
            latestCategory = card?.optString("routedCategory").orEmpty()
        )
    }

    fun findItem(itemId: Long): ArchiveItem? {
        readableDatabase.rawQuery(
            "SELECT id, appName, title, url, canonicalUrl, cleanText, rawText, formattedText, " +
                "contentHash, source, mediaPathsJson, author, fav, createdAt FROM items WHERE id = ?",
            arrayOf(itemId.toString())
        ).use { c ->
            if (!c.moveToFirst()) return null
            return ArchiveItem(
                id = c.getLong(0),
                appName = c.getString(1) ?: "",
                title = c.getString(2) ?: "",
                url = c.getString(3) ?: "",
                canonicalUrl = c.getString(4) ?: "",
                cleanText = c.getString(5) ?: "",
                rawText = c.getString(6) ?: "",
                formattedText = c.getString(7) ?: "",
                contentHash = c.getString(8) ?: "",
                source = c.getString(9) ?: "",
                mediaPaths = parseStrArray(c.getString(10)),
                author = c.getString(11) ?: "",
                fav = c.getInt(12) != 0,
                createdAt = c.getLong(13)
            )
        }
    }

    fun analysesFor(itemId: Long): List<AnalysisRecord> {
        val out = ArrayList<AnalysisRecord>()
        readableDatabase.rawQuery(
            "SELECT id, itemId, skillId, rubricId, total, grade, tierTone, dimensionScoresJson, " +
                "flagsJson, cardJson, model, createdAt FROM analyses WHERE itemId = ? ORDER BY id DESC",
            arrayOf(itemId.toString())
        ).use { c ->
            while (c.moveToNext()) {
                val dimMap = LinkedHashMap<String, Int>()
                runCatching {
                    val o = JSONObject(c.getString(7) ?: "{}")
                    val it = o.keys()
                    while (it.hasNext()) {
                        val k = it.next()
                        dimMap[k] = o.optInt(k, -1)
                    }
                }
                out.add(
                    AnalysisRecord(
                        id = c.getLong(0),
                        itemId = c.getLong(1),
                        skillId = c.getString(2) ?: "",
                        rubricId = c.getString(3) ?: "",
                        total = c.getInt(4),
                        grade = c.getString(5) ?: "",
                        tierTone = TierTone.fromKey(c.getString(6) ?: "neutral"),
                        dimensionScores = dimMap,
                        flags = parseStrArray(c.getString(8)),
                        card = runCatching { JSONObject(c.getString(9) ?: "{}") }.getOrDefault(JSONObject()),
                        model = c.getString(10) ?: "",
                        createdAt = c.getLong(11)
                    )
                )
            }
        }
        return out
    }

    fun radar(sinceMs: Long, byAuthor: Boolean): List<RadarRow> {
        data class Acc(
            val appName: String,
            var count: Int = 0,
            var scored: Int = 0,
            var sumScore: Int = 0,
            var excellent: Int = 0,
            var low: Int = 0,
            val flags: HashMap<String, Int> = HashMap()
        )
        val map = LinkedHashMap<String, Acc>()
        val sql = "SELECT i.appName, i.author, i.url, a.total, a.tierTone, a.flagsJson FROM items i " +
            "LEFT JOIN analyses a ON a.id = (SELECT id FROM analyses WHERE itemId = i.id ORDER BY id DESC LIMIT 1) " +
            "WHERE i.createdAt >= ? AND a.id IS NOT NULL AND a.grade != '未分析' ORDER BY i.createdAt DESC"
        readableDatabase.rawQuery(sql, arrayOf(sinceMs.toString())).use { c ->
            while (c.moveToNext()) {
                val app = (c.getString(0) ?: "").ifBlank { "分享" }
                val author = (c.getString(1) ?: "").trim()
                val url = (c.getString(2) ?: "").trim()
                val total = c.getInt(3)
                val tone = TierTone.fromKey(c.getString(4) ?: "neutral")
                val key = if (byAuthor) author.ifBlank { domainOf(url) } else app
                if (key.isBlank()) continue
                val acc = map.getOrPut(key) { Acc(app) }
                acc.count++
                if (total >= 0) {
                    acc.scored++
                    acc.sumScore += total
                    if (tone == TierTone.EXCELLENT) acc.excellent++
                    if (tone == TierTone.LOW) acc.low++
                }
                for (f in parseStrArray(c.getString(5))) {
                    acc.flags[f] = (acc.flags[f] ?: 0) + 1
                }
            }
        }
        return map.entries.map { (k, acc) ->
            RadarRow(
                key = k,
                appName = acc.appName,
                count = acc.count,
                scoredCount = acc.scored,
                avgScore = if (acc.scored > 0) acc.sumScore / acc.scored else -1,
                excellentCount = acc.excellent,
                lowCount = acc.low,
                topFlag = acc.flags.maxByOrNull { it.value }?.key.orEmpty()
            )
        }.sortedWith(compareByDescending<RadarRow> { it.count }.thenByDescending { it.avgScore })
    }

    fun mediaPaths(): Set<String> {
        val out = HashSet<String>()
        readableDatabase.rawQuery("SELECT mediaPathsJson FROM items", null).use { c ->
            while (c.moveToNext()) out.addAll(parseStrArray(c.getString(0)))
        }
        return out
    }

    private fun parseStrArray(raw: String?): List<String> {
        if (raw.isNullOrBlank()) return emptyList()
        return try {
            val arr = JSONArray(raw)
            List(arr.length()) { arr.optString(it) }.filter { it.isNotBlank() }
        } catch (_: Exception) {
            emptyList()
        }
    }

    private fun domainOf(url: String): String {
        if (url.isBlank()) return ""
        return runCatching { URL(url).host.removePrefix("www.") }.getOrDefault("")
    }
}
