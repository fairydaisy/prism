package com.jarvis.pocket.pet

import com.jarvis.pocket.skill.Result
import java.util.Calendar

/**
 * 吃到什么 → 什么表情。
 * 素材取自 VPet 风格的表情包（dsh-pet，MIT），文件名就是心情。
 */
object Mood {

    const val GOOD = "eat_good.png"
    const val NORMAL = "eat_normal.png"
    const val MEH = "eat_meh.png"
    const val JUNK = "eat_junk.png"
    const val TOXIC = "eat_toxic.png"
    const val FAIL = "fail.png"
    const val LONG = "long.png"
    const val SLEEP = "sleep.png"
    const val ALERT = "alert.png"
    const val PROUD = "proud.png"

    /** 「正在读/正在嚼」：有 thinking.png 就用它，没有就回落到 base.png（配合转圈显示进度）。 */
    const val WORKING = "thinking.png"

    fun pick(r: Result?, charCount: Int): String {
        if (r == null) return FAIL
        val hour = Calendar.getInstance().get(Calendar.HOUR_OF_DAY)
        if (hour >= 23 || hour < 8) return SLEEP
        if (r.error != null && r.local) return FAIL
        if (r.total < 0) return if (charCount > 8000) LONG else FAIL
        if (charCount > 8000) return LONG
        val flags = r.flags.size
        return when {
            r.grade == "高营养" && flags <= 1 && charCount > 1500 -> PROUD
            r.grade == "高营养" -> GOOD
            r.grade == "正餐" -> NORMAL
            r.grade == "快餐" -> MEH
            else -> if (flags >= 4) TOXIC else JUNK
        }
    }

    /** 用户点「喂一条」之后、结果还没出来时先摆个表情。 */
    fun thinking(): String = WORKING
}
