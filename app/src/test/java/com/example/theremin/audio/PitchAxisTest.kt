package com.example.theremin.audio

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class PitchAxisTest {
    @Test
    fun `自然音只认白键`() {
        // C D E F G A B
        assertTrue(PitchAxis.isNatural(60))
        assertFalse(PitchAxis.isNatural(61))
        assertTrue(PitchAxis.isNatural(62))
        assertFalse(PitchAxis.isNatural(63))
        assertTrue(PitchAxis.isNatural(64))
        assertTrue(PitchAxis.isNatural(65))
        assertFalse(PitchAxis.isNatural(66))
        assertTrue(PitchAxis.isNatural(67))
        assertFalse(PitchAxis.isNatural(68))
        assertTrue(PitchAxis.isNatural(69))
        assertFalse(PitchAxis.isNatural(70))
        assertTrue(PitchAxis.isNatural(71))
    }

    @Test
    fun `默认音域 C2 到 C6 标出所有自然音`() {
        val ticks = PitchAxis.naturalTicks(36, 84)
        // 4 个八度 × 7 个自然音 + 最高那个 C6
        assertEquals(29, ticks.size)
        assertEquals(36, ticks.first().midi)
        assertEquals(84, ticks.last().midi)
        // 每个八度的 C 都是八度刻度
        assertEquals(listOf(36, 48, 60, 72, 84), ticks.filter { it.octaveMark }.map { it.midi })
        // 由低到高排好
        assertEquals(ticks.sortedBy { it.midi }, ticks)
    }

    @Test
    fun `音域边界不落在 C 上时也按自然音收口`() {
        // A1(33)–A3(57):两端是 A,八度刻度只有 C2/C3
        val ticks = PitchAxis.naturalTicks(33, 57)
        assertEquals(33, ticks.first().midi)
        assertEquals(57, ticks.last().midi)
        assertEquals(listOf(36, 48), ticks.filter { it.octaveMark }.map { it.midi })
        // 33–57 共 25 个半音,自然音 15 个:两端 A + 中间 14
        assertEquals(15, ticks.size)
    }

    @Test
    fun `最宽音域 A1 到 C7 每个自然音都能标`() {
        val ticks = PitchAxis.naturalTicks(33, 96)
        assertEquals(38, ticks.size)
        assertEquals(33, ticks.first().midi)
        assertEquals(96, ticks.last().midi)
        // C7 是最后一个音,也是八度刻度
        assertTrue(ticks.last().octaveMark)
    }

    @Test
    fun `行高够就全标 不够只留 C`() {
        // 默认音域、轨迹区 430dp:29 个自然音,每行约 14.8dp,够宽
        assertEquals(29, PitchAxis.ticks(36, 84, rowHeightDp = 14.8f).size)
        // 同一个音域被压到每行 8dp:只剩 5 个 C
        val crowded = PitchAxis.ticks(36, 84, rowHeightDp = 8f)
        assertEquals(5, crowded.size)
        assertTrue(crowded.all { it.octaveMark })
    }

    @Test
    fun `行高阈值附近翻转`() {
        val justEnough = PitchAxis.ticks(36, 84, rowHeightDp = PitchAxis.MIN_LABEL_ROW_DP)
        val tooCrowded = PitchAxis.ticks(36, 84, rowHeightDp = PitchAxis.MIN_LABEL_ROW_DP - 0.1f)
        assertEquals(29, justEnough.size)
        assertEquals(5, tooCrowded.size)
    }

    @Test
    fun `音域反了返回空`() {
        assertTrue(PitchAxis.naturalTicks(84, 36).isEmpty())
        assertTrue(PitchAxis.ticks(84, 36, rowHeightDp = 20f).isEmpty())
    }
}
