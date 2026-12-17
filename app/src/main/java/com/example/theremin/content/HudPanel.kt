package com.example.theremin.content

import android.util.Log
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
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
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.theremin.audio.NoteNames
import com.example.theremin.audio.SongLibrary
import com.pico.spatial.ui.design.PicoTheme
import com.pico.spatial.ui.design.Text
import com.pico.spatial.ui.platform.containers.LocalSpatialNavigator
import com.pico.spatial.ui.platform.containers.OpenStageResult
import com.pico.spatial.ui.platform.containers.SpatialNavigator
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import java.util.Locale

/** 共享面板各页共用的外边距。 */
private val PAGE_HORIZONTAL = 28.dp
private val PAGE_TOP = 24.dp
private val PAGE_BOTTOM = 20.dp

private enum class HomePage { MAIN, SETTINGS, SONGS }

@Composable
fun HudPanel() {
    var page by remember { mutableStateOf(HomePage.MAIN) }
    InstrumentTheme {
        // 排版尺寸不变,整块面板按真机 1.75 米观看距离放大 1.7 倍
        ScaledDensity(HUD_UI_SCALE) {
            ConsolePanel(horizontal = PAGE_HORIZONTAL, top = PAGE_TOP, bottom = PAGE_BOTTOM) {
                when (page) {
                    HomePage.MAIN -> MainPage(
                        onSettings = { page = HomePage.SETTINGS },
                        onSongs = { page = HomePage.SONGS },
                    )
                    HomePage.SETTINGS -> ConsoleSettings(SettingsHost.HOME, onBack = { page = HomePage.MAIN })
                    HomePage.SONGS -> SongPickerPage { page = HomePage.MAIN }
                }
            }
        }
    }
}

/** 主界面。标题、操作、演示区和手部追踪授权入口。 */
@Composable
private fun MainPage(onSettings: () -> Unit, onSongs: () -> Unit) {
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

    fun enterStage(game: Boolean, guide: FirstLesson? = null) {
        if (stageOpen || opening) return
        opening = true
        ThereminSession.changeGuide(guide)
        ThereminSession.gameMode.value = game
        scope.launch {
            val result = navigator.openStage(ThereminSession.PLAY_STAGE_ID, PLAY_STAGE_STYLE)
            Log.i("Theremin", "openStage(game=$game)=$result")
            if (result !is OpenStageResult.Allowed) {
                opening = false
                ThereminSession.gameMode.value = false
                ThereminSession.changeGuide(null)
            }
        }
    }

    val firstSong = ThereminSession.songs.value.firstOrNull { it.id == SongLibrary.DEFAULT_ID }
    val available = !opening && !stageOpen
    val warning = when {
        granted == false -> "点此授权手部追踪"
        trackingBroken -> "手部追踪异常，请检查头显设置"
        !powerOn -> "请捏一下琴身的电源拨杆"
        else -> null
    }
    Column(Modifier.fillMaxSize()) {
        PanelTitle("特雷门琴", brand = true) { SettingsAction(onSettings) }
        Spacer(Modifier.height(24.dp))
        PrimaryAction(when {
            stageOpen -> "结束演奏"
            opening -> "正在准备…"
            else -> "开始演奏"
        }, Modifier.fillMaxWidth().height(104.dp), enabled = !opening || stageOpen, overture = true) {
            if (stageOpen) requestStop(navigator, scope) else enterStage(false)
        }
        Spacer(Modifier.height(12.dp))
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            QuietAction("新手引导", Modifier.weight(1f).height(76.dp), GlyphKind.Book,
                enabled = available && firstSong != null) {
                firstSong?.let { enterStage(false, FirstLesson.start(it)) }
            }
            QuietAction("游戏模式", Modifier.weight(1f).height(76.dp), GlyphKind.Runway, available) {
                enterStage(true)
            }
        }
        if (warning != null) {
            Row(Modifier.fillMaxWidth().height(48.dp).clickable(enabled = granted == false, role = Role.Button) {
                ThereminSession.requestHandTrackingPermission()
            }, verticalAlignment = Alignment.CenterVertically) {
                Text(warning, style = consoleSectionStyle(), color = ConsoleColor.danger)
            }
        }
        Spacer(Modifier.weight(1f))
        Hairline()
        Spacer(Modifier.weight(1f))
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            Column(Modifier.weight(1f)) { SongSelectCard(onClick = onSongs) }
            QuietAction("乐谱架", Modifier.width(136.dp).height(64.dp), enabled = available) {
                navigator.openWindowContainer(ThereminSession.SCORE_WINDOW_ID)
            }
        }
        Spacer(Modifier.height(8.dp))
        SwitchRow("自动演示", "", demo, enabled = demo || demoPlayable, onCheckedChange = ThereminSession::setDemo)
    }
}

/** 演奏页、引导与设置共用一块面板。 */
@Composable
fun PlayHudPanel() {
    var settings by remember { mutableStateOf(false) }
    InstrumentTheme {
        ConsolePanel(horizontal = 20.dp, top = 18.dp, bottom = 18.dp) {
            val guide = ThereminSession.guide.value
            if (guide != null) {
                FirstLessonPage(guide)
            } else if (settings) {
                val navigator = LocalSpatialNavigator.current
                val scope = rememberCoroutineScope()
                ConsoleSettings(SettingsHost.PLAY, onBack = { settings = false }, onExit = { requestStop(navigator, scope) })
            } else {
                PlayPage(onSettings = { settings = true })
            }
        }
    }
}

@Composable
private fun ColumnScope.PlayPage(onSettings: () -> Unit) {
    val telemetry = ThereminSession.telemetry.value
    val navigator = LocalSpatialNavigator.current
    val scope = rememberCoroutineScope()
    val powerOn = ThereminSession.powerOn.value
    val granted = ThereminSession.handTrackingGranted.value
    val tracking = ThereminSession.trackingStatus.value
    // 演奏面板只挂在 Stage 里,进到这儿就是 Full Space
    val trackingBroken = PlayHints.trackingBroken(tracking, granted, inFullSpace = true)
    // POWER OFF 时整台琴静音:即使手在感应范围里,也必须显示"静音",不然用户会以为琴坏了
    val view = ThereminSession.view.value
    val lesson = ThereminSession.lesson.value.takeIf { view == PlayView.LESSON }
    val sounding = powerOn && telemetry?.pitchInRange == true && telemetry.volumeInRange && telemetry.volumeGain > 0.001
    val pitchInRange = telemetry?.pitchInRange == true
    val volumeInRange = telemetry?.volumeInRange == true
    val note = if (pitchInRange) telemetry?.note else null
    val gain = if (volumeInRange) telemetry?.volumeGain?.toFloat() ?: 0f else 0f
    val fault = when {
        !powerOn -> "捏一下琴身的电源拨杆"
        trackingBroken -> "请检查手部追踪权限"
        ThereminSession.hallFailed.value -> "剧院未加载，已开启透视"
        else -> null
    }
    PanelTitle("演奏", trailing = { SettingsAction(onSettings) })
    Spacer(Modifier.height(16.dp))
    PanelTabs(PlayView.entries, view, { it.title }, ThereminSession::selectView)
    Column(Modifier.fillMaxWidth().weight(1f), verticalArrangement = Arrangement.Center,
        horizontalAlignment = Alignment.CenterHorizontally) {
        if (view == PlayView.LESSON) {
            LessonCard(lesson, telemetry, fault)
        } else {
            FocusValue(if (sounding && note != null) NoteNames.nameOf(note.midi) else "静音",
                if (sounding) ConsoleColor.ivory else ConsoleColor.dim)
            Spacer(Modifier.height(8.dp))
            VolumeMeter(if (sounding) gain else 0f, Modifier.fillMaxWidth(.65f).height(7.dp))
            Spacer(Modifier.height(20.dp))
            if (sounding && fault == null) {
                TuningMeter(note?.cents, ThereminSession.pitchSnap.value, Modifier.fillMaxWidth().height(76.dp))
                Spacer(Modifier.height(8.dp))
                PitchRangeBar(note?.midi, ThereminSession.lowMidi.value, ThereminSession.highMidi.value,
                    Modifier.fillMaxWidth().height(76.dp))
            } else if (view != PlayView.SCOPE || ThereminSession.hallFailed.value) {
                // 示波器待机时由正前方的大屏提示手势，侧面不再复述。
                Cue(fault ?: when {
                    !pitchInRange -> "右手靠近竖天线"
                    ThereminSession.singleHand.value -> "右手抬到琴身上方"
                    !volumeInRange -> "左手移到音量环上方"
                    else -> "轻抬左手，让琴发声"
                }, if (fault != null) ConsoleColor.danger else ConsoleColor.ivory)
            }
        }
    }
    ExitButton({ requestStop(navigator, scope) }, Modifier.fillMaxWidth().height(52.dp), game = false)
}

/** 音量条:从黄铜渐变到指示灯绿,静音时只剩一条暗轨。 */
@Composable
internal fun VolumeMeter(gain: Float, modifier: Modifier = Modifier) {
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
                    snap -> "已吸附"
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

/** 音准表两端的小刻度字。 */
@Composable
private fun captionTiny() =
    PicoTheme.typography.labelSmall.copy(fontSize = 12.sp, letterSpacing = 0.2.sp)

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

/**
 * 请求结束演奏:交给共享空间窗口去恢复窗口并关闭 Stage。
 * 如果窗口没有响应(例如它已被挂起),Stage 这边兜底自己关闭。
 */
internal fun requestStop(navigator: SpatialNavigator, scope: CoroutineScope) {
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
