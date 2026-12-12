package com.example.theremin.audio

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** 乐谱本身好不好用:时间换算、找当前音、移调、按录音音域收窄。 */
class SongTest {
    private val twinkle = SongFixtures.twinkle

    @Test
    fun `duration comes from tempo and beats`() {
        val song = SongParser.parse("# bpm: 120\nC4:1 D4:2", "tempo")
        assertEquals(3f, song.totalBeats, 1e-6f)
        assertEquals(1.5f, song.totalSeconds, 1e-6f)
        assertEquals(1f, song.durationSeconds(1), 1e-6f)
        assertEquals(1.5f, song.endSeconds(1), 1e-6f)
    }

    @Test
    fun `indexAt finds the note that is sounding`() {
        val song = SongParser.parse("# bpm: 60\nC4:1 D4:2", "index")
        assertEquals(0, song.indexAt(0f))
        assertEquals(0, song.indexAt(0.9f))
        assertEquals(1, song.indexAt(1f))
        assertEquals(1, song.indexAt(2.9f))
        // 跨越循环点
        assertEquals(0, song.indexAt(3f))
        assertEquals(1, song.indexAt(-0.5f))
    }

    @Test
    fun `indexAt keeps the previous note during a rest`() {
        val song = SongParser.parse("# bpm: 60\nC4:1 r:2 E4:1", "rest")
        assertEquals(0, song.indexAt(1.5f))
        assertFalse(song.soundingAt(1.5f))
        assertTrue(song.soundingAt(0.5f))
        assertEquals(1, song.indexAt(3f))
        assertTrue(song.soundingAt(3.5f))
    }

    @Test
    fun `wrap folds any time into one loop`() {
        val song = SongParser.parse("# bpm: 60\nC4:1 D4:1", "wrap")
        assertEquals(0f, song.wrap(0f), 1e-6f)
        assertEquals(0.5f, song.wrap(2.5f), 1e-6f)
        assertEquals(1.5f, song.wrap(-0.5f), 1e-6f)
    }

    @Test
    fun `twinkle is in c major with six phrases`() {
        assertEquals(42, twinkle.notes.size)
        assertEquals(60, twinkle.notes.first().midi)
        assertEquals(60, twinkle.notes.last().midi)
        assertEquals(9, twinkle.highMidi - twinkle.lowMidi)
        // 6 句,每句 6 个一拍 + 1 个两拍
        assertEquals(48f, twinkle.totalBeats, 1e-3f)
        assertTrue(twinkle.notes.all { it.beats > 0f })
    }

    @Test
    fun `twinkle matches the standard melody`() {
        // 《一闪一闪亮晶晶》的通行旋律:六句,每句 7 个音,句末一个两拍的音
        val expectedMidi = listOf(
            60, 60, 67, 67, 69, 69, 67,
            65, 65, 64, 64, 62, 62, 60,
            67, 67, 65, 65, 64, 64, 62,
            67, 67, 65, 65, 64, 64, 62,
            60, 60, 67, 67, 69, 69, 67,
            65, 65, 64, 64, 62, 62, 60,
        )
        assertEquals(expectedMidi, twinkle.notes.map { it.midi })
        // 只有句末是两拍,其余都是一拍
        val expectedBeats = expectedMidi.indices.map { if (it % 7 == 6) 2f else 1f }
        assertEquals(expectedBeats, twinkle.notes.map { it.beats })
        // C 大调:没有升降号
        val cMajor = setOf(0, 2, 4, 5, 7, 9, 11)
        assertTrue(twinkle.notes.all { it.midi % 12 in cMajor })
        // 力度都是满的(曲子里不记动态)
        assertTrue(twinkle.notes.all { it.velocity == 1f })
    }

    @Test
    fun `every song in the library is ordered and distinct`() {
        val clips = SongFixtures.songs
        assertTrue(clips.isNotEmpty())
        assertEquals(clips.sortedBy { it.order }, clips)
        assertTrue(clips.all { it.notes.isNotEmpty() && it.title.isNotBlank() })
        // 每首曲子都要写清楚许可(MIDI 导入的转录可以带 CC 许可,不一定都是公有领域)
        assertTrue(clips.all { !it.license.isNullOrBlank() })
    }

    // --- 移调 ---

    @Test
    fun `transposition keeps the tune inside the range`() {
        // 默认音域 C2–C6:原调(C4–A4)即可
        assertEquals(0, twinkle.transposition(36, 84))
        // 音域整体升高(C5–C7):C 大调有两个八度可放,取更居中的(上移两个八度)
        assertEquals(24, twinkle.transposition(72, 96))
        // 音域整体降低(A1–A3):下移两个八度
        assertEquals(-24, twinkle.transposition(33, 57))
        // 只有一个八度宽:也放得下(曲子宽 9 个半音)
        assertEquals(0, twinkle.transposition(60, 72))
        // 比曲子还窄:放不下
        assertNull(twinkle.transposition(60, 66))
    }

    @Test
    fun `falls back to another key when c major cannot fit`() {
        // C♯3–C♯4:C 大调怎么按八度挪都放不下,应该换一个调
        val shift = twinkle.transposition(49, 61)
        assertNotNull(shift)
        assertTrue("shift=$shift", shift!! % 12 != 0)
        val transposed = twinkle.notes.map { it.midi + shift }
        assertTrue(transposed.min() >= 49)
        assertTrue(transposed.max() <= 61)
    }

    @Test
    fun `transposed tune stays within range`() {
        for (song in SongFixtures.songs) {
            val width = song.highMidi - song.lowMidi
            for (low in PitchRange.MIN_LOW_MIDI..PitchRange.MAX_LOW_MIDI) {
                for (high in PitchRange.MIN_HIGH_MIDI..PitchRange.MAX_HIGH_MIDI) {
                    if (high - low < PitchRange.MIN_SPAN_SEMITONES) continue
                    val shift = song.transposition(low, high)
                    if (high - low < width) {
                        assertNull("${song.id} low=$low high=$high", shift)
                        continue
                    }
                    assertNotNull("${song.id} low=$low high=$high", shift)
                    val transposed = song.notes.map { it.midi + shift!! }
                    assertTrue(transposed.min() >= low)
                    assertTrue(transposed.max() <= high)
                }
            }
        }
    }

    // --- 按录音音域收窄 ---

    @Test
    fun `narrows the range to the instrument's recorded range`() {
        // 默认 C2–C6,笛子录音 F5–G6(各放宽 2 个半音):收窄到 F4–C6
        assertEquals(75 to 84, twinkle.preferRange(36, 84, 75, 93))
        // 二胡 D4–A5:收窄到 C4–A5
        assertEquals(60 to 83, twinkle.preferRange(36, 84, 60, 83))
    }

    @Test
    fun `keeps the user's range when it already fits inside the recorded range`() {
        assertEquals(60 to 72, twinkle.preferRange(60, 72, 53, 93))
    }

    @Test
    fun `keeps the user's range when the recorded range is too narrow for the tune`() {
        assertEquals(36 to 84, twinkle.preferRange(36, 84, 70, 75))
        // 完全不相交
        assertEquals(36 to 84, twinkle.preferRange(36, 84, 90, 100))
    }

    @Test
    fun `the narrowed range always fits the tune and stays inside the user's range`() {
        for (song in SongFixtures.songs) {
            val width = song.highMidi - song.lowMidi
            for (low in PitchRange.MIN_LOW_MIDI..PitchRange.MAX_LOW_MIDI) {
                for (high in PitchRange.MIN_HIGH_MIDI..PitchRange.MAX_HIGH_MIDI) {
                    if (high - low < PitchRange.MIN_SPAN_SEMITONES) continue
                    for ((naturalLow, naturalHigh) in listOf(62 to 81, 55 to 91, 77 to 91)) {
                        val (l, h) = song.preferRange(low, high, naturalLow - 2, naturalHigh + 2)
                        assertTrue("${song.id} low=$low high=$high", l >= low && h <= high)
                        if (h - l >= width) {
                            assertNotNull("${song.id} low=$low high=$high", song.transposition(l, h))
                        }
                    }
                }
            }
        }
    }

    @Test
    fun `every song plays inside its instrument's recorded range by default`() {
        // 默认音域 C2–C6、录音音域各放宽 2 个半音时,配给每种音色的曲子都落在录音音域之内
        val recorded = mapOf(Timbre.ERHU to (62..81), Timbre.VIOLIN to (55..91), Timbre.DIZI to (77..91))
        for ((timbre, range) in recorded) {
            val song = SongFixtures.forTimbre(timbre)
            val (low, high) = song.preferRange(36, 84, range.first - 2, range.last + 2)
            val shift = song.transposition(low, high)
            assertNotNull("$timbre 放不进 $low..$high", shift)
            val transposed = song.notes.map { it.midi + shift!! }
            assertTrue(
                "$timbre: ${transposed.min()}..${transposed.max()} 超出录音音域 ${range.first}..${range.last}",
                transposed.min() >= range.first - 2 && transposed.max() <= range.last + 2,
            )
        }
    }
}
