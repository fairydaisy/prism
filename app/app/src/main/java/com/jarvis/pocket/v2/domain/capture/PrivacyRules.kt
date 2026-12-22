package com.jarvis.pocket.v2.domain.capture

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

    val ECOMMERCE_BLOCKED_CLASSES = listOf(
        "Pay", "Cashier", "Checkout", "Order", "Address", "Cart",
        "Wallet", "Alipay", "Settlement", "Refund", "Login", "Auth", "Verify"
    )
    val ECOMMERCE_SENSITIVE_MARKERS = setOf(
        "确认订单", "提交订单", "立即支付", "去结算", "确认付款", "实付款",
        "收货地址", "新增收货地址", "订单详情", "订单编号", "免密支付",
        "Place your order", "Shipping address", "Proceed to checkout"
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

    fun isEcommerceBlockedClass(cls: String): Boolean {
        if (cls.isBlank()) return false
        return ECOMMERCE_BLOCKED_CLASSES.any { cls.contains(it, ignoreCase = true) }
    }

    fun hasEcommerceSensitiveMarker(texts: Collection<String>): Boolean {
        if (texts.isEmpty()) return false
        return texts.any { t ->
            val trimmed = t.trim()
            trimmed.isNotEmpty() && ECOMMERCE_SENSITIVE_MARKERS.any { marker ->
                trimmed.equals(marker, ignoreCase = true) || trimmed.contains(marker, ignoreCase = true)
            }
        }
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

    fun isNearlySame(a: String, b: String): Boolean {
        if (a == b) return true
        val minLen = minOf(a.length, b.length)
        val maxLen = maxOf(a.length, b.length)
        if (maxLen == 0 || minLen * 100 / maxLen < 85) return false
        val setA = a.chunked(3).toSet()
        val setB = b.chunked(3).toSet()
        if (setA.isEmpty() || setB.isEmpty()) return false
        val inter = setA.count { it in setB }
        return inter * 100 / maxOf(setA.size, setB.size) >= 85
    }
}
