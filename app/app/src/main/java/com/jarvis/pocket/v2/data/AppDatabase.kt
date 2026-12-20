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
    SQLiteOpenHelper(ctx.applicationContext, "jarvis_v2.db", null, 1) {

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
    }

    override fun onUpgrade(db: SQLiteDatabase, oldVersion: Int, newVersion: Int) {}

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
        bump()
    }

    fun updateFormattedText(itemId: Long, formatted: String) {
        val cv = ContentValues().apply { put("formattedText", formatted) }
        writableDatabase.update("items", cv, "id = ?", arrayOf(itemId.toString()))
        bump()
    }

    fun updateTitle(itemId: Long, title: String) {
        val clean = title.trim()
        if (clean.isBlank()) return
        val cv = ContentValues().apply { put("title", clean.take(60)) }
        writableDatabase.update("items", cv, "id = ?", arrayOf(itemId.toString()))
        bump()
    }

    fun setFav(itemId: Long, fav: Boolean) {
        writableDatabase.execSQL(
            "UPDATE items SET fav = ? WHERE id = ?",
            arrayOf(if (fav) 1 else 0, itemId)
        )
        bump()
    }

    fun deleteItem(itemId: Long) {
        writableDatabase.beginTransaction()
        try {
            writableDatabase.delete("analyses", "itemId = ?", arrayOf(itemId.toString()))
            writableDatabase.delete("items", "id = ?", arrayOf(itemId.toString()))
            writableDatabase.setTransactionSuccessful()
        } finally {
            writableDatabase.endTransaction()
        }
        bump()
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
                val card = runCatching { JSONObject(c.getString(18)) }.getOrNull()
                out.add(
                    ArchiveItem(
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
                        latestFlags = parseStrArray(c.getString(17))
                    )
                )
            }
        }
        return out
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
