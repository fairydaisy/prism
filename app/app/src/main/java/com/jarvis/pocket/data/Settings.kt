package com.jarvis.pocket.data

import android.content.Context

/** 当前生效的模型连接信息（由 Presets 里选中的那条推导出来）。 */
data class Cfg(val baseUrl: String, val apiKey: String, val model: String) {
    val ready: Boolean get() = apiKey.isNotBlank() && baseUrl.isNotBlank()
}

/**
 * 兼容层：以前的代码只认 Settings.get()/save()。
 * 现在真正的数据在 Presets（多条配置，能切换），这里读/写「当前选中」的那一条。
 */
object Settings {

    fun get(ctx: Context): Cfg {
        val p = Presets.current(ctx)
        return Cfg(p.baseUrl, p.apiKey, p.model)
    }

    fun save(ctx: Context, cfg: Cfg) {
        val p = Presets.current(ctx)
        Presets.upsert(
            ctx,
            p.copy(
                baseUrl = cfg.baseUrl,
                apiKey = cfg.apiKey,
                model = cfg.model
            )
        )
    }

    /** 可选的远端解析服务（Agent-Reach / xiaohongshu-mcp 之类桥在自己电脑上）。 */
    fun parseEndpoint(ctx: Context): String =
        ctx.getSharedPreferences("jarvis", Context.MODE_PRIVATE)
            .getString("parse_endpoint", "") ?: ""

    fun setParseEndpoint(ctx: Context, v: String) {
        ctx.getSharedPreferences("jarvis", Context.MODE_PRIVATE).edit()
            .putString("parse_endpoint", v.trim()).apply()
    }

    /** 知乎未登录一律 403/跳首页；用户从浏览器复制的 Cookie 粘这里就能抓。 */
    fun zhihuCookie(ctx: Context): String =
        SecretBox.unseal(
            ctx,
            ctx.getSharedPreferences("jarvis", Context.MODE_PRIVATE)
                .getString("zhihu_cookie", "") ?: ""
        )

    fun setZhihuCookie(ctx: Context, v: String) {
        ctx.getSharedPreferences("jarvis", Context.MODE_PRIVATE).edit()
            .putString("zhihu_cookie", SecretBox.seal(ctx, v.trim())).apply()
    }

    /** 小红书同理：不登录会重定向到 /login，正文一个字都不给。 */
    fun xhsCookie(ctx: Context): String =
        SecretBox.unseal(
            ctx,
            ctx.getSharedPreferences("jarvis", Context.MODE_PRIVATE)
                .getString("xhs_cookie", "") ?: ""
        )

    fun setXhsCookie(ctx: Context, v: String) {
        ctx.getSharedPreferences("jarvis", Context.MODE_PRIVATE).edit()
            .putString("xhs_cookie", SecretBox.seal(ctx, v.trim())).apply()
    }

    /** 按链接所属站点挑对应的 Cookie。 */
    fun cookieFor(ctx: Context, url: String): String {
        val u = url.lowercase()
        return when {
            u.contains("zhihu") -> zhihuCookie(ctx)
            u.contains("xiaohongshu") || u.contains("xhslink") -> xhsCookie(ctx)
            else -> ""
        }
    }
}
