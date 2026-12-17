package com.example.theremin.content

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.keyframes
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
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
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.theremin.audio.NoteNames
import com.example.theremin.game.GameDifficulty
import com.example.theremin.game.GameDynamics
import com.example.theremin.game.GameHud
import com.example.theremin.game.GamePlayMode
import com.example.theremin.game.GameSession
import com.example.theremin.game.GameSpeed
import com.example.theremin.game.GameCommand
import com.pico.spatial.ui.design.PicoTheme
import com.pico.spatial.ui.design.Text
import java.util.Locale
import kotlin.math.abs
import kotlin.math.ceil

/** 游戏面板尺寸:准备页有一行"演奏模式"选择。 */
internal const val GAME_PANEL_WIDTH_DP = 420
internal const val GAME_PANEL_HEIGHT_DP = 600


/**
 * 游戏面板:准备 / 曲目选择 / 倒计时 / 演奏 / 结算五页,和演奏面板同一块位置、同一套控制台视觉。
 *
 * 面板只读 [GameHud] 快照,动作全部走回调 —— 状态机在 [GameSession] 里,
 * 面板不自己算游戏进度。曲目选择页是准备页的子页:只在准备页能进,开局或进调整模式时自动收起。
 */
@Composable
fun GamePanel(
    hud: GameHud,
    adjusting: Boolean,
    playMode: GamePlayMode,
    onStart: () -> Unit,
    onRestart: () -> Unit,
    onExit: () -> Unit,
    onDifficulty: (GameDifficulty) -> Unit,
    onPlayMode: (GamePlayMode) -> Unit,
    onAdjustStart: () -> Unit,
    onAdjustDone: () -> Unit,
) {
    // 准备页里点曲目卡进入的"曲目选择页"。它只是面板内部的一页,不动游戏状态机;
    // 选了曲子写回 ThereminSession.songId,GameSystem 下一帧就按新曲子重建这一局。
    var pickingSong by remember { mutableStateOf(false) }
    // 开局 / 结算 / 进调整模式时一律收起,免得回来时停在选择页上
    LaunchedEffect(hud.phase, adjusting) {
        if (hud.phase != GameSession.Phase.READY || adjusting) pickingSong = false
    }
    InstrumentTheme {
        ConsolePanel(horizontal = 20.dp, top = 18.dp, bottom = 18.dp) {
            if (adjusting) {
                ConsoleSettings(SettingsHost.GAME, onBack = onAdjustDone, onExit = onExit)
            } else {
                when (hud.phase) {
                    GameSession.Phase.READY -> if (pickingSong) {
                        SongPickerPage(ThereminSession.gameSpeed.value.factor) { pickingSong = false }
                    } else {
                        ReadyPage(
                            hud,
                            playMode,
                            onStart,
                            onExit,
                            onDifficulty,
                            onPlayMode,
                            onOpenSongs = { pickingSong = true },
                            onAdjustStart,
                        )
                    }
                    GameSession.Phase.COUNTDOWN -> CountdownPage(hud, playMode, onExit)
                    GameSession.Phase.PLAYING -> PlayingPage(hud, playMode, onRestart, onExit)
                    GameSession.Phase.FINISHED -> SummaryPage(hud, playMode, onRestart, onExit)
                }
            }
        }
    }
}

/**
 * 一次性"弹一下"的缩放:只在 [trigger] 变化时重播。
 *
 * 面板每 33ms 收到一份新快照,数值没变时 LaunchedEffect 的 key 不变、动画不会被重启,
 * 所以 1.0 → [peak] → 1.0 一定能完整跑完,并在 [duration] ms 内回到 1f 静止。
 * [trigger] 为 null(比如连击断了、分数还是 0)时只把缩放复位。
 */
@Composable
private fun rememberPopScale(
    trigger: Int?,
    peak: Float,
    duration: Int = 260,
    peakAt: Int = 70,
): Float {
    val scale = remember { Animatable(1f) }
    LaunchedEffect(trigger) {
        scale.snapTo(1f)
        if (trigger == null) return@LaunchedEffect
        scale.animateTo(1f, keyframes {
            durationMillis = duration
            peak at peakAt
        })
    }
    return scale.value
}

/** 准备页:曲目、难度、手势提示、开始。 */
@Composable
private fun ColumnScope.ReadyPage(
    hud: GameHud,
    playMode: GamePlayMode,
    onStart: () -> Unit,
    onExit: () -> Unit,
    onDifficulty: (GameDifficulty) -> Unit,
    onPlayMode: (GamePlayMode) -> Unit,
    onOpenSongs: () -> Unit,
    onAdjustStart: () -> Unit,
) {
    val s = ThereminSession
    var options by remember { mutableStateOf(false) }
    if (options) {
        ConsolePageHeader("玩法", { options = false }) {}
        Spacer(Modifier.height(32.dp))
        Text("演奏方式", color = ConsoleColor.dim, style = consoleSectionStyle())
        Spacer(Modifier.height(12.dp))
        ChoiceRow(GamePlayMode.entries, playMode, { it.label }, onPlayMode)
        Spacer(Modifier.height(12.dp))
        Text(if (playMode == GamePlayMode.REAL) "右手跟着目标环找音" else "右手左右移动，对准音符所在列",
            color = ConsoleColor.dim, style = consoleSectionStyle())
        Spacer(Modifier.height(32.dp))
        Text("判定难度", color = ConsoleColor.dim, style = consoleSectionStyle())
        Spacer(Modifier.height(12.dp))
        ChoiceRow(GameDifficulty.entries, hud.difficulty, { it.label }, onDifficulty)
        Spacer(Modifier.height(12.dp))
        Text("偏差在 ±${hud.difficulty.perfectCents} 音分内为完美", color = ConsoleColor.dim, style = consoleSectionStyle())
        Spacer(Modifier.weight(1f))
        PrimaryAction("完成", Modifier.fillMaxWidth().height(60.dp)) { options = false }
        return
    }
    PanelTitle("游戏模式") { SettingsAction(onAdjustStart) }
    Spacer(Modifier.height(20.dp))
    SongSelectCard(s.gameSpeed.value.factor, onClick = onOpenSongs)
    Spacer(Modifier.height(24.dp))
    Text("速度", color = ConsoleColor.dim, style = consoleSectionStyle())
    Spacer(Modifier.height(10.dp))
    ChoiceRow(GameSpeed.entries, s.gameSpeed.value, { if (it == GameSpeed.RELAXED) "0.75×" else it.label }) {
        s.gameSpeed.value = it
        PlayPlacement.saveSession()
    }
    Spacer(Modifier.height(20.dp))
    ClickableSurface({ options = true }, Modifier.fillMaxWidth().height(56.dp)) {
        Row(Modifier.fillMaxWidth().align(Alignment.Center).padding(horizontal = 16.dp),
            verticalAlignment = Alignment.CenterVertically) {
            Text("玩法", Modifier.weight(1f), style = PicoTheme.typography.titleMedium, color = ConsoleColor.ivory)
            Text("${playMode.label} · ${hud.difficulty.label}", style = consoleSectionStyle(), color = ConsoleColor.dim)
            Spacer(Modifier.width(12.dp))
            Glyph(GlyphKind.ChevronRight, Modifier.size(16.dp), ConsoleColor.brass)
        }
    }
    Spacer(Modifier.height(8.dp))
    SingleHandSwitch()
    val best = remember(s.songId.value, hud.difficulty, playMode, s.gameSpeed.value, s.singleHand.value) {
        PlayPlacement.bestScore(s.songId.value, hud.difficulty, playMode)
    }
    Box(Modifier.fillMaxWidth().weight(1f), contentAlignment = Alignment.Center) {
        val warning = when {
            !hud.playable -> "请在设置中扩大音域"
            !s.powerOn.value -> "捏一下琴身的电源拨杆"
            !hud.trackingOk -> hud.hint
            s.hallFailed.value -> "剧院未加载，已恢复透视"
            else -> null
        }
        if (warning != null) Text(warning, color = ConsoleColor.danger, style = consoleSectionStyle(), maxLines = 2)
        else if (best > 0) Text("最佳成绩  $best", style = consoleValueStyle(), color = ConsoleColor.dim)
    }
    PrimaryAction("开始", Modifier.fillMaxWidth().height(64.dp), enabled = hud.playable, onClick = onStart)
    Spacer(Modifier.height(12.dp))
    ExitButton(onExit, Modifier.fillMaxWidth().height(52.dp))
}

/** 倒计时页:3-2-1,同时提示按当前演奏模式把手放好。 */
@Composable
private fun ColumnScope.CountdownPage(hud: GameHud, playMode: GamePlayMode, onExit: () -> Unit) {
    PanelTitle(hud.songTitle)
    Column(Modifier.fillMaxWidth().weight(1f), horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center) {
        val digit = ceil(hud.countdown).toInt().coerceAtLeast(1)
        val digitPop = remember { Animatable(1f) }
        LaunchedEffect(digit) {
            digitPop.snapTo(1.22f)
            digitPop.animateTo(1f, tween(durationMillis = 280, easing = FastOutSlowInEasing))
        }
        // 圆环进度:countdown/3 从满到空。外框尺寸写死 148dp,不跟数字的行高走;
        // 圆环用 matchParentSize 叠在数字后面,不额外撑高面板(页面里两段 weight 空白吸收这点高度)。
        val ring = (hud.countdown / GameSession.COUNTDOWN_SECONDS).coerceIn(0f, 1f)
        Box(Modifier.size(148.dp), contentAlignment = Alignment.Center) {
            Canvas(Modifier.matchParentSize()) {
                val strokeWidth = 6.dp.toPx()
                val radius = size.minDimension * 0.5f - strokeWidth
                drawCircle(ConsoleColor.brass.copy(alpha = 0.14f), radius, style = Stroke(strokeWidth))
                if (ring > 0f) {
                    drawArc(
                        color = ConsoleColor.brassBright,
                        startAngle = -90f,
                        sweepAngle = 360f * ring,
                        useCenter = false,
                        topLeft = Offset(center.x - radius, center.y - radius),
                        size = Size(radius * 2f, radius * 2f),
                        style = Stroke(width = strokeWidth, cap = StrokeCap.Round),
                    )
                }
            }
            Text(
                text = digit.toString(),
                modifier = Modifier.graphicsLayer(scaleX = digitPop.value, scaleY = digitPop.value),
                style = PicoTheme.typography.displayMedium.copy(
                    fontSize = 84.sp,
                    lineHeight = 88.sp,
                    fontWeight = FontWeight.Bold,
                    letterSpacing = 0.sp,
                ),
                color = ConsoleColor.brassBright,
                maxLines = 1,
            )
        }
        Spacer(Modifier.height(32.dp))
        Cue(when {
            !hud.trackingOk -> hud.hint
            playMode == GamePlayMode.REAL -> "右手跟随目标环"
            else -> "右手移到音符所在列"
        })
        if (!ThereminSession.singleHand.value && hud.trackingOk) Cue("左手抬到音量环上方")
    }
    ExitButton(onExit, Modifier.fillMaxWidth().height(52.dp))
}

@Composable
private fun ColumnScope.PlayingPage(
    hud: GameHud,
    playMode: GamePlayMode,
    onRestart: () -> Unit,
    onExit: () -> Unit,
) {
    val cents = hud.currentCents
    val singleHand = ThereminSession.singleHand.value
    val tooQuiet = !singleHand && hud.targetVolume?.let {
        hud.volumeLevel + GameDynamics.VOLUME_TOLERANCE < it
    } == true
    val inTune = cents != null && abs(cents) <= hud.difficulty.perfectCents
    val comboPop = rememberPopScale(hud.combo.takeIf { it > 0 }, peak = 1.2f)
    val scorePop = rememberPopScale(hud.score.takeIf { it > 0 }, peak = 1.08f, duration = 190, peakAt = 55)
    PanelTitle(hud.songTitle) {
        Text("${hud.score} 分", Modifier.graphicsLayer(scaleX = scorePop, scaleY = scorePop),
            style = PicoTheme.typography.titleLarge, color = ConsoleColor.ivory)
    }
    Spacer(Modifier.height(8.dp))
    ProgressBar(hud.progress, Modifier.fillMaxWidth().height(6.dp))
    Column(Modifier.fillMaxWidth().weight(1f), horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center) {
        Text("目标音", style = consoleSectionStyle(), color = ConsoleColor.dim)
        FocusValue(noteName(hud.currentTargetMidi), if (inTune && !tooQuiet) ConsoleColor.lamp else ConsoleColor.brassBright)
        Spacer(Modifier.height(12.dp))
        Cue(when {
            !hud.trackingOk -> hud.hint
            !ThereminSession.powerOn.value -> "捏一下琴身的电源拨杆"
            tooQuiet && cents != null && abs(cents) <= hud.difficulty.goodCents -> "轻抬左手，让波峰碰到音符"
            else -> directionText(cents, hud.difficulty, hud.currentTargetMidi, playMode)
        })
        if (!singleHand) {
            Spacer(Modifier.height(20.dp))
            VolumeMeter(hud.volumeLevel, hud.targetVolume, Modifier.fillMaxWidth(.7f).height(10.dp))
        }
    }
    Row(Modifier.fillMaxWidth().height(56.dp), verticalAlignment = Alignment.CenterVertically) {
        Text("下一音   ${noteName(hud.nextTargetMidi)}", Modifier.weight(1f),
            style = PicoTheme.typography.titleMedium, color = ConsoleColor.dim)
        if (hud.combo > 0) Text("${hud.combo} 连击", Modifier.graphicsLayer(scaleX = comboPop, scaleY = comboPop),
            style = PicoTheme.typography.titleMedium, color = ConsoleColor.brassBright)
    }
    Spacer(Modifier.height(12.dp))
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        QuietAction("重新开始", Modifier.weight(1f).height(52.dp), onClick = onRestart)
        ExitButton(onExit, Modifier.weight(1f).height(52.dp))
    }
}

@Composable
private fun ColumnScope.SummaryPage(
    hud: GameHud,
    playMode: GamePlayMode,
    onRestart: () -> Unit,
    onExit: () -> Unit,
) {
    val summary = hud.summary
    // 盖章:评级字母一出现就先放大到 1.5 倍,再砸回 1.0(过冲一点),0.3 秒内收尾
    val rankPop = remember { Animatable(1f) }
    LaunchedEffect(summary?.rank) {
        val rank = summary?.rank
        if (rank == null) {
            rankPop.snapTo(1f)
            return@LaunchedEffect
        }
        rankPop.snapTo(1.5f)
        rankPop.animateTo(1f, keyframes {
            durationMillis = 300
            0.92f at 150
            1.04f at 230
        })
    }
    var details by remember { mutableStateOf(false) }
    if (details) {
        ConsolePageHeader("成绩详情", { details = false }) {}
        Spacer(Modifier.height(24.dp))
        ReadoutList(listOf(
            "完美" to (summary?.perfect ?: 0).toString(),
            "良好" to (summary?.good ?: 0).toString(),
            "失误" to (summary?.miss ?: 0).toString(),
            "最大连击" to (summary?.maxCombo ?: 0).toString(),
            "平均偏差" to meanCentsText(summary?.meanAbsCents),
        ))
        Spacer(Modifier.weight(1f))
    } else {
        PanelTitle(hud.songTitle) {
            QuietAction("成绩详情", Modifier.width(116.dp).height(48.dp)) { details = true }
        }
        val best = remember(summary) {
            PlayPlacement.bestScore(ThereminSession.songId.value, hud.difficulty, playMode)
        }
        Column(Modifier.fillMaxWidth().weight(1f), horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.Center) {
            Box(Modifier.graphicsLayer(scaleX = rankPop.value, scaleY = rankPop.value)) {
                FocusValue(summary?.rank ?: "—")
            }
            Spacer(Modifier.height(8.dp))
            Text("${summary?.score ?: 0} 分", style = consoleTitleStyle(), color = ConsoleColor.ivory)
            Spacer(Modifier.height(12.dp))
            Text("命中 ${((summary?.hitRatio ?: 0f) * 100).toInt()}%     最佳 $best",
                style = consoleSectionStyle(), color = ConsoleColor.dim)
            Spacer(Modifier.height(28.dp))
            summary?.let { Cue(it.practiceHint(ThereminSession.singleHand.value)) }
        }
    }
    PrimaryAction("再来一次", Modifier.fillMaxWidth().height(60.dp), onClick = onRestart)
    Spacer(Modifier.height(12.dp))
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        QuietAction("换曲 / 调速", Modifier.weight(1f).height(52.dp)) {
            ThereminSession.gameCommand = GameCommand.Prepare
        }
        ExitButton(onExit, Modifier.weight(1f).height(52.dp))
    }
}


/** 音量波峰高度:当前抬起的高度 + 这个音要够到的目标高度(竖线)。 */
@Composable
private fun VolumeMeter(current: Float, target: Float?, modifier: Modifier) {
    Canvas(modifier) {
        val radius = CornerRadius(size.height / 2f)
        drawRoundRect(Color.White.copy(alpha = 0.08f), size = size, cornerRadius = radius)
        val filled = size.width * current.coerceIn(0f, 1f)
        if (filled > 1f) {
            drawRoundRect(
                brush = Brush.horizontalGradient(
                    listOf(ConsoleColor.lamp.copy(alpha = 0.55f), ConsoleColor.lamp),
                ),
                size = Size(filled, size.height),
                cornerRadius = radius,
            )
        }
        if (target != null) {
            val x = size.width * target.coerceIn(0f, 1f)
            drawLine(
                color = ConsoleColor.brassBright,
                start = Offset(x, -2f),
                end = Offset(x, size.height + 2f),
                strokeWidth = 2f,
            )
        }
    }
}

/** 进度条:黄铜到亮黄铜的渐变。 */
@Composable
private fun ProgressBar(progress: Float, modifier: Modifier) {
    Canvas(modifier) {
        val radius = CornerRadius(size.height / 2f)
        drawRoundRect(Color.White.copy(alpha = 0.08f), size = size, cornerRadius = radius)
        val filled = size.width * progress.coerceIn(0f, 1f)
        if (filled > 1f) {
            drawRoundRect(
                brush = Brush.horizontalGradient(listOf(ConsoleColor.brass, ConsoleColor.brassBright)),
                size = Size(filled, size.height),
                cornerRadius = radius,
            )
        }
    }
}

private fun noteName(midi: Int?): String = midi?.let { NoteNames.nameOf(it) } ?: "—"

private fun meanCentsText(cents: Float?): String =
    // 这是平均绝对偏差(每个音偏离目标多少音分),不是误差范围,所以不写 ±
    if (cents == null || cents.isNaN()) "—" else String.format(Locale.US, "%.0f¢", cents)

private fun directionText(cents: Float?, difficulty: GameDifficulty, targetMidi: Int?, mode: GamePlayMode): String = when {
    // 两个音之间本来就没有目标,不要写成"等待手部信号"让玩家以为追踪坏了
    cents == null && targetMidi != null -> if (mode == GamePlayMode.SIMPLE) "右手移到音符所在列" else "右手靠近目标环"
    cents == null -> "两音之间 · 准备下一音"
    abs(cents) <= difficulty.perfectCents -> "音准很好"
    mode == GamePlayMode.SIMPLE -> if (cents > 0f) "偏高 · 向左移" else "偏低 · 向右移"
    cents > 0f -> "偏高 · 远离天线"
    else -> "偏低 · 靠近天线"
}
