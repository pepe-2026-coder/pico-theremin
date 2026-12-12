package com.example.theremin.audio

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.abs

/**
 * 演奏规则:同一份规则套在曲库里的每一首曲子上。
 * 这些断言保证换曲库、换解析器之后,"听上去还是一把特雷门琴"。
 */
class SongPhrasingTest {
    private val songs get() = SongFixtures.songs
    private val twinkle get() = SongFixtures.twinkle

    /** 第 [i] 个音后面的滑音时长,和实现里的取法一致。 */
    private fun glide(song: Song, i: Int): Float = minOf(
        SongPhrasing.GLIDE_SECONDS,
        song.durationSeconds(i) * 0.5f,
        song.durationSeconds(i + 1) * 0.5f,
    )

    /** 第 [i] 个音"保持段"的中点时刻(滑音开始之前)。 */
    private fun holdTime(song: Song, i: Int): Float =
        song.startSeconds(i) + (song.durationSeconds(i) - glide(song, i)) / 2f

    @Test
    fun `each note is held at its own distance`() {
        for (song in songs) {
            val distances = FloatArray(song.notes.size) { song.notes[it].midi.toFloat() }
            for (i in song.notes.indices) {
                assertEquals(
                    "${song.id} note $i",
                    song.notes[i].midi.toFloat(),
                    SongPhrasing.distanceAt(song, holdTime(song, i), distances),
                    1e-3f,
                )
            }
        }
    }

    @Test
    fun `hand glides smoothly between notes without jumps`() {
        for (song in songs) {
            // 距离直接取音高(半音),逐毫秒检查没有跳变
            val distances = FloatArray(song.notes.size) { song.notes[it].midi.toFloat() }
            var previous = SongPhrasing.distanceAt(song, 0f, distances)
            var maxStep = 0f
            val steps = (song.totalSeconds * 1000f).toInt()
            for (step in 1..steps) {
                val current = SongPhrasing.distanceAt(song, step / 1000f, distances)
                maxStep = maxOf(maxStep, abs(current - previous))
                previous = current
            }
            // 最快的是《二泉映月》里的大跳(7 个半音分摊在 112 ms 的滑音里);
            // 真正的手跳会是 1 毫秒里跳几个半音
            assertTrue("${song.id} maxStep=$maxStep", maxStep < 0.25f)
            // 首尾相接:循环处没有跳变
            assertEquals(
                song.id,
                distances[0],
                SongPhrasing.distanceAt(song, song.totalSeconds - 1e-3f, distances),
                0.05f,
            )
        }
    }

    @Test
    fun `distanceAt rejects a mismatched distance array`() {
        val error = runCatching {
            SongPhrasing.distanceAt(twinkle, 0f, FloatArray(twinkle.notes.size + 1))
        }.exceptionOrNull()
        assertTrue(error is IllegalArgumentException)
    }

    @Test
    fun `distanceAt follows the score when there is a rest`() {
        val song = SongParser.parse("# bpm: 60\nC4:1 r:2 E4:1", "rest")
        val distances = floatArrayOf(10f, 20f)
        // 音的时值里手不动;休止期间已经滑到下一个音的位置了(音量收下去了,听不出来)
        assertEquals(10f, SongPhrasing.distanceAt(song, 0.5f, distances), 1e-4f)
        assertEquals(20f, SongPhrasing.distanceAt(song, 3.5f, distances), 1e-4f)
    }

    @Test
    fun `every note starts with an attack and settles to a quieter sustain`() {
        for (song in songs) {
            for (i in song.notes.indices) {
                val start = song.startSeconds(i)
                val duration = song.durationSeconds(i)
                val attack = minOf(SongPhrasing.ATTACK_SECONDS, duration * 0.3f)
                val onset = SongPhrasing.volumeAt(song, start)
                val peak = SongPhrasing.volumeAt(song, start + attack)
                // 音头:从收音电平快速涨到本音的峰值
                assertEquals("${song.id} note $i", SongPhrasing.onsetLevel(song, i), onset, 1e-3f)
                assertEquals("${song.id} note $i", SongPhrasing.peakLevel(song, i), peak, 1e-3f)
                val velocity = song.notes[i].velocity
                assertTrue(
                    "${song.id} note $i onset=$onset peak=$peak velocity=$velocity",
                    peak - onset > 0.4f * velocity,
                )
                // 够长的音:随后回落到保持音量,音头明显比保持段响
                if (duration >= 0.6f) {
                    val hold = SongPhrasing.volumeAt(song, start + attack + 0.25f)
                    assertTrue("${song.id} note $i peak=$peak hold=$hold", hold < peak * 0.7f)
                }
            }
        }
    }

    @Test
    fun `repeated notes are re-articulated more deeply than slurred notes`() {
        for (song in songs) {
            for (i in song.notes.indices) {
                val previous = song.notes[(i - 1).mod(song.notes.size)].midi
                val dip = if (song.notes[i].midi == previous) {
                    SongPhrasing.REPEATED_DIP
                } else {
                    SongPhrasing.SLUR_DIP
                }
                val expected = dip * song.notes[i].velocity
                assertEquals("${song.id} note $i", expected, SongPhrasing.onsetLevel(song, i), 1e-6f)
            }
        }
        // 《一闪一闪亮晶晶》首尾都是 C,循环处也是重复音
        assertEquals(SongPhrasing.REPEATED_DIP, SongPhrasing.onsetLevel(twinkle, 0), 1e-6f)
    }

    @Test
    fun `long notes fade`() {
        for (song in songs) {
            for (i in song.notes.indices) {
                if (song.notes[i].beats < 2f) continue
                val start = song.startSeconds(i)
                val duration = song.durationSeconds(i)
                val end = SongPhrasing.volumeAt(song, start + duration - SongPhrasing.RELEASE_SECONDS)
                assertEquals(
                    "${song.id} note $i",
                    SongPhrasing.peakLevel(song, i) * SongPhrasing.SUSTAIN_RATIO * SongPhrasing.LONG_NOTE_END_RATIO,
                    end,
                    0.02f,
                )
                assertTrue("${song.id} note $i", SongPhrasing.volumeAt(song, start + 0.5f * duration) > end * 1.1f)
            }
        }
    }

    @Test
    fun `short notes do not fade`() {
        // 短音的保持音量只比 SUSTAIN_RATIO 高出音头回落剩下的一点尾巴
        val peak = SongPhrasing.peakLevel(twinkle, 0)
        val end = SongPhrasing.volumeAt(twinkle, twinkle.beatSeconds - SongPhrasing.RELEASE_SECONDS)
        assertEquals(peak * SongPhrasing.SUSTAIN_RATIO, end, 0.05f * peak)
    }

    @Test
    fun `higher notes are louder`() {
        for (song in songs) {
            val pitches = song.notes.map { it.midi }
            // peakLevel 是"音高走向 × 力度";这里看的是音高走向那一半
            val lowest = pitches.indexOf(pitches.min())
            val highest = pitches.indexOf(pitches.max())
            assertEquals(
                song.id,
                SongPhrasing.PEAK_MIN,
                SongPhrasing.peakLevel(song, lowest) / song.notes[lowest].velocity,
                1e-6f,
            )
            assertEquals(
                song.id,
                SongPhrasing.PEAK_MIN + SongPhrasing.CONTOUR_RANGE,
                SongPhrasing.peakLevel(song, highest) / song.notes[highest].velocity,
                1e-6f,
            )
        }
        // 《一闪一闪亮晶晶》的走向:C < G < A
        assertTrue(SongPhrasing.peakLevel(twinkle, 4) > SongPhrasing.peakLevel(twinkle, 2))
        assertTrue(SongPhrasing.peakLevel(twinkle, 2) > SongPhrasing.peakLevel(twinkle, 0))
    }

    @Test
    fun `velocity scales the peak level`() {
        // 同一个音高,力度减半 → 峰值音量减半(MIDI 导进来的力度就是这么用的)
        val song = SongParser.parse("# bpm: 60\nC4:1:0.5 C4:1:1.0", "velocity")
        assertEquals(0.9f * 0.5f, SongPhrasing.peakLevel(song, 0), 1e-5f)
        assertEquals(0.9f, SongPhrasing.peakLevel(song, 1), 1e-5f)
    }

    @Test
    fun `volume envelope is continuous and loops`() {
        for (song in songs) {
            var previous = SongPhrasing.volumeAt(song, 0f)
            var maxStep = 0f
            var lowest = previous
            var loudest = previous
            val steps = (song.totalSeconds * 1000f).toInt()
            for (step in 1..steps) {
                val current = SongPhrasing.volumeAt(song, step / 1000f)
                maxStep = maxOf(maxStep, abs(current - previous))
                lowest = minOf(lowest, current)
                loudest = maxOf(loudest, current)
                previous = current
            }
            // 最陡的是重复音的音头(0.08 → 最高 1.0),分摊在 45 ms 里,每毫秒变化不超过 0.035
            assertTrue("${song.id} maxStep=$maxStep", maxStep < 0.035f)
            assertTrue("${song.id} lowest=$lowest loudest=$loudest", lowest >= 0f && loudest <= 1f)
            // 最低点是重复音的收音电平,或者长音渐弱后的保持音量
            val softestOnset = song.notes.indices.minOf { SongPhrasing.onsetLevel(song, it) }
            assertTrue("${song.id} lowest=$lowest softestOnset=$softestOnset", lowest <= softestOnset + 1e-3f)
            // 首尾相接:循环处没有跳变
            assertEquals(
                song.id,
                SongPhrasing.volumeAt(song, 0f),
                SongPhrasing.volumeAt(song, song.totalSeconds),
                1e-3f,
            )
            assertEquals(
                song.id,
                SongPhrasing.volumeAt(song, 1.3f),
                SongPhrasing.volumeAt(song, 1.3f + song.totalSeconds),
                1e-3f,
            )
        }
    }
}
