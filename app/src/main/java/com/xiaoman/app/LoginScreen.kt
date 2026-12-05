package com.xiaoman.app

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.xiaoman.app.engine.EngineManager
import com.xiaoman.app.engine.EnginePhase
import com.xiaoman.app.engine.EngineState
import kotlinx.coroutines.delay

/**
 * 登录/引导页（照 xiaoman-login-design.html）：
 *  - 本地模式：小满 logo + 介绍（记得你/主动说话/日记/引擎在手机）+ 主按钮「用 DSH 登录」+ 次按钮「连服务器（可选）」；
 *  - 服务器模式：地址 + 令牌 + 连接（保留）。
 * 「用 DSH 登录」进内嵌 WebView（只登录用），登录态在本地引擎 DSH_HOME，下次直接进聊天。
 */
@Composable
fun LoginScreen(state: AppState) {
    val c = LocalXmColors.current
    val loginContext = androidx.compose.ui.platform.LocalContext.current
    val context = LocalContext.current
    val manager = remember(context) { EngineManager.get(context) }
    val engineState = manager.state.value
    val fromSettings = state.stack.size > 1
    val localMode = state.source == EngineSource.Local
    val localReady = engineState.phase == EnginePhase.Ready && !engineState.token.isNullOrBlank()

    // 引擎就绪且用户没有主动回登录页 → 直接进对话（DSH 登录过一次后下次直接进）
    LaunchedEffect(localReady, localMode, state.loginManual) {
        if (localReady && localMode && !state.loginManual && state.stack.lastOrNull() == Screen.Login) {
            delay(450)
            if (!state.loginManual && state.stack.lastOrNull() == Screen.Login) state.enterLocalEngine()
        }
    }

    Column(Modifier.fillMaxSize()) {
        if (fromSettings) {
            XmTopBar(title = "连接", onBack = { state.pop() })
        } else {
            Spacer(Modifier.height(8.dp))
        }
        Column(
            Modifier
                .fillMaxSize()
                .verticalScroll(rememberScrollState())
                .imePadding()
                .navigationBarsPadding()
                .padding(horizontal = 16.dp),
        ) {
            Spacer(Modifier.height(if (fromSettings) 18.dp else 40.dp))
            // logo：暖橙渐变圆角方块 + 白色线条星
            Box(
                Modifier
                    .size(76.dp)
                    .clip(RoundedCornerShape(24.dp))
                    .background(Brush.linearGradient(listOf(Color(0xFFF5D9B8), c.accent))),
                contentAlignment = Alignment.Center,
            ) {
                LineIcon(XmIcon.Sparkle, Color.White, size = 38.dp, stroke = 1.6.dp)
            }
            Spacer(Modifier.height(16.dp))
            Text(state.displayName, fontSize = XmType.logo, fontWeight = FontWeight.SemiBold, letterSpacing = 2.sp, color = c.ink)
            Spacer(Modifier.height(8.dp))
            if (localMode) {
                Text("住在你手机里、记得你。", fontSize = XmType.secondary, lineHeight = 25.sp, color = c.inkSoft)
                Text("第一次见，先登录一下。", fontSize = XmType.secondary, lineHeight = 25.sp, color = c.inkSoft)
                Spacer(Modifier.height(14.dp))
                listOf(
                    "· 她记得你说过的事、你的偏好",
                    "· 你不在的时候，她会主动找你说话",
                    "· 写关于你的日记，你可以偶尔翻",
                ).forEach { line ->
                    Text(line, fontSize = 13.sp, lineHeight = 23.sp, color = c.inkSoft)
                }
                Text("· 引擎在你手机里，不用服务器", fontSize = 13.sp, lineHeight = 23.sp, color = c.accent)
            } else {
                Text("连服务器", fontSize = XmType.secondary, lineHeight = 25.sp, color = c.inkSoft)
                Text("地址和令牌在服务器的设置页里。", fontSize = XmType.secondary, lineHeight = 25.sp, color = c.inkSoft)
            }
            Spacer(Modifier.height(24.dp))

            if (localMode) {
                // 主按钮：用 DSH 登录（内嵌 WebView 登 DeepSeek 账号，不用填 API key）
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.Center) {
                    Box(
                        Modifier
                            .clip(androidx.compose.foundation.shape.CircleShape)
                            .background(c.accent)
                            .clickable {
                                runCatching { XmHaptics.press(loginContext) }
                                state.navigate(Screen.DshLogin)
                            }
                            .padding(horizontal = 28.dp, vertical = 10.dp),
                        contentAlignment = Alignment.Center,
                    ) {
                        Text(
                            if (localReady) "用 DSH 登录" else "用 DSH 登录（引擎启动中…）",
                            fontSize = XmType.title,
                            color = Color.White,
                            fontWeight = FontWeight.SemiBold,
                        )
                    }
                }
                Spacer(Modifier.height(10.dp))
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.Center) {
                    Text(
                        "连服务器（可选）",
                        fontSize = XmType.secondary,
                        color = c.inkSoft,
                        modifier = Modifier
                            .clip(RoundedCornerShape(8.dp))
                            .clickable { state.toggleSource() }
                            .padding(horizontal = 12.dp, vertical = 8.dp),
                    )
                }
                Spacer(Modifier.height(10.dp))
                Text(
                    if (localReady) "已经登录过？直接进对话 ›" else engineLoadingText(engineState),
                    fontSize = XmType.caption,
                    color = c.inkSoft,
                    modifier = Modifier
                        .clip(RoundedCornerShape(8.dp))
                        .clickable {
                            if (localReady) state.enterLocalEngine() else state.retryEngine()
                        }
                        .padding(vertical = 6.dp, horizontal = 2.dp),
                )
                Spacer(Modifier.height(14.dp))
                LocalEngineCard(engineState)
                if (engineState.phase == EnginePhase.Failed) {
                    Spacer(Modifier.height(10.dp))
                    Text(
                        "引擎启动失败：" + (engineState.error ?: "未知错误"),
                        fontSize = XmType.caption,
                        color = c.accent,
                    )
                    Text(
                        "下一步：点上面「用 DSH 登录」旁边的重试；设置 → 引擎 可以看最近日志。",
                        fontSize = XmType.caption,
                        lineHeight = 18.sp,
                        color = c.inkSoft,
                    )
                }
            } else {
                XmField(
                    label = "地址",
                    value = state.address,
                    onValueChange = { state.onAddressChange(it) },
                    placeholder = if (state.address.isBlank()) "未配置（例如 http://你的电脑:3080）" else state.address,
                    keyboardType = KeyboardType.Uri,
                )
                Spacer(Modifier.height(16.dp))
                XmField(
                    label = "令牌",
                    value = state.token,
                    onValueChange = { state.onTokenChange(it) },
                    placeholder = "服务器页面地址里的 token / 配对码",
                    keyboardType = KeyboardType.Text,
                )
                state.connectError?.let { error ->
                    Spacer(Modifier.height(10.dp))
                    Text(error, fontSize = XmType.caption, lineHeight = 18.sp, color = c.ink)
                }
                Spacer(Modifier.height(18.dp))
                PrimaryButton(text = "连接", loading = state.connecting, onClick = { state.connect() })
                Spacer(Modifier.height(12.dp))
                Text(
                    "或者：用手机内置引擎",
                    fontSize = XmType.caption,
                    color = c.accent,
                    modifier = Modifier
                        .clip(RoundedCornerShape(8.dp))
                        .clickable { state.toggleSource() }
                        .padding(vertical = 8.dp, horizontal = 2.dp),
                )
            }

            Spacer(Modifier.height(12.dp))
        }
    }
}

/** 登录页的引擎状态卡：状态点 + 一行人话 + 端口/Node 小字。 */
@Composable
private fun LocalEngineCard(engineState: EngineState) {
    val c = LocalXmColors.current
    val failed = engineState.phase == EnginePhase.Failed
    val ready = engineState.phase == EnginePhase.Ready
    XmCard {
        Column(Modifier.padding(16.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                if (!ready && !failed) {
                    CircularProgressIndicator(
                        modifier = Modifier.size(13.dp),
                        strokeWidth = 1.6.dp,
                        color = c.accent,
                    )
                } else {
                    Box(Modifier.size(8.dp).clip(CircleShape).background(if (failed) c.danger else c.success))
                }
                Spacer(Modifier.width(9.dp))
                Text(
                    "内置引擎 · " + engineState.phaseLabel,
                    fontSize = 13.sp,
                    fontWeight = FontWeight.Medium,
                    color = c.ink,
                )
                if (engineState.phase == EnginePhase.Installing) {
                    Spacer(Modifier.width(8.dp))
                    Text(engineState.progress.toString() + "%", fontSize = 11.sp, color = c.inkSoft)
                }
            }
            Spacer(Modifier.height(7.dp))
            Text(engineDetails(engineState), fontSize = 12.sp, lineHeight = 18.sp, color = c.inkSoft)
            if (engineState.phase == EnginePhase.Failed) {
                Spacer(Modifier.height(6.dp))
                Text(engineState.error ?: "启动失败", fontSize = 12.sp, lineHeight = 18.sp, color = c.danger)
            }
        }
    }
}

private fun engineDetails(engineState: EngineState): String = when (engineState.phase) {
    EnginePhase.Idle -> "还没有开始启动。点上面的按钮启动。"
    EnginePhase.Installing -> engineState.message + "（首次启动要解包，约 10 秒）"
    EnginePhase.Starting -> engineState.message + (engineState.nodeVersion?.let { " · Node " + it } ?: "")
    EnginePhase.Ready ->
        "127.0.0.1:" + engineState.port + " · Node " + (engineState.nodeVersion ?: "?") +
            " · 已就绪，回复走本机引擎"
    EnginePhase.Failed -> "引擎没起来。设置 → 引擎 可以看日志。"
}

private fun engineLoadingText(engineState: EngineState): String = when (engineState.phase) {
    EnginePhase.Installing -> "解包中 " + engineState.progress + "%"
    EnginePhase.Starting -> "启动中…"
    EnginePhase.Idle -> "准备启动…"
    EnginePhase.Failed -> "启动失败"
    EnginePhase.Ready -> "进入对话"
}

@Composable
fun XmField(
    label: String,
    value: String,
    onValueChange: (String) -> Unit,
    placeholder: String,
    keyboardType: KeyboardType = KeyboardType.Text,
) {
    val c = LocalXmColors.current
    Column(Modifier.fillMaxWidth()) {
        Text(
            label,
            fontSize = XmType.caption,
            color = c.inkSoft,
            modifier = Modifier.padding(bottom = 6.dp),
        )
        Box(
            Modifier
                .fillMaxWidth()
                .height(50.dp)
                .clip(RoundedCornerShape(XmDimens.fieldRadius))
                .background(c.boxBg)
                .border(1.dp, c.line, RoundedCornerShape(XmDimens.fieldRadius))
                .padding(horizontal = 14.dp),
            contentAlignment = Alignment.CenterStart,
        ) {
            if (value.isEmpty()) {
                Text(
                    placeholder,
                    fontSize = XmType.body,
                    color = c.inkSoft.copy(alpha = 0.75f),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            BasicTextField(
                value = value,
                onValueChange = onValueChange,
                singleLine = true,
                textStyle = TextStyle(fontSize = XmType.body, color = c.ink),
                cursorBrush = SolidColor(c.ink),
                keyboardOptions = KeyboardOptions(keyboardType = keyboardType),
                modifier = Modifier.fillMaxWidth(),
            )
        }
    }
}
