package com.example.theremin.content

import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.pico.spatial.ui.design.ColorScheme
import com.pico.spatial.ui.design.PicoTheme
import com.pico.spatial.ui.design.Text

// ───── 视觉基调 ─────
// 面板照着乐器本身做:深胡桃木的机箱、黄铜的包边、象牙色的刻度字、机箱上那颗绿色指示灯。
// 明暗关系分三层:最底下是"一块厚木板"(背景渐变 + 一圈 1dp 铜线 + 四角螺丝),
// 中间一层是"挖进去的读数格"(比底色深、靠一条上高光显出厚度),
// 最上面一层是"黄铜按钮"和状态灯 —— 一眼能分出哪里能点、哪里只是读数。
// 之前那块浅色纸面会跟房间里的灰白背景糊在一起,所以整块改成深色,让它在任何房间纹理前都是实体。

/** 控制台的全部颜色。亮部只留给黄铜和状态灯,其余都收在暖褐色里,不抢乐器的风头。 */
internal object ConsoleColor {
    /** 面板底色:上浅下深,像一块被顶光照着的木头。 */
    val backgroundTop = Color(0xFF241C16)
    val backgroundBottom = Color(0xFF14100D)

    /** 读数格 / 次按钮的表面。 */
    val surface = Color(0xFF2A211A)
    val surfaceRaised = Color(0xFF342820)

    /** 黄铜:按钮、包边、强调数值。 */
    val brass = Color(0xFFC9A35C)
    val brassBright = Color(0xFFE7CA8E)

    /** 主文字:暖象牙;次级文字依次变浅。 */
    val ivory = Color(0xFFF4EBD9)
    val dim = Color(0xFFBCAF9A)

    /**
     * 辅助文字。原来 #91836F 在读数格底(#2A211A)上只有约 4.4:1,11–12sp 的"状态字"
     * 在 VR 贴图里会明显发灰;提到 #A1937E 后约 5.2:1。
     */
    val muted = Color(0xFFA1937E)
    val faint = Color(0xFF6D6153)

    /** 黄铜按钮上的字(近黑)。 */
    val onBrass = Color(0xFF241A10)

    /** 状态灯:绿;警示:铜红。 */
    val lamp = Color(0xFF7FD07F)
    val danger = Color(0xFFE28C6B)
    val dangerSurface = Color(0xFF3A231B)
}

/** 面板圆角与内边距。 */
internal val CONSOLE_RADIUS = 28.dp
internal val CONSOLE_TILE_RADIUS = 14.dp

/** 主文字样式:显示级的粗体,标题用。 */
@Composable
internal fun consoleTitleStyle(): TextStyle =
    PicoTheme.typography.displaySmall.copy(fontWeight = FontWeight.Bold, letterSpacing = 0.sp)

/** 小节标题:比正文重一档,用来分块。 */
@Composable
internal fun consoleSectionStyle(): TextStyle =
    PicoTheme.typography.titleSmall.copy(fontWeight = FontWeight.SemiBold, letterSpacing = 0.4.sp)

/** 数值样式:等宽数字,读数跳动时不会左右抖。 */
@Composable
internal fun consoleValueStyle(): TextStyle =
    PicoTheme.typography.titleMedium.copy(fontSize = 14.sp, letterSpacing = 0.sp, fontFeatureSettings = "tnum")

/** 小标签 / 说明。 */
@Composable
internal fun consoleCaptionStyle(): TextStyle =
    PicoTheme.typography.bodySmall.copy(letterSpacing = 0.2.sp)

/**
 * 把面板内容的 density 整体放大 [scale] 倍。
 *
 * 面板自身的像素尺寸也按同样倍数放大(见 `HUD_WIDTH_DP` / `HUD_HEIGHT_DP`),所以内容仍然按
 * 600×480 的逻辑 dp 排版,但每个 dp / sp 在真机上占的物理尺寸变大,字和按钮一起变大。
 * 和 `graphicsLayer` 拉伸不同,这里是重新按更大字号排版和渲染,不会变糊。
 */
@Composable
internal fun ScaledDensity(scale: Float, content: @Composable () -> Unit) {
    val density = LocalDensity.current
    CompositionLocalProvider(
        LocalDensity provides Density(density = density.density * scale, fontScale = density.fontScale),
        content = content,
    )
}

/**
 * 把整块面板罩在一套深色主题里。这样 [com.pico.spatial.ui.design.Button]、Switch、Slider
 * 的默认颜色也会跟着变成"黄铜按钮 + 象牙字",不用每个控件单独传颜色。
 */
@Composable
internal fun InstrumentTheme(content: @Composable () -> Unit) {
    val typography = PicoTheme.typography
    PicoTheme(colorScheme = consoleColorScheme(), typography = typography, content = content)
}

@Composable
private fun consoleColorScheme(): ColorScheme {
    val base = PicoTheme.colorScheme
    return base.copy(
        fillPrimary = ConsoleColor.brass,
        fillSecondary = ConsoleColor.surface,
        fillTertiary = ConsoleColor.backgroundTop,
        fillLight = ConsoleColor.ivory,
        labelPrimaryLight = ConsoleColor.onBrass,
        labelPrimary = ConsoleColor.ivory,
        labelSecondary = ConsoleColor.dim,
        labelTertiary = ConsoleColor.muted,
        labelQuaternary = ConsoleColor.faint,
        lightenHover = Color.White.copy(alpha = 0.08f),
        lightenPressed = Color.White.copy(alpha = 0.16f),
        error = ConsoleColor.danger,
        alert = ConsoleColor.brassBright,
        passable = ConsoleColor.lamp,
        interaction = ConsoleColor.brass,
        dividerLine = ConsoleColor.brass.copy(alpha = 0.22f),
    )
}

/**
 * 面板本体:一整块深色木板,顶部一道铜色反光、四角四颗螺丝、右上角几圈几乎看不见的同心弧
 * (房间墙上那幅画就是同心圆,呼应一下,但压到 4% 透明度,不会变成花纹)。
 */
@Composable
internal fun ConsoleBackdrop(content: @Composable BoxScope.() -> Unit) {
    val shape = RoundedCornerShape(CONSOLE_RADIUS)
    Box(
        modifier = Modifier
            .fillMaxSize()
            .clip(shape)
            .drawBehind {
                val radius = CONSOLE_RADIUS.toPx()
                drawRect(Brush.verticalGradient(listOf(ConsoleColor.backgroundTop, ConsoleColor.backgroundBottom)))
                drawCircle(
                    brush = Brush.radialGradient(
                        colors = listOf(ConsoleColor.brass.copy(alpha = 0.11f), Color.Transparent),
                        center = Offset(size.width * 0.18f, 0f),
                        radius = size.width * 0.9f,
                    ),
                    radius = size.width * 0.9f,
                    center = Offset(size.width * 0.18f, 0f),
                )
                for (i in 1..4) {
                    drawCircle(
                        color = ConsoleColor.brass.copy(alpha = 0.045f),
                        radius = size.width * (0.16f + 0.13f * i),
                        center = Offset(size.width * 1.02f, size.height * 0.16f),
                        style = Stroke(width = 1f),
                    )
                }
                // 底部压暗,让上面那行铜线显得是"被光打亮的"
                drawRect(
                    brush = Brush.verticalGradient(
                        colors = listOf(Color.Transparent, Color.Black.copy(alpha = 0.26f)),
                        startY = size.height * 0.62f,
                        endY = size.height,
                    ),
                )
                drawRoundRect(
                    color = ConsoleColor.brass.copy(alpha = 0.34f),
                    topLeft = Offset(0.75f, 0.75f),
                    size = Size(size.width - 1.5f, size.height - 1.5f),
                    cornerRadius = CornerRadius(radius),
                    style = Stroke(width = 1.5f),
                )
                drawRect(
                    brush = Brush.horizontalGradient(
                        listOf(Color.Transparent, ConsoleColor.brass.copy(alpha = 0.55f), Color.Transparent),
                    ),
                    topLeft = Offset(0f, 0f),
                    size = Size(size.width, 2f),
                )
                val screw = 1.8.dp.toPx()
                val inset = 13.dp.toPx()
                listOf(
                    Offset(inset, inset),
                    Offset(size.width - inset, inset),
                    Offset(inset, size.height - inset),
                    Offset(size.width - inset, size.height - inset),
                ).forEach { point ->
                    drawCircle(Color.Black.copy(alpha = 0.35f), screw * 1.5f, point + Offset(0.5f, 0.5f))
                    drawCircle(ConsoleColor.brass.copy(alpha = 0.5f), screw, point)
                    drawCircle(Color.White.copy(alpha = 0.2f), screw * 0.35f, point - Offset(0.3f, 0.3f))
                }
            },
        content = content,
    )
}

/** 面板内容的标准内边距。 */
@Composable
internal fun ConsolePanel(
    horizontal: Dp = 28.dp,
    top: Dp = 24.dp,
    bottom: Dp = 20.dp,
    content: @Composable ColumnScope.() -> Unit,
) {
    ConsoleBackdrop {
        Column(
            modifier = Modifier.fillMaxSize().padding(start = horizontal, end = horizontal, top = top, bottom = bottom),
            content = content,
        )
    }
}

/** 所有大写小标题的公共样式:宽字距 + 黄铜色,像机器面板上刻的字。 */
@Composable
internal fun Eyebrow(
    text: String,
    modifier: Modifier = Modifier,
    color: Color = ConsoleColor.brass.copy(alpha = 0.82f),
) {
    Text(
        text = text,
        modifier = modifier,
        style = PicoTheme.typography.labelSmall.copy(
            letterSpacing = 2.2.sp,
            fontWeight = FontWeight.SemiBold,
        ),
        color = color,
        maxLines = 1,
        overflow = TextOverflow.Ellipsis,
    )
}

/** 面板顶部:左侧一根黄铜竖线 + 眉题 + 大标题,右侧放状态。 */
@Composable
internal fun ConsoleHeader(
    eyebrow: String,
    title: String,
    modifier: Modifier = Modifier,
    titleStyle: TextStyle? = null,
    trailing: (@Composable () -> Unit)? = null,
) {
    Row(
        modifier = modifier.fillMaxWidth().height(56.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(
            modifier = Modifier
                .width(3.dp)
                .height(34.dp)
                .clip(RoundedCornerShape(2.dp))
                .background(Brush.verticalGradient(listOf(ConsoleColor.brassBright, ConsoleColor.brass.copy(alpha = 0.1f)))),
        )
        Spacer(Modifier.width(14.dp))
        Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.Center) {
            Eyebrow(eyebrow)
            Spacer(Modifier.height(3.dp))
            Text(
                text = title,
                style = titleStyle ?: consoleTitleStyle(),
                color = ConsoleColor.ivory,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
        trailing?.invoke()
    }
}

/** 会呼吸的状态灯:亮的时候亮度在 0.4 和 1 之间来回,像真的指示灯。 */
@Composable
internal fun Lamp(on: Boolean, diameter: Dp = 9.dp, color: Color = ConsoleColor.lamp) {
    val transition = rememberInfiniteTransition(label = "lamp")
    val pulse by transition.animateFloat(
        initialValue = 0.4f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(tween(1300, easing = FastOutSlowInEasing), RepeatMode.Reverse),
        label = "lampPulse",
    )
    val level = if (on) pulse else 0.3f
    val bulb = if (on) color else ConsoleColor.muted
    Canvas(Modifier.size(diameter)) {
        drawCircle(bulb.copy(alpha = 0.10f * level), radius = size.minDimension * 0.5f)
        drawCircle(bulb.copy(alpha = 0.30f * level), radius = size.minDimension * 0.34f)
        drawCircle(bulb.copy(alpha = 0.9f), radius = size.minDimension * 0.19f)
        drawCircle(Color.White.copy(alpha = 0.55f * level), radius = size.minDimension * 0.07f, center = Offset(size.width * 0.45f, size.height * 0.43f))
    }
}

/** 状态胶囊:灯 + 一句话,放在标题右边。 */
@Composable
internal fun StatusPill(label: String, live: Boolean) {
    val shape = CircleShape
    Row(
        modifier = Modifier
            .clip(shape)
            .background(ConsoleColor.surface.copy(alpha = 0.75f))
            .border(1.dp, ConsoleColor.brass.copy(alpha = 0.22f), shape)
            .padding(horizontal = 12.dp, vertical = 7.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Lamp(live)
        Spacer(Modifier.width(7.dp))
        Text(
            text = label,
            style = PicoTheme.typography.titleSmall.copy(letterSpacing = 0.4.sp, fontWeight = FontWeight.SemiBold),
            color = if (live) ConsoleColor.ivory else ConsoleColor.dim,
            maxLines = 1,
        )
    }
}

/** 一条极细的分隔线,中间一颗黄铜菱形。 */
@Composable
internal fun Hairline(modifier: Modifier = Modifier) {
    Row(
        modifier = modifier.fillMaxWidth().height(7.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(
            modifier = Modifier.weight(1f).height(1.dp).background(
                Brush.horizontalGradient(listOf(Color.Transparent, ConsoleColor.brass.copy(alpha = 0.36f))),
            ),
        )
        Canvas(Modifier.padding(horizontal = 8.dp).size(5.dp)) {
            rotate(45f) { drawRect(ConsoleColor.brass.copy(alpha = 0.7f)) }
        }
        Box(
            modifier = Modifier.weight(1f).height(1.dp).background(
                Brush.horizontalGradient(listOf(ConsoleColor.brass.copy(alpha = 0.36f), Color.Transparent)),
            ),
        )
    }
}

/** 一块读数格:上面小标签、下面数值。 */
@Composable
internal fun MetricTile(
    label: String,
    value: String,
    modifier: Modifier = Modifier,
) {
    val shape = RoundedCornerShape(CONSOLE_TILE_RADIUS)
    Column(
        modifier = modifier
            .clip(shape)
            .background(Brush.verticalGradient(listOf(ConsoleColor.surfaceRaised, ConsoleColor.surface)))
            .border(1.dp, Color.White.copy(alpha = 0.05f), shape)
            // 竖直内边距压到 6dp:读数格 48dp 高时两行字(12sp 标签 + 14sp 数值)刚好居中放下,
            // 共享设置页加「吸附」开关后就是把这两行读数各压了 4dp 腾出来的位置。
            .padding(horizontal = 14.dp, vertical = 6.dp),
        verticalArrangement = Arrangement.Center,
    ) {
        Text(
            text = label,
            style = PicoTheme.typography.labelSmall.copy(letterSpacing = 0.6.sp),
            color = ConsoleColor.muted,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
        Spacer(Modifier.height(2.dp))
        Text(
            text = value,
            style = consoleValueStyle(),
            color = ConsoleColor.ivory,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

/** 图标:全部用几条线画,不引入图标库,缩放和颜色都好控制。 */
internal enum class GlyphKind { Play, ChevronRight, ChevronDown, ChevronLeft, Sliders, Power, Note }

@Composable
internal fun Glyph(
    kind: GlyphKind,
    modifier: Modifier = Modifier,
    color: Color = ConsoleColor.ivory,
    stroke: Dp = 1.8.dp,
) {
    Canvas(modifier) {
        val w = size.width
        val h = size.height
        val s = stroke.toPx()
        when (kind) {
            GlyphKind.Play -> {
                val path = Path().apply {
                    moveTo(w * 0.24f, h * 0.15f)
                    lineTo(w * 0.84f, h * 0.5f)
                    lineTo(w * 0.24f, h * 0.85f)
                    close()
                }
                drawPath(path, color)
            }
            GlyphKind.ChevronRight -> {
                drawLine(color, Offset(w * 0.36f, h * 0.2f), Offset(w * 0.64f, h * 0.5f), s, StrokeCap.Round)
                drawLine(color, Offset(w * 0.64f, h * 0.5f), Offset(w * 0.36f, h * 0.8f), s, StrokeCap.Round)
            }
            GlyphKind.ChevronLeft -> {
                drawLine(color, Offset(w * 0.64f, h * 0.2f), Offset(w * 0.36f, h * 0.5f), s, StrokeCap.Round)
                drawLine(color, Offset(w * 0.36f, h * 0.5f), Offset(w * 0.64f, h * 0.8f), s, StrokeCap.Round)
            }
            GlyphKind.ChevronDown -> {
                drawLine(color, Offset(w * 0.2f, h * 0.36f), Offset(w * 0.5f, h * 0.64f), s, StrokeCap.Round)
                drawLine(color, Offset(w * 0.5f, h * 0.64f), Offset(w * 0.8f, h * 0.36f), s, StrokeCap.Round)
            }
            GlyphKind.Sliders -> {
                // 两条滑轨 + 两颗旋钮:比三条线更清楚,在 16dp 上不会糊成一团
                val levels = listOf(0.34f to 0.64f, 0.68f to 0.34f)
                levels.forEach { (y, knob) ->
                    drawLine(color.copy(alpha = 0.5f), Offset(w * 0.12f, h * y), Offset(w * 0.88f, h * y), s, StrokeCap.Round)
                    drawCircle(color, radius = w * 0.16f, center = Offset(w * knob, h * y))
                }
            }
            GlyphKind.Power -> {
                drawArc(
                    color = color,
                    startAngle = -45f,
                    sweepAngle = 270f,
                    useCenter = false,
                    topLeft = Offset(w * 0.2f, h * 0.22f),
                    size = Size(w * 0.6f, h * 0.6f),
                    style = Stroke(width = s, cap = StrokeCap.Round),
                )
                drawLine(color, Offset(w * 0.5f, h * 0.12f), Offset(w * 0.5f, h * 0.48f), s, StrokeCap.Round)
            }
            GlyphKind.Note -> {
                drawLine(color, Offset(w * 0.36f, h * 0.22f), Offset(w * 0.36f, h * 0.72f), s, StrokeCap.Round)
                drawLine(color, Offset(w * 0.36f, h * 0.22f), Offset(w * 0.8f, h * 0.14f), s, StrokeCap.Round)
                drawCircle(color, radius = w * 0.16f, center = Offset(w * 0.28f, h * 0.74f))
            }
        }
    }
}

/**
 * 可以点的整行:没有默认按钮的胶囊外形,用来做曲目卡和下拉框。
 * 用它的地方自己决定里面放什么,但热区总是整行。
 */
@Composable
internal fun ClickableSurface(
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    content: @Composable BoxScope.() -> Unit,
) {
    val shape = RoundedCornerShape(CONSOLE_TILE_RADIUS)
    Box(
        modifier = modifier
            .clip(shape)
            .background(Brush.verticalGradient(listOf(ConsoleColor.surfaceRaised, ConsoleColor.surface)))
            .border(1.dp, Color.White.copy(alpha = 0.055f), shape)
            .clickable(enabled = enabled, role = Role.Button, onClick = onClick),
        content = content,
    )
}

/**
 * 并排三选一里的一格(音高控制方式用)。
 *
 * 选中的那一格是实心黄铜 + 近黑字,没选的是和下拉框一样的"挖进去的读数格",
 * 一眼能看出当前是哪个、另外两个也能直接点 —— 比下拉框少一次点开、也不用 SegmentControl
 * (那个控件在真机上会让整块附件面板不显示,见 AGENTS.md)。
 * 每格两行:上面是选项名,下面一行小字说明它量的是哪段距离。
 */
@Composable
internal fun ChoiceChip(
    label: String,
    hint: String,
    selected: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val shape = RoundedCornerShape(CONSOLE_TILE_RADIUS)
    Box(
        modifier = modifier
            .clip(shape)
            .background(
                if (selected) {
                    Brush.verticalGradient(listOf(ConsoleColor.brassBright, ConsoleColor.brass))
                } else {
                    Brush.verticalGradient(listOf(ConsoleColor.surfaceRaised, ConsoleColor.surface))
                },
            )
            .border(
                1.dp,
                if (selected) ConsoleColor.brassBright.copy(alpha = 0.9f) else Color.White.copy(alpha = 0.055f),
                shape,
            )
            .selectable(selected = selected, role = Role.RadioButton, onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center) {
            Text(
                text = label,
                style = PicoTheme.typography.titleSmall.copy(fontWeight = FontWeight.SemiBold, letterSpacing = 0.3.sp),
                color = if (selected) ConsoleColor.onBrass else ConsoleColor.ivory,
                maxLines = 1,
            )
            Text(
                text = hint,
                style = PicoTheme.typography.labelSmall.copy(fontSize = 9.sp, letterSpacing = 0.1.sp),
                color = if (selected) ConsoleColor.onBrass.copy(alpha = 0.72f) else ConsoleColor.muted,
                maxLines = 1,
            )
        }
    }
}
