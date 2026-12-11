package com.example.theremin.audio

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test

class SongParserTest {
    @Test
    fun `reads the metadata header`() {
        val song = SongParser.parse(
            """
            # title: 一闪一闪亮晶晶
            # composer: 法国民谣
            # license: 公有领域
            # bpm: 120
            # beats: 3
            # order: 5
            # 这一行只是注释,不是元数据

            C4:1 D4:1
            """.trimIndent(),
            "twinkle",
        )
        assertEquals("twinkle", song.id)
        assertEquals("一闪一闪亮晶晶", song.title)
        assertEquals("法国民谣", song.composer)
        assertEquals("公有领域", song.license)
        assertEquals(120.0, song.bpm, 1e-9)
        assertEquals(3, song.beatsPerBar)
        assertEquals(5, song.order)
    }

    @Test
    fun `title falls back to the file id`() {
        val song = SongParser.parse("# bpm: 100\nC4:1 D4:1", "my-song")
        assertEquals("my-song", song.title)
        assertNull(song.composer)
    }

    @Test
    fun `parses note names accidentals and midi numbers`() {
        val song = SongParser.parse(
            "# bpm: 60\nC4:1 C#4:1 Db4:1 Bb3:1 B3:1 A0:1 60:1",
            "pitches",
        )
        val pitches = song.notes.map { it.midi }
        assertEquals(listOf(60, 61, 61, 58, 59, 21, 60), pitches)
    }

    @Test
    fun `octave numbers follow the midi convention`() {
        val song = SongParser.parse("# bpm: 60\nC4:1 A4:1 C5:1", "octaves")
        assertEquals(listOf(60, 69, 72), song.notes.map { it.midi })
    }

    @Test
    fun `defaults to one beat and full velocity`() {
        val song = SongParser.parse("# bpm: 60\nC4 D4:2 E4:1:0.5", "defaults")
        assertEquals(listOf(1f, 2f, 1f), song.notes.map { it.beats })
        assertEquals(listOf(1f, 1f, 0.5f), song.notes.map { it.velocity })
    }

    @Test
    fun `notes are laid out back to back and rests take up time`() {
        val song = SongParser.parse("# bpm: 60\nC4:1 D4:1 r:2 E4:1", "rests")
        assertEquals(listOf(0f, 1f, 4f), song.notes.map { it.startBeat })
        assertEquals(5f, song.totalBeats, 1e-4f)
    }

    @Test
    fun `bar lines and line breaks are ignored`() {
        val song = SongParser.parse(
            """
            # bpm: 60
            C4:1 C4:1 | D4:2 |
            E4:1
            """.trimIndent(),
            "bars",
        )
        assertEquals(listOf(0f, 1f, 2f, 4f), song.notes.map { it.startBeat })
    }

    @Test
    fun `tempo turns beats into seconds`() {
        val song = SongParser.parse("# bpm: 120\nC4:1 D4:2", "tempo")
        assertEquals(0.5f, song.beatSeconds, 1e-6f)
        assertEquals(0f, song.startSeconds(0), 1e-6f)
        assertEquals(0.5f, song.startSeconds(1), 1e-6f)
        assertEquals(1.5f, song.totalSeconds, 1e-6f)
    }

    @Test
    fun `rejects a score without tempo`() {
        val error = assertFails { SongParser.parse("C4:1 D4:1", "no-bpm") }
        assertTrue(error.message!!.contains("bpm"))
    }

    @Test
    fun `rejects a score without notes`() {
        val error = assertFails { SongParser.parse("# bpm: 120\n# 只有一个注释", "empty") }
        assertTrue(error.message!!.contains("没有音符"))
    }

    @Test
    fun `rejects unknown pitches`() {
        val error = assertFails { SongParser.parse("# bpm: 60\nH4:1", "bad-pitch") }
        assertTrue(error.message!!.contains("H4"))
    }

    @Test
    fun `rejects out of range pitches`() {
        val error = assertFails { SongParser.parse("# bpm: 60\nG10:1", "too-high") }
        assertTrue(error.message!!.contains("MIDI"))
    }

    @Test
    fun `rejects non positive durations`() {
        val error = assertFails { SongParser.parse("# bpm: 60\nC4:0", "zero-beat") }
        assertTrue(error.message!!.contains("正数"))
    }

    @Test
    fun `rejects velocities outside 0 to 1`() {
        val error = assertFails { SongParser.parse("# bpm: 60\nC4:1:1.5", "loud") }
        assertTrue(error.message!!.contains("力度"))
    }

    @Test
    fun `reports the line number of a bad token`() {
        val error = assertFails {
            SongParser.parse(
                """
                # bpm: 60
                C4:1 D4:1
                X9:1
                """.trimIndent(),
                "line-number",
            )
        }
        assertTrue(error.message!!, error.message!!.contains("第 3 行"))
    }

    private fun assertFails(block: () -> Unit): IllegalArgumentException {
        try {
            block()
        } catch (e: IllegalArgumentException) {
            return e
        }
        fail("应该抛 IllegalArgumentException")
        throw AssertionError()
    }
}
