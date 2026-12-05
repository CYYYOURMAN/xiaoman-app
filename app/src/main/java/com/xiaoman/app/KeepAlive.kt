package com.xiaoman.app

import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.provider.Settings
import androidx.work.CoroutineWorker
import androidx.work.WorkerParameters
import com.xiaoman.app.engine.EngineManager
import com.xiaoman.app.engine.EngineService

/** OEM 保活：心跳/最近使用持久化、启动引导、被清理检测、15 分钟兜底自愈。 */
object KeepAlive {
    const val PREF_ALIVE = "engine.lastAliveAt"
    const val PREF_USED = "app.lastUsedAt"
    private const val PREF_NOTICE = "keepalive.lastNoticeAt"

    fun markAlive(context: Context) {
        runCatching { Prefs.of(context).edit().putLong(PREF_ALIVE, System.currentTimeMillis()).apply() }
    }

    fun markUsed(context: Context) {
        runCatching { Prefs.of(context).edit().putLong(PREF_USED, System.currentTimeMillis()).apply() }
    }

    /** App 启动时判断：上一个进程死了很久（心跳旧）且引擎当前没就绪 → 提示一次（30 分钟节流）。 */
    fun shouldShowKillNotice(context: Context, engineReady: Boolean): Boolean {
        return runCatching {
            if (engineReady) return@runCatching false
            val p = Prefs.of(context)
            val alive = p.getLong(PREF_ALIVE, 0L)
            if (alive <= 0L) return@runCatching false
            val now = System.currentTimeMillis()
            if (now - alive < 120_000L) return@runCatching false
            val lastNotice = p.getLong(PREF_NOTICE, 0L)
            if (now - lastNotice < 30 * 60_000L) return@runCatching false
            p.edit().putLong(PREF_NOTICE, now).apply()
            true
        }.getOrDefault(false)
    }

    fun wasUsedRecently(context: Context, withinMs: Long = 7L * 24 * 3600_000L): Boolean {
        return runCatching {
            val used = Prefs.of(context).getLong(PREF_USED, 0L)
            used > 0L && System.currentTimeMillis() - used <= withinMs
        }.getOrDefault(false)
    }

    /** 引擎端口探测（127.0.0.1，800ms 超时）。 */
    fun enginePortOpen(port: Int = 3082): Boolean = runCatching {
        java.net.Socket().use { socket ->
            socket.connect(java.net.InetSocketAddress("127.0.0.1", port), 800)
        }
        true
    }.getOrDefault(false)

    /** MyOS（努比亚）自启动/后台活动页候选；全都 resolveActivity 探测 + runCatching，找不到返回 false。 */
    private val AUTOSTART_CANDIDATES = listOf(
        "cn.nubia.security/.permission.PermissionManagerActivity",
        "cn.nubia.security/.app.AutoStartActivity",
        "cn.nubia.security/.ui.activity.AutoStartActivity",
        "cn.nubia.powerui/.power.PowerActivity",
        "cn.nubia.battery/.ui.activity.BatteryActivity",
        "cn.nubia.power/.PowerActivity",
        "com.android.settings/.Settings\$AppBatteryUsageActivity",
        "com.android.settings/.applications.ManageApplications",
    )

    fun openAutoStart(context: Context): Boolean {
        for (raw in AUTOSTART_CANDIDATES) {
            val ok = runCatching {
                val comp = ComponentName.unflattenFromString(raw) ?: return@runCatching false
                val intent = Intent().setComponent(comp).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                if (context.packageManager.resolveActivity(intent, 0) == null) return@runCatching false
                context.startActivity(intent)
                true
            }.getOrDefault(false)
            if (ok) return true
        }
        return false
    }

    /** 兜底：打开本 App 的系统电池/应用详情页（自启动页找不到时用）。 */
    fun openAppDetails(context: Context): Boolean = runCatching {
        val intent = Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS)
            .setData(Uri.parse("package:" + context.packageName))
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        if (context.packageManager.resolveActivity(intent, 0) == null) return@runCatching false
        context.startActivity(intent)
        true
    }.getOrDefault(false)
}

/** 15 分钟兜底自愈：只在「App 最近用过 + 引擎端口不通」时尝试拉起（Doze 下会延迟，不保证实时）。 */
class EngineWatchdogWorker(
    appContext: Context,
    params: WorkerParameters,
) : CoroutineWorker(appContext, params) {
    override suspend fun doWork(): Result {
        runCatching {
            if (!KeepAlive.wasUsedRecently(applicationContext)) return Result.success()
            val port = runCatching {
                EngineManager.get(applicationContext).state.value.port
            }.getOrDefault(3082)
            if (KeepAlive.enginePortOpen(port)) return Result.success()
            EngineService.start(applicationContext)
            EngineManager.get(applicationContext).ensureStarted()
        }
        return Result.success()
    }
}
