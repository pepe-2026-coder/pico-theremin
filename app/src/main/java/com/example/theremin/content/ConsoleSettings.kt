package com.example.theremin.content

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.theremin.audio.NoteNames
import com.example.theremin.audio.PitchRange
import com.example.theremin.audio.SongLibrary
import com.example.theremin.engine.PitchControlMode
import com.example.theremin.game.GamePlayMode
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
import kotlinx.coroutines.delay
import java.util.Locale

private val FIELD_HEIGHT = 52.dp
private val SLIDER_LABEL_WIDTH = 64.dp
private val SLIDER_VALUE_WIDTH = 78.dp
internal enum class SettingsHost { HOME, PLAY, GAME }
private enum class Tab(val label: String) { ASSIST("辅助"), TUNING("调音"), READINGS("读数") }

/** 设置从同一入口返回。所有量测集中到读数页，避免设置开关随实时数据跳动。 */
@Composable
internal fun ConsoleSettings(host: SettingsHost, onBack: () -> Unit, onExit: (() -> Unit)? = null) {
    val game = host == SettingsHost.GAME
    val s = ThereminSession
    var tab by remember { mutableStateOf(Tab.ASSIST) }
    Column(Modifier.fillMaxSize()) {
        ConsolePageHeader("设置", onBack, if (game) "调整完成" else "返回") {}
        Spacer(Modifier.height(16.dp))
        PanelTabs(Tab.entries, tab, { it.label }) { tab = it }
        Spacer(Modifier.height(16.dp))
        val scroll = androidx.compose.runtime.key(tab) { rememberScrollState() }
        Column(Modifier.fillMaxWidth().weight(1f).verticalScroll(scroll)) {
            when (tab) {
                Tab.ASSIST -> {
                    val gap = if (game) 0.dp else 12.dp
                    SwitchRow("MR 模式", when {
                        s.hallFailed.value -> "剧院未加载，已恢复透视"
                        s.mrMode.value -> "透视真实房间"
                        else -> "沉浸剧院"
                    }, s.mrMode.value, enabled = !s.hallFailed.value) {
                        s.mrMode.value = it
                        PlayPlacement.saveSession()
                    }
                    Spacer(Modifier.height(8.dp))
                    Hairline()
                    Spacer(Modifier.height(8.dp))
                    Spacer(Modifier.height(gap))
                    SingleHandSwitch()
                    Spacer(Modifier.height(gap))
                    SwitchRow("吸附到标准音", when {
                        host == SettingsHost.PLAY && s.view.value == PlayView.LESSON -> "跟弹时始终吸附"
                        game && s.gamePlayMode.value == GamePlayMode.SIMPLE -> "仅影响真实演奏"
                        else -> ""
                    }, s.pitchSnap.value, onCheckedChange = s::setPitchSnap)
                    Spacer(Modifier.height(gap))
                    SwitchRow("音高标尺", "", s.pitchRuler.value) {
                        s.pitchRuler.value = it
                        PlayPlacement.saveSession()
                    }
                    if (game) {
                        SwitchRow("减少震动与闪光", "", s.reduceJuice.value) {
                            s.reduceJuice.value = it
                            PlayPlacement.saveSession()
                        }
                    }
                    if (host != SettingsHost.HOME) {
                        Spacer(Modifier.height(12.dp))
                        Text("双手握拳移动琴台，捏住两侧调宽", style = consoleCaptionStyle(), color = ConsoleColor.dim)
                    }
                }
                Tab.TUNING -> PitchControls(host)
                Tab.READINGS -> Readings()
            }
        }
        if (onExit != null) {
            Spacer(Modifier.height(8.dp))
            ExitButton(onExit, Modifier.fillMaxWidth().height(52.dp), game)
        }
    }
}

@Composable
private fun Readings() {
    val s = ThereminSession
    val t = s.telemetry.value
    val sounding = s.powerOn.value && t != null && t.pitchInRange && t.volumeInRange && t.volumeGain > .001
    val frequency = if (sounding) String.format(Locale.US, "%.1f Hz", t.beatHz) else "—"
    val values = listOf(
        "音高" to if (sounding) t.note?.let { NoteNames.nameOf(it.midi) }.orEmpty() else "静音",
        "差频" to frequency,
        "音高天线" to if (t?.pitchInRange == true) formatCapacitance(t.pitchCapacitancePF, t.pitchDistanceM) else "—",
        "音量天线" to when {
            t?.autoVolume == true -> "自动"
            t?.volumeInRange == true -> formatGain(t.volumeGain, t.volumeDistanceM)
            else -> "—"
        },
        "手部追踪" to PlayHints.trackingLabel(s.trackingStatus.value),
        "音域" to rangeLabel(s.lowMidi.value, s.highMidi.value),
    )
    ReadoutList(values)
}

@Composable
private fun PitchControls(host: SettingsHost) {
    val s = ThereminSession
    val low = s.lowMidi.value
    val high = s.highMidi.value
    var notice by remember { mutableStateOf<String?>(null) }
    LaunchedEffect(notice) {
        if (notice != null) {
            delay(2600)
            notice = null
        }
    }
    fun rangeChanged(range: Pair<Int, Int>, lowChanged: Boolean) {
        val (newLow, newHigh) = range
        if (newLow == low && newHigh == high) return
        s.lowMidi.value = newLow
        s.highMidi.value = newHigh
        if (host == SettingsHost.PLAY) s.prepareLesson()
        PlayPlacement.saveSession()
        notice = when {
            lowChanged && newHigh != high -> "最高音已调至 ${NoteNames.nameOf(newHigh)}，保留一个八度"
            !lowChanged && newLow != low -> "最低音已调至 ${NoteNames.nameOf(newLow)}，保留一个八度"
            else -> null
        }
    }
    Text("音高控制", style = consoleSectionStyle(), color = ConsoleColor.dim)
    Spacer(Modifier.height(8.dp))
    ChoiceRow(PitchControlMode.entries, s.pitchControlMode.value, { it.label }, s::setPitchControlMode)
    Spacer(Modifier.height(16.dp))
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        NoteField("最低音", low, PitchRange.MIN_LOW_MIDI..PitchRange.MAX_LOW_MIDI, Modifier.weight(1f)) {
            rangeChanged(PitchRange.clampLow(it, high), true)
        }
        NoteField("最高音", high, PitchRange.MIN_HIGH_MIDI..PitchRange.MAX_HIGH_MIDI, Modifier.weight(1f)) {
            rangeChanged(PitchRange.clampHigh(low, it), false)
        }
    }
    Spacer(Modifier.height(8.dp))
    val song = SongLibrary.select(s.songs.value, s.songId.value)
    val fits = song == null || song.transposition(low, high) != null
    if (notice != null || !fits) {
        Text(notice ?: "当前曲目超出音域，请扩大音域", color = ConsoleColor.danger, style = consoleCaptionStyle())
    }
    Spacer(Modifier.height(8.dp))
    SliderRow("线性度", s.softening.value, 0f..0.15f,
        String.format(Locale.US, "%.0f cm", s.softening.value * 100f)) { s.softening.value = it }
    SliderRow("明亮度", s.brightness.value, 0f..3f,
        String.format(Locale.US, "%.1f", s.brightness.value)) { s.brightness.value = it }
    DisposableEffect(Unit) { onDispose { PlayPlacement.saveSession() } }
}

@Composable
internal fun SingleHandSwitch() {
    SwitchRow("单手辅助", "", ThereminSession.singleHand.value, onCheckedChange = ThereminSession::setSingleHand)
}

/** 一行开关:标题 + 一行解释,右侧是开关。自动演示、音高标尺和游戏调整模式共用。 */
@Composable
internal fun SwitchRow(
    title: String,
    description: String,
    checked: Boolean,
    enabled: Boolean = true,
    onCheckedChange: (Boolean) -> Unit,
) {
    // 整行都能点:VR 里用手指点开关本体(约 20×44dp)比点整行难得多。
    // 由整行统一处理点击和选中状态，避免手势命中两个开关。
    // 高度用 heightIn 而不是固定 height:两行字(标题 + 说明)的行高由字体决定,
    // 写死 44dp 时在演奏面板(没有 ScaledDensity)里会装不下、文字溢到下一行上。
    val shape = RoundedCornerShape(10.dp)
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = 52.dp)
            .padding(vertical = 2.dp)
            .clip(shape)
            .toggleable(value = checked, enabled = enabled, role = Role.Switch, onValueChange = onCheckedChange),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.Center) {
            Text(
                text = title,
                style = PicoTheme.typography.titleMedium.copy(fontSize = 17.sp, fontWeight = FontWeight.Medium),
                color = ConsoleColor.ivory,
                maxLines = 1,
            )
            if (description.isNotEmpty()) Text(
                text = description,
                style = consoleCaptionStyle(),
                color = ConsoleColor.muted,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
        Spacer(Modifier.width(10.dp))
        Switch(
            checked = checked,
            onCheckedChange = null,
            enabled = enabled,
            modifier = Modifier.clearAndSetSemantics {},
            colors = SwitchDefaults.switchColors(
                checkedThumbColor = ConsoleColor.onBrass,
                checkedTrackColor = ConsoleColor.lamp,
                uncheckedThumbColor = ConsoleColor.ivory.copy(alpha = 0.92f),
                uncheckedTrackColor = Color.White.copy(alpha = 0.14f),
            ),
        )
    }
}

/**
 * 只在展开音域列表时显示频率。
 */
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
                        text = NoteNames.nameOf(midi),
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
private fun SliderRow(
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
            modifier = Modifier.weight(1f).semantics { contentDescription = label },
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

/** 例如 "C3 · 130.8 Hz"。 */
private fun noteText(midi: Int): String =
    String.format(Locale.US, "%s · %.1f Hz", NoteNames.nameOf(midi), NoteNames.hzFromMidi(midi))

internal fun rangeLabel(lowMidi: Int, highMidi: Int): String =
    "${NoteNames.nameOf(lowMidi)} – ${NoteNames.nameOf(highMidi)}"

internal fun formatCapacitance(capacitancePF: Double?, distanceM: Float?): String {
    if (capacitancePF == null || distanceM == null || !distanceM.isFinite()) return "—"
    return String.format(Locale.US, "%.2f pF · %.1f cm", capacitancePF, distanceM * 100f)
}

internal fun formatGain(gain: Double?, distanceM: Float?): String {
    if (gain == null || distanceM == null || !distanceM.isFinite()) return "—"
    return String.format(Locale.US, "%.0f%% · %.1f cm", gain * 100f, distanceM * 100f)
}

@Composable
internal fun ExitButton(onClick: () -> Unit, modifier: Modifier, game: Boolean = true) {
    // 危险动作二次确认:第一次按下把文案换成「再按一次结束」,2.6 秒内不按就回弹。
    // VR 里用手点 48dp 按钮容错本来就差,误触「结束游戏」会直接关掉 Stage、丢掉这一局回到共享空间,
    // 是全篇最贵的一次误触,不能单击就走。
    var armed by remember { mutableStateOf(false) }
    LaunchedEffect(armed) {
        if (armed) {
            delay(2600)
            armed = false
        }
    }
    Button(
        onClick = { if (!game || armed) onClick() else armed = true },
        modifier = modifier,
        size = ButtonDefaults.Max,
        shape = RoundedCornerShape(14.dp),
        colors = ButtonDefaults.buttonColors(
            containerColor = if (armed) ConsoleColor.danger.copy(alpha = 0.9f) else ConsoleColor.surfaceRaised,
            contentColor = if (armed) ConsoleColor.onBrass else ConsoleColor.dim,
        ),
        contentPadding = PaddingValues(horizontal = 16.dp),
    ) {
        Glyph(
            GlyphKind.Power,
            Modifier.size(14.dp),
            color = if (armed) ConsoleColor.onBrass else ConsoleColor.dim,
        )
        Spacer(Modifier.width(10.dp))
        Text(
            text = if (armed) "再按一次结束" else if (game) "结束游戏" else "结束演奏",
            style = PicoTheme.typography.titleMedium.copy(fontWeight = FontWeight.SemiBold),
            color = if (armed) ConsoleColor.onBrass else ConsoleColor.dim,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}
