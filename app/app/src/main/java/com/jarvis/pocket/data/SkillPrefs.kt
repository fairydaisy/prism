package com.jarvis.pocket.data

import android.content.Context

/**
 * 技能的「默认」与「上次使用」记录。
 * 放在这里而不是 Settings，是为了不碰配置结构（老用户升级不受影响）。
 */
object SkillPrefs {

    private fun sp(ctx: Context) =
        ctx.getSharedPreferences("jarvis", Context.MODE_PRIVATE)

    /** 用户显式设为默认的技能 id；空串表示没设过 */
    fun defaultSkill(ctx: Context): String =
        sp(ctx).getString("default_skill", "") ?: ""

    fun setDefaultSkill(ctx: Context, id: String) {
        sp(ctx).edit().putString("default_skill", id).apply()
    }

    /** 上次实际跑过的技能，用来让「喂一条」的 Spinner 记住选择 */
    fun lastSkill(ctx: Context): String =
        sp(ctx).getString("last_skill", "") ?: ""

    fun setLastSkill(ctx: Context, id: String) {
        sp(ctx).edit().putString("last_skill", id).apply()
    }
}
