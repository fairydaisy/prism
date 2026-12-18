package com.jarvis.pocket.data

import android.content.Context

/** 看图模型（OpenAI 兼容多模态端点）。没配就只存图不出分；支持直接复用当前主模型。 */
data class VisionCfg(
    val baseUrl: String,
    val apiKey: String,
    val model: String,
    val reuseMain: Boolean = false
) {
    val ready: Boolean get() = apiKey.isNotBlank() && baseUrl.isNotBlank()
}

object Vision {
    private const val SP = "jarvis"
    private const val K_REUSE = "vision_reuse_main"

    /** 读取本地存储的原始配置（不解析 reuseMain 映射），供设置弹窗回显和备份导出使用。 */
    fun raw(ctx: Context): VisionCfg {
        val p = ctx.getSharedPreferences(SP, Context.MODE_PRIVATE)
        return VisionCfg(
            p.getString("vision_base", "") ?: "",
            SecretBox.unseal(ctx, p.getString("vision_key", "") ?: ""),
            p.getString("vision_model", "") ?: "",
            p.getBoolean(K_REUSE, false)
        )
    }

    /** 获取实际生效的看图配置：若勾选「复用主模型」，动态返回当前主模型配置。 */
    fun get(ctx: Context): VisionCfg {
        val r = raw(ctx)
        if (!r.reuseMain) return r
        val m = Settings.get(ctx)
        return VisionCfg(m.baseUrl, m.apiKey, m.model, reuseMain = true)
    }

    fun save(ctx: Context, c: VisionCfg) {
        ctx.getSharedPreferences(SP, Context.MODE_PRIVATE).edit()
            .putString("vision_base", c.baseUrl.trim())
            .putString("vision_key", SecretBox.seal(ctx, c.apiKey.trim()))
            .putString("vision_model", c.model.trim())
            .putBoolean(K_REUSE, c.reuseMain)
            .apply()
    }

    fun preset(): VisionCfg = VisionCfg(
        "https://dashscope.aliyuncs.com/compatible-mode/v1",
        "",
        "qwen-vl-plus"
    )
}
