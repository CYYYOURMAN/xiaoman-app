package com.xiaoman.app

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.clickable
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/** 设置 → 更多 → 她的小日子：心情 / 养植物 / 她的日常记录（本地世界 MVP）。 */
@Composable
fun HerLifePage(state: AppState) {
    val c = LocalXmColors.current
    val life = state.herLife
    Column(Modifier.fillMaxWidth()) {
        XmGroupLabel("她今天")
        XmGroup(Modifier.padding(horizontal = 16.dp)) {
            Column(Modifier.fillMaxWidth().padding(14.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        when {
                            life.mood > 0 -> "心情：有点高兴"
                            life.mood < 0 -> "心情：有点小别扭"
                            else -> "心情：平静"
                        },
                        fontSize = 14.sp,
                        fontWeight = FontWeight.Medium,
                        color = c.ink,
                        modifier = Modifier.weight(1f),
                    )
                    Text(
                        if (state.herLifeBusy) "她正在忙…" else "她也有自己的日子",
                        fontSize = 11.sp,
                        color = c.inkSoft,
                    )
                }
                if (life.entries.isNotEmpty()) {
                    Text(
                        life.entries.last().text,
                        fontSize = 12.sp,
                        lineHeight = 18.sp,
                        color = c.inkSoft,
                        modifier = Modifier.padding(top = 6.dp),
                    )
                }
            }
        }
        XmGroupLabel("她养的东西（真实时间长大）")
        XmGroup(Modifier.padding(horizontal = 16.dp)) {
            Column(Modifier.fillMaxWidth().padding(14.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                val plant = life.plant
                val stage = plant?.let { HerLife.plantStage(it) } ?: -1
                PlantCanvas(stage)
                Text(
                    if (plant == null) "还没有种东西" else HerLife.stageLabel(stage) + " · 浇过 " + plant.waterCount + " 次水",
                    fontSize = 12.sp,
                    color = c.inkSoft,
                    modifier = Modifier.padding(top = 8.dp),
                )
                Row(Modifier.padding(top = 10.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    if (plant == null) {
                        Box(
                            Modifier.clip(RoundedCornerShape(10.dp)).background(c.bubbleMe)
                                .clickable { state.plantSeed() }.padding(horizontal = 14.dp, vertical = 8.dp),
                        ) { Text("种一盆", fontSize = 12.sp, color = c.ink) }
                    } else {
                        Box(
                            Modifier.clip(RoundedCornerShape(10.dp)).background(c.accent)
                                .clickable { state.waterPlant() }.padding(horizontal = 14.dp, vertical = 8.dp),
                        ) { Text("浇水", fontSize = 12.sp, color = Color.White) }
                    }
                    Box(
                        Modifier.clip(RoundedCornerShape(10.dp)).background(c.bubbleMe)
                            .clickable { state.herLifeRefresh() }.padding(horizontal = 14.dp, vertical = 8.dp),
                    ) { Text("刷新", fontSize = 12.sp, color = c.ink) }
                }
            }
        }
        XmGroupLabel("让她做点什么（事件驱动 + 概率，不是定时器）")
        Column(Modifier.padding(horizontal = 16.dp)) {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                LifeAction("写日记", enabled = !state.herLifeBusy) { state.herLifeGenerate("diary") }
                LifeAction("想件事", enabled = !state.herLifeBusy) { state.herLifeGenerate("thought") }
            }
            Spacer(Modifier.height(8.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                LifeAction("要点什么", enabled = !state.herLifeBusy) { state.herLifeGenerate("wish") }
                LifeAction("闹点情绪", enabled = !state.herLifeBusy) { state.herLifeGenerate("mood") }
            }
        }
        if (state.herLifeLastStatus.isNotBlank()) {
            Text(
                state.herLifeLastStatus,
                fontSize = 12.sp,
                color = c.inkSoft,
                modifier = Modifier.padding(horizontal = 18.dp, vertical = 8.dp),
            )
        }
        XmGroupLabel("她最近的小日子")
        if (life.entries.isEmpty()) {
            XmNote("还没有记录。你说完话 5~20 分钟后她会自己整理；你不在时每 30 分钟也会按概率做点自己的事。")
        } else {
            life.entries.reversed().take(20).forEach { entry ->
                XmGroup(Modifier.padding(horizontal = 16.dp, vertical = 3.dp)) {
                    Column(Modifier.fillMaxWidth().padding(12.dp)) {
                        Text(
                            timeText(entry.ts) + "  ·  " + kindName(entry.kind),
                            fontSize = 10.sp,
                            color = c.inkSoft,
                        )
                        Text(entry.text, fontSize = 12.sp, lineHeight = 18.sp, color = c.ink, modifier = Modifier.padding(top = 3.dp))
                    }
                }
            }
        }
        XmNote("这些记录会写进她的人格偏好段（下次引擎启动生效）；她不在时生成的话会走通知告诉你。")
        Spacer(Modifier.height(8.dp))
    }
}

@Composable
private fun RowScope.LifeAction(label: String, enabled: Boolean, onClick: () -> Unit) {
    val c = LocalXmColors.current
    Box(
        Modifier
            .weight(1f)
            .clip(RoundedCornerShape(10.dp))
            .background(if (enabled) c.bubbleMe else c.line)
            .clickable(enabled = enabled, onClick = onClick)
            .padding(vertical = 9.dp),
        contentAlignment = Alignment.Center,
    ) {
        Text(label, fontSize = 12.sp, color = if (enabled) c.ink else c.inkSoft)
    }
}

@Composable
private fun PlantCanvas(stage: Int) {
    val c = LocalXmColors.current
    Canvas(Modifier.size(width = 120.dp, height = 96.dp)) {
        val w = size.width
        val h = size.height
        val stroke = Stroke(width = 3f, cap = StrokeCap.Round)
        // 花盆
        drawRoundRect(
            color = c.warnLine,
            topLeft = Offset(w * 0.28f, h * 0.72f),
            size = androidx.compose.ui.geometry.Size(w * 0.44f, h * 0.2f),
            cornerRadius = androidx.compose.ui.geometry.CornerRadius(8f, 8f),
            style = Stroke(width = 2.5f),
        )
        // 土
        drawLine(c.warn, Offset(w * 0.32f, h * 0.74f), Offset(w * 0.68f, h * 0.74f), strokeWidth = 2.5f)
        // 茎
        if (stage >= 1) drawLine(c.success, Offset(w * 0.5f, h * 0.74f), Offset(w * 0.5f, h * 0.48f), strokeWidth = 3f, cap = StrokeCap.Round)
        // 叶子
        if (stage >= 2) {
            val leaf = Path().apply {
                moveTo(w * 0.5f, h * 0.6f)
                cubicTo(w * 0.62f, h * 0.54f, w * 0.66f, h * 0.44f, w * 0.5f, h * 0.42f)
                cubicTo(w * 0.38f, h * 0.44f, w * 0.4f, h * 0.54f, w * 0.5f, h * 0.6f)
            }
            drawPath(leaf, c.success, style = Stroke(width = 2.5f))
        }
        // 花
        if (stage >= 3) {
            val center = Offset(w * 0.5f, h * 0.4f)
            repeat(5) { i ->
                val angle = Math.toRadians(i * 72.0)
                val petal = Offset((center.x + Math.cos(angle) * 11).toFloat(), (center.y + Math.sin(angle) * 11).toFloat())
                drawCircle(c.accent.copy(alpha = 0.55f), radius = 7f, center = petal)
            }
            drawCircle(c.accent, radius = 5f, center = center)
        }
        if (stage <= 0) {
            drawCircle(c.warn, radius = 4f, center = Offset(w * 0.5f, h * 0.7f))
        }
    }
}

private fun kindName(kind: String): String = when (kind) {
    "diary" -> "日记"
    "thought" -> "想事情"
    "mood" -> "小情绪"
    "wish" -> "小愿望"
    "care" -> "在意你"
    "plant" -> "植物"
    "morning" -> "早上"
    "night" -> "睡前"
    else -> "她的日子"
}

private fun timeText(ts: Long): String =
    SimpleDateFormat("MM-dd HH:mm", Locale.US).format(Date(ts))
