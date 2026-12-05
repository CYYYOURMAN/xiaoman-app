package com.xiaoman.app
import androidx.compose.foundation.layout.consumeWindowInsets
import kotlinx.coroutines.launch
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.foundation.gestures.rememberDraggableState
import androidx.compose.foundation.gestures.draggable
import kotlin.math.roundToInt
import androidx.compose.ui.unit.IntOffset
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.runtime.mutableFloatStateOf

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.util.Base64
import android.net.Uri
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.Crossfade
import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.ime
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.isImeVisible
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.snapshotFlow
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.core.content.ContextCompat
import androidx.core.content.FileProvider
import com.xiaoman.app.engine.EngineManager
import java.io.File
import java.time.Instant
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.ZoneId
import kotlinx.coroutines.delay

/**
 * 对话页 2.0（照 xiaoman-design2-preview.html）：
 *  - 米白 #FBF7F1 / 她白气泡 / 我暖橙淡气泡 / 20dp 大圆角 + 小尾巴 + 柔阴影 / 时间淡灰在气泡内右下
 *  - 顶栏：菜单 + 名字 + 状态（无头像，纯文字）
 *  - 消息纯文字气泡：她说的靠左、我说的靠右（无头像）
 *  - 输入区：26dp 圆角白底 + 加号 / 长按说话 / 暖橙发送键
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun ChatScreen(state: AppState) {
    val c = LocalXmColors.current
    val listState = rememberLazyListState()
    val cbScope = rememberCoroutineScope()
    val bubbleMax = (LocalConfiguration.current.screenWidthDp - 32).dp
    val context = LocalContext.current
    val engineManager = remember(context) { EngineManager.get(context) }
    val engineState = engineManager.state.value

    // 「+」面板：拍照 / 相册 / 文件 走系统能力，换模型走引擎的 session/modelCatalog + selectModel
    var plusOpen by remember { mutableStateOf(false) }
    var modelSheetOpen by remember { mutableStateOf(false) }
    var commandSheetOpen by remember { mutableStateOf(false) }
    var sessionInfoOpen by remember { mutableStateOf(false) }
    var slashOpen by remember { mutableStateOf(false) }
    var workspacePickOpen by remember { mutableStateOf(false) }
    var messageMenu by remember { mutableStateOf<Msg?>(null) }
    fun shareLogs() {
        val file = state.exportLogs()
        if (file == null) {
            state.hint = "导出失败：还没有日志文件"
            return
        }
        runCatching {
            val uri = FileProvider.getUriForFile(context, context.packageName + ".files", file)
            val intent = Intent(Intent.ACTION_SEND).apply {
                type = "application/zip"
                putExtra(Intent.EXTRA_STREAM, uri)
                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            }
            context.startActivity(Intent.createChooser(intent, "导出" + state.displayName + "日志"))
            state.hint = "日志已打包：" + file.name
        }.onFailure { state.hint = "分享失败：" + (it.message ?: "没有能接收 ZIP 的 App") }
    }
    var pendingPhoto by remember { mutableStateOf<Uri?>(null) }
    val pickImage = rememberLauncherForActivityResult(ActivityResultContracts.PickMultipleVisualMedia(9)) { uris: List<Uri> ->
        plusOpen = false
        if (uris.isNotEmpty()) sendImagesUris(context, uris, state) else state.hint = "没选图片"
    }
    val pickFile = rememberLauncherForActivityResult(ActivityResultContracts.GetContent()) { uri: Uri? ->
        plusOpen = false
        if (uri == null) {
            state.hint = "没选文件"
            return@rememberLauncherForActivityResult
        }
        val type = runCatching { context.contentResolver.getType(uri) }.getOrNull().orEmpty()
        if (type.startsWith("image/")) {
            // 文件选择器里挑了图片 → 当图片发（vision）
            sendImageUri(context, uri, state)
        } else {
            val name = uri.lastPathSegment?.substringAfterLast('/') ?: "文件"
            state.hint = "文件选好了：" + name + "（非图片附件下一步接入）"
        }
    }
    val takePicture = rememberLauncherForActivityResult(ActivityResultContracts.TakePicture()) { ok: Boolean ->
        plusOpen = false
        val uri = pendingPhoto
        if (ok && uri != null) sendImageUri(context, uri, state) else state.hint = "没拍"
    }
    fun openCamera() {
        plusOpen = false
        runCatching {
            val dir = File(context.cacheDir, "photos").apply { mkdirs() }
            val file = File(dir, "xm-" + System.currentTimeMillis() + ".jpg")
            val uri = FileProvider.getUriForFile(context, context.packageName + ".files", file)
            pendingPhoto = uri
            takePicture.launch(uri)
        }.onFailure { state.hint = "打不开相机：" + (it.message ?: "没有相机 App") }
    }
    fun openGallery() {
        plusOpen = false
        runCatching {
            pickImage.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly))
        }.onFailure { state.hint = "打不开相册：" + (it.message ?: "?") }
    }
    fun openFile() {
        plusOpen = false
        runCatching { pickFile.launch("*/*") }.onFailure { state.hint = "打不开文件选择器：" + (it.message ?: "?") }
    }
    // 面板开着时按返回 = 关面板（别把 Activity 退回桌面）
    BackHandler(enabled = plusOpen || modelSheetOpen || commandSheetOpen || sessionInfoOpen || slashOpen || workspacePickOpen) {
        when {
            modelSheetOpen -> modelSheetOpen = false
            commandSheetOpen -> commandSheetOpen = false
            sessionInfoOpen -> sessionInfoOpen = false
            plusOpen -> plusOpen = false
            slashOpen -> slashOpen = false
            workspacePickOpen -> workspacePickOpen = false
        }
    }

    // 每分钟刷新一次「现在几点」，用来换心情句
    var hour by remember { mutableIntStateOf(LocalDateTime.now().hour) }
    LaunchedEffect(Unit) {
        while (true) {
            delay(60_000)
            hour = LocalDateTime.now().hour
        }
    }

    // 连续思考/工具卡聚合成一个「过程组」（默认折叠；点组头展开）
    val chatItems = remember(
        state.messages.toList(),
        state.thinking,
    ) { buildChatItems(state.messages) }
    var expandedGroups by remember { mutableStateOf(setOf<Long>()) }

    fun lastIndex(): Int = chatItems.size + (if (state.thinking) 1 else 0) - 1

    LaunchedEffect(Unit) {
        val idx = lastIndex()
        if (idx >= 0) listState.scrollToItem(idx)
    }
    var userScrolledAway by remember { mutableStateOf(false) }
    LaunchedEffect(listState) {
        snapshotFlow { listState.isScrollInProgress to listState.canScrollForward }
            .collect { (scrolling, can) ->
                if (scrolling) {
                    userScrolledAway = can
                } else if (!can) {
                    userScrolledAway = false
                }
            }
    }
    LaunchedEffect(state.messages.size, state.thinking) {
        val idx = lastIndex()
        if (idx >= 0 && !userScrolledAway) listState.animateScrollToItem(idx)
    }
    // 键盘开合只做一次性贴底：用 isImeVisible 布尔（不是逐帧 IME 像素），避免键盘动画期间 LazyColumn 每帧重排
    val imeVisible = WindowInsets.isImeVisible
    LaunchedEffect(imeVisible) {
        if (imeVisible && !userScrolledAway) {
            val idx = lastIndex()
            if (idx >= 0) listState.scrollToItem(idx, Int.MAX_VALUE)
        }
    }
    LaunchedEffect(state.hint) {
        val h = state.hint
        if (h != null) {
            delay(2400)
            if (state.hint == h) state.hint = null
        }
    }

    // 时间戳稀疏：连续同方只显示最后一条；与上一条已显示时间相差 <2 分钟则不显示
    val showTimeIds = remember(chatItems) {
        val show = mutableSetOf<Long>()
        var lastShownMin = -1
        for (idx in chatItems.indices) {
            val item = chatItems[idx]
            val msg = item.message ?: continue
            if (msg.error) continue
            var nextMsg: Msg? = null
            for (j in idx + 1 until chatItems.size) {
                val nm = chatItems[j].message
                if (nm != null) {
                    nextMsg = nm
                    break
                }
            }
            val lastOfRun = nextMsg == null || nextMsg.fromMe != msg.fromMe || nextMsg.error
            val minutes = runCatching {
                val hm = msg.time.takeLast(5).split(":")
                hm[0].toInt() * 60 + hm[1].toInt()
            }.getOrDefault(-1)
            if (lastOfRun && minutes >= 0) {
                val span = if (lastShownMin < 0) 9999 else Math.abs(minutes - lastShownMin)
                if (lastShownMin < 0 || span >= 2) {
                    show.add(msg.id)
                    lastShownMin = minutes
                }
            }
        }
        show
    }

    Box(Modifier.fillMaxSize()) {
        Column(
            Modifier
                .fillMaxSize(),
        ) {
            ChatTopBar(state, onSessionInfo = { sessionInfoOpen = true })
            if (state.killNoticeVisible) {
                Row(
                    Modifier
                        .fillMaxWidth()
                        .padding(start = 16.dp, end = 16.dp, top = 6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        "我刚被系统清理了一下，已经自己起来了",
                        fontSize = 11.sp,
                        color = LocalXmColors.current.inkSoft,
                        modifier = Modifier.weight(1f),
                    )
                    XmPillButton("去保活", onClick = {
                        state.requestKeepAlivePage()
                        state.navigate(Screen.Settings)
                    })
                }
            }
            // 安全模式提示条（引擎用 rescue profile 跑的时候，顶部提示可切回正常）
            if (engineState.safeMode) {
                val bannerShape = RoundedCornerShape(10.dp)
                Row(
                    Modifier
                        .fillMaxWidth()
                        .padding(start = 16.dp, end = 16.dp, top = 4.dp)
                        .clip(bannerShape)
                        .background(c.warnBg)
                        .border(1.dp, c.warnLine, bannerShape)
                        .padding(horizontal = 12.dp, vertical = 8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    LineIcon(XmIcon.Warn, c.warn, size = 14.dp, stroke = 1.8.dp)
                    Spacer(Modifier.width(6.dp))
                    Text(
                        "安全模式 · 插件已全部停用",
                        fontSize = 12.sp,
                        color = c.warn,
                        modifier = Modifier.weight(1f),
                    )
                    Text(
                        "恢复正常",
                        fontSize = 12.sp,
                        color = c.accent,
                        modifier = Modifier
                            .clip(RoundedCornerShape(6.dp))
                            .clickable {
                                engineManager.restoreNormal()
                                state.hint = "正在恢复正常模式重启…"
                            }
                            .padding(horizontal = 6.dp, vertical = 2.dp),
                    )
                }
            }
            MoodLine(state, hour)
            LazyColumn(
                state = listState,
                modifier = Modifier.weight(1f).fillMaxWidth(),
                contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 4.dp, bottom = 84.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                if (state.messages.isEmpty()) {
                    item("empty") {
                        Text(
                            "还没有消息。说一句吧，她在听。",
                            fontSize = 13.sp,
                            color = c.inkSoft,
                            modifier = Modifier.fillMaxWidth().padding(top = 40.dp),
                            textAlign = TextAlign.Center,
                        )
                    }
                }
                itemsIndexed(chatItems, key = { _, item -> item.key }) { index, item ->
                    item.dateLabel?.let { label ->
                        Text(
                            label,
                            fontSize = 10.sp,
                            color = LocalXmColors.current.inkSoft.copy(alpha = 0.5f),
                            modifier = Modifier.fillMaxWidth().padding(top = 10.dp, bottom = 2.dp),
                            textAlign = TextAlign.Center,
                        )
                    }
                    val scale = state.animLevel.scale
                    val stagger = if (index < 3) (index * 55L * scale).toLong() else 0L
                    if (item.group.isNotEmpty()) {
                        MessageEnter(item.key, scale, stagger) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.Start,
                            ) {
                                ProcessGroupCard(
                                    group = item.group,
                                    expanded = expandedGroups.contains(item.key),
                                    running = state.thinking && item.isLastGroup,
                                    onToggle = {
                                        expandedGroups = if (expandedGroups.contains(item.key)) {
                                            expandedGroups - item.key
                                        } else {
                                            expandedGroups + item.key
                                        }
                                    },
                                )
                            }
                        }
                    } else {
                        val msg = item.message!!
                        MessageEnter(msg.id, scale, stagger) {
                            // 纯文字气泡：她说的靠左、我说的靠右，不带头像
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .pointerInput(msg.id) {
                                        detectTapGestures(
                                            onLongPress = {
                                                XmHaptics.toggle(context)
                                                messageMenu = msg
                                            },
                                        )
                                    },
                                horizontalArrangement = if (msg.fromMe) Arrangement.End else Arrangement.Start,
                            ) {
                                if (msg.error) SystemNotice(msg) else MessageBubble(state, msg, bubbleMax, showTime = msg.id in showTimeIds)
                            }
                        }
                    }
                }
                item("thinking") {
                    androidx.compose.animation.AnimatedVisibility(
                        visible = state.thinking,
                        enter = androidx.compose.animation.fadeIn(androidx.compose.animation.core.tween(180)),
                        exit = androidx.compose.animation.fadeOut(androidx.compose.animation.core.tween(150)),
                    ) { ThinkingRow() }
                }
            }
        }
        Composer(
            state = state,
            onPlus = { plusOpen = true },
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .imePadding()
                .navigationBarsPadding(),
        )

        if (userScrolledAway) {
            Box(Modifier.fillMaxSize(), contentAlignment = Alignment.BottomEnd) {
                XmPillButton(
                    "↓ 回到底部",
                    onClick = {
                        userScrolledAway = false
                        cbScope.launch {
                            val idx = lastIndex()
                            if (idx >= 0) listState.animateScrollToItem(idx)
                        }
                    },
                    modifier = Modifier.padding(end = 16.dp, bottom = 88.dp),
                )
            }
        }
        state.hint?.let { hint ->
            Box(Modifier.fillMaxSize()) {
                HintPill(hint, Modifier.align(Alignment.BottomCenter).padding(bottom = 104.dp, start = 24.dp, end = 24.dp))
            }
        }
        messageMenu?.let { msg ->
            androidx.compose.ui.window.Dialog(onDismissRequest = { messageMenu = null }) {
                Column(
                    Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(18.dp))
                        .background(LocalXmColors.current.card)
                        .padding(14.dp),
                ) {
                    Text(
                        msg.text.replace("\n", " ").take(30),
                        fontSize = 13.sp,
                        color = LocalXmColors.current.inkSoft,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.padding(bottom = 8.dp),
                    )
                    SidebarMenuRow("复制") {
                        val cm = context.getSystemService(android.content.Context.CLIPBOARD_SERVICE) as? android.content.ClipboardManager
                        cm?.setPrimaryClip(android.content.ClipData.newPlainText("xiaoman", msg.text))
                        XmHaptics.press(context)
                        messageMenu = null
                    }
                    if (msg.fromMe) {
                        SidebarMenuRow("重发") {
                            state.resendMessage(msg.id)
                            messageMenu = null
                        }
                    }
                    SidebarMenuRow("删除", danger = true) {
                        state.deleteMessage(msg.id)
                        XmHaptics.error(context)
                        messageMenu = null
                    }
                    SidebarMenuRow("取消") { messageMenu = null }
                }
            }
        }

        Sidebar(state)
        if (plusOpen) {
            PlusPanel(
                state = state,
                onClose = { plusOpen = false },
                onCamera = { openCamera() },
                onGallery = { openGallery() },
                onFile = { openFile() },
                onModel = {
                    plusOpen = false
                    state.loadModelChoices()
                    modelSheetOpen = true
                },
                onCommand = {
                    plusOpen = false
                    commandSheetOpen = true
                },
                onSlash = {
                    plusOpen = false
                    state.loadSlashCommands()
                    slashOpen = true
                },
                onWorkspace = {
                    plusOpen = false
                    workspacePickOpen = true
                },
            )
        }
        if (modelSheetOpen) {
            ModelSheet(state) { modelSheetOpen = false }
        }
        if (sessionInfoOpen) {
            SessionInfoSheet(state) { sessionInfoOpen = false }
        }
        if (slashOpen) {
            SlashSheet(state) { slashOpen = false }
        }
        if (workspacePickOpen) {
            WorkspacePickDialog(
                state,
                onPick = { path ->
                    state.draft = (state.draft + " " + path).trim()
                    workspacePickOpen = false
                },
                onDismiss = { workspacePickOpen = false },
            )
        }
        if (commandSheetOpen) {
            CommandSheet(
                state = state,
                onClose = { commandSheetOpen = false },
                onShareLogs = {
                    commandSheetOpen = false
                    shareLogs()
                },
            )
        }
    }
}



@Composable
private fun ChatTopBar(state: AppState, onSessionInfo: () -> Unit) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .statusBarsPadding()
            .height(56.dp)
            .padding(horizontal = 16.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        IconTap(XmIcon.Menu, { state.drawerOpen = true }, "对话历史")
        // 头像已去掉（用户要求纯文字）：菜单后面直接是名字 + 状态
        Row(Modifier.weight(1f).padding(start = 4.dp), verticalAlignment = Alignment.CenterVertically) {
            Text(state.displayName, fontSize = XmType.title, fontWeight = androidx.compose.ui.text.font.FontWeight.SemiBold, color = LocalXmColors.current.ink)
            Spacer(Modifier.width(6.dp))
            Text(Mock.greeting(), fontSize = XmType.caption, color = LocalXmColors.current.inkSoft)
        }
        // 会话信息（会话级：权限 / 上下文 / Token / 统计）；设置入口在左侧边栏
        IconTap(XmIcon.Chart, onSessionInfo, "会话信息", iconSize = 20.dp)
    }
}

/** 心情句：按设置里的心情规则（默认 5 档时间），每分钟刷新，淡入淡出换句。 */
@Composable
private fun MoodLine(state: AppState, hour: Int) {
    val c = LocalXmColors.current
    val text = state.moodRule(hour).text
    Crossfade(
        targetState = text,
        animationSpec = tween(if (state.animLevel.animations) (450 * state.animLevel.scale).toInt().coerceAtLeast(1) else 1),
        label = "mood",
    ) { current ->
        Text(
            current,
            fontSize = XmType.mood,
            color = c.inkSoft,
            modifier = Modifier.padding(start = 18.dp, end = 18.dp, top = 2.dp, bottom = 10.dp),
        )
    }
}

/** 消息浮现：CSS rise 的等价物（保留布局高度，只动透明度/位移/缩放）；动画「不要」时直接出现 */
@Composable
fun MessageEnter(id: Long, scale: Float, staggerMillis: Long, content: @Composable () -> Unit) {
    var shown by remember(id) { mutableStateOf(scale <= 0f) }
    LaunchedEffect(id, scale) {
        if (scale > 0f) {
            delay(20L + staggerMillis)
            shown = true
        }
    }
    val alpha by animateFloatAsState(
        targetValue = if (shown) 1f else 0f,
        animationSpec = if (shown) spring(dampingRatio = 0.85f, stiffness = 400f) else tween(180),
        label = "msgAlpha",
    )
    Box(
        Modifier
            .fillMaxWidth()
            .graphicsLayer {
                this.alpha = alpha
                translationY = (1f - alpha) * 16.dp.toPx()
                val s = 0.995f + 0.005f * alpha
                scaleX = s
                scaleY = s
            },
    ) {
        content()
    }
}

/** 轻量 Markdown → AnnotatedString：粗体/斜体/行内代码/删除线/代码块/标题/列表/链接；
 *  不支持的符号（* # _ ~ 反引号 等）直接丢掉，保证消息里不出现原始 Markdown。 */
fun mdAnnotated(raw: String): androidx.compose.ui.text.AnnotatedString {
    val builder = androidx.compose.ui.text.AnnotatedString.Builder()
    var i = 0
    val plain = StringBuilder()
    fun flush() {
        if (plain.isNotEmpty()) {
            builder.append(plain.toString())
            plain.clear()
        }
    }
    while (i < raw.length) {
        val c = raw[i]
        if (c == '`') {
            if (i + 2 < raw.length && raw.startsWith("```", i)) {
                val end = raw.indexOf("```", i + 3)
                if (end >= 0) {
                    flush()
                    builder.pushStyle(
                        androidx.compose.ui.text.SpanStyle(
                            fontFamily = androidx.compose.ui.text.font.FontFamily.Monospace,
                        ),
                    )
                    builder.append(raw.substring(i + 3, end).trim('\n'))
                    builder.pop()
                    i = end + 3
                    continue
                }
            }
            val end = raw.indexOf('`', i + 1)
            if (end >= 0) {
                flush()
                builder.pushStyle(androidx.compose.ui.text.SpanStyle(fontFamily = androidx.compose.ui.text.font.FontFamily.Monospace))
                builder.append(raw.substring(i + 1, end))
                builder.pop()
                i = end + 1
                continue
            }
            i++
            continue
        }
        if (c == '*' && i + 1 < raw.length && raw[i + 1] == '*') {
            val end = raw.indexOf("**", i + 2)
            if (end >= 0) {
                flush()
                builder.pushStyle(androidx.compose.ui.text.SpanStyle(fontWeight = androidx.compose.ui.text.font.FontWeight.Bold))
                builder.append(raw.substring(i + 2, end))
                builder.pop()
                i = end + 2
                continue
            }
        }
        if (c == '~' && i + 1 < raw.length && raw[i + 1] == '~') {
            val end = raw.indexOf("~~", i + 2)
            if (end >= 0) {
                flush()
                builder.pushStyle(androidx.compose.ui.text.SpanStyle(textDecoration = androidx.compose.ui.text.style.TextDecoration.LineThrough))
                builder.append(raw.substring(i + 2, end))
                builder.pop()
                i = end + 2
                continue
            }
        }
        if (c == '*') {
            val end = raw.indexOf('*', i + 1)
            if (end >= 0) {
                flush()
                builder.pushStyle(androidx.compose.ui.text.SpanStyle(fontStyle = androidx.compose.ui.text.font.FontStyle.Italic))
                builder.append(raw.substring(i + 1, end))
                builder.pop()
                i = end + 1
                continue
            }
            i++
            continue
        }
        if (c == '[') {
            val close = raw.indexOf(']', i + 1)
            val open = if (close >= 0) raw.indexOf('(', close + 1) else -1
            val end = if (open == close + 1) raw.indexOf(')', open + 1) else -1
            if (close > 0 && end > 0) {
                plain.append(raw.substring(i + 1, close))
                i = end + 1
                continue
            }
        }
        if (c == '#' || c == '~' || c == '_') {
            i++
            continue
        }
        if (c == '-' && (i == 0 || raw[i - 1] == '\n')) {
            plain.append('·')
            i++
            continue
        }
        plain.append(c)
        i++
    }
    flush()
    return builder.toAnnotatedString()
}

@Composable
fun MessageBubble(state: AppState, msg: Msg, maxWidth: Dp, showTime: Boolean = true) {
    val c = LocalXmColors.current
    // 自己醒：默认单行折叠胶囊，点开看完整状态行
    if (msg.kind == "system") {
        WakePill(msg)
        return
    }
    // 工具卡 / 思考卡：同一套尺寸，类型靠图标+底色区分
    if (msg.kind == "tool" || msg.kind == "reasoning") {
        ChatInfoCard(msg)
        return
    }
    val shape = bubbleShape(msg.fromMe)
    val content: @Composable () -> Unit = {
        Column {
            val imgs = msg.images.ifEmpty { listOfNotNull(msg.image) }
            imgs.forEachIndexed { idx, b64 ->
                val imageBitmap = remember(msg.id, idx) {
                    runCatching {
                        val bytes = Base64.decode(b64, Base64.DEFAULT)
                        BitmapFactory.decodeByteArray(bytes, 0, bytes.size)?.asImageBitmap()
                    }.getOrNull()
                }
                if (imageBitmap != null) {
                    Image(
                        bitmap = imageBitmap,
                        contentDescription = "图片",
                        contentScale = ContentScale.Crop,
                        modifier = Modifier
                            .widthIn(max = 210.dp)
                            .height(150.dp)
                            .padding(bottom = 6.dp)
                            .clip(RoundedCornerShape(12.dp)),
                    )
                }
            }
            if (msg.error) {
                Text("引擎提示", fontSize = 10.sp, color = c.accent, modifier = Modifier.padding(bottom = 3.dp))
            }
            Text(
                mdAnnotated(Sanitize.text(if (msg.fromMe) msg.text else state.displayText(msg.text))),
                fontSize = 14.5.sp,
                lineHeight = 21.75.sp,
                color = if (msg.fromMe) c.bubbleMeText else c.ink,
                softWrap = true,
            )
        }
    }
    Column(
        modifier = Modifier.widthIn(max = maxWidth),
        horizontalAlignment = if (msg.fromMe) Alignment.End else Alignment.Start,
    ) {
        if (msg.fromMe) {
            Column(
                Modifier
                    .widthIn(max = maxWidth)
                    .clip(RoundedCornerShape(16.dp))
                    .background(c.bubbleMe)
                    .border(1.dp, c.bubbleMeLine, RoundedCornerShape(16.dp))
                    .padding(horizontal = 13.dp, vertical = 9.dp),
            ) { content() }
        } else {
            Column(
                Modifier
                    .widthIn(max = maxWidth)
                    .clip(RoundedCornerShape(16.dp))
                    .background(c.card)
                    .border(1.dp, c.line, RoundedCornerShape(16.dp))
                    .padding(horizontal = 13.dp, vertical = 9.dp),
            ) { content() }
        }
        if (showTime) {
            Text(
                msg.time,
                fontSize = XmType.timestamp,
                color = c.inkSoft.copy(alpha = 0.7f),
                modifier = Modifier.fillMaxWidth().padding(top = 3.dp),
                textAlign = if (msg.fromMe) TextAlign.End else TextAlign.Start,
            )
        }
    }
}

@Composable
fun ThinkingRow() {
    val c = LocalXmColors.current
    val shape = bubbleShape(false)
    val transition = rememberInfiniteTransition(label = "typing")
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.Bottom) {
        Row(
            modifier = Modifier
                .widthIn(max = 340.dp)
                .padding(horizontal = 2.dp, vertical = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            repeat(3) { i ->
                val alpha by transition.animateFloat(
                    initialValue = 0.22f,
                    targetValue = 0.78f,
                    animationSpec = infiniteRepeatable(
                        animation = tween(620, delayMillis = i * 180, easing = CubicBezierEasing(0.4f, 0f, 0.6f, 1f)),
                        repeatMode = RepeatMode.Reverse,
                    ),
                    label = "dot" + i,
                )
                Box(
                    Modifier
                        .padding(end = 4.dp)
                        .size(6.dp)
                        .clip(CircleShape)
                        .background(c.inkSoft.copy(alpha = alpha)),
                )
            }
        }
    }
}

@Composable
fun Composer(state: AppState, onPlus: () -> Unit, modifier: Modifier = Modifier) {
    val c = LocalXmColors.current
    val context = LocalContext.current
    val recorder = remember { WavRecorder() }
    val permissionLauncher = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        state.hint = if (granted) "有麦克风权限了：按住麦克风说话，松开转文字" else "没有录音权限，语音输入用不了"
    }
    var recording by remember { mutableStateOf(false) }
    var recSeconds by remember { mutableIntStateOf(0) }
    LaunchedEffect(recording) {
        if (recording) {
            recSeconds = 0
            while (true) {
                delay(1000)
                recSeconds++
            }
        }
    }
    val gradient = Brush.verticalGradient(0f to Color.Transparent, 0.45f to c.bg, 1f to c.bg)
    Column(
        modifier
            .fillMaxWidth()
            .background(gradient)
            .padding(top = 14.dp, start = 16.dp, end = 16.dp, bottom = 10.dp),
    ) {
        AnimatedVisibility(visible = recording) { RecordingPill(recSeconds) }
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(XmDimens.composerRadius))
                .background(c.card)
                .border(1.dp, c.line, RoundedCornerShape(XmDimens.composerRadius))
                .padding(horizontal = 6.dp, vertical = 5.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            IconTap(XmIcon.Plus, onPlus, "更多", tint = c.inkSoft, iconSize = 20.dp)
            Box(Modifier.weight(1f).padding(horizontal = 2.dp), contentAlignment = Alignment.CenterStart) {
                if (state.draft.isEmpty()) {
                    Text(
                        "跟" + state.displayName + "说点什么…",
                        fontSize = 16.sp,
                        color = c.inkSoft.copy(alpha = 0.8f),
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
                BasicTextField(
                    value = state.draft,
                    onValueChange = { state.draft = it },
                    textStyle = TextStyle(fontSize = 16.sp, color = c.ink),
                    cursorBrush = SolidColor(c.ink),
                    maxLines = 4,
                    keyboardOptions = KeyboardOptions(imeAction = ImeAction.Send),
                    keyboardActions = KeyboardActions(onSend = { state.sendText() }),
                    modifier = Modifier.fillMaxWidth(),
                )
            }
            Box(
                modifier = Modifier
                    .size(XmDimens.touch)
                    .clip(CircleShape)
                    .pointerInput(Unit) {
                        detectTapGestures(
                            onLongPress = {
                                if (recorder.start()) {
                                    recording = true
                                    recSeconds = 0
                                } else {
                                    val granted = ContextCompat.checkSelfPermission(
                                        context,
                                        Manifest.permission.RECORD_AUDIO,
                                    ) == PackageManager.PERMISSION_GRANTED
                                    if (granted) state.hint = "打不开麦克风" else permissionLauncher.launch(Manifest.permission.RECORD_AUDIO)
                                }
                            },
                            onPress = {
                                tryAwaitRelease()
                                if (recording) {
                                    recording = false
                                    val wav = recorder.stop()
                                    if (wav != null) state.transcribeWav(wav) else state.hint = "录太短了，按住多说一会儿"
                                } else {
                                    state.hint = "按住麦克风说话，松开转成文字"
                                }
                            },
                        )
                    }
                    .semantics { contentDescription = "按住说话" },
                contentAlignment = Alignment.Center,
            ) {
                Box(
                    Modifier
                        .size(if (recording) 40.dp else 38.dp)
                        .clip(CircleShape)
                        .background(if (recording) c.bubbleMe else Color.Transparent),
                    contentAlignment = Alignment.Center,
                ) {
                    LineIcon(XmIcon.Mic, if (recording) c.ink else c.inkSoft, size = 20.dp)
                }
            }
            if (state.thinking) {
                Box(
                    modifier = Modifier
                        .size(XmDimens.touch)
                        .clip(CircleShape)
                        .clickable { state.cancelTurn() }
                        .semantics { contentDescription = "停止" },
                    contentAlignment = Alignment.Center,
                ) {
                    Box(
                        Modifier.size(30.dp).clip(CircleShape).background(c.bubbleMe),
                        contentAlignment = Alignment.Center,
                    ) {
                        LineIcon(XmIcon.Stop, c.danger, size = 15.dp, stroke = 2.2.dp)
                    }
                }
            } else {
                Box(
                    modifier = Modifier
                        .size(XmDimens.touch)
                        .clip(CircleShape)
                        .clickable { XmHaptics.send(context); state.sendText() }
                        .semantics { contentDescription = "发送" },
                    contentAlignment = Alignment.Center,
                ) {
                    Box(
                        Modifier.size(30.dp).clip(CircleShape).background(c.sendBg),
                        contentAlignment = Alignment.Center,
                    ) {
                        LineIcon(XmIcon.Send, c.sendFg, size = 16.dp)
                    }
                }
            }
        }
    }
}

/** 「+」从底部弹出的面板（照 xiaoman-plus-preview.html）：圆角白卡片、4 个线条图标+文字、点外面关。 */
@Composable
fun PlusPanel(
    state: AppState,
    onClose: () -> Unit,
    onCamera: () -> Unit,
    onGallery: () -> Unit,
    onFile: () -> Unit,
    onModel: () -> Unit,
    onCommand: () -> Unit,
    onSlash: () -> Unit,
    onWorkspace: () -> Unit,
) {
    val c = LocalXmColors.current
    val shape = RoundedCornerShape(20.dp)
    Box(Modifier.fillMaxSize()) {
        // 点外面关掉（透明遮罩，不压暗，保持设计稿的轻）
        Box(
            Modifier
                .fillMaxSize()
                .clickable(
                    indication = null,
                    interactionSource = remember { MutableInteractionSource() },
                ) { onClose() },
        )
        Column(
            Modifier
                .align(Alignment.BottomCenter)
                .navigationBarsPadding()
                .padding(start = 10.dp, end = 10.dp, bottom = 88.dp)
                .fillMaxWidth()
                .shadow(14.dp, shape, ambientColor = c.shadow, spotColor = c.shadow)
                .clip(shape)
                .background(c.card)
                .clickable(
                    indication = null,
                    interactionSource = remember { MutableInteractionSource() },
                ) { }
                .padding(top = 12.dp, bottom = 6.dp),
        ) {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceEvenly) {
                PlusItem(XmIcon.Camera, "拍照", null, onCamera)
                PlusItem(XmIcon.Image, "相册", null, onGallery)
                PlusItem(XmIcon.File, "文件", null, onFile)
                PlusItem(XmIcon.Sparkle, "换模型", state.currentModelLabel, onModel)
            }
            Box(Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 4.dp).height(1.dp).background(c.line))
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceEvenly) {
                PlusItem(XmIcon.Key, "命令", "斜杠命令", onSlash)
                PlusItem(XmIcon.Chat, "引用", "工作区文件", onWorkspace)
            }
            Row(
                Modifier
                    .fillMaxWidth()
                    .clickable(
                        indication = null,
                        interactionSource = remember { MutableInteractionSource() },
                    ) { onCommand() }
                    .padding(horizontal = 16.dp, vertical = 9.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                LineIcon(XmIcon.Menu, c.inkSoft, size = 16.dp)
                Spacer(Modifier.width(8.dp))
                Text("指令", fontSize = 12.sp, color = c.inkSoft)
                Spacer(Modifier.weight(1f))
                Text("压缩 / 导出日志", fontSize = 11.sp, color = c.inkSoft.copy(alpha = 0.8f))
            }
        }
    }
}

@Composable
private fun PlusItem(icon: XmIcon, label: String, sub: String?, onClick: () -> Unit) {
    val c = LocalXmColors.current
    Column(
        Modifier
            .width(78.dp)
            .clip(RoundedCornerShape(14.dp))
            .clickable(onClick = onClick)
            .padding(vertical = 8.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Box(
            Modifier
                .size(44.dp)
                .clip(RoundedCornerShape(14.dp))
                .background(c.iconBg),
            contentAlignment = Alignment.Center,
        ) {
            LineIcon(icon, c.iconFg, size = 22.dp, stroke = 1.8.dp)
        }
        Text(label, fontSize = 12.sp, color = c.inkSoft, modifier = Modifier.padding(top = 6.dp))
        Text(sub ?: " ", fontSize = 10.sp, color = c.accent, maxLines = 1)
    }
}

@Composable
fun RecordingPill(seconds: Int) {
    val c = LocalXmColors.current
    Row(Modifier.fillMaxWidth().padding(bottom = 8.dp), horizontalArrangement = Arrangement.Center) {
        Row(
            Modifier
                .clip(RoundedCornerShape(20.dp))
                .background(c.card)
                .padding(horizontal = 16.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Box(Modifier.size(8.dp).clip(CircleShape).background(c.accent))
            Spacer(Modifier.width(8.dp))
            Text(
                "正在听… %d:%02d  松开发送".format(seconds / 60, seconds % 60),
                fontSize = 12.sp,
                color = c.ink,
            )
        }
    }
}

@Composable
fun HintPill(text: String, modifier: Modifier = Modifier) {
    val c = LocalXmColors.current
    Box(
        modifier
            .clip(RoundedCornerShape(14.dp))
            .background(c.ink.copy(alpha = 0.94f))
            .padding(horizontal = 14.dp, vertical = 9.dp),
    ) {
        Text(text, fontSize = 12.sp, color = c.bg)
    }
}

private fun sidebarDayLabel(ts: Long): String {
    val zone = ZoneId.systemDefault()
    val day = Instant.ofEpochMilli(ts).atZone(zone).toLocalDate()
    val today = LocalDate.now(zone)
    return when {
        day == today -> "今天"
        day == today.minusDays(1) -> "昨天"
        else -> "更早"
    }
}

/**
 * 左侧边栏（照 xiaoman-sidebar.html）：左上角菜单打开；顶部她 + 在呢 + 小齿轮（设置入口）；
 * 新对话 / 搜聊天记录 / 今天·昨天·更早（真实本地归档 + 当前会话高亮）/ 底部设置。
 */
@Composable
fun Sidebar(state: AppState) {
    val c = LocalXmColors.current
    val scale = state.animLevel.scale
    var menuConv by remember { mutableStateOf<XmConversation?>(null) }
    var renameTarget by remember { mutableStateOf<XmConversation?>(null) }
    var renameText by remember { mutableStateOf("") }
    var deleteTarget by remember { mutableStateOf<XmConversation?>(null) }
    var showDonate by remember { mutableStateOf(false) }
    var pendingDelete by remember { mutableStateOf<XmConversation?>(null) }
    LaunchedEffect(pendingDelete) {
        if (pendingDelete != null) {
            kotlinx.coroutines.delay(3000L)
            pendingDelete = null
        }
    }
    AnimatedVisibility(
        visible = state.drawerOpen,
        enter = fadeIn(tween(200)),
        exit = fadeOut(tween(180)),
    ) {
        Box(
            Modifier
                .fillMaxSize()
                .background(c.scrim)
                .clickable(
                    indication = null,
                    interactionSource = remember { MutableInteractionSource() },
                ) { state.drawerOpen = false },
        )
    }
    AnimatedVisibility(
        visible = state.drawerOpen,
        enter = slideInHorizontally(tween(280, easing = CubicBezierEasing(0.22f, 1f, 0.36f, 1f))) { -it },
        exit = slideOutHorizontally(tween(240, easing = CubicBezierEasing(0.64f, 0f, 0.78f, 0f))) { -it },
    ) {
        Column(
            Modifier
                .fillMaxHeight()
                .fillMaxWidth(0.84f)
                .background(c.bg)
                .statusBarsPadding()
                .navigationBarsPadding(),
        ) {
            // 顶部：她 + 在呢 + （右上角）设置齿轮 + 关闭
            Row(
                Modifier.fillMaxWidth().padding(start = 14.dp, end = 6.dp, top = 10.dp, bottom = 6.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                // 侧边栏顶部也不放头像（用户要求纯文字）
                Column(Modifier.weight(1f).padding(start = 4.dp)) {
                    Text(state.displayName, fontSize = 15.sp, fontWeight = FontWeight.SemiBold, color = c.ink)
                    Text("在呢", fontSize = 11.sp, color = c.inkSoft)
                }
                // 侧边栏顶部只留 ×（设置入口在底部）
                IconTap(XmIcon.Close, { state.drawerOpen = false }, "关闭", iconSize = 19.dp)
            }
            // 新对话
            Row(
                Modifier
                    .padding(horizontal = 12.dp)
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(14.dp))
                    .background(c.accent)
                    .clickable {
                        state.newChat()
                        state.drawerOpen = false
                    }
                    .padding(horizontal = 14.dp, vertical = 11.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                LineIcon(XmIcon.Plus, Color.White, size = 19.dp)
                Spacer(Modifier.width(8.dp))
                Text("新对话", fontSize = 14.sp, color = Color.White)
            }
            // 搜索
            Row(
                Modifier
                    .padding(horizontal = 12.dp)
                    .padding(top = 8.dp)
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(12.dp))
                    .background(c.iconBg)
                    .padding(horizontal = 12.dp, vertical = 9.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                LineIcon(XmIcon.Search, c.inkSoft, size = 17.dp)
                Spacer(Modifier.width(8.dp))
                Box(Modifier.weight(1f), contentAlignment = Alignment.CenterStart) {
                    if (state.sidebarQuery.isEmpty()) {
                        Text("搜聊天记录", fontSize = 13.sp, color = c.inkSoft)
                    }
                    BasicTextField(
                        value = state.sidebarQuery,
                        onValueChange = { state.updateSidebarQuery(it) },
                        singleLine = true,
                        textStyle = TextStyle(fontSize = 13.sp, color = c.ink),
                        cursorBrush = SolidColor(c.ink),
                        modifier = Modifier.fillMaxWidth(),
                    )
                }
            }
            // 会话列表：今天 / 昨天 / 更早（当前会话高亮）
            val current = remember(state.messages.size, state.messages.lastOrNull()?.id) { state.currentConversation() }
            val all = listOfNotNull(current) + state.archivedConversations
            val query = state.sidebarQuery.trim()
            val filtered = all.filter {
                query.isEmpty() || it.title.contains(query, true) || it.preview.contains(query, true)
            }
            val grouped = listOf("今天", "昨天", "更早").map { label ->
                label to filtered.filter { sidebarDayLabel(it.timestamp) == label }
            }.filter { it.second.isNotEmpty() }
            Column(Modifier.weight(1f).verticalScroll(rememberScrollState())) {
                if (grouped.isEmpty()) {
                    Text(
                        if (query.isEmpty()) "还没有别的对话。点上面「新对话」开一个。" else "没搜到「" + query + "」",
                        fontSize = 12.sp,
                        lineHeight = 18.sp,
                        color = c.inkSoft,
                        modifier = Modifier.padding(18.dp),
                    )
                }
                grouped.forEach { (label, items) ->
                    Text(
                        label,
                        fontSize = 11.sp,
                        color = c.inkSoft,
                        letterSpacing = 0.4.sp,
                        modifier = Modifier.padding(start = 18.dp, top = 10.dp, bottom = 4.dp),
                    )
                    items.forEach { conv ->
                        SidebarRow(
                            conv,
                            isCurrent = conv.id == "current",
                            onClick = {
                                if (conv.id != "current") state.openArchived(conv.id)
                                state.drawerOpen = false
                            },
                            onLongPress = { menuConv = conv },
                            onDeleteRequest = {
                                if (conv.id != "current") {
                                    pendingDelete = conv
                                    state.deleteConversation(conv.id)
                                }
                            },
                        )
                    }
                }
            }
            pendingDelete?.let { deleted ->
                Row(
                    Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text("已删除会话", fontSize = 11.sp, color = c.inkSoft, modifier = Modifier.weight(1f))
                    XmPillButton("撤销", onClick = {
                        state.restoreConversation(deleted)
                        pendingDelete = null
                    })
                }
            }

            // 底部：设置
            Box(Modifier.fillMaxWidth().height(1.dp).background(c.line))
            SidebarFooter("设置", XmIcon.Settings) {
                state.drawerOpen = false
                state.navigate(Screen.Settings)
            }
            SidebarFooter(if (state.donated) "请" + state.displayName + "喝杯咖啡 · 已支持" else "请" + state.displayName + "喝杯咖啡", XmIcon.Coffee) {
                state.drawerOpen = false
                showDonate = true
            }
        }
    }

    if (showDonate) {
        DonateSheet(context = LocalContext.current, name = state.displayName, donated = state.donated, onDonate = { state.markDonated(); showDonate = false }, onClose = { showDonate = false })
    }

    // 长按会话：重命名 / 删除
    menuConv?.let { conv ->
        Dialog(onDismissRequest = { menuConv = null }) {
            Column(
                Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(18.dp))
                    .background(c.card)
                    .padding(18.dp),
            ) {
                Text(conv.title, fontSize = 15.sp, fontWeight = FontWeight.SemiBold, color = c.ink)
                Text("这个会话", fontSize = 11.sp, color = c.inkSoft, modifier = Modifier.padding(top = 2.dp, bottom = 10.dp))
                SidebarMenuRow("重命名") {
                    menuConv = null
                    renameText = conv.title
                    renameTarget = conv
                }
                SidebarMenuRow("归档") {
                    menuConv = null
                    deleteTarget = conv
                }
                Spacer(Modifier.height(6.dp))
                SidebarMenuRow("取消", danger = false) { menuConv = null }
            }
        }
    }
    renameTarget?.let { conv ->
        Dialog(onDismissRequest = { renameTarget = null }) {
            Column(
                Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(18.dp))
                    .background(c.card)
                    .padding(18.dp),
            ) {
                Text("重命名会话", fontSize = 16.sp, fontWeight = FontWeight.SemiBold, color = c.ink)
                Spacer(Modifier.height(10.dp))
                Box(
                    Modifier
                        .fillMaxWidth()
                        .height(48.dp)
                        .clip(RoundedCornerShape(XmDimens.fieldRadius))
                        .background(c.bg)
                        .border(1.dp, c.line, RoundedCornerShape(XmDimens.fieldRadius))
                        .padding(horizontal = 12.dp),
                    contentAlignment = Alignment.CenterStart,
                ) {
                    if (renameText.isEmpty()) {
                        Text("给这个会话起个名字", fontSize = 14.sp, color = c.inkSoft.copy(alpha = 0.7f))
                    }
                    BasicTextField(
                        value = renameText,
                        onValueChange = { renameText = it.take(40) },
                        singleLine = true,
                        textStyle = TextStyle(fontSize = 14.sp, color = c.ink),
                        cursorBrush = SolidColor(c.ink),
                        modifier = Modifier.fillMaxWidth(),
                    )
                }
                Spacer(Modifier.height(14.dp))
                Row(Modifier.fillMaxWidth()) {
                    Box(
                        Modifier
                            .weight(1f)
                            .height(44.dp)
                            .clip(RoundedCornerShape(XmDimens.fieldRadius))
                            .background(c.bubbleMe)
                            .clickable { renameTarget = null },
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
                                state.renameConversation(conv.id, renameText)
                                renameTarget = null
                            },
                        contentAlignment = Alignment.Center,
                    ) {
                        Text("保存", fontSize = 14.sp, fontWeight = FontWeight.SemiBold, color = Color.White)
                    }
                }
            }
        }
    }
    deleteTarget?.let { conv ->
        Dialog(onDismissRequest = { deleteTarget = null }) {
            Column(
                Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(18.dp))
                    .background(c.card)
                    .padding(18.dp),
            ) {
                Text("归档这个会话？", fontSize = 16.sp, fontWeight = FontWeight.SemiBold, color = c.ink)
                Text(
                    if (conv.id == "current") "当前会话会被归档，并开一个新的会话（引擎侧历史不删，只从这里移走）。" else "会从侧边栏列表里移走（引擎侧历史不删）。",
                    fontSize = 13.sp,
                    lineHeight = 20.sp,
                    color = c.inkSoft,
                    modifier = Modifier.padding(top = 6.dp),
                )
                Spacer(Modifier.height(14.dp))
                Row(Modifier.fillMaxWidth()) {
                    Box(
                        Modifier
                            .weight(1f)
                            .height(44.dp)
                            .clip(RoundedCornerShape(XmDimens.fieldRadius))
                            .background(c.bubbleMe)
                            .clickable { deleteTarget = null },
                        contentAlignment = Alignment.Center,
                    ) {
                        Text("算了", fontSize = 14.sp, color = c.ink)
                    }
                    Spacer(Modifier.width(10.dp))
                    Box(
                        Modifier
                            .weight(1f)
                            .height(44.dp)
                            .clip(RoundedCornerShape(XmDimens.fieldRadius))
                            .background(c.danger)
                            .clickable {
                                state.deleteConversation(conv.id)
                                deleteTarget = null
                            },
                        contentAlignment = Alignment.Center,
                    ) {
                        Text("归档", fontSize = 14.sp, fontWeight = FontWeight.SemiBold, color = Color.White)
                    }
                }
            }
        }
    }
}

@Composable
private fun SidebarRow(
    conv: XmConversation,
    isCurrent: Boolean,
    onClick: () -> Unit,
    onLongPress: () -> Unit,
    onDeleteRequest: () -> Unit = {},
) {
    val c = LocalXmColors.current
    val rowContext = androidx.compose.ui.platform.LocalContext.current
    var offsetX by remember(conv.id) { androidx.compose.runtime.mutableFloatStateOf(0f) }
    var hapticDone by remember(conv.id) { androidx.compose.runtime.mutableStateOf(false) }
    var removing by remember(conv.id) { androidx.compose.runtime.mutableStateOf(false) }
    var rowWidth by remember(conv.id) { androidx.compose.runtime.mutableIntStateOf(0) }
    val density = androidx.compose.ui.platform.LocalDensity.current
    LaunchedEffect(removing) {
        if (removing) {
            kotlinx.coroutines.delay(220L)
            onDeleteRequest()
        }
    }
    val animatedOffset by androidx.compose.animation.core.animateFloatAsState(offsetX, androidx.compose.animation.core.tween(120), label = "rowSwipe")
    androidx.compose.animation.AnimatedVisibility(
        visible = !removing,
        enter = androidx.compose.animation.EnterTransition.None,
        exit = androidx.compose.animation.fadeOut(androidx.compose.animation.core.tween(180)) +
            androidx.compose.animation.shrinkVertically(
                animationSpec = androidx.compose.animation.core.spring(dampingRatio = 0.85f, stiffness = 400f),
            ),
    ) {
        Box(
            Modifier
                .padding(horizontal = 8.dp)
                .fillMaxWidth()
                .onSizeChanged { rowWidth = it.width }
                .clip(RoundedCornerShape(12.dp)),
        ) {
            if (!isCurrent && offsetX < -8f) {
                Row(Modifier.matchParentSize(), horizontalArrangement = Arrangement.End) {
                    Box(
                        Modifier
                            .fillMaxHeight()
                            .width(92.dp)
                            .background(c.accent.copy(alpha = 0.12f)),
                        contentAlignment = Alignment.Center,
                    ) {
                        Text("松开删除", fontSize = 12.sp, color = c.accent, fontWeight = FontWeight.Medium)
                    }
                }
            }
            Row(
                Modifier
                    .offset { androidx.compose.ui.unit.IntOffset(animatedOffset.roundToInt(), 0) }
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(12.dp))
                    .background(if (isCurrent) c.bubbleMe else c.bg)
                    .pointerInput(conv.id) {
                        detectTapGestures(
                            onTap = { onClick() },
                            onLongPress = { onLongPress() },
                        )
                    }
                    .then(
                        if (!isCurrent) {
                            Modifier.pointerInput(conv.id) {
                                detectHorizontalDragGestures(
                                    onDragStart = { hapticDone = false },
                                    onHorizontalDrag = { change, amount ->
                                        val limit = rowWidth.coerceAtLeast(200).toFloat()
                                        offsetX = (offsetX + amount).coerceIn(-limit, 0f)
                                        change.consume()
                                        if (!hapticDone && offsetX < -rowWidth * 0.4f) {
                                            hapticDone = true
                                            XmHaptics.toggle(rowContext)
                                        }
                                    },
                                    onDragEnd = {
                                        val threshold = rowWidth * 0.4f
                                        if (rowWidth > 0 && offsetX <= -threshold) {
                                            offsetX = 0f
                                            removing = true
                                        } else {
                                            offsetX = 0f
                                        }
                                    },
                                    onDragCancel = { offsetX = 0f },
                                )
                            }
                        } else {
                            Modifier
                        },
                    )
                    .padding(horizontal = 10.dp, vertical = 10.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Box(
                    Modifier
                        .size(28.dp)
                        .clip(RoundedCornerShape(8.dp))
                        .background(c.card),
                    contentAlignment = Alignment.Center,
                ) {
                    LineIcon(XmIcon.Chat, c.inkSoft, size = 17.dp, stroke = 1.7.dp)
                }
                Spacer(Modifier.width(10.dp))
                Column(Modifier.weight(1f)) {
                    Text(
                        conv.title,
                        fontSize = 14.sp,
                        color = c.ink,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(conv.timeLabel, fontSize = 11.sp, color = c.inkSoft)
                        Text(" · " + conv.preview, fontSize = 11.sp, color = c.inkSoft, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                }
                if (isCurrent) {
                    Text("当前", fontSize = 10.sp, color = c.accent)
                }
            }
        }
    }
}

@Composable
private fun SidebarMenuRow(label: String, danger: Boolean = false, onClick: () -> Unit) {
    val c = LocalXmColors.current
    Box(
        Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(10.dp))
            .clickable(onClick = onClick)
            .padding(horizontal = 10.dp, vertical = 12.dp),
    ) {
        Text(label, fontSize = 15.sp, color = if (danger) c.danger else c.ink)
    }
}


@Composable
private fun SidebarFooter(label: String, icon: XmIcon, onClick: () -> Unit) {
    val c = LocalXmColors.current
    Row(
        Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick)
            .padding(horizontal = 12.dp)
            .padding(vertical = 4.dp)
            .padding(horizontal = 4.dp, vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        XmIconTile(icon, size = 28.dp)
        Spacer(Modifier.width(10.dp))
        Text(label, fontSize = 14.sp, color = c.ink)
    }
}



/** 「换模型」面板：问引擎 session/modelCatalog 拿真实模型列表，选一个调 session/selectModel（当前会话生效）。 */
@Composable
fun ModelSheet(state: AppState, onClose: () -> Unit) {
    val c = LocalXmColors.current
    val shape = RoundedCornerShape(20.dp)
    Box(Modifier.fillMaxSize()) {
        Box(
            Modifier
                .fillMaxSize()
                .background(Color(0x33282418))
                .clickable(
                    indication = null,
                    interactionSource = remember { MutableInteractionSource() },
                ) { onClose() },
        )
        Column(
            Modifier
                .align(Alignment.BottomCenter)
                .navigationBarsPadding()
                .padding(start = 10.dp, end = 10.dp, bottom = 10.dp)
                .fillMaxWidth()
                .shadow(18.dp, shape, ambientColor = c.shadow, spotColor = c.shadow)
                .clip(shape)
                .background(c.card)
                .clickable(
                    indication = null,
                    interactionSource = remember { MutableInteractionSource() },
                ) { }
                .padding(horizontal = 16.dp, vertical = 14.dp),
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("换模型", fontSize = XmType.title, fontWeight = FontWeight.SemiBold, color = c.ink, modifier = Modifier.weight(1f))
                Text("当前：" + state.currentModelLabel, fontSize = XmType.caption, color = c.inkSoft)
            }
            Text(
                "引擎真实模型列表（session/modelCatalog）；选完立刻在这个会话生效，不用重启",
                fontSize = XmType.caption,
                color = c.inkSoft,
                modifier = Modifier.padding(top = 4.dp, bottom = 8.dp),
            )
            Row(Modifier.fillMaxWidth().padding(bottom = 8.dp), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                listOf("off" to "关", "low" to "低", "high" to "高", "max" to "最高").forEach { (key, label) ->
                    val on = state.reasoningEffort == key
                    Box(
                        Modifier
                            .weight(1f)
                            .height(34.dp)
                            .clip(RoundedCornerShape(9.dp))
                            .background(if (on) c.ink else c.bg)
                            .border(1.dp, if (on) c.ink else c.line, RoundedCornerShape(9.dp))
                            .clickable { state.setEffort(key) },
                        contentAlignment = Alignment.Center,
                    ) {
                        Text("思考 " + label, fontSize = 12.sp, color = if (on) c.bg else c.inkSoft)
                    }
                }
            }
            val boxHeight = 320.dp
            Box(
                Modifier
                    .fillMaxWidth()
                    .height(boxHeight)
                    .verticalScroll(rememberScrollState()),
            ) {
                Column {
                    when {
                        state.modelLoading -> Row(
                            Modifier.fillMaxWidth().padding(vertical = 20.dp),
                            horizontalArrangement = Arrangement.Center,
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            CircularProgressIndicator(Modifier.size(16.dp), color = c.accent, strokeWidth = 2.dp)
                            Spacer(Modifier.width(10.dp))
                            Text("正在问引擎有哪些模型…", fontSize = 13.sp, color = c.inkSoft)
                        }
                        state.modelError != null -> Text(
                            state.modelError ?: "",
                            fontSize = 13.sp,
                            lineHeight = 20.sp,
                            color = c.accent,
                            modifier = Modifier.padding(vertical = 12.dp),
                        )
                        state.modelChoices.isEmpty() -> Text(
                            "没有可选模型",
                            fontSize = 13.sp,
                            color = c.inkSoft,
                            modifier = Modifier.padding(vertical = 12.dp),
                        )
                        else -> state.modelChoices.forEach { choice ->
                            ModelRow(choice, selected = choice.key == state.currentModelKey) {
                                state.selectModel(choice)
                                onClose()
                            }
                        }
                    }
                }
            }
            Box(
                Modifier
                    .fillMaxWidth()
                    .height(46.dp)
                    .padding(top = 8.dp)
                    .clip(RoundedCornerShape(XmDimens.fieldRadius))
                    .background(c.bubbleMe)
                    .clickable(onClick = onClose),
                contentAlignment = Alignment.Center,
            ) {
                Text("先不换", fontSize = 14.sp, color = c.ink)
            }
        }
    }
}

@Composable
private fun ModelRow(choice: XmModelChoice, selected: Boolean, onClick: () -> Unit) {
    val c = LocalXmColors.current
    val shape = RoundedCornerShape(XmDimens.fieldRadius)
    Row(
        Modifier
            .fillMaxWidth()
            .padding(vertical = 4.dp)
            .clip(shape)
            .background(if (selected) c.bubbleMe else Color.Transparent)
            .border(if (selected) 1.dp else 0.dp, if (selected) c.accent else Color.Transparent, shape)
            .clickable(onClick = onClick)
            .padding(horizontal = 12.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(choice.name, fontSize = 14.sp, color = c.ink)
                if (choice.badge.isNotBlank()) {
                    Text(
                        choice.badge,
                        fontSize = 10.sp,
                        color = c.accent,
                        modifier = Modifier.padding(start = 6.dp),
                    )
                }
            }
            if (choice.desc.isNotBlank()) {
                Text(zhModelDescription(choice.desc), fontSize = 11.sp, lineHeight = 16.sp, color = c.inkSoft, modifier = Modifier.padding(top = 2.dp))
            }
        }
        if (selected) {
            LineIcon(XmIcon.Check, c.accent, size = 18.dp, stroke = 2.2.dp)
        } else {
            Text(choice.providerName, fontSize = 10.sp, color = c.inkSoft)
        }
    }
}



/** 「+」→ 指令：压缩 / 权限 / 模型 / 导出日志（照 DSH Web GUI 的指令菜单）。 */
@Composable
fun CommandSheet(
    state: AppState,
    onClose: () -> Unit,
    onShareLogs: () -> Unit,
) {
    val c = LocalXmColors.current
    val shape = RoundedCornerShape(20.dp)
    Box(Modifier.fillMaxSize()) {
        Box(
            Modifier
                .fillMaxSize()
                .background(Color(0x33282418))
                .clickable(
                    indication = null,
                    interactionSource = remember { MutableInteractionSource() },
                ) { onClose() },
        )
        Column(
            Modifier
                .align(Alignment.BottomCenter)
                .navigationBarsPadding()
                .padding(start = 10.dp, end = 10.dp, bottom = 10.dp)
                .fillMaxWidth()
                .shadow(18.dp, shape, ambientColor = c.shadow, spotColor = c.shadow)
                .clip(shape)
                .background(c.card)
                .clickable(
                    indication = null,
                    interactionSource = remember { MutableInteractionSource() },
                ) { }
                .padding(horizontal = 16.dp, vertical = 14.dp),
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("指令", fontSize = XmType.title, fontWeight = FontWeight.SemiBold, color = c.ink, modifier = Modifier.weight(1f))
                Text("DSH 指令菜单", fontSize = XmType.caption, color = c.inkSoft)
            }
            Spacer(Modifier.height(8.dp))
            CmdRow("压缩以上对话", "把前面的对话压成摘要，省上下文", null) {
                state.hint = "暂时没接压缩，先手动清理上下文吧"
                onClose()
            }
CmdRow("导出日志", "chat.log / engine.log 打包 ZIP，走系统分享", null) {
                onShareLogs()
            }
            Spacer(Modifier.height(4.dp))
            Box(
                Modifier
                    .fillMaxWidth()
                    .height(46.dp)
                    .clip(RoundedCornerShape(XmDimens.fieldRadius))
                    .background(c.bubbleMe)
                    .clickable(onClick = onClose),
                contentAlignment = Alignment.Center,
            ) {
                Text("收起", fontSize = 14.sp, color = c.ink)
            }
        }
    }
}

@Composable
private fun CmdRow(title: String, sub: String, note: String?, onClick: () -> Unit) {
    val c = LocalXmColors.current
    val icon = xmIconForLabel(title)
    Column(Modifier.fillMaxWidth()) {
        Row(
            Modifier
                .fillMaxWidth()
                .clickable(onClick = onClick)
                .padding(vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            if (icon != null) {
                XmIconTile(icon)
                Spacer(Modifier.width(11.dp))
            }
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.Center) {
                Text(title, fontSize = 14.sp, color = c.ink, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Text(
                    sub,
                    fontSize = 11.sp,
                    lineHeight = 15.sp,
                    color = c.inkSoft,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.padding(top = 2.dp),
                )
            }
            if (note != null) {
                Text(
                    note,
                    fontSize = 10.sp,
                    color = c.inkSoft.copy(alpha = 0.85f),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.padding(start = 6.dp),
                )
            }
            Spacer(Modifier.width(4.dp))
            LineIcon(XmIcon.ChevronRight, c.inkSoft, size = 15.dp, stroke = 1.6.dp)
        }
        XmDivider()
    }
}



private fun sendImagesUris(context: android.content.Context, uris: List<Uri>, state: AppState) {
    Thread {
        var totalBytes = 0L
        var truncated = false
        val list = mutableListOf<String>()
        for (uri in uris) {
            val bitmap = runCatching {
                context.contentResolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it) }
            }.getOrNull() ?: continue
            val bytes = boundedJpegBytes(bitmap) ?: continue
            if (totalBytes + bytes.size > 12L * 1024 * 1024) {
                truncated = true
                break
            }
            totalBytes += bytes.size
            list.add(Base64.encodeToString(bytes, Base64.NO_WRAP))
        }
        android.os.Handler(android.os.Looper.getMainLooper()).post {
            if (list.isEmpty()) {
                state.hint = "图片读取失败，换几张试试"
            } else {
                state.sendImages(list)
                if (truncated) state.hint = "一次最多带 9 张/总量超限，先发这些"
            }
        }
    }.start()
}

/** 多图：最长边≤1600、质量 85 起压，逐步降档到单张 ≤1MB；压不到 1MB 返回 null（跳过）。 */
private fun boundedJpegBytes(bitmap: Bitmap): ByteArray? {
    val attempts = listOf(1600 to 85, 1400 to 80, 1200 to 75, 1000 to 70, 800 to 60)
    for ((side, quality) in attempts) {
        val bytes = bitmapToJpegBytes(bitmap, side, quality)
        if (bytes.size <= 1024 * 1024) return bytes
    }
    return null
}

private fun bitmapToJpegBytes(bitmap: Bitmap, maxSide: Int, quality: Int): ByteArray {
    val scale = minOf(1f, maxSide.toFloat() / maxOf(bitmap.width, bitmap.height))
    val scaled = if (scale < 1f) {
        Bitmap.createScaledBitmap(bitmap, (bitmap.width * scale).toInt(), (bitmap.height * scale).toInt(), true)
    } else {
        bitmap
    }
    val out = java.io.ByteArrayOutputStream()
    scaled.compress(Bitmap.CompressFormat.JPEG, quality, out)
    return out.toByteArray()
}

private fun sendImageUri(context: android.content.Context, uri: Uri, state: AppState) {
    val bitmap = runCatching {
        context.contentResolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it) }
    }.getOrNull()
    if (bitmap == null) {
        state.hint = "图片读取失败，换一张试试"
        return
    }
    state.sendImage(bitmapToBase64(bitmap))
}

private fun bitmapToBase64(bitmap: Bitmap): String {
    val maxSide = 1024
    val scale = minOf(1f, maxSide.toFloat() / maxOf(bitmap.width, bitmap.height))
    val scaled = if (scale < 1f) {
        Bitmap.createScaledBitmap(bitmap, (bitmap.width * scale).toInt(), (bitmap.height * scale).toInt(), true)
    } else {
        bitmap
    }
    val out = java.io.ByteArrayOutputStream()
    scaled.compress(Bitmap.CompressFormat.JPEG, 80, out)
    return Base64.encodeToString(out.toByteArray(), Base64.NO_WRAP)
}


/** 赞助弹窗：请小满喝杯咖啡（微信/支付宝收款码切换；不强制、点「以后再说」关）。 */
@Composable
private fun DonateSheet(context: android.content.Context, name: String, donated: Boolean, onDonate: () -> Unit, onClose: () -> Unit) {
    val c = LocalXmColors.current
    var tab by remember { mutableIntStateOf(0) }
    var confirming by remember { mutableStateOf(false) }
    val asset = if (tab == 0) "donate/wechat.png" else "donate/alipay.png"
    val tip = if (tab == 0) "微信扫一扫 · 趁梦阳" else "支付宝扫一扫 · 太木人道"
    val bitmap = remember(asset) {
        runCatching { context.assets.open(asset).use { BitmapFactory.decodeStream(it) } }.getOrNull()
    }
    Dialog(onDismissRequest = onClose) {
        Column(
            Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(20.dp))
                .background(c.card)
                .padding(18.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                LineIcon(XmIcon.Coffee, c.iconFg, size = 20.dp)
                Spacer(Modifier.width(6.dp))
                Text("请" + name + "喝杯咖啡", fontSize = 17.sp, fontWeight = FontWeight.SemiBold, color = c.ink)
            }
            Text(
                name + "是我一个人做的。喜欢她的话，可以请她喝杯咖啡。",
                fontSize = 12.sp,
                lineHeight = 18.sp,
                color = c.inkSoft,
                textAlign = TextAlign.Center,
                modifier = Modifier.padding(top = 6.dp, bottom = 12.dp),
            )
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                listOf("微信", "支付宝").forEachIndexed { index, label ->
                    val selected = tab == index
                    Box(
                        Modifier
                            .weight(1f)
                            .height(38.dp)
                            .clip(RoundedCornerShape(11.dp))
                            .background(if (selected) c.ink else c.card)
                            .border(1.dp, if (selected) c.ink else c.line, RoundedCornerShape(11.dp))
                            .clickable { tab = index },
                        contentAlignment = Alignment.Center,
                    ) {
                        Text(label, fontSize = 14.sp, color = if (selected) c.bg else c.ink)
                    }
                }
            }
            Spacer(Modifier.height(12.dp))
            Box(
                Modifier
                    .fillMaxWidth()
                    .height(220.dp)
                    .clip(RoundedCornerShape(12.dp))
                    .background(c.bg),
                contentAlignment = Alignment.Center,
            ) {
                if (bitmap != null) {
                    androidx.compose.foundation.Image(
                        bitmap = bitmap.asImageBitmap(),
                        contentDescription = if (tab == 0) "微信收款码" else "支付宝收款码",
                        contentScale = ContentScale.Fit,
                        modifier = Modifier.fillMaxSize().padding(8.dp),
                    )
                } else {
                    Text("收款码加载失败", fontSize = 12.sp, color = c.inkSoft)
                }
            }
            Text(tip, fontSize = 12.sp, color = c.inkSoft, modifier = Modifier.padding(top = 8.dp))
            Spacer(Modifier.height(14.dp))
            if (!donated) {
                Box(
                    Modifier
                        .fillMaxWidth()
                        .height(46.dp)
                        .clip(RoundedCornerShape(XmDimens.fieldRadius))
                        .background(c.accent)
                        .clickable { confirming = true },
                    contentAlignment = Alignment.Center,
                ) {
                    Text("我请了", fontSize = 15.sp, fontWeight = FontWeight.SemiBold, color = Color.White)
                }
                Spacer(Modifier.height(8.dp))
            }
            Box(
                Modifier
                    .fillMaxWidth()
                    .height(44.dp)
                    .clip(RoundedCornerShape(XmDimens.fieldRadius))
                    .background(c.bubbleMe)
                    .clickable(onClick = onClose),
                contentAlignment = Alignment.Center,
            ) {
                Text("以后再说", fontSize = 14.sp, color = c.ink)
            }
        }
    }

    if (confirming) {
        Dialog(onDismissRequest = { confirming = false }) {
            Column(
                Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(18.dp))
                    .background(c.card)
                    .padding(18.dp),
            ) {
                Text("确认打赏", fontSize = 16.sp, fontWeight = FontWeight.SemiBold, color = c.ink)
                Text(
                    "App 收不到支付平台的通知，没法自动核对是否到账。",
                    fontSize = 12.sp,
                    lineHeight = 18.sp,
                    color = c.inkSoft,
                    modifier = Modifier.padding(top = 8.dp),
                )
                Text(
                    "打赏只是心意，不影响任何功能。",
                    fontSize = 11.sp,
                    color = c.inkSoft.copy(alpha = 0.7f),
                    modifier = Modifier.padding(top = 4.dp),
                )
                Row(Modifier.fillMaxWidth().padding(top = 14.dp), horizontalArrangement = Arrangement.End) {
                    XmPillButton("还没付", onClick = { confirming = false })
                    Spacer(Modifier.width(10.dp))
                    XmPillButton("付过了", onClick = {
                        XmHaptics.done(context)
                        confirming = false
                        onDonate()
                    })
                }
            }
        }
    }
}


/** 会话信息（会话级）：权限 / 上下文用量 / Token 用量 / 统计；不做模型切换、不加「添加」。 */
@Composable
fun SessionInfoSheet(state: AppState, onClose: () -> Unit) {
    androidx.compose.runtime.LaunchedEffect(Unit) { state.loadSessionUsage() }
    val c = LocalXmColors.current
    val shape = RoundedCornerShape(20.dp)
    var showPermission by remember { mutableStateOf(false) }
    var visible by remember { mutableStateOf(false) }
    LaunchedEffect(Unit) { visible = true }
    val closeAnimated = {
        visible = false
        onClose()
    }
    val sheetOffset = remember { androidx.compose.animation.core.Animatable(0f) }
    val dragScope = rememberCoroutineScope()
    val sheetContext = androidx.compose.ui.platform.LocalContext.current
    val screenHeightDp = androidx.compose.ui.platform.LocalConfiguration.current.screenHeightDp
    val sheetDensity = androidx.compose.ui.platform.LocalDensity.current
    val dragThreshold = (screenHeightDp * 0.25f).dp
    androidx.compose.animation.AnimatedVisibility(
        visible = visible,
        enter = androidx.compose.animation.fadeIn(androidx.compose.animation.core.tween(180)),
        exit = androidx.compose.animation.fadeOut(androidx.compose.animation.core.tween(140)),
    ) {
    Box(Modifier.fillMaxSize()) {
        Box(
            Modifier
                .fillMaxSize()
                .background(Color(0x33282418))
                .clickable(
                    indication = null,
                    interactionSource = remember { MutableInteractionSource() },
                ) { closeAnimated() },
        )
        Column(
            Modifier
                .align(Alignment.BottomCenter)
                .offset { androidx.compose.ui.unit.IntOffset(0, sheetOffset.value.roundToInt()) }
                .draggable(
                    orientation = androidx.compose.foundation.gestures.Orientation.Vertical,
                    state = androidx.compose.foundation.gestures.rememberDraggableState { delta ->
                        dragScope.launch {
                            sheetOffset.snapTo((sheetOffset.value + delta).coerceAtLeast(0f))
                        }
                    },
                    onDragStopped = { velocity ->
                        val thresholdPx = with(sheetDensity) { dragThreshold.toPx() }
                        if (sheetOffset.value > thresholdPx || velocity > 800f) {
                            XmHaptics.toggle(sheetContext)
                            closeAnimated()
                        } else {
                            dragScope.launch { sheetOffset.animateTo(0f) }
                        }
                    },
                )
                .navigationBarsPadding()
                .padding(start = 10.dp, end = 10.dp, bottom = 10.dp)
                .fillMaxWidth()
                .shadow(18.dp, shape, ambientColor = c.shadow, spotColor = c.shadow)
                .clip(shape)
                .background(c.card)
                .clickable(
                    indication = null,
                    interactionSource = remember { MutableInteractionSource() },
                ) { }
                .padding(horizontal = 16.dp, vertical = 14.dp),
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("会话信息", fontSize = XmType.title, fontWeight = FontWeight.SemiBold, color = c.ink, modifier = Modifier.weight(1f))
                Text("会话级", fontSize = XmType.caption, color = c.inkSoft)
            }
            Spacer(Modifier.height(6.dp))
            CmdRow("权限", "现在：" + state.permission.label, "会话级") {
                showPermission = !showPermission
            }
            if (showPermission) {
                XmPermission.entries.forEach { permission ->
                    Row(
                        Modifier
                            .fillMaxWidth()
                            .clickable { state.choosePermission(permission) }
                            .padding(start = 14.dp, end = 6.dp, top = 4.dp, bottom = 4.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Box(
                            Modifier
                                .size(14.dp)
                                .clip(CircleShape)
                                .border(
                                    if (state.permission == permission) 1.5.dp else 1.dp,
                                    if (state.permission == permission) c.accent else c.line,
                                    CircleShape,
                                ),
                            contentAlignment = Alignment.Center,
                        ) {
                            if (state.permission == permission) {
                                Box(Modifier.size(7.dp).clip(CircleShape).background(c.accent))
                            }
                        }
                        Spacer(Modifier.width(10.dp))
                        Text(permission.label, fontSize = 13.sp, color = c.ink)
                        Spacer(Modifier.width(8.dp))
                        Text(permission.note, fontSize = 10.sp, color = c.inkSoft, maxLines = 1)
                    }
                }
            }
            CmdRow("上下文用量", state.usageContext, null) { }
            CmdRow("Token 用量", state.usageTokens, null) { }
            CmdRow("统计", state.usageStats, null) { }
            CmdRow("分叉当前会话", "旧的不动", null) {
                state.forkCurrentSession()
                onClose()
            }
            Spacer(Modifier.height(4.dp))
            Box(
                Modifier
                    .fillMaxWidth()
                    .height(46.dp)
                    .clip(RoundedCornerShape(XmDimens.fieldRadius))
                    .background(c.bubbleMe)
                    .clickable(onClick = onClose),
                contentAlignment = Alignment.Center,
            ) {
                Text("收起", fontSize = 14.sp, color = c.ink)
            }
        }
    }
    }
}


/** 工具卡 / 思考卡：统一尺寸与样式（与网页原型一致），只靠图标和底色区分类型。 */
@Composable
private fun ChatInfoCard(msg: Msg) {
    val c = LocalXmColors.current
    val isTool = msg.kind == "tool"
    val shape = RoundedCornerShape(12.dp)
    Column(
        Modifier
            .widthIn(max = 340.dp)
            .defaultMinSize(minHeight = 32.dp)
            .clip(shape)
            .background(c.accentSoft)
            .border(1.dp, c.line, shape)
            .padding(horizontal = 12.dp, vertical = 7.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            LineIcon(
                if (isTool) XmIcon.Terminal else XmIcon.Sparkle,
                if (isTool) c.iconFg else c.accent,
                size = 15.dp,
                stroke = 1.8.dp,
            )
            Spacer(Modifier.width(6.dp))
            Text(
                if (isTool) msg.text else "思考",
                fontSize = 11.5.sp,
                color = c.pillFg,
            )
            Spacer(Modifier.weight(1f))
            Text(msg.time, fontSize = 9.sp, color = c.pillFg.copy(alpha = 0.65f))
        }
        if (msg.detail.isNotBlank() || !isTool) {
            Text(
                if (isTool) msg.detail else msg.text,
                fontSize = 12.sp,
                lineHeight = 17.sp,
                color = c.inkSoft,
                maxLines = 5,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.padding(top = 4.dp),
            )
        }
    }
}


/** 「自己醒」系统卡片：默认折叠成单行 pill，点开显示完整状态行，再点收起（状态按消息 id 保存）。 */
@Composable
private fun WakePill(msg: Msg) {
    val c = LocalXmColors.current
    var expanded by rememberSaveable(msg.id) { mutableStateOf(false) }
    val shape = RoundedCornerShape(12.dp)
    Column(
        Modifier
            .fillMaxWidth()
            .clip(shape)
            .background(c.accentSoft)
            .border(1.dp, c.line, shape)
            .clickable { expanded = !expanded }
            .padding(horizontal = 12.dp, vertical = 7.dp),
    ) {
        Row(Modifier.fillMaxWidth().heightIn(min = 22.dp), verticalAlignment = Alignment.CenterVertically) {
            LineIcon(XmIcon.Sparkle, c.pillFg, size = 14.dp, stroke = 1.8.dp)
            Spacer(Modifier.width(6.dp))
            Text("自己醒", fontSize = 11.5.sp, color = c.pillFg)
            Spacer(Modifier.width(8.dp))
            Text(msg.time, fontSize = 9.sp, color = c.pillFg.copy(alpha = 0.7f))
            Spacer(Modifier.weight(1f))
            LineIcon(
                XmIcon.ChevronRight,
                c.pillFg.copy(alpha = 0.7f),
                size = 12.dp,
                stroke = 1.6.dp,
                modifier = Modifier.graphicsLayer { rotationZ = if (expanded) 90f else 0f },
            )
        }
        if (expanded) {
            Text(
                msg.text,
                fontSize = 11.5.sp,
                lineHeight = 17.sp,
                color = c.pillFg,
                modifier = Modifier.padding(top = 6.dp),
            )
        }
    }
}

/** 聊天列表展示项：一条普通消息，或一个聚合后的「思考和工具」过程组。 */
data class ChatItem(
    val key: Long,
    val message: Msg? = null,
    val group: List<Msg> = emptyList(),
    val isLastGroup: Boolean = false,
    val dateLabel: String? = null,
)

private fun chatDayLabel(epoch: Long): String {
    if (epoch <= 0L) return "更早"
    return java.text.SimpleDateFormat("M月d日", java.util.Locale.CHINA).format(java.util.Date(epoch))
}

private fun buildChatItems(messages: List<Msg>): List<ChatItem> {
    val items = mutableListOf<ChatItem>()
    var lastDay = ""
    var index = 0
    while (index < messages.size) {
        val msg = messages[index]
        if (msg.kind == "reasoning" || msg.kind == "tool") {
            val group = mutableListOf<Msg>()
            while (index < messages.size && (messages[index].kind == "reasoning" || messages[index].kind == "tool")) {
                group.add(messages[index])
                index++
            }
            val day = chatDayLabel(group.first().epoch)
            items.add(ChatItem(key = group.first().id, group = group, dateLabel = if (day != lastDay) day else null))
            lastDay = day
            // 标记最后一个组（用于「进行中」状态）
            if (index >= messages.size) {
                items[items.lastIndex] = items.last().copy(isLastGroup = true)
            }
        } else {
            val day = chatDayLabel(msg.epoch)
            items.add(ChatItem(key = msg.id, message = msg, dateLabel = if (day != lastDay) day else null))
            lastDay = day
            index++
        }
    }
    return items
}

/** 过程组：一条折叠条（思考和工具 · N 次思考 · N 个工具 · 已完成/进行中），展开后是内部统一卡片。 */
@Composable
private fun ProcessGroupCard(
    group: List<Msg>,
    expanded: Boolean,
    running: Boolean,
    onToggle: () -> Unit,
) {
    val c = LocalXmColors.current
    val shape = RoundedCornerShape(12.dp)
    val thinkingCount = group.count { it.kind == "reasoning" }
    val toolCount = group.count { it.kind == "tool" }
    Column(
        Modifier
            .fillMaxWidth()
            .clip(shape)
            .background(c.accentSoft)
            .border(1.dp, c.line, shape)
            .clickable(onClick = onToggle)
            .padding(horizontal = 12.dp, vertical = 7.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(
                "思考 " + thinkingCount + " · 工具 " + toolCount + (if (running) " · 进行中" else ""),
                fontSize = 11.5.sp,
                color = c.pillFg,
            )
            Spacer(Modifier.weight(1f))
            LineIcon(
                XmIcon.ChevronRight,
                c.inkSoft.copy(alpha = 0.55f),
                size = 12.dp,
                stroke = 1.6.dp,
                modifier = Modifier.graphicsLayer { rotationZ = if (expanded) 90f else 0f },
            )
        }
        if (expanded) {
            Spacer(Modifier.height(2.dp))
            group.forEach { msg ->
                Box(Modifier.padding(vertical = 3.dp)) { ChatInfoCard(msg) }
            }
        }
    }
}


/** 引擎错误/系统提示：居中警示卡，不冒充她说话。 */
@Composable
private fun SystemNotice(msg: Msg) {
    val c = LocalXmColors.current
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.Center) {
        Text(
            mdAnnotated("· " + Sanitize.text(msg.text)),
            fontSize = 10.sp,
            lineHeight = 15.sp,
            color = c.inkSoft.copy(alpha = 0.55f),
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 2.dp),
            textAlign = TextAlign.Center,
        )
    }
}


/** 斜杠命令面板：命令列表（commands/list）+ 手输命令。 */
@Composable
fun SlashSheet(state: AppState, onClose: () -> Unit) {
    val c = LocalXmColors.current
    var manual by remember { mutableStateOf("") }
    val shape = RoundedCornerShape(20.dp)
    Box(Modifier.fillMaxSize()) {
        Box(
            Modifier
                .fillMaxSize()
                .background(Color(0x33282418))
                .clickable(
                    indication = null,
                    interactionSource = remember { MutableInteractionSource() },
                ) { onClose() },
        )
        Column(
            Modifier
                .align(Alignment.BottomCenter)
                .navigationBarsPadding()
                .padding(start = 10.dp, end = 10.dp, bottom = 10.dp)
                .fillMaxWidth()
                .shadow(18.dp, shape, ambientColor = c.shadow, spotColor = c.shadow)
                .clip(shape)
                .background(c.card)
                .clickable(
                    indication = null,
                    interactionSource = remember { MutableInteractionSource() },
                ) { }
                .padding(horizontal = 16.dp, vertical = 14.dp),
        ) {
            Text("斜杠命令", fontSize = XmType.title, fontWeight = FontWeight.SemiBold, color = c.ink)
            Text("从 commands/list 读到的命令，点一个执行；也可以自己输 /xxx", fontSize = 11.sp, color = c.inkSoft, modifier = Modifier.padding(top = 2.dp))
            Spacer(Modifier.height(8.dp))
            if (state.slashCommands.isEmpty()) {
                Text("没读到命令（引擎没就绪？）", fontSize = 12.sp, color = c.inkSoft)
            } else {
                state.slashCommands.forEach { (name, description) ->
                    Row(
                        Modifier
                            .fillMaxWidth()
                            .clickable {
                                onClose()
                                state.runSlashCommand("/" + name)
                            }
                            .padding(vertical = 9.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text("/" + name, fontSize = 13.sp, color = c.ink, modifier = Modifier.weight(1f))
                        Text(description.take(24), fontSize = 10.sp, color = c.inkSoft)
                    }
                }
            }
            Spacer(Modifier.height(8.dp))
            XmTextField(manual, { manual = it }, "手动输入 /plan、/compact …", singleLine = true)
            Spacer(Modifier.height(8.dp))
            Box(
                Modifier
                    .fillMaxWidth()
                    .height(44.dp)
                    .clip(RoundedCornerShape(XmDimens.fieldRadius))
                    .background(c.accent)
                    .clickable {
                        val command = manual.trim()
                        onClose()
                        if (command.isNotBlank()) state.runSlashCommand(if (command.startsWith("/")) command else "/" + command)
                    },
                contentAlignment = Alignment.Center,
            ) {
                Text("执行", fontSize = 14.sp, color = Color.White)
            }
        }
    }
}


/** 模型描述中文化：常见英文描述给中文；未知英文说明明确标注（不冒充翻译）。 */
fun zhModelDescription(description: String): String {
    val d = description.trim()
    if (d.isBlank()) return ""
    return when {
        d.contains("Stronger", true) || d.contains("agentic", true) -> "更强，适合复杂任务，花费更高"
        d.contains("faster", true) || d.contains("quick", true) -> "更快，适合日常对话"
        d.contains("vision", true) || d.contains("image", true) -> "支持看图（vision）"
        d.any { it.code in 0x4E00..0x9FFF } -> d
        else -> "（英文说明，暂未翻译）"
    }
}
