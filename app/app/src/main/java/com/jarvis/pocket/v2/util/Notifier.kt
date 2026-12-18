package com.jarvis.pocket.v2.util

import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.core.content.ContextCompat
import com.jarvis.pocket.v2.R
import com.jarvis.pocket.v2.domain.model.AnalyzeResult
import com.jarvis.pocket.v2.ui.MainActivity

object Notifier {

    private const val CHANNEL_ID = "jarvis_v2_results"
    const val EXTRA_ITEM_ID = "extra_item_id"

    fun showResult(ctx: Context, res: AnalyzeResult, sourceName: String) {
        if (Build.VERSION.SDK_INT >= 33 &&
            ContextCompat.checkSelfPermission(ctx, android.Manifest.permission.POST_NOTIFICATIONS)
            != PackageManager.PERMISSION_GRANTED
        ) {
            return
        }
        val nm = ctx.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        if (Build.VERSION.SDK_INT >= 26) {
            val ch = NotificationChannel(CHANNEL_ID, "分析结果", NotificationManager.IMPORTANCE_DEFAULT)
            nm.createNotificationChannel(ch)
        }
        val intent = Intent(ctx, MainActivity::class.java).apply {
            putExtra(EXTRA_ITEM_ID, res.itemId)
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP)
        }
        val pi = PendingIntent.getActivity(
            ctx,
            res.itemId.toInt(),
            intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        val title = if (res.total >= 0) "${sourceName.ifBlank { "内容" }} · ${res.total} ${res.grade}"
        else "${sourceName.ifBlank { "内容" }} · ${res.skillName.ifBlank { "已完成" }}"
        val n = NotificationCompat.Builder(ctx, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_launcher_foreground)
            .setContentTitle(title)
            .setContentText(res.oneLine.ifBlank { "点击查看详情卡片" })
            .setContentIntent(pi)
            .setAutoCancel(true)
            .build()
        nm.notify(res.itemId.toInt().coerceAtLeast(1), n)
    }
}
