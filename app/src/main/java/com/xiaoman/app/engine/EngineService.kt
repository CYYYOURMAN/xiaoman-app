package com.xiaoman.app.engine

import com.xiaoman.app.BootTiming
import com.xiaoman.app.KeepAlive
import com.xiaoman.app.R

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.os.IBinder
import android.os.PowerManager
import android.util.Log
import androidx.core.content.ContextCompat
import com.xiaoman.app.MainActivity

/**
 * 引擎前台服务：小满 App 里唯一常驻组件。
 *
 * - 前台通知（低优先级）让系统知道引擎在跑，别被当成后台进程回收；
 * - PARTIAL_WAKE_LOCK 保证熄屏时 CPU 不被挂起（root/KernelSU 机型上只是常规手段之一）；
 * - 真正的解包/启动/看护逻辑在 EngineManager（单例），这里只负责拉起与通知。
 */
class EngineService : Service() {

    private var wakeLock: PowerManager.WakeLock? = null
    private val heartbeatHandler = android.os.Handler(android.os.Looper.getMainLooper())
    private val heartbeatRunnable: Runnable = object : Runnable {
        override fun run() {
            runCatching {
                if (manager.state.value.phase == com.xiaoman.app.engine.EnginePhase.Ready) {
                    KeepAlive.markAlive(this@EngineService)
                }
            }
            heartbeatHandler.postDelayed(this, 30_000L)
        }
    }
    private lateinit var manager: EngineManager

    override fun onCreate() {
        BootTiming.mark(this, "service-oncreate")
        super.onCreate()
        createChannel()
        manager = EngineManager.get(this)
        manager.onStateChanged = { state -> updateNotification(state) }
        startForeground(NOTIFICATION_ID, buildNotification(manager.state.value))
        acquireWakeLock()
        manager.ensureStarted()
        heartbeatHandler.post(heartbeatRunnable)
        Log.i(TAG, "EngineService created, foreground notification posted")
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (!manager.isStoppedByUser()) {
            manager.ensureStarted()
        }
        return START_STICKY
    }

    override fun onBind(intent: Intent?): IBinder? = null

    /** 任务被划掉：闹钟拉起前台服务，避免引擎跟着 App 任务一起被系统/厂商清理。 */
    override fun onTaskRemoved(rootIntent: Intent?) {
        Log.i(TAG, "onTaskRemoved：安排引擎服务自愈")
        scheduleRestart()
        manager.ensureStarted()
        super.onTaskRemoved(rootIntent)
    }

    private fun scheduleRestart() {
        runCatching {
            if (manager.isStoppedByUser()) return
            val restart = Intent(this, EngineService::class.java)
            val pending = PendingIntent.getForegroundService(
                this,
                1002,
                restart,
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
            )
            val alarm = getSystemService(android.app.AlarmManager::class.java)
            alarm?.setAndAllowWhileIdle(
                android.app.AlarmManager.RTC_WAKEUP,
                System.currentTimeMillis() + 1500L,
                pending,
            )
            runCatching { ContextCompat.startForegroundService(this, restart) }
        }
    }

    override fun onDestroy() {
        heartbeatHandler.removeCallbacks(heartbeatRunnable)
        manager.onStateChanged = null
        wakeLock?.let { lock -> if (lock.isHeld) lock.release() }
        wakeLock = null
        Log.i(TAG, "EngineService destroyed")
        runCatching { if (!manager.isStoppedByUser()) scheduleRestart() }
        super.onDestroy()
    }

    // ------------------------------------------------------------ 前台通知

    private fun createChannel() {
        val channel = NotificationChannel(
            CHANNEL_ID,
            "内置引擎",
            NotificationManager.IMPORTANCE_LOW,
        ).apply {
            description = "小满的内置 DSH 引擎运行状态"
            setShowBadge(false)
        }
        getSystemService(NotificationManager::class.java).createNotificationChannel(channel)
    }

    private fun buildNotification(state: EngineState): Notification {
        val text = when (state.phase) {
            EnginePhase.Installing -> "首次启动解包中 " + state.progress + "% · " + state.message
            EnginePhase.Starting -> state.message + (state.nodeVersion?.let { " · Node " + it } ?: "")
            EnginePhase.Ready -> "运行中 · " + (state.profile.ifBlank { "引擎" }) + " · Node " + (state.nodeVersion ?: "?") + " · 127.0.0.1:" + state.port
            EnginePhase.Failed -> "启动失败：" + (state.error ?: "未知错误")
            EnginePhase.Idle -> "未启动"
        }
        val intent = Intent(this, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
        }
        val pending = PendingIntent.getActivity(
            this,
            0,
            intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
        return Notification.Builder(this, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_notif_cat)
            .setContentTitle("小满 · 内置引擎")
            .setContentText(text)
            .setContentIntent(pending)
            .setOngoing(state.phase != EnginePhase.Failed)
            .setOnlyAlertOnce(true)
            .setShowWhen(false)
            .build()
    }

    private fun updateNotification(state: EngineState) {
        try {
            getSystemService(NotificationManager::class.java).notify(NOTIFICATION_ID, buildNotification(state))
        } catch (t: Throwable) {
            Log.w(TAG, "刷新通知失败：" + t.message)
        }
    }

    // --------------------------------------------------------------- 唤醒锁

    private fun acquireWakeLock() {
        try {
            val power = getSystemService(PowerManager::class.java)
            wakeLock = power.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "xiaoman:engine").apply {
                setReferenceCounted(false)
                acquire()
            }
            Log.i(TAG, "PARTIAL_WAKE_LOCK acquired")
        } catch (t: Throwable) {
            Log.w(TAG, "获取唤醒锁失败：" + t.message)
        }
    }

    companion object {
        private const val TAG = "XmEngine"
        private const val CHANNEL_ID = "xiaoman-engine"
        private const val NOTIFICATION_ID = 1001

        fun start(context: Context) {
            ContextCompat.startForegroundService(context, Intent(context, EngineService::class.java))
        }
    }
}
