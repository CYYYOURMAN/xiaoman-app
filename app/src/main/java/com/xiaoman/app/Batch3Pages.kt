package com.xiaoman.app

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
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

// ---------------------------------------------------------------------------
// Batch3：能力中心（目标 / 计划 / 子代理 / 工作流 / 定时任务 / 技能）——全部走真 RPC/WS
// ---------------------------------------------------------------------------

@Composable
fun CapabilitiesPage(state: AppState) {
    Column(Modifier.padding(horizontal = 16.dp, vertical = 8.dp)) {
        XmSettingButton("全部刷新", onClick = { state.batch3RefreshAll() })
        Spacer(Modifier.height(8.dp))
        XmSettingButton("跑一遍 Batch3 自检（结果写 files/batch3.log）", onClick = { state.batch3SelfTest() })
    }
    if (state.batch3Status.isNotBlank()) XmNote(state.batch3Status)
    GoalPage(state)
    PlanPage(state)
    SubagentPage(state)
    WorkflowPage(state)
    SchedulePage(state)
    SkillPage(state)
}

@Composable
fun SchedulePage(state: AppState) {
    val c = LocalXmColors.current
    var title by remember { mutableStateOf("") }
    var prompt by remember { mutableStateOf("") }
    var time by remember { mutableStateOf("09:00") }
    Column(Modifier.fillMaxWidth()) {
        if (state.pendingPlanQuestion != null) Spacer(Modifier.height(0.dp))
        XmGroupLabel("新建提醒（每天固定时间，投到当前对话）")
        Column(Modifier.padding(horizontal = 16.dp)) {
            XmTextField(title, { title = it }, "标题（比如：喝水）", singleLine = true)
            Spacer(Modifier.height(8.dp))
            XmTextField(prompt, { prompt = it }, "提醒内容（她会按这句说）", singleLine = true)
            Spacer(Modifier.height(8.dp))
            XmTextField(time, { time = it }, "每天几点 HH:MM", singleLine = true)
            Spacer(Modifier.height(8.dp))
            XmSettingButton("建定时任务", onClick = { state.scheduleCreate(title, prompt, time) })
            Spacer(Modifier.height(8.dp))
            XmSettingButton("提醒我 1 分钟后（测主动说话）", onClick = { state.scheduleRemindInOneMinute() })
        }
        XmGroupLabel("已有任务（" + state.scheduleItems.size + "）")
        if (state.scheduleItems.isEmpty()) {
            XmNote("还没有定时任务。建一个后，到点她会在聊天里说一句。")
        } else {
            state.scheduleItems.forEach { item ->
                XmGroup(Modifier.padding(horizontal = 16.dp, vertical = 4.dp)) {
                    Column(Modifier.fillMaxWidth().padding(14.dp)) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text(
                                item.optString("title").ifBlank { "提醒" },
                                fontSize = 14.sp,
                                fontWeight = FontWeight.Medium,
                                color = c.ink,
                                modifier = Modifier.weight(1f),
                            )
                            Text(item.optString("status"), fontSize = 11.sp, color = c.inkSoft)
                        }
                        Text(
                            item.optString("scheduledAt").replace("T", " ").take(16) +
                                "  ·  " + item.optString("prompt").take(40),
                            fontSize = 11.sp,
                            lineHeight = 16.sp,
                            color = c.inkSoft,
                            modifier = Modifier.padding(top = 3.dp),
                        )
                        Row(Modifier.padding(top = 8.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            SmallAction("现在跑一次") { state.scheduleRunNow(item) }
                            SmallAction(if (item.optString("status") == "active") "停用" else "启用") { state.scheduleToggle(item) }
                            SmallAction("删除") { state.scheduleDelete(item) }
                        }
                    }
                }
            }
        }
        Column(Modifier.padding(16.dp)) {
            XmSettingButton("刷新", onClick = { state.scheduleRefresh() })
        }
        if (state.batch3Status.isNotBlank()) XmNote(state.batch3Status)
    }
}

@Composable
fun GoalPage(state: AppState) {
    val c = LocalXmColors.current
    var objective by remember { mutableStateOf("") }
    Column(Modifier.fillMaxWidth()) {
        XmGroupLabel("当前目标")
        val goal = state.goalView
        if (goal == null) {
            XmNote("现在没有目标。建一个，她会自己一轮一轮往下做（每轮都会烧 token，建议先给 5~10 轮上限）。")
        } else {
            XmGroup(Modifier.padding(horizontal = 16.dp)) {
                Column(Modifier.fillMaxWidth().padding(14.dp)) {
                    Text(goal.optString("objective"), fontSize = 13.sp, lineHeight = 19.sp, color = c.ink)
                    Text(
                        "状态 " + goal.optString("phase") +
                            "  ·  轮次 " + goal.optInt("roundsStarted") + "/" + goal.optInt("maxGoalRounds") +
                            "  ·  " + (goal.optString("activation").ifBlank { "disarmed" }),
                        fontSize = 11.sp,
                        color = c.inkSoft,
                        modifier = Modifier.padding(top = 6.dp),
                    )
                    Row(Modifier.padding(top = 8.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        SmallAction("暂停") { state.goalAction("pause") }
                        SmallAction("继续") { state.goalAction("resume") }
                        SmallAction("完成") { state.goalAction("complete") }
                        SmallAction("清除") { state.goalAction("clear") }
                    }
                }
            }
        }
        XmGroupLabel("新建目标")
        Column(Modifier.padding(horizontal = 16.dp)) {
            XmTextField(objective, { objective = it }, "目标（一句话，比如：把 App 的个性化做完）", singleLine = false, minHeight = 72.dp)
            Spacer(Modifier.height(8.dp))
            XmSettingButton("建目标（最多 10 轮）", onClick = {
                state.goalCreate(objective)
                objective = ""
            })
        }
        XmNote("创建后会立刻 armed 并自动起一轮（这是引擎行为）；想先不跑就马上点暂停。错误信息会原样显示（引擎没有结构化错误码）。")
        Column(Modifier.padding(16.dp)) {
            XmSettingButton("刷新目标状态", onClick = { state.goalRefresh() })
        }
        if (state.batch3Status.isNotBlank()) XmNote(state.batch3Status)
    }
}

@Composable
fun PlanPage(state: AppState) {
    val c = LocalXmColors.current
    var feedback by remember { mutableStateOf("") }
    Column(Modifier.fillMaxWidth()) {
        XmGroupLabel("计划模式（先设计再动手）")
        XmGroup(Modifier.padding(horizontal = 16.dp)) {
            XmNavRow("状态", if (state.planActive) "开着" else "关着", sub = if (state.planPending) "正在切换" else null, chevron = false, divider = false)
        }
        Column(Modifier.padding(horizontal = 16.dp, vertical = 8.dp)) {
            XmSettingButton(if (state.planActive) "退出计划模式" else "进入计划模式", onClick = { state.planMode(!state.planActive) })
        }
        val question = state.pendingPlanQuestion
        if (question != null && question.isPlanReview) {
            XmGroupLabel("她的计划（等你批）")
            XmGroup(Modifier.padding(horizontal = 16.dp)) {
                Column(Modifier.fillMaxWidth().padding(14.dp)) {
                    Text(question.text, fontSize = 12.sp, lineHeight = 18.sp, color = c.ink)
                    Row(Modifier.padding(top = 10.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        SmallAction("同意执行") { state.planReply(true) }
                        SmallAction("要求修改（收起）") { state.planReply(false) }
                    }
                }
            }
            Column(Modifier.padding(horizontal = 16.dp)) {
                XmTextField(feedback, { feedback = it }, "想让她怎么改（可选，写了走 Keep planning）", singleLine = false, minHeight = 60.dp)
                Spacer(Modifier.height(8.dp))
                XmSettingButton("带着修改意见继续规划", onClick = {
                    val text = feedback
                    feedback = ""
                    state.planReply(false, text)
                })
            }
        } else {
            XmNote("进入计划模式后，她会先给计划、等你批；审批请求走 WebSocket 推送，需要推送已连上（当前" + (if (state.wsReady) "已连上" else "未连上") + "）。")
        }
        Column(Modifier.padding(16.dp)) {
            XmSettingButton("刷新状态（读 session/projections）", onClick = { state.planRefresh() })
        }
        if (state.batch3Status.isNotBlank()) XmNote(state.batch3Status)
    }
}

@Composable
fun SubagentPage(state: AppState) {
    val c = LocalXmColors.current
    var text by remember { mutableStateOf("") }
    var selected by remember { mutableStateOf<String?>(null) }
    Column(Modifier.fillMaxWidth()) {
        XmGroupLabel("她派出去的子代理（" + state.subagentItems.size + "）")
        if (state.subagentItems.isEmpty()) {
            XmNote("现在没有子代理。她需要独立子任务时会自己派（模型工具 subagent），App 只做数据面板与续聊/停止。")
        } else {
            state.subagentItems.forEach { item ->
                val id = item.optString("id")
                XmGroup(Modifier.padding(horizontal = 16.dp, vertical = 4.dp)) {
                    Column(Modifier.fillMaxWidth().clickable { selected = id }.padding(14.dp)) {
                        Text(item.optString("label").ifBlank { item.optString("name").ifBlank { id } }, fontSize = 13.sp, fontWeight = FontWeight.Medium, color = c.ink)
                        Text(
                            "mode " + item.optString("mode") + "  ·  " + id,
                            fontSize = 11.sp,
                            color = c.inkSoft,
                            modifier = Modifier.padding(top = 3.dp),
                        )
                    }
                }
            }
            Column(Modifier.padding(horizontal = 16.dp)) {
                XmTextField(text, { text = it }, "给选中的子代理说一句（先点上面一行选中）", singleLine = false, minHeight = 60.dp)
                Spacer(Modifier.height(8.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    XmSettingButton("发消息", onClick = {
                        val id = selected
                        if (id == null) state.hint = "先点一行子代理选中" else state.subagentPrompt(id, text)
                        text = ""
                    })
                    XmSettingButton("让它停", onClick = {
                        val id = selected ?: return@XmSettingButton
                        state.subagentInterrupt(id)
                    })
                }
                if (selected != null) Text("已选中：" + selected, fontSize = 11.sp, color = c.inkSoft, modifier = Modifier.padding(top = 6.dp))
            }
        }
        Column(Modifier.padding(16.dp)) {
            XmSettingButton("刷新", onClick = { state.planRefresh() })
        }
        if (state.batch3Status.isNotBlank()) XmNote(state.batch3Status)
    }
}

@Composable
fun WorkflowPage(state: AppState) {
    Column(Modifier.fillMaxWidth()) {
        XmGroupLabel("工作流事件（来自 WS 推送）")
        if (state.workflowEvents.isEmpty()) {
            XmNote("还没有工作流在跑。让模型用 workflow 工具时会在这里看到 run-start/agent-start/agent-end/run-end 事件。")
        } else {
            state.workflowEvents.forEach { line ->
                XmGroup(Modifier.padding(horizontal = 16.dp, vertical = 3.dp)) {
                    Text(line, fontSize = 11.sp, lineHeight = 16.sp, color = LocalXmColors.current.inkSoft, modifier = Modifier.padding(12.dp))
                }
            }
        }
        XmNote("工作流没有 RPC：只能从会话事件/WS 重建状态；后台运行是 job，可在引擎管理页看日志。")
    }
}

@Composable
fun SkillPage(state: AppState) {
    val c = LocalXmColors.current
    Column(Modifier.fillMaxWidth()) {
        XmGroupLabel("她会的技能（skills/list，用户可调用视图）")
        if (state.skillItems.isEmpty()) {
            XmNote("技能列表空着。把技能放到 DSH_HOME/skills/<name>/SKILL.md 后刷新；内置 office 技能由引擎注册。")
        } else {
            state.skillItems.forEach { skill ->
                XmGroup(Modifier.padding(horizontal = 16.dp, vertical = 4.dp)) {
                    Column(Modifier.fillMaxWidth().padding(14.dp)) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text(skill.optString("name"), fontSize = 13.sp, fontWeight = FontWeight.Medium, color = c.ink, modifier = Modifier.weight(1f))
                            if (skill.optBoolean("modelInvocable")) Text("她也能用", fontSize = 10.sp, color = c.accent)
                        }
                        val desc = skill.optString("description")
                        if (desc.isNotBlank()) {
                            Text(desc, fontSize = 11.sp, lineHeight = 16.sp, color = c.inkSoft, modifier = Modifier.padding(top = 3.dp))
                        }
                        val path = skill.optString("path")
                        if (path.isNotBlank()) Text(path, fontSize = 10.sp, color = c.inkSoft, modifier = Modifier.padding(top = 2.dp))
                    }
                }
            }
        }
        Column(Modifier.padding(16.dp)) {
            XmSettingButton("刷新技能列表", onClick = { state.skillsRefresh() })
        }
    }
}

/** 小动作按钮（Batch3 页面里用，同一套线条样式）。 */
@Composable
private fun SmallAction(label: String, onClick: () -> Unit) {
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
