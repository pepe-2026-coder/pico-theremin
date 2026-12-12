package com.example.theremin.content

import android.util.Log
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.theremin.audio.NoteNames
import com.example.theremin.audio.PitchRange
import com.example.theremin.audio.SongLibrary
import com.example.theremin.engine.PitchControlMode
import com.pico.spatial.ui.design.Button
import com.pico.spatial.ui.design.ButtonDefaults
import com.pico.spatial.ui.design.PicoTheme
import com.pico.spatial.ui.design.Slider
import com.pico.spatial.ui.design.SliderDefaults
import com.pico.spatial.ui.design.Switch
import com.pico.spatial.ui.design.SwitchDefaults
import com.pico.spatial.ui.design.Text
import com.pico.spatial.ui.design.menu.Menu
import com.pico.spatial.ui.design.menu.MenuItem
import com.pico.spatial.ui.design.menu.MenuItemDefaults
import com.pico.spatial.ui.platform.containers.LocalSpatialNavigator
import com.pico.spatial.ui.platform.containers.SpatialNavigator
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import java.util.Locale

// ───── 布局 ─────
// 所有间距都落在 8dp 的格子上:内边距 28 / 24 / 20,控件高 56 / 76,格与格之间 8 / 10 / 12。
// 共享空间里观看距离约 1.75 米,所以主要文字比常规 2D 界面大两档:标题 28sp,按钮 22sp,
// 读数 14sp 且等宽数字;眉题 12sp、宽字距,只承担"分区"的作用,不承担阅读任务。

/** 共享面板的两页共用的外边距。 */
private val PAGE_HORIZONTAL = 28.dp
private val PAGE_TOP = 24.dp
private val PAGE_BOTTOM = 20.dp

/** 读数格的固定高度:两行读数占同样的高度,上下沿能对齐。 */
private val METRIC_HEIGHT = 48.dp

/** 下拉框 / 曲目卡的高度。 */
private val FIELD_HEIGHT = 52.dp
private val SONG_CARD_HEIGHT = 64.dp

/** 次按钮的高度。 */
private val SECONDARY_HEIGHT = 56.dp

/** 主按钮的高度。 */
private val PRIMARY_HEIGHT = 76.dp

/** 设置页滑块行的标签与数值宽度。 */
private val SLIDER_LABEL_WIDTH = 64.dp
private val SLIDER_VALUE_WIDTH = 78.dp

/** 「音高控制」三选一那行的行高:两行字(选项名 + 一行小字说明)刚好放下。 */
private val PITCH_MODE_HEIGHT = 44.dp

/** 「音高控制」左边的行标签宽度:四个汉字要放得下。 */
private val PITCH_MODE_LABEL_WIDTH = 80.dp

/**
 * 共享空间的面板,分两页:
 *
 *  - 主界面:大标题和状态灯、一个主按钮「开始演奏」、两个次按钮(游戏模式 / 设置),
 *    最下面是「演示曲目」卡和自动演示开关;
 *  - 设置页:六格实时读数、音高控制三选一(真实距离 / X 轴 / Y 轴)、音域两个下拉框、两个调音滑块。
 *
 * 视觉上是一块深胡桃木控制台,见 [ConsoleBackdrop];两页共用同一套边距和标题结构,
 * 切换时不跳位置。
 */
@Composable
fun HudPanel() {
    var settings by remember { mutableStateOf(false) }
    InstrumentTheme {
        // 排版尺寸不变,整块面板按真机 1.75 米观看距离放大 1.5 倍
        ScaledDensity(HUD_UI_SCALE) {
            ConsolePanel(horizontal = PAGE_HORIZONTAL, top = PAGE_TOP, bottom = PAGE_BOTTOM) {
                if (settings) {
                    SettingsPage(onBack = { settings = false })
                } else {
                    MainPage(onSettings = { settings = true })
                }
            }
        }
    }
}

/** 主界面。垂直方向分成三段:标题、操作、演示区,中间用弹性空白把它们撑开。 */
@Composable
private fun MainPage(onSettings: () -> Unit) {
    val stageOpen = ThereminSession.stageOpen.value
    val demo = ThereminSession.demoEnabled.value
    val tracking = ThereminSession.trackingStatus.value
    val navigator = LocalSpatialNavigator.current
    val scope = rememberCoroutineScope()

    Column(modifier = Modifier.fillMaxSize()) {
        ConsoleHeader(
            eyebrow = "THEREMIN · SPATIAL",
            title = "特雷门琴",
            trailing = {
                StatusPill(
                    label = if (stageOpen) "演奏中" else if (demo) "演示中" else "待机",
                    live = stageOpen || demo,
                )
            },
        )

        Spacer(Modifier.height(18.dp))

        // 主操作:整块黄铜。整个面板只有这一处用实心黄铜,视线第一眼落在这里。
        Button(
            onClick = {
                scope.launch {
                    if (stageOpen) {
                        requestStop(navigator, scope)
                    } else {
                        ThereminSession.gameMode.value = false
                        val result = navigator.openStage(ThereminSession.PLAY_STAGE_ID, PLAY_STAGE_STYLE)
                        Log.i("Theremin", "openStage=$result")
                    }
                }
            },
            modifier = Modifier.fillMaxWidth().height(PRIMARY_HEIGHT),
            size = ButtonDefaults.Max,
            shape = RoundedCornerShape(20.dp),
            colors = ButtonDefaults.buttonColors(
                containerColor = ConsoleColor.brass,
                contentColor = ConsoleColor.onBrass,
            ),
            contentPadding = PaddingValues(horizontal = 24.dp),
        ) {
            Glyph(GlyphKind.Play, Modifier.size(15.dp), color = ConsoleColor.onBrass)
            Spacer(Modifier.width(14.dp))
            Text(
                text = if (stageOpen) "结束演奏" else "开始演奏",
                style = PicoTheme.typography.titleLarge.copy(fontWeight = FontWeight.SemiBold, letterSpacing = 0.6.sp),
                color = ConsoleColor.onBrass,
            )
            Spacer(Modifier.weight(1f))
            // 这两个只是装饰,不要混进按钮的无障碍名字里(否则会读成"开始演奏 FULL SPACE")
            Text(
                text = if (stageOpen) "EXIT" else "FULL SPACE",
                modifier = Modifier.clearAndSetSemantics { },
                style = PicoTheme.typography.labelSmall.copy(letterSpacing = 2.sp),
                color = ConsoleColor.onBrass.copy(alpha = 0.52f),
            )
            Spacer(Modifier.width(10.dp))
            Glyph(
                GlyphKind.ChevronRight,
                Modifier.size(14.dp).clearAndSetSemantics { },
                color = ConsoleColor.onBrass.copy(alpha = 0.65f),
            )
        }

        Spacer(Modifier.height(12.dp))

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            // 游戏模式:进同一个 Stage,但挂音高带 + 游戏面板,而不是示波器 + 演奏面板
            ClickableSurface(
                onClick = {
                    scope.launch {
                        if (stageOpen) return@launch
                        ThereminSession.gameMode.value = true
                        val result = navigator.openStage(ThereminSession.PLAY_STAGE_ID, PLAY_STAGE_STYLE)
                        Log.i("Theremin", "openStage(game)=$result")
                    }
                },
                enabled = !stageOpen,
                modifier = Modifier.weight(1f).height(SECONDARY_HEIGHT),
            ) {
                Row(
                    modifier = Modifier.fillMaxSize().padding(horizontal = 18.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        text = "游戏模式",
                        style = PicoTheme.typography.titleMedium.copy(fontWeight = FontWeight.SemiBold),
                        color = if (stageOpen) ConsoleColor.dim else ConsoleColor.ivory,
                        maxLines = 1,
                    )
                    Spacer(Modifier.weight(1f))
                    Text(
                        text = "跟音高与音量 · 托起音量面击音符",
                        style = PicoTheme.typography.labelSmall.copy(letterSpacing = 0.4.sp),
                        color = ConsoleColor.brass.copy(alpha = if (stageOpen) 0.4f else 0.8f),
                        maxLines = 1,
                    )
                }
            }
            Button(
                onClick = onSettings,
                modifier = Modifier.weight(1f).height(SECONDARY_HEIGHT),
                size = ButtonDefaults.Max,
                shape = RoundedCornerShape(16.dp),
                colors = ButtonDefaults.buttonColors(
                    containerColor = ConsoleColor.surface,
                    contentColor = ConsoleColor.ivory,
                ),
                contentPadding = PaddingValues(horizontal = 18.dp),
            ) {
                Glyph(GlyphKind.Sliders, Modifier.size(16.dp), color = ConsoleColor.brass)
                Spacer(Modifier.width(10.dp))
                Text(
                    text = "设置",
                    style = PicoTheme.typography.titleMedium.copy(fontWeight = FontWeight.SemiBold),
                    color = ConsoleColor.ivory,
                )
                Spacer(Modifier.weight(1f))
                Glyph(GlyphKind.ChevronRight, Modifier.size(12.dp), color = ConsoleColor.muted)
            }
        }

        Spacer(Modifier.weight(1f))

        Hairline()
        Spacer(Modifier.height(14.dp))

        Row(
            modifier = Modifier.fillMaxWidth().height(16.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text("演示曲目", style = consoleSectionStyle(), color = ConsoleColor.ivory)
            Spacer(Modifier.weight(1f))
            Eyebrow("DEMO SET", color = ConsoleColor.muted)
        }
        Spacer(Modifier.height(8.dp))
        SongCard()
        Spacer(Modifier.height(10.dp))
        DemoSwitchRow(demo = demo) { ThereminSession.demoEnabled.value = it }

        Spacer(Modifier.height(12.dp))
        Row(
            modifier = Modifier.fillMaxWidth().height(14.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Lamp(on = demo, diameter = 6.dp)
            Spacer(Modifier.width(7.dp))
            Text(
                text = "手部追踪 · ${trackingLabel(tracking)}",
                style = PicoTheme.typography.labelSmall.copy(letterSpacing = 0.2.sp, fontSize = 13.sp),
                color = ConsoleColor.muted,
                maxLines = 1,
            )
            Spacer(Modifier.weight(1f))
            Text(
                text = rangeLabel(ThereminSession.lowMidi.value, ThereminSession.highMidi.value),
                style = PicoTheme.typography.labelSmall.copy(letterSpacing = 0.2.sp),
                color = ConsoleColor.muted,
                maxLines = 1,
            )
        }
    }
}

/**
 * 设置页。上半部分是六格实时读数,中间是音高控制三选一和音域,下半部分是两个调音滑块。
 * 「返回」做成方形图标键,和右侧的大标题组成一个标准的二级页页眉。
 */
@Composable
private fun SettingsPage(onBack: () -> Unit) {
    val telemetry = ThereminSession.telemetry.value
    val lowMidi = ThereminSession.lowMidi.value
    val highMidi = ThereminSession.highMidi.value
    val pitchPresent = telemetry?.pitchHandPresent == true
    val pitchInRange = telemetry?.pitchInRange == true
    val volumeInRange = telemetry?.volumeInRange == true
    // 手不在场或超出感应范围时引擎给出的是上限,不是一次真实读数;面板上显示"静音"和"—"更诚实
    val note = if (pitchInRange) telemetry?.note else null
    val beatText = when {
        telemetry == null -> "—"
        !pitchPresent -> "静音 · 等待右手"
        !pitchInRange -> "静音 · 手太远"
        note == null -> String.format(Locale.US, "%.1f Hz", telemetry.beatHz)
        else -> String.format(
            Locale.US,
            "%.1f Hz · %s%d %+d¢",
            telemetry.beatHz,
            note.name,
            note.octave,
            note.cents,
        )
    }

    Column(modifier = Modifier.fillMaxSize()) {
        Row(
            modifier = Modifier.fillMaxWidth().height(56.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            ClickableSurface(
                onClick = onBack,
                modifier = Modifier.width(96.dp).height(56.dp),
            ) {
                Row(
                    modifier = Modifier.fillMaxSize().padding(horizontal = 16.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Glyph(GlyphKind.ChevronLeft, Modifier.size(13.dp), color = ConsoleColor.brass)
                    Spacer(Modifier.width(8.dp))
                    Text(
                        text = "返回",
                        style = PicoTheme.typography.titleSmall.copy(fontWeight = FontWeight.SemiBold),
                        color = ConsoleColor.ivory,
                        maxLines = 1,
                    )
                }
            }
            Spacer(Modifier.width(14.dp))
            Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.Center) {
                Eyebrow("TUNING CONSOLE")
                Spacer(Modifier.height(3.dp))
                Text("设置", style = consoleTitleStyle(), color = ConsoleColor.ivory, maxLines = 1)
            }
            Column(horizontalAlignment = Alignment.End) {
                Eyebrow("RANGE", color = ConsoleColor.muted)
                Spacer(Modifier.height(3.dp))
                Text(
                    text = rangeLabel(lowMidi, highMidi),
                    style = PicoTheme.typography.titleMedium.copy(fontWeight = FontWeight.SemiBold),
                    color = ConsoleColor.brassBright,
                    maxLines = 1,
                )
            }
        }

        Spacer(Modifier.height(12.dp))

        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            MetricTile("固定 f₁", formatHz(telemetry?.fixedOscillatorHz), Modifier.weight(1f).height(METRIC_HEIGHT))
            MetricTile("可变 f₂", formatHz(telemetry?.variableOscillatorHz), Modifier.weight(1f).height(METRIC_HEIGHT))
            MetricTile("差频 Δf", beatText, Modifier.weight(1f).height(METRIC_HEIGHT))
        }
        Spacer(Modifier.height(6.dp))
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            MetricTile(
                "音高天线",
                if (pitchInRange) formatCapacitance(telemetry?.pitchCapacitancePF, telemetry?.pitchDistanceM) else "—",
                Modifier.weight(1f).height(METRIC_HEIGHT),
            )
            MetricTile(
                "音量天线",
                if (volumeInRange) formatGain(telemetry?.volumeGain, telemetry?.volumeDistanceM) else "—",
                Modifier.weight(1f).height(METRIC_HEIGHT),
            )
            MetricTile("音域", rangeLabel(lowMidi, highMidi), Modifier.weight(1f).height(METRIC_HEIGHT))
        }

        Spacer(Modifier.height(8.dp))

        // 音高控制方式:三种并排,当前那种是实心黄铜。改的是"音高量哪一段距离",即时生效,并且记住。
        PitchModeRow()

        Spacer(Modifier.height(8.dp))

        // 吸附:打开后发声的音高吸到最近的十二平均律半音(标准音高)。
        // 它只改"距离 → 发声"这一步,音高控制方式、音域、音色和音量手势都不动。
        SwitchRow(
            title = "吸附到标准音",
            description = "手停在两格之间时,音高吸到最近的半音",
            checked = ThereminSession.pitchSnap.value,
        ) { ThereminSession.setPitchSnap(it) }

        Spacer(Modifier.weight(1f))

        // 音域:两个下拉框。标题省掉了 —— 页眉右上已经有 RANGE 读数,下拉框自己写着"最低音/最高音",
        // 腾出的这一行给了上面的「吸附」开关,面板总高仍然是 520dp(共享窗口上沿会裁掉更高的面板)。
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            NoteField(
                label = "最低音",
                midi = lowMidi,
                options = PitchRange.MIN_LOW_MIDI..PitchRange.MAX_LOW_MIDI,
                modifier = Modifier.weight(1f),
            ) { value ->
                val (low, high) = PitchRange.clampLow(value, ThereminSession.highMidi.value)
                ThereminSession.lowMidi.value = low
                ThereminSession.highMidi.value = high
            }
            NoteField(
                label = "最高音",
                midi = highMidi,
                options = PitchRange.MIN_HIGH_MIDI..PitchRange.MAX_HIGH_MIDI,
                modifier = Modifier.weight(1f),
            ) { value ->
                val (low, high) = PitchRange.clampHigh(ThereminSession.lowMidi.value, value)
                ThereminSession.lowMidi.value = low
                ThereminSession.highMidi.value = high
            }
        }

        Spacer(Modifier.weight(1f))

        SliderRow(
            label = "线性度",
            value = ThereminSession.softening.value,
            range = 0f..0.15f,
            valueText = String.format(Locale.US, "%.0f cm", ThereminSession.softening.value * 100f),
        ) { ThereminSession.softening.value = it }
        SliderRow(
            label = "明亮度",
            value = ThereminSession.brightness.value,
            range = 0f..3f,
            valueText = String.format(Locale.US, "%.1f", ThereminSession.brightness.value),
        ) { ThereminSession.brightness.value = it }

        Spacer(Modifier.height(6.dp))
        Text(
            text = "三种音高控制与吸附即时生效 · 左手在环上方的高度决定音量",
            style = consoleCaptionStyle(),
            color = ConsoleColor.muted,
            maxLines = 1,
        )
    }
}

/**
 * 演奏时的紧凑面板,两页:
 *  - 演奏页:大号当前音高、音量条、两根天线的读数,下沿是「设置」和「结束演奏」;
 *  - 设置页:音高控制三选一、音高标尺和虚拟环境两个开关、两个调音滑块。
 *
 * 面板放在左手侧前方,所以读数都在左边、按钮都在下沿,手臂在面板前方经过时不会扫到。
 */
@Composable
fun PlayHudPanel() {
    var settings by remember { mutableStateOf(false) }
    InstrumentTheme {
        ConsolePanel(horizontal = 20.dp, top = 18.dp, bottom = 18.dp) {
            if (settings) {
                PlaySettingsPage(onBack = { settings = false })
            } else {
                PlayPage(onSettings = { settings = true })
            }
        }
    }
}

/** 演奏页:当前音高、音量条、两根天线的读数,下沿是「设置」和「结束演奏」。 */
@Composable
private fun ColumnScope.PlayPage(onSettings: () -> Unit) {
    val telemetry = ThereminSession.telemetry.value
    val navigator = LocalSpatialNavigator.current
    val scope = rememberCoroutineScope()
    val pitchInRange = telemetry?.pitchInRange == true
    val volumeInRange = telemetry?.volumeInRange == true
    val note = if (pitchInRange) telemetry?.note else null
    val tracking = ThereminSession.trackingStatus.value
    val hand = ThereminSession.handSource.value
    val gain = telemetry?.volumeGain?.toFloat() ?: 0f
    // 没在发声时,主角位置放"静音"而不是一条破折号,免得大字号看起来像占位符坏了
    val noteName = when {
        note != null -> "${note.name}${note.octave}"
        !pitchInRange -> "静音"
        else -> "—"
    }
    val cents = note?.let { String.format(Locale.US, "%+d¢", it.cents) }
    val hz = when {
        telemetry == null -> "—"
        !pitchInRange -> "等待右手靠近音高天线"
        else -> String.format(Locale.US, "%.1f Hz", telemetry.beatHz)
    }

    ConsoleHeader(
        eyebrow = "LIVE SESSION",
        title = "演奏中",
        titleStyle = PicoTheme.typography.headlineMedium.copy(fontWeight = FontWeight.Bold),
        trailing = { StatusPill(if (pitchInRange) "LIVE" else "待命", live = pitchInRange) },
    )

    Spacer(Modifier.height(14.dp))

    // 当前音高是整个演奏面板的主角:音名给到 44sp,音分和频率在右边补足精度。
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .height(104.dp)
            .clip(RoundedCornerShape(18.dp))
            .background(
                Brush.verticalGradient(
                    listOf(ConsoleColor.surfaceRaised, ConsoleColor.surface),
                ),
            )
            .padding(horizontal = 18.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(modifier = Modifier.weight(1f)) {
            Eyebrow("CURRENT NOTE", color = ConsoleColor.muted)
            Spacer(Modifier.height(2.dp))
            Row(verticalAlignment = Alignment.Bottom) {
                Text(
                    text = noteName,
                    style = PicoTheme.typography.displayMedium.copy(
                        fontSize = 44.sp,
                        fontWeight = FontWeight.Bold,
                        letterSpacing = 0.sp,
                    ),
                    color = when {
                        note != null -> ConsoleColor.ivory
                        !pitchInRange -> ConsoleColor.muted
                        else -> ConsoleColor.faint
                    },
                    maxLines = 1,
                )
                if (cents != null) {
                    Spacer(Modifier.width(10.dp))
                    Text(
                        text = cents,
                        style = PicoTheme.typography.titleLarge.copy(fontWeight = FontWeight.SemiBold),
                        color = if (kotlin.math.abs(note?.cents ?: 0) <= 10) {
                            ConsoleColor.lamp
                        } else {
                            ConsoleColor.brassBright
                        },
                        maxLines = 1,
                    )
                }
            }
            Text(
                text = hz,
                style = consoleCaptionStyle(),
                color = ConsoleColor.dim,
                maxLines = 1,
            )
        }
        Column(
            modifier = Modifier.width(132.dp).alpha(if (pitchInRange) 1f else 0.5f),
            horizontalAlignment = Alignment.End,
        ) {
            Eyebrow("VOLUME", color = ConsoleColor.muted)
            Spacer(Modifier.height(2.dp))
            Text(
                text = String.format(Locale.US, "%.0f%%", gain * 100f),
                style = PicoTheme.typography.titleLarge.copy(fontWeight = FontWeight.SemiBold, fontFeatureSettings = "tnum"),
                color = ConsoleColor.ivory,
                maxLines = 1,
            )
            Spacer(Modifier.height(7.dp))
            VolumeMeter(gain = gain, modifier = Modifier.fillMaxWidth().height(6.dp))
        }
    }

    Spacer(Modifier.height(10.dp))
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        MetricTile(
            "音高天线",
            if (pitchInRange) formatCapacitance(telemetry?.pitchCapacitancePF, telemetry?.pitchDistanceM) else "—",
            Modifier.weight(1f).height(METRIC_HEIGHT),
        )
        MetricTile(
            "音量天线",
            if (volumeInRange) formatGain(telemetry?.volumeGain, telemetry?.volumeDistanceM) else "—",
            Modifier.weight(1f).height(METRIC_HEIGHT),
        )
    }

    Spacer(Modifier.weight(1f))

    Text(
        text = "双手握拳抓住桌面 · 调高度与角度",
        style = consoleCaptionStyle(),
        color = ConsoleColor.dim,
        maxLines = 1,
    )
    Spacer(Modifier.height(10.dp))
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        ClickableSurface(
            onClick = onSettings,
            modifier = Modifier.width(112.dp).height(56.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxSize().padding(horizontal = 14.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Glyph(GlyphKind.Sliders, Modifier.size(15.dp), color = ConsoleColor.brass)
                Spacer(Modifier.width(9.dp))
                Text(
                    text = "设置",
                    style = PicoTheme.typography.titleMedium.copy(fontWeight = FontWeight.SemiBold),
                    color = ConsoleColor.ivory,
                    maxLines = 1,
                )
            }
        }
        Spacer(Modifier.weight(1f))
        Button(
            onClick = { requestStop(navigator, scope) },
            modifier = Modifier.width(176.dp).height(56.dp),
            size = ButtonDefaults.Max,
            shape = RoundedCornerShape(16.dp),
            colors = ButtonDefaults.buttonColors(
                containerColor = ConsoleColor.dangerSurface,
                contentColor = ConsoleColor.danger,
            ),
            contentPadding = PaddingValues(horizontal = 18.dp),
        ) {
            Glyph(GlyphKind.Power, Modifier.size(15.dp), color = ConsoleColor.danger)
            Spacer(Modifier.width(10.dp))
            Text(
                text = "结束演奏",
                style = PicoTheme.typography.titleMedium.copy(fontWeight = FontWeight.SemiBold),
                color = ConsoleColor.danger,
            )
        }
    }

    Spacer(Modifier.height(10.dp))
    Row(
        modifier = Modifier.fillMaxWidth().height(14.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Lamp(on = true, diameter = 6.dp)
        Spacer(Modifier.width(7.dp))
        Text(
            text = "${trackingLabel(tracking)} · $hand",
            style = PicoTheme.typography.labelSmall.copy(letterSpacing = 0.2.sp, fontSize = 13.sp),
            color = ConsoleColor.muted,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
        Spacer(Modifier.weight(1f))
        Text(
            text = rangeLabel(ThereminSession.lowMidi.value, ThereminSession.highMidi.value),
            style = PicoTheme.typography.labelSmall.copy(letterSpacing = 0.2.sp),
            color = ConsoleColor.muted,
            maxLines = 1,
        )
    }
}

/**
 * 演奏面板的设置页:上面是显示开关(音高标尺)和环境开关(虚拟剧院 / 真实房间),
 * 下面是两个调音滑块。
 * 「返回」和共享面板的设置页做成同一个方形图标键,两页的标题结构一致,切换时不跳位置。
 */
@Composable
private fun PlaySettingsPage(onBack: () -> Unit) {
    val lowMidi = ThereminSession.lowMidi.value
    val highMidi = ThereminSession.highMidi.value

    Column(modifier = Modifier.fillMaxSize()) {
        Row(
            modifier = Modifier.fillMaxWidth().height(56.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            ClickableSurface(
                onClick = onBack,
                modifier = Modifier.width(96.dp).height(56.dp),
            ) {
                Row(
                    modifier = Modifier.fillMaxSize().padding(horizontal = 16.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Glyph(GlyphKind.ChevronLeft, Modifier.size(13.dp), color = ConsoleColor.brass)
                    Spacer(Modifier.width(8.dp))
                    Text(
                        text = "返回",
                        style = PicoTheme.typography.titleSmall.copy(fontWeight = FontWeight.SemiBold),
                        color = ConsoleColor.ivory,
                        maxLines = 1,
                    )
                }
            }
            Spacer(Modifier.width(14.dp))
            Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.Center) {
                Eyebrow("PLAY SETTINGS")
                Spacer(Modifier.height(3.dp))
                Text("设置", style = consoleTitleStyle(), color = ConsoleColor.ivory, maxLines = 1)
            }
            Column(horizontalAlignment = Alignment.End) {
                Eyebrow("RANGE", color = ConsoleColor.muted)
                Spacer(Modifier.height(3.dp))
                Text(
                    text = rangeLabel(lowMidi, highMidi),
                    style = PicoTheme.typography.titleMedium.copy(fontWeight = FontWeight.SemiBold),
                    color = ConsoleColor.brassBright,
                    maxLines = 1,
                )
            }
        }

        Spacer(Modifier.height(10.dp))

        // 音高控制方式放在最上面:演奏中想换"量哪段距离"时,第一眼就能点到
        PitchModeRow()

        Spacer(Modifier.height(6.dp))

        // 吸附:打开后发声音高吸到最近的半音(标准音高),和自由演奏的状态是同一个
        SwitchRow(
            title = "吸附到标准音",
            description = "手停在两格之间时,音高吸到最近的半音",
            checked = ThereminSession.pitchSnap.value,
        ) { ThereminSession.setPitchSnap(it) }

        Spacer(Modifier.height(6.dp))

        Row(
            modifier = Modifier.fillMaxWidth().height(16.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text("显示", style = consoleSectionStyle(), color = ConsoleColor.ivory)
            Spacer(Modifier.weight(1f))
            Eyebrow("DISPLAY", color = ConsoleColor.muted)
        }
        Spacer(Modifier.height(4.dp))
        SwitchRow(
            title = "音高标尺",
            description = "右手连线上标出每个标准音的位置,按音级配色",
            checked = ThereminSession.pitchRuler.value,
        ) { ThereminSession.pitchRuler.value = it }
        // 虚拟环境只有开/关两档。系统 Progressive 沉浸度会把琴和面板一起淡掉,
        // 所以改由应用自己切:这里只显示/隐藏剧院(见 TheaterScene.setVisible),琴和面板不参与。
        SwitchRow(
            title = "虚拟环境",
            description = "开 = 剧院场景,关 = 真实房间;琴和面板始终可见",
            checked = ThereminSession.virtualEnvironment.value,
        ) { ThereminSession.virtualEnvironment.value = it }

        Spacer(Modifier.weight(1f))

        Row(
            modifier = Modifier.fillMaxWidth().height(16.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text("调音", style = consoleSectionStyle(), color = ConsoleColor.ivory)
            Spacer(Modifier.weight(1f))
            Text("拖动即时生效", style = consoleCaptionStyle(), color = ConsoleColor.muted)
        }
        Spacer(Modifier.height(4.dp))
        SliderRow(
            label = "线性度",
            value = ThereminSession.softening.value,
            range = 0f..0.15f,
            valueText = String.format(Locale.US, "%.0f cm", ThereminSession.softening.value * 100f),
        ) { ThereminSession.softening.value = it }
        SliderRow(
            label = "明亮度",
            value = ThereminSession.brightness.value,
            range = 0f..3f,
            valueText = String.format(Locale.US, "%.1f", ThereminSession.brightness.value),
        ) { ThereminSession.brightness.value = it }

        Spacer(Modifier.height(6.dp))
        Text(
            text = "吸附只改发声 · 虚拟环境只切剧院与真实房间",
            style = consoleCaptionStyle(),
            color = ConsoleColor.dim,
            maxLines = 1,
        )
    }
}

/** 音量条:从黄铜渐变到指示灯绿,静音时只剩一条暗轨。 */
@Composable
private fun VolumeMeter(gain: Float, modifier: Modifier = Modifier) {
    Canvas(modifier) {
        val radius = CornerRadius(size.height / 2f)
        drawRoundRect(
            color = Color.White.copy(alpha = 0.10f),
            size = size,
            cornerRadius = radius,
        )
        val filled = size.width * gain.coerceIn(0f, 1f)
        if (filled > 1f) {
            drawRoundRect(
                brush = Brush.horizontalGradient(
                    listOf(ConsoleColor.brass, ConsoleColor.lamp),
                ),
                size = Size(filled, size.height),
                cornerRadius = radius,
            )
        }
    }
}

/** 曲目卡:标题 + 作曲家/速度,右侧是序号;只有一首时不可点。 */
@Composable
private fun SongCard() {
    val songs = ThereminSession.songs.value
    val current = SongLibrary.select(songs, ThereminSession.songId.value)
    val index = songs.indexOfFirst { it.id == current?.id }
    var open by remember { mutableStateOf(false) }
    val shape = RoundedCornerShape(CONSOLE_TILE_RADIUS)
    val subtitle = current?.let { song ->
        val composer = song.composer ?: "本地曲库"
        String.format(Locale.US, "%s · %.0f BPM", composer, song.bpm)
    } ?: "把 .song 放进 assets/songs"

    Box {
        ClickableSurface(
            onClick = { if (songs.isNotEmpty()) open = true },
            enabled = songs.size > 1,
            modifier = Modifier.fillMaxWidth().height(SONG_CARD_HEIGHT),
        ) {
            Row(
                modifier = Modifier.fillMaxSize().padding(horizontal = 16.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Box(
                    modifier = Modifier
                        .size(34.dp)
                        .clip(CircleShape)
                        .background(ConsoleColor.brass.copy(alpha = 0.12f)),
                    contentAlignment = Alignment.Center,
                ) {
                    Glyph(GlyphKind.Note, Modifier.size(16.dp), color = ConsoleColor.brassBright)
                }
                Spacer(Modifier.width(12.dp))
                Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.Center) {
                    Text(
                        text = current?.title ?: "曲库为空",
                        style = PicoTheme.typography.titleMedium.copy(fontWeight = FontWeight.SemiBold),
                        color = ConsoleColor.ivory,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    Spacer(Modifier.height(2.dp))
                    Text(
                        text = subtitle,
                        style = consoleCaptionStyle(),
                        color = ConsoleColor.muted,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
                Text(
                    text = if (index >= 0) "${index + 1} / ${songs.size}" else "—",
                    style = PicoTheme.typography.labelSmall.copy(letterSpacing = 0.6.sp),
                    color = ConsoleColor.muted,
                    maxLines = 1,
                )
                if (songs.size > 1) {
                    Spacer(Modifier.width(8.dp))
                    Glyph(GlyphKind.ChevronRight, Modifier.size(12.dp), color = ConsoleColor.brass)
                }
            }
        }
        if (open) {
            Menu(onDismissRequest = { open = false }, hasScrollIndicator = songs.size > 6) {
                songs.forEach { song ->
                    MenuItem(
                        title = { Text(song.title) },
                        contentColors = MenuItemDefaults.menuItemColors(
                            containerColor = Color.Transparent,
                            titleColor = ConsoleColor.onBrass,
                        ),
                        onClick = {
                            ThereminSession.songId.value = song.id
                            open = false
                        },
                    )
                }
            }
        }
    }
}

/** 自动演示开关:没人演奏时用虚拟手弹当前曲子。 */
@Composable
private fun DemoSwitchRow(demo: Boolean, onDemoChange: (Boolean) -> Unit) {
    SwitchRow(
        title = "自动演示",
        description = "没人演奏时,虚拟手自动弹奏选中的曲子",
        checked = demo,
        onCheckedChange = onDemoChange,
    )
}

/**
 * 「音高控制」:三种方式并排(真实距离 / X 轴 / Y 轴),选中的那一格是实心黄铜。
 *
 * 改的只是"音高量哪一段距离"(见 [PitchControlMode] 和 engine 里的 `PitchControl`):
 * 真实距离 = 手到天线杆的绝对距离;X 轴 = 只算左右;Y 轴 = 只算前后(桌面的两根水平轴,
 * 天线的高度不参与)。音域、音量手势、音色都不受影响。改完立刻生效,并记进 SharedPreferences。
 */
@Composable
private fun PitchModeRow() {
    val selected = ThereminSession.pitchControlMode.value
    Row(
        modifier = Modifier.fillMaxWidth().height(PITCH_MODE_HEIGHT),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Text(
            text = "音高控制",
            style = consoleSectionStyle(),
            color = ConsoleColor.dim,
            modifier = Modifier.width(PITCH_MODE_LABEL_WIDTH),
            maxLines = 1,
        )
        PitchControlMode.entries.forEach { mode ->
            ChoiceChip(
                label = mode.label,
                hint = mode.hint,
                selected = mode == selected,
                onClick = { ThereminSession.setPitchControlMode(mode) },
                modifier = Modifier.weight(1f).fillMaxHeight(),
            )
        }
    }
}

/** 一行开关:标题 + 一行解释,右侧是开关。自动演示、音高标尺和游戏调整模式共用。 */
@Composable
internal fun SwitchRow(
    title: String,
    description: String,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit,
) {
    Row(
        modifier = Modifier.fillMaxWidth().height(44.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.Center) {
            Text(
                text = title,
                style = PicoTheme.typography.titleSmall.copy(fontWeight = FontWeight.SemiBold),
                color = ConsoleColor.ivory,
                maxLines = 1,
            )
            Text(
                text = description,
                style = PicoTheme.typography.bodySmall.copy(letterSpacing = 0.1.sp),
                color = ConsoleColor.muted,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
        Switch(
            checked = checked,
            onCheckedChange = onCheckedChange,
            colors = SwitchDefaults.switchColors(
                checkedThumbColor = ConsoleColor.onBrass,
                checkedTrackColor = ConsoleColor.lamp,
                uncheckedThumbColor = ConsoleColor.ivory.copy(alpha = 0.92f),
                uncheckedTrackColor = Color.White.copy(alpha = 0.14f),
            ),
        )
    }
}

/** 音域下拉框:上面小标签、下面音名 + 频率,右侧一个下拉箭头。 */
@Composable
private fun NoteField(
    label: String,
    midi: Int,
    options: IntRange,
    modifier: Modifier = Modifier,
    onSelect: (Int) -> Unit,
) {
    var open by remember { mutableStateOf(false) }
    Box(modifier) {
        ClickableSurface(
            onClick = { open = true },
            modifier = Modifier.fillMaxWidth().height(FIELD_HEIGHT),
        ) {
            Row(
                modifier = Modifier.fillMaxSize().padding(horizontal = 14.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.Center) {
                    Text(
                        text = label,
                        style = PicoTheme.typography.labelSmall.copy(letterSpacing = 0.6.sp),
                        color = ConsoleColor.muted,
                        maxLines = 1,
                    )
                    Spacer(Modifier.height(2.dp))
                    Text(
                        text = noteText(midi),
                        style = consoleValueStyle().copy(fontSize = 15.sp),
                        color = ConsoleColor.ivory,
                        maxLines = 1,
                    )
                }
                Glyph(GlyphKind.ChevronDown, Modifier.size(11.dp), color = ConsoleColor.brass)
            }
        }
        if (open) {
            Menu(onDismissRequest = { open = false }, hasScrollIndicator = true) {
                options.forEach { option ->
                    MenuItem(
                        title = { Text(noteText(option)) },
                        contentColors = MenuItemDefaults.menuItemColors(
                            containerColor = Color.Transparent,
                            titleColor = ConsoleColor.onBrass,
                        ),
                        onClick = {
                            onSelect(option)
                            open = false
                        },
                    )
                }
            }
        }
    }
}

/** 一行滑块:左边标签,中间滑轨,右边当前值。调音滑块和游戏调整模式共用。 */
@Composable
internal fun SliderRow(
    label: String,
    value: Float,
    range: ClosedFloatingPointRange<Float>,
    valueText: String,
    onValueChange: (Float) -> Unit,
) {
    Row(
        modifier = Modifier.fillMaxWidth().height(52.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Text(
            text = label,
            style = consoleSectionStyle(),
            color = ConsoleColor.dim,
            modifier = Modifier.width(SLIDER_LABEL_WIDTH),
            maxLines = 1,
        )
        Slider(
            value = value,
            onValueChange = onValueChange,
            valueRange = range,
            modifier = Modifier.weight(1f),
            sliderSpec = SliderDefaults.Regular,
            colors = SliderDefaults.sliderColors(
                trackColor = Color.White.copy(alpha = 0.10f),
                progressColor = ConsoleColor.brass,
                progressHighColor = ConsoleColor.brassBright,
                thumbColor = ConsoleColor.ivory,
                thumbHighColor = ConsoleColor.brassBright,
                segmentDotColor = ConsoleColor.brass,
            ),
        )
        Box(modifier = Modifier.width(SLIDER_VALUE_WIDTH), contentAlignment = Alignment.CenterEnd) {
            Text(
                text = valueText,
                style = consoleValueStyle().copy(fontSize = 15.sp),
                color = ConsoleColor.brassBright,
                maxLines = 1,
            )
        }
    }
}

/**
 * 请求结束演奏:交给共享空间窗口去恢复窗口并关闭 Stage。
 * 如果窗口没有响应(例如它已被挂起),Stage 这边兜底自己关闭。
 */
private fun requestStop(navigator: SpatialNavigator, scope: CoroutineScope) {
    scope.launch {
        ThereminSession.stopRequested.value = true
        delay(400)
        if (ThereminSession.stopRequested.value) {
            ThereminSession.stopRequested.value = false
            Log.i("Theremin", "stop fallback: closeStage from stage")
            navigator.closeStage()
        }
    }
}

/** 把 SDK 的英文追踪状态翻成面板上能读的中文,免得脚注里冒出一串大写下划线。 */
private fun trackingLabel(status: String): String = when {
    status.isBlank() -> "未启动"
    status.contains("STARTED", ignoreCase = true) -> "追踪中"
    status.contains("PENDING", ignoreCase = true) -> "共享空间待命"
    status.contains("UNSUPPORTED", ignoreCase = true) -> "不可用"
    status.contains("SUPPORTED", ignoreCase = true) -> "可用"
    else -> status
}

/** 例如 "C3 · 130.8 Hz"。 */
private fun noteText(midi: Int): String =
    String.format(Locale.US, "%s · %.1f Hz", NoteNames.nameOf(midi), NoteNames.hzFromMidi(midi))

private fun rangeLabel(lowMidi: Int, highMidi: Int): String =
    "${NoteNames.nameOf(lowMidi)} – ${NoteNames.nameOf(highMidi)}"

private fun formatHz(hz: Double?): String =
    if (hz == null) "—" else String.format(Locale.US, "%,.1f Hz", hz)

private fun formatCapacitance(capacitancePF: Double?, distanceM: Float?): String {
    if (capacitancePF == null || distanceM == null || !distanceM.isFinite()) return "—"
    return String.format(Locale.US, "%.2f pF · %.1f cm", capacitancePF, distanceM * 100f)
}

private fun formatGain(gain: Double?, distanceM: Float?): String {
    if (gain == null || distanceM == null || !distanceM.isFinite()) return "—"
    return String.format(Locale.US, "%.0f%% · %.1f cm", gain * 100f, distanceM * 100f)
}
