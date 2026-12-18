package com.jarvis.pocket.data

import android.content.Context

/** 「进入 App 时自动读一次」开关。默认关，避免后台误读与意外消耗 token；需要可在设置里打开。 */
object AutoRead {

    private fun sp(ctx: Context) = ctx.getSharedPreferences("jarvis", Context.MODE_PRIVATE)

    fun enabled(ctx: Context): Boolean = sp(ctx).getBoolean("auto_read", false)

    fun setEnabled(ctx: Context, on: Boolean) {
        sp(ctx).edit().putBoolean("auto_read", on).apply()
    }
}
