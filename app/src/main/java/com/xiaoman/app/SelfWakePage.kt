package com.xiaoman.app

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.launch

/** 设置 → 更多 → 自己醒：自唤醒节律（WorkManager 15 分钟粒度 + 条件检查）。 */
@Composable
fun SelfWakePage(state: AppState) {
    val c = LocalXmColors.current
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var tick by remember { mutableIntStateOf(0) }
    var busy by remember { mutableStateOf(false) }
    val enabled = remember(tick) { SelfWake.enabled(context) }
    val interval = remember(tick) { SelfWake.intervalMin(context) }
    val start = remember(tick) { SelfWake.quietStart(context) }
    val end = remember(tick) { SelfWake.quietEnd(context) }
    val limit = remember(tick) { SelfWake.dailyLimit(context) }
    val todayCount = remember(tick) { SelfWake.todayCount(context) }
    val todayChars = remember(tick) { SelfWake.todayChars(context) }
    val log = remember(tick) { SelfWake.recentLog(context) }

    Column(Modifier.fillMaxWidth()) {
        XmGroupLabel("自己醒")
        XmGroup(Modifier.padding(horizontal = 16.dp, vertical = 8.dp)) {
            XmSwitchRow(
                "自己醒",
                enabled,
                {
                    SelfWake.setEnabled(context, it)
                    tick++
                },
                sub = "每隔一阵自己醒来看看，写点小日子或跟你说句话",
                divider = false,
            )
        }
        XmNote("按间隔醒；系统省电可能延迟几分钟。")
        XmGroupLabel("节律")
        XmGroup(Modifier.padding(horizontal = 16.dp, vertical = 8.dp)) {
            XmOptionRow("30 分钟", selected = interval == 30, onClick = { SelfWake.setIntervalMin(context, 30); tick++ })
            XmOptionRow("45 分钟", selected = interval == 45, onClick = { SelfWake.setIntervalMin(context, 45); tick++ })
            XmOptionRow("60 分钟", selected = interval == 60, onClick = { SelfWake.setIntervalMin(context, 60); tick++ }, )
        }
        XmGroup(Modifier.padding(horizontal = 16.dp, vertical = 8.dp)) {
            XmNavRow("深夜不扰", String.format("%02d:00 - %02d:00", start, end) + "（不唤醒）", chevron = false, divider = false)
            Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                XmPillButton("提前 1 小时", onClick = {
                    SelfWake.setQuiet(context, (start + 23) % 24, (end + 23) % 24)
                    tick++
                })
                Spacer(Modifier.width(8.dp))
                XmPillButton("推后 1 小时", onClick = {
                    SelfWake.setQuiet(context, (start + 1) % 24, (end + 1) % 24)
                    tick++
                })
            }
        }
        XmGroup(Modifier.padding(horizontal = 16.dp, vertical = 8.dp)) {
            XmNavRow("每日上限", limit.toString() + " 次", chevron = false)
            Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                XmPillButton("-4", onClick = { SelfWake.setDailyLimit(context, (limit - 4).coerceAtLeast(4)); tick++ })
                Spacer(Modifier.width(8.dp))
                XmPillButton("+4", onClick = { SelfWake.setDailyLimit(context, (limit + 4).coerceAtMost(96)); tick++ })
            }
        }
        XmGroupLabel("今天")
        XmNote("今日 " + todayCount + " 次 · 约 " + todayChars + " 字")
        Column(Modifier.padding(horizontal = 16.dp, vertical = 6.dp)) {
            XmSettingButton(if (busy) "正在试一次…" else "现在试一次", onClick = {
                if (busy) return@XmSettingButton
                busy = true
                scope.launch {
                    val result = SelfWake.runOnce(context, force = true)
                    state.reloadChatFromStore()
                    state.hint = result
                    busy = false
                    tick++
                }
            })
            Spacer(Modifier.width(0.dp))
        }
        XmGroupLabel("今日记录")
        if (log.isEmpty()) {
            XmNote("还没有记录。到点她会自己醒，或者点上面的「现在试一次」。")
        } else {
            Column(Modifier.padding(horizontal = 16.dp, vertical = 4.dp)) {
                log.forEach { line ->
                    Text(SelfWake.describeLogLine(line), fontSize = 11.sp, color = c.inkSoft, modifier = Modifier.padding(vertical = 2.dp))
                }
            }
        }
        Spacer(Modifier.width(0.dp))
    }
}
