package com.xiaoman.app
import androidx.compose.ui.composed
import androidx.compose.ui.Alignment
import androidx.compose.runtime.remember
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.LocalIndication
import androidx.compose.animation.core.animateFloatAsState

import androidx.compose.animation.core.animateDpAsState
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.animation.core.tween
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlin.math.cos
import kotlin.math.sin

/** 线条图标（照预览的 24x24 线稿，全部用 Canvas 画，不引图标库） */
enum class XmIcon {
    Back, ChevronRight, Menu, Settings, Send, Plus, Mic, Check, Camera, Image, File, Sparkle,
    User, Bell, Chip, Trash, Chart, Shield, Clock, Book, Heart, Droplet, Moon, Font, Play,
    Smile, Key, Download, Compress, Tag, Coin, Search, Close, Chat, Stop, Refresh, Warn, Coffee, Terminal,
}

@Composable
fun LineIcon(
    icon: XmIcon,
    tint: Color,
    size: Dp = 21.dp,
    stroke: Dp = 1.8.dp,
    modifier: Modifier = Modifier,
) {
    Canvas(modifier.size(size)) {
        val u = this.size.minDimension / 24f
        val w = stroke.toPx()
        val style = Stroke(width = w, cap = StrokeCap.Round, join = StrokeJoin.Round)
        fun p(x: Float, y: Float) = Offset(x * u, y * u)
        when (icon) {
            XmIcon.Back -> {
                val path = Path().apply {
                    moveTo(15f * u, 18f * u)
                    lineTo(9f * u, 12f * u)
                    lineTo(15f * u, 6f * u)
                }
                drawPath(path, tint, style = style)
            }
            XmIcon.ChevronRight -> {
                val path = Path().apply {
                    moveTo(9f * u, 6f * u)
                    lineTo(15f * u, 12f * u)
                    lineTo(9f * u, 18f * u)
                }
                drawPath(path, tint, style = style)
            }
            XmIcon.Menu -> {
                drawLine(tint, p(4f, 7f), p(20f, 7f), w, StrokeCap.Round)
                drawLine(tint, p(4f, 12f), p(20f, 12f), w, StrokeCap.Round)
                drawLine(tint, p(4f, 17f), p(14f, 17f), w, StrokeCap.Round)
            }
            XmIcon.Settings -> {
                // 齿轮：外圈 + 内圈 + 8 颗粗短齿（照预览的线稿齿轮，别画成太阳）
                val c = p(12f, 12f)
                drawCircle(tint, radius = 6.1f * u, center = c, style = style)
                drawCircle(tint, radius = 2.9f * u, center = c, style = style)
                for (i in 0 until 8) {
                    val a = Math.toRadians((i * 45 - 90).toDouble())
                    val ca = cos(a).toFloat()
                    val sa = sin(a).toFloat()
                    drawLine(
                        tint,
                        Offset(c.x + ca * 6.9f * u, c.y + sa * 6.9f * u),
                        Offset(c.x + ca * 8.9f * u, c.y + sa * 8.9f * u),
                        w * 1.55f,
                        StrokeCap.Round,
                    )
                }
            }
            XmIcon.Send -> {
                drawLine(tint, p(12f, 19f), p(12f, 5f), w, StrokeCap.Round)
                drawLine(tint, p(6f, 11f), p(12f, 5f), w, StrokeCap.Round)
                drawLine(tint, p(18f, 11f), p(12f, 5f), w, StrokeCap.Round)
            }
            XmIcon.Plus -> {
                drawLine(tint, p(12f, 5f), p(12f, 19f), w, StrokeCap.Round)
                drawLine(tint, p(5f, 12f), p(19f, 12f), w, StrokeCap.Round)
            }
            XmIcon.Mic -> {
                drawRoundRect(
                    tint,
                    topLeft = p(9f, 3f),
                    size = Size(6f * u, 11f * u),
                    cornerRadius = CornerRadius(3f * u, 3f * u),
                    style = style,
                )
                drawArc(
                    tint,
                    startAngle = 0f,
                    sweepAngle = 180f,
                    useCenter = false,
                    topLeft = p(5f, 4f),
                    size = Size(14f * u, 14f * u),
                    style = style,
                )
                drawLine(tint, p(12f, 18f), p(12f, 21f), w, StrokeCap.Round)
                drawLine(tint, p(9f, 21f), p(15f, 21f), w, StrokeCap.Round)
            }
            XmIcon.Check -> {
                val path = Path().apply {
                    moveTo(5f * u, 12.5f * u)
                    lineTo(10f * u, 17.5f * u)
                    lineTo(19f * u, 7f * u)
                }
                drawPath(path, tint, style = style)
            }
            // 「+」面板的四个线条图标（照 xiaoman-plus-preview.html 的线稿）
            XmIcon.Camera -> {
                val path = Path().apply {
                    moveTo(4f * u, 8f * u)
                    lineTo(8f * u, 8f * u)
                    lineTo(10f * u, 5f * u)
                    lineTo(14f * u, 5f * u)
                    lineTo(16f * u, 8f * u)
                    lineTo(20f * u, 8f * u)
                    lineTo(20f * u, 19f * u)
                    lineTo(4f * u, 19f * u)
                    close()
                }
                drawPath(path, tint, style = style)
                drawCircle(tint, radius = 3.5f * u, center = p(12f, 13f), style = style)
            }
            XmIcon.Image -> {
                drawRoundRect(
                    tint,
                    topLeft = p(4f, 5f),
                    size = Size(16f * u, 14f * u),
                    cornerRadius = CornerRadius(2f * u, 2f * u),
                    style = style,
                )
                drawCircle(tint, radius = 1.6f * u, center = p(9f, 10f), style = Stroke(width = w, cap = StrokeCap.Round))
                val path = Path().apply {
                    moveTo(4f * u, 17f * u)
                    lineTo(9f * u, 13f * u)
                    lineTo(13f * u, 16f * u)
                    lineTo(16f * u, 14f * u)
                    lineTo(20f * u, 17f * u)
                }
                drawPath(path, tint, style = style)
            }
            XmIcon.File -> {
                val path = Path().apply {
                    moveTo(6f * u, 3f * u)
                    lineTo(14f * u, 3f * u)
                    lineTo(18f * u, 7f * u)
                    lineTo(18f * u, 21f * u)
                    lineTo(6f * u, 21f * u)
                    close()
                    moveTo(14f * u, 3f * u)
                    lineTo(14f * u, 7f * u)
                    lineTo(18f * u, 7f * u)
                }
                drawPath(path, tint, style = style)
                drawLine(tint, p(9f, 13f), p(15f, 13f), w, StrokeCap.Round)
                drawLine(tint, p(9f, 17f), p(15f, 17f), w, StrokeCap.Round)
            }
            XmIcon.Sparkle -> {
                drawCircle(tint, radius = 4f * u, center = p(12f, 12f), style = style)
                drawLine(tint, p(12f, 3f), p(12f, 6f), w, StrokeCap.Round)
                drawLine(tint, p(12f, 18f), p(12f, 21f), w, StrokeCap.Round)
                drawLine(tint, p(3f, 12f), p(6f, 12f), w, StrokeCap.Round)
                drawLine(tint, p(18f, 12f), p(21f, 12f), w, StrokeCap.Round)
            }
            // ---- 设置/会话信息用的统一线条图标（24x24 viewBox、1.8 线宽、圆端点）----
            XmIcon.User -> {
                drawCircle(tint, radius = 3.6f * u, center = p(12f, 8f), style = style)
                val path = Path().apply {
                    moveTo(5f * u, 20f * u)
                    cubicTo(6.6f * u, 16.2f * u, 9f * u, 14.4f * u, 12f * u, 14.4f * u)
                    cubicTo(15f * u, 14.4f * u, 17.4f * u, 16.2f * u, 19f * u, 20f * u)
                }
                drawPath(path, tint, style = style)
            }
            XmIcon.Bell -> {
                val path = Path().apply {
                    moveTo(6.5f * u, 16.5f * u)
                    lineTo(17.5f * u, 16.5f * u)
                }
                drawPath(path, tint, style = style)
                drawLine(tint, p(8.5f, 16.5f), p(8.5f, 11f), w, StrokeCap.Round)
                drawArc(
                    tint, startAngle = 180f, sweepAngle = 180f, useCenter = false,
                    topLeft = p(8.5f, 7.5f), size = Size(7f * u, 7f * u), style = style,
                )
                drawLine(tint, p(15.5f, 11f), p(15.5f, 16.5f), w, StrokeCap.Round)
                drawLine(tint, p(10.5f, 19.5f), p(13.5f, 19.5f), w, StrokeCap.Round)
            }
            XmIcon.Chip -> {
                drawRoundRect(
                    tint, topLeft = p(7f, 7f), size = Size(10f * u, 10f * u),
                    cornerRadius = CornerRadius(2f * u, 2f * u), style = style,
                )
                drawRoundRect(
                    tint, topLeft = p(10f, 10f), size = Size(4f * u, 4f * u),
                    cornerRadius = CornerRadius(1f * u, 1f * u), style = style,
                )
                listOf(9f, 12f, 15f).forEach { x ->
                    drawLine(tint, p(x, 4f), p(x, 7f), w, StrokeCap.Round)
                    drawLine(tint, p(x, 17f), p(x, 20f), w, StrokeCap.Round)
                    drawLine(tint, p(4f, x), p(7f, x), w, StrokeCap.Round)
                    drawLine(tint, p(17f, x), p(20f, x), w, StrokeCap.Round)
                }
            }
            XmIcon.Trash -> {
                drawLine(tint, p(4.5f, 7f), p(19.5f, 7f), w, StrokeCap.Round)
                val body = Path().apply {
                    moveTo(6.5f * u, 7f * u)
                    lineTo(6.5f * u, 18.5f * u)
                    cubicTo(6.5f * u, 19.6f * u, 7.4f * u, 20f * u, 8.5f * u, 20f * u)
                    lineTo(15.5f * u, 20f * u)
                    cubicTo(16.6f * u, 20f * u, 17.5f * u, 19.6f * u, 17.5f * u, 18.5f * u)
                    lineTo(17.5f * u, 7f * u)
                }
                drawPath(body, tint, style = style)
                val lid = Path().apply {
                    moveTo(9.5f * u, 7f * u)
                    lineTo(9.5f * u, 5f * u)
                    lineTo(14.5f * u, 5f * u)
                    lineTo(14.5f * u, 7f * u)
                }
                drawPath(lid, tint, style = style)
                drawLine(tint, p(10.2f, 11f), p(10.2f, 16.5f), w, StrokeCap.Round)
                drawLine(tint, p(13.8f, 11f), p(13.8f, 16.5f), w, StrokeCap.Round)
            }
            XmIcon.Chart -> {
                drawLine(tint, p(4.5f, 4.5f), p(4.5f, 19.5f), w, StrokeCap.Round)
                drawLine(tint, p(4.5f, 19.5f), p(19.5f, 19.5f), w, StrokeCap.Round)
                drawLine(tint, p(8.5f, 15.5f), p(8.5f, 11.5f), w, StrokeCap.Round)
                drawLine(tint, p(12f, 15.5f), p(12f, 8f), w, StrokeCap.Round)
                drawLine(tint, p(15.5f, 15.5f), p(15.5f, 12.5f), w, StrokeCap.Round)
            }
            XmIcon.Shield -> {
                val path = Path().apply {
                    moveTo(12f * u, 3.5f * u)
                    lineTo(18.5f * u, 6.3f * u)
                    lineTo(18.5f * u, 10.5f * u)
                    cubicTo(18.5f * u, 15.1f * u, 15.3f * u, 18f * u, 12f * u, 19.7f * u)
                    cubicTo(8.7f * u, 18f * u, 5.5f * u, 15.1f * u, 5.5f * u, 10.5f * u)
                    lineTo(5.5f * u, 6.3f * u)
                    close()
                }
                drawPath(path, tint, style = style)
                val check = Path().apply {
                    moveTo(9f * u, 12f * u)
                    lineTo(11.2f * u, 14.2f * u)
                    lineTo(15.5f * u, 10f * u)
                }
                drawPath(check, tint, style = style)
            }
            XmIcon.Clock -> {
                drawCircle(tint, radius = 8f * u, center = p(12f, 12f), style = style)
                drawLine(tint, p(12f, 7.5f), p(12f, 12.5f), w, StrokeCap.Round)
                drawLine(tint, p(12f, 12.5f), p(15.2f, 14.6f), w, StrokeCap.Round)
            }
            XmIcon.Book -> {
                val path = Path().apply {
                    moveTo(12f * u, 6.5f * u)
                    cubicTo(10f * u, 5.1f * u, 7.5f * u, 4.5f * u, 5f * u, 4.5f * u)
                    lineTo(5f * u, 17.5f * u)
                    cubicTo(7.5f * u, 17.5f * u, 10f * u, 18.1f * u, 12f * u, 19.5f * u)
                    cubicTo(14f * u, 18.1f * u, 16.5f * u, 17.5f * u, 19f * u, 17.5f * u)
                    lineTo(19f * u, 4.5f * u)
                    cubicTo(16.5f * u, 4.5f * u, 14f * u, 5.1f * u, 12f * u, 6.5f * u)
                    close()
                    moveTo(12f * u, 6.5f * u)
                    lineTo(12f * u, 19.5f * u)
                }
                drawPath(path, tint, style = style)
            }
            XmIcon.Heart -> {
                val path = Path().apply {
                    moveTo(12f * u, 20.5f * u)
                    cubicTo(8f * u, 17.6f * u, 4.5f * u, 14.6f * u, 4.5f * u, 10.5f * u)
                    cubicTo(4.5f * u, 7.8f * u, 6.6f * u, 6f * u, 8.8f * u, 6f * u)
                    cubicTo(10.4f * u, 6f * u, 11.4f * u, 7f * u, 12f * u, 8.2f * u)
                    cubicTo(12.6f * u, 7f * u, 13.6f * u, 6f * u, 15.2f * u, 6f * u)
                    cubicTo(17.4f * u, 6f * u, 19.5f * u, 7.8f * u, 19.5f * u, 10.5f * u)
                    cubicTo(19.5f * u, 14.6f * u, 16f * u, 17.6f * u, 12f * u, 20.5f * u)
                    close()
                }
                drawPath(path, tint, style = style)
            }
            XmIcon.Droplet -> {
                val path = Path().apply {
                    moveTo(12f * u, 3.5f * u)
                    cubicTo(15f * u, 7.5f * u, 18f * u, 9.7f * u, 18f * u, 13f * u)
                    cubicTo(18f * u, 16.3f * u, 15.3f * u, 19f * u, 12f * u, 19f * u)
                    cubicTo(8.7f * u, 19f * u, 6f * u, 16.3f * u, 6f * u, 13f * u)
                    cubicTo(6f * u, 9.7f * u, 9f * u, 7.5f * u, 12f * u, 3.5f * u)
                    close()
                }
                drawPath(path, tint, style = style)
            }
            XmIcon.Moon -> {
                val path = Path().apply {
                    moveTo(20f * u, 14.5f * u)
                    cubicTo(18.6f * u, 15.3f * u, 17f * u, 15.8f * u, 15.2f * u, 15.8f * u)
                    cubicTo(10f * u, 15.8f * u, 6.3f * u, 12.1f * u, 6.3f * u, 6.9f * u)
                    cubicTo(6.3f * u, 6.2f * u, 6.4f * u, 5.6f * u, 6.5f * u, 5f * u)
                    cubicTo(4.4f * u, 6.6f * u, 3.5f * u, 9.2f * u, 3.5f * u, 11.6f * u)
                    cubicTo(3.5f * u, 16.9f * u, 7.7f * u, 21.1f * u, 13f * u, 21.1f * u)
                    cubicTo(16.2f * u, 21.1f * u, 19.1f * u, 19.6f * u, 20f * u, 14.5f * u)
                    close()
                }
                drawPath(path, tint, style = style)
            }
            XmIcon.Font -> {
                drawLine(tint, p(5f, 6f), p(19f, 6f), w, StrokeCap.Round)
                drawLine(tint, p(12f, 6f), p(12f, 20f), w, StrokeCap.Round)
                drawLine(tint, p(8.5f, 20f), p(15.5f, 20f), w, StrokeCap.Round)
            }
            XmIcon.Play -> {
                val path = Path().apply {
                    moveTo(8.5f * u, 5.5f * u)
                    lineTo(19f * u, 12f * u)
                    lineTo(8.5f * u, 18.5f * u)
                    close()
                }
                drawPath(path, tint, style = style)
            }
            XmIcon.Smile -> {
                drawCircle(tint, radius = 8f * u, center = p(12f, 12f), style = style)
                drawCircle(tint, radius = 0.9f * u, center = p(9.3f, 10.2f))
                drawCircle(tint, radius = 0.9f * u, center = p(14.7f, 10.2f))
                val smile = Path().apply {
                    moveTo(8.5f * u, 14f * u)
                    cubicTo(10f * u, 16.2f * u, 14f * u, 16.2f * u, 15.5f * u, 14f * u)
                }
                drawPath(smile, tint, style = style)
            }
            XmIcon.Key -> {
                drawCircle(tint, radius = 3.5f * u, center = p(8f, 8f), style = style)
                drawLine(tint, p(10.5f, 10.5f), p(20f, 20f), w, StrokeCap.Round)
                drawLine(tint, p(17f, 17f), p(19f, 15f), w, StrokeCap.Round)
                drawLine(tint, p(14.5f, 14.5f), p(16.5f, 12.5f), w, StrokeCap.Round)
            }
            XmIcon.Download -> {
                drawLine(tint, p(12f, 4f), p(12f, 14f), w, StrokeCap.Round)
                drawLine(tint, p(8f, 10.5f), p(12f, 14.5f), w, StrokeCap.Round)
                drawLine(tint, p(16f, 10.5f), p(12f, 14.5f), w, StrokeCap.Round)
                drawLine(tint, p(5f, 19.5f), p(19f, 19.5f), w, StrokeCap.Round)
            }
            XmIcon.Compress -> {
                drawLine(tint, p(12f, 3f), p(12f, 9f), w, StrokeCap.Round)
                drawLine(tint, p(9f, 6f), p(12f, 9f), w, StrokeCap.Round)
                drawLine(tint, p(15f, 6f), p(12f, 9f), w, StrokeCap.Round)
                drawLine(tint, p(12f, 21f), p(12f, 15f), w, StrokeCap.Round)
                drawLine(tint, p(9f, 18f), p(12f, 15f), w, StrokeCap.Round)
                drawLine(tint, p(15f, 18f), p(12f, 15f), w, StrokeCap.Round)
            }
            XmIcon.Tag -> {
                val path = Path().apply {
                    moveTo(4f * u, 11.5f * u)
                    lineTo(4f * u, 4f * u)
                    lineTo(11.5f * u, 4f * u)
                    lineTo(21f * u, 13.5f * u)
                    lineTo(13.5f * u, 21f * u)
                    close()
                }
                drawPath(path, tint, style = style)
                drawCircle(tint, radius = 1.1f * u, center = p(8f, 8f), style = style)
            }
            XmIcon.Coin -> {
                drawCircle(tint, radius = 8f * u, center = p(12f, 12f), style = style)
                drawLine(tint, p(9f, 9.5f), p(12f, 12.5f), w, StrokeCap.Round)
                drawLine(tint, p(15f, 9.5f), p(12f, 12.5f), w, StrokeCap.Round)
                drawLine(tint, p(12f, 12.5f), p(12f, 16f), w, StrokeCap.Round)
            }
            // ---- 左侧边栏 ----
            XmIcon.Search -> {
                drawCircle(tint, radius = 6f * u, center = p(11f, 11f), style = style)
                drawLine(tint, p(15.5f, 15.5f), p(20f, 20f), w, StrokeCap.Round)
            }
            XmIcon.Close -> {
                drawLine(tint, p(6f, 6f), p(18f, 18f), w, StrokeCap.Round)
                drawLine(tint, p(18f, 6f), p(6f, 18f), w, StrokeCap.Round)
            }
            XmIcon.Stop -> {
                drawRoundRect(
                    tint,
                    topLeft = p(7f, 7f),
                    size = Size(10f * u, 10f * u),
                    cornerRadius = CornerRadius(1.8f * u, 1.8f * u),
                    style = style,
                )
            }
            XmIcon.Terminal -> {
                drawRoundRect(
                    tint, topLeft = p(3.5f, 5f), size = Size(17f * u, 14f * u),
                    cornerRadius = CornerRadius(2.5f * u, 2.5f * u), style = style,
                )
                val chevron = Path().apply {
                    moveTo(7f * u, 10f * u)
                    lineTo(9.5f * u, 12f * u)
                    lineTo(7f * u, 14f * u)
                }
                drawPath(chevron, tint, style = style)
                drawLine(tint, p(12f, 14.5f), p(16f, 14.5f), w, StrokeCap.Round)
            }
            XmIcon.Coffee -> {
                val cup = Path().apply {
                    moveTo(5f * u, 9f * u)
                    lineTo(15f * u, 9f * u)
                    lineTo(15f * u, 14f * u)
                    cubicTo(15f * u, 16.2f * u, 13.2f * u, 18f * u, 11f * u, 18f * u)
                    lineTo(9f * u, 18f * u)
                    cubicTo(6.8f * u, 18f * u, 5f * u, 16.2f * u, 5f * u, 14f * u)
                    close()
                }
                drawPath(cup, tint, style = style)
                drawArc(
                    tint, startAngle = -80f, sweepAngle = 180f, useCenter = false,
                    topLeft = p(14.4f, 10f), size = Size(4.6f * u, 4.6f * u), style = style,
                )
                drawLine(tint, p(4f, 20f), p(19f, 20f), w, StrokeCap.Round)
                drawLine(tint, p(9f, 6f), p(9f, 4f), w, StrokeCap.Round)
                drawLine(tint, p(12f, 6f), p(12f, 4f), w, StrokeCap.Round)
            }
            XmIcon.Warn -> {
                val path = Path().apply {
                    moveTo(12f * u, 3.5f * u)
                    lineTo(21f * u, 19.5f * u)
                    lineTo(3f * u, 19.5f * u)
                    close()
                }
                drawPath(path, tint, style = style)
                drawLine(tint, p(12f, 9f), p(12f, 14f), w, StrokeCap.Round)
                drawLine(tint, p(12f, 16.5f), p(12f, 17f), w, StrokeCap.Round)
            }
            XmIcon.Refresh -> {
                drawArc(
                    tint,
                    startAngle = -60f,
                    sweepAngle = 290f,
                    useCenter = false,
                    topLeft = p(5f, 5f),
                    size = Size(14f * u, 14f * u),
                    style = style,
                )
                val head = Path().apply {
                    moveTo(17.5f * u, 4.5f * u)
                    lineTo(19.2f * u, 8.2f * u)
                    lineTo(15.3f * u, 8.6f * u)
                }
                drawPath(head, tint, style = style)
            }
            XmIcon.Chat -> {
                val path = Path().apply {
                    moveTo(21f * u, 12f * u)
                    cubicTo(21f * u, 16.4f * u, 17f * u, 20f * u, 12f * u, 20f * u)
                    cubicTo(10.6f * u, 20f * u, 9.3f * u, 19.7f * u, 8.2f * u, 19.1f * u)
                    lineTo(4f * u, 20f * u)
                    lineTo(5f * u, 16.2f * u)
                    cubicTo(4.4f * u, 15f * u, 4f * u, 13.6f * u, 4f * u, 12f * u)
                    cubicTo(4f * u, 7.6f * u, 8f * u, 4f * u, 13f * u, 4f * u)
                    cubicTo(17f * u, 4f * u, 21f * u, 7.6f * u, 21f * u, 12f * u)
                    close()
                }
                drawPath(path, tint, style = style)
            }
        }
    }
}

/** 44x44 的可点图标（无障碍最小点击区），带 contentDescription */
@Composable
fun IconTap(
    icon: XmIcon,
    onClick: () -> Unit,
    desc: String,
    tint: Color = LocalXmColors.current.ink,
    iconSize: Dp = 21.dp,
) {
    val tapContext = androidx.compose.ui.platform.LocalContext.current
    Box(
        modifier = Modifier
            .size(XmDimens.touch)
            .clip(CircleShape)
            .clickable { runCatching { XmHaptics.press(tapContext) }; onClick() }
            .semantics { contentDescription = desc },
        contentAlignment = Alignment.Center,
    ) {
        LineIcon(icon, tint, size = iconSize)
    }
}

/** 顶栏：返回/左图标 + 标题 + 标题小注 + 右侧动作（照设计 2.0：16sp 标题、52~56dp 高） */
@Composable
fun XmTopBar(
    title: String,
    titleNote: String? = null,
    onBack: (() -> Unit)? = null,
    leading: (@Composable () -> Unit)? = null,
    trailing: (@Composable RowScope.() -> Unit)? = null,
) {
    val c = LocalXmColors.current
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .statusBarsPadding()
            .height(54.dp)
            .padding(horizontal = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        when {
            onBack != null -> IconTap(XmIcon.Back, onBack, "返回")
            leading != null -> leading()
            else -> Spacer(Modifier.width(XmDimens.touch))
        }
        Row(
            modifier = Modifier
                .weight(1f)
                .padding(start = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                title,
                fontSize = 20.sp,
                fontWeight = FontWeight.Medium,
                letterSpacing = 0.3.sp,
                color = c.ink,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            if (titleNote != null) {
                Spacer(Modifier.width(6.dp))
                Text(titleNote, fontSize = 12.sp, color = c.inkSoft, maxLines = 1)
            }
        }
        if (trailing != null) trailing()
    }
}

/** 主按钮：墨色底 + 米白字，加载态显示「连接中…」 */
@Composable
fun PrimaryButton(
    text: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    loading: Boolean = false,
    loadingText: String = "连接中…",
) {
    val c = LocalXmColors.current
    val context = androidx.compose.ui.platform.LocalContext.current
    Box(
        modifier = modifier
            .fillMaxWidth()
            .height(40.dp),
        contentAlignment = Alignment.Center,
    ) {
        Row(
            modifier = Modifier
                .clip(androidx.compose.foundation.shape.CircleShape)
                .background(c.accent)
                .clickable(enabled = !loading) { runCatching { XmHaptics.press(context) }; onClick() }
                .padding(horizontal = 32.dp, vertical = 9.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.Center,
        ) {
            if (loading) {
                CircularProgressIndicator(
                    modifier = Modifier.size(18.dp),
                    color = c.bg,
                    strokeWidth = 2.dp,
                )
                Spacer(Modifier.width(10.dp))
                Text(loadingText, fontSize = XmType.title, fontWeight = FontWeight.SemiBold, color = c.bg)
            } else {
                Text(text, fontSize = XmType.title, fontWeight = FontWeight.SemiBold, color = c.bg)
            }
        }
    }
}

/** 卡片：白底 + 轻阴影 + 16dp 圆角 */
@Composable
fun XmCard(modifier: Modifier = Modifier, content: @Composable () -> Unit) {
    val c = LocalXmColors.current
    val shape = RoundedCornerShape(XmDimens.cardRadius)
    Box(
        modifier = modifier
            .fillMaxWidth()
            .shadow(2.dp, shape, ambientColor = c.shadow, spotColor = c.shadow)
            .clip(shape)
            .background(c.card),
    ) {
        content()
    }
}

@Composable
fun XmDivider() {
    val c = LocalXmColors.current
    Box(Modifier.fillMaxWidth().height(1.dp).background(c.line))
}

/** 设置行/会话信息行左侧图标：圆角矩形底（#F7EFE2）+ 黑色线条图标（统一 1.8 线宽）。 */
@Composable
fun XmIconTile(icon: XmIcon, size: Dp = 34.dp, tint: Color = LocalXmColors.current.iconFg) {
    val c = LocalXmColors.current
    Box(
        Modifier
            .size(size)
            .clip(RoundedCornerShape(10.dp))
            .background(c.iconBg),
        contentAlignment = Alignment.Center,
    ) {
        LineIcon(icon, tint, size = size * 0.56f, stroke = 1.8.dp)
    }
}

/** 按设置行/会话信息行的中文标签自动配线条图标（统一风格，调用点不用到处传 icon）。 */
fun xmIconForLabel(label: String): XmIcon? = when (label) {
    "小满", "她叫", "我说的" -> XmIcon.User
    "样子", "主题", "颜色" -> XmIcon.Droplet
    "主动", "她想找我时", "重要的事" -> XmIcon.Bell
    "引擎与模型", "引擎", "内置引擎" -> XmIcon.Chip
    "数据", "清空对话", "清空记忆与日记" -> XmIcon.Trash
    "用量", "本会话消息" -> XmIcon.Chart
    "权限" -> XmIcon.Shield
    "性格", "模型" -> XmIcon.Sparkle
    "心情规则", "什么时候可以找我" -> XmIcon.Clock
    "记得我" -> XmIcon.Heart
    "她的日记" -> XmIcon.Book
    "夜间", "现在深色" -> XmIcon.Moon
    "字体大小", "文字量" -> XmIcon.Font
    "动画" -> XmIcon.Play
    "她说的" -> XmIcon.Smile
    "模型密钥" -> XmIcon.Key
    "导出日志", "导出日志 ZIP" -> XmIcon.Download
    "压缩以上对话" -> XmIcon.Compress
    "上下文用量" -> XmIcon.Tag
    "Token 用量", "账号与余额" -> XmIcon.Coin
    "更多" -> XmIcon.Menu
    "她怎么叫你" -> XmIcon.User
    "说话风格" -> XmIcon.Chat
    "心情句" -> XmIcon.Clock
    "第一句话" -> XmIcon.Chat
    "多久可以找一次" -> XmIcon.Clock
    "关于" -> XmIcon.Heart
    // 三级页的选项也统一配图标（按标题自动对上）
    "像猫", "像朋友", "像家人", "安静", "自己写" -> XmIcon.Sparkle
    "记得我说过的事、我的偏好、我的心情", "什么都不记" -> XmIcon.Heart
    "写（她写给自己看，我偶尔能翻）", "不写" -> XmIcon.Book
    "米白 / 奶油白", "浅黄", "暖灰" -> XmIcon.Droplet
    "手动切换", "跟随系统", "常亮（不切夜间）" -> XmIcon.Moon
    "小", "正常", "大", "很大" -> XmIcon.Font
    "不要", "很轻", "适中", "多一些" -> XmIcon.Play
    "随时（看它心情）", "只在出事时", "白天不打扰，晚上可以", "别主动找我" -> XmIcon.Clock
    "本地（手机）", "服务器", "自动（本地优先）" -> XmIcon.Chip
    "仅可查看", "工作区内修改", "完全权限" -> XmIcon.Shield
    else -> null
}

/** 线条风开关：圆角矩形轨道 + 圆形滑块（替代 Material3 Switch，跟图标风格统一）。 */
@Composable
fun XmLineSwitch(checked: Boolean, onCheckedChange: (Boolean) -> Unit) {
    val c = LocalXmColors.current
    val switchLineContext = androidx.compose.ui.platform.LocalContext.current
    val shape = RoundedCornerShape(13.dp)
    val knob by animateDpAsState(targetValue = if (checked) 17.dp else 2.dp, label = "knob")
    Box(
        Modifier
            .size(38.dp, 22.dp)
            .clip(shape)
            .background(if (checked) c.accent else c.iconBg)
            .border(1.5.dp, if (checked) c.accent else c.line, shape)
            .clickable(
                indication = null,
                interactionSource = androidx.compose.foundation.interaction.MutableInteractionSource(),
            ) {
                runCatching { XmHaptics.toggle(switchLineContext) }
                onCheckedChange(!checked)
            },
    ) {
        Box(
            Modifier
                .offset(x = knob, y = 2.dp)
                .size(18.dp)
                .clip(CircleShape)
                .background(if (checked) Color.White else c.inkSoft),
        )
    }
}

// ---------------------------------------------------------------------------
// 设置页分层用的块（照 xiaoman-settings-preview.html 的 .grp/.item/.opt/.chip）
// ---------------------------------------------------------------------------

/** 设置页的一组：C2 近卡紧凑——组不再包整块卡片，行各自是小卡，行间距 4dp。 */
@Composable
fun XmGroup(modifier: Modifier = Modifier, content: @Composable ColumnScope.() -> Unit) {
    Column(
        modifier = modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(4.dp),
        content = content,
    )
}

/** 分组上方的小字标签 */
@Composable
fun XmGroupLabel(text: String, modifier: Modifier = Modifier) {
    val c = LocalXmColors.current
    Text(
        text,
        fontSize = 11.sp,
        color = c.groupLabel,
        letterSpacing = 1.4.sp,
        modifier = modifier.padding(start = 16.dp, top = 14.dp, bottom = 4.dp),
    )
}

/** 设置行：左标签（可带小字）+ 右值/箭头，整行可点（高度 >= 48dp） */
@Composable
fun XmNavRow(
    label: String,
    value: String? = null,
    sub: String? = null,
    chevron: Boolean = true,
    onClick: (() -> Unit)? = null,
    trailing: (@Composable RowScope.() -> Unit)? = null,
    divider: Boolean = true,
    icon: XmIcon? = xmIconForLabel(label),
) {
    val c = LocalXmColors.current
    val shape = RoundedCornerShape(13.dp)
    Column(Modifier.fillMaxWidth()) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .clip(shape)
                .background(c.card)
                .border(1.dp, c.line, shape)
                .then(if (onClick != null) Modifier.xmClickable { onClick() } else Modifier)
                .heightIn(min = 56.dp)
                .padding(horizontal = 15.dp, vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            if (icon != null) {
                XmIconTile(icon)
                Spacer(Modifier.width(11.dp))
            }
            Column(Modifier.weight(1f)) {
                Text(
                    label,
                    fontSize = 15.5.sp,
                    fontWeight = FontWeight.Medium,
                    color = c.ink,
                    maxLines = 1,
                    softWrap = false,
                    overflow = TextOverflow.Ellipsis,
                )
                if (sub != null) {
                    Text(
                        sub,
                        fontSize = 11.5.sp,
                        lineHeight = 15.5.sp,
                        color = c.inkSoft,
                        modifier = Modifier.padding(top = 3.dp).fillMaxWidth(),
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
            if (trailing != null) {
                trailing()
            } else {
                if (value != null) {
                    Text(
                        value,
                        fontSize = 13.sp,
                        color = c.inkSoft,
                        modifier = Modifier.padding(start = 10.dp).widthIn(max = 150.dp),
                        maxLines = 1,
                        softWrap = false,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
                if (chevron) {
                    Spacer(Modifier.width(2.dp))
                    LineIcon(XmIcon.ChevronRight, c.inkSoft.copy(alpha = 0.4f), size = 13.dp, stroke = 1.6.dp)
                }
            }
        }
    }
}

/** 开关行：整行可点，开关在右侧 */
@Composable
fun XmSwitchRow(
    label: String,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit,
    sub: String? = null,
    divider: Boolean = true,
    icon: XmIcon? = xmIconForLabel(label),
) {
    val c = LocalXmColors.current
    val switchContext = androidx.compose.ui.platform.LocalContext.current
    val shape = RoundedCornerShape(13.dp)
    Column(Modifier.fillMaxWidth()) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .clip(shape)
                .background(c.card)
                .border(1.dp, c.line, shape)
                .clickable {
                    runCatching { XmHaptics.toggle(switchContext) }
                    onCheckedChange(!checked)
                }
                .heightIn(min = 56.dp)
                .padding(horizontal = 15.dp, vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            if (icon != null) {
                XmIconTile(icon)
                Spacer(Modifier.width(11.dp))
            }
            Column(Modifier.weight(1f)) {
                Text(label, fontSize = 15.5.sp, fontWeight = FontWeight.Medium, color = c.ink, maxLines = 1, softWrap = false, overflow = TextOverflow.Ellipsis)
                if (sub != null) {
                    Text(sub, fontSize = 11.5.sp, lineHeight = 15.5.sp, color = c.inkSoft, modifier = Modifier.padding(top = 2.dp).fillMaxWidth(), maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
            }
            Spacer(Modifier.width(10.dp))
            XmLineSwitch(checked, onCheckedChange)
        }
    }
}

/** 三级页的单选项：白底描边卡片，选中时主色描边 + 淡光圈（照设计稿的 .opt.sel） */
@Composable
fun XmOptionRow(
    title: String,
    note: String? = null,
    selected: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    icon: XmIcon? = xmIconForLabel(title),
) {
    val c = LocalXmColors.current
    val shape = RoundedCornerShape(XmDimens.fieldRadius)
    Row(
        modifier = modifier
            .fillMaxWidth()
            .padding(horizontal = 15.dp, vertical = 2.dp)
            .clip(shape)
            .then(
                if (selected) {
                    Modifier.border(1.5.dp, c.accent, shape)
                        .shadow(6.dp, shape, ambientColor = c.accent.copy(alpha = 0.25f), spotColor = c.accent.copy(alpha = 0.25f))
                } else {
                    Modifier.border(1.dp, c.line, shape)
                },
            )
            .background(c.card)
            .clickable(onClick = onClick)
            .padding(horizontal = 13.dp, vertical = 7.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (icon != null) {
            XmIconTile(icon)
            Spacer(Modifier.width(11.dp))
        }
        Column(Modifier.weight(1f)) {
            Text(title, fontSize = 12.5.sp, color = c.ink)
            if (note != null) {
                Text(note, fontSize = 10.5.sp, color = c.inkSoft, modifier = Modifier.padding(top = 2.dp))
            }
        }
        if (selected) {
            LineIcon(XmIcon.Check, c.accent, size = 19.dp, stroke = 2.2.dp)
        }
    }
}

/** 可选小胶囊（颜色页的「圆角大/小」「有尾巴/无尾巴」） */
@Composable
fun XmChip(text: String, selected: Boolean, onClick: () -> Unit) {
    val c = LocalXmColors.current
    val shape = RoundedCornerShape(20.dp)
    Box(
        modifier = Modifier
            .clip(shape)
            .background(if (selected) c.ink else c.card)
            .border(1.dp, if (selected) c.ink else c.line, shape)
            .clickable(onClick = onClick)
            .padding(horizontal = 15.dp, vertical = 8.dp),
    ) {
        Text(text, fontSize = 13.sp, color = if (selected) c.bg else c.inkSoft)
    }
}

/** 页面里的小字说明（照设计稿 .note） */
@Composable
fun XmNote(text: String, modifier: Modifier = Modifier) {
    val c = LocalXmColors.current
    Text(
        text,
        fontSize = 13.sp,
        lineHeight = 20.8.sp,
        color = c.inkSoft,
        modifier = modifier.padding(horizontal = 22.dp, vertical = 12.dp),
    )
}

/** 统一按下反馈：缩放 0.97 + 120ms，点击区 >=48dp 由调用方保证。 */
fun Modifier.xmClickable(scaleDown: Float = 0.97f, onClick: () -> Unit): Modifier = composed {
    val interaction = remember { androidx.compose.foundation.interaction.MutableInteractionSource() }
    val pressed by interaction.collectIsPressedAsState()
    val scale by animateFloatAsState(if (pressed) scaleDown else 1f, tween(120), label = "press")
    this
        .graphicsLayer { scaleX = scale; scaleY = scale }
        .clickable(
            interactionSource = interaction,
            indication = LocalIndication.current,
            onClick = onClick,
        )
}

/** 行内小胶囊按钮（右侧对齐，不再全宽大黑条）。 */
@Composable
fun XmPillButton(
    text: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    danger: Boolean = false,
    enabled: Boolean = true,
) {
    val c = LocalXmColors.current
    val context = androidx.compose.ui.platform.LocalContext.current
    Text(
        text,
        fontSize = 12.5.sp,
        fontWeight = FontWeight.Medium,
        color = if (enabled) (if (danger) c.danger else c.accent) else c.inkSoft.copy(alpha = 0.5f),
        modifier = modifier
            .clip(RoundedCornerShape(11.dp))
            .background(if (danger) c.warnBg else c.accentSoft)
            .then(if (enabled) Modifier.clickable { XmHaptics.press(context); onClick() } else Modifier)
            .padding(horizontal = 13.dp, vertical = 7.dp),
    )
}

/** 设置页操作按钮：右侧小胶囊（保留旧 API，其他页面自动变轻）。 */
@Composable
fun XmSettingButton(
    text: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    danger: Boolean = false,
    enabled: Boolean = true,
) {
    Row(modifier = modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
        XmPillButton(text, onClick, danger = danger, enabled = enabled)
    }
}

