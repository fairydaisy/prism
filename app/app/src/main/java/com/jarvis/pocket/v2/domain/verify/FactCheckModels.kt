package com.jarvis.pocket.v2.domain.verify

enum class SearchProviderKind(
    val label: String,
    val badge: String,
    val isNativeLlmSearch: Boolean = false
) {
    NONE("主模型常识体检（默认）", "零额外配置 · 复用当前对话模型 · 不编造链接", false),
    QWEN_SEARCH("通义千问联网", "DashScope · enable_search", true),
    ZHIPU_SEARCH("智谱 GLM 联网", "BigModel · web_search", true),
    KIMI_SEARCH("Kimi 联网搜索", "Moonshot · \$web_search", true),
    TAVILY("Tavily 搜索", "1000 次/月免费", false),
    BOCHA("博查中文搜索", "中文资料友好", false),
    CUSTOM("自定义搜索接口", "POST JSON", false)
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
            SearchProviderKind.QWEN_SEARCH,
            SearchProviderKind.ZHIPU_SEARCH,
            SearchProviderKind.KIMI_SEARCH,
            SearchProviderKind.TAVILY,
            SearchProviderKind.BOCHA -> apiKey.isNotBlank()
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
            sb.append("\n\n【常识与科学共识体检（离线事实核查）】\n")
            if (attemptedWebSearch) {
                sb.append("本次尝试实时联网检索但未命中可靠参考资料。")
            } else {
                sb.append("当前未启用实时联网搜索源，由主对话模型执行常识与科学共识体检。")
            }
            if (claims.isNotEmpty()) {
                sb.append("\n重点体检声明：").append(claims.joinToString("；")).append('\n')
            }
            sb.append("严禁声称「已联网核查」或编造任何 URL/出处链接。")
            sb.append("\n请结合已有科学共识与统计逻辑，在 sections 中新增键名 \"待核查清单\"：")
            sb.append("逐条指出是否存在违背共识、伪科学、偷换相关性或缺少一手数据的问题，标注可验证性等级（高/中/低），并给出 1–2 个供用户自行核实的关键词或权威数据库方向。")
        }
        return sb.toString()
    }
}
