package com.xiaoman.app

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

/** 设置 → 更多 → 双引擎同步：连接测试 / 备份 / 恢复（last-writer-wins）。 */
@Composable
fun SyncPage(state: AppState) {
    val c = LocalXmColors.current
    var baseUrl by remember { mutableStateOf(state.syncBaseUrl) }
    var token by remember { mutableStateOf(state.syncToken) }
    var confirmRestore by remember { mutableStateOf(false) }
    LaunchedEffect(Unit) { state.syncList() }
    Column(Modifier.fillMaxWidth()) {
        XmGroupLabel("服务器")
        Column(Modifier.padding(horizontal = 16.dp)) {
            XmTextField(baseUrl, {
                baseUrl = it
                state.updateSyncBaseUrl(it)
            }, "服务器地址，例如 http://<你的电脑IP>:8319", singleLine = true)
            Spacer(Modifier.height(8.dp))
            XmTextField(token, {
                token = it
                state.updateSyncToken(it)
            }, "Token（服务器 /srv/xiaoman-sync/token.txt）", singleLine = true, password = true)
            Spacer(Modifier.height(8.dp))
            XmSettingButton("连接测试（GET /api/health）", onClick = { state.syncHealthTest() })
        }
        XmGroupLabel("备份（手机 → 服务器）")
        Column(Modifier.padding(horizontal = 16.dp)) {
            XmSettingButton("备份会话 + 记忆 + 日记", onClick = { state.syncBackup() })
        }
        XmGroupLabel("恢复（服务器 → 手机，覆盖，last-writer-wins）")
        Column(Modifier.padding(horizontal = 16.dp)) {
            XmSettingButton("从服务器恢复（先确认）", onClick = {
                state.syncList()
                confirmRestore = true
            })
        }
        if (state.syncBusy) {
            Text(state.syncStatus, fontSize = 12.sp, color = c.accent, modifier = Modifier.padding(horizontal = 18.dp, vertical = 10.dp))
        } else if (state.syncStatus.isNotBlank()) {
            Text(state.syncStatus, fontSize = 12.sp, color = c.inkSoft, modifier = Modifier.padding(horizontal = 18.dp, vertical = 10.dp))
        }
        if (state.syncServerFiles.isNotEmpty()) {
            XmGroupLabel("服务器上的文件（" + state.syncServerFiles.size + "）")
            state.syncServerFiles.take(30).forEach { item ->
                Row(Modifier.fillMaxWidth().padding(horizontal = 18.dp, vertical = 3.dp)) {
                    val shownName = if (item.second.length > 24) item.second.take(24) + "…" else item.second
                    Text(item.first.padEnd(9) + "  " + shownName, fontSize = 11.sp, color = c.inkSoft)
                }
            }
        }
        XmNote("备份会把手机上的会话/记忆/日记逐个 POST 到服务器；恢复会下载并覆盖手机对应文件（冲突按 last-writer-wins）。恢复会话后需要重启引擎/重开 App 才能看到。")
        Spacer(Modifier.height(8.dp))
    }
    if (confirmRestore) {
        AlertDialog(
            onDismissRequest = { confirmRestore = false },
            title = { Text("从服务器恢复？") },
            text = { Text("会用服务器上的会话/记忆/日记覆盖手机本地（last-writer-wins）。确定继续？", fontSize = 13.sp) },
            confirmButton = {
                TextButton(onClick = {
                    confirmRestore = false
                    state.syncRestore()
                }) { Text("恢复", color = c.danger) }
            },
            dismissButton = {
                TextButton(onClick = { confirmRestore = false }) { Text("取消") }
            },
        )
    }
}
