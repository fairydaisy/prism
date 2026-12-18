package com.jarvis.pocket.pet

import android.os.Handler
import android.view.MotionEvent
import android.view.View

/**
 * 桌宠手势状态机：拖动、480ms 长按、240ms 单/双击消歧。
 */
class PetGestures(
    private val handler: Handler,
    private val touchSlopPx: Int,
    private val currentPos: () -> Pair<Int, Int>,
    private val onDrag: (x: Int, y: Int) -> Unit,
    private val onDragStart: () -> Unit,
    private val onPress: (down: Boolean) -> Unit,
    private val onLongPress: () -> Unit,
    private val onSingleTap: () -> Unit,
    private val onDoubleTap: () -> Unit,
    private val isBusyOrMenu: () -> Boolean
) : View.OnTouchListener {

    companion object {
        private const val DOUBLE_TAP_MS = 240L
        private const val LONG_PRESS_MS = 480L
    }

    private var downX = 0f
    private var downY = 0f
    private var startX = 0
    private var startY = 0
    private var dragging = false
    private var longPressed = false
    private var pendingSingleTap: Runnable? = null
    private var pendingLongPress: Runnable? = null

    fun cancelAll() {
        pendingLongPress?.let { handler.removeCallbacks(it) }
        pendingLongPress = null
        pendingSingleTap?.let { handler.removeCallbacks(it) }
        pendingSingleTap = null
    }

    private fun cancelLongPress() {
        pendingLongPress?.let { handler.removeCallbacks(it) }
        pendingLongPress = null
    }

    private fun cancelPendingTap() {
        pendingSingleTap?.let { handler.removeCallbacks(it) }
        pendingSingleTap = null
    }

    override fun onTouch(v: View?, e: MotionEvent): Boolean {
        when (e.action) {
            MotionEvent.ACTION_DOWN -> {
                downX = e.rawX
                downY = e.rawY
                val pos = currentPos()
                startX = pos.first
                startY = pos.second
                dragging = false
                longPressed = false
                onPress(true)
                cancelLongPress()
                val lpTask = Runnable {
                    longPressed = true
                    onPress(false)
                    cancelPendingTap()
                    onLongPress()
                }
                pendingLongPress = lpTask
                handler.postDelayed(lpTask, LONG_PRESS_MS)
                return true
            }
            MotionEvent.ACTION_MOVE -> {
                val dx = e.rawX - downX
                val dy = e.rawY - downY
                if (Math.abs(dx) > touchSlopPx || Math.abs(dy) > touchSlopPx) {
                    if (!dragging) onDragStart()
                    dragging = true
                    cancelLongPress()
                }
                if (dragging) {
                    onDrag(startX + dx.toInt(), startY + dy.toInt())
                }
                return true
            }
            MotionEvent.ACTION_UP -> {
                onPress(false)
                cancelLongPress()
                if (!dragging && !longPressed) dispatchTap()
                return true
            }
            MotionEvent.ACTION_CANCEL -> {
                onPress(false)
                cancelLongPress()
                return true
            }
            else -> return false
        }
    }

    private fun dispatchTap() {
        if (isBusyOrMenu()) {
            cancelPendingTap()
            onSingleTap()
            return
        }
        if (pendingSingleTap != null) {
            cancelPendingTap()
            onDoubleTap()
            return
        }
        val task = Runnable {
            pendingSingleTap = null
            onSingleTap()
        }
        pendingSingleTap = task
        handler.postDelayed(task, DOUBLE_TAP_MS)
    }
}
