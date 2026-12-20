package com.jarvis.pocket.v2.domain.verify

enum class SearchProviderKind(val label: String, val badge: String) {
    NONE("未配置", "本地核查清单 · 不伪造链接"),
    TAVILY("Tavily 搜索", "1000 次/月免费"),
    BOCHA("博查中文搜索", "中文资料友好"),
    CUSTOM("自定义搜索接口", "POST JSON")
}

data class SearchConfig(
    val kind: SearchProviderKind = SearchProviderKind.NONE,
    val baseUrl: String = "",
    val apiKey: String = "",
    val autoFactCheck: Boolean = false
) {
    val isReady: Boolean
        get() = when (kind) {
            SearchProviderKind.NONE -> false
            SearchProviderKind.TAVILY, SearchProviderKind.BOCHA -> apiKey.isNotBlank()
            SearchProviderKind.CUSTOM -> baseUrl.startsWith("http")
        }
}

data class SearchEvidence(
    val title: String,
    val url: String,
    val snippet: String
)

object FactCheckHelper {

    fun buildPromptBlock(
        claims: List<String>,
        evidences: List<SearchEvidence>,
        attemptedWebSearch: Boolean
    ): String {
        val sb = StringBuilder()
        if (evidences.isNotEmpty()) {
            sb.append("\n\n【联网核查参考资料（系统已实时检索）】\n")
            if (claims.isNotEmpty()) {
                sb.append("待核查关键声明：").append(claims.joinToString("；")).append("\n")
            }
            evidences.forEachIndexed { idx, ev ->
                sb.append(idx + 1).append(". ").append(ev.title)
                    .append("\n   来源：").append(ev.url)
                    .append("\n   摘要：").append(ev.snippet.take(260)).append("\n")
            }
            sb.append("请严格对照上述检索结果核验正文声明，在 sections 中新增键名 \"核查结论\"，逐条标注「已证实 / 存疑 / 与资料矛盾」，")
            sb.append("并在 JSON 中额外输出 \"verifySources\":[{\"title\":\"标题\",\"url\":\"链接\"}]（只能引用上方提供的真实链接，严禁编造 URL）。")
        } else {
            sb.append("\n\n【事实核查约束】\n")
            if (attemptedWebSearch) {
                sb.append("本次尝试联网检索但未命中可靠参考资料。")
            } else {
                sb.append("当前未启用外部联网搜索源。")
            }
            sb.append("严禁声称「已联网核查」或编造任何 URL/出处链接。")
            sb.append("请在 sections 中新增键名 \"待核查清单\"：评估核心声明的可验证性等级（高/中/低），并给出 1–2 个供用户自行核实的关键词或权威数据库方向。")
        }
        return sb.toString()
    }
}
