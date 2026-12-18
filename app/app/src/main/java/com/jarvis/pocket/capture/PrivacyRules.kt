package com.jarvis.pocket.capture

/**
 * 纯 Kotlin 读屏隐私拦截、敏感字段脱敏与连拍 OCR 重复判定规则（便于纯 JVM 单元测试）。
 */
object PrivacyRules {

    const val WECHAT_PKG = "com.tencent.mm"

    val WECHAT_ARTICLE_CLASSES = listOf(
        "WebViewUI", "MMWebView", "TmplWebView", "BrandService", "BizTimeLine", "MpUI", "AppBrand"
    )
    val WECHAT_BLOCKED_CLASSES = listOf(
        "LauncherUI", "ChattingUI", "ContactInfo", "Wallet", "Pay", "SnsTimeLine", "FTSMainUI", "Remittance"
    )
    val WECHAT_CHAT_MARKERS = setOf(
        "切换到按住说话", "按住 说话", "按住说话", "更多功能按钮，已折叠", "表情", "微信支付"
    )

    private val sensitiveIdRe = Regex(
        "(?i)(password|passwd|pwd|verify|verification|captcha|otp|smscode|sms_code|bankcard|cardnum|idcard|id_card)",
        RegexOption.IGNORE_CASE
    )
    private val sensitiveWordsRe = Regex("(密码|支付密码|验证码|银行卡号|卡号|身份证号|身份证|手机号|手机号码)")
    private val phoneRe = Regex("(?<!\\d)1[3-9]\\d{9}(?!\\d)")
    private val idRe = Regex("(?<!\\d)\\d{17}[\\dXx](?!\\d)")
    private val bankRe = Regex("(?<!\\d)\\d{16,19}(?!\\d)")

    fun isWeChatBlockedClass(cls: String): Boolean {
        if (cls.isBlank()) return false
        return WECHAT_BLOCKED_CLASSES.any { cls.contains(it, ignoreCase = true) }
    }

    fun isWeChatArticleClass(cls: String): Boolean {
        if (cls.isBlank()) return false
        if (isWeChatBlockedClass(cls)) return false
        return WECHAT_ARTICLE_CLASSES.any { cls.contains(it, ignoreCase = true) }
    }

    fun isSensitiveViewId(viewId: String): Boolean {
        if (viewId.isBlank()) return false
        return sensitiveIdRe.containsMatchIn(viewId)
    }

    fun isSensitiveText(t: String): Boolean {
        if (t.length < 2) return false
        if (sensitiveWordsRe.containsMatchIn(t)) return true
        if (phoneRe.containsMatchIn(t)) return true
        if (idRe.containsMatchIn(t)) return true
        if (bankRe.containsMatchIn(t)) return true
        return false
    }

    /** 连续两页 OCR 归一化文本相似度 >= 85% 视为同一屏未翻页。 */
    fun isNearlySame(a: String, b: String): Boolean {
        if (a == b) return true
        val minLen = Math.min(a.length, b.length)
        val maxLen = Math.max(a.length, b.length)
        if (maxLen == 0 || minLen * 100 / maxLen < 85) return false
        val setA = a.chunked(3).toSet()
        val setB = b.chunked(3).toSet()
        if (setA.isEmpty() || setB.isEmpty()) return false
        val inter = setA.count { it in setB }
        return inter * 100 / Math.max(setA.size, setB.size) >= 85
    }
}
