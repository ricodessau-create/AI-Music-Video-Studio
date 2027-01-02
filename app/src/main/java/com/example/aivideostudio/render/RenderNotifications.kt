package com.example.aivideostudio.render

import android.app.Notification
import android.content.Context
import android.content.pm.ServiceInfo
import androidx.core.app.NotificationCompat
import androidx.work.ForegroundInfo

object RenderNotifications {

    const val CHANNEL_ID = "render_progress_channel"
    const val NOTIFICATION_ID = 4201

    fun buildNotification(context: Context, contentText: String, progressPercent: Int, title: String = "Musikvideo wird erstellt"): Notification {
        return NotificationCompat.Builder(context, CHANNEL_ID)
            .setContentTitle(title)
            .setContentText(contentText)
            .setSmallIcon(android.R.drawable.ic_menu_camera)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setProgress(100, progressPercent.coerceIn(0, 100), progressPercent <= 0)
            .build()
    }

    fun buildForegroundInfo(
        context: Context,
        contentText: String,
        progressPercent: Int,
        title: String = "Musikvideo wird erstellt",
        id: Int = NOTIFICATION_ID
    ): ForegroundInfo {
        val notification = buildNotification(context, contentText, progressPercent, title)
        return ForegroundInfo(
            id,
            notification,
            ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC
        )
    }
}
