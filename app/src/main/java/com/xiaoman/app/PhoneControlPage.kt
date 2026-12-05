package com.xiaoman.app

import android.content.Intent
import android.net.Uri
import android.provider.Settings
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.ui.Alignment
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

/** 设置 → 更多 → 手机操控：只显示两个通道 + 悬浮窗权限 + 演示（不列具体操作）。 */
@Composable
fun PhoneControlPage() {
    val context = LocalContext.current
    val c = LocalXmColors.current
    var rootChecked by remember { mutableStateOf(false) }
    var rootOk by remember { mutableStateOf(false) }
    var shizuku by remember { mutableStateOf(false) }
    var overlayOk by remember { mutableStateOf(false) }
    var hint by remember { mutableStateOf("") }
    var running by remember { mutableStateOf(false) }
    val hud = remember { ControlHud(context) }
    PhoneControl.attach(context)

    fun refresh() {
        overlayOk = hud.canDraw()
        Thread {
            val channels = PhoneControl.checkChannels()
            rootOk = channels.root
            shizuku = channels.shizuku
            rootChecked = true
        }.start()
    }

    LaunchedEffect(Unit) {
        overlayOk = hud.canDraw()
        Thread {
            val channels = PhoneControl.checkChannels()
            rootOk = channels.root
            shizuku = channels.shizuku
            rootChecked = true
        }.start()
    }
    DisposableEffect(Unit) {
        hud.onStop = { running = false; hint = "已停止操控" }
        onDispose { hud.hide() }
    }

    Column(Modifier.fillMaxWidth()) {
        XmGroupLabel("通道")
        XmGroup(Modifier.padding(horizontal = 16.dp)) {
            XmNavRow(
                "root 通道（KernelSU）",
                when {
                    !rootChecked -> "检测中…"
                    rootOk -> "已授权"
                    else -> "未授权（首次使用会弹 root 请求）"
                },
                sub = "root 权限",
                chevron = false,
            )
            XmNavRow(
                "Shizuku 通道",
                if (shizuku) "已安装（待接）" else "未安装",
                sub = "未接",
                chevron = false,
                divider = false,
            )
        }
        XmGroupLabel("操控时显示悬浮小窗")
        XmGroup(Modifier.padding(horizontal = 16.dp)) {
            XmNavRow(
                "悬浮窗权限",
                if (overlayOk) "已允许" else "未允许",
                sub = "不开看不到小窗",
                chevron = false,
                divider = false,
            )
        }
        Column(Modifier.padding(horizontal = 16.dp, vertical = 8.dp)) {
            if (!overlayOk) {
                XmSettingButton("申请悬浮窗权限", onClick = {
                    runCatching {
                        context.startActivity(
                            Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION, Uri.parse("package:" + context.packageName)).apply {
                                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                            },
                        )
                    }
                    hint = "在系统页里允许「显示在其他应用上层」，回来会重新检测"
                })
            }
            Spacer(Modifier.height(8.dp))
            XmSettingButton(if (running) "演示中…" else "检测一下", onClick = {
                if (!overlayOk) {
                    hint = "先允许悬浮窗权限"
                } else if (running) {
                    hint = "演示进行中"
                } else {
                    running = true
                    hint = "开始演示：看屏幕上的小窗"
                    hud.show("正在检查 root 通道", 0, 3)
                    PhoneControlDemo.run(
                        context,
                        onProgress = { action, step, total ->
                            hud.update(action, step, total)
                        },
                        onDone = {
                            hud.update("演示完成", 3, 3)
                            Thread {
                                Thread.sleep(900)
                                hud.hide()
                            }.start()
                            running = false
                            hint = "演示完成；root 通道" + (if (rootOk) "可用" else "不可用（先看上面状态）")
                        },
                        onError = { message ->
                            hud.update("root 通道不可用（看页面状态）", 0, 1)
                            Thread {
                                Thread.sleep(2500)
                                hud.hide()
                            }.start()
                            running = false
                            hint = "演示失败：" + message
                        },
                        onStopped = {
                            hud.hide()
                            running = false
                        },
                    )
                }
            })
            Spacer(Modifier.height(8.dp))
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End, verticalAlignment = Alignment.CenterVertically) {
                XmPillButton("重新检测", onClick = {
                    rootChecked = false
                    refresh()
                    Thread { val info = PhoneControl.diagnose(); hint = "诊断：" + info }.start()
                })
            }
        }
        if (hint.isNotBlank()) {
            Text(hint, fontSize = 12.sp, lineHeight = 18.sp, color = c.inkSoft, modifier = Modifier.padding(horizontal = 18.dp, vertical = 6.dp))
        }
    }
}
