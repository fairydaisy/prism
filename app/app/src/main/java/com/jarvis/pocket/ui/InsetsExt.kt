package com.jarvis.pocket.ui

import android.view.View
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat

/**
 * 使用 AndroidX WindowInsetsCompat 安全适配状态栏/导航栏/小窗边距，替代脆弱的反射 dimen 读取。
 */
fun View.applySystemBarsPadding(
    extraLeft: Int = 0,
    extraTop: Int = 0,
    extraRight: Int = 0,
    extraBottom: Int = 0
) {
    ViewCompat.setOnApplyWindowInsetsListener(this) { v, insets ->
        val bars = insets.getInsets(
            WindowInsetsCompat.Type.systemBars() or WindowInsetsCompat.Type.displayCutout()
        )
        v.setPadding(
            bars.left + extraLeft,
            bars.top + extraTop,
            bars.right + extraRight,
            bars.bottom + extraBottom
        )
        insets
    }
    ViewCompat.requestApplyInsets(this)
}
