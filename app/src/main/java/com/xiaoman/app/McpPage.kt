package com.xiaoman.app

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

/** 设置 → 更多 → MCP：远端 HTTP MCP 服务器（dsh-mcp-manager，live 生效不重启）。 */
@Composable
fun McpPage(state: AppState) {
    val c = LocalXmColors.current
    var name by remember { mutableStateOf("") }
    var url by remember { mutableStateOf("") }
    var token by remember { mutableStateOf("") }
    LaunchedEffect(Unit) { state.refreshMcp() }
    Column(Modifier.fillMaxWidth()) {
        XmGroupLabel("已配置的 MCP 服务器（" + state.mcpServers.size + "）")
        if (state.mcpServers.isEmpty()) {
            XmNote("还没有 MCP 服务器。第一版只支持远端 HTTP(S) MCP（手机装不了 stdio server）。")
        } else {
            state.mcpServers.forEach { server ->
                val nameValue = server.optString("name")
                val status = server.optJSONObject("status")
                val stateValue = status?.optString("state").orEmpty()
                val toolCount = status?.optInt("toolCount", 0) ?: 0
                XmGroup(Modifier.padding(horizontal = 16.dp, vertical = 3.dp)) {
                    Column(Modifier.fillMaxWidth().padding(12.dp)) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text(nameValue, fontSize = 13.sp, fontWeight = FontWeight.Medium, color = c.ink, modifier = Modifier.weight(1f))
                            Text(
                                when {
                                    stateValue == "connected" -> "已连接 · " + toolCount + " 个工具"
                                    stateValue == "connecting" -> "连接中"
                                    stateValue == "reconnecting" -> "重连中"
                                    stateValue == "waiting-credentials" -> "缺密钥"
                                    stateValue.startsWith("failed") -> "连接失败"
                                    stateValue == "disabled" -> "已停用"
                                    else -> "未知"
                                },
                                fontSize = 11.sp,
                                color = if (stateValue == "connected") c.success else c.inkSoft,
                            )
                        }
                        val lastError = status?.optString("lastError").orEmpty()
                        if (lastError.isNotBlank()) {
                            Text(lastError, fontSize = 10.sp, lineHeight = 14.sp, color = c.danger, modifier = Modifier.padding(top = 3.dp))
                        }
                        Row(Modifier.padding(top = 8.dp)) {
                            BoxText("测试连接") { state.probeMcpServer(nameValue) }
                            Spacer(Modifier.width(8.dp))
                            BoxText("重启") { state.restartMcpServer(nameValue) }
                            Spacer(Modifier.width(8.dp))
                            BoxText("删除") { state.deleteMcpServer(nameValue) }
                        }
                    }
                }
            }
        }
        XmGroupLabel("一键预设")
        XmGroup(Modifier.padding(horizontal = 16.dp)) {
            Column(Modifier.fillMaxWidth().padding(12.dp)) {
                Text("鱼的世界", fontSize = 13.sp, fontWeight = FontWeight.Medium, color = c.ink)
                Text(
                    "name=fish-world · url=https://yuyuworld.app/v1/mcp；token 在 yuyuworld.app/me 里签，粘到下面的 Token 再点添加。",
                    fontSize = 10.sp,
                    lineHeight = 15.sp,
                    color = c.inkSoft,
                    modifier = Modifier.padding(top = 3.dp),
                )
                Spacer(Modifier.height(8.dp))
                XmPillButton("鱼的世界（一键填入）", onClick = {
                    name = "fish-world"
                    url = "https://yuyuworld.app/v1/mcp"
                    token = ""
                })
            }
        }
        XmGroupLabel("添加远端 HTTP MCP")
        Column(Modifier.padding(horizontal = 16.dp)) {
            XmTextField(name, { name = it }, "名字（小写字母数字，如 fishworld）", singleLine = true)
            Spacer(Modifier.height(8.dp))
            XmTextField(url, { url = it }, "URL（https://…/mcp）", singleLine = true)
            Spacer(Modifier.height(8.dp))
            XmTextField(token, { token = it }, "Token（可选；只进系统凭据，不写明文配置）", singleLine = true, password = true)
            Spacer(Modifier.height(8.dp))
            XmSettingButton("添加并测试连接（live 生效）", onClick = {
                if (name.isBlank() || url.isBlank()) {
                    state.mcpStatus = "名字和 URL 都要填"
                } else {
                    state.addMcpServer(name, url, token)
                    name = ""
                    url = ""
                    token = ""
                }
            })
        }
        if (state.mcpBusy) {
            Text(state.mcpStatus, fontSize = 12.sp, color = c.accent, modifier = Modifier.padding(horizontal = 18.dp, vertical = 8.dp))
        } else if (state.mcpStatus.isNotBlank()) {
            Text(state.mcpStatus, fontSize = 12.sp, lineHeight = 18.sp, color = c.inkSoft, modifier = Modifier.padding(horizontal = 18.dp, vertical = 8.dp))
        }
        Column(Modifier.padding(horizontal = 16.dp)) {
            XmSettingButton("刷新配置", onClick = { state.refreshMcp() })
        }
        XmNote("Token 通过 credentials/set 存进系统凭据，配置里只用 \${credential:REF} 模板，不会出现明文。MCP 工具名形如 mcp__server__tool，和普通工具一样出现在工具卡；注意 MCP 工具不受 App 权限档约束（权限挡不住外部服务器），加之前自己确认来源可信。引擎 profile 升级时会保留这里配的 MCP 段。")
        Spacer(Modifier.height(8.dp))
    }
}

@Composable
private fun BoxText(label: String, onClick: () -> Unit) {
    val c = LocalXmColors.current
    Box(
        Modifier
            .clip(RoundedCornerShape(8.dp))
            .background(c.bubbleMe)
            .clickable(onClick = onClick)
            .padding(horizontal = 10.dp, vertical = 6.dp),
    ) {
        Text(label, fontSize = 11.sp, color = c.ink)
    }
}
