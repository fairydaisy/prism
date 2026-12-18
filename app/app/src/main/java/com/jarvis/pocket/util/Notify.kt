package com.jarvis.pocket.util

import android.Manifest
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.core.content.ContextCompat
import com.jarvis.pocket.R
import com.jarvis.pocket.skill.Result
import com.jarvis.pocket.ui.CardActivity

/**
 * 分析完成后的轻量系统通知回执：点一下直达卡片页，静音不打扰。
 */
object Notify {

    private const val CHANNEL_ID = "jarvis_result"
    private const val CHANNEL_NAME = "分析结果"

    fun showResult(ctx: Context, res: Result, titleHint: String = "") {
        if (res.itemId <= 0) return
        if (Build.VERSION.SDK_INT >= 33 &&
            ContextCompat.checkSelfPermission(ctx, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
        ) {
            return
        }
        try {
            val nm = ctx.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
            if (Build.VERSION.SDK_INT >= 26) {
                val ch = NotificationChannel(
                    CHANNEL_ID,
                    CHANNEL_NAME,
                    NotificationManager.IMPORTANCE_DEFAULT
                ).apply {
                    description = "大肥鱼完成内容分析后的轻量回执"
                    setSound(null, null)
                    enableVibration(false)
                }
                nm.createNotificationChannel(ch)
            }
            val scorePart = if (res.total >= 0) "${res.total}分 · ${res.grade}" else res.grade.ifBlank { "分析完成" }
            val title = if (titleHint.isNotBlank()) "$scorePart｜${titleHint.take(24)}" else "大肥鱼 · $scorePart"
            val body = res.oneLine.ifBlank { "点开查看完整认知解剖" }

            val intent = Intent(ctx, CardActivity::class.java).apply {
                putExtra("itemId", res.itemId)
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP)
            }
            val pi = PendingIntent.getActivity(
                ctx,
                (res.itemId and 0x7fffffff).toInt(),
                intent,
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
            )
            val n = NotificationCompat.Builder(ctx, CHANNEL_ID)
                .setSmallIcon(R.drawable.ic_eye)
                .setContentTitle(title)
                .setContentText(body)
                .setStyle(NotificationCompat.BigTextStyle().bigText(body))
                .setContentIntent(pi)
                .setAutoCancel(true)
                .setSilent(true)
                .build()
            nm.notify((res.itemId and 0x7fffffff).toInt(), n)
        } catch (e: Exception) {
            Logx.e("发通知失败：${e.message}")
        }
    }
}
