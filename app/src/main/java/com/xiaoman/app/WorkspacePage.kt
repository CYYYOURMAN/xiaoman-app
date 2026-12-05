package com.xiaoman.app

import androidx.compose.foundation.clickable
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
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import java.io.File

/** 设置 → 更多 → 工作区文件（只读预览）。 */
@Composable
fun WorkspacePage(state: AppState) {
    val c = LocalXmColors.current
    var preview by remember { mutableStateOf<File?>(null) }
    val files = remember { state.workspaceFiles() }
    Column(Modifier.fillMaxWidth()) {
        XmGroupLabel("她能看到的文件夹（" + files.size + " 个文件）")
        if (files.isEmpty()) {
            XmNote("工作区还是空的（files/home/world）。")
        } else {
            files.take(200).forEach { (file, path) ->
                XmGroup(Modifier.padding(horizontal = 16.dp, vertical = 3.dp)) {
                    Row(Modifier.fillMaxWidth().clickable { preview = file }.padding(12.dp)) {
                        Text(path, fontSize = 12.sp, color = c.ink, modifier = Modifier.weight(1f))
                        Text(fileSize(file), fontSize = 10.sp, color = c.inkSoft)
                    }
                }
            }
        }
        XmNote("只读预览；后面可以接「她改文件」的工具。")
        Spacer(Modifier.height(8.dp))
    }
    if (preview != null) {
        AlertDialog(
            onDismissRequest = { preview = null },
            title = { Text("文件预览", fontSize = 15.sp) },
            text = {
                Text(
                    state.workspaceRead(preview!!).ifBlank { "（空文件或读不了）" },
                    fontSize = 11.sp,
                    lineHeight = 16.sp,
                    modifier = Modifier,
                )
            },
            confirmButton = { TextButton(onClick = { preview = null }) { Text("关闭") } },
        )
    }
}

private fun fileSize(file: File): String = when {
    file.length() > 1024 * 1024 -> (file.length() / 1024 / 1024).toString() + "MB"
    file.length() > 1024 -> (file.length() / 1024).toString() + "KB"
    else -> file.length().toString() + "B"
}

/** 引用工作区文件：点一行插入 @相对路径 到输入框。 */
@Composable
fun WorkspacePickDialog(state: AppState, onPick: (String) -> Unit, onDismiss: () -> Unit) {
    val files = remember { state.workspaceFiles() }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("引用工作区文件", fontSize = 15.sp) },
        text = {
            Column {
                if (files.isEmpty()) {
                    Text("工作区还没有文件", fontSize = 12.sp)
                } else {
                    files.take(100).forEach { (_, path) ->
                        Text(
                            "@" + path,
                            fontSize = 12.sp,
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable { onPick("@" + path) }
                                .padding(vertical = 8.dp),
                        )
                    }
                }
            }
        },
        confirmButton = { TextButton(onClick = onDismiss) { Text("取消") } },
    )
}
