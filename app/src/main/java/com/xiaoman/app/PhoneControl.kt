package com.xiaoman.app

import android.content.Context
import java.util.concurrent.TimeUnit

/**
 * 手机操控 root 通道（KernelSU）：su -c 封装。
 * 只给 App 内部用（小满的工具/演示按钮），不在设置菜单里列具体操作。
 */
object PhoneControl {

    data class Channel(
        val root: Boolean,
        val shizuku: Boolean,
    )

    fun checkChannels(): Channel {
        val root = runCatching { exec("id").contains("uid=0") }.getOrDefault(false)
        // Shizuku 通道还没接：判断设备上是否装了 Shizuku
        val shizuku = runCatching {
            val pm = appContext()?.packageManager ?: return@runCatching false
            pm.getPackageInfo("moe.shizuku.privileged.api", 0) != null
        }.getOrDefault(false)
        return Channel(root, shizuku)
    }

    private var cachedContext: Context? = null
    fun attach(context: Context) { cachedContext = context.applicationContext }
    private fun appContext(): Context? = cachedContext

    /** 执行一条 shell 命令（root）。失败抛异常，UI 显示人话。 */
    private val suCandidates = listOf("/system/bin/su", "/system/xbin/su", "/sbin/su", "su")

    /** 诊断日志：写 files/phone-control.log（排查 su 在 App 进程里 ENOENT 的原因）。 */
    private fun diag(line: String) {
        runCatching {
            val ctx = appContext() ?: return
            java.io.File(ctx.filesDir, "phone-control.log").appendText(
                java.text.SimpleDateFormat("HH:mm:ss", java.util.Locale.US).format(java.util.Date()) + " " + line + System.lineSeparator(),
            )
        }
    }

    fun diagnose(): String {
        val su = java.io.File("/system/bin/su")
        val info = "exists=" + su.exists() + " canExecute=" + su.canExecute() +
            " canRead=" + su.canRead() + " len=" + su.length() + " path=" + su.absolutePath
        diag("su: " + info)
        val attempts = listOf(
            listOf("/system/bin/su", "-c", "id"),
            listOf("su", "-c", "id"),
            listOf("/system/bin/sh", "-c", "su -c id"),
        )
        for (attempt in attempts) {
            try {
                val process = ProcessBuilder(attempt).redirectErrorStream(true).start()
                val output = process.inputStream.bufferedReader().readText().trim()
                process.waitFor(8, TimeUnit.SECONDS)
                diag("exec " + attempt.joinToString(" ") + " -> " + output.take(120))
            } catch (t: Throwable) {
                diag("exec " + attempt.joinToString(" ") + " -> " + t.javaClass.simpleName + ": " + t.message)
            }
        }
        return info
    }

    fun exec(command: String, timeoutMs: Long = 20_000): String {
        var lastError: Throwable? = null
        for (binary in suCandidates) {
            try {
                val process = ProcessBuilder(binary, "-c", command).redirectErrorStream(true).start()
                val output = process.inputStream.bufferedReader().readText()
                if (!process.waitFor(timeoutMs, TimeUnit.MILLISECONDS)) {
                    process.destroyForcibly()
                    throw IllegalStateException("命令超时：" + command.take(60))
                }
                return output
            } catch (t: Throwable) {
                lastError = t
                if (t is IllegalStateException) throw t
            }
        }
        throw IllegalStateException("root 通道不可用：" + (lastError?.message ?: "找不到 su"))
    }

    // ---- 能力封装（小满内部用）----
    fun tap(x: Int, y: Int) = exec("input tap " + x + " " + y)
    fun swipe(x1: Int, y1: Int, x2: Int, y2: Int, durationMs: Int = 300) =
        exec("input swipe " + x1 + " " + y1 + " " + x2 + " " + y2 + " " + durationMs)
    fun key(code: String) = exec("input keyevent " + code)
    fun startApp(component: String) = exec("am start -n " + component)
    fun currentActivity(): String {
        // Android 16 没有 mResumedActivity（改 topResumedActivity=），多模式匹配 + mCurrentFocus 兜底
        val patterns = listOf("topResumedActivity", "mResumedActivity", "ResumedActivity")
        val component = Regex("([A-Za-z0-9_.]+/[A-Za-z0-9_.$]+)")
        for (p in patterns) {
            val out = exec("dumpsys activity activities | grep -m1 '" + p + "'")
            component.find(out)?.groupValues?.get(1)?.let { return it }
        }
        val focus = exec("dumpsys window 2>/dev/null | grep -m1 mCurrentFocus")
        return component.find(focus)?.groupValues?.get(1).orEmpty()
    }
    fun screenshot(): String = exec("screencap -p /sdcard/xm-shot.png; echo /sdcard/xm-shot.png")
}

/** 手机操控演示（MVP）：真实 root 通道验证 + 悬浮窗步进；后续接入小满工具时替换成真实动作流。 */
object PhoneControlDemo {
    fun run(context: Context, onProgress: (action: String, step: Int, total: Int) -> Unit, onDone: () -> Unit, onError: (String) -> Unit, onStopped: () -> Unit) {
        val steps = listOf(
            "正在检查 root 通道",
            "正在读取当前界面",
            "正在准备下一步",
        )
        Thread {
            try {
                for ((index, action) in steps.withIndex()) {
                    onProgress(action, index + 1, steps.size)
                    when (index) {
                        0 -> PhoneControl.exec("echo ok")
                        1 -> PhoneControl.currentActivity()
                        else -> Thread.sleep(1200)
                    }
                }
                onDone()
            } catch (t: Throwable) {
                onError(t.message ?: "root 通道不可用")
            }
        }.start()
    }
}
