package com.xiaoman.app

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import com.xiaoman.app.engine.EngineService

/** 开机 / 覆盖安装后尽早拉起引擎（Android 15+ 限制 dataSync FGS 后台启动会抛异常，记日志不崩）。 */
class BootReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val action = intent.action.orEmpty()
        if (action != Intent.ACTION_BOOT_COMPLETED && action != Intent.ACTION_MY_PACKAGE_REPLACED) return
        BootTiming.mark(context, "boot-receiver")
        runCatching { EngineService.start(context) }
            .onFailure { android.util.Log.w("XmBoot", "BootReceiver 启动引擎服务失败：" + it.message) }
    }
}
