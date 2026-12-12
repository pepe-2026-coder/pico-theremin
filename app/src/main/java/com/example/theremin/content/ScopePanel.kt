package com.example.theremin.content

import android.graphics.Paint
import android.graphics.Typeface
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.theremin.audio.NoteNames
import com.example.theremin.audio.PitchAxis
import com.example.theremin.audio.ScopeTrace
import com.pico.spatial.ui.design.PicoTheme
import com.pico.spatial.ui.design.Text
import kotlinx.coroutines.delay
import java.util.Locale

/** 面板四周留白。 */
private val SCOPE_PADDING_H = 24.dp
private val SCOPE_PADDING_TOP = 20.dp
private val SCOPE_PADDING_BOTTOM = 18.dp

/** 刷新间隔:约 30 帧/秒。和渲染帧率不同步没关系,画面只是慢一点。 */
private const val REFRESH_MS = 33L

/** 轨迹区与波形区的高度。 */
private val WAVE_HEIGHT = 84.dp
private val VOLUME_COLUMN_WIDTH = 20.dp

/** 轨迹里的内边距(px 以外的值在 Canvas 里按 dp 换算)。 */
private val TRACE_PAD_LEFT = 12.dp
private val TRACE_PAD_RIGHT = 40.dp
private val TRACE_PAD_TOP = 12.dp
private val TRACE_PAD_BOTTOM = 18.dp

/**
 * 演奏时正前方那块面板:
 *  - 上面是音高轨迹:横轴是流动的时间,竖轴是音高(按当前音域铺满),
 *    音域里每个自然音(白键 C D E F G A B)画一条参考线并标注音名,八度 C 更亮;
 *    音域拉得很宽、每行放不下时退化成只标 C(见 [PitchAxis]);
 *  - 左边一条音量柱,颜色从黄铜渐变到指示灯绿;
 *  - 下面一小条是示波器,画最近一小段波形。
 *
 * 数据来自 [ThereminSession.engine] 的 [ScopeTrace]:音高和音量由每帧逻辑写入,波形由音频线程写入。
 * 视觉和共享面板一致:深色木面 + 黄铜细线 + 象牙字。
 */
@Composable
fun ScopePanel() {
    var tick by remember { mutableStateOf(0) }
    LaunchedEffect(Unit) {
        while (true) {
            delay(REFRESH_MS)
            tick++
        }
    }
    // 只在 Stage 真正打开后才声明面板,但第一帧仍可能没有遥测
    val frame = remember(tick) { ThereminSession.engine?.scope?.snapshot() }
    val lowMidi = ThereminSession.lowMidi.value
    val highMidi = ThereminSession.highMidi.value
    val gain = frame?.lastGain ?: 0f
    val telemetry = ThereminSession.telemetry.value
    val tracking = ThereminSession.trackingStatus.value
    val granted = ThereminSession.handTrackingGranted.value
    val powerOn = ThereminSession.powerOn.value
    val volumeInRange = telemetry?.volumeInRange == true
    // 用"最新一帧"判断此刻是否在发声:lastPitch 会往回找几秒前的音,手拿开后它仍然非 NaN,
    // 右上角会一直显示一个精确到音分的旧读数(看起来像琴卡住了)。
    val pitch = frame?.newestPitchMidi ?: Float.NaN
    val hasPitch = powerOn && !pitch.isNaN()
    val note = if (hasPitch) NoteNames.nearest(NoteNames.hzFromMidi(pitch.toDouble())) else null
    val noteName = when {
        !powerOn -> "电源关"
        note != null -> "${note.name}${note.octave}"
        else -> "待命"
    }
    val cents = note?.let { String.format(Locale.US, "%+d¢", it.cents) } ?: ""
    val hint = PlayHints.gestureHint(tracking, telemetry, powerOn = powerOn, trackingGranted = granted)
    val caption = when {
        !powerOn -> "POWER OFF · 捏一下前面板拨杆"
        hasPitch -> "${
            String.format(Locale.US, "%.1f Hz", NoteNames.hzFromMidi(pitch.toDouble()))
        } · 音量 ${if (volumeInRange) String.format(Locale.US, "%.0f%%", gain * 100f) else "—"}"
        // 没发声时这行只报追踪状态,操作提示交给轨迹中央那一行,不重复说同一件事
        else -> "手部追踪 · ${PlayHints.trackingLabel(tracking)}"
    }

    InstrumentTheme {
        ConsolePanel(horizontal = SCOPE_PADDING_H, top = SCOPE_PADDING_TOP, bottom = SCOPE_PADDING_BOTTOM) {
            ConsoleHeader(
                eyebrow = "SIGNAL MONITOR",
                title = "音高轨迹",
                titleStyle = PicoTheme.typography.headlineMedium.copy(fontWeight = FontWeight.Bold),
                trailing = {
                    Column(horizontalAlignment = Alignment.End) {
                        Row(verticalAlignment = Alignment.Bottom) {
                            Text(
                                text = noteName,
                                style = PicoTheme.typography.displaySmall.copy(
                                    fontSize = 28.sp,
                                    fontWeight = FontWeight.Bold,
                                    letterSpacing = 0.sp,
                                ),
                                color = when {
                                    !powerOn -> ConsoleColor.muted
                                    hasPitch -> ConsoleColor.ivory
                                    else -> ConsoleColor.faint
                                },
                                maxLines = 1,
                            )
                            if (cents.isNotEmpty()) {
                                Spacer(Modifier.width(8.dp))
                                Text(
                                    text = cents,
                                    style = PicoTheme.typography.titleSmall.copy(fontWeight = FontWeight.SemiBold),
                                    color = if (note != null && kotlin.math.abs(note.cents) <= 10) {
                                        ConsoleColor.lamp
                                    } else {
                                        ConsoleColor.brassBright
                                    },
                                    maxLines = 1,
                                )
                            }
                        }
                        Text(
                            text = caption,
                            style = consoleCaptionStyle(),
                            color = if (!powerOn) ConsoleColor.danger.copy(alpha = 0.85f) else ConsoleColor.muted,
                            maxLines = 1,
                        )
                    }
                },
            )

            Spacer(Modifier.height(12.dp))

            Row(modifier = Modifier.fillMaxWidth().weight(1f)) {
                // 音量柱的亮度要跟"左手在不在环上方"走:原来跟着右手有没有音高,维度不对
                VolumeColumn(
                    modifier = Modifier.width(VOLUME_COLUMN_WIDTH).fillMaxHeight().alpha(if (volumeInRange) 1f else 0.5f),
                    gain = if (volumeInRange) gain else 0f,
                )
                Spacer(Modifier.width(12.dp))
                Box(modifier = Modifier.weight(1f).fillMaxHeight()) {
                    PitchTrace(Modifier.fillMaxSize(), frame, lowMidi, highMidi)
                    if (!hasPitch) {
                        // 空态只留这一处,文案按"权限/追踪 → 手的位置"分档(和演奏面板同一套判断)
                        Text(
                            text = hint,
                            style = consoleCaptionStyle(),
                            color = if (PlayHints.trackingBroken(tracking, granted, inFullSpace = true) || !powerOn) {
                                ConsoleColor.danger.copy(alpha = 0.85f)
                            } else {
                                ConsoleColor.muted
                            },
                            modifier = Modifier.align(Alignment.Center).padding(horizontal = 24.dp),
                            maxLines = 2,
                        )
                    }
                }
            }

            Spacer(Modifier.height(10.dp))
            WaveStrip(Modifier.fillMaxWidth().height(WAVE_HEIGHT), frame)
        }
    }
}

/** 音量柱:上面一行小字,下面竖条。填充从黄铜到指示灯绿。 */
@Composable
private fun VolumeColumn(modifier: Modifier, gain: Float) {
    Column(modifier = modifier, horizontalAlignment = Alignment.CenterHorizontally) {
        Text(
            text = "音量",
            style = PicoTheme.typography.labelSmall.copy(fontSize = 9.sp, letterSpacing = 0.2.sp),
            color = ConsoleColor.muted,
            maxLines = 1,
        )
        Spacer(Modifier.height(6.dp))
        Canvas(Modifier.weight(1f).fillMaxWidth().clip(RoundedCornerShape(13.dp))) {
            val radius = CornerRadius(size.width / 2f)
            drawRoundRect(Color.White.copy(alpha = 0.06f), size = size, cornerRadius = radius)
            // 四等分的刻度线,让柱子有"仪表"的读数感
            for (i in 1..3) {
                val y = size.height * i / 4f
                drawLine(
                    color = Color.White.copy(alpha = 0.10f),
                    start = Offset(size.width * 0.28f, y),
                    end = Offset(size.width * 0.72f, y),
                    strokeWidth = 1f,
                )
            }
            val filled = size.height * gain.coerceIn(0f, 1f)
            if (filled > 2f) {
                drawRoundRect(
                    brush = Brush.verticalGradient(
                        colors = listOf(ConsoleColor.brass, ConsoleColor.lamp),
                        startY = size.height - filled,
                        endY = size.height,
                    ),
                    topLeft = Offset(0f, size.height - filled),
                    size = Size(size.width, filled),
                    cornerRadius = radius,
                )
            }
            // 顶部一颗小亮点,读数到顶时像指示灯被点亮
            if (filled > 2f) {
                drawCircle(
                    color = Color.White.copy(alpha = 0.55f),
                    radius = size.width * 0.18f,
                    center = Offset(size.width / 2f, size.height - filled + size.width * 0.3f),
                )
            }
        }
    }
}

/**
 * 音高轨迹:竖轴按当前音域铺满,音域里每个自然音(白键)画一条参考线并标注音名。
 * 每个八度的 C 线更亮、标签更醒目,方便数八度;半音不画线,免得 48 个半音糊成一片。
 * 音域太宽、每行放不下时由 [PitchAxis] 自动退化成只标 C。
 */
@Composable
private fun PitchTrace(
    modifier: Modifier,
    frame: ScopeTrace.Snapshot?,
    lowMidi: Int,
    highMidi: Int,
) {
    val axisPaint = remember {
        Paint().apply {
            isAntiAlias = true
            typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
        }
    }
    Canvas(modifier) {
        val radius = CornerRadius(12.dp.toPx())
        drawRoundRect(
            color = Color.Black.copy(alpha = 0.22f),
            size = size,
            cornerRadius = radius,
        )
        drawRoundRect(
            color = Color.White.copy(alpha = 0.05f),
            topLeft = Offset(0.5f, 0.5f),
            size = Size(size.width - 1f, size.height - 1f),
            cornerRadius = radius,
            style = Stroke(width = 1f),
        )

        val left = TRACE_PAD_LEFT.toPx()
        val right = size.width - TRACE_PAD_RIGHT.toPx()
        val top = TRACE_PAD_TOP.toPx()
        val bottom = size.height - TRACE_PAD_BOTTOM.toPx()
        val plotW = right - left
        val plotH = bottom - top
        if (plotW <= 0f || plotH <= 0f) return@Canvas

        // 竖直时间线:把 5 秒切成四段
        for (i in 1..3) {
            val x = left + plotW * i / 4f
            drawLine(
                color = Color.White.copy(alpha = 0.045f),
                start = Offset(x, top),
                end = Offset(x, bottom),
                strokeWidth = 1f,
            )
        }

        val span = (highMidi - lowMidi).coerceAtLeast(1).toFloat()
        // 竖轴音名刻度:默认音域 C2–C6(48 个半音)会标出全部 29 个自然音;
        // 音域拉到最宽时每行不足 10.5dp,自动退化成只标 C(见 PitchAxis)。
        val naturalCount = PitchAxis.naturalTicks(lowMidi, highMidi).size
        val rowHeightDp = if (naturalCount > 0) (plotH / density) / naturalCount else 0f
        val ticks = PitchAxis.ticks(lowMidi, highMidi, rowHeightDp)
        val labelSizeSp = when {
            rowHeightDp >= 15f -> 10f
            rowHeightDp >= 12.5f -> 9f
            else -> 8f
        }
        axisPaint.textAlign = Paint.Align.LEFT
        for (tick in ticks) {
            val y = bottom - plotH * (tick.midi - lowMidi) / span
            // 八度 C 的字号再大一号,和其余自然音拉开层次
            axisPaint.textSize = (labelSizeSp + if (tick.octaveMark) 1f else 0f).sp.toPx()
            if (tick.octaveMark) {
                // 八度线:黄铜色、稍粗,数八度看它
                drawLine(
                    color = ConsoleColor.brass.copy(alpha = 0.20f),
                    start = Offset(left, y),
                    end = Offset(right, y),
                    strokeWidth = 1.2.dp.toPx(),
                )
            } else {
                // 其余自然音的参考线压得很淡,只用来对位,不抢轨迹的视线
                drawLine(
                    color = Color.White.copy(alpha = 0.05f),
                    start = Offset(left, y),
                    end = Offset(right, y),
                    strokeWidth = 1f,
                )
            }
            axisPaint.color = if (tick.octaveMark) {
                ConsoleColor.brassBright.copy(alpha = 0.95f).toArgb()
            } else {
                ConsoleColor.dim.copy(alpha = 0.85f).toArgb()
            }
            drawContext.canvas.nativeCanvas.drawText(
                NoteNames.nameOf(tick.midi),
                right + 8.dp.toPx(),
                y + axisPaint.textSize * 0.35f,
                axisPaint,
            )
        }

        axisPaint.color = ConsoleColor.faint.copy(alpha = 0.9f).toArgb()
        axisPaint.textSize = 9.sp.toPx()
        drawContext.canvas.nativeCanvas.drawText("−5 s", left, size.height - 5.dp.toPx(), axisPaint)
        axisPaint.textAlign = Paint.Align.RIGHT
        drawContext.canvas.nativeCanvas.drawText("现在", right, size.height - 5.dp.toPx(), axisPaint)
        axisPaint.textAlign = Paint.Align.LEFT

        val data = frame ?: return@Canvas
        if (data.count < 2) return@Canvas

        var previous: Offset? = null
        var last: Offset? = null
        for (i in 0 until data.count) {
            val value = data.pitch[i]
            if (value.isNaN()) {
                // 这段时间没出声:断开,不要连一条假的滑音
                previous = null
                continue
            }
            val x = left + plotW * i / (data.count - 1)
            val y = bottom - plotH * ((value - lowMidi) / span).coerceIn(0f, 1f)
            val point = Offset(x, y)
            previous?.let { from ->
                drawLine(ConsoleColor.brass.copy(alpha = 0.16f), from, point, 7f, StrokeCap.Round)
            }
            previous = point
            last = point
        }
        // 辉光和主线分两遍画,才不会被后面的线段盖住
        previous = null
        for (i in 0 until data.count) {
            val value = data.pitch[i]
            if (value.isNaN()) {
                previous = null
                continue
            }
            val x = left + plotW * i / (data.count - 1)
            val y = bottom - plotH * ((value - lowMidi) / span).coerceIn(0f, 1f)
            val point = Offset(x, y)
            previous?.let { from ->
                drawLine(ConsoleColor.brassBright, from, point, 2.2.dp.toPx(), StrokeCap.Round)
            }
            previous = point
        }
        last?.let { point ->
            drawCircle(ConsoleColor.brass.copy(alpha = 0.28f), 7.dp.toPx(), point)
            drawCircle(ConsoleColor.ivory, 3.dp.toPx(), point)
        }
    }
}

/** 示波器:最近一小段波形,中线是 0。 */
@Composable
private fun WaveStrip(modifier: Modifier, frame: ScopeTrace.Snapshot?) {
    val data = frame
    val hasWave = data != null && data.waveCount >= 2
    // 连续静音时波形是一条平线,不要用亮绿色假装有信号
    val silent = if (data == null || data.waveCount < 2) {
        true
    } else {
        var sum = 0.0
        for (i in 0 until data.waveCount) {
            val v = data.wave[i].toDouble()
            sum += v * v
        }
        kotlin.math.sqrt(sum / data.waveCount) < 0.002
    }
    val waveColor = if (silent) ConsoleColor.muted else ConsoleColor.lamp
    Box(modifier) {
        Canvas(Modifier.fillMaxSize().clip(RoundedCornerShape(12.dp))) {
            drawRoundRect(color = Color.Black.copy(alpha = 0.22f), size = size, cornerRadius = CornerRadius(12.dp.toPx()))
            drawRoundRect(
                color = Color.White.copy(alpha = 0.05f),
                topLeft = Offset(0.5f, 0.5f),
                size = Size(size.width - 1f, size.height - 1f),
                cornerRadius = CornerRadius(12.dp.toPx()),
                style = Stroke(width = 1f),
            )
            val middle = size.height / 2f
            for (i in 1..3) {
                val x = size.width * i / 4f
                drawLine(
                    color = Color.White.copy(alpha = 0.035f),
                    start = Offset(x, 0f),
                    end = Offset(x, size.height),
                    strokeWidth = 1f,
                )
            }
            drawLine(
                color = ConsoleColor.brass.copy(alpha = 0.16f),
                start = Offset(0f, middle),
                end = Offset(size.width, middle),
                strokeWidth = 1f,
            )

            val data = frame ?: return@Canvas
            if (data.waveCount < 2) return@Canvas
            val step = size.width / (data.waveCount - 1)
            val amplitude = size.height * 0.36f
            var previous: Offset? = null
            for (i in 0 until data.waveCount) {
                val value = data.wave[i].coerceIn(-1f, 1f)
                val point = Offset(i * step, middle - value * amplitude)
                previous?.let { from ->
                    drawLine(waveColor.copy(alpha = 0.18f), from, point, 5f, StrokeCap.Round)
                }
                previous = point
            }
            previous = null
            for (i in 0 until data.waveCount) {
                val value = data.wave[i].coerceIn(-1f, 1f)
                val point = Offset(i * step, middle - value * amplitude)
                previous?.let { from ->
                    drawLine(waveColor, from, point, 1.6.dp.toPx(), StrokeCap.Round)
                }
                previous = point
            }
        }
        Text(
            text = "WAVEFORM",
            style = PicoTheme.typography.labelSmall.copy(letterSpacing = 2.sp, fontSize = 9.sp),
            color = ConsoleColor.brass.copy(alpha = 0.66f),
            modifier = Modifier.align(Alignment.TopStart).padding(start = 12.dp, top = 9.dp),
            maxLines = 1,
        )
        when {
            !hasWave -> Text(
                text = "无音频信号",
                style = consoleCaptionStyle(),
                color = ConsoleColor.muted,
                modifier = Modifier.align(Alignment.Center),
            )
            silent -> Text(
                text = "静音",
                style = PicoTheme.typography.labelSmall.copy(letterSpacing = 1.6.sp, fontSize = 9.sp),
                color = ConsoleColor.muted,
                modifier = Modifier.align(Alignment.TopEnd).padding(end = 12.dp, top = 9.dp),
                maxLines = 1,
            )
        }
    }
}
