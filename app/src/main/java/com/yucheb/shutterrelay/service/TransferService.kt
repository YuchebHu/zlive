package com.yucheb.shutterrelay.service

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.os.Build
import android.os.IBinder
import androidx.core.app.NotificationCompat
import androidx.core.content.ContextCompat
import com.yucheb.shutterrelay.MainActivity
import com.yucheb.shutterrelay.R
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withTimeoutOrNull

class TransferService : Service() {

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        createChannel()
        // Must happen within a few seconds of startForegroundService, even before onStartCommand.
        startForeground(NOTIFICATION_ID, buildNotification("正在准备传输…", 0, 0))
        foregroundStarted.value = true
    }

    override fun onDestroy() {
        foregroundStarted.value = false
        super.onDestroy()
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action) {
            ACTION_START -> {
                val text = intent.getStringExtra(EXTRA_TEXT) ?: "正在传输…"
                startForeground(NOTIFICATION_ID, buildNotification(text, 0, 0))
            }
            ACTION_STOP -> {
                stopForeground(STOP_FOREGROUND_REMOVE)
                stopSelf()
            }
            else -> {
                startForeground(NOTIFICATION_ID, buildNotification("正在传输…", 0, 0))
            }
        }
        return START_NOT_STICKY
    }

    private fun createChannel() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val channel = NotificationChannel(
                CHANNEL_ID,
                "文件传输",
                NotificationManager.IMPORTANCE_LOW,
            ).apply {
                description = "显示相机文件传输进度"
                setShowBadge(false)
            }
            getSystemService(NotificationManager::class.java).createNotificationChannel(channel)
        }
    }

    private fun buildNotification(text: String, progress: Int, max: Int): Notification {
        val open = PendingIntent.getActivity(
            this,
            0,
            Intent(this, MainActivity::class.java),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
        val builder = NotificationCompat.Builder(this, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_launcher_foreground)
            .setContentTitle("快门快传")
            .setContentText(text)
            .setContentIntent(open)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setPriority(NotificationCompat.PRIORITY_LOW)
        if (max > 0) builder.setProgress(max, progress, false)
        return builder.build()
    }

    companion object {
        private const val CHANNEL_ID = "transfer"
        private const val NOTIFICATION_ID = 41
        private const val ACTION_START = "com.yucheb.shutterrelay.START"
        private const val ACTION_STOP = "com.yucheb.shutterrelay.STOP"
        private const val EXTRA_TEXT = "text"
        private val foregroundStarted = MutableStateFlow(false)

        suspend fun awaitForeground(timeoutMs: Long = 3_000): Boolean =
            withTimeoutOrNull(timeoutMs) { foregroundStarted.first { it } } ?: false

        fun start(context: Context, text: String = "正在传输…") {
            val intent = Intent(context, TransferService::class.java)
                .setAction(ACTION_START)
                .putExtra(EXTRA_TEXT, text)
            ContextCompat.startForegroundService(context, intent)
        }

        fun stop(context: Context) {
            context.stopService(Intent(context, TransferService::class.java))
        }

        fun update(context: Context, text: String, progress: Int, max: Int) {
            createChannelIfNeeded(context)
            val open = PendingIntent.getActivity(
                context,
                0,
                Intent(context, MainActivity::class.java),
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
            )
            val notification = NotificationCompat.Builder(context, CHANNEL_ID)
                .setSmallIcon(R.drawable.ic_launcher_foreground)
                .setContentTitle("快门快传")
                .setContentText(text)
                .setContentIntent(open)
                .setOngoing(true)
                .setOnlyAlertOnce(true)
                .setPriority(NotificationCompat.PRIORITY_LOW)
                .setProgress(max.coerceAtLeast(1), progress.coerceIn(0, max.coerceAtLeast(1)), false)
                .build()
            runCatching {
                context.getSystemService(NotificationManager::class.java).notify(NOTIFICATION_ID, notification)
            }
        }

        private fun createChannelIfNeeded(context: Context) {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                val nm = context.getSystemService(NotificationManager::class.java)
                if (nm.getNotificationChannel(CHANNEL_ID) == null) {
                    nm.createNotificationChannel(
                        NotificationChannel(CHANNEL_ID, "文件传输", NotificationManager.IMPORTANCE_LOW),
                    )
                }
            }
        }
    }
}
