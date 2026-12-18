package com.jarvis.pocket.capture

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class PrivacyGuardTest {

    @Test
    fun `wechat blocks chat and wallet classes and allows webview article classes`() {
        assertFalse(PrivacyRules.isWeChatArticleClass("com.tencent.mm.ui.LauncherUI"))
        assertFalse(PrivacyRules.isWeChatArticleClass("com.tencent.mm.ui.chatting.ChattingUI"))
        assertFalse(PrivacyRules.isWeChatArticleClass("com.tencent.mm.plugin.wallet.ui.WalletUI"))
        assertFalse(PrivacyRules.isWeChatArticleClass("com.tencent.mm.plugin.sns.ui.SnsTimeLineUI"))

        assertTrue(PrivacyRules.isWeChatBlockedClass("com.tencent.mm.ui.chatting.ChattingUI"))
        assertTrue(PrivacyRules.isWeChatArticleClass("com.tencent.mm.plugin.webview.ui.tools.WebViewUI"))
        assertTrue(PrivacyRules.isWeChatArticleClass("com.tencent.mm.plugin.brandservice.ui.timeline.preload.ui.TmplWebViewTooLMpUI"))
    }

    @Test
    fun `sensitive text and view ids are redacted`() {
        assertTrue(PrivacyRules.isSensitiveViewId("com.app:id/et_password_input"))
        assertTrue(PrivacyRules.isSensitiveViewId("otp_verify_code"))
        assertFalse(PrivacyRules.isSensitiveViewId("com.app:id/article_title"))

        assertTrue(PrivacyRules.isSensitiveText("您的验证码是 839201"))
        assertTrue(PrivacyRules.isSensitiveText("联系手机 13812345678"))
        assertTrue(PrivacyRules.isSensitiveText("身份证号 11010119900101123X"))
        assertTrue(PrivacyRules.isSensitiveText("卡号 6222021234567890123"))
        assertFalse(PrivacyRules.isSensitiveText("这是一篇关于统计学与样本偏差的科普文章。"))
    }

    @Test
    fun `isNearlySame detects duplicate OCR pages`() {
        val p1 = "小红书图文笔记第一页讲述如何在日常生活中避免消费主义陷阱以及建立理性预算"
        val p1Dup = "小红书图文笔记第一页讲述如何在日常生活中避免消费主义陷阱以及建立理性预算1"
        val p2 = "完全不同的第二页内容展示具体家庭每月收支明细表和储蓄率统计数据结果"
        assertTrue(PrivacyRules.isNearlySame(p1, p1Dup))
        assertFalse(PrivacyRules.isNearlySame(p1, p2))
    }
}
