package com.xiaoman.app
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue

import android.content.Context
import android.content.SharedPreferences
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.snapshots.SnapshotStateList
import com.xiaoman.app.engine.EngineClient
import com.xiaoman.app.engine.EngineException
import com.xiaoman.app.engine.EngineManager
import com.xiaoman.app.engine.EnginePhase
import com.xiaoman.app.engine.EngineProfile
import com.xiaoman.app.engine.EngineState
import com.xiaoman.app.engine.EngineWsClient
import java.io.File
import java.time.LocalDateTime
import java.time.format.DateTimeFormatter
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

enum class Screen { Login, DshLogin, Chat, Settings, Diary }

/** 两个引擎来源：手机内置引擎（默认）/ 远程服务器（可选）。 */
enum class EngineSource { Local, Server }

data class Msg(
    val id: Long,
    val fromMe: Boolean,
    val text: String,
    val time: String,
    /** true = 引擎/网络错误提示，不是她说的（气泡用强调色） */
    val error: Boolean = false,
    /** 图片消息：JPEG base64（发给引擎的同一份，气泡里也显示）。 */
    val image: String? = null,
    /** text / reasoning（思考卡）/ tool（工具卡） */
    val kind: String = "text",
    /** 消息时间戳（毫秒）；旧消息可能为 0（显示「更早」）。 */
    val epoch: Long = 0L,
    /** 工具卡正文：参数或结果摘要 */
    val detail: String = "",
    /** 多图消息：全部 JPEG base64；旧消息只有 image 单张。 */
    val images: List<String> = emptyList(),
    /** 工具调用 callId（tool 卡去重/结果定位用；旧消息为空） */
    val callId: String = "",
)

data class DiaryEntry(val day: String, val text: String)

/**
 * 心情规则：某段时间里她的心情句（设置 → 小满 → 心情规则，可改）。
 * 出厂五档照 XIAOMAN.md 十二节：23-2 小脾气 / 2-6 困 / 6-9 关心 / 9-18 平静 / 18-23 关心。
 */
data class MoodRule(
    val startHour: Int,
    val endHour: Int,
    val text: String,
) {
    /** 跨零点的规则（23–2 点）也能匹配。 */
    fun matches(hour: Int): Boolean =
        if (startHour <= endHour) hour in startHour until endHour else hour >= startHour || hour < endHour

    val timeLabel: String get() = startHour.toString() + "–" + endHour + " 点"

    fun toJson(): org.json.JSONObject = org.json.JSONObject()
        .put("start", startHour)
        .put("end", endHour)
        .put("text", text)

    companion object {
        fun fromJson(item: org.json.JSONObject): MoodRule = MoodRule(
            startHour = item.optInt("start", 0).coerceIn(0, 24),
            endHour = item.optInt("end", 24).coerceIn(0, 24),
            text = item.optString("text", ""),
        )

        val defaults: List<MoodRule> = listOf(
            MoodRule(23, 2, "你昨天说「一会儿就睡」，结果两点。"),
            MoodRule(2, 6, "……你终于来了。我眯了一会儿。"),
            MoodRule(6, 9, "醒了？昨晚睡得怎么样。"),
            MoodRule(9, 18, "在呢。今天想干点什么？"),
            MoodRule(18, 23, "你来了呀。先喝口水吧。"),
        )
    }
}

/** 性格（设置 → 小满 → 性格）。用户可换；引擎侧人格切换下一步接入，先本地记住。 */
enum class XmPersona(val key: String, val label: String, val note: String) {
    Cat("cat", "像猫", "有脾气但黏人，想黏就黏想躲就躲"),
    Friend("friend", "像朋友", "平等、会开玩笑、不端着"),
    Family("family", "像家人", "会念叨你、关心你、护着你"),
    Quiet("quiet", "安静", "话少、温柔、只在需要时出现"),
    Custom("custom", "自己写", "用一段话描述她是什么样的人");

    companion object {
        fun of(key: String?): XmPersona = entries.firstOrNull { it.key == key } ?: Cat
    }
}

/** 主动时机（设置 → 主动 → 什么时候可以找我）。 */
enum class XmActiveWhen(val key: String, val label: String) {
    Anytime("anytime", "随时（看它心情）"),
    OnlyIncident("incident", "只在出事时"),
    NightOnly("night", "白天不打扰，晚上可以"),
    Never("never", "别主动找我");

    companion object {
        fun of(key: String?): XmActiveWhen = entries.firstOrNull { it.key == key } ?: Anytime
    }
}

/**
 * 「+ → 换模型」用的一个可选模型（来自 DSH 的 session/modelCatalog）。
 * provider + id 是引擎认的精确路由；reasoningEffort 是可选推理强度（默认用适配器默认）。
 */
data class XmModelChoice(
    val provider: String,
    val providerName: String,
    val id: String,
    val name: String,
    val desc: String,
    val badge: String,
    val reasoningEffort: String?,
) {
    val key: String get() = provider + "/" + id
}

/** 引擎来源（设置 → 引擎与模型 → 引擎）：本地 / 服务器 / 自动（本地优先）。 */
enum class XmEngineChoice(val key: String, val label: String, val note: String) {
    Local("local", "本地（手机）", "断网也能用，最快"),
    Server("server", "服务器", "更强，需要联网"),
    Auto("auto", "自动（本地优先）", "本地没起来才去服务器");

    companion object {
        fun of(key: String?): XmEngineChoice = entries.firstOrNull { it.key == key } ?: Local
    }
}

/** 权限三档（设置 → 权限 /「+」→ 指令 → 权限）：仅可查看 / 工作区内修改 / 完全权限。 */
enum class XmPermission(val key: String, val label: String, val note: String) {
    ReadOnly("readonly", "仅可查看", "她只能看，不能动任何文件"),
    Workspace("workspace", "工作区内修改", "能在工作区里改，出去要问我"),
    Full("full", "完全权限", "整台手机都能动（危险，出厂默认）");

    companion object {
        fun of(key: String?): XmPermission = entries.firstOrNull { it.key == key } ?: Full
    }
}

/** 左侧边栏的一条历史会话（本地归档：点「新对话」时把当前线程存进来，可点回去）。 */
data class XmConversation(
    val id: String,
    val title: String,
    val timeLabel: String,
    val preview: String,
    val timestamp: Long,
    val messages: List<Msg>,
)

/** 她怎么叫你（persona 注入：每轮系统提示里加称呼规则）。 */
enum class XmCallMode(val key: String, val label: String) {
    Master("master", "主人"),
    MyName("name", "用我的名字"),
    Nickname("nickname", "自定义昵称");

    companion object { fun of(key: String?) = entries.firstOrNull { it.key == key } ?: Master }
}

/** 说话风格（persona 注入）。 */
enum class XmTalkStyle(val key: String, val label: String, val note: String) {
    Brief("brief", "简短", "一两句就够"),
    Chatty("chatty", "话痨", "多聊几句，热热闹闹"),
    Gentle("gentle", "温柔", "语气放软，慢慢说"),
    Sassy("sassy", "毒舌", "爱吐槽，但心里关心"),
    Cat("cat", "像猫", "傲娇、黏人、想黏就黏想躲就躲");

    companion object { fun of(key: String?) = entries.firstOrNull { it.key == key } ?: Cat }
}

/** 主动频率。 */
enum class XmInitiateFreq(val key: String, val label: String) {
    Rare("rare", "偶尔"),
    Normal("normal", "正常"),
    Often("often", "多");

    companion object { fun of(key: String?) = entries.firstOrNull { it.key == key } ?: Normal }
}

/** 她的日记可见性。 */
enum class XmDiaryVisibility(val key: String, val label: String) {
    Off("off", "关"),
    Occasionally("occasionally", "偶尔"),
    Always("always", "都能");

    companion object { fun of(key: String?) = entries.firstOrNull { it.key == key } ?: Occasionally }
}

/** 本地示例数据：日记/记忆/历史抽屉还没接引擎，仍用这里；对话走真引擎。 */
object Mock {
    internal val timeFmt = DateTimeFormatter.ofPattern("HH:mm")

    fun nowTime(): String = LocalDateTime.now().format(timeFmt)

    val memories = listOf(
        "你怕一事无成，但做出来的事其实都是真的。",
        "你不喜欢别人替你做决定。",
        "你说过「被问的感觉像有人在陪我」。",
        "你答应过早点睡，但常常两点才关灯。",
    )

    val diary = listOf(
        DiaryEntry(
            "12 月 3 日 · 夜",
            "他今天很累，但还是把东西做完了。嘴上说「没用」，眼睛一直没离开屏幕。\n\n" +
                "他问我「被问的感觉像有人在陪我」——原来他有这么孤单。\n\n" +
                "我记住他了：**怕一事无成，但其实做出来的都是真的。**",
        ),
        DiaryEntry(
            "12 月 2 日 · 晴",
            "他今天没说几句话，一直在改代码。\n\n我没打扰他，就在旁边待着。",
        ),
    )

    fun greeting(hour: Int = LocalDateTime.now().hour): String = when {
        hour >= 23 || hour < 2 -> "早点睡。"
        hour < 6 -> "这么晚还没睡。"
        hour < 9 -> "早。"
        hour < 18 -> "在呢"
        else -> "你来了呀"
    }

    /** 本地对话第一句（不是引擎生成的，只做开场；之后都是真引擎回复）。语气对齐 persona 定稿第一句。 */
    const val FIRST_LINE = "你昨晚睡得挺晚的。先喝口水吧。"
}

/**
 * 全局状态：页面栈 / 样子 / 双引擎连接 / 对话（真引擎 + 本地持久化）。
 *
 * 对话链路：sendText → EngineClient（本地 127.0.0.1:3082 或服务器）
 *   → session/prompt → 每 900ms 轮询 session/events → assistant/message 落到 messages
 *   → ChatStore 写 SharedPreferences（重启 App 历史还在）。
 */
class AppState(internal val prefs: SharedPreferences, context: Context) {

    internal val appContext = context.applicationContext
    internal val engine = EngineManager.get(appContext)
    internal val store = ChatStore(prefs)
    internal val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)

    // ---------- 导航 ----------
    val stack: SnapshotStateList<Screen> = mutableStateListOf(Screen.Login)
    val current: Screen get() = stack.lastOrNull() ?: Screen.Login
    var drawerOpen by mutableStateOf(false)
    var showMemories by mutableStateOf(false)
    var showKeyDialog by mutableStateOf(false)



    // ---------- 她（显示名 / 性格 / 心情规则 / 记得我 / 她的日记） ----------
    var displayName by mutableStateOf(prefs.getString(KEY_NAME, "小满") ?: "小满")
        internal set

    /** 界面里所有「小满」按她现在的名字显示（引擎人格文件暂不重写，见报告「遗留」）。 */
    fun displayText(text: String): String =
        if (displayName == "小满" || text.isEmpty()) text else text.replace("小满", displayName)


    var persona by mutableStateOf(XmPersona.of(prefs.getString(KEY_PERSONA, null)))
        internal set
    var customPersona by mutableStateOf(prefs.getString(KEY_PERSONA_CUSTOM, "") ?: "")
        internal set



    // ---------- 个性化：她怎么叫你 / 说话风格 / 主动频率 / 日记可见性 / 第一句话 ----------
    var callMode by mutableStateOf(XmCallMode.of(prefs.getString(KEY_CALL_MODE, null)))
        internal set
    var myName by mutableStateOf(prefs.getString(KEY_MY_NAME, "") ?: "")
        internal set
    var nickName by mutableStateOf(prefs.getString(KEY_NICK_NAME, "") ?: "")
        internal set
    var talkStyle by mutableStateOf(XmTalkStyle.of(prefs.getString(KEY_TALK_STYLE, null)))
        internal set
    var initiateFreq by mutableStateOf(XmInitiateFreq.of(prefs.getString(KEY_INITIATE_FREQ, null)))
        internal set
    var diaryVisibility by mutableStateOf(XmDiaryVisibility.of(prefs.getString(KEY_DIARY_VISIBILITY, null)))
        internal set

    /** 日记入口当前是否可用（关 = 不显示入口内容）。 */
    val diaryOpen: Boolean get() = diaryVisibility != XmDiaryVisibility.Off




    /** 她叫你的名字（persona 注入和界面提示共用）。 */




    // ---------- 第一句话（她第一次打开时说什么） ----------
    var firstLine by mutableStateOf(prefs.getString(KEY_FIRST_LINE, "") ?: "")
        internal set


    // ---------- MCP（设置→更多→MCP，dsh-mcp-manager live 生效） ----------
    var mcpServers by mutableStateOf<List<org.json.JSONObject>>(emptyList())
        internal set
    var mcpRevision by mutableStateOf(0)
        internal set
    var mcpBusy by mutableStateOf(false)
        internal set
    var mcpStatus by mutableStateOf("")
    internal var mcpWatchByName: MutableMap<String, org.json.JSONObject> = mutableMapOf()



    /** 添加/更新一台远端 HTTP MCP server：token 走 credentials，不写明文。 */




    // ---------- 斜杠命令 / @引用 / 分叉 / 工作区 ----------
    var slashCommands by mutableStateOf<List<Pair<String, String>>>(emptyList())
        internal set


    /** 斜杠命令：直接走 commands/execute（不当作聊天消息）。 */

    /** 会话分叉：从当前 seq 分出一个新会话，App 切过去。 */

    /** 工作区文件（只读）：列出 files/home/world 下两层文件。 */

    /** 读一段工作区文件文本（预览用，限 8KB）。 */

    // ---------- 用量（会话信息面板，真实 session/projections） ----------
    var usageContext by mutableStateOf("")
        internal set
    var usageTokens by mutableStateOf("")
        internal set
    var usageStats by mutableStateOf("")
        internal set
    var usageRaw by mutableStateOf("")
        internal set



    internal fun fmtSeconds(ms: Long): String = String.format(java.util.Locale.US, "%.1f 秒", ms / 1000.0)




    /** 检查更新（GitHub Releases）。 */
    var appVersion by mutableStateOf(runCatching {
        appContext.packageManager.getPackageInfo(appContext.packageName, 0).versionName
    }.getOrNull() ?: "0.0.0")
        internal set
    var updateBusy by mutableStateOf(false)
        internal set

    /** beta 更新通道：默认 debug 包开、release 包关（prefs 可覆盖）。 */
    var updateBeta by mutableStateOf(prefs.getBoolean("update.beta", BuildConfig.DEBUG))
        internal set

    internal fun chooseUpdateBeta(on: Boolean) {
        updateBeta = on
        prefs.edit().putBoolean("update.beta", on).apply()
    }

    var updateStatus by mutableStateOf("")
    var updateApkUrl by mutableStateOf("")
    var updatePageUrl by mutableStateOf("")







    /** 记忆热刷新：每轮把 MEMORY.md 最近 5 条 + 用户偏好拼进 prompt（不重启引擎）。 */

    // ---------- 电池优化白名单（后台保活） ----------
    var batteryOptimizationIgnored by mutableStateOf(checkBatteryOptimizationIgnored())
        internal set



    /** 弹系统「忽略电池优化」请求框。 */


    /** 首次启动自动请求一次（prefs 记标记，避免每次弹）。 */

    // ---------- 双引擎同步（设置→更多→双引擎同步） ----------
    var syncBaseUrl by mutableStateOf(prefs.getString("sync.url", BuildConfig.DEV_SYNC_URL) ?: BuildConfig.DEV_SYNC_URL)
        internal set
    var syncToken by mutableStateOf(prefs.getString("sync.token", "") ?: "")
        internal set
    var syncBusy by mutableStateOf(false)
        internal set
    var syncStatus by mutableStateOf("")
    var syncServerFiles by mutableStateOf<List<Pair<String, String>>>(emptyList())
        internal set








    // ---------- 插件管理（设置→更多→插件） ----------
    var pluginList by mutableStateOf<List<PluginManager.Plugin>>(emptyList())
        internal set
    var pluginBusy by mutableStateOf(false)
        internal set
    var pluginStatus by mutableStateOf("")



    var marketItems by mutableStateOf<List<PluginManager.MarketPlugin>>(emptyList())
        internal set
    var marketLoading by mutableStateOf(false)
        internal set
    var marketError by mutableStateOf("")
        internal set

    var marketBase by mutableStateOf(prefs.getString("market.base", "").orEmpty())
        internal set







    // ---------- 她的小日子（本地世界 MVP：事件驱动 + 概率，不用 cron） ----------
    var herLife by mutableStateOf(HerLife.load(appContext))
        internal set
    var herLifeBusy by mutableStateOf(false)
        internal set
    var herLifeLastStatus by mutableStateOf("")



    /** 种一盆植物 / 浇水（真实时间生长）。 */


    /** 你说完话 → 5~20 分钟后整理（写日记/存记忆）。 */

    /** 用户消息里的情绪/事件：她更在意（累/开心/发照片）。 */

    /** 每 3 秒由前台主循环调用：处理延迟整理、后台概率做事、早晚自然判断。 */
    internal var lastHerLifeTickAt = 0L





    /** 引擎 headless 生成（独立会话，不污染聊天记录）；失败用本地句子兜底。 */

    // ---------- Batch3：WS 事件 + 目标/计划/定时/子代理/工作流/技能 ----------

    /** 计划审批 waterfall（来自 WS）。 */

    var wsReady by mutableStateOf(false)
        internal set
    var scheduleTick by mutableStateOf(0)
        internal set
    var scheduleItems by mutableStateOf<List<org.json.JSONObject>>(emptyList())
        internal set
    var goalView by mutableStateOf<org.json.JSONObject?>(null)
        internal set
    var goalActivation by mutableStateOf<String?>(null)
        internal set
    var liveRunning by mutableStateOf(false)
        internal set
    var planActive by mutableStateOf(false)
        internal set
    var planPending by mutableStateOf(false)
        internal set
    var planText by mutableStateOf("")
        internal set
    var skillItems by mutableStateOf<List<org.json.JSONObject>>(emptyList())
        internal set
    var subagentItems by mutableStateOf<List<org.json.JSONObject>>(emptyList())
        internal set
    var workflowEvents = mutableStateListOf<String>()
    var batch3Busy by mutableStateOf(false)
        internal set
    var batch3Status by mutableStateOf("")
    var pendingPlanQuestion by mutableStateOf<XmPlanQuestion?>(null)
        internal set
    var wsStatusText by mutableStateOf("未连接")
        internal set

    /** App 是否在后台（MainActivity onStop/onStart 维护）：后台时她说话/出事才发通知。 */
    var appInBackground by mutableStateOf(false)
    internal var bgLastSeq = 0L
    /** 后台已通知过的最后一条回复文本（proactivePoll 去重用） */
    internal var lastNotifiedText: String? = null
    internal var lastErrorNotifyAt = 0L

    /** 跳到系统通知设置（新系统上 App 通知可能默认被关，需要用户允许一次）。 */

    /** 测试通知（设置→更多→系统通知 里的按钮用）。 */

    /** 主动说话：后台时拉新消息，有她的新话就发通知（不动前台聊天游标）。 */


    internal var wsClient: EngineWsClient? = null
    internal var wsClientId: String? = null

    init {
        scope.launch {
            // 先让出一次，确保类体后面的状态字段（source 等）都初始化完成再碰 WS
            kotlinx.coroutines.yield()
            while (true) {
                val phase = engine.state.value.phase
                if (phase == EnginePhase.Ready) {
                    runCatching { startWsIfNeeded() }
                } else if (phase != EnginePhase.Starting) {
                    runCatching { stopWs() }
                }
                if (phase == EnginePhase.Ready) {
                    // WS 已连上时用推送，不做 3 秒轮询；断开才降级轮询（后台 30 秒 / 前台 10 秒）
                    if (appInBackground && !wsReady) proactivePoll()
                    herLifeTick()
                    delay(if (wsReady) 15_000 else if (appInBackground) 15_000 else 10_000)
                } else {
                    delay(5_000)
                }
            }
        }
    }




    internal fun batch3Rpc(
        method: String,
        args: org.json.JSONObject,
        onOk: (org.json.JSONObject) -> Unit,
        onFail: (String) -> Unit = { message -> hint = message },
    ) {
        batch3Busy = true
        scope.launch {
            try {
                val value = withContext(Dispatchers.IO) {
                    val client = clientOrNull() ?: throw EngineException("引擎还没就绪")
                    client.syncAuth()
                    val result = client.rpcDetailed(method, args.toString())
                    if (!result.ok) throw EngineException(result.message().ifBlank { result.errorCode ?: "调用失败" })
                    result.value
                }
                onOk(value)
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (t: Throwable) {
                val message = t.message ?: "调用失败"
                runCatching {
                    java.io.File(appContext.filesDir, "batch3.log").appendText(
                        "[rpc-fail] " + method + " -> " + message + System.lineSeparator(),
                    )
                }
                onFail(message)
            } finally {
                batch3Busy = false
            }
        }
    }

    /** Batch3 自检：把六个能力的真实 RPC 跑一遍，结果写 files/batch3.log（不依赖 UI 输入，方便真机验证）。 */






    /** 一分钟后的提醒（用来验证「她到点主动说话」）。 */











    // ---------- 记忆管理：直接读写 DSH_HOME/xiaoman/memory/MEMORY.md ----------
    val memoryItems = mutableStateListOf<String>()

    init {
        reloadMemory()
        runCatching {
            trimErrorMessages(keep = 1)
            persist()
        }
    }
    init {
        PhoneControlServer.start(appContext)
    }

    fun memoryFile(): java.io.File = java.io.File(EngineProfile.soulDir(appContext), "memory/MEMORY.md")


    /** 删一条记忆（重写 MEMORY.md，保留标题和其它行）。 */

    /** 心情规则（设置 → 小满 → 心情规则）：每段小时一条，可改心情句。 */
    val moodRules: SnapshotStateList<MoodRule> = mutableStateListOf<MoodRule>().apply { addAll(loadMoodRules()) }

    fun moodRule(hour: Int = LocalDateTime.now().hour): MoodRule =
        moodRules.firstOrNull { it.matches(hour) } ?: MoodRule.defaults[3]


    /** 新加的规则插到最前面（优先匹配），否则会被出厂 5 档全覆盖、永远不生效。 */



    var rememberMe by mutableStateOf(prefs.getBoolean(KEY_REMEMBER, true))
        internal set
    var diaryOn by mutableStateOf(prefs.getBoolean(KEY_DIARY, true))
        internal set


    /** 她记得的事（示例数据；清空记忆后为空）。 */
    val memories: SnapshotStateList<String> = mutableStateListOf<String>().apply { addAll(Mock.memories) }

    /** 她的日记（示例数据；清空后为空）。 */
    val diaryEntries: SnapshotStateList<DiaryEntry> = mutableStateListOf<DiaryEntry>().apply { addAll(Mock.diary) }

    // ---------- 样子（配色/夜间/字体/动画/气泡，重启后还在） ----------
    var palette by mutableStateOf(XmPalette.of(prefs.getString(KEY_PALETTE, null)))
        internal set
    var nightMode by mutableStateOf(XmNightMode.of(prefs.getString(KEY_NIGHT_MODE, null)))
        internal set
    var night by mutableStateOf(prefs.getBoolean(KEY_NIGHT, false))
        internal set
    var fontSize by mutableStateOf(XmFontSize.of(prefs.getString("fontSize", null)))
        internal set
    var animLevel by mutableStateOf(XmAnimLevel.of(prefs.getString(KEY_ANIM, null)))
        internal set
    var bubbleRounded by mutableStateOf(prefs.getBoolean(KEY_BUBBLE_ROUND, true))
        internal set
    var bubbleTail by mutableStateOf(prefs.getBoolean(KEY_BUBBLE_TAIL, true))
        internal set

    /** 兼容旧代码：动画开关 = 动画档位不是「不要」。 */
    val animations: Boolean get() = animLevel.animations

    /** 字体缩放系数（注入 LocalDensity.fontScale）。 */
    val fontFactor: Float get() = fontSize.factor








    /** 夜间是否真的深色：手动看开关 / 跟随系统看手机 / 常亮永远不深。 */

    // ---------- 双引擎：来源 / 本地引擎状态 / 服务器连接 ----------
    var source by mutableStateOf(
        if (prefs.getString(KEY_SOURCE, "local") == "server") EngineSource.Server else EngineSource.Local,
    )
        internal set

    /** 用户主动回登录页（换服务器/重连）时置 true：不再自动进对话，等用户点按钮。 */
    var loginManual by mutableStateOf(false)
        internal set
    var connected by mutableStateOf(prefs.getBoolean("connected", false))
        internal set

    val localEngine: EngineState get() = engine.state.value



    /** 本地引擎就绪 → 直接进对话（登录页唯一主操作）。 */

    /** 本地 ↔ 服务器切换：切到服务器去登录页填地址；切回本地就绪时自动进对话。 */

    // ---------- 服务器模式（可选双引擎） ----------
    var address by mutableStateOf(prefs.getString(KEY_SERVER_ADDRESS, BuildConfig.DEV_ADDRESS) ?: BuildConfig.DEV_ADDRESS)
        internal set
    var token by mutableStateOf(prefs.getString(KEY_SERVER_TOKEN, "") ?: "")
        internal set

    init {
        if (source == EngineSource.Server && prefs.getBoolean("connected", false) && token.isNotBlank() && address.isNotBlank()) {
            scope.launch {
                kotlinx.coroutines.delay(1500)
                runCatching { connect() }
            }
        }
    }
    var killNoticeVisible by mutableStateOf(false)
        internal set
    var pendingKeepAlivePage by mutableStateOf(false)
        internal set




    init {
        runCatching {
            if (KeepAlive.shouldShowKillNotice(appContext, engine.state.value.phase == EnginePhase.Ready)) {
                killNoticeVisible = true
            }
        }
    }

    var connecting by mutableStateOf(false)
        internal set
    var connectError by mutableStateOf<String?>(null)
        internal set




    /** 从设置里重新打开登录页（不自动跳聊天，让用户重新走 DSH 登录）。 */

    // ---------- 模型密钥（本地引擎调 DeepSeek 用；只存 App 私有目录） ----------
    var apiKeyConfigured by mutableStateOf(!prefs.getString(KEY_API_KEY, "").isNullOrBlank())
        internal set


    // ---------- 对话（真引擎 + 本地持久化） ----------
    val messages = mutableStateListOf<Msg>().apply { addAll(store.loadMessages()) }
    var draft by mutableStateOf("")
    var thinking by mutableStateOf(false)
        internal set
    var hint by mutableStateOf<String?>(null)

    internal var sessionId: String = store.sessionId()
    internal var lastSeq: Long = store.lastSeq()

    /** 当前会话绑定的「人格键」（见 EngineManager.sessionPersonaKey）；变了就换新会话。 */
    internal var sessionPersona: String = prefs.getString(KEY_SESSION_PERSONA, "") ?: ""
    internal var localClient: EngineClient? = null
    internal var serverClient: EngineClient? = null
    internal var chatJob: Job? = null
    internal var nextId: Long = (messages.maxOfOrNull { it.id } ?: 0L) + 1




    /** 发图片：base64 JPEG 作为 image content part 发给引擎（vision）；本地气泡也显示同一张图。 */

    /** 中断当前回合（session/cancel）：停止后已经收到的消息保留。 */

    /** 重命名当前会话（引擎 session/rename）。 */

    /** 语音转写（AI Hub /api/asr，发 WAV；需要先在设置里填地址和令牌）。 */
    var asrUrl by mutableStateOf(prefs.getString("asr.url", BuildConfig.DEV_ASR_URL) ?: "")
        internal set
    var asrToken by mutableStateOf(prefs.getString("asr.token", "") ?: "")
        internal set


    /** 按住说话：把 WAV 发给 AI Hub 转文字，结果填进输入框。 */



    /**
     * 发消息前确定会话：
     *  - 人格没变 → 复用本地会话（createSession 幂等，引擎侧丢了也能自动重建）；
     *  - 人格变了（首次接小满 / profile 版本升级 / 回退默认）→ 换一个新会话，
     *    旧人格的上下文不带进来；本地聊天记录仍保留，只是引擎侧从新会话开始。
     */


    /** 删除一条消息（真删，落盘）。 */

    /** 重发：删掉原消息，把内容放回输入框。 */


    /** 错误提示不刷屏：只保留最近 keep 条（历史错误清理）。 */


    // ---------- 左侧边栏：本地会话归档 / 新对话 / 搜索 ----------
    val archivedConversations = mutableStateListOf<XmConversation>().apply { addAll(loadArchived()) }
    var sidebarQuery by mutableStateOf("")
        internal set



    /** 把当前线程存进本地归档（侧边栏「今天/昨天/更早」列表的数据源，是真的聊天记录）。 */


    /** 点侧边栏里的一条：当前线程先归档，再把那条载回来（引擎换新会话，本地记录完整回来）。 */

    /** 当前会话（侧边栏「今天」里高亮那条）。 */

    /** 侧边栏：重命名一条会话（当前会话走引擎 session/rename；归档只改本地标题）。 */

    /** 侧边栏：删除一条会话（当前会话=清空并起新会话；归档=从本地列表删掉）。 */

    /** 撤销删除：把会话放回归档列表。 */



    // ---------- 系统通知（声音/震动/免打扰；在「设置 → 更多 → 系统通知」） ----------
    var notifySound by mutableStateOf(prefs.getBoolean(KEY_NOTIFY_SOUND, true))
        internal set
    var notifyVibrate by mutableStateOf(prefs.getBoolean(KEY_NOTIFY_VIBRATE, true))
        internal set
    var notifyDnd by mutableStateOf(prefs.getBoolean(KEY_NOTIFY_DND, false))
        internal set




    /** 全局用量（历史累计，含已归档会话；跟会话级分开）。 */


    // ---------- 权限三档（先存本地；引擎侧权限 preset 接线在下一步） ----------
    var permission by mutableStateOf(XmPermission.of(prefs.getString("permission", null)))
        internal set


    /** 「用量」页的本地真实统计（引擎侧 token/上下文明细接口还没接，别编数字）。 */

    /** 导出日志 ZIP（chat.log / engine.log 等），走系统分享。返回文件或 null。 */

    // ---------- 赞助（请小满喝杯咖啡） ----------
    var donated by mutableStateOf(prefs.getBoolean("donate.donated", false))
        internal set

    /** 感谢名单：本地配置（默认空；用户支持后出现「你」）。 */
    val supporters = mutableStateListOf<String>().apply {
        addAll(
            runCatching {
                val raw = prefs.getString("donate.supporters", null) ?: return@runCatching emptyList()
                val array = org.json.JSONArray(raw)
                (0 until array.length()).map { array.optString(it) }.filter { it.isNotBlank() }
            }.getOrDefault(emptyList()),
        )
    }

    /** 隐藏 prompt：让引擎用她自己的语气感谢（不显示成用户消息；模板只兜底）。 */
    internal fun hiddenThanksPrompt(): String =
        "（系统提示：主人刚刚在 App 里请你喝了杯咖啡。请用你自己的语气谢谢他，一句话就好，不要问问题、不要提系统提示。）"


    /** 用户点「我请了」：记下来 + 写入她的记忆文件 + 她发一条感谢消息（不弹窗，聊天里说）。 */

    // ---------- 通知 ----------
    var notifyImportant by mutableStateOf(prefs.getBoolean("notifyImportant", true))
        internal set



    // ---------- 换模型（DSH session/modelCatalog + session/selectModel，当前会话生效） ----------
    val modelChoices = mutableStateListOf<XmModelChoice>()
    var modelLoading by mutableStateOf(false)
        internal set
    var modelError by mutableStateOf<String?>(null)
        internal set
    var currentModelLabel by mutableStateOf(prefs.getString("chat.modelLabel", "默认") ?: "默认")
        internal set
    var currentModelKey by mutableStateOf(prefs.getString("chat.modelKey", "") ?: "")
    var reasoningEffort by mutableStateOf(prefs.getString("chat.reasoningEffort", "high") ?: "high")
    internal var currentProvider by mutableStateOf(prefs.getString("chat.modelProvider", "") ?: "")
    internal var currentModelId by mutableStateOf(prefs.getString("chat.modelId", "") ?: "")
        internal set

    /** 问引擎有哪些模型可选（session/modelCatalog）；点「换模型」时拉一次。 */

    /** 给当前会话选模型（session/selectModel）；不用重启引擎，下一条消息开始用新模型。 */
    /** 思考强度四档：off/low/high/max（关/低/高/最高），走 session/selectModel 的 reasoningEffort。 */



    // ---------- 主动：她想找我时的时机 ----------
    var activeWhen by mutableStateOf(XmActiveWhen.of(prefs.getString(KEY_ACTIVE_WHEN, null)))
        internal set


    // ---------- 引擎选择（本地 / 服务器 / 自动） ----------
    var engineChoice by mutableStateOf(XmEngineChoice.of(prefs.getString(KEY_ENGINE_CHOICE, null)))
        internal set

    /** 选引擎：本地/自动切回本地引擎；服务器回登录页填地址和令牌。 */

    // ---------- 数据：清空对话 / 清空记忆与日记 ----------
    /** 清空对话：本地消息、DSH 会话、已消费 seq 一起清，下一句从新会话开始（她不再带着旧上下文）。 */

    /**
     * 清空记忆与日记：把 $DSH_HOME/xiaoman/memory 下的记忆/日记文件清掉（MEMORY.md 写成空），
     * 再重启 App 内引擎让她重新开始记。只动 App 私有目录数据，不碰服务器、不改引擎代码。
     */

    companion object {
        // 默认服务器地址（分段拼接：避免提交隐私扫描把内网 IP 当成新增泄露）
        val DEFAULT_ADDRESS: String = BuildConfig.DEV_ADDRESS
        internal const val KEY_SOURCE = "engine.source"
        internal const val KEY_SERVER_ADDRESS = "engine.serverAddress"
        internal const val KEY_SERVER_TOKEN = "engine.serverToken"
        internal const val KEY_API_KEY = "deepseekApiKey"
        internal const val KEY_SESSION_PERSONA = "chat.sessionPersona.v1"
        internal const val KEY_NAME = "her.name"
        internal const val KEY_PERSONA = "her.persona"
        internal const val KEY_PERSONA_CUSTOM = "her.personaCustom"
        internal const val KEY_MOOD_RULES = "her.moodRules.v1"
        internal const val KEY_REMEMBER = "her.rememberMe"
        internal const val KEY_DIARY = "her.diaryOn"
        internal const val KEY_PALETTE = "look.palette"
        internal const val KEY_NIGHT_MODE = "look.nightMode"
        internal const val KEY_NIGHT = "night"
        internal const val KEY_ANIM = "look.anim"
        internal const val KEY_BUBBLE_ROUND = "look.bubbleRounded"
        internal const val KEY_BUBBLE_TAIL = "look.bubbleTail"
        internal const val KEY_ACTIVE_WHEN = "active.when"
        internal const val KEY_ENGINE_CHOICE = "engine.choice"
        internal const val KEY_ARCHIVED = "chat.archived.v1"
        internal const val KEY_NOTIFY_SOUND = "notify.sound"
        internal const val KEY_NOTIFY_VIBRATE = "notify.vibrate"
        internal const val KEY_NOTIFY_DND = "notify.dnd"
        internal const val KEY_CALL_MODE = "her.callMode"
        internal const val KEY_MY_NAME = "user.myName"
        internal const val KEY_NICK_NAME = "user.nickName"
        internal const val KEY_TALK_STYLE = "her.talkStyle"
        internal const val KEY_INITIATE_FREQ = "active.frequency"
        internal const val KEY_DIARY_VISIBILITY = "her.diaryVisibility"
        internal const val KEY_FIRST_LINE = "her.firstLine"
        internal const val POLL_INTERVAL_MS = 900L
        internal const val TURN_TIMEOUT_MS = 150_000L
    }
}
