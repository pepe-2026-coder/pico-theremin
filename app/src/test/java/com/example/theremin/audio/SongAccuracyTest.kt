package com.example.theremin.audio

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 曲库里的每首曲子是不是"听得出来"它该是的那首。
 *
 * `midi2song` 从 Mutopia 的 `.mid` 转出 `.song`;这里把每首曲子的开头几个音
 * 和原谱(Mutopia 的 LilyPond / ABC 源)逐个对一遍。只断言开头,是因为后面
 * 有些曲子有反复和装饰音;开头错了就说明挑错了轨、或者单声部化把内声部插进来了。
 */
class SongAccuracyTest {
    private val songs get() = SongFixtures.songs

    private fun incipit(id: String, count: Int): List<Int> =
        SongFixtures.song(id).notes.take(count).map { it.midi }

    @Test
    fun `twinkle twinkle starts on the right notes`() {
        assertEquals(listOf(60, 60, 67, 67, 69, 69, 67), incipit("twinkle", 7))
    }

    @Test
    fun `ode to joy starts on the right notes`() {
        // G 大调:B B C D | D C B A(《欢乐颂》主题,见 Mutopia BeethovenLv/ode)
        assertEquals(listOf(71, 71, 72, 74, 74, 72, 71, 69), incipit("ode_to_joy", 8))
    }

    @Test
    fun `greensleeves starts on the right notes`() {
        // E 小调:E G A B | C B A F#(见 Mutopia Traditional/greensleeves 的 LilyPond 源)
        assertEquals(listOf(64, 67, 69, 71, 72, 71, 69, 66), incipit("greensleeves", 8))
    }

    @Test
    fun `spanish romance starts on the right notes`() {
        // 爱的罗曼史:B B B B | A G(见 Mutopia Anonymous/spanish-romance)
        assertEquals(listOf(71, 71, 71, 71, 69, 67), incipit("romance", 6))
    }

    @Test
    fun `home sweet home starts on the right notes`() {
        // F 大调:(弱起)F G A Bb | Bb C(Mutopia BishopHR/homeshome 的 melody 声部)
        assertEquals(listOf(65, 67, 69, 70, 70, 72), incipit("home_sweet_home", 6))
    }

    @Test
    fun `the last rose of summer starts on the right notes`() {
        // D 大调:(弱起)D E F# | D C#(Mutopia MooreT/lrose 的 melody 声部)
        assertEquals(listOf(62, 64, 66, 74), incipit("last_rose", 4))
    }

    @Test
    fun `farewell keeps all four phrases`() {
        // 《送别》1=F 4/4,从公有领域简谱人工转录后走 midi2song(Mutopia 上没有 PD/CC 的 MIDI)
        val song = SongFixtures.song("songbie")
        assertEquals(listOf(72, 69, 72, 77), song.notes.take(4).map { it.midi })
        assertEquals(58, song.notes.size)
        // 晚风拂柳 / 天之涯 / 一觚浊酒 三个乐句的开头
        assertEquals(listOf(72, 69, 72, 77), song.notes.drop(14).take(4).map { it.midi })
        assertEquals(listOf(74, 77, 77), song.notes.drop(28).take(3).map { it.midi })
        assertEquals(listOf(72, 69, 72, 77), song.notes.drop(44).take(4).map { it.midi })
        assertEquals(65, song.notes.last().midi)
        assertEquals(63f, song.totalBeats, 1e-6f)
    }

    @Test
    fun `auld lang syne starts on the right notes`() {
        // D 大调:B B C D | D C A B ... 对应 A D D D | F# E D E(Mutopia HoretzkyF/horetzky31)
        assertEquals(listOf(69, 74, 74, 74), incipit("auld_lang_syne", 4))
    }

    @Test
    fun `every song fits the default range`() {
        for (song in songs) {
            assertNotNull("${song.id} 在默认音域 C2–C6 里放不下", song.transposition(36, 84))
        }
    }

    @Test
    fun `home sweet home keeps the dynamics imported from the MIDI`() {
        val song = SongFixtures.song("home_sweet_home")
        val min = song.notes.minOf { it.velocity }
        val max = song.notes.maxOf { it.velocity }
        assertTrue("力度范围 $min..$max 太窄,听不出强弱", max - min > 0.3f)
        assertTrue("没有轻轻的地方(min=$min)", min < 0.6f)
        assertTrue("没有响的地方(max=$max)", max > 0.95f)
        assertTrue("力度只有一两种", song.notes.map { it.velocity }.distinct().size >= 4)
    }

    @Test
    fun `songs have a sane number of notes`() {
        for (song in songs) {
            assertTrue("${song.id} 只有 ${song.notes.size} 个音", song.notes.size >= 20)
            assertTrue("${song.id} 的音域是 ${song.lowMidi}..${song.highMidi}", song.highMidi - song.lowMidi <= 36)
            assertTrue("${song.id} 太长:${song.totalSeconds} 秒", song.totalSeconds < 600f)
        }
    }
}
