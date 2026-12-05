package com.xiaoman.app

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

/** 引擎内置插件的中文名/一句话说明（清单里没有时兜底；未知 id 用「内置插件 · 原名」）。 */
private object BuiltinPlugins {
    private val map: Map<String, Pair<String, String>> = mapOf(
        "dsh-agent-preset" to ("人格预设" to "定义她的人格与说话方式"),
        "dsh-command-compact" to ("压缩命令" to "把长对话压缩成摘要"),
        "dsh-command-goal" to ("目标命令" to "创建/查看长期目标"),
        "dsh-compaction-basic" to ("基础压缩" to "上下文快满时自动压缩"),
        "dsh-compaction-tool-result-pruner" to ("工具结果裁剪" to "裁剪旧工具输出省上下文"),
        "dsh-persona" to ("人格" to "她的人格设定"),
        "dsh-plan-mode" to ("计划模式" to "先出计划再执行"),
        "dsh-skill-filesystem" to ("技能文件" to "从文件系统加载技能"),
        "dsh-time-context" to ("时间上下文" to "把当前时间告诉她"),
        "dsh-tool-bash" to ("命令执行" to "跑 shell 命令"),
        "dsh-tool-fs" to ("文件读写" to "读、写、编辑文件"),
        "dsh-tool-fs-search" to ("文件搜索" to "按内容/文件名搜索"),
        "dsh-tool-goal" to ("目标工具" to "推进长期目标"),
        "dsh-tool-jobs" to ("后台任务" to "起后台任务并查询"),
        "dsh-tool-schedule" to ("定时任务" to "到点提醒/执行"),
        "dsh-tool-skill" to ("技能加载" to "加载并使用技能"),
        "dsh-tool-subagent" to ("子代理" to "派小助手并行干活"),
        "dsh-tool-subagent-control" to ("子代理控制" to "管理子代理任务"),
        "dsh-tool-todo" to ("步骤清单" to "把一件事拆成几步"),
        "dsh-tool-web" to ("联网" to "抓网页/搜索"),
        "dsh-tool-workflow" to ("工作流" to "把步骤串成流程"),
        "dsh-workflow-ptc" to ("工作流执行器" to "程序化执行工具调用"),
        "dsh-tool-office" to ("办公文档" to "读写 docx/xlsx/pptx"),
        "dsh-tool-present" to ("展示文件" to "生成可点开看的文件"),
        "dsh-tool-pwsh" to ("PowerShell" to "Windows 风格 shell（手机用不上）"),
        "dsh-tool-session-query" to ("会话查询" to "查自己的历史会话"),
        "dsh-tool-ask-user" to ("反问用户" to "需要时反问你"),
        "dsh-tool-cordis" to ("插件调试" to "查看插件运行时接口"),
        "dsh-tool-call-timeout-policy" to ("超时策略" to "给工具调用设超时"),
        "dsh-tool-executor-native" to ("原生执行器" to "原生方式执行工具"),
        "dsh-tool-executor-ptc" to ("PTC 执行器" to "程序化工具调用"),
        "dsh-tool-working-directory" to ("工作目录" to "查看/切换工作目录"),
        "dsh-tool-workspace-dependencies" to ("工作区依赖" to "访问工作区的运行时环境"),
        "dsh-tool-memory" to ("记忆" to "读写她的记忆"),
    )

    fun title(packageName: String): String? =
        map[packageName.removePrefix("@deepseek-ai/")]?.first

    fun desc(packageName: String): String? =
        map[packageName.removePrefix("@deepseek-ai/")]?.second
}

/** 一行插件的展示数据（字符串在组合前算好，行内零分配）。 */
private data class PluginRowUi(
    val key: String,
    val title: String,
    val desc: String,
    val pkgShort: String,
    val pkgFull: String,
    val status: String,
    val rec: Boolean,
    val kind: Kind,
    val enabled: Boolean,
) {
    enum class Kind { ENABLED_BUILTIN, ENABLED_APP, DOWNLOADED, MARKET }
}

private fun shortPkg(packageName: String): String = packageName.removePrefix("@deepseek-ai/")

/** 轻量开关：无动画（列表滚动中不跑动画）、暖橙开/灰关，36×20。 */
@Composable
private fun PluginSwitch(checked: Boolean, onCheckedChange: (Boolean) -> Unit) {
    val c = LocalXmColors.current
    val ctx = androidx.compose.ui.platform.LocalContext.current
    Box(
        Modifier
            .size(36.dp, 20.dp)
            .clip(CircleShape)
            .background(if (checked) c.accent else c.line)
            .clickable {
                runCatching { XmHaptics.toggle(ctx) }
                onCheckedChange(!checked)
            },
        contentAlignment = Alignment.CenterStart,
    ) {
        Box(
            Modifier
                .padding(start = if (checked) 18.dp else 2.dp)
                .size(16.dp)
                .clip(CircleShape)
                .background(if (checked) Color.White else c.bg),
        )
    }
}

/** 设置 → 工具与扩展 → 插件：普通 Column 单列表（已启用 / 市场分类 / 自定义安装）。 */
@Composable
fun PluginsPage(state: AppState) {
    LaunchedEffect(Unit) { state.loadMarket(); state.refreshPlugins() }
    val c = LocalXmColors.current
    var installName by remember { mutableStateOf("") }
    var turns by remember { mutableIntStateOf(0) }
    val angle by androidx.compose.animation.core.animateFloatAsState(
        targetValue = turns * 360f,
        animationSpec = androidx.compose.animation.core.tween(600),
        label = "refreshSpin",
    )
    // ---- 预计算全部行数据（列表/字符串只在这里算一次） ----
    val enabledRows = remember(state.pluginList, state.marketItems) {
        val byId = state.marketItems.associateBy { it.id }
        state.pluginList.filter { it.enabled }.map { p ->
            val info = byId[p.packageName]
            val builtin = BuiltinPlugins.title(p.packageName)
            PluginRowUi(
                key = "en_" + p.packageName,
                title = info?.name?.ifBlank { null } ?: builtin ?: ("内置插件 · " + p.packageName.substringAfterLast("/").removePrefix("dsh-")),
                desc = info?.desc?.ifBlank { null } ?: BuiltinPlugins.desc(p.packageName) ?: "内置插件（引擎自带）",
                pkgShort = shortPkg(p.packageName),
                pkgFull = p.packageName,
                status = if (p.bundled) "内置" else "App 安装",
                rec = false,
                kind = if (p.bundled) PluginRowUi.Kind.ENABLED_BUILTIN else PluginRowUi.Kind.ENABLED_APP,
                enabled = true,
            )
        }
    }
    val downloadedRows = remember(state.pluginList, state.marketItems) {
        val byId = state.marketItems.associateBy { it.id }
        state.pluginList.filter { !it.enabled && !it.bundled }.map { p ->
            val info = byId[p.packageName]
            PluginRowUi(
                key = "dl_" + p.packageName,
                title = info?.name?.ifBlank { null } ?: p.packageName.substringAfterLast("/").removePrefix("dsh-"),
                desc = info?.desc?.ifBlank { null } ?: "（暂无说明）",
                pkgShort = shortPkg(p.packageName),
                pkgFull = p.packageName,
                status = "未启用",
                rec = false,
                kind = PluginRowUi.Kind.DOWNLOADED,
                enabled = false,
            )
        }
    }
    val market = remember(state.marketItems) {
        if (state.marketItems.isNotEmpty()) state.marketItems else PluginManager.market.map {
            PluginManager.MarketPlugin(it.packageName, it.label, it.note, "内置", false)
        }
    }
    val pluginById = remember(state.pluginList) { state.pluginList.associateBy { it.packageName } }
    val catOrder = remember(market) {
        listOf("文件", "终端", "网络", "办公", "任务", "代理", "会话", "展示", "其他", "内置")
    }
    val marketByCat = remember(market, pluginById) {
        val map = linkedMapOf<String, List<PluginRowUi>>()
        for (cat in catOrder) {
            val rows = market.filter { it.cat == cat }.map { item ->
                val plugin = pluginById[item.id]
                PluginRowUi(
                    key = "mk_" + item.id,
                    title = item.name.ifBlank { item.id.substringAfterLast("/").removePrefix("dsh-") },
                    desc = item.desc.ifBlank { "（暂无说明）" },
                    pkgShort = shortPkg(item.id),
                    pkgFull = item.id,
                    status = if (plugin == null) "未安装" else if (plugin.enabled) "已启用" else "未启用",
                    rec = item.rec,
                    kind = PluginRowUi.Kind.MARKET,
                    enabled = plugin?.enabled == true,
                )
            }
            if (rows.isNotEmpty()) map[cat] = rows
        }
        map
    }
    val stats = remember(market) {
        market.size.toString() + " 个 · " + market.map { it.cat }.distinct().size + " 类 · " + market.count { it.rec } + " 个推荐"
    }

    Column(
        Modifier
            .fillMaxWidth()
            .padding(start = 16.dp, end = 16.dp, top = 6.dp, bottom = 8.dp),
    ) {
        if (market.isNotEmpty()) {
            Row(Modifier.fillMaxWidth().padding(bottom = 2.dp), verticalAlignment = Alignment.CenterVertically) {
                Text(stats, fontSize = 10.sp, color = c.inkSoft.copy(alpha = 0.65f), modifier = Modifier.weight(1f))
                Box(
                    Modifier.size(40.dp).xmClickable {
                        turns += 1
                        state.refreshPlugins()
                        state.pluginStatus = "已刷新"
                    },
                    contentAlignment = Alignment.Center,
                ) {
                    Box(Modifier.graphicsLayer { rotationZ = angle }) {
                        LineIcon(XmIcon.Refresh, c.inkSoft, size = 20.dp, stroke = 1.7.dp)
                    }
                }
            }
        }
        if (state.marketLoading) XmNote("正在拉取插件清单…")
        if (state.marketError.isNotBlank()) XmNote(state.marketError)

        XmGroupLabel("已启用")
        if (enabledRows.isEmpty()) {
            XmNote("还没有已启用插件")
        } else {
            enabledRows.forEach { row ->
                PluginRow(row, state) {
                    if (row.kind == PluginRowUi.Kind.ENABLED_APP) {
                        Text(
                            "卸载",
                            fontSize = 10.sp,
                            color = c.accent.copy(alpha = 0.8f),
                            modifier = Modifier.padding(end = 8.dp).clickable { state.uninstallPlugin(row.pkgFull) },
                        )
                    }
                }
            }
        }

        if (downloadedRows.isNotEmpty()) {
            XmGroupLabel("第三方插件（已下载，未启用）")
            downloadedRows.forEach { row ->
                PluginRow(row, state) {
                    Text(
                        "卸载",
                        fontSize = 10.sp,
                        color = c.accent.copy(alpha = 0.8f),
                        modifier = Modifier.padding(end = 8.dp).clickable { state.uninstallPlugin(row.pkgFull) },
                    )
                }
            }
        }

        marketByCat.forEach { (cat, rows) ->
            XmGroupLabel(if (cat == "内置") "内置工具" else "插件市场 · " + cat)
            rows.forEach { row -> PluginRow(row, state) { } }
        }

        XmGroupLabel("插件清单地址（可选）")
        XmTextField(state.marketBase, { state.updateMarketBase(it) }, "AI Hub 地址（留空=内置兜底）", singleLine = true)
        XmGroupLabel("安装其它插件")
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.weight(1f)) {
                XmTextField(installName, { installName = it }, "npm 包名，如 @scope/name", singleLine = true)
            }
            Spacer(Modifier.width(8.dp))
            XmPillButton("安装", onClick = {
                val name = installName.trim()
                if (name.isBlank()) {
                    state.pluginStatus = "先填包名"
                } else {
                    state.installPlugin(name)
                    installName = ""
                }
            })
        }
        if (state.pluginStatus.isNotBlank()) {
            Text(state.pluginStatus, fontSize = 12.sp, color = if (state.pluginBusy) c.accent else c.inkSoft, modifier = Modifier.padding(vertical = 8.dp))
        }
    }
}

/** 插件行：固定 64dp 高、单行标题/描述/包名（滚动时零测量抖动），无阴影无边框。 */
@Composable
private fun PluginRow(row: PluginRowUi, state: AppState, trailing: @Composable () -> Unit) {
    val c = LocalXmColors.current
    Row(
        Modifier
            .fillMaxWidth()
            .height(64.dp)
            .clip(RoundedCornerShape(10.dp))
            .background(c.card)
            .padding(horizontal = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                if (row.rec) Text("推荐", fontSize = 9.sp, color = c.accent, modifier = Modifier.padding(end = 4.dp))
                Text(row.title, fontSize = 14.sp, fontWeight = FontWeight.Medium, color = c.ink, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
            Text(row.desc, fontSize = 10.sp, lineHeight = 14.sp, color = c.inkSoft, maxLines = 1, overflow = TextOverflow.Ellipsis)
            val pkgLabel = if (row.kind == PluginRowUi.Kind.ENABLED_BUILTIN) "内置" else row.pkgShort.let { if (it.length > 18) it.take(18) + "…" else it }
            Text(pkgLabel, fontSize = 9.sp, color = c.inkSoft.copy(alpha = 0.45f), maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
        Spacer(Modifier.width(8.dp))
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(row.status, fontSize = 9.sp, color = c.inkSoft.copy(alpha = 0.6f), modifier = Modifier.padding(end = 6.dp))
            when (row.kind) {
                PluginRowUi.Kind.MARKET -> PluginSwitch(checked = row.enabled, onCheckedChange = { want ->
                    if (want) state.enablePlugin(row.pkgFull) else state.disablePlugin(row.pkgFull)
                })
                PluginRowUi.Kind.ENABLED_BUILTIN, PluginRowUi.Kind.ENABLED_APP -> {
                    trailing()
                    PluginSwitch(checked = true, onCheckedChange = { want ->
                        if (!want) state.disablePlugin(row.pkgFull)
                    })
                }
                PluginRowUi.Kind.DOWNLOADED -> {
                    trailing()
                    PluginSwitch(checked = false, onCheckedChange = { want ->
                        if (want) state.enablePlugin(row.pkgFull)
                    })
                }
            }
        }
    }
}
