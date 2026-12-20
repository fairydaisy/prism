package com.jarvis.pocket.v2.net

import com.jarvis.pocket.v2.domain.verify.SearchConfig
import com.jarvis.pocket.v2.domain.verify.SearchEvidence
import com.jarvis.pocket.v2.domain.verify.SearchProviderKind
import com.jarvis.pocket.v2.util.Logx
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL

object WebSearchClient {

    private const val CONNECT_TIMEOUT_MS = 7000
    private const val READ_TIMEOUT_MS = 10000

    fun search(query: String, cfg: SearchConfig): List<SearchEvidence> {
        val q = query.trim()
        if (q.isBlank() || !cfg.isReady) return emptyList()
        return try {
            when (cfg.kind) {
                SearchProviderKind.NONE -> emptyList()
                SearchProviderKind.TAVILY -> searchTavily(q, cfg)
                SearchProviderKind.BOCHA -> searchBocha(q, cfg)
                SearchProviderKind.CUSTOM -> searchCustom(q, cfg)
            }
        } catch (e: Exception) {
            Logx.i("web search skipped (${cfg.kind.name}): ${e.message}")
            emptyList()
        }
    }

    private fun searchTavily(query: String, cfg: SearchConfig): List<SearchEvidence> {
        val body = JSONObject()
            .put("api_key", cfg.apiKey)
            .put("query", query)
            .put("search_depth", "basic")
            .put("max_results", 3)
            .toString()
        val resp = postJson("https://api.tavily.com/search", body, null) ?: return emptyList()
        val arr = JSONObject(resp).optJSONArray("results") ?: return emptyList()
        val out = ArrayList<SearchEvidence>()
        for (i in 0 until arr.length()) {
            val o = arr.optJSONObject(i) ?: continue
            val url = o.optString("url").trim()
            if (url.isBlank()) continue
            out.add(
                SearchEvidence(
                    title = o.optString("title", url).trim(),
                    url = url,
                    snippet = o.optString("content", "").trim()
                )
            )
        }
        return out
    }

    private fun searchBocha(query: String, cfg: SearchConfig): List<SearchEvidence> {
        val body = JSONObject()
            .put("query", query)
            .put("count", 3)
            .put("summary", true)
            .toString()
        val resp = postJson("https://api.bochaai.com/v1/web-search", body, cfg.apiKey) ?: return emptyList()
        val arr = JSONObject(resp)
            .optJSONObject("data")
            ?.optJSONObject("webPages")
            ?.optJSONArray("value") ?: return emptyList()
        val out = ArrayList<SearchEvidence>()
        for (i in 0 until arr.length()) {
            val o = arr.optJSONObject(i) ?: continue
            val url = o.optString("url").trim()
            if (url.isBlank()) continue
            val snippet = o.optString("summary").ifBlank { o.optString("snippet") }.trim()
            out.add(
                SearchEvidence(
                    title = o.optString("name", url).trim(),
                    url = url,
                    snippet = snippet
                )
            )
        }
        return out
    }

    private fun searchCustom(query: String, cfg: SearchConfig): List<SearchEvidence> {
        val body = JSONObject()
            .put("query", query)
            .put("count", 3)
            .toString()
        val resp = postJson(cfg.baseUrl.trim(), body, cfg.apiKey.ifBlank { null }) ?: return emptyList()
        val root = JSONObject(resp)
        val arr = root.optJSONArray("results") ?: root.optJSONArray("items") ?: return emptyList()
        val out = ArrayList<SearchEvidence>()
        for (i in 0 until arr.length()) {
            val o = arr.optJSONObject(i) ?: continue
            val url = o.optString("url").trim()
            if (url.isBlank()) continue
            val snippet = o.optString("snippet").ifBlank { o.optString("content") }.trim()
            out.add(
                SearchEvidence(
                    title = o.optString("title", url).ifBlank { o.optString("name", url) }.trim(),
                    url = url,
                    snippet = snippet
                )
            )
        }
        return out
    }

    private fun postJson(endpoint: String, jsonBody: String, bearerToken: String?): String? {
        val conn = URL(endpoint).openConnection() as HttpURLConnection
        return try {
            conn.requestMethod = "POST"
            conn.connectTimeout = CONNECT_TIMEOUT_MS
            conn.readTimeout = READ_TIMEOUT_MS
            conn.doOutput = true
            conn.setRequestProperty("Content-Type", "application/json; charset=utf-8")
            conn.setRequestProperty("Accept", "application/json")
            if (!bearerToken.isNullOrBlank()) {
                conn.setRequestProperty("Authorization", "Bearer $bearerToken")
            }
            conn.outputStream.use { it.write(jsonBody.toByteArray(Charsets.UTF_8)) }
            if (conn.responseCode !in 200..299) {
                Logx.i("web search HTTP ${conn.responseCode}")
                return null
            }
            conn.inputStream.bufferedReader(Charsets.UTF_8).use { it.readText() }
        } finally {
            conn.disconnect()
        }
    }
}
