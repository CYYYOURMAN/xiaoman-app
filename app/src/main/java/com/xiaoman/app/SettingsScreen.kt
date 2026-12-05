package com.xiaoman.app
import kotlinx.coroutines.launch
import androidx.compose.animation.togetherWith

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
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
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import com.xiaoman.app.engine.EngineConfig
import com.xiaoman.app.engine.EngineManager
import com.xiaoman.app.engine.EnginePhase
import java.io.File
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext

/** 设置页分层（照 xiaoman-settings-preview.html）：一级 → 二级 → 三级，全部在 Compose 内导航。 */
enum class SettingsPage(val title: String) {
    Home("设置"),
    GroupHer("小满"),
    GroupLook("外观"),
    GroupMove("主动"),
    GroupEngine("引擎"),
    GroupData("数据"),
    HerName("名字与称呼"),
    HerTalk("说话方式"),
    HerPersona("性格与心情"),
    HerMemory("她记得的"),
    Look("外观"),
    ActiveTogether("主动找我"),
    SelfWake("自己醒"),
    NotifyKeepAlive("通知与保活"),
    Engine("引擎"),
    Key("模型与密钥"),
    MoreCapabilities("能力中心"),
    Tools("工具与扩展"),
    SyncAccount("同步与账号"),
    MoreUsage("用量"),
    MoreTickets("她提的问题"),
    AboutUpdate("关于与更新"),
    DataSecurity("数据与安全"),
}

private enum class CleanTarget { Chat, Memory }

private fun parentOf(page: SettingsPage): SettingsPage = when (page) {
    SettingsPage.Home -> SettingsPage.Home
    SettingsPage.GroupHer, SettingsPage.GroupLook, SettingsPage.GroupMove,
    SettingsPage.GroupEngine, SettingsPage.GroupData -> SettingsPage.Home
    SettingsPage.HerName, SettingsPage.HerTalk, SettingsPage.HerPersona, SettingsPage.HerMemory -> SettingsPage.GroupHer
    SettingsPage.Look -> SettingsPage.GroupLook
    SettingsPage.ActiveTogether, SettingsPage.SelfWake, SettingsPage.NotifyKeepAlive -> SettingsPage.GroupMove
    SettingsPage.Engine, SettingsPage.Key, SettingsPage.MoreCapabilities, SettingsPage.Tools -> SettingsPage.GroupEngine
    SettingsPage.SyncAccount, SettingsPage.MoreUsage, SettingsPage.MoreTickets,
    SettingsPage.AboutUpdate, SettingsPage.DataSecurity -> SettingsPage.GroupData
}

@Composable
fun SettingsScreen(state: AppState) {
    var page by remember { mutableStateOf(SettingsPage.Home) }
    LaunchedEffect(Unit) {
        if (state.pendingKeepAlivePage) {
            page = SettingsPage.NotifyKeepAlive
            state.clearPendingKeepAlivePage()
        }
    }
    var cleanTarget by remember { mutableStateOf<CleanTarget?>(null) }
    var editMood by remember { mutableStateOf<Int?>(null) } // null=关；-1=新增；>=0=改某条

    val goBack: () -> Unit = {
        if (page == SettingsPage.Home) state.pop() else page = parentOf(page)
    }
    BackHandler(enabled = page != SettingsPage.Home) { page = parentOf(page) }

    LaunchedEffect(state.hint) {
        val h = state.hint
        if (h != null) {
            delay(2400)
            if (state.hint == h) state.hint = null
        }
    }

    Box(Modifier.fillMaxSize()) {
        Column(Modifier.fillMaxSize()) {
            XmTopBar(
                title = page.title,
                onBack = goBack,
            )
            Column(
                Modifier
                    .fillMaxSize()
                    .verticalScroll(rememberScrollState())
                    .imePadding()
                    .navigationBarsPadding()
                    .padding(bottom = 40.dp),
            ) {
                androidx.compose.animation.AnimatedContent(
                    targetState = page,
                    transitionSpec = {
                        (androidx.compose.animation.fadeIn(androidx.compose.animation.core.tween(240)) +
                            androidx.compose.animation.slideInHorizontally(androidx.compose.animation.core.tween(240)) { it / 16 })
                            .togetherWith(
                                androidx.compose.animation.fadeOut(androidx.compose.animation.core.tween(180)) +
                                    androidx.compose.animation.slideOutHorizontally(androidx.compose.animation.core.tween(180)) { -it / 24 },
                            )
                    },
                    label = "settingsPage",
                ) { target ->
                    Column(Modifier.fillMaxWidth()) {
                    when (target) {
                    SettingsPage.Home -> HomePage(state) { page = it }
                    SettingsPage.GroupHer -> GroupPage(state, onOpen = { page = it }, rows = listOf(
                        "名字与称呼" to SettingsPage.HerName,
                        "说话方式" to SettingsPage.HerTalk,
                        "性格与心情" to SettingsPage.HerPersona,
                        "她记得的" to SettingsPage.HerMemory,
                    ))
                    SettingsPage.GroupLook -> GroupPage(state, onOpen = { page = it }, rows = listOf(
                        "外观" to SettingsPage.Look,
                    ))
                    SettingsPage.GroupMove -> GroupPage(state, onOpen = { page = it }, rows = listOf(
                        "主动找我" to SettingsPage.ActiveTogether,
                        "自己醒" to SettingsPage.SelfWake,
                        "通知与保活" to SettingsPage.NotifyKeepAlive,
                    ))
                    SettingsPage.GroupEngine -> GroupPage(state, onOpen = { page = it }, rows = listOf(
                        "引擎" to SettingsPage.Engine,
                        "模型与密钥" to SettingsPage.Key,
                        "能力中心" to SettingsPage.MoreCapabilities,
                        "工具与扩展" to SettingsPage.Tools,
                    ))
                    SettingsPage.GroupData -> GroupPage(state, onOpen = { page = it }, rows = listOf(
                        "同步与账号" to SettingsPage.SyncAccount,
                        "用量" to SettingsPage.MoreUsage,
                        "她提的问题" to SettingsPage.MoreTickets,
                        "关于与更新" to SettingsPage.AboutUpdate,
                        "数据与安全" to SettingsPage.DataSecurity,
                    ))

                    // 她
                    SettingsPage.HerName -> {
                        XmGroupLabel("她叫什么")
                        NamePage(state)
                        XmGroupLabel("她怎么叫你")
                        CallNamePage(state)
                    }
                    SettingsPage.HerTalk -> {
                        XmGroupLabel("说话风格")
                        TalkStylePage(state)
                        XmGroupLabel("第一句话")
                        FirstLinePage(state)
                    }
                    SettingsPage.HerPersona -> {
                        XmGroupLabel("性格")
                        PersonaPage(state)
                        XmGroupLabel("心情规则")
                        MoodRulesPage(state, onEdit = { editMood = it })
                    }
                    SettingsPage.HerMemory -> {
                        MemoryPage(state)
                        DiarySettingPage(state)
                        HerLifePage(state)
                    }

                    // 样子
                    SettingsPage.Look -> {
                        XmGroupLabel("颜色")
                        ColorPage(state)
                        XmGroupLabel("夜间")
                        NightPage(state)
                        XmGroupLabel("字体大小")
                        FontPage(state)
                        XmGroupLabel("动画")
                        AnimPage(state)
                    }

                    // 她什么时候会动
                    SettingsPage.ActiveTogether -> {
                        XmGroupLabel("什么时候可以找我")
                        ActiveWhenPage(state)
                        XmGroupLabel("多久可以找一次")
                        ActiveFrequencyPage(state)
                    }
                    SettingsPage.SelfWake -> SelfWakePage(state)
                    SettingsPage.NotifyKeepAlive -> {
                        MoreNotifyPage(state)
                        KeepAlivePage(state)
                    }

                    // 引擎与能力
                    SettingsPage.Engine -> EnginePage(state)
                    SettingsPage.Key -> KeyPage(state)
                    SettingsPage.MoreCapabilities -> CapabilitiesPage(state)
                    SettingsPage.Tools -> ToolsPage(state)

                    // 数据与关于
                    SettingsPage.SyncAccount -> {
                        SyncPage(state)
                        MoreAccountPage(state)
                    }
                    SettingsPage.MoreUsage -> MoreUsagePage(state)
                    SettingsPage.MoreTickets -> TicketsPage(state)
                    SettingsPage.AboutUpdate -> {
                        AboutPage(state)
                        UpdatePage(state)
                    }
                    SettingsPage.DataSecurity -> DataPage { target -> cleanTarget = target }
                }
                    }
                }
            }
        }
        state.hint?.let { hint ->
            Box(Modifier.fillMaxSize()) {
                HintPill(hint, Modifier.align(Alignment.BottomCenter).padding(bottom = 42.dp, start = 24.dp, end = 24.dp))
            }
        }
    }

    if (state.showMemories) {
        MemoriesDialog(state) { state.showMemories = false }
    }
    editMood?.let { index ->
        MoodRuleDialog(
            state = state,
            index = index,
            initial = if (index >= 0) state.moodRules.getOrNull(index) else null,
            onDismiss = { editMood = null },
            onSaved = { editMood = null },
        )
    }
    cleanTarget?.let { target ->
        CleanConfirmDialog(state, target) { cleanTarget = null }
    }
}

// ---------------------------------------------------------------------------
// 一级
// ---------------------------------------------------------------------------

@Composable
private fun HomePage(state: AppState, onOpen: (SettingsPage) -> Unit) {
    XmGroup(Modifier.padding(horizontal = 16.dp, vertical = 8.dp)) {
        XmNavRow(
            "小满",
            sub = "名字称呼 · 说话方式 · 性格心情 · 她记得的",
            icon = null,
            onClick = { onOpen(SettingsPage.GroupHer) },
        )
        XmNavRow(
            "外观",
            sub = "颜色 · 夜间 · 字号 · 动效",
            icon = null,
            onClick = { onOpen(SettingsPage.GroupLook) },
        )
        XmNavRow(
            "主动",
            sub = "主动找人 · 自己醒 · 通知保活",
            icon = null,
            onClick = { onOpen(SettingsPage.GroupMove) },
        )
        XmNavRow(
            "引擎",
            sub = "引擎 · 模型密钥 · 能力中心 · 工具扩展",
            icon = null,
            onClick = { onOpen(SettingsPage.GroupEngine) },
        )
        XmNavRow(
            "数据",
            sub = "同步账号 · 用量 · 她提的问题 · 关于更新 · 数据安全",
            icon = null,
            onClick = { onOpen(SettingsPage.GroupData) },
            divider = false,
        )
    }
}

/** 二级菜单：纯列表（组页）。 */
@Composable
private fun GroupPage(
    state: AppState,
    onOpen: (SettingsPage) -> Unit,
    rows: List<Pair<String, SettingsPage>>,
) {
    XmGroup(Modifier.padding(horizontal = 16.dp, vertical = 8.dp)) {
        rows.forEachIndexed { index, (label, target) ->
            XmNavRow(
                label,
                onClick = { onOpen(target) },
                divider = index < rows.lastIndex,
            )
        }
    }
}

@Composable
private fun ToolsPage(state: AppState) {
    XmGroupLabel("MCP")
    McpPage(state)
    XmGroupLabel("插件")
    PluginsPage(state)
    XmGroupLabel("手机操控")
    PhoneControlPage()
    XmGroupLabel("工作区文件")
    WorkspacePage(state)
}

// ---------------------------------------------------------------------------
// 二级：她
// ---------------------------------------------------------------------------

@Composable
private fun NamePage(state: AppState) {
    var text by remember { mutableStateOf(state.displayName) }
    Column(Modifier.padding(horizontal = 16.dp, vertical = 10.dp)) {
        XmTextField(
            value = text,
            onValueChange = { text = it.take(12) },
            placeholder = "小满",
            singleLine = true,
        )
        Spacer(Modifier.height(12.dp))
        XmSettingButton("保存", { state.rename(text) })
    }
}

@Composable
private fun PersonaPage(state: AppState) {
    XmPersona.entries.forEach { persona ->
        XmOptionRow(
            title = persona.label,
            note = persona.note,
            selected = state.persona == persona,
            onClick = { state.choosePersona(persona) },
        )
    }
    if (state.persona == XmPersona.Custom) {
        var text by remember { mutableStateOf(state.customPersona) }
        Column(Modifier.padding(horizontal = 16.dp, vertical = 8.dp)) {
            XmTextField(
                value = text,
                onValueChange = { text = it },
                placeholder = "用一段话描述她是什么样的人…",
                singleLine = false,
                minHeight = 96.dp,
            )
            Spacer(Modifier.height(8.dp))
            XmSettingButton("保存", { state.saveCustomPersona(text) })
        }
    }
}

@Composable
private fun MoodRulesPage(state: AppState, onEdit: (Int) -> Unit) {
    XmGroup(Modifier.padding(start = 16.dp, end = 16.dp, top = 8.dp)) {
        state.moodRules.forEachIndexed { index, rule ->
            Row(
                Modifier
                    .fillMaxWidth()
                    .clickable { onEdit(index) }
                    .padding(horizontal = 16.dp, vertical = 12.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    rule.timeLabel,
                    fontSize = XmType.caption,
                    color = LocalXmColors.current.inkSoft,
                    modifier = Modifier.width(74.dp),
                )
                Text(
                    rule.text,
                    fontSize = 13.sp,
                    color = LocalXmColors.current.ink,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f),
                )
                Text("改", fontSize = 13.sp, color = LocalXmColors.current.accent)
            }
            XmDivider()
        }
        Row(
            Modifier
                .fillMaxWidth()
                .clickable { onEdit(-1) }
                .padding(horizontal = 16.dp, vertical = 14.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text("＋", fontSize = 16.sp, color = LocalXmColors.current.accent)
            Spacer(Modifier.width(8.dp))
            Text("加一条（几天没来 → 想我）", fontSize = 13.sp, color = LocalXmColors.current.accent)
        }
    }
}

@Composable
private fun MemoryPage(state: AppState) {
    XmOptionRow(
        title = "记得我说过的事、我的偏好、我的心情",
        note = "她会把这些记在心里，下次还知道",
        selected = state.rememberMe,
        onClick = { state.updateRememberMe(true) },
    )
    XmOptionRow(
        title = "什么都不记",
        note = "每次都是第一次见",
        selected = !state.rememberMe,
        onClick = { state.updateRememberMe(false) },
    )
    XmGroupLabel("她记得我什么（MEMORY.md，可直接删）")
    XmGroup(Modifier.padding(horizontal = 16.dp, vertical = 8.dp)) {
        if (state.memoryItems.isEmpty()) {
            XmNavRow("还没有记忆", "聊天多了她才会记", chevron = false, divider = false)
        } else {
            state.memoryItems.forEachIndexed { index, item ->
                val c = LocalXmColors.current
                Row(
                    Modifier
                        .fillMaxWidth()
                        .padding(start = 16.dp, end = 10.dp, top = 12.dp, bottom = 12.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    LineIcon(XmIcon.Heart, c.iconFg, size = 15.dp, stroke = 1.8.dp)
                    Spacer(Modifier.width(10.dp))
                    Text(item, fontSize = 13.sp, lineHeight = 19.sp, color = c.ink, modifier = Modifier.weight(1f))
                    Box(
                        Modifier
                            .size(32.dp)
                            .clip(RoundedCornerShape(8.dp))
                            .clickable { state.deleteMemoryItem(item) },
                        contentAlignment = Alignment.Center,
                    ) {
                        LineIcon(XmIcon.Close, c.inkSoft, size = 14.dp, stroke = 1.8.dp)
                    }
                }
                if (index != state.memoryItems.lastIndex) XmDivider()
            }
        }
    }
    Column(Modifier.padding(horizontal = 16.dp, vertical = 10.dp)) {
        XmSettingButton("重新读一遍记忆文件", onClick = {
            state.reloadMemory()
            state.hint = "记忆已刷新（" + state.memoryItems.size + " 条）"
        })
    }
}

@Composable
private fun DiarySettingPage(state: AppState) {
    XmDiaryVisibility.entries.forEach { visibility ->
        XmOptionRow(
            title = when (visibility) {
                XmDiaryVisibility.Off -> "关（不写，也不给看）"
                XmDiaryVisibility.Occasionally -> "偶尔（她写，我偶尔能翻）"
                XmDiaryVisibility.Always -> "都能（想看就看）"
            },
            selected = state.diaryVisibility == visibility,
            onClick = { state.updateDiaryVisibility(visibility) },
        )
    }
    Column(Modifier.padding(horizontal = 16.dp, vertical = 10.dp)) {
        XmSettingButton("翻她的日记 ›", onClick = {
            if (state.diaryOpen) state.navigate(Screen.Diary) else state.hint = "日记关着（上面选「偶尔」或「都能」）"
        })
    }
}

@Composable
private fun CallNamePage(state: AppState) {
    XmCallMode.entries.forEach { mode ->
        XmOptionRow(
            title = mode.label,
            selected = state.callMode == mode,
            onClick = { state.updateCallMode(mode) },
        )
    }
    when (state.callMode) {
        XmCallMode.MyName -> {
            var text by remember { mutableStateOf(state.myName) }
            Column(Modifier.padding(horizontal = 16.dp, vertical = 8.dp)) {
                XmTextField(text, { text = it }, "你的名字（比如：阿阳）", singleLine = true)
                Spacer(Modifier.height(8.dp))
                XmSettingButton("保存名字", onClick = {
                    state.updateMyName(text)
                    state.hint = "她以后叫你「" + (text.ifBlank { "你" }) + "」"
                })
            }
        }
        XmCallMode.Nickname -> {
            var text by remember { mutableStateOf(state.nickName) }
            Column(Modifier.padding(horizontal = 16.dp, vertical = 8.dp)) {
                XmTextField(text, { text = it }, "自定义昵称（比如：小笨蛋）", singleLine = true)
                Spacer(Modifier.height(8.dp))
                XmSettingButton("保存昵称", onClick = {
                    state.updateNickName(text)
                    state.hint = "她以后叫你「" + (text.ifBlank { "你" }) + "」"
                })
            }
        }
        else -> Unit
    }
}

@Composable
private fun TalkStylePage(state: AppState) {
    XmTalkStyle.entries.forEach { style ->
        XmOptionRow(
            title = style.label,
            note = style.note,
            selected = state.talkStyle == style,
            onClick = { state.updateTalkStyle(style) },
        )
    }
}

@Composable
private fun FirstLinePage(state: AppState) {
    var text by remember { mutableStateOf(state.firstLine) }
    Column(Modifier.padding(horizontal = 16.dp, vertical = 10.dp)) {
        XmTextField(text, { text = it }, "留空 = 用默认那句（" + Mock.FIRST_LINE + "）", singleLine = false, minHeight = 88.dp)
        Spacer(Modifier.height(10.dp))
        XmSettingButton("保存第一句话", onClick = { state.updateFirstLine(text) })
    }
}

@Composable
private fun ActiveFrequencyPage(state: AppState) {
    XmInitiateFreq.entries.forEach { freq ->
        XmOptionRow(
            title = freq.label,
            selected = state.initiateFreq == freq,
            onClick = { state.updateInitiateFreq(freq) },
        )
    }
}

// ---------------------------------------------------------------------------
// 二级：样子
// ---------------------------------------------------------------------------

@Composable
private fun ColorPage(state: AppState) {
    XmPalette.entries.forEach { palette ->
        XmOptionRow(
            title = palette.label + if (palette == XmPalette.Cream) " / 奶油白" else "",
            note = if (palette == XmPalette.Cream) "最暖（出厂）" else null,
            selected = state.palette == palette,
            onClick = { state.choosePalette(palette) },
        )
    }
    Row(
        Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp, vertical = 10.dp)
            .horizontalScroll(rememberScrollState()),
    ) {
        XmChip("圆角大", state.bubbleRounded) { state.updateBubbleRounded(true) }
        Spacer(Modifier.width(8.dp))
        XmChip("圆角小", !state.bubbleRounded) { state.updateBubbleRounded(false) }
        Spacer(Modifier.width(16.dp))
        XmChip("有尾巴", state.bubbleTail) { state.updateBubbleTail(true) }
        Spacer(Modifier.width(8.dp))
        XmChip("无尾巴", !state.bubbleTail) { state.updateBubbleTail(false) }
    }
    BubblePreview()
}

/** 颜色页的小预览：她的气泡 + 我的气泡 */
@Composable
private fun BubblePreview() {
    val c = LocalXmColors.current
    Column(Modifier.padding(horizontal = 16.dp, vertical = 6.dp)) {
        Row(verticalAlignment = Alignment.Bottom) {
            Box(
                Modifier
                    .clip(bubbleShape(false))
                    .background(c.bubbleIt)
                    .padding(horizontal = 13.dp, vertical = 9.dp),
            ) {
                Text("你来了呀。先喝口水吧。", fontSize = 14.sp, color = c.ink)
            }
        }
        Spacer(Modifier.height(10.dp))
        Row(Modifier.fillMaxWidth(), horizontalArrangement = androidx.compose.foundation.layout.Arrangement.End) {
            Box(
                Modifier
                    .clip(bubbleShape(true))
                    .background(c.bubbleMe)
                    .padding(horizontal = 13.dp, vertical = 9.dp),
            ) {
                Text("今天把 App 页面做出来。", fontSize = 14.sp, color = c.ink)
            }
        }
    }
}

@Composable
private fun NightPage(state: AppState) {
    XmNightMode.entries.forEach { mode ->
        XmOptionRow(
            title = mode.label,
            note = mode.note,
            selected = state.nightMode == mode,
            onClick = { state.chooseNightMode(mode) },
        )
    }
    if (state.nightMode == XmNightMode.Manual) {
        XmGroup(Modifier.padding(horizontal = 16.dp, vertical = 8.dp)) {
            XmSwitchRow("现在深色", state.night, { state.updateNight(it) }, sub = "手动切换开关", divider = false)
        }
    }
}

@Composable
private fun FontPage(state: AppState) {
    XmFontSize.entries.forEach { size ->
        XmOptionRow(
            title = size.label,
            note = size.note,
            selected = state.fontSize == size,
            onClick = { state.chooseFontSize(size) },
        )
    }
    XmCard(Modifier.padding(horizontal = 16.dp, vertical = 8.dp)) {
        Column(Modifier.padding(14.dp)) {
            Text(
                "字体大小会同时影响对话、设置和日记。现在这一行就是「" + state.fontSize.label + "」。",
                fontSize = 14.sp,
                lineHeight = 22.sp,
                color = LocalXmColors.current.ink,
            )
        }
    }
}

@Composable
private fun AnimPage(state: AppState) {
    XmAnimLevel.entries.forEach { level ->
        XmOptionRow(
            title = level.label,
            note = when (level) {
                XmAnimLevel.None -> "越快越好"
                XmAnimLevel.Light -> "几乎感觉不到"
                XmAnimLevel.Medium -> "正常节奏"
                XmAnimLevel.More -> "消息浮现、眨眼、抽屉滑入（出厂）"
            },
            selected = state.animLevel == level,
            onClick = { state.chooseAnimLevel(level) },
        )
    }
}

// ---------------------------------------------------------------------------
// 二级：主动
// ---------------------------------------------------------------------------

@Composable
private fun ActiveWhenPage(state: AppState) {
    XmActiveWhen.entries.forEach { whenTo ->
        XmOptionRow(
            title = whenTo.label,
            selected = state.activeWhen == whenTo,
            onClick = { state.chooseActiveWhen(whenTo) },
        )
    }
}

// ---------------------------------------------------------------------------
// 二级：引擎与模型
// ---------------------------------------------------------------------------

@Composable
private fun EnginePage(state: AppState) {
    val context = LocalContext.current
    val manager = remember(context) { EngineManager.get(context) }
    val engine = manager.state.value
    val c = LocalXmColors.current
    var showAsr by remember { mutableStateOf(false) }
    var showModel by remember { mutableStateOf(false) }
    var asrUrlText by remember { mutableStateOf(state.asrUrl) }
    var asrTokenText by remember { mutableStateOf(state.asrToken) }
    XmGroup(Modifier.padding(start = 16.dp, end = 16.dp, top = 8.dp)) {
        XmNavRow(
            "模型",
            state.currentModelLabel,
            sub = "当前会话",
            onClick = { state.loadModelChoices(); showModel = true },
        )
        XmNavRow(
            "语音转写",
            if (state.asrToken.isBlank()) "未设置" else "已设置",
            sub = "AI Hub 语音",
            onClick = { showAsr = true },
        )
        XmNavRow(
            "重新登录（用 DSH 登录）",
            "",
            sub = "DSH 登录",
            onClick = { state.reopenLogin() },
            divider = false,
        )
    }
    if (showModel) {
        ModelSheet(state) { showModel = false }
    }
    if (showAsr) {
        Dialog(onDismissRequest = { showAsr = false }) {
            Column(
                Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(18.dp))
                    .background(c.card)
                    .padding(20.dp),
            ) {
                Text("语音转写", fontSize = 16.sp, fontWeight = FontWeight.SemiBold, color = c.ink)
                Text(
                    "按住说话会把 16kHz WAV 发到 AI Hub 的 /api/asr 转文字。地址在服务器上，例如 http://<你的电脑IP>:8310/api/asr，令牌在服务器 secrets/hub.token。",
                    fontSize = XmType.caption,
                    lineHeight = 18.sp,
                    color = c.inkSoft,
                    modifier = Modifier.padding(top = 6.dp, bottom = 10.dp),
                )
                XmTextField(asrUrlText, { asrUrlText = it }, "http://…/api/asr", singleLine = true)
                Spacer(Modifier.height(10.dp))
                XmTextField(asrTokenText, { asrTokenText = it }, "AI Hub 令牌", singleLine = true, password = true)
                Spacer(Modifier.height(14.dp))
                Row(Modifier.fillMaxWidth()) {
                    Box(
                        Modifier
                            .weight(1f)
                            .height(44.dp)
                            .clip(RoundedCornerShape(XmDimens.fieldRadius))
                            .background(c.bubbleMe)
                            .clickable { showAsr = false },
                        contentAlignment = Alignment.Center,
                    ) {
                        Text("取消", fontSize = 14.sp, color = c.ink)
                    }
                    Spacer(Modifier.width(10.dp))
                    Box(
                        Modifier
                            .weight(1f)
                            .height(44.dp)
                            .clip(RoundedCornerShape(XmDimens.fieldRadius))
                            .background(c.ink)
                            .clickable {
                                state.updateAsr(asrUrlText, asrTokenText)
                                showAsr = false
                            },
                        contentAlignment = Alignment.Center,
                    ) {
                        Text("保存", fontSize = 14.sp, fontWeight = FontWeight.SemiBold, color = c.bg)
                    }
                }
            }
        }
    }

    XmGroupLabel("引擎来源")
    EngineChoicePage(state)
    XmGroupLabel("启动 / 停止 / 版本 / 日志")
    EngineManagePage(state)

}

@Composable
private fun EngineChoicePage(state: AppState) {
    // 显式渲染全部三项（单选组），避免任何过滤/只渲染当前项导致的「只有一行」
    val options = listOf(XmEngineChoice.Local, XmEngineChoice.Server, XmEngineChoice.Auto)
    Column(Modifier.fillMaxWidth().padding(top = 6.dp)) {
        options.forEach { choice ->
            androidx.compose.runtime.key(choice.key) {
                XmOptionRow(
                    title = choice.label,
                    note = choice.note,
                    selected = state.engineChoice == choice,
                    onClick = { state.chooseEngine(choice) },
                )
            }
        }
    }
}

@Composable
private fun KeyPage(state: AppState) {
    var text by remember { mutableStateOf("") }
    Column(Modifier.padding(horizontal = 16.dp, vertical = 10.dp)) {
        Text(
            if (state.apiKeyConfigured) "已设置。重新输入会覆盖，保存后引擎自动重启。" else "还没设置。内置引擎用它调用 DeepSeek 模型。",
            fontSize = XmType.caption,
            lineHeight = 18.sp,
            color = LocalXmColors.current.inkSoft,
            modifier = Modifier.padding(bottom = 8.dp),
        )
        XmTextField(
            value = text,
            onValueChange = { text = it },
            placeholder = "sk-…",
            singleLine = true,
            password = true,
        )
        Spacer(Modifier.height(12.dp))
        XmSettingButton(
            text = if (text.isBlank() && state.apiKeyConfigured) "清除" else "保存",
            onClick = { state.saveApiKey(text) },
            enabled = text.isNotBlank() || state.apiKeyConfigured,
        )
    }
}

// ---------------------------------------------------------------------------
// 二级：数据
// ---------------------------------------------------------------------------

@Composable
private fun DataPage(onPick: (CleanTarget) -> Unit) {
    XmGroup(Modifier.padding(start = 16.dp, end = 16.dp, top = 8.dp)) {
        XmNavRow("清空对话", sub = "聊天记录", onClick = { onPick(CleanTarget.Chat) })
        XmNavRow("清空记忆与日记", sub = "记忆清空", onClick = { onPick(CleanTarget.Memory) }, divider = false)
    }
    XmNote("两级确认后才会真的清；清空对话只删聊天，清空记忆会让她从头开始记。")
}

@Composable
private fun CleanConfirmDialog(state: AppState, target: CleanTarget, onDismiss: () -> Unit) {
    val isChat = target == CleanTarget.Chat
    val c = LocalXmColors.current
    androidx.compose.ui.window.Dialog(onDismissRequest = onDismiss) {
        Column(
            Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(18.dp))
                .background(c.card)
                .padding(18.dp),
        ) {
            Text(
                if (isChat) "清空对话记录" else "清空记忆与日记",
                fontSize = XmType.item,
                fontWeight = FontWeight.Medium,
                color = c.ink,
            )
            Spacer(Modifier.height(6.dp))
            Text(
                if (isChat) {
                    "本地聊天记录会删掉，并换一个全新的引擎会话——她不再记得刚才聊的内容。"
                } else {
                    "她的记忆文件和日记会被清空，并且引擎会重启。她会忘了你。这个不能撤销。"
                },
                fontSize = XmType.caption,
                lineHeight = 19.sp,
                color = c.inkSoft,
            )
            Spacer(Modifier.height(14.dp))
            XmSettingButton("确认清空（不能撤销）", {
                if (isChat) state.clearChat() else state.clearMemoryAndDiary()
                onDismiss()
            }, danger = true)
            Spacer(Modifier.height(8.dp))
            XmSettingButton("算了，不清了", onDismiss)
        }
    }
}

@Composable
fun XmTextField(
    value: String,
    onValueChange: (String) -> Unit,
    placeholder: String,
    singleLine: Boolean,
    password: Boolean = false,
    minHeight: androidx.compose.ui.unit.Dp = 50.dp,
) {
    val c = LocalXmColors.current
    val shape = RoundedCornerShape(XmDimens.fieldRadius)
    Box(
        Modifier
            .fillMaxWidth()
            .then(if (singleLine) Modifier.height(50.dp) else Modifier.height(minHeight))
            .clip(shape)
            .background(c.card)
            .border(1.dp, c.line, shape)
            .padding(horizontal = 14.dp, vertical = 12.dp),
        contentAlignment = if (singleLine) Alignment.CenterStart else Alignment.TopStart,
    ) {
        if (value.isEmpty()) {
            Text(
                placeholder,
                fontSize = 15.sp,
                color = c.inkSoft.copy(alpha = 0.75f),
                maxLines = if (singleLine) 1 else 3,
                overflow = TextOverflow.Ellipsis,
            )
        }
        BasicTextField(
            value = value,
            onValueChange = onValueChange,
            singleLine = singleLine,
            maxLines = if (singleLine) 1 else 4,
            textStyle = TextStyle(fontSize = 15.sp, color = c.ink),
            cursorBrush = SolidColor(c.ink),
            visualTransformation = if (password) PasswordVisualTransformation() else androidx.compose.ui.text.input.VisualTransformation.None,
            keyboardOptions = KeyboardOptions(
                keyboardType = if (password) KeyboardType.Password else KeyboardType.Text,
            ),
            modifier = Modifier.fillMaxWidth(),
        )
    }
}

/** 改/加心情规则：时间段 + 心情句。 */
@Composable
private fun MoodRuleDialog(
    state: AppState,
    index: Int,
    initial: MoodRule?,
    onDismiss: () -> Unit,
    onSaved: () -> Unit,
) {
    val c = LocalXmColors.current
    val isNew = index < 0
    val nowHour = java.time.LocalDateTime.now().hour
    var start by remember { mutableStateOf((initial?.startHour ?: nowHour).toString()) }
    var end by remember { mutableStateOf((initial?.endHour ?: ((nowHour + 1) % 24)).toString()) }
    var text by remember { mutableStateOf(initial?.text ?: "几天没来，有点想你。") }

    Dialog(onDismissRequest = onDismiss) {
        Column(
            Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(18.dp))
                .background(c.card)
                .padding(18.dp),
        ) {
            Text(if (isNew) "加一条心情规则" else "改心情规则", fontSize = 16.sp, fontWeight = FontWeight.SemiBold, color = c.ink)
            Spacer(Modifier.height(12.dp))
            Row(verticalAlignment = Alignment.CenterVertically) {
                HourField(start, { start = it.filter { ch -> ch.isDigit() }.take(2) }, Modifier.weight(1f))
                Text(" 点到 ", fontSize = 13.sp, color = c.inkSoft)
                HourField(end, { end = it.filter { ch -> ch.isDigit() }.take(2) }, Modifier.weight(1f))
                Text(" 点", fontSize = 13.sp, color = c.inkSoft)
            }
            Spacer(Modifier.height(10.dp))
            Box(
                Modifier
                    .fillMaxWidth()
                    .height(84.dp)
                    .clip(RoundedCornerShape(XmDimens.fieldRadius))
                    .background(c.bg)
                    .border(1.dp, c.line, RoundedCornerShape(XmDimens.fieldRadius))
                    .padding(horizontal = 12.dp, vertical = 10.dp),
            ) {
                if (text.isEmpty()) {
                    Text("她这段时间的心情句…", fontSize = 13.sp, color = c.inkSoft.copy(alpha = 0.7f))
                }
                BasicTextField(
                    value = text,
                    onValueChange = { text = it.take(60) },
                    maxLines = 3,
                    textStyle = TextStyle(fontSize = 13.sp, color = c.ink),
                    cursorBrush = SolidColor(c.ink),
                    modifier = Modifier.fillMaxWidth(),
                )
            }
            Spacer(Modifier.height(16.dp))
            Row(Modifier.fillMaxWidth()) {
                Box(
                    Modifier
                        .weight(1f)
                        .height(44.dp)
                        .clip(RoundedCornerShape(XmDimens.fieldRadius))
                        .background(c.bubbleMe)
                        .clickable(onClick = onDismiss),
                    contentAlignment = Alignment.Center,
                ) {
                    Text("取消", fontSize = 14.sp, color = c.ink)
                }
                Spacer(Modifier.width(10.dp))
                Box(
                    Modifier
                        .weight(1f)
                        .height(44.dp)
                        .clip(RoundedCornerShape(XmDimens.fieldRadius))
                        .background(c.ink)
                        .clickable {
                            val s = start.toIntOrNull()?.coerceIn(0, 23) ?: nowHour
                            val e = end.toIntOrNull()?.coerceIn(0, 24) ?: ((nowHour + 1) % 24)
                            val rule = MoodRule(s, e, text.ifBlank { "在呢。" })
                            if (isNew) state.addMoodRule(rule) else state.setMoodRule(index, rule)
                            onSaved()
                        },
                    contentAlignment = Alignment.Center,
                ) {
                    Text("保存", fontSize = 14.sp, fontWeight = FontWeight.SemiBold, color = c.bg)
                }
            }
        }
    }
}

@Composable
private fun HourField(value: String, onChange: (String) -> Unit, modifier: Modifier = Modifier) {
    val c = LocalXmColors.current
    Box(
        modifier
            .height(46.dp)
            .clip(RoundedCornerShape(XmDimens.fieldRadius))
            .background(c.bg)
            .border(1.dp, c.line, RoundedCornerShape(XmDimens.fieldRadius))
            .padding(horizontal = 10.dp),
        contentAlignment = Alignment.Center,
    ) {
        BasicTextField(
            value = value,
            onValueChange = onChange,
            singleLine = true,
            textStyle = TextStyle(fontSize = 15.sp, color = c.ink),
            cursorBrush = SolidColor(c.ink),
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
            modifier = Modifier.fillMaxWidth(),
        )
    }
}

/** 她记得的你（对话框） */
@Composable
fun MemoriesDialog(state: AppState, onDismiss: () -> Unit) {
    val c = LocalXmColors.current
    Dialog(onDismissRequest = onDismiss) {
        Column(
            Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(18.dp))
                .background(c.card)
                .padding(20.dp),
        ) {
            Text("她记得的你", fontSize = 16.sp, fontWeight = FontWeight.SemiBold, color = c.ink)
            Text(
                if (state.rememberMe) "这些是她自己记下来的" else "现在设置是「什么都不记」，这些是以前记下的",
                fontSize = XmType.caption,
                color = c.inkSoft,
                modifier = Modifier.padding(top = 4.dp),
            )
            Spacer(Modifier.height(14.dp))
            if (state.memories.isEmpty()) {
                Text("她还没记住什么。", fontSize = 14.sp, color = c.inkSoft)
            } else {
                state.memories.forEach { memory ->
                    Row(Modifier.padding(vertical = 6.dp)) {
                        Box(
                            Modifier
                                .padding(top = 8.dp)
                                .size(4.dp)
                                .clip(CircleShape)
                                .background(c.accent),
                        )
                        Spacer(Modifier.width(10.dp))
                        Text(memory, fontSize = 14.sp, lineHeight = 22.sp, color = c.ink)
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


// ---------------------------------------------------------------------------
// 三级：引擎管理（iOS 极简 + 小满暖色；DSH 自带 rescue profile 的安全启动）
// ---------------------------------------------------------------------------

@Composable
private fun EngineManagePage(state: AppState) {
    val c = LocalXmColors.current
    val context = LocalContext.current
    val manager = remember(context) { EngineManager.get(context) }
    val engine = manager.state.value
    var dshVersion by remember { mutableStateOf<String?>(null) }
    var confirmSafe by remember { mutableStateOf(false) }

    LaunchedEffect(Unit) {
        dshVersion = withContext(Dispatchers.IO) {
            runCatching {
                val file = File(EngineConfig.engineDir(context), "node_modules/@deepseek-ai/dsh/package.json")
                if (file.isFile) org.json.JSONObject(file.readText()).optString("version").ifBlank { null } else null
            }.getOrNull()
        }
    }

    val running = engine.phase == EnginePhase.Installing ||
        engine.phase == EnginePhase.Starting ||
        engine.phase == EnginePhase.Ready
    val safe = engine.safeMode

    // 安全模式提示条（运行中/启动中才显示）
    if (safe) {
        Row(
            Modifier
                .fillMaxWidth()
                .padding(start = 16.dp, end = 16.dp, top = 8.dp)
                .clip(RoundedCornerShape(12.dp))
                .background(c.warnBg)
                .border(1.dp, c.warnLine, RoundedCornerShape(12.dp))
                .padding(horizontal = 14.dp, vertical = 11.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column(Modifier.weight(1f)) {
                Text("安全模式运行中", fontSize = 14.sp, fontWeight = FontWeight.SemiBold, color = c.warn)
                Text("插件已全部停用，只保留核心", fontSize = 12.sp, color = c.warn, modifier = Modifier.padding(top = 1.dp))
            }
            Box(
                Modifier
                    .clip(RoundedCornerShape(10.dp))
                    .background(c.accent)
                    .clickable {
                        manager.restoreNormal()
                        state.hint = "正在恢复正常模式重启…"
                    }
                    .padding(horizontal = 12.dp, vertical = 8.dp),
            ) {
                Text("恢复正常重启", fontSize = 13.sp, fontWeight = FontWeight.Medium, color = Color.White)
            }
        }
    }

    Text(
        "本机内置 DSH",
        fontSize = 13.sp,
        color = c.inkSoft,
        modifier = Modifier.padding(start = 22.dp, top = 10.dp, bottom = 8.dp),
    )

    // 主卡片：状态 + 版本 + 启动/停止/重启（iOS 列表风）
    XmCard(Modifier.padding(horizontal = 16.dp)) {
        Column {
            Row(Modifier.fillMaxWidth().padding(16.dp), verticalAlignment = Alignment.CenterVertically) {
                Box(
                    Modifier.size(56.dp).clip(CircleShape).background(c.iconBg),
                    contentAlignment = Alignment.Center,
                ) {
                    LineIcon(XmIcon.Chip, c.iconFg, size = 27.dp, stroke = 1.6.dp)
                }
                Spacer(Modifier.width(13.dp))
                Column {
                    Text(engine.phaseLabel, fontSize = 17.sp, fontWeight = FontWeight.SemiBold, color = c.ink)
                    Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(top = 2.dp)) {
                        Box(
                            Modifier.size(7.dp).clip(CircleShape)
                                .background(if (engine.phase == EnginePhase.Ready) c.success else c.inkSoft),
                        )
                        Spacer(Modifier.width(5.dp))
                        Text(
                            "127.0.0.1:" + engine.port,
                            fontSize = 12.sp,
                            color = c.inkSoft,
                        )
                    }
                }
            }
            XmDivider()
            EngineInfoRow("DSH 版本", dshVersion ?: "—")
            XmDivider()
            EngineInfoRow("Node.js", engine.nodeVersion ?: "—")
            Row(
                Modifier.fillMaxWidth().padding(14.dp),
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                EngineAction("启动", XmIcon.Play, enabled = !running, softStart = true, modifier = Modifier.weight(1f)) {
                    manager.ensureStarted()
                    state.hint = "正在启动本机引擎…"
                }
                EngineAction("停止", XmIcon.Stop, enabled = running, stopStyle = true, modifier = Modifier.weight(1f)) {
                    manager.stop()
                    state.hint = "引擎已停止（聊天先用本地历史）"
                }
                EngineAction(
                    "重启",
                    XmIcon.Refresh,
                    enabled = engine.phase == EnginePhase.Ready || engine.phase == EnginePhase.Failed,
                            modifier = Modifier.weight(1f),
                ) {
                    manager.restart()
                    state.hint = "引擎重启中，等它起来…"
                }
            }
        }
    }

    // 安全启动（正常模式下显示）
    if (!safe) {
        Box(
            Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 12.dp)
                .height(42.dp)
                .clip(RoundedCornerShape(12.dp))
                .background(c.card)
                .border(1.dp, c.line, RoundedCornerShape(12.dp))
                .clickable { confirmSafe = true },
            contentAlignment = Alignment.Center,
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                LineIcon(XmIcon.Warn, c.warn, size = 17.dp, stroke = 1.8.dp)
                Spacer(Modifier.width(6.dp))
                Text("安全启动（停用全部插件 + 重启）", fontSize = 14.sp, color = c.warn)
            }
        }
    }

    // 日志
    Text(
        "日志",
        fontSize = 13.sp,
        color = c.inkSoft,
        letterSpacing = 0.3.sp,
        modifier = Modifier.padding(start = 32.dp, top = 8.dp, bottom = 7.dp),
    )
    XmCard(Modifier.padding(horizontal = 16.dp)) {
        Column {
            Row(
                Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 11.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    "DSH 运行日志 · " + engine.log.size + " 行",
                    fontSize = 13.sp,
                    color = c.inkSoft,
                    modifier = Modifier.weight(1f),
                )
                Text(
                    "复制",
                    fontSize = 13.sp,
                    color = c.accent,
                    modifier = Modifier
                        .clip(RoundedCornerShape(6.dp))
                        .clickable {
                            val clip = context.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager
                            clip?.setPrimaryClip(ClipData.newPlainText("小满引擎日志", engine.log.joinToString("\n")))
                            state.hint = "日志已复制"
                        }
                        .padding(horizontal = 4.dp, vertical = 2.dp),
                )
            }
            XmDivider()
            val logs = engine.log.takeLast(14)
            Column(
                Modifier
                    .fillMaxWidth()
                    .background(c.consoleBg)
                    .padding(horizontal = 14.dp, vertical = 12.dp)
                    .height(160.dp)
                    .verticalScroll(rememberScrollState()),
            ) {
                if (logs.isEmpty()) {
                    Text(
                        "还没有日志。点「启动」后这里会显示 DSH 启动日志。",
                        fontSize = 11.5.sp,
                        lineHeight = 17.sp,
                        color = c.consoleFg,
                    )
                }
                logs.forEach { line ->
                    Text(
                        line,
                        fontSize = 11.5.sp,
                        lineHeight = 17.sp,
                        fontFamily = FontFamily.Monospace,
                        color = c.consoleFg,
                    )
                }
            }
        }
    }
    Spacer(Modifier.height(22.dp))

    if (confirmSafe) {
        Dialog(onDismissRequest = { confirmSafe = false }) {
            Column(
                Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(18.dp))
                    .background(c.card)
                    .padding(20.dp),
            ) {
                Text("安全启动", fontSize = 16.sp, fontWeight = FontWeight.SemiBold, color = c.ink)
                Text(
                    "会停用所有插件并重启引擎（DSH 自带 rescue profile）。小满人格和插件都不会加载，恢复后点提示条上的「恢复正常重启」。",
                    fontSize = 13.sp,
                    lineHeight = 20.sp,
                    color = c.inkSoft,
                    modifier = Modifier.padding(top = 6.dp),
                )
                Spacer(Modifier.height(16.dp))
                Row(Modifier.fillMaxWidth()) {
                    Box(
                        Modifier
                            .weight(1f)
                            .height(44.dp)
                            .clip(RoundedCornerShape(XmDimens.fieldRadius))
                            .background(c.bubbleMe)
                            .clickable { confirmSafe = false },
                        contentAlignment = Alignment.Center,
                    ) {
                        Text("取消", fontSize = 14.sp, color = c.ink)
                    }
                    Spacer(Modifier.width(10.dp))
                    Box(
                        Modifier
                            .weight(1f)
                            .height(44.dp)
                            .clip(RoundedCornerShape(XmDimens.fieldRadius))
                            .background(c.accent)
                            .clickable {
                                confirmSafe = false
                                manager.startSafe()
                                state.hint = "安全模式启动中（插件已全部停用）…"
                            },
                        contentAlignment = Alignment.Center,
                    ) {
                        Text("确认安全启动", fontSize = 14.sp, fontWeight = FontWeight.SemiBold, color = Color.White)
                    }
                }
            }
        }
    }
}

@Composable
private fun EngineInfoRow(label: String, value: String) {
    val c = LocalXmColors.current
    Row(
        Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(label, fontSize = 14.sp, color = c.inkSoft, modifier = Modifier.weight(1f))
        Text(value, fontSize = 14.sp, color = c.ink)
    }
}

@Composable
private fun EngineAction(
    label: String,
    icon: XmIcon,
    enabled: Boolean,
    modifier: Modifier = Modifier,
    primary: Boolean = false,
    stopStyle: Boolean = false,
    softStart: Boolean = false,
    onClick: () -> Unit,
) {
    val c = LocalXmColors.current
    val bg = when {
        primary -> c.accent
        stopStyle -> c.bubbleMe
        softStart -> c.iconBg
        else -> c.card
    }
    val fg = when {
        !enabled -> c.inkSoft.copy(alpha = 0.35f)
        primary -> Color.White
        stopStyle -> c.danger
        else -> c.ink
    }
    Row(
        modifier = modifier
            .height(42.dp)
            .clip(RoundedCornerShape(10.dp))
            .background(bg)
            .clickable(enabled = enabled, onClick = onClick),
        horizontalArrangement = Arrangement.Center,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        LineIcon(icon, fg, size = 16.dp, stroke = 1.8.dp)
        Spacer(Modifier.width(5.dp))
        Text(label, fontSize = 14.sp, fontWeight = FontWeight.Medium, color = fg)
    }
}


// ---------------------------------------------------------------------------
// 二级：关于（版本 + 感谢支持名单；支持过会显示已支持小标记）
// ---------------------------------------------------------------------------

@Composable
private fun AboutPage(state: AppState) {
    val c = LocalXmColors.current
    val context = androidx.compose.ui.platform.LocalContext.current
    val scope = androidx.compose.runtime.rememberCoroutineScope()
    var diagConfirm by remember { mutableStateOf(false) }
    var diagSending by remember { mutableStateOf(false) }
    XmGroupLabel("版本")
    XmGroup(Modifier.padding(start = 16.dp, end = 16.dp, top = 8.dp)) {
        XmNavRow("版本", "版本 " + BuildConfig.VERSION_NAME + "（本地引擎版）", chevron = false, divider = false)
    }
    XmGroupLabel("支持")
    XmGroup(Modifier.padding(horizontal = 16.dp, vertical = 8.dp)) {
        XmNavRow(
            ("请" + state.displayName + "喝杯咖啡"),
            if (state.donated) "已支持" else "还没支持",
            sub = if (state.donated) "她去喝咖啡了，谢谢你" else "喜欢她的话，可以请她喝一杯",
            chevron = false,
        )
        XmNavRow(
            "发送诊断",
            if (diagSending) "发送中…" else "崩溃日志 + 引擎错误行",
            chevron = false,
            onClick = { if (!diagSending) diagConfirm = true },
            divider = false,
        )
    }

    if (diagConfirm) {
        androidx.compose.ui.window.Dialog(onDismissRequest = { if (!diagSending) diagConfirm = false }) {
            Column(
                Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(18.dp))
                    .background(c.card)
                    .padding(18.dp),
            ) {
                Text("发送诊断", fontSize = 16.sp, fontWeight = FontWeight.SemiBold, color = c.ink)
                Text(
                    "会发送：最近崩溃日志 + 引擎错误行（各截断）。不含聊天内容、不含密钥。",
                    fontSize = 12.sp,
                    lineHeight = 18.sp,
                    color = c.inkSoft,
                    modifier = Modifier.padding(top = 8.dp),
                )
                Row(Modifier.fillMaxWidth().padding(top = 14.dp), horizontalArrangement = Arrangement.End) {
                    XmPillButton("取消", onClick = { diagConfirm = false })
                    Spacer(Modifier.width(10.dp))
                    XmPillButton(if (diagSending) "发送中…" else "确认发送", onClick = {
                        if (diagSending) return@XmPillButton
                        diagSending = true
                        scope.launch {
                            val result = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
                                CrashReporter.reportManual(context)
                            }
                            diagSending = false
                            diagConfirm = false
                            state.hint = result.message
                        }
                    })
                }
            }
        }
    }

    XmGroupLabel("感谢支持")
    XmGroup(Modifier.padding(horizontal = 16.dp, vertical = 8.dp)) {
        if (state.supporters.isEmpty()) {
            XmNavRow("还没有人留下名字", "第一个会是你吗", chevron = false, divider = false)
        } else {
            state.supporters.forEachIndexed { index, name ->
                XmNavRow(name, "请" + state.displayName + "喝过咖啡", chevron = false, divider = index != state.supporters.lastIndex)
            }
        }
    }
}


// ---------------------------------------------------------------------------
// 更多 · 全功能计划：6 个入口的落地页（结构先做好，能力下一步接）



// ---------------------------------------------------------------------------
// 更多：六个入口（通知/双引擎同步/工作区文件/能力/用量/账号与配对）
// ---------------------------------------------------------------------------

@Composable
private fun MoreNotifyPage(state: AppState) {
    val notifyCtx = androidx.compose.ui.platform.LocalContext.current
    var notifyTick by remember { mutableStateOf(0) }
    val chatReplyOn = remember(notifyTick) { Prefs.of(notifyCtx).getBoolean("notify.chatReply", false) }
    val amInboxOn = remember(notifyTick) { Prefs.of(notifyCtx).getBoolean("notify.amInbox", true) }

    XmGroupLabel("系统")
    XmGroup(Modifier.padding(horizontal = 16.dp, vertical = 8.dp)) {
        XmNavRow(
            "允许通知",
            if (ProactiveAlerts.isAllowed(notifyCtx)) "已允许" else "去系统设置允许",
            sub = "手机系统层面的通知权限",
            onClick = { state.openSystemNotificationSettings() },
        )
        Column(Modifier.padding(horizontal = 12.dp, vertical = 6.dp)) {
            XmSettingButton("发一条测试通知", onClick = { state.notifyTest() })
        }
    }

    XmGroupLabel("提醒类型")
    XmGroup(Modifier.padding(horizontal = 16.dp, vertical = 8.dp)) {
        XmSwitchRow(
            "重要的事提醒",
            state.notifyImportant,
            { state.updateNotifyImportant(it) },
            sub = "总开关：关掉后聊天回复 / 阿墨回信 / 小日子都不弹（测试除外）",
        )
        XmSwitchRow(
            "聊天回复通知",
            chatReplyOn,
            {
                Prefs.of(notifyCtx).edit().putBoolean("notify.chatReply", it).apply()
                notifyTick++
            },
            sub = "关掉后，聊天页她回你也不会弹通知（阿墨回信另有开关）",
        )
        XmSwitchRow(
            "阿墨回信通知",
            amInboxOn,
            {
                Prefs.of(notifyCtx).edit().putBoolean("notify.amInbox", it).apply()
                notifyTick++
            },
            sub = "阿墨回信：后台弹通知（前台不打扰）",
            divider = false,
        )
    }

    XmGroupLabel("声音与打扰")
    XmGroup(Modifier.padding(horizontal = 16.dp, vertical = 8.dp)) {
        XmSwitchRow("声音", state.notifySound, { state.updateNotifySound(it) })
        XmSwitchRow("震动", state.notifyVibrate, { state.updateNotifyVibrate(it) })
        XmSwitchRow("免打扰", state.notifyDnd, { state.updateNotifyDnd(it) }, sub = "只忽略普通", divider = false)
    }
    XmNote("电池与后台保活 → 设置 → 更多 → 保活")
    XmNote("这里只管系统通知（权限/类型/声音/震动/免打扰）；她什么时候找你（行为）在 设置 → 主动 里。")
}

@Composable
private fun MoreUsagePage(state: AppState) {
    val g = state.globalStats()
    XmGroupLabel("全局用量（历史累计，含已归档会话）")
    XmGroup(Modifier.padding(horizontal = 16.dp, vertical = 8.dp)) {
        XmNavRow("会话数", g.conversations.toString() + " 个", chevron = false)
        XmNavRow("消息数", g.messages.toString() + " 条", chevron = false)
        XmNavRow("总字数", g.chars.toString() + " 字", chevron = false)
        XmNavRow("估算 token", "~" + g.estimatedTokens + " tok", sub = "粗估", chevron = false, divider = false)
    }
    XmNote("花费统计还没接引擎侧接口。")
    XmNote("这里是全局历史累计，跟聊天页「会话信息」里的单会话上下文/Token/统计分开。")
}

@Composable
private fun MoreAccountPage(state: AppState) {
    val c = LocalXmColors.current
    XmGroup(Modifier.padding(start = 16.dp, end = 16.dp, top = 8.dp)) {
        XmNavRow("引擎来源", state.engineChoice.label, chevron = false)
        XmNavRow("登录方式", "用 DSH 登录（内嵌页面）", chevron = false)
        XmNavRow("模型密钥", if (state.apiKeyConfigured) "已设置（可选）" else "未设置（可选）", chevron = false, divider = false)
    }
    Column(Modifier.padding(horizontal = 16.dp, vertical = 12.dp)) {
        XmSettingButton("去登录页（用 DSH 登录）", onClick = { state.reopenLogin() })
    }
    XmNote("账号登录态存在手机内置引擎里；配对码/服务器模式在登录页的「连服务器（可选）」。")
}
