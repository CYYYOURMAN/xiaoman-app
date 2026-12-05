package com.xiaoman.app

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.ui.Alignment
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

/** 设置 → 更多 → 检查更新。 */
@Composable
fun UpdatePage(state: AppState) {
    val c = LocalXmColors.current
    LaunchedEffect(Unit) { state.checkForUpdates() }
    Column(Modifier.fillMaxWidth()) {
        XmGroupLabel("版本")
        XmGroup(Modifier.padding(horizontal = 16.dp)) {
            XmNavRow("当前版本", "v" + state.appVersion, chevron = false)
            XmSwitchRow(
                "测试版通道（beta）",
                state.updateBeta,
                {
                    state.chooseUpdateBeta(it)
                    state.checkForUpdates()
                },
                sub = if (state.updateBeta) "跟 beta 包（debug 签名，可直接覆盖安装）" else "跟正式包（release 签名）",
                divider = false,
            )
        }
        if (!state.updateBusy && state.updateStatus.isBlank()) {
            XmNote("点「重新检查」联网检查更新。")
        }
        if (state.updateStatus.isNotBlank()) {
            Text(
                state.updateStatus,
                fontSize = 12.sp,
                lineHeight = 18.sp,
                color = if (state.updatePageUrl.isNotBlank()) c.accent else c.inkSoft,
                modifier = Modifier.padding(horizontal = 18.dp, vertical = 10.dp),
            )
        }
        Column(Modifier.padding(horizontal = 16.dp)) {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End, verticalAlignment = Alignment.CenterVertically) {
                XmPillButton("重新检查", onClick = { state.checkForUpdates() })
                Spacer(Modifier.width(10.dp))
                if (state.updateApkUrl.isNotBlank()) {
                    XmPillButton("下载最新 APK", onClick = { state.openUpdateApk() })
                } else if (state.updatePageUrl.isNotBlank()) {
                    XmPillButton("打开页面", onClick = { state.openUpdatePage() })
                }
            }
        }
        Spacer(Modifier.height(8.dp))
    }
}
