package com.xiaoman.app

import android.content.Context
import android.os.Process
import android.os.SystemClock
import java.io.File

/** 开机计时：files/logs/boot-timing.log，每行「phase elapsedMs epochMs」，elapsed 自进程启动起算。 */
object BootTiming {
    fun mark(context: Context, phase: String) {
        runCatching {
            val elapsed = SystemClock.elapsedRealtime() - Process.getStartElapsedRealtime()
            val dir = File(context.filesDir, "logs")
            dir.mkdirs()
            File(dir, "boot-timing.log").appendText(
                phase + " " + elapsed + " " + System.currentTimeMillis() + System.lineSeparator(),
            )
        }
    }
}
