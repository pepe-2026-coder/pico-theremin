package com.example.theremin.content

import android.util.Log
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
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
import androidx.compose.foundation.layout.heightIn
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
import androidx.compose.runtime.rememberCoroutineScope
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
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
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
import com.pico.spatial.ui.platform.containers.OpenStageResult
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
    val powerOn = ThereminSession.powerOn.value
    val granted = ThereminSession.handTrackingGranted.value
    val trackingBroken = PlayHints.trackingBroken(tracking, granted, inFullSpace = stageOpen)
    val navigator = LocalSpatialNavigator.current
    val scope = rememberCoroutineScope()
    // 自动演示的曲子如果放不进当前音域,演示其实一声不响;状态灯不能还写"演示中"
    val demoPlayable = SongLibrary.select(ThereminSession.songs.value, ThereminSession.songId.value)
        ?.transposition(ThereminSession.lowMidi.value, ThereminSession.highMidi.value) != null
    // 点「开始演奏」到 Stage 真正打开之间有 0.4~0.6 秒搭场景(冷启动更久),期间按钮要给反馈:
    // 以前点了什么都不变,用户会以为没点中而反复点,甚至发起两次 openStage。
    var opening by remember { mutableStateOf(false) }
    LaunchedEffect(opening) {
        if (opening) {
            delay(3000)
            opening = false
        }
    }

    Column(modifier = Modifier.fillMaxSize()) {
        ConsoleHeader(
            eyebrow = "THEREMIN · SPATIAL",
            title = "特雷门琴",
            trailing = {
                StatusPill(
                    label = when {
                        stageOpen -> "演奏中"
                        trackingBroken -> "追踪异常"
                        demo && !demoPlayable -> "演示静音"
                        demo -> "演示中"
                        else -> "待机"
                    },
                    live = stageOpen || (demo && demoPlayable),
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
                        opening = true
                        ThereminSession.gameMode.value = false
                        val result = navigator.openStage(ThereminSession.PLAY_STAGE_ID, PLAY_STAGE_STYLE)
                        Log.i("Theremin", "openStage=$result")
                        // 只有真正打开了(stageOpen 会随生命周期置位)才保持"正在进入"的文案
                        if (result !is OpenStageResult.Allowed) opening = false
                    }
                }
            },
            enabled = !opening,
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
                text = when {
                    opening -> "正在进入演奏空间…"
                    stageOpen -> "结束演奏"
                    else -> "开始演奏"
                },
                style = PicoTheme.typography.titleLarge.copy(fontWeight = FontWeight.SemiBold, letterSpacing = 0.6.sp),
                color = ConsoleColor.onBrass,
            )
            Spacer(Modifier.weight(1f))
            // 这两个只是装饰,不要混进按钮的无障碍名字里(否则会读成"开始演奏 FULL SPACE")
            Text(
                text = if (opening) "LOADING" else if (stageOpen) "EXIT" else "FULL SPACE",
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
                        if (stageOpen || opening) return@launch
                        opening = true
                        ThereminSession.gameMode.value = true
                        val result = navigator.openStage(ThereminSession.PLAY_STAGE_ID, PLAY_STAGE_STYLE)
                        Log.i("Theremin", "openStage(game)=$result")
                        if (result !is OpenStageResult.Allowed) opening = false
                    }
                },
                enabled = !stageOpen && !opening,
                modifier = Modifier.weight(1f).height(SECONDARY_HEIGHT),
            ) {
                // 两行:标题 + 一句副标题。副标题必须换行 —— 之前和标题挤在同一行,
                // 在 1.75 米外看起来像"游戏模式跟音高与音量…"连成一串,读不出是两个信息。
                Row(
                    modifier = Modifier.fillMaxSize().padding(horizontal = 16.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.Center) {
                        Text(
                            text = "游戏模式",
                            style = PicoTheme.typography.titleMedium.copy(fontWeight = FontWeight.SemiBold),
                            color = if (stageOpen) ConsoleColor.dim else ConsoleColor.ivory,
                            maxLines = 1,
                        )
                        Spacer(Modifier.height(2.dp))
                        Text(
                            text = "跟跑道找音 · 抬左手控音量",
                            style = PicoTheme.typography.labelSmall.copy(fontSize = 11.sp, letterSpacing = 0.2.sp),
                            color = ConsoleColor.brass.copy(alpha = if (stageOpen) 0.4f else 0.78f),
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                    Spacer(Modifier.width(8.dp))
                    Glyph(
                        GlyphKind.ChevronRight,
                        Modifier.size(12.dp),
                        color = ConsoleColor.brass.copy(alpha = if (stageOpen) 0.3f else 0.7f),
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
                contentPadding = PaddingValues(horizontal = 16.dp),
            ) {
                Glyph(GlyphKind.Sliders, Modifier.size(16.dp), color = ConsoleColor.brass)
                Spacer(Modifier.width(10.dp))
                Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.Center) {
                    Text(
                        text = "设置",
                        style = PicoTheme.typography.titleMedium.copy(fontWeight = FontWeight.SemiBold),
                        color = ConsoleColor.ivory,
                        maxLines = 1,
                    )
                    Spacer(Modifier.height(2.dp))
                    Text(
                        text = "音高控制 · 音域 · 调音",
                        style = PicoTheme.typography.labelSmall.copy(fontSize = 11.sp, letterSpacing = 0.2.sp),
                        color = ConsoleColor.muted,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
                Glyph(GlyphKind.ChevronRight, Modifier.size(12.dp), color = ConsoleColor.muted)
            }
        }

        Spacer(Modifier.weight(1f))

        PlayTips()

        Spacer(Modifier.height(12.dp))
        Hairline()
        Spacer(Modifier.height(14.dp))

        Row(
            modifier = Modifier.fillMaxWidth().heightIn(min = 16.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text("演示曲目", style = consoleSectionStyle(), color = ConsoleColor.ivory)
            Spacer(Modifier.weight(1f))
            Eyebrow("DEMO SET", color = ConsoleColor.muted)
        }
        Spacer(Modifier.height(8.dp))
        SongCard()
        Spacer(Modifier.height(10.dp))
        DemoSwitchRow(demo = demo) {
            ThereminSession.demoEnabled.value = it
            PlayPlacement.saveSession()
        }

        Spacer(Modifier.height(12.dp))
        Row(
            modifier = Modifier.fillMaxWidth().height(14.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            // 这盏灯是"整台琴现在能不能出声"的健康灯:追踪断了/没授权/POWER 关了都要灭,不能一律绿着
            Lamp(
                on = !trackingBroken && powerOn,
                diameter = 6.dp,
                color = if (trackingBroken) ConsoleColor.danger else ConsoleColor.lamp,
            )
            Spacer(Modifier.width(7.dp))
            val trackingText = when {
                granted == false -> "手部追踪未授权 · 点此重新申请"
                trackingBroken -> "手部追踪 ${PlayHints.trackingLabel(tracking)}"
                !powerOn -> "POWER OFF · 捏一下拨杆打开"
                else -> "手部追踪 · ${PlayHints.trackingLabel(tracking)}"
            }
            Text(
                text = trackingText,
                modifier = Modifier.clickable(
                    enabled = granted == false,
                    role = Role.Button,
                ) { ThereminSession.requestHandTrackingPermission() },
                style = PicoTheme.typography.labelSmall.copy(letterSpacing = 0.2.sp, fontSize = 13.sp),
                color = if (trackingBroken || !powerOn) ConsoleColor.danger.copy(alpha = 0.9f) else ConsoleColor.muted,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                softWrap = false,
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
 * 主界面中间那块留白里的"演奏要领"。
 *
 * 主按钮下面和演示曲目之间本来有一大块弹性空白(约 110dp),在 1.75 米外看起来就是空了;
 * 这里用两行小字把"手怎么放"和"当前音高控制/吸附状态"讲清楚 ——
 * 后者会实质改变手感(轴模式、吸附),以前只有在设置页里才看得到。
 */
@Composable
private fun PlayTips() {
    val mode = ThereminSession.pitchControlMode.value
    val snap = ThereminSession.pitchSnap.value
    Row(
        modifier = Modifier.fillMaxWidth().heightIn(min = 16.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text("演奏要领", style = consoleSectionStyle(), color = ConsoleColor.ivory)
        Spacer(Modifier.weight(1f))
        Text(
            text = "音高控制 ${mode.label} · 吸附${if (snap) "开" else "关"}",
            style = PicoTheme.typography.labelSmall.copy(fontSize = 12.sp, letterSpacing = 0.2.sp),
            color = ConsoleColor.brass.copy(alpha = 0.78f),
            maxLines = 1,
        )
    }
    Spacer(Modifier.height(6.dp))
    Text(
        text = "右手伸向右侧音高天线定音高,左手抬到左侧音量环上方发声;双手握拳抓桌可调高度与角度。",
        style = consoleCaptionStyle(),
        color = ConsoleColor.muted,
        maxLines = 2,
    )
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
    val mode = ThereminSession.pitchControlMode.value
    val snap = ThereminSession.pitchSnap.value
    // 改一个音域端点时,PitchRange 会静默把另一个端点也钳走;用一行提示告诉用户发生了什么,
    // 否则"点完最高音自己变了"会被当成设置失灵。2.6 秒后自动淡出,不长期占着脚注。
    var rangeNotice by remember { mutableStateOf<String?>(null) }
    LaunchedEffect(rangeNotice) {
        if (rangeNotice != null) {
            delay(2600)
            rangeNotice = null
        }
    }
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
            MetricTile("差频 Δf", beatText, Modifier.weight(1f).height(METRIC_HEIGHT))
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
        Spacer(Modifier.height(6.dp))
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            // 第二行放"会改变发声的设置":以前这三格是固定 f₁(常数)和由 Δf 推得出来的 f₂,没有独立信息;
            // 音域又和页眉右上重复。改成控制方式/吸附/音域,一眼能看出当前手感为什么和上次不同。
            MetricTile("音高控制", mode.label, Modifier.weight(1f).height(METRIC_HEIGHT))
            MetricTile("吸附到标准音", if (snap) "开" else "关", Modifier.weight(1f).height(METRIC_HEIGHT))
            // 音域已经在页眉右上写着了,这一格改报追踪状态(共享主界面之外再看得到一次)
            MetricTile(
                "手部追踪",
                PlayHints.trackingLabel(ThereminSession.trackingStatus.value),
                Modifier.weight(1f).height(METRIC_HEIGHT),
            )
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
                val before = ThereminSession.highMidi.value
                val (low, high) = PitchRange.clampLow(value, before)
                ThereminSession.lowMidi.value = low
                ThereminSession.highMidi.value = high
                PlayPlacement.saveSession()
                if (high != before) {
                    rangeNotice = "最高音已自动调到 ${NoteNames.nameOf(high)}(音域至少隔一个八度)"
                }
            }
            NoteField(
                label = "最高音",
                midi = highMidi,
                options = PitchRange.MIN_HIGH_MIDI..PitchRange.MAX_HIGH_MIDI,
                modifier = Modifier.weight(1f),
            ) { value ->
                val before = ThereminSession.lowMidi.value
                val (low, high) = PitchRange.clampHigh(before, value)
                ThereminSession.lowMidi.value = low
                ThereminSession.highMidi.value = high
                PlayPlacement.saveSession()
                if (low != before) {
                    rangeNotice = "最低音已自动调到 ${NoteNames.nameOf(low)}(音域至少隔一个八度)"
                }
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
            text = rangeNotice ?: "三种音高控制与吸附即时生效 · 左手在环上方的高度决定音量",
            style = consoleCaptionStyle(),
            color = if (rangeNotice != null) ConsoleColor.brassBright else ConsoleColor.muted,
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
    val powerOn = ThereminSession.powerOn.value
    val granted = ThereminSession.handTrackingGranted.value
    val tracking = ThereminSession.trackingStatus.value
    val hand = ThereminSession.handSource.value
    // 演奏面板只挂在 Stage 里,进到这儿就是 Full Space
    val trackingBroken = PlayHints.trackingBroken(tracking, granted, inFullSpace = true)
    // POWER OFF 时整台琴静音:即使手在感应范围里,也必须显示"静音",不然用户会以为琴坏了
    val sounding = powerOn && telemetry?.pitchInRange == true
    val pitchInRange = telemetry?.pitchInRange == true
    val volumeInRange = telemetry?.volumeInRange == true
    val note = if (pitchInRange) telemetry?.note else null
    val gain = if (volumeInRange) telemetry?.volumeGain?.toFloat() ?: 0f else 0f
    // 没在发声时,主角位置放"静音"而不是一条破折号,免得大字号看起来像占位符坏了
    val noteName = when {
        !powerOn -> "静音"
        note != null -> "${note.name}${note.octave}"
        else -> "静音"
    }
    val cents = if (sounding) note?.let { String.format(Locale.US, "%+d¢", it.cents) } else null
    val hz = when {
        !powerOn -> "POWER OFF · 捏一下前面板拨杆"
        telemetry == null -> "—"
        !pitchInRange -> "等待右手靠近音高天线"
        else -> String.format(Locale.US, "%.1f Hz", telemetry.beatHz)
    }

    ConsoleHeader(
        eyebrow = "LIVE SESSION",
        title = "演奏中",
        titleStyle = PicoTheme.typography.headlineMedium.copy(fontWeight = FontWeight.Bold),
        trailing = {
            StatusPill(
                label = when {
                    !powerOn -> "POWER OFF"
                    trackingBroken -> "追踪异常"
                    pitchInRange -> "LIVE"
                    else -> "待命"
                },
                live = sounding && !trackingBroken,
            )
        },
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
                        !powerOn -> ConsoleColor.muted
                        note != null -> ConsoleColor.ivory
                        else -> ConsoleColor.muted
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
                color = if (!powerOn) ConsoleColor.danger.copy(alpha = 0.85f) else ConsoleColor.dim,
                maxLines = 1,
            )
        }
        // 音量只认"左手在环的正上方":手在侧面时显示"—"而不是 0%,
        // 0% 会被读成"抬得不够高",而真实含义是"手根本不在环上方",两者的修改动作完全不同。
        Column(
            modifier = Modifier.width(132.dp).alpha(if (volumeInRange) 1f else 0.5f),
            horizontalAlignment = Alignment.End,
        ) {
            Eyebrow("VOLUME", color = ConsoleColor.muted)
            Spacer(Modifier.height(2.dp))
            Text(
                text = if (volumeInRange) String.format(Locale.US, "%.0f%%", gain * 100f) else "—",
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

    Spacer(Modifier.height(10.dp))
    // 音分数字(比如 "+18¢")不够直观:这里给一条横向音准表,指针偏左偏低、偏右偏高,
    // 中间绿区是 ±10 音分。开着吸附时指针永远在中间,显示"标准音"。
    TuningMeter(
        cents = if (sounding) note?.cents else null,
        snap = ThereminSession.pitchSnap.value,
        modifier = Modifier.fillMaxWidth().height(76.dp),
    )

    Spacer(Modifier.height(10.dp))
    // 音域位置条:一眼看出"现在弹在音域的哪一段",不用抬头看远处的示波器。
    // 八度 C 画刻度,当前音是一根亮黄铜竖线。
    PitchRangeBar(
        currentMidi = if (sounding) telemetry?.note?.midi else null,
        lowMidi = ThereminSession.lowMidi.value,
        highMidi = ThereminSession.highMidi.value,
        modifier = Modifier.fillMaxWidth().height(76.dp),
    )

    Spacer(Modifier.weight(1f))

    // 底部提示是演奏时唯一能当场读到的引导:按手的位置说下一步,而不是永远写"握拳抓桌"。
    Row(
        modifier = Modifier.fillMaxWidth().heightIn(min = 16.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            text = PlayHints.gestureHint(tracking, telemetry, powerOn = powerOn, trackingGranted = granted),
            style = consoleCaptionStyle(),
            color = if (trackingBroken || !powerOn) ConsoleColor.danger.copy(alpha = 0.9f) else ConsoleColor.dim,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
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
        Lamp(
            on = !trackingBroken && powerOn,
            diameter = 6.dp,
            color = if (trackingBroken) ConsoleColor.danger else ConsoleColor.lamp,
        )
        Spacer(Modifier.width(7.dp))
        Text(
            text = "${PlayHints.trackingLabel(tracking)} · $hand",
            style = PicoTheme.typography.labelSmall.copy(letterSpacing = 0.2.sp, fontSize = 13.sp),
            color = if (trackingBroken) ConsoleColor.danger.copy(alpha = 0.9f) else ConsoleColor.muted,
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
    val navigator = LocalSpatialNavigator.current
    val scope = rememberCoroutineScope()
    // 设置页也要能看到实时读数:调线性度/明亮度/吸附时,主要参照就是"当前音名和音量",
    // 以前这一页只有右上角的音域,调完只能靠耳朵猜。
    val telemetry = ThereminSession.telemetry.value
    val powerOn = ThereminSession.powerOn.value
    val note = if (powerOn && telemetry?.pitchInRange == true) telemetry.note else null
    val liveText = when {
        !powerOn -> "POWER OFF"
        note != null -> "${note.name}${note.octave} ${String.format(Locale.US, "%+d¢", note.cents)}"
        else -> "静音"
    }
    val volumeText = if (telemetry?.volumeInRange == true) {
        String.format(Locale.US, "音量 %.0f%%", (telemetry.volumeGain * 100).coerceIn(0.0, 100.0))
    } else {
        "音量 —"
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
                Eyebrow("PLAY SETTINGS")
                Spacer(Modifier.height(3.dp))
                Text("设置", style = consoleTitleStyle(), color = ConsoleColor.ivory, maxLines = 1)
            }
            Column(horizontalAlignment = Alignment.End) {
                Eyebrow("LIVE", color = ConsoleColor.muted)
                Spacer(Modifier.height(3.dp))
                Text(
                    text = liveText,
                    style = PicoTheme.typography.titleMedium.copy(fontWeight = FontWeight.SemiBold),
                    color = if (note != null) ConsoleColor.brassBright else ConsoleColor.muted,
                    maxLines = 1,
                )
                Text(
                    text = volumeText,
                    style = PicoTheme.typography.labelSmall.copy(fontSize = 10.sp, letterSpacing = 0.2.sp),
                    color = ConsoleColor.muted,
                    maxLines = 1,
                )
            }
        }

        Spacer(Modifier.height(8.dp))

        // 音高控制方式放在最上面:演奏中想换"量哪段距离"时,第一眼就能点到
        PitchModeRow()

        Spacer(Modifier.height(4.dp))

        // 吸附:打开后发声音高吸到最近的半音(标准音高),和自由演奏的状态是同一个
        SwitchRow(
            title = "吸附到标准音",
            description = "手停在两格之间时,音高吸到最近的半音",
            checked = ThereminSession.pitchSnap.value,
        ) { ThereminSession.setPitchSnap(it) }

        Spacer(Modifier.height(4.dp))

        Row(
            modifier = Modifier.fillMaxWidth().heightIn(min = 16.dp),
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
        ) {
            ThereminSession.pitchRuler.value = it
            PlayPlacement.saveSession()
        }
        // 虚拟环境只有开/关两档。系统 Progressive 沉浸度会把琴和面板一起淡掉,
        // 所以改由应用自己切:这里只显示/隐藏剧院(见 TheaterScene.setVisible),琴和面板不参与。
        SwitchRow(
            title = "虚拟环境",
            description = "开 = 剧院场景,关 = 真实房间;琴和面板始终可见",
            checked = ThereminSession.virtualEnvironment.value,
        ) { ThereminSession.virtualEnvironment.value = it }

        Spacer(Modifier.weight(1f))

        Row(
            modifier = Modifier.fillMaxWidth().heightIn(min = 16.dp),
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

        Spacer(Modifier.height(4.dp))
        // 设置页也留一个退出入口:以前要"返回 → 结束演奏"两次,加上从演奏页进来就是三次
        Button(
            onClick = { requestStop(navigator, scope) },
            modifier = Modifier.fillMaxWidth().height(40.dp),
            size = ButtonDefaults.Max,
            shape = RoundedCornerShape(12.dp),
            colors = ButtonDefaults.buttonColors(
                containerColor = ConsoleColor.dangerSurface,
                contentColor = ConsoleColor.danger,
            ),
            contentPadding = PaddingValues(horizontal = 14.dp),
        ) {
            Glyph(GlyphKind.Power, Modifier.size(13.dp), color = ConsoleColor.danger)
            Spacer(Modifier.width(8.dp))
            Text(
                text = "结束演奏",
                style = PicoTheme.typography.titleSmall.copy(fontWeight = FontWeight.SemiBold),
                color = ConsoleColor.danger,
            )
        }

        Spacer(Modifier.height(4.dp))
        Text(
            text = "音域 ${rangeLabel(lowMidi, highMidi)} · 在共享控制台设置页调整",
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

/**
 * 横向音准表:中间 0 音分,左 −50¢、右 +50¢,指针随音分偏移。
 *
 * 大号音名旁边的 "+18¢" 要读才知道偏多少;这条表能一眼看出往哪边偏、偏多少。
 * 中间 ±10¢ 的绿区就是"很准"。开着吸附时发声被量化到标准音,指针停在正中,写"标准音"。
 * 手不在范围里(或 POWER OFF)时整块压成待命态,不拿 0 假装很准。
 */
@Composable
private fun TuningMeter(
    cents: Int?,
    snap: Boolean,
    modifier: Modifier = Modifier,
) {
    val active = cents != null
    val value = cents ?: 0
    val accent = when {
        !active -> ConsoleColor.muted
        snap || kotlin.math.abs(value) <= 10 -> ConsoleColor.lamp
        kotlin.math.abs(value) <= 25 -> ConsoleColor.brassBright
        else -> ConsoleColor.danger
    }
    val shape = RoundedCornerShape(CONSOLE_TILE_RADIUS)
    Column(
        modifier = modifier
            .clip(shape)
            .background(Brush.verticalGradient(listOf(ConsoleColor.surfaceRaised, ConsoleColor.surface)))
            .border(1.dp, Color.White.copy(alpha = 0.05f), shape)
            .padding(horizontal = 14.dp, vertical = 8.dp),
        verticalArrangement = Arrangement.Center,
    ) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Text("音准", style = consoleSectionStyle(), color = ConsoleColor.dim)
            Spacer(Modifier.width(10.dp))
            Text(
                text = when {
                    !active -> "—"
                    snap -> "标准音"
                    else -> String.format(Locale.US, "%+d¢", value)
                },
                style = consoleValueStyle().copy(fontSize = 15.sp, fontWeight = FontWeight.Bold),
                color = accent,
                maxLines = 1,
            )
            Spacer(Modifier.weight(1f))
            Text(
                text = when {
                    !active -> "等待发声"
                    snap -> "吸附已打开"
                    kotlin.math.abs(value) <= 10 -> "很准"
                    value > 0 -> "偏高 · 手远离天线"
                    else -> "偏低 · 手靠近天线"
                },
                style = consoleCaptionStyle(),
                color = if (active) accent.copy(alpha = 0.85f) else ConsoleColor.muted,
                maxLines = 1,
            )
        }
        Spacer(Modifier.height(6.dp))
        Canvas(Modifier.fillMaxWidth().height(14.dp)) {
            val h = size.height
            val cy = h / 2f
            val radius = CornerRadius(h / 2f)
            drawRoundRect(Color.White.copy(alpha = 0.07f), size = size, cornerRadius = radius)
            // ±10 音分的准区(中间 20% 宽)
            drawRoundRect(
                color = ConsoleColor.lamp.copy(alpha = if (active) 0.16f else 0.06f),
                topLeft = Offset(size.width * 0.40f, 0f),
                size = Size(size.width * 0.20f, h),
            )
            // 刻度:−50 / −25 / 0 / +25 / +50 音分
            for (step in -2..2) {
                val x = size.width * (0.5f + step * 0.25f)
                val isCenter = step == 0
                drawLine(
                    color = if (isCenter) ConsoleColor.brass.copy(alpha = 0.55f) else Color.White.copy(alpha = 0.16f),
                    start = Offset(x, if (isCenter) 0f else h * 0.28f),
                    end = Offset(x, if (isCenter) h else h * 0.72f),
                    strokeWidth = if (isCenter) 1.5f else 1f,
                )
            }
            if (active) {
                val normalized = (0.5f + value / 100f).coerceIn(0.02f, 0.98f)
                val x = size.width * normalized
                // 指针:一根竖条 + 顶端一颗圆点
                drawLine(
                    color = accent,
                    start = Offset(x, -1f),
                    end = Offset(x, h + 1f),
                    strokeWidth = 2.5.dp.toPx(),
                )
                drawCircle(accent, radius = 3.dp.toPx(), center = Offset(x, cy))
                drawCircle(Color.White.copy(alpha = 0.65f), radius = 1.2.dp.toPx(), center = Offset(x, cy - 1.dp.toPx()))
            }
        }
        Spacer(Modifier.height(3.dp))
        Row(Modifier.fillMaxWidth()) {
            Text("-50¢", style = captionTiny(), color = ConsoleColor.faint, maxLines = 1)
            Spacer(Modifier.weight(1f))
            Text("0", style = captionTiny(), color = ConsoleColor.brass.copy(alpha = 0.8f), maxLines = 1)
            Spacer(Modifier.weight(1f))
            Text("+50¢", style = captionTiny(), color = ConsoleColor.faint, maxLines = 1)
        }
    }
}

/** 音准表两端的小刻度字(9sp,不参与主要阅读)。 */
@Composable
private fun captionTiny() =
    PicoTheme.typography.labelSmall.copy(fontSize = 9.sp, letterSpacing = 0.2.sp)

/**
 * 音域位置条:横轴是当前音域(左低右高),每个八度 C 一道刻度,当前音是一根亮黄铜竖线。
 *
 * 演奏时想知道"现在弹到音域哪一段"要抬头看远处的示波器;这条放在演奏面板里,
 * 手边就能看到。手没发声时只显示音域两端,不拿旧位置骗人。
 */
@Composable
private fun PitchRangeBar(
    currentMidi: Int?,
    lowMidi: Int,
    highMidi: Int,
    modifier: Modifier = Modifier,
) {
    val span = (highMidi - lowMidi).coerceAtLeast(1)
    val shape = RoundedCornerShape(CONSOLE_TILE_RADIUS)
    Column(
        modifier = modifier
            .clip(shape)
            .background(Brush.verticalGradient(listOf(ConsoleColor.surfaceRaised, ConsoleColor.surface)))
            .border(1.dp, Color.White.copy(alpha = 0.05f), shape)
            .padding(horizontal = 14.dp, vertical = 8.dp),
        verticalArrangement = Arrangement.Center,
    ) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Text("音域位置", style = consoleSectionStyle(), color = ConsoleColor.dim)
            Spacer(Modifier.width(10.dp))
            Text(
                text = currentMidi?.let { NoteNames.nameOf(it) } ?: "—",
                style = consoleValueStyle().copy(fontSize = 15.sp, fontWeight = FontWeight.Bold),
                color = if (currentMidi != null) ConsoleColor.ivory else ConsoleColor.muted,
                maxLines = 1,
            )
            Spacer(Modifier.weight(1f))
            Text(
                text = rangeLabel(lowMidi, highMidi),
                style = consoleCaptionStyle(),
                color = ConsoleColor.muted,
                maxLines = 1,
            )
        }
        Spacer(Modifier.height(6.dp))
        Canvas(Modifier.fillMaxWidth().height(16.dp)) {
            val h = size.height
            val radius = CornerRadius(h / 2f)
            drawRoundRect(Color.White.copy(alpha = 0.07f), size = size, cornerRadius = radius)
            // 每个八度 C 一道刻度(太密时不需要,48 个半音里只有 4~5 个 C)
            for (midi in lowMidi..highMidi) {
                if (midi % 12 != 0) continue
                val x = size.width * (midi - lowMidi).toFloat() / span
                drawLine(
                    color = ConsoleColor.brass.copy(alpha = 0.45f),
                    start = Offset(x, 2f),
                    end = Offset(x, h - 2f),
                    strokeWidth = 1.2.dp.toPx(),
                )
            }
            currentMidi?.let { midi ->
                val x = size.width * ((midi - lowMidi).toFloat() / span).coerceIn(0f, 1f)
                drawLine(
                    color = ConsoleColor.brassBright,
                    start = Offset(x, -1f),
                    end = Offset(x, h + 1f),
                    strokeWidth = 2.5.dp.toPx(),
                )
                drawCircle(ConsoleColor.brassBright, radius = 3.dp.toPx(), center = Offset(x, h / 2f))
                drawCircle(Color.White.copy(alpha = 0.6f), radius = 1.2.dp.toPx(), center = Offset(x + 0.5f, h / 2f - 0.8f))
            }
        }
        Spacer(Modifier.height(3.dp))
        Row(Modifier.fillMaxWidth()) {
            Text(NoteNames.nameOf(lowMidi), style = captionTiny(), color = ConsoleColor.faint, maxLines = 1)
            Spacer(Modifier.weight(1f))
            Text(NoteNames.nameOf(highMidi), style = captionTiny(), color = ConsoleColor.faint, maxLines = 1)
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
    val lowMidi = ThereminSession.lowMidi.value
    val highMidi = ThereminSession.highMidi.value
    // 放不进当前音域的曲子演示时一声不响:在卡上直接说明,别让用户去猜"为什么没声音"
    val playable = current?.transposition(lowMidi, highMidi) != null
    val subtitle = when {
        current == null -> "把 .song 放进 assets/songs"
        !playable -> "音域不足 · ${rangeLabel(lowMidi, highMidi)} 演示会静音"
        else -> String.format(Locale.US, "%s · %.0f BPM", current.composer ?: "本地曲库", current.bpm)
    }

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
                        color = if (current != null && !playable) ConsoleColor.danger else ConsoleColor.muted,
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
                    // 每首也标出放不放得下当前音域
                    val fits = song.transposition(lowMidi, highMidi) != null
                    MenuItem(
                        title = { Text(if (fits) song.title else "${song.title} · 音域不足") },
                        contentColors = MenuItemDefaults.menuItemColors(
                            containerColor = Color.Transparent,
                            titleColor = ConsoleColor.onBrass,
                        ),
                        onClick = {
                            ThereminSession.songId.value = song.id
                            // 选曲即时记住:下次启动直接是这一首
                            PlayPlacement.saveSession()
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
        modifier = Modifier.fillMaxWidth().heightIn(min = PITCH_MODE_HEIGHT),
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
                // 用 min 高度而不是 fillMaxHeight:这一行的高度是自适应的,
                // fillMaxHeight 会把三格拉满整个剩余空间。
                modifier = Modifier.weight(1f).heightIn(min = PITCH_MODE_HEIGHT),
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
    // 整行都能点:VR 里用手指点开关本体(约 20×44dp)比点整行难得多。
    // 点开关本体时由 Switch 自己消费,不会和整行重复触发。
    // 高度用 heightIn 而不是固定 height:两行字(标题 + 说明)的行高由字体决定,
    // 写死 44dp 时在演奏面板(没有 ScaledDensity)里会装不下、文字溢到下一行上。
    val shape = RoundedCornerShape(10.dp)
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = 52.dp)
            .padding(vertical = 2.dp)
            .clip(shape)
            .clickable(role = Role.Switch) { onCheckedChange(!checked) },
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
        Spacer(Modifier.width(10.dp))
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

/**
 * 音域下拉框:上面小标签、下面音名 + 频率,右侧一个下拉箭头。
 *
 * [height] 可以让更紧凑的页面(游戏调整设置页)把它压矮一点,默认还是共享设置页用的 52dp。
 */
@Composable
internal fun NoteField(
    label: String,
    midi: Int,
    options: IntRange,
    modifier: Modifier = Modifier,
    height: Dp = FIELD_HEIGHT,
    onSelect: (Int) -> Unit,
) {
    var open by remember { mutableStateOf(false) }
    Box(modifier) {
        ClickableSurface(
            onClick = { open = true },
            modifier = Modifier.fillMaxWidth().height(height),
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

/** 例如 "C3 · 130.8 Hz"。 */
private fun noteText(midi: Int): String =
    String.format(Locale.US, "%s · %.1f Hz", NoteNames.nameOf(midi), NoteNames.hzFromMidi(midi))

private fun rangeLabel(lowMidi: Int, highMidi: Int): String =
    "${NoteNames.nameOf(lowMidi)} – ${NoteNames.nameOf(highMidi)}"

private fun formatCapacitance(capacitancePF: Double?, distanceM: Float?): String {
    if (capacitancePF == null || distanceM == null || !distanceM.isFinite()) return "—"
    return String.format(Locale.US, "%.2f pF · %.1f cm", capacitancePF, distanceM * 100f)
}

private fun formatGain(gain: Double?, distanceM: Float?): String {
    if (gain == null || distanceM == null || !distanceM.isFinite()) return "—"
    return String.format(Locale.US, "%.0f%% · %.1f cm", gain * 100f, distanceM * 100f)
}
