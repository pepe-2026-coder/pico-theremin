package com.example.theremin.content

import android.graphics.Paint
import android.graphics.Typeface
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.theremin.audio.NoteNames
import com.example.theremin.game.GameLaneFrame
import com.example.theremin.game.GameSession
import com.pico.spatial.ui.design.PicoTheme
import com.pico.spatial.ui.design.Text
import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.max
import kotlin.math.min

/**
 * 音高带上的 12 个音级颜色(0 = C … 11 = B),和场景里音高标尺的配色一一对应。
 * 改配色时两处要一起改:这里是 Compose Color,场景里是 SDK 的 Color4。
 */
private val PITCH_CLASS_COLORS: List<Color> = listOf(
    Color(0xFFE6522E), // C  朱红
    Color(0xFFF0851F), // C# 橙
    Color(0xFFEBBD24), // D  金
    Color(0xFFA3C729), // D# 黄绿
    Color(0xFF42B352), // E  绿
    Color(0xFF24A880), // F  青绿
    Color(0xFF299ED1), // F# 青
    Color(0xFF3875E0), // G  蓝
    Color(0xFF6B5CD6), // G# 靛
    Color(0xFF9952CC), // A  紫
    Color(0xFFD147A3), // A# 品红
    Color(0xFFEB5C7A), // B  玫红
)

/** 带子四周留白。 */
private val LANE_MARGIN_H = 28.dp
private val LANE_MARGIN_TOP = 20.dp

/** 判定线离面板底边的距离:过去的音在这一段里滑出去。 */
private val LANE_JUDGE_BOTTOM = 56.dp

/**
 * 游戏模式的大屏音高带(KTV 式谱面)。
 *
 * 横轴 = 音高(高音在左、低音在右,和手往右音变低的方向一致),纵深 = 时间:
 * 音符从远处(上)滑到判定线,越过判定线时判定;判定线上再画目标环和手部光标。
 *
 * 只读 [GameLaneFrame] 快照,不碰任何状态。
 */
@Composable
fun PitchLaneBoard(frame: GameLaneFrame, adjusting: Boolean = false, modifier: Modifier = Modifier) {
    Box(
        modifier = modifier
            .fillMaxSize()
            .clip(RoundedCornerShape(CONSOLE_RADIUS))
            .background(
                Brush.verticalGradient(
                    listOf(ConsoleColor.backgroundTop, ConsoleColor.backgroundBottom),
                ),
            ),
    ) {
        LaneCanvas(frame, Modifier.fillMaxSize())
        when {
            adjusting -> LaneOverlay("调整模式 · 调整完成后回到游戏")
            frame.phase == GameSession.Phase.READY -> LaneOverlay("按「开始」进入游戏")
            frame.phase == GameSession.Phase.FINISHED -> LaneOverlay("本曲结束")
        }
    }
}

@Composable
private fun LaneOverlay(text: String) {
    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
        Text(
            text = text,
            style = PicoTheme.typography.headlineMedium.copy(fontWeight = FontWeight.SemiBold),
            color = ConsoleColor.ivory.copy(alpha = 0.85f),
            maxLines = 1,
        )
    }
}

@Composable
private fun LaneCanvas(frame: GameLaneFrame, modifier: Modifier) {
    val labelPaint = remember {
        Paint().apply {
            isAntiAlias = true
            typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
        }
    }
    Canvas(modifier) {
        val left = LANE_MARGIN_H.toPx()
        val right = size.width - LANE_MARGIN_H.toPx()
        val top = LANE_MARGIN_TOP.toPx()
        val judgeY = size.height - LANE_JUDGE_BOTTOM.toPx()
        val plotW = right - left
        if (plotW <= 0f || judgeY <= top) return@Canvas
        val pxPerSecond = (judgeY - top) / GameLaneFrame.LOOKAHEAD_SECONDS

        // 轨道底板
        drawRoundRect(
            color = Color.Black.copy(alpha = 0.24f),
            topLeft = Offset(left, top),
            size = Size(plotW, judgeY - top),
            cornerRadius = CornerRadius(12.dp.toPx()),
        )

        // 时间参考线:每 1 秒一条
        for (second in 1..GameLaneFrame.LOOKAHEAD_SECONDS.toInt()) {
            val y = judgeY - second * pxPerSecond
            drawLine(
                color = Color.White.copy(alpha = 0.06f),
                start = Offset(left, y),
                end = Offset(right, y),
                strokeWidth = 1f,
            )
        }

        // 八度参考线 + 音名(C 才画)
        for (midi in frame.lane.bottomMidi..frame.lane.topMidi) {
            if (pitchClassOf(midi) != 0) continue
            val x = left + plotW * frame.lane.positionOf(midi)
            drawLine(
                color = ConsoleColor.brass.copy(alpha = 0.16f),
                start = Offset(x, top),
                end = Offset(x, judgeY),
                strokeWidth = 1f,
            )
            labelPaint.textSize = 11.sp.toPx()
            labelPaint.color = ivoryArgb(alpha = 140)
            drawContext.canvas.nativeCanvas.drawText(
                NoteNames.nameOf(midi),
                x + 3.dp.toPx(),
                judgeY - 6.dp.toPx(),
                labelPaint,
            )
        }

        drawNotes(frame, left, top, right, judgeY, pxPerSecond)

        // 判定线:先铺一层宽的辉光,再压一根亮的铜线
        drawLine(
            color = ConsoleColor.brass.copy(alpha = 0.20f),
            start = Offset(left, judgeY),
            end = Offset(right, judgeY),
            strokeWidth = 7.dp.toPx(),
        )
        drawLine(
            color = ConsoleColor.brassBright,
            start = Offset(left, judgeY),
            end = Offset(right, judgeY),
            strokeWidth = 2.dp.toPx(),
        )

        drawTargetRing(frame, left, judgeY, plotW)
        drawPlayerCursor(frame, left, judgeY, plotW)
        drawCountdown(frame, left, top, judgeY, plotW, labelPaint)
    }
}

/** 把判定线附近这段音画成圆角块。 */
private fun DrawScope.drawNotes(
    frame: GameLaneFrame,
    left: Float,
    top: Float,
    right: Float,
    judgeY: Float,
    pxPerSecond: Float,
) {
    val plotW = right - left
    val span = max(frame.lane.spanSemitones, 1)
    val columnW = plotW / span
    val barW = min(columnW * 0.60f, 26.dp.toPx()).coerceAtLeast(5.dp.toPx())
    val minHeight = 3.dp.toPx()
    for (note in frame.notes) {
        val yStart = judgeY - (note.startSeconds - frame.songTime) * pxPerSecond
        val yEnd = judgeY - (note.startSeconds + note.durationSeconds - frame.songTime) * pxPerSecond
        val barTop = min(yStart, yEnd)
        val barBottom = max(yStart, yEnd)
        if (barBottom < top - minHeight || barTop > size.height) continue
        val x = left + plotW * frame.lane.positionOf(note.midi) - barW / 2f
        val color = PITCH_CLASS_COLORS.getOrElse(note.pitchClass) { ConsoleColor.ivory }
        val passed = note.startSeconds < frame.songTime
        val active = note.midi == frame.activeTargetMidi
        val alpha = if (passed) 0.28f else if (active) 1f else 0.9f
        val radius = CornerRadius(barW * 0.35f)
        drawRoundRect(
            color = color.copy(alpha = alpha),
            topLeft = Offset(x, barTop),
            size = Size(barW, max(barBottom - barTop, minHeight)),
            cornerRadius = radius,
        )
        if (active) {
            drawRoundRect(
                color = Color.White.copy(alpha = 0.8f),
                topLeft = Offset(x, barTop),
                size = Size(barW, max(barBottom - barTop, minHeight)),
                cornerRadius = radius,
                style = Stroke(width = 1.5.dp.toPx()),
            )
        }
    }
}

/** 判定线上当前目标音的落点:一个铜色圆环。 */
private fun DrawScope.drawTargetRing(frame: GameLaneFrame, left: Float, judgeY: Float, plotW: Float) {
    val target = frame.activeTargetMidi ?: return
    val x = left + plotW * frame.lane.positionOf(target)
    drawCircle(
        color = ConsoleColor.brassBright.copy(alpha = 0.18f),
        radius = 19.dp.toPx(),
        center = Offset(x, judgeY),
    )
    drawCircle(
        color = ConsoleColor.brassBright,
        radius = 13.dp.toPx(),
        center = Offset(x, judgeY),
        style = Stroke(width = 2.dp.toPx()),
    )
}

/** 手现在在哪:判定线上一颗菱形 + 一根竖线。颜色按音准偏差给反馈。 */
private fun DrawScope.drawPlayerCursor(frame: GameLaneFrame, left: Float, judgeY: Float, plotW: Float) {
    val player = frame.playerMidi
    if (player == null || frame.phase != GameSession.Phase.PLAYING) return
    val cents = frame.currentCents
    val color = when {
        cents == null -> ConsoleColor.ivory
        abs(cents) <= 20f -> ConsoleColor.lamp
        abs(cents) <= 50f -> ConsoleColor.brassBright
        else -> ConsoleColor.danger
    }
    val x = left + plotW * frame.lane.positionOfFloat(player)
    drawLine(
        color = color.copy(alpha = 0.45f),
        start = Offset(x, judgeY),
        end = Offset(x, judgeY - 58.dp.toPx()),
        strokeWidth = 2.dp.toPx(),
    )
    val path = Path().apply {
        moveTo(x, judgeY - 16.dp.toPx())
        lineTo(x + 9.dp.toPx(), judgeY - 5.dp.toPx())
        lineTo(x, judgeY + 6.dp.toPx())
        lineTo(x - 9.dp.toPx(), judgeY - 5.dp.toPx())
        close()
    }
    drawPath(path, color)
}

/** 倒计时:把 3-2-1 直接压在带子中间,戴上头显也能看见。 */
private fun DrawScope.drawCountdown(
    frame: GameLaneFrame,
    left: Float,
    top: Float,
    judgeY: Float,
    plotW: Float,
    paint: Paint,
) {
    if (frame.phase != GameSession.Phase.COUNTDOWN) return
    val text = ceil(frame.countdown).toInt().coerceAtLeast(1).toString()
    paint.textSize = 72.sp.toPx()
    paint.color = android.graphics.Color.argb(235, 231, 202, 142)
    paint.textAlign = Paint.Align.CENTER
    val x = left + plotW / 2f
    val y = (top + judgeY) / 2f - (paint.ascent() + paint.descent()) / 2f
    drawContext.canvas.nativeCanvas.drawText(text, x, y, paint)
    paint.textAlign = Paint.Align.LEFT
}

private fun pitchClassOf(midi: Int): Int = ((midi % 12) + 12) % 12

/** 象牙色、指定透明度,给原生 Canvas 的 Paint 用。 */
private fun ivoryArgb(alpha: Int): Int = android.graphics.Color.argb(alpha, 244, 235, 217)
