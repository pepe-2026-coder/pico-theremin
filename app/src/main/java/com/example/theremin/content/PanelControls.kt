package com.example.theremin.content

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.pico.spatial.ui.design.PicoTheme
import com.pico.spatial.ui.design.Text

/** 页首只留标题和一个次要入口。 */
@Composable
internal fun PanelTitle(title: String, brand: Boolean = false, trailing: @Composable () -> Unit = {}) {
    Row(Modifier.fillMaxWidth().height(56.dp), verticalAlignment = Alignment.CenterVertically) {
        if (brand) {
            Glyph(GlyphKind.Lyre, Modifier.size(42.dp), ConsoleColor.brassBright, 2.4.dp)
            Spacer(Modifier.width(12.dp))
        }
        Text(title, Modifier.weight(1f), color = ConsoleColor.ivory,
            style = consoleTitleStyle().copy(fontSize = if (brand) 32.sp else 26.sp, lineHeight = 40.sp),
            maxLines = 1, overflow = TextOverflow.Ellipsis)
        trailing()
    }
}

@Composable
internal fun QuietAction(
    label: String, modifier: Modifier, icon: GlyphKind? = null, enabled: Boolean = true, onClick: () -> Unit,
) {
    ClickableSurface(onClick, modifier, enabled) {
        Row(Modifier.align(Alignment.Center), verticalAlignment = Alignment.CenterVertically) {
            if (icon != null) {
                Glyph(icon, Modifier.size(if (icon == GlyphKind.Sliders) 20.dp else 26.dp), ConsoleColor.brassBright)
                Spacer(Modifier.width(10.dp))
            }
            Text(label, color = if (enabled) ConsoleColor.ivory else ConsoleColor.muted,
                style = PicoTheme.typography.titleMedium.copy(fontSize = 18.sp, fontWeight = FontWeight.Medium),
                maxLines = 1)
        }
    }
}

@Composable
internal fun SettingsAction(onClick: () -> Unit) =
    QuietAction("设置", Modifier.width(104.dp).height(48.dp), GlyphKind.Sliders, onClick = onClick)

@Composable
internal fun PrimaryAction(
    label: String, modifier: Modifier, enabled: Boolean = true, overture: Boolean = false, onClick: () -> Unit,
) {
    val ink = if (enabled) ConsoleColor.onBrass else ConsoleColor.dim
    val fill = if (enabled) listOf(Color(0xFFF2D69A), Color(0xFFE1BD7A), ConsoleColor.brass)
        else listOf(ConsoleColor.surfaceRaised, ConsoleColor.surface)
    Box(modifier.clip(RoundedCornerShape(if (overture) 20.dp else 16.dp))
        .background(Brush.linearGradient(fill)).clickable(enabled = enabled, role = Role.Button, onClick = onClick)) {
        if (overture) Stave(Modifier.align(Alignment.CenterEnd).fillMaxWidth(.56f).fillMaxHeight(), ink)
        Row(Modifier.align(if (overture) Alignment.CenterStart else Alignment.Center)
            .padding(horizontal = if (overture) 32.dp else 8.dp), verticalAlignment = Alignment.CenterVertically) {
            if (overture) {
                Glyph(GlyphKind.Play, Modifier.size(28.dp), ink)
                Spacer(Modifier.width(16.dp))
            }
            Text(label, color = ink, style = PicoTheme.typography.titleLarge.copy(
                fontSize = if (overture) 28.sp else 21.sp, lineHeight = 36.sp,
                fontWeight = FontWeight.Bold), maxLines = 1)
        }
    }
}

/** 首页主按钮的五线谱，音符中心和谱线采用同一条曲线。 */
@Composable
private fun Stave(modifier: Modifier, ink: Color) {
    Canvas(modifier) {
        val w = size.width
        val h = size.height
        fun baseline(t: Float) = h * (.56f + .20f * kotlin.math.sin(5.8f * t - .55f))
        val fade = Brush.horizontalGradient(listOf(ink.copy(alpha = 0f), ink.copy(alpha = .22f), ink.copy(alpha = .42f)))
        for (line in -2..2) {
            val path = Path()
            for (i in 0..80) {
                val x = i / 80f
                val y = baseline(x) + h * .074f * line
                if (i == 0) path.moveTo(0f, y) else path.lineTo(w * x, y)
            }
            drawPath(path, fade, style = Stroke(1.1.dp.toPx()))
        }
        listOf(.24f, .43f, .58f, .78f, .93f).forEachIndexed { i, t ->
            val y = baseline(t) + h * .037f * listOf(0, -2, 1, -1, 2)[i]
            val pt = Offset(t * w, y)
            val paint = ink.copy(alpha = .30f + .066f * i)
            rotate(-24f, pt) {
                drawOval(paint, pt - Offset(.065f * h, .044f * h), Size(.13f * h, .088f * h))
            }
            val stem = pt + Offset(.05f * h, -.016f * h)
            drawLine(paint, stem, stem - Offset(0f, .245f * h), 1.8.dp.toPx())
        }
    }
}

/** 页签只用下划线标出当前页，带边框的按钮只用来改变选项。 */
@Composable
internal fun <T> PanelTabs(options: List<T>, selected: T, label: (T) -> String, select: (T) -> Unit) {
    Box(Modifier.fillMaxWidth()) {
        Spacer(Modifier.align(Alignment.BottomCenter).fillMaxWidth().height(1.dp)
            .background(ConsoleColor.brass.copy(alpha = .24f)))
        Row(Modifier.fillMaxWidth().selectableGroup()) {
            options.forEach { option ->
                val active = selected == option
                Box(Modifier.weight(1f).height(52.dp).clip(RoundedCornerShape(8.dp))
                    .selectable(selected = active, role = Role.Tab, onClick = { if (!active) select(option) }),
                    contentAlignment = Alignment.Center) {
                    Text(label(option), style = PicoTheme.typography.titleMedium.copy(
                        fontSize = 18.sp, fontWeight = if (active) FontWeight.Bold else FontWeight.Medium),
                        color = if (active) ConsoleColor.brassBright else ConsoleColor.dim, maxLines = 1)
                    if (active) Spacer(Modifier.align(Alignment.BottomCenter).fillMaxWidth(.62f).height(3.dp)
                        .background(ConsoleColor.brassBright, RoundedCornerShape(2.dp)))
                }
            }
        }
    }
}

@Composable
internal fun <T> ChoiceRow(options: List<T>, selected: T, label: (T) -> String, select: (T) -> Unit) {
    Row(Modifier.fillMaxWidth().selectableGroup(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        options.forEach { option ->
            ChoiceChip(label(option), "", selected == option, { select(option) }, Modifier.weight(1f).height(50.dp))
        }
    }
}

@Composable
internal fun FocusValue(value: String, color: Color = ConsoleColor.brassBright) {
    Text(value, color = color, maxLines = 1,
        style = PicoTheme.typography.displayMedium.copy(fontSize = 64.sp, lineHeight = 80.sp,
            letterSpacing = 0.sp, fontWeight = FontWeight.SemiBold, fontFeatureSettings = "tnum"))
}

@Composable
internal fun Cue(message: String, color: Color = ConsoleColor.ivory) {
    Text(message, color = color, style = PicoTheme.typography.titleMedium.copy(fontSize = 18.sp, lineHeight = 26.sp,
        textAlign = androidx.compose.ui.text.style.TextAlign.Center), maxLines = 2)
}

/** 只有按需展开的读数和成绩详情使用列表。 */
@Composable
internal fun ReadoutList(values: List<Pair<String, String>>) {
    values.forEachIndexed { i, (label, value) ->
        Row(Modifier.fillMaxWidth().height(50.dp), verticalAlignment = Alignment.CenterVertically) {
            Text(label, Modifier.weight(1f), color = ConsoleColor.dim, style = consoleSectionStyle())
            Text(value, color = ConsoleColor.ivory, style = consoleValueStyle().copy(fontSize = 16.sp))
        }
        if (i != values.lastIndex) Spacer(Modifier.fillMaxWidth().height(1.dp)
            .background(ConsoleColor.brass.copy(alpha = .16f)))
    }
}
