package com.jarvis.pocket.v2.net

import com.jarvis.pocket.v2.domain.net.UrlGuard
import com.jarvis.pocket.v2.domain.verify.SearchConfig
import com.jarvis.pocket.v2.domain.verify.SearchEvidence
import com.jarvis.pocket.v2.domain.verify.SearchProviderKind
import com.jarvis.pocket.v2.util.Logx
import org.json.JSONArray
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL

object WebSearchClient {

    private const val CONNECT_TIMEOUT_MS = 7000
    private const val READ_TIMEOUT_MS = 18000

    fun search(query: String, cfg: SearchConfig): List<SearchEvidence> {
        val q = query.trim()
        if (q.isBlank() || !cfg.isReady) return emptyList()
        return try {
            when (cfg.kind) {
                SearchProviderKind.NONE -> emptyList()
                SearchProviderKind.QWEN_SEARCH -> searchQwen(q, cfg)
                SearchProviderKind.ZHIPU_SEARCH -> searchZhipu(q, cfg)
                SearchProviderKind.KIMI_SEARCH -> searchKimi(q, cfg)
                SearchProviderKind.TAVILY -> searchTavily(q, cfg)
                SearchProviderKind.BOCHA -> searchBocha(q, cfg)
                SearchProviderKind.CUSTOM -> searchCustom(q, cfg)
            }
        } catch (e: Exception) {
            Logx.i("web search skipped (${cfg.kind.name}): ${e.message}")
            emptyList()
        }
    }

    private fun searchQwen(query: String, cfg: SearchConfig): List<SearchEvidence> {
        val endpoint = cfg.baseUrl.trim().ifBlank { "https://dashscope.aliyuncs.com/compatible-mode/v1" }
            .trimEnd('/') + "/chat/completions"
        val body = JSONObject()
            .put("model", "qwen-plus")
            .put(
                "messages",
                JSONArray().put(
                    JSONObject().put("role", "user")
                        .put("content", "请联网检索以下主题并给出简洁事实摘要：$query")
                )
            )
            .put("enable_search", true)
            .put(
                "search_options",
                JSONObject()
                    .put("enable_source", true)
                    .put("enable_citation", false)
            )
            .put("max_tokens", 500)
            .put("temperature", 0.0)
            .toString()
        val resp = postJson(endpoint, body, cfg.apiKey) ?: return emptyList()
        val root = JSONObject(resp)
        val out = ArrayList<SearchEvidence>()
        val results = root.optJSONObject("search_info")?.optJSONArray("search_results")
        if (results != null) {
            for (i in 0 until results.length()) {
                val o = results.optJSONObject(i) ?: continue
                val url = o.optString("url").trim()
                if (!url.startsWith("http")) continue
                out.add(
                    SearchEvidence(
                        title = o.optString("title", url).ifBlank { o.optString("site_name", url) }.trim(),
                        url = url,
                        snippet = o.optString("summary").ifBlank { o.optString("snippet") }.trim()
                    )
                )
                if (out.size >= 4) break
            }
        }
        if (out.isEmpty()) {
            val content = root.optJSONArray("choices")?.optJSONObject(0)
                ?.optJSONObject("message")?.optString("content").orEmpty()
            extractVerifiedUrls(content).forEach { u ->
                out.add(SearchEvidence(u, u, content.take(240)))
            }
        }
        return out
    }

    private fun searchZhipu(query: String, cfg: SearchConfig): List<SearchEvidence> {
        val body = JSONObject()
            .put("search_query", query)
            .put("search_engine", "search_std")
            .put("count", 4)
            .toString()
        val resp = postJson("https://open.bigmodel.cn/api/paas/v4/web_search", body, cfg.apiKey) ?: return emptyList()
        val arr = JSONObject(resp).optJSONArray("search_result") ?: return emptyList()
        val out = ArrayList<SearchEvidence>()
        for (i in 0 until arr.length()) {
            val o = arr.optJSONObject(i) ?: continue
            val url = o.optString("link").ifBlank { o.optString("url") }.trim()
            if (!url.startsWith("http")) continue
            out.add(
                SearchEvidence(
                    title = o.optString("title", url).trim(),
                    url = url,
                    snippet = o.optString("content").ifBlank { o.optString("media") }.trim()
                )
            )
        }
        return out
    }

    private fun searchKimi(query: String, cfg: SearchConfig): List<SearchEvidence> {
        val endpoint = cfg.baseUrl.trim().ifBlank { "https://api.moonshot.cn/v1" }
            .trimEnd('/') + "/chat/completions"
        val tools = JSONArray().put(
            JSONObject()
                .put("type", "builtin_function")
                .put("function", JSONObject().put("name", "\$web_search"))
        )
        val messages = JSONArray().put(
            JSONObject().put("role", "user")
                .put("content", "请用联网搜索核查以下内容，只列出真实来源标题、https链接和摘要：$query")
        )
        val step1Body = JSONObject()
            .put("model", "moonshot-v1-8k")
            .put("messages", messages)
            .put("tools", tools)
            .put("temperature", 0.0)
            .put("max_tokens", 500)
            .toString()
        val resp1 = postJson(endpoint, step1Body, cfg.apiKey) ?: return emptyList()
        val choice1 = JSONObject(resp1).optJSONArray("choices")?.optJSONObject(0) ?: return emptyList()
        val msg1 = choice1.optJSONObject("message") ?: return emptyList()
        var finalContent = msg1.optString("content").orEmpty()
        val toolCalls = msg1.optJSONArray("tool_calls")
        if (toolCalls != null && toolCalls.length() > 0 && choice1.optString("finish_reason") == "tool_calls") {
            messages.put(msg1)
            for (i in 0 until toolCalls.length()) {
                val tc = toolCalls.optJSONObject(i) ?: continue
                val id = tc.optString("id")
                val fn = tc.optJSONObject("function") ?: continue
                val args = fn.optString("arguments", "{}")
                messages.put(
                    JSONObject()
                        .put("role", "tool")
                        .put("tool_call_id", id)
                        .put("name", fn.optString("name", "\$web_search"))
                        .put("content", args)
                )
            }
            val step2Body = JSONObject()
                .put("model", "moonshot-v1-8k")
                .put("messages", messages)
                .put("tools", tools)
                .put("temperature", 0.0)
                .put("max_tokens", 600)
                .toString()
            val resp2 = postJson(endpoint, step2Body, cfg.apiKey) ?: return emptyList()
            finalContent = JSONObject(resp2).optJSONArray("choices")?.optJSONObject(0)
                ?.optJSONObject("message")?.optString("content").orEmpty()
        }
        val urls = extractVerifiedUrls(finalContent)
        return urls.take(4).map { u -> SearchEvidence(u, u, finalContent.take(240)) }
    }

    private fun extractVerifiedUrls(text: String): List<String> {
        return Regex("https://[A-Za-z0-9._~:/?#\\[\\]@!$&'()*+,;=%-]+")
            .findAll(text)
            .map { it.value.trimEnd('.', ',', ')', ']', '>', '。', '，', '）') }
            .distinct()
            .take(5)
            .toList()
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
        if (!bearerToken.isNullOrBlank()) {
            UrlGuard.validateCredentialUrl(endpoint)?.let { err ->
                Logx.i("web search blocked unsafe url: $err")
                return null
            }
        }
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
