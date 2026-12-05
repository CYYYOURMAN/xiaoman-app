package com.xiaoman.app

import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.foundation.shape.RoundedCornerShape

/**
 * 小满 · 设计 2.0 token（照 /srv/aihub/crates/hub/static/xiaoman-design2-preview.html）
 *
 * 规则：正文里不许出现新的十六进制；所有颜色只能从 XmColors 取，圆角/字号只从 XmDimens/XmType 取。
 * 配色三档（米白/浅黄/暖灰）× 日间/夜间；夜间一律深灰底柔白字。
 */
enum class XmPalette(val key: String, val label: String) {
    Honey("honey", "蜂蜜"),
    Cream("cream", "米白"),
    Sakura("sakura", "樱花粉"),
    Sky("sky", "天蓝"),
    Matcha("matcha", "抹茶"),
    WarmGray("warmgray", "暖灰");

    companion object {
        fun of(key: String?): XmPalette = entries.firstOrNull { it.key == key } ?: Honey
    }
}

/** 夜间（设置 → 样子 → 夜间）：手动 / 跟随系统 / 常亮。 */
enum class XmNightMode(val key: String, val label: String, val note: String) {
    Manual("manual", "手动切换", "自己选什么时候深色"),
    FollowSystem("system", "跟随系统", "手机深色它就深色"),
    AlwaysLight("off", "常亮（不切夜间）", "永远米白，不切深色");

    companion object {
        fun of(key: String?): XmNightMode = entries.firstOrNull { it.key == key } ?: Manual
    }
}

/** 字体四档（设置 → 样子 → 字体大小）。只影响 sp，不动 dp（全局 LocalDensity.fontScale）。 */
enum class XmFontSize(val factor: Float, val label: String, val note: String = "") {
    Small(0.9f, "小", "一屏看更多"),
    Normal(1.0f, "正常", ""),
    Large(1.14f, "大", "不费眼"),
    Huge(1.3f, "很大", "给长辈用");

    companion object {
        fun of(name: String?): XmFontSize = entries.firstOrNull { it.name == name } ?: Normal
    }
}

/** 动画四档（设置 → 样子 → 动画）；scale 用于消息浮现/眨眼/抽屉速度。 */
enum class XmAnimLevel(val key: String, val label: String, val scale: Float) {
    None("none", "不要", 0f),
    Light("light", "很轻", 0.45f),
    Medium("medium", "适中", 0.7f),
    More("more", "多一些", 1f);

    val animations: Boolean get() = this != None

    companion object {
        fun of(key: String?): XmAnimLevel = entries.firstOrNull { it.key == key } ?: More
    }
}

@Immutable
data class XmColors(
    val bg: Color,          // 页面底（米白 #FBF7F1）
    val card: Color,        // 卡片底（白）
    val bubbleMe: Color,    // 我的气泡（暖橙淡 #F7E9DC）
    val bubbleIt: Color,    // 她的气泡（白）
    val ink: Color,         // 墨色正文
    val inkSoft: Color,     // 次要文字（时间/心情句）
    val line: Color,        // 分隔线
    val boxBg: Color,       // 输入框底
    val sendBg: Color,      // 发送键/强调块
    val sendFg: Color,      // 发送键图标
    val accent: Color,      // 主色暖橙 #E0A06E
    val accentSoft: Color,  // 浅色强调（气泡/强调块）
    val iconBg: Color,      // 设置行图标圆角矩形的底（#F7EFE2）
    val iconFg: Color,      // 线条图标/引擎页图标（#6B5B45）
    val success: Color,     // 运行中绿点（#6FA07A）
    val warn: Color,        // 安全模式文字（#A9764C）
    val warnBg: Color,      // 安全模式提示条底（#F7EDE0）
    val warnLine: Color,    // 安全模式提示条边（#E8D2B4）
    val consoleBg: Color,   // 引擎日志控制台底（#2B2824）
    val consoleFg: Color,   // 引擎日志控制台字（#C9C2B6）
    val shadow: Color,      // 柔阴影
    val scrim: Color,       // 抽屉遮罩
    val danger: Color,      // 清空/危险
    val isNight: Boolean,
    val bubbleMeText: Color = ink,       // 我的气泡文字（蜂蜜 C2 #5C4322）
    val bubbleMeLine: Color = line,      // 我的气泡描边
    val groupLabel: Color = inkSoft,     // 分组标签文字
    val pillFg: Color = inkSoft,         // 思考/工具 pill 文字
)

private fun honeyColors() = XmColors(
    bg = Color(0xFFF7F0E1),
    card = Color(0xFFFFF8EC),
    bubbleMe = Color(0xFFF6E3C3),
    bubbleIt = Color(0xFFFFF8EC),
    ink = Color(0xFF33291F),
    inkSoft = Color(0xFF93826C),
    line = Color(0xFFF2E5CE),
    boxBg = Color(0xFFFFF8EC),
    sendBg = Color(0xFFD9922F),
    sendFg = Color(0xFFFFF8EC),
    accent = Color(0xFFD9922F),
    accentSoft = Color(0xFFF5EAD6),
    iconBg = Color(0xFFF5EAD6),
    iconFg = Color(0xFF7A6242),
    success = Color(0xFF6FA07A),
    warn = Color(0xFFA9764C),
    warnBg = Color(0xFFF7EDE0),
    warnLine = Color(0xFFE8D2B4),
    consoleBg = Color(0xFF2B2824),
    consoleFg = Color(0xFFC9C2B6),
    shadow = Color(0x1433291F),
    scrim = Color(0x55282418),
    danger = Color(0xFFA34A3A),
    isNight = false,
    bubbleMeText = Color(0xFF5C4322),
    bubbleMeLine = Color(0xFFEDD5AC),
    groupLabel = Color(0xFFB08A52),
    pillFg = Color(0xFFA3906F),
)

private fun creamColors() = XmColors(
    bg = Color(0xFFFBF7F1),
    card = Color(0xFFFFFFFF),
    bubbleMe = Color(0xFFF7E9DC),
    bubbleIt = Color(0xFFFFFFFF),
    ink = Color(0xFF3D3630),
    inkSoft = Color(0xFF9A9186),
    line = Color(0xFFEFE7DA),
    boxBg = Color(0xFFFFFFFF),
    sendBg = Color(0xFFE0A06E),
    sendFg = Color(0xFFFFFFFF),
    accent = Color(0xFFE0A06E),
    accentSoft = Color(0xFFF7E9DC),
    iconBg = Color(0xFFF7EFE2),
    iconFg = Color(0xFF6B5B45),
    success = Color(0xFF6FA07A),
    warn = Color(0xFFA9764C),
    warnBg = Color(0xFFF7EDE0),
    warnLine = Color(0xFFE8D2B4),
    consoleBg = Color(0xFF2B2824),
    consoleFg = Color(0xFFC9C2B6),
    shadow = Color(0x1F3D3630),
    scrim = Color(0x55282418),
    danger = Color(0xFFA34A3A),
    isNight = false,
)

private fun sakuraColors() = XmColors(
    bg = Color(0xFFFBF1F2),
    card = Color(0xFFFFFCFC),
    bubbleMe = Color(0xFFF9E3E6),
    bubbleIt = Color(0xFFFFFCFC),
    ink = Color(0xFF3D3033),
    inkSoft = Color(0xFFA08A90),
    line = Color(0xFFF0DEE2),
    boxBg = Color(0xFFFFFCFC),
    sendBg = Color(0xFFE08A9B),
    sendFg = Color(0xFFFFFFFF),
    accent = Color(0xFFE08A9B),
    accentSoft = Color(0xFFF9E3E6),
    iconBg = Color(0xFFFBEFF1),
    iconFg = Color(0xFF7A5A62),
    success = Color(0xFF6FA07A),
    warn = Color(0xFFA9764C),
    warnBg = Color(0xFFF7EDE0),
    warnLine = Color(0xFFE8D2B4),
    consoleBg = Color(0xFF2B2824),
    consoleFg = Color(0xFFC9C2B6),
    shadow = Color(0x1F3D3033),
    scrim = Color(0x55282418),
    danger = Color(0xFFA34A3A),
    isNight = false,
)

private fun skyColors() = XmColors(
    bg = Color(0xFFF1F7FB),
    card = Color(0xFFFFFFFF),
    bubbleMe = Color(0xFFDFEDF7),
    bubbleIt = Color(0xFFFFFFFF),
    ink = Color(0xFF303A42),
    inkSoft = Color(0xFF82929E),
    line = Color(0xFFDCE8F0),
    boxBg = Color(0xFFFFFFFF),
    sendBg = Color(0xFF6FA5C9),
    sendFg = Color(0xFFFFFFFF),
    accent = Color(0xFF6FA5C9),
    accentSoft = Color(0xFFDFEDF7),
    iconBg = Color(0xFFEDF5FA),
    iconFg = Color(0xFF4F6B7E),
    success = Color(0xFF6FA07A),
    warn = Color(0xFFA9764C),
    warnBg = Color(0xFFF7EDE0),
    warnLine = Color(0xFFE8D2B4),
    consoleBg = Color(0xFF22282D),
    consoleFg = Color(0xFFC9D2D8),
    shadow = Color(0x1F303A42),
    scrim = Color(0x55282418),
    danger = Color(0xFFA34A3A),
    isNight = false,
)

private fun matchaColors() = XmColors(
    bg = Color(0xFFF3F7EF),
    card = Color(0xFFFFFFFF),
    bubbleMe = Color(0xFFE4EFDC),
    bubbleIt = Color(0xFFFFFFFF),
    ink = Color(0xFF333D30),
    inkSoft = Color(0xFF879181),
    line = Color(0xFFDFEAD6),
    boxBg = Color(0xFFFFFFFF),
    sendBg = Color(0xFF86A86E),
    sendFg = Color(0xFFFFFFFF),
    accent = Color(0xFF86A86E),
    accentSoft = Color(0xFFE4EFDC),
    iconBg = Color(0xFFEFF6E9),
    iconFg = Color(0xFF5A6B4E),
    success = Color(0xFF6FA07A),
    warn = Color(0xFFA9764C),
    warnBg = Color(0xFFF7EDE0),
    warnLine = Color(0xFFE8D2B4),
    consoleBg = Color(0xFF242A21),
    consoleFg = Color(0xFFC9D2C2),
    shadow = Color(0x1F333D30),
    scrim = Color(0x55282418),
    danger = Color(0xFFA34A3A),
    isNight = false,
)

private fun warmGrayColors() = XmColors(
    bg = Color(0xFFF4F1EC),
    card = Color(0xFFFCFAF7),
    bubbleMe = Color(0xFFEAE4DA),
    bubbleIt = Color(0xFFFCFAF7),
    ink = Color(0xFF3B3732),
    inkSoft = Color(0xFF8F8880),
    line = Color(0xFFE3DCD2),
    boxBg = Color(0xFFFCFAF7),
    sendBg = Color(0xFFC98F5F),
    sendFg = Color(0xFFFCFAF7),
    accent = Color(0xFFC98F5F),
    accentSoft = Color(0xFFEAE4DA),
    iconBg = Color(0xFFF1EADF),
    iconFg = Color(0xFF6B625A),
    success = Color(0xFF6FA07A),
    warn = Color(0xFFA9764C),
    warnBg = Color(0xFFF7EDE0),
    warnLine = Color(0xFFE8D2B4),
    consoleBg = Color(0xFF2B2824),
    consoleFg = Color(0xFFC9C2B6),
    shadow = Color(0x1F3B3732),
    scrim = Color(0x55282418),
    danger = Color(0xFFA34A3A),
    isNight = false,
)

private fun nightColors() = XmColors(
    bg = Color(0xFF2B2824),
    card = Color(0xFF322E28),
    bubbleMe = Color(0xFF3A352E),
    bubbleIt = Color(0xFF322E28),
    ink = Color(0xFFECE5D8),
    inkSoft = Color(0xFFA0978A),
    line = Color(0xFF403A32),
    boxBg = Color(0xFF322E28),
    sendBg = Color(0xFFE0A06E),
    sendFg = Color(0xFF2B2824),
    accent = Color(0xFFE0A06E),
    accentSoft = Color(0xFF3F372E),
    iconBg = Color(0xFF3A332B),
    iconFg = Color(0xFFE0D6C8),
    success = Color(0xFF7FBF8B),
    warn = Color(0xFFD9A97A),
    warnBg = Color(0xFF3A3126),
    warnLine = Color(0xFF4A3D2E),
    consoleBg = Color(0xFF1F1C19),
    consoleFg = Color(0xFFC9C2B6),
    shadow = Color(0x33000000),
    scrim = Color(0x99000000),
    danger = Color(0xFFD98A78),
    isNight = true,
)

val XmLight: XmColors = creamColors()

fun xmColors(palette: XmPalette, night: Boolean): XmColors = when {
    night -> nightColors()
    palette == XmPalette.Honey -> honeyColors()
    palette == XmPalette.Sakura -> sakuraColors()
    palette == XmPalette.Sky -> skyColors()
    palette == XmPalette.Matcha -> matchaColors()
    palette == XmPalette.WarmGray -> warmGrayColors()
    else -> creamColors()
}

val LocalXmColors = staticCompositionLocalOf { XmLight }

/** 气泡圆角样式（设置 → 样子 → 颜色：圆角大/小、有尾巴/无尾巴）。 */
@Immutable
data class XmBubbleStyle(val radius: Dp = 20.dp, val tail: Dp = 6.dp)

val LocalXmBubbleStyle = staticCompositionLocalOf { XmBubbleStyle() }

/** 气泡形状：她左下小尾巴 / 我右下小尾巴；无尾巴时四角同半径。 */
@Composable
fun bubbleShape(fromMe: Boolean): RoundedCornerShape {
    val style = LocalXmBubbleStyle.current
    return RoundedCornerShape(
        topStart = style.radius,
        topEnd = style.radius,
        bottomEnd = if (fromMe) style.tail else style.radius,
        bottomStart = if (fromMe) style.radius else style.tail,
    )
}

object XmDimens {
    val bubbleRadius = 18.dp
    val bubbleTail = 6.dp
    val cardRadius = 16.dp
    val fieldRadius = 12.dp
    val composerRadius = 22.dp
    val groupRadius = 18.dp
    val touch = 44.dp
}

object XmType {
    val logo = 26.sp
    val title = 16.sp
    val body = 15.sp
    val bodyLine = 24.sp
    val secondary = 14.sp
    val caption = 12.sp
    val timestamp = 10.sp
    val mood = 13.sp
    val item = 15.sp
    val itemValue = 13.sp
}
