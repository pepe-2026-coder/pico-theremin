package com.example.theremin.content

import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.verticalScroll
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
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.theremin.audio.SongLibrary
import com.pico.spatial.ui.design.PicoTheme
import com.pico.spatial.ui.design.Text
import java.util.Locale

/** 首页只显示曲名，在游戏准备页补充实际速度。 */
@Composable
internal fun SongSelectCard(speed: Double? = null, onClick: () -> Unit) {
    val s = ThereminSession
    val song = SongLibrary.select(s.songs.value, s.songId.value)
    val playable = song?.transposition(s.lowMidi.value, s.highMidi.value) != null
    ClickableSurface(onClick, Modifier.fillMaxWidth().height(64.dp)) {
        Row(Modifier.fillMaxSize().padding(horizontal = 16.dp), verticalAlignment = Alignment.CenterVertically) {
            Glyph(GlyphKind.Note, Modifier.size(24.dp), ConsoleColor.brassBright)
            Spacer(Modifier.width(10.dp))
            Text(song?.title ?: "曲库为空", Modifier.weight(1f), style = PicoTheme.typography.titleLarge,
                color = ConsoleColor.ivory, maxLines = 1, overflow = TextOverflow.Ellipsis)
            if (song != null && !playable) {
                Text("音域不足", color = ConsoleColor.danger, style = consoleValueStyle())
            } else if (song != null && speed != null) {
                Text(String.format(Locale.US, "%.0f BPM", song.bpm * speed),
                    color = ConsoleColor.dim, style = consoleValueStyle())
            }
            Spacer(Modifier.width(12.dp))
            Glyph(GlyphKind.ChevronRight, Modifier.size(16.dp), ConsoleColor.brass)
        }
    }
}

@Composable
internal fun ColumnScope.SongPickerPage(speed: Double? = null, onBack: () -> Unit) {
    val s = ThereminSession
    val songs = s.songs.value
    val currentId = SongLibrary.select(songs, s.songId.value)?.id
    val low = s.lowMidi.value
    val high = s.highMidi.value
    ConsolePageHeader("选择曲目", onBack) {
        if (songs.any { it.transposition(low, high) == null }) {
            Text(rangeLabel(low, high), style = consoleValueStyle(), color = ConsoleColor.dim)
        }
    }
    Spacer(Modifier.height(16.dp))
    Column(Modifier.fillMaxWidth().weight(1f).verticalScroll(rememberScrollState()).selectableGroup(),
        verticalArrangement = Arrangement.spacedBy(12.dp)) {
        if (songs.isEmpty()) Text("曲库为空", style = consoleSectionStyle(), color = ConsoleColor.dim)
        songs.chunked(2).forEach { pair ->
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                pair.forEach { song ->
                    val hint = when {
                        song.transposition(low, high) == null -> "音域不足"
                        speed != null -> String.format(Locale.US, "%.0f BPM", song.bpm * speed)
                        else -> song.composer.orEmpty()
                    }
                    ChoiceChip(song.title, hint, currentId == song.id, {
                        s.selectSong(song.id)
                        onBack()
                    }, Modifier.weight(1f).height(84.dp))
                }
                if (pair.size == 1) Spacer(Modifier.weight(1f))
            }
        }
    }
}
