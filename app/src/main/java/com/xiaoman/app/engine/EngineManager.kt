package com.xiaoman.app.engine

import com.xiaoman.app.BootTiming
import android.content.Context
import android.util.Log
import androidx.compose.runtime.mutableStateOf
import java.io.File
import java.net.InetSocketAddress
import java.net.Socket
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.concurrent.TimeUnit
import kotlin.concurrent.thread
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

enum class EnginePhase { Idle, Installing, Starting, Ready, Failed }

data class EngineState(
    val phase: EnginePhase = EnginePhase.Idle,
    val progress: Int = 0,
    val message: String = "引擎未启动",
    val nodeVersion: String? = null,
    val port: Int = EngineConfig.ENGINE_PORT,
    val url: String? = null,
    /** dsh web 启动 URL 里的 127.0.0.1 认证 token（UI 层只用来换 cookie，不展示明文）。 */
    val token: String? = null,
    val pid: Long? = null,
    val error: String? = null,
    val installInfo: String? = null,
    /** 会话人格：就绪时「小满」（--profile xiaoman），回退时「默认」（--profile web），安全启动时「安全模式」。 */
    val profile: String = "",
    /** 安全模式（rescue profile，不加载任何用户插件）。 */
    val safeMode: Boolean = false,
    val log: List<String> = emptyList(),
) {
    val phaseLabel: String
        get() = when (phase) {
            EnginePhase.Idle -> "未启动"
            EnginePhase.Installing -> "解包中"
            EnginePhase.Starting -> "启动中"
            EnginePhase.Ready -> "运行中"
            EnginePhase.Failed -> "失败"
        }
}

/**
 * 引擎生命周期（单例，进程内唯一）：
 *   首次启动解包 → node --version 自检 → dsh web（127.0.0.1:3082）→ 等端口 → 常驻 + 监视。
 * 由前台服务 EngineService 拉起并持有唤醒锁；Compose 直接读 [state] 显示状态。
 */
class EngineManager private constructor(private val appContext: Context) {

    val state = mutableStateOf(EngineState())

    /** 状态变化回调（前台服务用它刷新通知）。 */
    @Volatile
    var onStateChanged: ((EngineState) -> Unit)? = null

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private var bootJob: Job? = null
    private var dshProcess: Process? = null
    private var restartCount = 0

    /** 小满 profile 是否可用（boot 时由 EngineProfile.ensureInstalled 决定）。 */
    @Volatile
    private var personaReady = false

    /** 当前这次 dsh 进程实际用的小满 profile（启动失败回退默认后为 false）。 */
    @Volatile
    private var personaActive = false

    /** 用户手动「停止」：monitor 看到进程退出后不再自动重启，状态置为未启动。 */
    @Volatile
    private var stoppedByUser = false

    /** 安全模式：用 DSH 自带的 rescue profile 启动（停用全部用户插件），持久化以便重启后仍进安全模式。 */
    @Volatile
    var safeMode: Boolean = appContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        .getBoolean(KEY_SAFE_MODE, false)
        private set

    private fun persistSafeMode(on: Boolean) {
        safeMode = on
        appContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .edit().putBoolean(KEY_SAFE_MODE, on).apply()
    }

    /** 安全启动：停用所有插件，用 rescue profile 重启引擎（排查插件导致的问题）。 */
    @Synchronized
    fun startSafe() {
        log("用户要求安全启动：停用全部插件，改用 rescue profile")
        persistSafeMode(true)
        restartEngineLocked()
    }

    /** 恢复正常：用 xiaoman profile 重启。 */
    @Synchronized
    fun restoreNormal() {
        log("恢复正常模式：改用小满 profile 重启")
        persistSafeMode(false)
        restartEngineLocked()
    }

    /** 小满 profile 就绪时传给 session/create 的 preset 名；回退默认 web 时为 null。 */
    @Volatile
    var personaPreset: String? = null
        private set

    /** 当前人格对应的「会话键」：人格或 profile 版本变了，App 侧会换一个新会话。 */
    fun sessionPersonaKey(): String =
        if (personaPreset != null) EngineProfile.NAME + ":v" + EngineProfile.VERSION else "default"

    @Synchronized
    /** 用户是否手动停止过引擎（服务自愈时要判断，避免和用户意图打架）。 */
    fun isStoppedByUser(): Boolean = stoppedByUser

    fun ensureStarted() {
        stoppedByUser = false
        if (bootJob?.isActive == true) return
        bootJob = scope.launch { boot() }
    }

    /** 用户手动停止：不再自动重启（monitor 会尊重这个标记），状态回到「未启动」。 */
    @Synchronized
    fun stop() {
        stoppedByUser = true
        bootJob?.cancel()
        bootJob = null
        dshProcess?.let { runCatching { it.destroy() } }
        dshProcess = null
        setState(
            state.value.copy(
                phase = EnginePhase.Idle,
                message = "已停止",
                url = null,
                token = null,
                pid = null,
                error = null,
            ),
        )
    }

    /** 设置页保存模型密钥：写 DSH_HOME/.env（App 私有）并重启本机引擎让其生效。 */
    fun applyApiKey(key: String?) {
        EnginePatches.writeDshEnv(appContext, "DEEPSEEK_API_KEY", key) { line -> log(line) }
        restart()
    }

    /**
     * 重启 App 内的引擎（换模型密钥 / 手动重试用）。只销毁本 App spawn 的 node 子进程，
     * 不碰任何服务器；重启后 token 会重新生成，UI 层从 [state] 拿新 token。
     */
    @Synchronized
    fun restart() {
        log("手动重启引擎")
        persistSafeMode(false)
        restartEngineLocked()
    }

    /** 取消当前任务/进程并重新 boot（安全模式/正常模式都由 [safeMode] 决定）。 */
    private fun restartEngineLocked() {
        stoppedByUser = false
        bootJob?.cancel()
        bootJob = null
        dshProcess?.let { runCatching { it.destroy() } }
        dshProcess = null
        restartCount = 0
        setState(
            state.value.copy(
                phase = EnginePhase.Starting,
                message = if (safeMode) "安全模式启动中" else "重启引擎",
                url = null,
                token = null,
                error = null,
                safeMode = safeMode,
                profile = if (safeMode) "安全模式" else state.value.profile,
            ),
        )
        ensureStarted()
    }

    // ------------------------------------------------------------------ 启动

    private suspend fun boot() {
        val installer = EngineInstaller(appContext)
        try {
            if (!installer.isInstalled()) {
                setState(
                    state.value.copy(
                        phase = EnginePhase.Installing,
                        progress = 0,
                        message = "首次启动，准备解包引擎资产",
                        error = null,
                    ),
                )
                log("首次启动：开始解包引擎资产（bootstrap + node + engine）")
                withContext(Dispatchers.IO) {
                    installer.install { message, percent ->
                        setState(state.value.copy(phase = EnginePhase.Installing, message = message, progress = percent))
                    }
                }
                log("解包完成：" + installer.statsLine())
                setState(state.value.copy(installInfo = installer.statsLine()))
            } else {
                log("引擎资产已就绪（marker 命中，跳过解包）")
            }

            // Android 运行时补丁（flock / hard link）+ 模型密钥 .env 同步，必须在 spawn 之前完成
            val patches = EnginePatches.apply(appContext) { line -> log(line) }
            log(
                "运行时补丁：" + patches.applied.joinToString("/").ifBlank { "无" } +
                    "（跳过：" + patches.skipped.joinToString("/") + "）",
            )
            EnginePatches.syncDshEnv(appContext) { line -> log(line) }
            // 设置页保存过的模型密钥：每次启动都确保落在 DSH_HOME/.env（App 私有目录，不写日志值）
            val storedKey = appContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
                .getString(KEY_API_KEY, null)
            if (!storedKey.isNullOrBlank() && EnginePatches.writeDshEnv(appContext, "DEEPSEEK_API_KEY", storedKey) { line -> log(line) }) {
                log("模型密钥已写入 DSH_HOME/.env（值不落日志）")
            }

            // 安全模式：停用全部插件，不装/不加载小满人格 profile，用 DSH 自带 rescue profile
            if (safeMode) {
                personaReady = false
                personaPreset = null
                log("安全模式：跳过小满人格 profile（插件全部停用，用 rescue profile 启动）")
                setState(state.value.copy(profile = "安全模式", safeMode = true))
            } else {
                // 小满人格 profile（APK assets → DSH_HOME）：装不上就回退出厂 web，不挡引擎启动
                setState(state.value.copy(phase = EnginePhase.Starting, message = "准备小满人格 profile"))
                val profile = EngineProfile.ensureInstalled(appContext) { line -> log(line) }
                personaReady = profile.ready
                personaPreset = if (profile.ready) EngineProfile.NAME else null
                if (profile.ready) EngineProfile.savePreferences(appContext)
                log("人格：" + profile.label + "（" + profile.detail + "）")
                setState(state.value.copy(profile = profile.label, safeMode = false))
            }

            EngineConfig.ensureNodeWrapper(appContext)
            EngineConfig.ensureBinLinks(appContext)
            EngineConfig.ensurePtcEnvPatch(appContext)
            EngineConfig.ensureRipgrepToolPatch(appContext)
            EngineConfig.ensurePhoneShim(appContext)
            EngineConfig.ensurePromptRejectDebug(appContext)
            EngineConfig.ensureAttachmentAndroidPatch(appContext)
            EngineConfig.ensureAttachmentSyncNoop(appContext)
            EngineConfig.ensureAttachmentErrorDebug(appContext)
            EngineConfig.ensureAttachmentCauseDebug(appContext)
            EngineConfig.ensureAttachmentLinkCopy(appContext)
            EngineConfig.ensureAttachmentLinkCopyFix(appContext)
            EngineConfig.ensureAttachmentLinkCopyRobust(appContext)
            EngineConfig.ensureAttachmentLinkCopyRobust2(appContext)
            setState(state.value.copy(phase = EnginePhase.Starting, progress = 0, message = "Node 运行时自检"))
            val version = runNodeVersion()
            if (version == null) {
                fail("node --version 失败，详见日志")
                return
            }
            log("node --version -> " + version)
            setState(state.value.copy(phase = EnginePhase.Starting, message = "启动 DSH 引擎", nodeVersion = version))
            startDsh(version, persona = personaReady)
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (t: Throwable) {
            Log.e(TAG, "engine boot failed", t)
            fail("启动异常：" + t.message)
        }
    }

    private fun runNodeVersion(): String? {
        val node = EngineConfig.nodeBinary(appContext)
        if (!node.isFile) {
            log("node 不存在：" + node.absolutePath)
            return null
        }
        return try {
            val builder = ProcessBuilder(node.absolutePath, "--version")
            builder.directory(EngineConfig.prefixDir(appContext))
            builder.redirectErrorStream(true)
            builder.environment().putAll(EngineConfig.environment(appContext))
            val process = builder.start()
            val output = process.inputStream.bufferedReader().use { it.readText() }.trim()
            val finished = process.waitFor(30, TimeUnit.SECONDS)
            if (!finished) {
                process.destroyForcibly()
                log("node --version 超时")
                return null
            }
            if (process.exitValue() != 0) {
                log("node --version exit=" + process.exitValue() + " output=" + output)
                return null
            }
            output.lines().firstOrNull { it.startsWith("v") } ?: output.ifBlank { null }
        } catch (t: Throwable) {
            log("node --version 异常：" + t.message)
            null
        }
    }

    private suspend fun startDsh(nodeVersion: String, persona: Boolean = personaActive) {
        val node = EngineConfig.nodeBinary(appContext)
        val entry = EngineConfig.dshEntry(appContext)
        val port = EngineConfig.ENGINE_PORT
        personaActive = persona
        if (!entry.isFile) {
            fail("DSH 入口不存在：" + entry.absolutePath)
            return
        }
        val safe = safeMode
        // 安全模式用 DSH 自带 rescue profile（--from-default-profile web：从出厂 web 模板重建 rescue，不加载任何用户插件）
        val profileArgs = if (safe) {
            listOf("rescue", "--from-default-profile", "web")
        } else {
            listOf("--profile", if (persona) EngineProfile.NAME else EngineProfile.DEFAULT_NAME)
        }
        setState(
            state.value.copy(
                phase = EnginePhase.Starting,
                message = "拉起 dsh（" + (if (safe) "安全模式" else if (persona) "小满" else "默认") +
                    (if (safe) "" else "人格") + " · 127.0.0.1:" + port + "）",
                nodeVersion = nodeVersion,
                port = port,
                error = null,
                profile = if (safe) "安全模式" else if (persona) "小满" else "默认",
                safeMode = safe,
            ),
        )
        val command = ArrayList<String>(10)
        command.add(node.absolutePath)
        command.add(entry.absolutePath)
        command.addAll(profileArgs)
        command.addAll(listOf("--host", "127.0.0.1", "--port", port.toString(), "--no-open"))
        val builder = ProcessBuilder(command)
        builder.directory(EngineConfig.engineDir(appContext))
        builder.redirectErrorStream(true)
        builder.environment().putAll(EngineConfig.environment(appContext))
        log("spawn: node @deepseek-ai/dsh/lib/bin.js " + command.drop(2).joinToString(" "))
        BootTiming.mark(appContext, "engine-spawn")
        val process = builder.start()
        dshProcess = process
        thread(name = "dsh-output", isDaemon = true) {
            try {
                process.inputStream.bufferedReader().forEachLine { line -> onDshLine(line) }
            } catch (t: Throwable) {
                log("dsh 输出读取结束：" + t.message)
            }
        }
        setState(state.value.copy(phase = EnginePhase.Starting, message = "等待引擎端口", pid = pidOf(process)))

        val deadline = System.currentTimeMillis() + PORT_WAIT_MS
        while (System.currentTimeMillis() < deadline) {
            if (!process.isAlive) {
                val code = runCatching { process.exitValue() }.getOrNull()
                if (safe) {
                    // rescue profile 起不来（CLI 不认参数/模板缺失）：回退正常模式，保证 App 还能聊天
                    log("安全模式启动失败（exit=" + code + "）→ 回退正常模式重启")
                    persistSafeMode(false)
                    setState(state.value.copy(safeMode = false, profile = if (personaReady) "小满" else "默认"))
                    startDsh(nodeVersion, persona = personaReady)
                } else if (persona) {
                    // profile 配置坏了/引擎不认这个 profile：不白屏，回退出厂 web 再拉起一次；
                    // 下一个人格查询（session/create 的 preset）也必须改回默认，否则引擎不认 xiaoman preset
                    log("小满 profile 启动失败（exit=" + code + "）→ 回退默认 dsh web（下次启动重铺 profile）")
                    personaActive = false
                    personaReady = false
                    personaPreset = null
                    EngineProfile.markBroken(appContext)
                    setState(state.value.copy(profile = "默认", message = "回退默认人格"))
                    startDsh(nodeVersion, persona = false)
                } else {
                    fail("DSH 进程提前退出（exit=" + code + "）")
                }
                return
            }
            if (isPortOpen(port)) {
                BootTiming.mark(appContext, "engine-ready")
                log("引擎端口 " + port + " 已监听（pid=" + pidOf(process) + "）")
                setState(
                    state.value.copy(
                        phase = EnginePhase.Ready,
                        progress = 100,
                        message = "引擎运行中",
                        nodeVersion = nodeVersion,
                        port = port,
                        pid = pidOf(process),
                        error = null,
                    ),
                )
                monitor(process, port, nodeVersion)
                return
            }
            delay(500)
        }
        fail("引擎端口 " + port + " 在 " + (PORT_WAIT_MS / 1000) + "s 内未就绪")
        process.destroyForcibly()
    }

    private suspend fun monitor(process: Process, port: Int, nodeVersion: String) {
        var portFailures = 0
        while (true) {
            delay(5000)
            if (!process.isAlive) {
                val code = runCatching { process.exitValue() }.getOrNull()
                log("引擎进程退出（exit=" + code + "）")
                if (stoppedByUser) {
                    log("引擎已手动停止（不再自动重启）")
                    return
                }
                if (restartCount < MAX_RESTARTS) {
                    restartCount++
                    log("尝试重启引擎（第 " + restartCount + " 次）")
                    delay(3000)
                    startDsh(nodeVersion)
                } else {
                    fail("引擎进程反复退出（已重启 " + MAX_RESTARTS + " 次）")
                }
                return
            }
            if (isPortOpen(port)) {
                portFailures = 0
            } else if (++portFailures >= 3) {
                fail("引擎端口 " + port + " 无响应")
                return
            }
        }
    }

    // ------------------------------------------------------------------ 状态

    private fun onDshLine(line: String) {
        val match = URL_PATTERN.find(line)
        if (match != null) {
            val parsedPort = match.groupValues[1].toIntOrNull() ?: state.value.port
            val token = match.groupValues[2].takeIf { it.isNotBlank() }
            setState(state.value.copy(url = match.value, port = parsedPort, token = token))
        }
        // 启动 token 只留在内存（EngineState.token）给 App 换 cookie 用；日志/界面上不落明文
        log("[dsh] " + line.replace(TOKEN_PATTERN, "token=<redacted>"))
    }

    private fun fail(message: String) {
        log("FAILED: " + message)
        setState(
            state.value.copy(
                phase = EnginePhase.Failed,
                message = "引擎启动失败",
                error = message,
            ),
        )
    }

    private fun setState(next: EngineState) {
        state.value = next
        onStateChanged?.invoke(next)
    }

    private fun log(message: String) {
        Log.i(TAG, message)
        val line = timeStamp() + " " + message
        try {
            val dir = EngineConfig.logDir(appContext)
            dir.mkdirs()
            File(dir, "engine.log").appendText(line + "\n")
        } catch (t: Throwable) {
            Log.w(TAG, "写日志失败：" + t.message)
        }
        setState(state.value.copy(log = (state.value.log + line).takeLast(LOG_LINES)))
    }

    private fun timeStamp(): String = TIME_FORMAT.format(Date())

    fun isPortOpen(port: Int): Boolean = try {
        Socket().use { socket ->
            socket.connect(InetSocketAddress("127.0.0.1", port), 400)
            true
        }
    } catch (t: Throwable) {
        false
    }

    /** Android 的 java.lang.Process 没有 pid()（Java 9 API），从实现类私有字段取，取不到就返回 null。 */
    private fun pidOf(process: Process): Long? = try {
        val field = process.javaClass.getDeclaredField("pid")
        field.isAccessible = true
        (field.get(process) as Int).toLong()
    } catch (t: Throwable) {
        null
    }

    companion object {
        private const val TAG = "XmEngine"
        private const val PREFS = "xiaoman"
        private const val KEY_API_KEY = "deepseekApiKey"
        private const val KEY_SAFE_MODE = "engine.safeMode"
        private const val PORT_WAIT_MS = 180_000L
        private const val MAX_RESTARTS = 2
        private const val LOG_LINES = 200
        private val TIME_FORMAT = SimpleDateFormat("HH:mm:ss", Locale.US)
        private val URL_PATTERN = Regex("http://127\\.0\\.0\\.1:(\\d+)/\\?token=(\\S+)")
        private val TOKEN_PATTERN = Regex("token=[^\\s&\"']+")

        @Volatile
        private var instance: EngineManager? = null

        fun get(context: Context): EngineManager =
            instance ?: synchronized(this) {
                instance ?: EngineManager(context.applicationContext).also { instance = it }
            }

    }
}
