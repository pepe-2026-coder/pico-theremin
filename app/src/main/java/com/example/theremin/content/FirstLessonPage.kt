package com.example.theremin.content

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.selection.selectable
import androidx.compose.ui.draw.clip
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.unit.dp
import com.example.theremin.audio.NoteNames
import com.example.theremin.content.FirstLesson.Step
import com.example.theremin.game.GameCommand
import com.example.theremin.game.GameSession
import com.pico.spatial.ui.design.PicoTheme
import com.pico.spatial.ui.design.Text
import com.pico.spatial.ui.platform.containers.LocalSpatialNavigator
import kotlin.math.ceil

/** 同一块演奏面板走完五步。可以前后切换或随时离开，不按分数锁住下一步。 */
@Composable
internal fun ColumnScope.FirstLessonPage(guide: FirstLesson) {
    val s = ThereminSession
    val navigator = LocalSpatialNavigator.current
    val scope = rememberCoroutineScope()
    val step = guide.step
    val index = step.ordinal
    val practice = guide.practice
    val t = s.telemetry.value
    val hud = s.gameHud.value.takeIf { guide.rhythm }
    val phase = hud?.phase ?: GameSession.Phase.READY
    val finished = phase == GameSession.Phase.FINISHED
    val ready = phase == GameSession.Phase.READY
    val current = t?.note?.midi?.takeIf { t.pitchInRange && s.powerOn.value && (!guide.singleHand || t.volumeInRange) }
    val target = practice?.target ?: hud?.currentTargetMidi
    val done = when {
        guide.rhythm -> finished
        practice != null -> practice.target == null
        else -> guide.sounded
    }
    val fault = when {
        !s.powerOn.value -> "捏一下琴身的电源拨杆"
        PlayHints.trackingBroken(s.trackingStatus.value, s.handTrackingGranted.value, true) -> "请检查手部追踪权限"
        else -> null
    }
    val feedback = fault ?: when {
        guide.rhythm && ready -> "右手对准跑道上的音符"
        guide.rhythm && finished -> "命中 ${hud?.summary?.let { it.perfect + it.good } ?: 0} / 7 音"
        phase == GameSession.Phase.COUNTDOWN -> "看准跑道前沿"
        done && guide.sounded -> if (step == Step.LIVE) "左手上下移动，试试强弱变化" else "右手左右移动，听听音高变化"
        done -> "首句完成"
        guide.rhythm -> if (hud?.currentCents == null) "右手移到音符所在列" else when {
            hud.currentCents > 50 -> "向左移一点"
            hud.currentCents < -50 -> "向右移一点"
            else -> "保持到尾迹收完"
        }
        t == null || !t.pitchInRange -> if (guide.singleHand) "右手伸到琴身上方" else "右手靠近竖天线"
        !t.volumeInRange -> if (guide.singleHand) "右手抬到琴身上方" else "左手移到音量环正上方"
        practice?.liftAgain == true -> if (guide.singleHand) "保持手位，自动分音" else "左手压低，再抬起"
        t.volumeGain < .17 -> if (guide.singleHand) "轻抬右手" else "轻抬左手"
        target != null && current != null && current < target -> "右手靠近竖天线"
        target != null && current != null && current > target -> "右手离竖天线远一点"
        else -> "保持一下"
    }
    PanelTitle(step.title) {
        Text(if (guide.singleHand) "右手" else "双手", color = ConsoleColor.dim, style = consoleSectionStyle())
    }
    Row(Modifier.fillMaxWidth().selectableGroup(), verticalAlignment = Alignment.CenterVertically) {
        Step.entries.forEachIndexed { i, item ->
            val active = i == index
            if (i > 0) Spacer(Modifier.weight(1f).height(1.dp).background(ConsoleColor.brass.copy(alpha = .34f)))
            Box(Modifier.size(52.dp).clip(CircleShape)
                .semantics { contentDescription = item.title }
                .selectable(selected = active, role = Role.RadioButton) {
                    if (!active) s.changeGuide(guide.go(i))
                }, contentAlignment = Alignment.Center) {
                Box(Modifier.size(36.dp).background(if (active) ConsoleColor.brassBright else ConsoleColor.surfaceRaised,
                    CircleShape), contentAlignment = Alignment.Center) {
                    Text((i + 1).toString(), color = if (active) ConsoleColor.onBrass else ConsoleColor.dim,
                        style = PicoTheme.typography.titleMedium)
                }
            }
        }
    }
    val start = guide.rhythm && ready
    val counting = phase == GameSession.Phase.COUNTDOWN
    Column(Modifier.fillMaxWidth().weight(1f), horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center) {
        val focus = when {
            start -> "0.5×"
            counting -> ceil(hud!!.countdown).toInt().coerceAtLeast(1).toString()
            finished || practice != null && done -> "完成"
            target != null -> NoteNames.nameOf(target)
            current != null -> NoteNames.nameOf(current)
            else -> null
        }
        if (target != null && !start && !counting && !done) {
            Text("目标音", style = consoleSectionStyle(), color = ConsoleColor.dim)
        }
        if (focus != null) {
            FocusValue(focus, if (done && fault == null) ConsoleColor.lamp else ConsoleColor.brassBright)
        } else {
            Glyph(GlyphKind.Lyre, Modifier.size(80.dp), ConsoleColor.brassBright, 3.dp)
        }
        if (!guide.rhythm && guide.simplified) GuideScale(current, target)
        if (!guide.singleHand) {
            Spacer(Modifier.height(12.dp))
            VolumeMeter(t?.volumeGain?.toFloat() ?: 0f, Modifier.fillMaxWidth(.65f).height(8.dp))
        }
        Spacer(Modifier.height(16.dp))
        Cue(feedback, if (fault == null) ConsoleColor.ivory else ConsoleColor.danger)
        if (guide.rhythm || practice != null) {
            Spacer(Modifier.height(26.dp))
            NoteStrip(0, guide.phrase.notes.size, practice?.index ?: hud?.judgedCount ?: 0, true,
                missed = hud?.missedNotes.orEmpty()) { guide.phrase.notes[it].midi }
        }
    }
    val last = step == Step.LIVE
    val activeRound = guide.rhythm && !start && !finished
    if (!activeRound) {
        PrimaryAction(when {
            start -> "开始半速练习"
            last -> "完成引导"
            else -> "下一步"
        }, Modifier.fillMaxWidth().height(60.dp), enabled = !start || (hud?.playable == true && s.gameRunway != null)) {
            when {
                start -> s.gameCommand = GameCommand.Start
                last -> s.changeGuide(null)
                else -> s.changeGuide(guide.go(index + 1))
            }
        }
        Spacer(Modifier.height(12.dp))
    }
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        if (!start) QuietAction("重练", Modifier.weight(1f).height(52.dp)) {
            if (guide.rhythm) s.gameCommand = GameCommand.Restart else s.changeGuide(guide.go(index))
        }
        ExitButton({ requestStop(navigator, scope) }, Modifier.weight(1f).height(52.dp), game = false)
    }
}

/** 金环是目标，实心圆是手。引导和跟弹使用各自实际的音域。 */
@Composable
internal fun GuideScale(current: Int?, target: Int?, low: Int = FirstLesson.LOW, high: Int = FirstLesson.HIGH) {
    Canvas(Modifier.fillMaxWidth().height(48.dp)) {
        val pad = 16.dp.toPx()
        fun position(midi: Int) = Offset(pad + (size.width - 2 * pad) *
            ((midi - low).toFloat() / (high - low).coerceAtLeast(1)).coerceIn(0f, 1f), size.height * .5f)
        drawLine(ConsoleColor.dim.copy(alpha = .4f), position(low), position(high), 1.dp.toPx())
        for (m in low..high) {
            if (high - low < 32 || m % 12 == 0) {
                val tick = if (m % 12 == 0) 3.dp else 1.8.dp
                drawCircle(ConsoleColor.muted, tick.toPx(), position(m))
            }
        }
        target?.let {
            drawCircle(ConsoleColor.brass.copy(alpha = .2f), 13.dp.toPx(), position(it))
            drawCircle(ConsoleColor.brassBright, 12.dp.toPx(), position(it),
                style = androidx.compose.ui.graphics.drawscope.Stroke(2.dp.toPx()))
        }
        current?.let {
            drawCircle(if (it == target) ConsoleColor.lamp else ConsoleColor.ivory, 6.dp.toPx(), position(it))
        }
    }
}
