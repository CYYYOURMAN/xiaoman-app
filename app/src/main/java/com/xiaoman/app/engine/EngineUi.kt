package com.xiaoman.app.engine

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import com.xiaoman.app.LocalXmColors
import com.xiaoman.app.XmDimens
import com.xiaoman.app.XmGroup
import com.xiaoman.app.XmNavRow
import com.xiaoman.app.XmType

/**
 * 引擎状态 UI（App 内可见证据）：
 *   1. EngineStatusSection() —— 设置页「引擎」一栏 + 详情弹窗；
 *   2. EngineBootBanner() —— 首次解包/启动/失败时压在页面底部的一条状态条。
 */
@Composable
fun EngineStatusSection() {
    val context = LocalContext.current
    val manager = remember(context) { EngineManager.get(context) }
    val state = manager.state.value
    var showDetail by remember { mutableStateOf(false) }

    XmGroup {
        XmNavRow(
            label = "内置引擎",
            value = state.phaseLabel,
            sub = engineSubtitle(state),
            chevron = true,
            onClick = { showDetail = true },
            divider = false,
        )
    }
    if (showDetail) {
        EngineDetailDialog(state = state, onDismiss = { showDetail = false })
    }
}

@Composable
private fun engineSubtitle(state: EngineState): String = when (state.phase) {
    EnginePhase.Idle -> "未启动"
    EnginePhase.Installing -> state.message + " " + state.progress + "%"
    EnginePhase.Starting -> state.message + (state.nodeVersion?.let { " · Node " + it } ?: "")
    EnginePhase.Ready -> (state.profile.ifBlank { "?" } + "人格 · Node " + (state.nodeVersion ?: "?") + " · 端口 " + state.port + " · PID " + (state.pid ?: "?"))
    EnginePhase.Failed -> "启动失败：" + (state.error ?: "未知错误") + "（点开看日志）"
}

@Composable
fun EngineBootBanner() {
    val context = LocalContext.current
    val manager = remember(context) { EngineManager.get(context) }
    val state = manager.state.value
    if (state.phase != EnginePhase.Installing &&
        state.phase != EnginePhase.Starting &&
        state.phase != EnginePhase.Failed
    ) {
        return
    }
    val c = LocalXmColors.current
    val failed = state.phase == EnginePhase.Failed
    val text = when (state.phase) {
        EnginePhase.Installing -> state.message
        EnginePhase.Starting -> state.message
        else -> "引擎启动失败 · 设置里看详情"
    }
    Box(
        modifier = Modifier.fillMaxSize().navigationBarsPadding().padding(bottom = 16.dp),
        contentAlignment = Alignment.BottomCenter,
    ) {
        Row(
            modifier = Modifier
                .clip(RoundedCornerShape(20.dp))
                .background(c.boxBg)
                .border(1.dp, if (failed) c.accent else c.line, RoundedCornerShape(20.dp))
                .padding(horizontal = 14.dp, vertical = 9.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            if (failed) {
                Box(Modifier.size(8.dp).clip(CircleShape).background(c.accent))
            } else {
                CircularProgressIndicator(
                    modifier = Modifier.size(13.dp),
                    strokeWidth = 1.6.dp,
                    color = c.accent,
                )
            }
            Spacer(Modifier.width(9.dp))
            Text(
                text = "内置引擎 · " + text,
                fontSize = 12.sp,
                color = c.ink,
            )
            if (state.phase == EnginePhase.Installing) {
                Spacer(Modifier.width(8.dp))
                Text(state.progress.toString() + "%", fontSize = 11.sp, color = c.inkSoft)
            }
        }
    }
}

@Composable
fun EngineDetailDialog(state: EngineState, onDismiss: () -> Unit) {
    val c = LocalXmColors.current
    Dialog(onDismissRequest = onDismiss) {
        Column(
            Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(18.dp))
                .background(c.bubbleIt)
                .padding(20.dp),
        ) {
            Text("内置引擎", fontSize = 16.sp, fontWeight = FontWeight.SemiBold, color = c.ink)
            Text(
                "Termux 环境 + Node 运行时 + DSH 引擎（本机 127.0.0.1）",
                fontSize = XmType.caption,
                color = c.inkSoft,
                modifier = Modifier.padding(top = 4.dp),
            )
            Spacer(Modifier.height(10.dp))
            DetailRow("状态", state.phaseLabel + " · " + state.message)
            DetailRow("人格", state.profile.ifBlank { "—" } + (if (state.profile == "小满") "（--profile xiaoman）" else "（--profile web 回退）"))
            DetailRow("Node", state.nodeVersion ?: "未就绪")
            DetailRow("引擎端口", "127.0.0.1:" + state.port + (if (state.url != null) "（已就绪）" else ""))
            DetailRow("进程", state.pid?.toString() ?: "—")
            state.error?.let { DetailRow("错误", it) }
            state.installInfo?.let { DetailRow("解包", it) }

            if (state.log.isNotEmpty()) {
                Spacer(Modifier.height(8.dp))
                Text("最近日志", fontSize = 11.sp, color = c.inkSoft)
                Column(
                    Modifier
                        .fillMaxWidth()
                        .height(132.dp)
                        .padding(top = 4.dp)
                        .verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(2.dp),
                ) {
                    state.log.takeLast(40).forEach { line ->
                        Text(
                            line,
                            fontSize = 9.sp,
                            lineHeight = 12.sp,
                            fontFamily = FontFamily.Monospace,
                            color = c.inkSoft,
                        )
                    }
                }
            }

            Spacer(Modifier.height(12.dp))
            Box(
                Modifier
                    .fillMaxWidth()
                    .height(44.dp)
                    .clip(RoundedCornerShape(XmDimens.fieldRadius))
                    .background(c.bubbleMe)
                    .clickable(onClick = onDismiss),
                contentAlignment = Alignment.Center,
            ) {
                Text("知道了", fontSize = 14.sp, fontWeight = FontWeight.SemiBold, color = c.ink)
            }
        }
    }
}

@Composable
private fun DetailRow(label: String, value: String) {
    val c = LocalXmColors.current
    Row(Modifier.fillMaxWidth().padding(vertical = 3.dp), verticalAlignment = Alignment.Top) {
        Text(label, fontSize = 12.sp, color = c.inkSoft, modifier = Modifier.width(64.dp))
        Text(value, fontSize = 12.sp, lineHeight = 17.sp, color = c.ink, modifier = Modifier.weight(1f))
    }
}
