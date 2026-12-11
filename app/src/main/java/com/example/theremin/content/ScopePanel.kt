package com.example.theremin.content

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.unit.dp
import com.example.theremin.audio.NoteNames
import com.example.theremin.audio.ScopeTrace
import com.pico.spatial.ui.design.PicoTheme
import com.pico.spatial.ui.design.Text
import com.pico.spatial.ui.foundation.material.backgroundMaterial
import kotlinx.coroutines.delay
import java.util.Locale
import kotlin.math.ceil

/** 面板四周留白。 */
private val SCOPE_PADDING = 20.dp

/** 刷新间隔:30 帧/秒,和渲染帧率不同步没关系,画面只是慢一点。 */
private const val REFRESH_MS = 33L

/**
 * 演奏时正前方那块面板:
 *  - 上面是音高轨迹:横轴是流动的时间,竖轴是音高(按当前音域铺满),外加当前音名和频率;
 *  - 左边一条音量柱,颜色从下往上渐变,高度就是当前的音量增益;
 *  - 下面一小条是示波器,画最近一小段波形。
 *
 * 数据来自 [ThereminSession.engine] 的 [ScopeTrace]:音高和音量由每帧逻辑写入,波形由音频线程写入。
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
    // 每帧拷一份快照;引擎还没建好时是 null
    val frame = remember(tick) { ThereminSession.engine?.scope?.snapshot() }
    val lowMidi = ThereminSession.lowMidi.value
    val highMidi = ThereminSession.highMidi.value

    Column(modifier = Modifier.fillMaxSize().backgroundMaterial().padding(SCOPE_PADDING)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(
                "音高",
                style = PicoTheme.typography.bodyLarge,
                color = PicoTheme.colorScheme.labelSecondary,
            )
            Spacer(Modifier.width(12.dp))
            Text(
                noteText(frame?.lastPitchMidi ?: Float.NaN),
                style = PicoTheme.typography.titleMedium,
                color = PicoTheme.colorScheme.labelPrimary,
            )
        }

        Spacer(Modifier.height(10.dp))
        Row(modifier = Modifier.fillMaxWidth().weight(1f)) {
            VolumeColumn(Modifier.width(18.dp).fillMaxHeight(), frame?.lastGain ?: 0f)
            Spacer(Modifier.width(12.dp))
            PitchTrace(Modifier.weight(1f).fillMaxHeight(), frame, lowMidi, highMidi)
        }

        Spacer(Modifier.height(10.dp))
        WaveStrip(Modifier.fillMaxWidth().height(76.dp), frame)
    }
}

/** 音高轨迹:竖轴按当前音域铺满,每个八度的 C 画一条参考线。 */
@Composable
private fun PitchTrace(
    modifier: Modifier,
    frame: ScopeTrace.Snapshot?,
    lowMidi: Int,
    highMidi: Int,
) {
    val traceColor = PicoTheme.colorScheme.labelPrimary
    val gridColor = PicoTheme.colorScheme.labelSecondary
    Canvas(modifier) {
        val width = size.width
        val height = size.height
        if (width <= 0f || height <= 0f) return@Canvas

        val span = (highMidi - lowMidi).coerceAtLeast(1).toFloat()
        var note = ceil(lowMidi / 12f).toInt() * 12
        while (note <= highMidi) {
            val y = height * (1f - (note - lowMidi) / span)
            drawLine(gridColor.copy(alpha = 0.22f), Offset(0f, y), Offset(width, y), 1f)
            note += 12
        }

        val data = frame ?: return@Canvas
        if (data.count < 2) return@Canvas
        var previous: Offset? = null
        for (i in 0 until data.count) {
            val value = data.pitch[i]
            if (value.isNaN()) {
                // 这段时间没出声:断开,不要连一条假的滑音
                previous = null
                continue
            }
            val x = width * i / (data.count - 1)
            val y = height * (1f - ((value - lowMidi) / span).coerceIn(0f, 1f))
            val point = Offset(x, y)
            previous?.let { drawLine(traceColor, it, point, 3f) }
            previous = point
        }
    }
}

/** 音量柱:底下一段按增益填满,颜色从下往上渐变。 */
@Composable
private fun VolumeColumn(modifier: Modifier, gain: Float) {
    val bright = PicoTheme.colorScheme.labelPrimary
    val dim = PicoTheme.colorScheme.labelSecondary
    Canvas(modifier) {
        val radius = CornerRadius(size.width / 2f)
        drawRoundRect(color = dim.copy(alpha = 0.16f), size = size, cornerRadius = radius)
        val filled = size.height * gain.coerceIn(0f, 1f)
        if (filled > 1f) {
            drawRect(
                brush = Brush.verticalGradient(
                    colors = listOf(dim, bright),
                    startY = size.height - filled,
                    endY = size.height,
                ),
                topLeft = Offset(0f, size.height - filled),
                size = Size(size.width, filled),
            )
        }
    }
}

/** 示波器:最近一小段波形,中线是 0。 */
@Composable
private fun WaveStrip(modifier: Modifier, frame: ScopeTrace.Snapshot?) {
    val accent = PicoTheme.colorScheme.labelPrimary
    val gridColor = PicoTheme.colorScheme.labelSecondary
    Canvas(modifier) {
        val middle = size.height / 2f
        drawLine(gridColor.copy(alpha = 0.25f), Offset(0f, middle), Offset(size.width, middle), 1f)

        val data = frame ?: return@Canvas
        if (data.waveCount < 2) return@Canvas
        val step = size.width / (data.waveCount - 1)
        var previous: Offset? = null
        for (i in 0 until data.waveCount) {
            val value = data.wave[i].coerceIn(-1f, 1f)
            val point = Offset(i * step, middle - value * middle * 0.9f)
            previous?.let { drawLine(accent, it, point, 2f) }
            previous = point
        }
    }
}

/** 当前的音名、音分偏差和频率;静音时显示横线。 */
private fun noteText(midi: Float): String {
    if (midi.isNaN()) return "—"
    val hz = NoteNames.hzFromMidi(midi.toDouble())
    val note = NoteNames.nearest(hz)
    return String.format(Locale.US, "%s%d %+d¢ · %.1f Hz", note.name, note.octave, note.cents, hz)
}
