package com.xiaoman.app

import android.app.Application
import com.xiaoman.app.engine.EngineService

/**
 * 进程一启动就尽量先把引擎服务拉起来（早于任何 UI），缩短开机后引擎起的延迟。
 * 真正的启动仍由 EngineService/EngineManager 幂等处理。
 */
class XmApplication : Application() {
    override fun onCreate() {
        super.onCreate()
        BootTiming.mark(this, "app-oncreate")
        runCatching { EngineService.start(this) }
            .onFailure { android.util.Log.w("XmBoot", "Application 启动引擎服务失败：" + it.message) }
    }
}
