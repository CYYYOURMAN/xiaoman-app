package com.xiaoman.app
import kotlinx.coroutines.launch
import androidx.compose.animation.togetherWith

import android.os.Build
import android.content.pm.PackageManager
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.compose.foundation.background
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import androidx.core.view.WindowCompat
import com.xiaoman.app.engine.EngineBootBanner
import com.xiaoman.app.engine.EngineService

/**
 * 小满 · 单 Activity + Compose（不套 WebView）。
 *
 * 页面：登录/引导、对话（2.0）、设置（一级→二级→三级）、她的日记。
 * 这里负责把「样子」设置注入界面：配色（米白/浅黄/暖灰 × 日间/夜间）、字体四档、动画四档、气泡圆角。
 */
class MainActivity : ComponentActivity() {
    private var activeState: AppState? = null


    private fun installCrashLogger() {
        val previous = Thread.getDefaultUncaughtExceptionHandler()
        Thread.setDefaultUncaughtExceptionHandler { thread, error ->
            runCatching {
                val dir = java.io.File(filesDir, "logs").apply { mkdirs() }
                val file = java.io.File(dir, "crash.log")
                if (file.isFile && file.length() > 1_000_000L) {
                    val tail = file.readLines().takeLast(2000)
                    file.writeText(tail.joinToString(System.lineSeparator()))
                }
                val version = runCatching {
                    packageManager.getPackageInfo(packageName, 0).versionName
                }.getOrNull() ?: "?"
                val header = "=== " + java.text.SimpleDateFormat("MM-dd HH:mm:ss", java.util.Locale.US).format(java.util.Date()) +
                    " v" + version + " / " + android.os.Build.MODEL + " / SDK" + android.os.Build.VERSION.SDK_INT + " ===" + System.lineSeparator()
                // 连续重复帧折叠（防止栈全是重复帧看不到入口），保留尾部 8KB（入口帧在尾部）
                val raw = error.stackTraceToString()
                val out = StringBuilder()
                var lastLine = ""
                var repeat = 0
                for (line in raw.lineSequence()) {
                    if (line == lastLine) {
                        repeat++
                    } else {
                        if (repeat > 0) out.append("... ").append(repeat).append(" repeated").append(System.lineSeparator())
                        repeat = 0
                        out.append(line).append(System.lineSeparator())
                        lastLine = line
                    }
                }
                if (repeat > 0) out.append("... ").append(repeat).append(" repeated").append(System.lineSeparator())
                var folded = out.toString()
                if (folded.length > 20_000) folded = folded.take(12_000) + "... [mid truncated] ..." + folded.takeLast(8_000)
                file.appendText(header + folded + System.lineSeparator())
            }
            runCatching { android.util.Log.e("XmCrash", "uncaught", error) }
            previous?.uncaughtException(thread, error)
        }
    }

    override fun onResume() {
        super.onResume()
        runCatching { KeepAlive.markUsed(this) }
        runCatching {
            val request = androidx.work.PeriodicWorkRequestBuilder<SelfWakeWorker>(15, java.util.concurrent.TimeUnit.MINUTES)
                .setConstraints(androidx.work.Constraints.Builder().setRequiresBatteryNotLow(true).build())
                .build()
            androidx.work.WorkManager.getInstance(this).enqueueUniquePeriodicWork(
                "xm-self-wake",
                androidx.work.ExistingPeriodicWorkPolicy.KEEP,
                request,
            )
        }
        runCatching {
            val request = androidx.work.PeriodicWorkRequestBuilder<AmInboxWorker>(15, java.util.concurrent.TimeUnit.MINUTES)
                .setConstraints(androidx.work.Constraints.Builder().setRequiresBatteryNotLow(true).build())
                .build()
            androidx.work.WorkManager.getInstance(this).enqueueUniquePeriodicWork(
                "xm-am-inbox",
                androidx.work.ExistingPeriodicWorkPolicy.KEEP,
                request,
            )
        }
        runCatching {
            val request = androidx.work.PeriodicWorkRequestBuilder<EngineWatchdogWorker>(15, java.util.concurrent.TimeUnit.MINUTES)
                .setConstraints(androidx.work.Constraints.Builder().setRequiresBatteryNotLow(true).build())
                .build()
            androidx.work.WorkManager.getInstance(this).enqueueUniquePeriodicWork(
                "xm-engine-watchdog",
                androidx.work.ExistingPeriodicWorkPolicy.KEEP,
                request,
            )
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        installCrashLogger()
        super.onCreate(savedInstanceState)
        // 内容画到系统栏底下，页面自己按 insets 留白（米白底铺满全屏）
        WindowCompat.setDecorFitsSystemWindows(window, false)
        // Android 13+ 通知权限（targetSdk28 的 App 在新系统上默认会被关掉通知）
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
            checkSelfPermission("android.permission.POST_NOTIFICATIONS") != PackageManager.PERMISSION_GRANTED
        ) {
            requestPermissions(arrayOf("android.permission.POST_NOTIFICATIONS"), 9001)
        }

        val prefs = getSharedPreferences("xiaoman", MODE_PRIVATE)

        // 内置引擎：前台服务里解包/启动/看护（最终设计没有启动设置开关，打开 App 就自动启动）
        EngineService.start(this)

        // C2：启动后台静默上报（不阻塞 UI；无新增崩溃时什么都不做）
        kotlinx.coroutines.CoroutineScope(kotlinx.coroutines.Dispatchers.IO).launch {
            runCatching { CrashReporter.reportIfNeeded(applicationContext) }
        }

        setContent {
            val state = remember { AppState(prefs, applicationContext) }
            activeState = state
            LaunchedEffect(Unit) {
                kotlinx.coroutines.delay(3000)
                state.maybeRequestBatteryWhitelistOnce()
            }
            val systemDark = isSystemInDarkTheme()
            val night = state.resolveNight(systemDark)
            val colors = remember(state.palette, night) { xmColors(state.palette, night) }
            val bubbleStyle = remember(state.bubbleRounded, state.bubbleTail) {
                val radius = if (state.bubbleRounded) XmDimens.bubbleRadius else 12.dp
                val tail = if (state.bubbleTail) XmDimens.bubbleTail else radius
                XmBubbleStyle(radius = radius, tail = tail)
            }
            val baseDensity = LocalDensity.current
            val view = LocalView.current

            CompositionLocalProvider(
                LocalXmColors provides colors,
                LocalXmBubbleStyle provides bubbleStyle,
                LocalDensity provides Density(
                    density = baseDensity.density,
                    fontScale = baseDensity.fontScale * state.fontFactor,
                ),
            ) {
                SideEffect {
                    // 系统栏跟着主题走：夜间 → 浅色图标；白天 → 深色图标
                    window.statusBarColor = colors.bg.toArgb()
                    window.navigationBarColor = colors.bg.toArgb()
                    WindowCompat.getInsetsController(window, view).apply {
                        isAppearanceLightStatusBars = !colors.isNight
                        isAppearanceLightNavigationBars = !colors.isNight
                    }
                }
                // 返回键永远「返回上一步」：弹层/抽屉 → 页面栈逐级返回 → 最底层两次返回才退到后台
                var lastBackAt by remember { mutableLongStateOf(0L) }
                BackHandler(enabled = true) {
                    when {
                        state.drawerOpen -> state.drawerOpen = false
                        state.stack.size > 1 -> state.pop()
                        else -> {
                            val now = System.currentTimeMillis()
                            if (now - lastBackAt in 0..2000) {
                                lastBackAt = 0L
                                moveTaskToBack(true)
                            } else {
                                lastBackAt = now
                                android.widget.Toast.makeText(
                                    this@MainActivity,
                                    "再按一次返回，退到后台（不会杀掉小满）",
                                    android.widget.Toast.LENGTH_SHORT,
                                ).show()
                            }
                        }
                    }
                }
                Box(Modifier.fillMaxSize().background(colors.bg)) {
                    androidx.compose.animation.AnimatedContent(
                        targetState = state.current,
                        transitionSpec = {
                            (androidx.compose.animation.fadeIn(androidx.compose.animation.core.tween(240)) +
                                androidx.compose.animation.slideInHorizontally(androidx.compose.animation.core.tween(240)) { it / 10 })
                                .togetherWith(
                                    androidx.compose.animation.fadeOut(androidx.compose.animation.core.tween(180)) +
                                        androidx.compose.animation.slideOutHorizontally(androidx.compose.animation.core.tween(180)) { -it / 12 },
                                )
                        },
                        label = "appScreen",
                    ) { screen ->
                        when (screen) {
                            Screen.Login -> LoginScreen(state)
                            Screen.DshLogin -> DshLoginScreen(state)
                            Screen.Chat -> ChatScreen(state)
                            Screen.Settings -> SettingsScreen(state)
                            Screen.Diary -> DiaryScreen(state)
                        }
                    }
                    // 首次解包/启动/失败时，页面底部一条状态条（就绪后自动消失）
                    EngineBootBanner()
                }
            }
        }
    }

    override fun onStart() {
        super.onStart()
        activeState?.appInBackground = false
        runCatching { Prefs.of(this).edit().putBoolean("app.foreground", true).apply() }
    }

    override fun onStop() {
        super.onStop()
        activeState?.appInBackground = true
        runCatching { Prefs.of(this).edit().putBoolean("app.foreground", false).apply() }
    }
}
