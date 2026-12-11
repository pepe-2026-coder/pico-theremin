package com.example.theremin.content

import android.util.Log
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.scale
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.example.theremin.audio.NoteNames
import com.example.theremin.audio.PitchRange
import com.example.theremin.audio.SongLibrary
import com.example.theremin.audio.Timbre
import com.pico.spatial.ui.design.Button
import com.pico.spatial.ui.design.ButtonDefaults
import com.pico.spatial.ui.design.PicoTheme
import com.pico.spatial.ui.design.Slider
import com.pico.spatial.ui.design.SliderDefaults
import com.pico.spatial.ui.design.Switch
import com.pico.spatial.ui.design.ToggleButton
import com.pico.spatial.ui.design.ToggleButtonDefaults
import com.pico.spatial.ui.design.Text
import com.pico.spatial.ui.design.menu.Menu
import com.pico.spatial.ui.design.menu.MenuItem
import com.pico.spatial.ui.foundation.material.backgroundMaterial
import com.pico.spatial.ui.platform.containers.LocalSpatialNavigator
import com.pico.spatial.ui.platform.containers.SpatialNavigator
import com.pico.spatial.ui.platform.containers.StageStyle
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import java.util.Locale

// ───── 布局常量 ─────
// 面板挂在场景里,是用裸手捏合去点的,没有手指遮挡视线,点偏了就是点错了。
// 所以可点的东西按 PICO 设计规范的"交互热区 56dp"取尺寸,相邻两个热区之间至少留 16dp;
// 不可点的读数保持紧凑,把面板的高度让给可点的控件。

/** 面板四周的留白:控件不贴边,点在边缘时不会掉到面板外。 */
private val PANEL_PADDING = 24.dp

/** 演奏时的紧凑面板四周的留白。 */
private val PLAY_PANEL_PADDING = 20.dp

/** 可交互控件的高度:按钮、开关、下拉框都是 56dp。 */
private val CONTROL_HEIGHT = 56.dp

/**
 * 音色按钮两侧的内边距。Max 尺寸默认是 32dp,四个按钮排一行实测要 493dp,面板留不下这么多余量,
 * 收一点;高度不变,仍是 56dp 的胶囊。
 */
private val TIMBRE_BUTTON_PADDING = PaddingValues(horizontal = 24.dp)

/** 演奏面板里按钮两侧的内边距:面板要紧凑,收得更窄(一行约 396dp)。 */
private val PLAY_BUTTON_PADDING = PaddingValues(horizontal = 16.dp)

/** 相邻两个可交互控件之间的间距。 */
private val CONTROL_GAP = 16.dp

/** 同一行里"开始演奏"和两个开关之间的间距:这两类控件误触的后果最严重,隔得远一些。 */
private val SWITCH_GROUP_GAP = 32.dp

/** 分组之间的间距:读数区到操作区,以及"结束演奏"这类独立操作的上下。 */
private val GROUP_GAP = 24.dp

/** 一行里放两个下拉框时,左侧标签的宽度(整行的标签放不下)。 */
private val HALF_LABEL_WIDTH = 64.dp

/** 两列读数之间的间距。 */
private val READOUT_COLUMN_GAP = 40.dp

/** 只读读数行之间的间距。 */
private val READOUT_GAP = 4.dp

/** 设置项左侧标签的宽度。 */
private val LABEL_WIDTH = 84.dp

/** 标签和它右边控件之间的距离。 */
private val LABEL_GAP = 12.dp

/** 滑块右侧数值的宽度。 */
private val VALUE_WIDTH = 96.dp

/**
 * 开关的放大倍数,以及为放大后多占的位置补的边距。
 * Switch 自身固定占 40×36dp(32×20 的轨道加四周的热区),放大 1.5 倍后是 60×54dp,
 * 四周补 10dp,布局上正好是 60×56dp:放大后的热区都落在自己的格子里,不会盖到邻居。
 */
private const val SWITCH_SCALE = 1.5f
private val SWITCH_SCALE_PADDING = 10.dp

// ───── 面板的视觉基调 ─────
// 参照对象本身:1920 年代的电子乐器 —— 胡桃木机箱、黄铜、象牙色刻度盘。
// 所以面板是暖象牙纸面 + 一圈黄铜细线,字用近黑的墨色,状态灯用机箱上那颗绿色指示灯的颜色。
// 所有按钮仍是主题里的深色胶囊,像盖在纸面上的印章,不再额外加装饰。

/** 墨色:面板上的主要文字。 */
private val INK = Color(0xFF1C1913)

/** 墨色的浅调:次要说明。 */
private val INK_DIM = Color(0xFF6E6452)

/** 面板底色:暖象牙,比主题的灰白纸更接近乐器上的刻度盘。 */
private val PANEL_FACE = Color(0xFFF1EADB)

/** 黄铜细线:只画一圈内框和分隔线,不做圆角卡片。 */
private val PANEL_RULE = Color(0xFFC2A05A)

/** 状态灯的绿色,取自机箱上的电源指示灯。 */
private val PANEL_LAMP = Color(0xFF4F7A46)

/** 内框离面板边缘的距离(px)和线宽(px)。 */
private const val PANEL_INSET = 14f
private const val PANEL_LINE = 1.6f

/**
 * 共享空间的面板,分两页:
 *
 *  - 主界面:两个模式按钮、一个"设置"入口,最下面是演示曲目的下拉框和演示开关;
 *  - 设置页:读数、音域、两个调音滑块,点"返回"回到主界面。
 *
 * 底色和黄铜细线是自己画的,不复用 `backgroundMaterial()`,免得又变成一张通用卡片。
 */
@Composable
fun HudPanel() {
    var settings by remember { mutableStateOf(false) }
    Box(modifier = Modifier.fillMaxSize()) {
        Canvas(modifier = Modifier.matchParentSize()) {
            drawRect(PANEL_FACE)
            drawRect(
                color = PANEL_RULE,
                topLeft = Offset(PANEL_INSET, PANEL_INSET),
                size = Size(size.width - PANEL_INSET * 2f, size.height - PANEL_INSET * 2f),
                style = Stroke(width = PANEL_LINE),
            )
        }
        Column(modifier = Modifier.fillMaxSize().padding(PANEL_PADDING)) {
            if (settings) {
                SettingsPage(onBack = { settings = false })
            } else {
                MainPage(onSettings = { settings = true })
            }
        }
    }
}

/** 主界面:模式按钮、设置入口、演示曲目。 */
@Composable
private fun MainPage(onSettings: () -> Unit) {
    val stageOpen = ThereminSession.stageOpen.value
    val demo = ThereminSession.demoEnabled.value
    val navigator = LocalSpatialNavigator.current
    val scope = rememberCoroutineScope()

    Column(modifier = Modifier.fillMaxSize()) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(
                "特雷门琴",
                style = PicoTheme.typography.headlineSmall,
                color = INK,
            )
            Spacer(Modifier.weight(1f))
            // 状态灯:演示开着就亮
            Canvas(modifier = Modifier.size(10.dp)) {
                drawCircle(color = if (demo) PANEL_LAMP else INK_DIM.copy(alpha = 0.35f))
            }
            Spacer(Modifier.width(8.dp))
            Text(
                if (demo) "演示中" else "演示已关",
                style = PicoTheme.typography.bodyMedium,
                color = if (demo) PANEL_LAMP else INK_DIM,
            )
        }
        Spacer(Modifier.height(6.dp))
        Text(
            if (stageOpen) "演奏中" else "共享空间",
            style = PicoTheme.typography.bodyMedium,
            color = INK_DIM,
        )

        Spacer(Modifier.weight(1f))

        Button(
            onClick = {
                scope.launch {
                    if (stageOpen) {
                        requestStop(navigator, scope)
                    } else {
                        // 演奏在 Stage 里的小桌上进行;窗口的最小化由 HomeVolume 在 Stage 打开后处理
                        val result = navigator.openStage(ThereminSession.PLAY_STAGE_ID, StageStyle.Mixed)
                        Log.i("Theremin", "openStage=$result")
                    }
                }
            },
            size = ButtonDefaults.Max,
        ) {
            Text(if (stageOpen) "结束演奏" else "开始演奏")
        }
        Spacer(Modifier.height(10.dp))
        // 次要操作换成浅色开关按钮,和上面那颗实心的"开始演奏"拉开层次
        ToggleButton(
            checked = false,
            onCheckedChange = { Log.i("Theremin", "游戏模式还没做") },
            size = ToggleButtonDefaults.Max,
        ) {
            Text("游戏模式")
        }
        Spacer(Modifier.height(10.dp))
        ToggleButton(
            checked = false,
            onCheckedChange = { onSettings() },
            size = ToggleButtonDefaults.Max,
        ) {
            Text("设置")
        }

        Spacer(Modifier.weight(1f))

        // 黄铜分隔线:把"演奏"和"演示"两件事分开
        Canvas(modifier = Modifier.fillMaxWidth().height(1.dp)) {
            drawRect(color = PANEL_RULE.copy(alpha = 0.55f))
        }
        Spacer(Modifier.height(12.dp))

        Text(
            "演示曲目",
            style = PicoTheme.typography.bodyMedium,
            color = INK_DIM,
        )
        Spacer(Modifier.height(6.dp))
        SongDropdown()
        Spacer(Modifier.height(6.dp))
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                "演示",
                style = PicoTheme.typography.bodyMedium,
                color = INK_DIM,
            )
            Spacer(Modifier.weight(1f))
            SwitchControl("", demo) { ThereminSession.demoEnabled.value = it }
        }
    }
}

/** 设置页:读数、音域、调音滑块。 */
@Composable
private fun SettingsPage(onBack: () -> Unit) {
    val telemetry = ThereminSession.telemetry.value
    val lowMidi = ThereminSession.lowMidi.value
    val highMidi = ThereminSession.highMidi.value
    val rangeText = "${NoteNames.nameOf(lowMidi)} – ${NoteNames.nameOf(highMidi)}"
    val note = telemetry?.note
    val beatText = if (telemetry == null) {
        "—"
    } else {
        String.format(Locale.US, "%.1f Hz", telemetry.beatHz) +
            (note?.let { String.format(Locale.US, " %s%d %+d¢", it.name, it.octave, it.cents) } ?: "")
    }

    Column(modifier = Modifier.fillMaxSize()) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Button(onClick = onBack, size = ButtonDefaults.Max) {
                Text("返回")
            }
            Spacer(Modifier.width(14.dp))
            Text(
                "设置",
                style = PicoTheme.typography.titleLarge,
                color = INK,
            )
        }

        Spacer(Modifier.height(10.dp))
        Canvas(modifier = Modifier.fillMaxWidth().height(1.dp)) {
            drawRect(color = PANEL_RULE.copy(alpha = 0.55f))
        }
        Spacer(Modifier.height(10.dp))

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(READOUT_COLUMN_GAP),
        ) {
            Column(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(READOUT_GAP),
            ) {
                Readout("固定 f₁", formatHz(telemetry?.fixedOscillatorHz))
                Readout("可变 f₂", formatHz(telemetry?.variableOscillatorHz))
                Readout("差频 Δf", beatText)
            }
            Column(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(READOUT_GAP),
            ) {
                Readout(
                    "音高天线",
                    formatCapacitance(telemetry?.pitchCapacitancePF, telemetry?.pitchDistanceM),
                )
                Readout(
                    "音量天线",
                    formatGain(telemetry?.volumeGain, telemetry?.volumeCapacitancePF, telemetry?.volumeDistanceM),
                )
                Readout("音域", rangeText)
            }
        }

        Spacer(Modifier.height(12.dp))
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(CONTROL_GAP),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            NoteDropdown(
                label = "最低音",
                midi = lowMidi,
                options = PitchRange.MIN_LOW_MIDI..PitchRange.MAX_LOW_MIDI,
                modifier = Modifier.weight(1f),
                labelWidth = HALF_LABEL_WIDTH,
            ) { value ->
                val (low, high) = PitchRange.clampLow(value, ThereminSession.highMidi.value)
                ThereminSession.lowMidi.value = low
                ThereminSession.highMidi.value = high
            }
            NoteDropdown(
                label = "最高音",
                midi = highMidi,
                options = PitchRange.MIN_HIGH_MIDI..PitchRange.MAX_HIGH_MIDI,
                modifier = Modifier.weight(1f),
                labelWidth = HALF_LABEL_WIDTH,
            ) { value ->
                val (low, high) = PitchRange.clampHigh(ThereminSession.lowMidi.value, value)
                ThereminSession.lowMidi.value = low
                ThereminSession.highMidi.value = high
            }
        }

        Spacer(Modifier.height(10.dp))
        SliderRow(
            label = "线性度",
            value = ThereminSession.softening.value,
            range = 0f..0.15f,
            valueText = String.format(Locale.US, "%.0f cm", ThereminSession.softening.value * 100f),
        ) { ThereminSession.softening.value = it }

        Spacer(Modifier.height(10.dp))
        SliderRow(
            label = "明亮度",
            value = ThereminSession.brightness.value,
            range = 0f..3f,
            valueText = String.format(Locale.US, "%.1f", ThereminSession.brightness.value),
        ) { ThereminSession.brightness.value = it }
    }
}

/**
 * 演奏时的紧凑面板:只留音高、音量、距离读数、提示和"结束演奏",不挡视野。
 */
@Composable
fun PlayHudPanel() {
    val telemetry = ThereminSession.telemetry.value
    val navigator = LocalSpatialNavigator.current
    val scope = rememberCoroutineScope()
    val rangeText = "${NoteNames.nameOf(ThereminSession.lowMidi.value)} – ${NoteNames.nameOf(ThereminSession.highMidi.value)}"
    val note = telemetry?.note
    val beatText = if (telemetry == null) {
        "—"
    } else {
        String.format(Locale.US, "%.1f Hz", telemetry.beatHz) +
            (note?.let { String.format(Locale.US, " · %s%d %+d¢", it.name, it.octave, it.cents) } ?: "")
    }

    Column(
        modifier = Modifier.fillMaxSize().backgroundMaterial().padding(PLAY_PANEL_PADDING),
    ) {
        Text("特雷门琴 · 演奏中", style = PicoTheme.typography.titleLarge, color = PicoTheme.colorScheme.labelPrimary)
        Spacer(Modifier.height(4.dp))
        Text(
            "手:${ThereminSession.handSource.value} · 追踪:${ThereminSession.trackingStatus.value}",
            style = PicoTheme.typography.bodyMedium,
            color = PicoTheme.colorScheme.labelSecondary,
        )

        // 读数区:不可点,行距保持紧凑
        Spacer(Modifier.height(12.dp))
        Column(verticalArrangement = Arrangement.spacedBy(READOUT_GAP)) {
            Readout("音高", beatText)
            Readout("音高天线", formatCapacitance(telemetry?.pitchCapacitancePF, telemetry?.pitchDistanceM))
            Readout("音量", formatGain(telemetry?.volumeGain, telemetry?.volumeCapacitancePF, telemetry?.volumeDistanceM))
            Readout("音域", rangeText)
        }

        // 操作区:音色按钮和"结束演奏"之间隔着一行提示文字,不会连带点错
        Spacer(Modifier.height(GROUP_GAP))
        if (Timbre.enabled.size > 1) {
            TimbreSelector(contentPadding = PLAY_BUTTON_PADDING)
            Spacer(Modifier.height(CONTROL_GAP))
        }
        Text(
            "双手握拳抓住桌面,可调高度和角度",
            style = PicoTheme.typography.bodyMedium,
            color = PicoTheme.colorScheme.labelSecondary,
        )
        Spacer(Modifier.height(GROUP_GAP))
        // "结束演奏"靠右下:面板左下角正对着左手控音量的位置,手抬高了容易误触到
        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
            Button(
                onClick = { requestStop(navigator, scope) },
                size = ButtonDefaults.Max,
                contentPadding = PLAY_BUTTON_PADDING,
            ) {
                Text("结束演奏")
            }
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

@Composable
private fun Readout(label: String, value: String) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(label, style = PicoTheme.typography.bodyLarge, color = PicoTheme.colorScheme.labelSecondary)
        Text(value, style = PicoTheme.typography.titleMedium, color = PicoTheme.colorScheme.labelPrimary)
    }
}

/** 设置项左侧的标签:占一整行控件的高度,文字垂直居中,和右边的控件对齐。 */
@Composable
private fun ControlLabel(label: String) {
    Box(
        modifier = Modifier.width(LABEL_WIDTH).heightIn(min = CONTROL_HEIGHT),
        contentAlignment = Alignment.Center,
    ) {
        Text(label, style = PicoTheme.typography.bodyLarge, color = PicoTheme.colorScheme.labelSecondary)
    }
}

/** 文字加开关:开关放大到 60×56dp 的热区,和按钮一样高,两个开关之间隔着 32dp。 */
@Composable
private fun SwitchControl(label: String, checked: Boolean, onCheckedChange: (Boolean) -> Unit) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Text(label, style = PicoTheme.typography.bodyLarge, color = PicoTheme.colorScheme.labelSecondary)
        Switch(
            checked = checked,
            onCheckedChange = onCheckedChange,
            modifier = Modifier.padding(SWITCH_SCALE_PADDING).scale(SWITCH_SCALE),
        )
    }
}

@Composable
private fun SliderRow(
    label: String,
    value: Float,
    range: ClosedFloatingPointRange<Float>,
    valueText: String,
    onValueChange: (Float) -> Unit,
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(LABEL_GAP),
    ) {
        ControlLabel(label)
        Slider(
            value = value,
            onValueChange = onValueChange,
            valueRange = range,
            modifier = Modifier.weight(1f),
            sliderSpec = SliderDefaults.Max,
        )
        Text(
            valueText,
            style = PicoTheme.typography.bodyLarge,
            color = PicoTheme.colorScheme.labelPrimary,
            modifier = Modifier.width(VALUE_WIDTH),
        )
    }
}

/**
 * 曲目选择:下拉框,列出曲库里所有 `.song` 文件,按 `order` 排好。
 * 曲子和音色没有绑定关系,同一首曲子换任何音色都能弹。
 */
@Composable
private fun SongDropdown() {
    val songs = ThereminSession.songs.value
    val current = SongLibrary.select(songs, ThereminSession.songId.value)
    var open by remember { mutableStateOf(false) }
    Box {
        Button(onClick = { if (songs.isNotEmpty()) open = true }, size = ButtonDefaults.Max) {
            Text(current?.title ?: "曲库为空")
        }
        if (open) {
            Menu(onDismissRequest = { open = false }, hasScrollIndicator = songs.size > 6) {
                songs.forEach { song ->
                    MenuItem(
                        title = { Text(song.title) },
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

/** 音色选择:先只开特雷门琴,另外三种的演示曲还不准。 */
@Composable
private fun TimbreSelector(contentPadding: PaddingValues = TIMBRE_BUTTON_PADDING) {
    val current = ThereminSession.timbre.value
    val sampled = ThereminSession.sampleRanges.value[current]
    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Row(horizontalArrangement = Arrangement.spacedBy(CONTROL_GAP), verticalAlignment = Alignment.CenterVertically) {
            Timbre.enabled.forEach { timbre ->
                ToggleButton(
                    checked = current == timbre,
                    onCheckedChange = { ThereminSession.timbre.value = timbre },
                    size = ToggleButtonDefaults.Max,
                    contentPadding = contentPadding,
                ) {
                    Text(timbre.label)
                }
            }
        }
        if (sampled != null) {
            val rangeText = "${NoteNames.nameOf(sampled.first)} – ${NoteNames.nameOf(sampled.last)}"
            val outside = ThereminSession.lowMidi.value < sampled.first - OUT_OF_SAMPLE_RANGE ||
                ThereminSession.highMidi.value > sampled.last + OUT_OF_SAMPLE_RANGE
            Text(
                if (outside) "录音音域 $rangeText · 当前音域超出,超出部分音色会失真" else "录音音域 $rangeText",
                style = PicoTheme.typography.bodyMedium,
                color = if (outside) PicoTheme.colorScheme.error else PicoTheme.colorScheme.labelSecondary,
            )
        }
    }
}

/** 音域超出录音范围多少个半音以上时提示。 */
private const val OUT_OF_SAMPLE_RANGE = 12

/**
 * 音高下拉框:点按钮展开菜单,选项是范围内的所有半音,用音名标注。
 * [modifier] / [labelWidth] 让两个下拉框能并排各占半行。
 */
@Composable
private fun NoteDropdown(
    label: String,
    midi: Int,
    options: IntRange,
    modifier: Modifier = Modifier,
    labelWidth: Dp = LABEL_WIDTH,
    onSelect: (Int) -> Unit,
) {
    var open by remember { mutableStateOf(false) }
    Row(
        modifier = modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(LABEL_GAP),
    ) {
        Box(
            modifier = Modifier.width(labelWidth).heightIn(min = CONTROL_HEIGHT),
            contentAlignment = Alignment.Center,
        ) {
            Text(label, style = PicoTheme.typography.bodyLarge, color = PicoTheme.colorScheme.labelSecondary)
        }
        Box(Modifier.weight(1f)) {
            Button(onClick = { open = true }, size = ButtonDefaults.Max) { Text(noteText(midi)) }
            if (open) {
                Menu(onDismissRequest = { open = false }, hasScrollIndicator = true) {
                    options.forEach { option ->
                        MenuItem(
                            title = { Text(noteText(option)) },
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
}

/** 例如 "C3 · 130.8 Hz"。 */
private fun noteText(midi: Int): String =
    String.format(Locale.US, "%s · %.1f Hz", NoteNames.nameOf(midi), NoteNames.hzFromMidi(midi))

private fun formatHz(hz: Double?): String =
    if (hz == null) "—" else String.format(Locale.US, "%,.1f Hz", hz)

private fun formatCapacitance(capacitancePF: Double?, distanceM: Float?): String {
    if (capacitancePF == null || distanceM == null || !distanceM.isFinite()) return "—"
    return String.format(Locale.US, "%.2f pF · %.1f cm", capacitancePF, distanceM * 100f)
}

private fun formatGain(gain: Double?, capacitancePF: Double?, distanceM: Float?): String {
    if (gain == null || capacitancePF == null || distanceM == null || !distanceM.isFinite()) return "—"
    return String.format(Locale.US, "%.0f%% · %.2f pF · %.1f cm", gain * 100f, capacitancePF, distanceM * 100f)
}
