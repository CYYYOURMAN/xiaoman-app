package com.xiaoman.app

import android.app.ActivityManager
import android.content.Context

/** 运行时真实前台判断：避免 onStart/onStop 边界（选择器/切换瞬间）把前台误判成后台而弹通知。 */
object AppVisibility {
    fun isForeground(context: Context): Boolean = runCatching {
        val am = context.getSystemService(ActivityManager::class.java) ?: return@runCatching false
        val procs = am.runningAppProcesses ?: return@runCatching false
        val me = procs.firstOrNull { it.pid == android.os.Process.myPid() } ?: return@runCatching false
        me.importance <= ActivityManager.RunningAppProcessInfo.IMPORTANCE_FOREGROUND
    }.getOrDefault(false)
}
