// Copyright © 2026 yuncold
// SPDX-License-Identifier: GPL-3.0-only

package com.yuncold.framegif.queue

import android.Manifest
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Intent
import android.content.pm.PackageManager
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.os.PowerManager
import android.os.SystemClock
import com.yuncold.framegif.MainActivity
import com.yuncold.framegif.R
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch

/** Started by a visible user action. No boot receiver, alarm or automatic restart. */
class ConversionService : Service() {
    private companion object {
        const val CHANNEL = "gif-conversions"
        const val PROGRESS = 271
        const val SUMMARY = 272
        const val CANCEL = "com.yuncold.framegif.CANCEL"
        const val FLAGS = PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
    }

    private val queue by lazy { ConversionQueue.get(this) }
    private val notifications by lazy { getSystemService(NotificationManager::class.java)!! }
    private val main = Handler(Looper.getMainLooper())
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private var wakeLock: PowerManager.WakeLock? = null
    private var foreground = false
    private var previousId: String? = null
    private var lastUpdate = 0L

    override fun onCreate() {
        super.onCreate()
        notifications.createNotificationChannel(
            NotificationChannel(CHANNEL, "GIF 转换", NotificationManager.IMPORTANCE_LOW).apply {
                description = "转换进度、取消任务和完成提醒"
                setShowBadge(false)
            },
        )
        scope.launch {
            queue.state.map { s -> s.tasks.firstOrNull { it.status == TaskStatus.RUNNING } }
                .distinctUntilChanged().collect { task ->
                    if (foreground && task != null) update(task)
                }
        }
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (!foreground) {
            val type = if (Build.VERSION.SDK_INT >= 35) ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PROCESSING
            else ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC
            try {
                startForeground(PROGRESS, progressNotification(null), type)
                foreground = true
            } catch (_: RuntimeException) {
                queue.unavailable(this, "系统限制了后台转换，请返回应用后重试", failedStart = true)
                stopSelf(startId)
                return START_NOT_STICKY
            }
            runCatching {
                wakeLock = getSystemService(PowerManager::class.java)
                    ?.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "FrameGIF:Conversion")
                    ?.apply { acquire(6 * 60 * 60 * 1000L) }
            }
        }
        val cancelId = if (intent?.action == CANCEL) intent.getStringExtra("id") else null
        queue.attach(this, startId, cancelId)
        return START_NOT_STICKY
    }

    private fun update(task: ConversionTask) {
        val now = SystemClock.elapsedRealtime()
        if (task.id == previousId && now - lastUpdate < 500L) return
        previousId = task.id
        lastUpdate = now
        notifyIfAllowed(PROGRESS, progressNotification(task))
    }

    private fun openTab(tab: String): PendingIntent {
        val launch = Intent(this, MainActivity::class.java)
            .addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP)
            .putExtra("com.yuncold.framegif.OPEN_TAB", tab)
        return PendingIntent.getActivity(this, if (tab == "queue") PROGRESS else SUMMARY, launch, FLAGS)
    }

    private fun progressNotification(task: ConversionTask?): Notification {
        val progress = ((task?.progress ?: 0f) * 100).toInt().coerceIn(0, 100)
        val builder = Notification.Builder(this, CHANNEL)
            .setSmallIcon(R.drawable.ic_notification)
            .setContentTitle(task?.name ?: "帧影 GIF")
            .setContentText(if (task != null) "${task.stage} · $progress%" else "正在准备转换")
            .setOngoing(true).setOnlyAlertOnce(true).setShowWhen(false)
            .setCategory(Notification.CATEGORY_PROGRESS)
            .setContentIntent(openTab("queue"))
            .setProgress(100, progress, task == null)
        if (Build.VERSION.SDK_INT >= 31) builder.setForegroundServiceBehavior(Notification.FOREGROUND_SERVICE_IMMEDIATE)
        if (task != null) {
            val cancel = Intent(this, ConversionService::class.java).setAction(CANCEL)
                .setIdentifier(task.id).putExtra("id", task.id)
            val action = PendingIntent.getService(this, 0, cancel, FLAGS)
            builder.addAction(Notification.Action.Builder(null, "取消当前任务", action).build())
        }
        return builder.build()
    }

    private fun notifyIfAllowed(id: Int, notification: Notification) {
        if (Build.VERSION.SDK_INT >= 33 && checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) !=
            PackageManager.PERMISSION_GRANTED
        ) return
        runCatching { notifications.notify(id, notification) }
    }

    internal fun finishBatch(startId: Int, successes: Int, failures: Int) {
        main.post {
            if (!foreground || !stopSelfResult(startId)) return@post
            leaveForeground()
            if (successes + failures == 0) return@post
            val text = if (failures == 0) "$successes 个 GIF 已保存到相册"
            else "已保存 $successes 个，$failures 个失败，可在队列中重试"
            val notification = Notification.Builder(this, CHANNEL)
                .setSmallIcon(R.drawable.ic_notification)
                .setContentTitle("帧影 GIF · 转换结束")
                .setContentText(text).setAutoCancel(true)
                .setContentIntent(openTab(if (failures == 0) "history" else "queue"))
                .build()
            notifyIfAllowed(SUMMARY, notification)
        }
    }

    override fun onTimeout(startId: Int, fgsType: Int) {
        queue.unavailable(this, "已达到系统后台处理时限，请稍后重试")
        leaveForeground()
        stopSelf()
    }

    private fun leaveForeground() {
        foreground = false
        stopForeground(STOP_FOREGROUND_REMOVE)
        runCatching { wakeLock?.takeIf { it.isHeld }?.release() }
        wakeLock = null
    }

    override fun onDestroy() {
        scope.cancel()
        main.removeCallbacksAndMessages(null)
        if (foreground) {
            queue.unavailable(this, "后台服务被系统关闭，请点按重试")
            leaveForeground()
        }
        super.onDestroy()
    }

    override fun onBind(intent: Intent?): IBinder? = null
}
