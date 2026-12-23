package com.jarvis.pocket.v2.domain.clean

/**
 * 纯 Kotlin 原文清洗与排版器（零 Android 依赖）：
 * 1. 剥离知乎/小红书/B站/公众号/抖音的点赞、收藏、评论计数、导航壳子、IP 属地、引流尾注；
 * 2. 合并屏幕抓取/OCR 产生的碎片短行，还原清晰自然段落；
 * 3. 提供无障碍节点屏幕坐标过滤规则，避免状态栏与底栏按钮混入正文。
 */
data class CleanedContent(
    val cleanText: String,
    val rawText: String,
    val removedNoiseCount: Int,
    val effectiveCharCount: Int
)

object ContentCleaner {

    private val exactNoiseWords = setOf(
        "首页", "关注", "已关注", "回关", "粉丝", "推荐", "热榜", "发现", "消息", "我的", "购物",
        "写回答", "邀请回答", "好问题", "添加评论", "查看全部回答", "查看更多回答", "展开阅读全文",
        "阅读全文", "查看原文", "打开App", "打开APP", "下载知乎", "打开知乎", "立即打开", "App内打开",
        "点赞", "赞同", "已赞同", "喜欢", "收藏", "已收藏", "转发", "分享", "评论", "举报", "踩",
        "不感兴趣", "跳过", "关闭", "返回", "搜索", "全部评论", "按热度", "按时间", "默认排序",
        "双指缩放", "左右滑动查看更多", "点击放大", "长按保存", "赞赏", "投币", "一键三连", "三连",
        "发弹幕", "倍速", "选集", "全屏", "在看", "划线", "笔记", "听全文", "朗读"
    )

    private val regexNoiseLines = listOf(
        Regex("^(赞同|点赞|赞|喜欢|收藏|评论|转发|分享|浏览|阅读|播放|在看|推荐)\\s*[:：]?\\s*[\\d.,]+[万wWkK+＋]?$"),
        Regex("^[\\d.,]+\\s*[万wWkK+＋]?\\s*(人赞同|赞同了该回答|赞同|人喜欢|点赞|次播放|播放|浏览|阅读|评论|条评论|收藏|转发|分享|热度)$"),
        Regex("^[\\d.,]+\\s*[万wWkK+＋]?$"),
        Regex("^查看全部\\s*\\d+\\s*(个回答|条评论|条回复).*"),
        Regex("^(编辑于|发布于|修改于)\\s*\\d{2,4}[-/.年].*"),
        Regex("^IP\\s*属地\\s*[:：]?\\s*\\S+$", RegexOption.IGNORE_CASE),
        Regex("^作者\\s*[:：]?\\s*\\S{1,20}$"),
        Regex("^(点击|长按|扫码|关注).*?(公众号|小红书|作者|主页|福利|领券).*"),
        Regex("^图片[,，\\s].*"),
        Regex("^【第\\s*\\d+\\s*页】$"),
        Regex("^\\d{1,2}:\\d{2}\\s*/\\s*\\d{1,2}:\\d{2}$"),
        Regex("^\\d{1,2}[-/]\\d{1,2}(\\s+\\d{1,2}:\\d{2})?$"),
        Regex("^—{3,}$|^-{3,}$|^={3,}$"),
        Regex("^.{1,10}(按钮已选中|按钮未选中|已选中|未选中|选项卡|按钮)$")
    )

    private val inlineMetricTail = Regex(
        "\\s+(?:赞同|点赞|赞|喜欢|收藏|评论|转发|分享)\\s*[:：]?\\s*[\\d.,]+[万wWkK+＋]?(?=\\s|$)"
    )

    private val boilerplateShellTokens = listOf(
        "请登录", "立即登录", "安全验证", "请完成安全验证", "滑动拼图", "点击完成验证",
        "网络异常", "页面不存在", "内容已被删除", "开启无障碍"
    )

    /** 屏幕抓取坐标过滤器：使用与阅读区的纵坐标交集，避免跨屏长段落被误杀。 */
    fun isWithinReadingBounds(rectTop: Int, rectBottom: Int, screenHeight: Int): Boolean {
        if (screenHeight <= 0) return true
        val topCut = (screenHeight * 0.085f).toInt()
        val bottomCut = (screenHeight * 0.91f).toInt()
        if (rectBottom <= rectTop) return rectTop in topCut..bottomCut
        val overlap = minOf(rectBottom, bottomCut) - maxOf(rectTop, topCut)
        return overlap > 0
    }

    /** 横向视口过滤器：剔除 ViewPager2 预加载在屏外的相邻回答/帖子节点，防止标题与正文串页。 */
    fun isWithinHorizontalViewport(rectLeft: Int, rectRight: Int, screenWidth: Int): Boolean {
        if (screenWidth <= 0) return true
        if (rectRight <= rectLeft) return false
        val vis = minOf(rectRight, screenWidth) - maxOf(rectLeft, 0)
        if (vis <= 0) return false
        val needed = minOf(rectRight - rectLeft, screenWidth) / 3
        return vis >= maxOf(1, needed)
    }

    /** 标题栏抓屏区间：保留顶部 3.5%~15% 的折叠标题（如知乎问题标题）。 */
    fun isWithinHeaderTitleBounds(rectTop: Int, rectBottom: Int, screenHeight: Int): Boolean {
        if (screenHeight <= 0) return false
        val topCut = (screenHeight * 0.035f).toInt()
        val bottomCut = (screenHeight * 0.15f).toInt()
        if (rectBottom <= rectTop) return rectTop in topCut..bottomCut
        val overlap = minOf(rectBottom, bottomCut) - maxOf(rectTop, topCut)
        return overlap > 0
    }

    private val titleChromeWords = setOf(
        "知乎", "小红书", "哔哩哔哩", "bilibili", "抖音", "微博", "微信", "公众号",
        "写回答", "关注", "已关注", "搜索", "分享", "收藏", "返回", "更多", "评论", "推荐", "热榜"
    )

    private val titleNoiseSubstrings = listOf(
        "大家都在搜", "搜你想看", "知乎热榜", "知乎盐选", "回答了问题", "赞同了", "关注了",
        "粉丝", "位答主", "IP属地", "IP 属地", "认证", "专栏", "相关推荐", "广告",
        "按钮已选中", "按钮未选中", "已选中", "未选中", "选项卡",
        "加入购物车", "立即购买", "领券购买", "领券下单", "回到顶部", "返回顶部",
        "店铺首页", "进店逛逛", "客服消息", "购物车"
    )

    fun pickBestTitle(headerLines: List<String>, bodyText: String, appHint: String = ""): String {
        fun cleanCandidate(raw: String): String = raw
            .replace(Regex("\\s+"), " ")
            .trim()
            .trimStart('#', '【', ' ')
            .trimEnd('】', ' ')

        fun isTruncated(s: String): Boolean = s.endsWith("...") || s.endsWith("…")

        fun isSectionLabel(s: String): Boolean =
            s == "笔记正文" || s == "图片文字" || s == "【笔记正文】" || s == "【图片文字】"

        fun usable(s: String, maxLen: Int): Boolean {
            if (s.length !in 6..maxLen) return false
            if (isSectionLabel(s)) return false
            if (s in titleChromeWords || s.equals(appHint, ignoreCase = true)) return false
            if (isLikelyNoiseLine(s)) return false
            if (titleNoiseSubstrings.any { s.contains(it, ignoreCase = true) }) return false
            if (s.startsWith("作者") || s.startsWith("编辑于") || s.startsWith("发布于")) return false
            if (Regex("^\\d{1,2}:\\d{2}$").matches(s)) return false
            return true
        }

        // 小红书详情页顶栏放的是作者昵称与关注按钮，跳过 headerLines，直接从图片下方正文提取真实标题
        val isXhs = appHint.contains("小红书")
        if (!isXhs) {
            val cleanedHeaders = headerLines.map(::cleanCandidate)
            cleanedHeaders.firstOrNull { (it.endsWith('？') || it.endsWith('?')) && !isTruncated(it) && usable(it, 70) }?.let { return it }
            cleanedHeaders.firstOrNull { !isTruncated(it) && usable(it, 60) }?.let { return it }
            cleanedHeaders.firstOrNull { (it.endsWith('？') || it.endsWith('?')) && usable(it, 70) }?.let { return it }
            cleanedHeaders.firstOrNull { usable(it, 60) }?.let { return it }
        }

        val topBodyLines = bodyText.lineSequence().map(::cleanCandidate)
            .filter { it.isNotBlank() && !isSectionLabel(it) }
            .take(if (isXhs) 12 else 8)
            .toList()
        topBodyLines.firstOrNull { (it.endsWith('？') || it.endsWith('?')) && !isTruncated(it) && usable(it, 70) }?.let { return it }
        topBodyLines.firstOrNull { !isTruncated(it) && usable(it, 48) }?.let { return it }
        return topBodyLines.firstOrNull { usable(it, 48) }.orEmpty()
    }

    /**
     * 互补合并「无障碍正文树」与「OCR/视觉提取文字」，绝不因为某一方更短而丢弃另一方。
     * 若一方已被另一方大幅覆盖（去除空白后包含或重合度极高），只保留较长一方避免重复。
     */
    fun mergeBodyAndOcr(treeBody: String, ocrText: String, appHint: String = ""): String {
        val tree = treeBody.trim()
        val ocr = ocrText.trim()
        if (tree.isBlank()) return ocr
        if (ocr.isBlank()) return tree

        val normTree = tree.replace(Regex("[\\s\\p{P}]"), "")
        val normOcr = ocr.replace(Regex("[\\s\\p{P}]"), "")
        if (normTree.isNotEmpty() && normOcr.isNotEmpty()) {
            if (normTree.contains(normOcr)) return tree
            if (normOcr.contains(normTree)) return ocr
            val shorter = if (normTree.length <= normOcr.length) normTree else normOcr
            val longer = if (normTree.length <= normOcr.length) normOcr else normTree
            if (shorter.length >= 24) {
                var hits = 0
                val step = maxOf(1, shorter.length / 40)
                var total = 0
                var i = 0
                while (i + 4 <= shorter.length) {
                    total++
                    if (longer.contains(shorter.substring(i, i + 4))) hits++
                    i += step
                }
                if (total > 0 && hits.toDouble() / total >= 0.78) {
                    return if (tree.length >= ocr.length) tree else ocr
                }
            }
        }
        return if (appHint.contains("小红书")) {
            "【笔记正文】\n$tree\n\n【图片文字】\n$ocr"
        } else {
            "$tree\n\n$ocr"
        }
    }

    /** 判断无障碍抓到的标题是否偏弱、被截断或疑似与正文串台，若是则允许 AI 回填纠正。 */
    fun isLikelyWeakOrTruncatedTitle(title: String, bodyText: String): Boolean {
        val t = title.trim()
        if (t.isBlank() || t.length < 6 || t == "图片内容") return true
        if (t.endsWith("...") || t.endsWith("…")) return true
        if (t.startsWith("作者") || t.startsWith("来源") || t.startsWith("回复")) return true
        if (listOf("粉丝", "赞同", "关注", "大家都在搜", "搜你想看", "按钮", "已选中", "未选中", "选项卡").any { t.contains(it) }) return true
        if (bodyText.length >= 80 && !t.endsWith('？') && !t.endsWith('?')) {
            val head = bodyText.take(800).replace(Regex("[\\s\\p{P}]"), "")
            val tNorm = t.replace(Regex("[\\s\\p{P}]"), "")
            if (tNorm.length >= 4 && head.length >= 20) {
                var overlap = false
                for (i in 0 until tNorm.length - 1) {
                    if (head.contains(tNorm.substring(i, i + 2))) {
                        overlap = true
                        break
                    }
                }
                if (!overlap) return true
            }
        }
        return false
    }

    fun isLikelyNoiseLine(line: String): Boolean {
        val t = line.trim()
        if (t.isEmpty()) return false
        if (t in exactNoiseWords) return true
        if (t.length <= 2 && t.all { !it.isLetterOrDigit() || it.isDigit() }) return true
        return regexNoiseLines.any { it.matches(t) }
    }

    fun isLikelyBoilerplateShell(cleanText: String): Boolean {
        val compact = cleanText.replace(Regex("\\s+"), "")
        if (compact.length < 180 && boilerplateShellTokens.count { compact.contains(it) } >= 2) {
            return true
        }
        return false
    }

    fun clean(rawText: String, sourceHint: String = ""): CleanedContent {
        val normalized = rawText
            .replace("\r\n", "\n")
            .replace('\r', '\n')
            .replace('\u00A0', ' ')

        val rawLines = normalized.split('\n')
        val kept = ArrayList<String>(rawLines.size)
        var removed = 0
        val seenShort = HashSet<String>()

        for (rawLine in rawLines) {
            var line = rawLine.replace(Regex("[ \\t]+"), " ").trim()
            if (line.isEmpty()) {
                if (kept.isNotEmpty() && kept.last().isNotEmpty()) kept.add("")
                continue
            }
            // 剥离行尾附带的互动计数碎片
            line = line.replace(inlineMetricTail, "").trim()
            if (line.isEmpty() || isLikelyNoiseLine(line)) {
                removed++
                continue
            }
            // 针对特定平台常见引导语
            if (sourceHint.contains("知乎") && (line == "写下你的评论..." || line == "还没有评论")) {
                removed++
                continue
            }
            if (sourceHint.contains("小红书") && (line.startsWith("说点什么") || line == "笔记作者")) {
                removed++
                continue
            }
            // 屏幕连拍/节点重复产生的极短重复UI词去重（长段落不去重）
            if (line.length <= 18 && !seenShort.add(line)) {
                removed++
                continue
            }
            kept.add(line)
        }

        val paragraphs = mergeBrokenLines(kept)
        val result = paragraphs.joinToString("\n\n").trim()
        val effective = result.replace(Regex("\\s+"), "").length
        return CleanedContent(
            cleanText = result,
            rawText = rawText.trim(),
            removedNoiseCount = removed,
            effectiveCharCount = effective
        )
    }

    private fun mergeBrokenLines(lines: List<String>): List<String> {
        val out = ArrayList<String>()
        val buf = StringBuilder()

        fun flush() {
            val s = buf.toString().trim()
            if (s.isNotEmpty()) out.add(s)
            buf.setLength(0)
        }

        for (line in lines) {
            if (line.isEmpty()) {
                flush()
                continue
            }
            if (isHeadingOrListItem(line)) {
                flush()
                out.add(line)
                continue
            }
            if (buf.isEmpty()) {
                buf.append(line)
            } else {
                val prev = buf.toString()
                val lastChar = prev.lastOrNull()
                val endsSentence = lastChar != null && lastChar in charArrayOf('。', '！', '？', '.', '!', '?', '：', ':', '」', '”')
                if (endsSentence && prev.length >= 24) {
                    flush()
                    buf.append(line)
                } else {
                    val joiner = if (isAsciiJoin(prev.last(), line.first())) " " else ""
                    buf.append(joiner).append(line)
                }
            }
        }
        flush()
        return out
    }

    private fun isHeadingOrListItem(line: String): Boolean {
        if (line.startsWith("#") || line.startsWith("【")) return true
        if (Regex("^([0-9一二三四五六七八九十]+[\\.、\\)]|[-•*])\\s*\\S+").matches(line)) return true
        return false
    }

    private fun isAsciiJoin(a: Char, b: Char): Boolean =
        a.code in 33..126 && b.code in 33..126
}
