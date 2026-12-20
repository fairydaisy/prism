package com.jarvis.pocket.v2.domain.dedupe

import com.jarvis.pocket.v2.domain.clean.ContentCleaner
import com.jarvis.pocket.v2.domain.model.DuplicateHit
import java.net.URI
import java.security.MessageDigest

/**
 * 纯 Kotlin 双维度防误判去重引擎：
 * 1. 若两条记录均存在有效 canonicalUrl 且互不相同 → 绝不判重（根治「知乎 A 误判 B 已分析」）；
 * 2. 相同 canonicalUrl 且在去重时间窗内 → 判重；
 * 3. 无 URL 冲突时，仅对清洗后有效字数 >= 120 且非壳子文案的条目比较 SHA-256 指纹。
 */
data class DedupeCandidate(
    val itemId: Long,
    val canonicalUrl: String,
    val contentHash: String,
    val title: String,
    val summary: String,
    val createdAt: Long
)

object DedupeEngine {

    const val WINDOW_MS = 24L * 3600L * 1000L
    const val MIN_EFFECTIVE_CHARS = 120
    private const val HASH_PREFIX = "s2:"

    private val trackingParams = setOf(
        "utm_source", "utm_medium", "utm_campaign", "utm_term", "utm_content", "utm_id",
        "utm_oi", "utm_psn", "utm_division", "share_code", "xsec_token", "xsec_source",
        "source", "from", "isappinstalled", "scene", "subscene", "clicktime", "enterid",
        "vd_source", "spm_id_from", "from_source", "share_from", "share_tag", "sessionid",
        "poc_token", "hybrid_search_source", "hybrid_search_extra",
        "si", "pp", "feature", "share_medium", "share_plat", "buvid", "unique_k", "bbid"
    )

    private val keepParams = setOf(
        "__biz", "mid", "idx", "sn", "id", "p", "article_id", "question_id", "answer_id"
    )

    fun canonicalUrl(rawUrl: String): String {
        val trimmed = rawUrl.trim()
        if (trimmed.isBlank()) return ""
        return try {
            val u = URI(trimmed)
            val scheme = (u.scheme ?: "https").lowercase()
            if (scheme != "http" && scheme != "https") return ""
            val host = (u.host ?: return "").lowercase().removePrefix("www.")
            var path = (u.rawPath ?: "").trimEnd('/')
            if (path.isEmpty()) path = "/"

            // 知乎 / YouTube / B站移动与短链统一规范化
            val normHost = when (host) {
                "m.zhihu.com" -> "zhihu.com"
                "m.youtube.com" -> "youtube.com"
                "m.bilibili.com" -> "bilibili.com"
                else -> host
            }

            if (normHost == "youtu.be" && path.length > 1) {
                val vid = path.removePrefix("/").substringBefore('/')
                if (vid.isNotBlank()) return "youtube.com/watch?v=$vid"
            }

            val query = u.rawQuery.orEmpty()
            val keptQuery = if (query.isBlank()) "" else {
                query.split('&')
                    .mapNotNull { pair ->
                        val k = pair.substringBefore('=').lowercase()
                        if (k.isBlank()) return@mapNotNull null
                        if (k in trackingParams) return@mapNotNull null
                        // 微信/常规页保留核心定位参数，非跟踪参数全部保留并按 key 排序
                        if (normHost.contains("mp.weixin.qq.com") && k !in keepParams) return@mapNotNull null
                        pair
                    }
                    .sorted()
                    .joinToString("&")
            }
            val base = "$normHost$path"
            if (keptQuery.isEmpty()) base else "$base?$keptQuery"
        } catch (_: Exception) {
            trimmed.substringBefore('#').trimEnd('/').lowercase()
        }
    }

    fun fingerprint(cleanText: String): String {
        val norm = cleanText
            .replace("\r\n", "\n")
            .replace('\r', '\n')
            .replace(Regex("\\s+"), " ")
            .trim()
        val digest = MessageDigest.getInstance("SHA-256").digest(norm.toByteArray(Charsets.UTF_8))
        val sb = StringBuilder(HASH_PREFIX.length + 32)
        sb.append(HASH_PREFIX)
        for (i in 0 until minOf(16, digest.size)) {
            val b = digest[i].toInt() and 0xFF
            sb.append(Character.forDigit(b ushr 4, 16))
            sb.append(Character.forDigit(b and 0x0F, 16))
        }
        return sb.toString()
    }

    fun effectiveChars(cleanText: String): Int =
        cleanText.replace(Regex("\\s+"), "").length

    fun isEligibleForHashDedupe(cleanText: String): Boolean {
        if (ContentCleaner.isLikelyBoilerplateShell(cleanText)) return false
        return effectiveChars(cleanText) >= MIN_EFFECTIVE_CHARS
    }

    fun match(
        rawUrl: String,
        cleanText: String,
        candidates: List<DedupeCandidate>,
        nowMs: Long,
        windowMs: Long = WINDOW_MS
    ): DuplicateHit? {
        val targetUrl = canonicalUrl(rawUrl)
        val hashEligible = isEligibleForHashDedupe(cleanText)
        val targetHash = if (hashEligible) fingerprint(cleanText) else ""
        val minTime = nowMs - windowMs

        for (c in candidates) {
            if (c.createdAt < minTime) continue
            val candUrl = c.canonicalUrl.ifBlank { canonicalUrl("") }

            // 规则 1：两端均有明确 URL 且 URL 不同 → 绝非同一篇文章，跳过！
            if (targetUrl.isNotBlank() && candUrl.isNotBlank()) {
                if (targetUrl == candUrl) {
                    return DuplicateHit(
                        itemId = c.itemId,
                        createdAt = c.createdAt,
                        agoMs = (nowMs - c.createdAt).coerceAtLeast(0L),
                        title = c.title,
                        summary = c.summary,
                        matchedByUrl = true
                    )
                }
                continue
            }

            // 规则 2：无 URL 冲突时，仅当有效正文 >= 120 字且指纹一致才判重
            if (hashEligible && c.contentHash.isNotBlank() && c.contentHash == targetHash) {
                return DuplicateHit(
                    itemId = c.itemId,
                    createdAt = c.createdAt,
                    agoMs = (nowMs - c.createdAt).coerceAtLeast(0L),
                    title = c.title,
                    summary = c.summary,
                    matchedByUrl = false
                )
            }
        }
        return null
    }
}
