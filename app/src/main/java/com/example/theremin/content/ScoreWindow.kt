package com.example.theremin.content

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.theremin.audio.NoteNames
import com.example.theremin.audio.SongLibrary
import com.example.theremin.engine.Telemetry
import com.pico.spatial.ui.design.PicoTheme
import com.pico.spatial.ui.design.Text
import com.pico.spatial.ui.platform.containers.LocalSpatialNavigator

/** 共享空间里的独立平面窗口。使用控制台的曲目和播放时钟，不再起一个播放器。 */
@Composable
internal fun ScoreWindow() {
    val navigator = LocalSpatialNavigator.current
    val songs = ThereminSession.songs.value
    val song = SongLibrary.select(songs, ThereminSession.songId.value)
    val demo = ThereminSession.demoEnabled.value
    val playing = ThereminSession.stageOpen.value
    val low = ThereminSession.lowMidi.value
    val high = ThereminSession.highMidi.value
    val shift = song?.transposition(low, high)
    InstrumentTheme {
        ConsolePanel {
            ConsolePageHeader("乐谱架", onBack = { navigator.closeWindowContainer() }) {
                StatusPill(if (playing) "演奏中" else if (demo && shift != null) "试听中" else "待命", live = demo && !playing && shift != null)
            }
            Spacer(Modifier.height(16.dp))
            Row(Modifier.fillMaxSize()) {
                Column(Modifier.width(224.dp).selectableGroup().verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    for (item in songs) {
                        ChoiceChip(item.title,
                            if (item.transposition(low, high) == null) "音域不足" else "",
                            item.id == song?.id, {
                                if (!playing) ThereminSession.selectSong(item.id)
                            }, Modifier.fillMaxWidth().height(50.dp))
                    }
                }
                Spacer(Modifier.width(24.dp))
                if (song == null) {
                    Text("请先打开特雷门琴控制台", color = ConsoleColor.ivory)
                    return@Row
                }
                Column(Modifier.weight(1f).verticalScroll(rememberScrollState())) {
                    Text(song.title, color = ConsoleColor.ivory, style = PicoTheme.typography.headlineMedium)
                    Spacer(Modifier.height(8.dp))
                    if (shift == null) {
                        Text("当前音域放不下这首曲子，请在控制台设置中扩大音域。", color = ConsoleColor.danger)
                        return@Column
                    }
                    val index = if (demo && !playing) ThereminSession.demoIndex.value else -1
                    // 休止时停在当前页，停止演示后允许手动翻谱。
                    var manualPage by remember(song.id, demo) { mutableIntStateOf(0) }
                    val page = if (index >= 0) index.coerceAtMost(song.notes.lastIndex) / 28 * 28 else manualPage
                    Text("第 ${page / 28 + 1} / ${(song.notes.size + 27) / 28} 页", color = ConsoleColor.muted)
                    Spacer(Modifier.height(16.dp))
                    for (line in 0..3) {
                        val start = page + 7 * line
                        NoteStrip(start, song.notes.size, index, false) { song.notes[it].midi + shift }
                        Spacer(Modifier.height(8.dp))
                    }
                    Spacer(Modifier.height(8.dp))
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        if (!demo) {
                            ClickableSurface(onClick = { manualPage = (page - 28).coerceAtLeast(0) }, enabled = !playing && page > 0,
                                modifier = Modifier.width(112.dp).height(54.dp)) {
                                Text("上一页", Modifier.align(Alignment.Center), color = ConsoleColor.ivory)
                            }
                        }
                        ClickableSurface(onClick = { ThereminSession.setDemo(!demo) },
                            enabled = !playing, modifier = Modifier.weight(1f).height(54.dp)) {
                            Text(if (demo) "停止试听" else "从头试听", Modifier.align(Alignment.Center),
                                color = ConsoleColor.brassBright, style = PicoTheme.typography.titleLarge)
                        }
                        if (!demo) {
                            ClickableSurface(onClick = { manualPage = (page + 28).coerceAtMost(song.notes.lastIndex / 28 * 28) },
                                enabled = !playing && page + 28 < song.notes.size,
                                modifier = Modifier.width(112.dp).height(54.dp)) {
                                Text("下一页", Modifier.align(Alignment.Center), color = ConsoleColor.ivory)
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
internal fun NoteStrip(start: Int, count: Int, current: Int, compact: Boolean, missed: Set<Int> = emptySet(), midi: (Int) -> Int) {
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(if (compact) 4.dp else 8.dp)) {
        for (i in start until start + 7) {
            val active = current == i
            val color = when {
                active -> ConsoleColor.brassBright
                i in missed -> ConsoleColor.danger.copy(alpha = .18f)
                i < current -> ConsoleColor.lamp.copy(alpha = .18f)
                else -> ConsoleColor.surfaceRaised
            }
            Box(Modifier.weight(1f).height(if (compact) 40.dp else 52.dp)
                .clip(RoundedCornerShape(9.dp)).background(if (i < count) color else color.copy(alpha = 0f)),
                contentAlignment = Alignment.Center) {
                if (i < count) Text(NoteNames.nameOf(midi(i)),
                    color = when {
                        active -> ConsoleColor.onBrass
                        i in missed -> ConsoleColor.danger
                        i < current -> ConsoleColor.lamp
                        else -> ConsoleColor.ivory
                    },
                    style = PicoTheme.typography.titleMedium.copy(fontSize = if (compact) 15.sp else 20.sp, fontWeight = FontWeight.Bold),
                    maxLines = 1)
            }
        }
    }
}

@Composable
internal fun LessonCard(lesson: Practice?, telemetry: Telemetry?, fault: String?) {
    if (lesson == null) {
        Cue("请在设置中扩大音域", ConsoleColor.danger)
        return
    }
    val target = lesson.target
    val position = minOf(lesson.index, lesson.length - 1)
    Column(Modifier.fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally) {
        Text(lesson.song.title, style = PicoTheme.typography.titleLarge, color = ConsoleColor.dim, maxLines = 1)
        Spacer(Modifier.height(12.dp))
        if (target == null) {
            FocusValue("完成", ConsoleColor.lamp)
            Spacer(Modifier.height(24.dp))
            PrimaryAction(if (lesson.length < lesson.song.notes.size) "练习整首" else "再练一次",
                Modifier.fillMaxWidth().height(56.dp)) { ThereminSession.lesson.value = lesson.fullSong() }
        } else {
            val current = telemetry?.note?.midi?.takeIf { telemetry.pitchInRange && fault == null }
            val s = ThereminSession
            val action = when {
                fault != null -> fault
                current == null -> "右手靠近竖天线"
                telemetry?.volumeInRange != true -> if (s.singleHand.value) "右手抬到琴身上方" else "左手放在音量环上方"
                lesson.liftAgain -> if (telemetry.autoVolume) "保持手位，自动分音" else "左手压低，再抬起"
                telemetry.volumeGain < .17 -> if (telemetry.autoVolume) "轻抬右手" else "轻抬左手"
                current < target -> "右手靠近竖天线"
                current > target -> "右手离竖天线远一点"
                else -> "对准了，保持一下"
            }
            Text("目标音", style = consoleSectionStyle(), color = ConsoleColor.dim)
            FocusValue(NoteNames.nameOf(target))
            GuideScale(current, target, s.lowMidi.value, s.highMidi.value)
            Spacer(Modifier.height(12.dp))
            Cue(action, if (fault == null) ConsoleColor.ivory else ConsoleColor.danger)
        }
        Spacer(Modifier.height(32.dp))
        NoteStrip(position / 7 * 7, lesson.length, lesson.index, true, midi = lesson::midi)
    }
}
