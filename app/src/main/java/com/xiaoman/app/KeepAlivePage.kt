package com.xiaoman.app

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

/** 设置 → 更多 → 保活：4 项状态 + 入口，帮助用户把 App 加进系统白名单。 */
@Composable
fun KeepAlivePage(state: AppState) {
    val c = LocalXmColors.current
    val context = LocalContext.current
    var autoStartOpened by remember { mutableStateOf(false) }
    LaunchedEffect(Unit) {
        state.refreshBatteryOptimization()
    }
    Column(Modifier.fillMaxWidth()) {
        XmGroupLabel("系统保活")
        XmGroup(Modifier.padding(horizontal = 16.dp, vertical = 8.dp)) {
            KeepAliveRow(
                title = "电池优化白名单",
                status = if (state.batteryOptimizationIgnored) "已允许" else "未允许",
                ok = state.batteryOptimizationIgnored,
                action = "去设置",
                onAction = { state.requestIgnoreBatteryOptimizations() },
            )
            KeepAliveRow(
                title = "自启动 / 后台活动",
                status = if (autoStartOpened) "已打开系统页" else "需手动允许",
                ok = autoStartOpened,
                action = "去设置",
                onAction = {
                    autoStartOpened = true
                    val opened = KeepAlive.openAutoStart(context)
                    if (!opened) {
                        KeepAlive.openAppDetails(context)
                        state.hint = "没找到厂商自启动页，已打开应用详情：手动允许「自启动/后台活动」"
                    }
                },
            )
            KeepAliveRow(
                title = "最近任务加锁",
                status = "需手动（长按卡片上锁）",
                ok = false,
                action = "看做法",
                onAction = { state.hint = "打开最近任务，长按小满卡片 → 点右上角锁图标；划掉任务时就不会被系统清理" },
            )
        }
        XmNote("保活是为了让她在你离开后还能回消息；系统清理策略因厂商而异，不保证 100% 常驻。" + "\n" + "通知权限 → 设置 → 更多 → 系统通知")
        Spacer(Modifier.width(0.dp))
    }
}

@Composable
private fun KeepAliveRow(
    title: String,
    status: String,
    ok: Boolean,
    action: String,
    onAction: () -> Unit,
) {
    val c = LocalXmColors.current
    Row(
        Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f)) {
            Text(title, fontSize = 14.sp, color = c.ink, maxLines = 1, softWrap = false)
            Text(
                status,
                fontSize = 10.sp,
                color = if (ok) c.accent else c.inkSoft,
                maxLines = 1,
                modifier = Modifier.padding(top = 2.dp),
            )
        }
        XmPillButton(action, onClick = onAction)
    }
}
