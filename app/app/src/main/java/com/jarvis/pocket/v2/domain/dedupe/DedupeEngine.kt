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
    val createdAt: Long,
    val textSample: String = ""
)

object DedupeEngine {

    const val WINDOW_MS = 24L * 3600L * 1000L
    const val MIN_EFFECTIVE_CHARS = 120
    const val MIN_NEAR_DUPE_CHARS = 60
    const val NEAR_DUPE_TEXT_THRESHOLD = 0.70
    const val NEAR_DUPE_WITH_SAME_TITLE_THRESHOLD = 0.38
    const val NEAR_DUPE_TITLE_THRESHOLD = 0.80
    private const val HASH_PREFIX = "s2:"
    private val GENERIC_TITLES = setOf("图片内容", "无标题", "（无标题）", "未命名", "分享内容")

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

    fun normalizedCompact(s: String): String =
        s.lowercase().replace(Regex("[\\s\\p{P}\\p{S}]+"), "")

    fun shingleJaccard(a: String, b: String, k: Int = 3): Double {
        val na = normalizedCompact(a)
        val nb = normalizedCompact(b)
        if (na.isEmpty() || nb.isEmpty()) return 0.0
        if (na == nb) return 1.0
        if (na.length < k || nb.length < k) {
            return if (na == nb) 1.0 else 0.0
        }
        val setA = HashSet<String>(na.length)
        for (i in 0..na.length - k) setA.add(na.substring(i, i + k))
        val setB = HashSet<String>(nb.length)
        for (i in 0..nb.length - k) setB.add(nb.substring(i, i + k))
        var inter = 0
        for (s in setA) if (s in setB) inter++
        val union = setA.size + setB.size - inter
        return if (union <= 0) 0.0 else inter.toDouble() / union.toDouble()
    }

    fun titleSimilarity(a: String, b: String): Double {
        val na = normalizedCompact(a)
        val nb = normalizedCompact(b)
        if (na.length < 8 || nb.length < 8) return 0.0
        if (na == nb) return 1.0
        val shorter = if (na.length <= nb.length) na else nb
        val longer = if (na.length <= nb.length) nb else na
        if (shorter.length >= 8 && longer.contains(shorter)) return 1.0
        return shingleJaccard(na, nb, k = 2)
    }

    fun match(
        rawUrl: String,
        cleanText: String,
        candidates: List<DedupeCandidate>,
        nowMs: Long,
        windowMs: Long = WINDOW_MS,
        title: String = ""
    ): DuplicateHit? {
        val targetUrl = canonicalUrl(rawUrl)
        val hashEligible = isEligibleForHashDedupe(cleanText)
        val targetHash = if (hashEligible) fingerprint(cleanText) else ""
        val minTime = nowMs - windowMs
        val cleanOkForNear = !ContentCleaner.isLikelyBoilerplateShell(cleanText) &&
            effectiveChars(cleanText) >= MIN_NEAR_DUPE_CHARS
        val validTargetTitle = title.trim().takeIf { it !in GENERIC_TITLES && normalizedCompact(it).length >= 8 }.orEmpty()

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

            // 规则 3：双方均无 URL 时（如小红书/知乎读屏），正文优先查重；绝不因仅标题相同而误拦不同回答
            if (targetUrl.isBlank() && candUrl.isBlank()) {
                val candPrimary = extractPrimaryBody(c.textSample)
                val targetPrimary = extractPrimaryBody(cleanText)
                val candBodyStripped = stripLeadingTitle(candPrimary, c.title)
                val targetBodyStripped = stripLeadingTitle(targetPrimary, title)
                val candBodyForNear = if (effectiveChars(candBodyStripped) >= 20) candBodyStripped else candPrimary
                val targetBodyForNear = if (effectiveChars(targetBodyStripped) >= 20) targetBodyStripped else targetPrimary

                val bothBodyValid = cleanOkForNear &&
                    c.textSample.isNotBlank() &&
                    effectiveChars(c.textSample) >= MIN_NEAR_DUPE_CHARS &&
                    effectiveChars(candBodyForNear) >= MIN_NEAR_DUPE_CHARS &&
                    effectiveChars(targetBodyForNear) >= MIN_NEAR_DUPE_CHARS

                val bodySim = if (bothBodyValid) {
                    maxOf(
                        shingleJaccard(targetBodyForNear, candBodyForNear),
                        shingleJaccard(targetPrimary, candPrimary)
                    )
                } else {
                    0.0
                }
                val rawSim = if (cleanOkForNear && c.textSample.isNotBlank() && effectiveChars(c.textSample) >= MIN_NEAR_DUPE_CHARS) {
                    // 仅在双方未带相同问题标题前缀时兜底全文本比较，防止短回答因共享长问题标题被误判
                    val targetNorm = normalizedCompact(cleanText)
                    val candNorm = normalizedCompact(c.textSample)
                    val sharesTitle = validTargetTitle.isNotBlank() &&
                        c.title.trim().let { it !in GENERIC_TITLES && normalizedCompact(it).length >= 8 } &&
                        titleSimilarity(validTargetTitle, c.title.trim()) >= NEAR_DUPE_TITLE_THRESHOLD
                    if (sharesTitle) 0.0 else if (targetNorm.isNotEmpty() && candNorm.isNotEmpty()) shingleJaccard(cleanText, c.textSample) else 0.0
                } else {
                    0.0
                }
                val effectiveSim = maxOf(bodySim, rawSim)

                val validCandTitle = c.title.trim().takeIf { it !in GENERIC_TITLES && normalizedCompact(it).length >= 8 }.orEmpty()
                val nearTitleMatch = validTargetTitle.isNotBlank() &&
                    validCandTitle.isNotBlank() &&
                    titleSimilarity(validTargetTitle, validCandTitle) >= NEAR_DUPE_TITLE_THRESHOLD

                val hitStrongBody = effectiveSim >= NEAR_DUPE_TEXT_THRESHOLD
                val hitSameTitleAndBody = nearTitleMatch && bodySim >= NEAR_DUPE_WITH_SAME_TITLE_THRESHOLD
                if (hitStrongBody || hitSameTitleAndBody) {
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
        }
        return null
    }

    private fun stripLeadingTitle(text: String, title: String): String {
        val tNorm = normalizedCompact(title)
        if (tNorm.length < 6) return text
        val trimmed = text.trimStart()
        val sample = trimmed.take(minOf(trimmed.length, title.length + 40))
        val sNorm = normalizedCompact(sample)
        if (!sNorm.startsWith(tNorm)) return text
        // 按紧凑字符数映射回原始索引
        var count = 0
        var idx = 0
        while (idx < trimmed.length && count < tNorm.length) {
            val ch = trimmed[idx].lowercaseChar()
            if (ch.isLetterOrDigit()) count++
            idx++
        }
        return trimmed.substring(idx).trimStart(' ', '\t', '\n', '：', ':', '？', '?', '—', '-', '·')
    }

    private fun extractPrimaryBody(text: String): String {
        val marker = "【笔记正文】"
        val ocrMarker = "【图片文字】"
        val start = text.indexOf(marker)
        if (start < 0) return text
        val after = text.substring(start + marker.length)
        val end = after.indexOf(ocrMarker)
        return (if (end >= 0) after.substring(0, end) else after).trim()
    }
}
