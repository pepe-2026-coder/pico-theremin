package com.example.theremin.audio

import java.io.File
import kotlin.math.abs
import kotlin.math.roundToInt
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** 游戏打击音(纯 PCM 生成,不需要设备)。 */
class GameHitSoundTest {
    private fun peakOf(pcm: ShortArray): Int = pcm.maxOf { abs(it.toInt()) }

    /** 过零次数:短音里"有多亮"最省事的度量,音更高、噪声更多都会更高。 */
    private fun zeroCrossings(pcm: ShortArray, from: Int = 0, to: Int = pcm.size): Int {
        var count = 0
        for (i in (from + 1) until to) {
            if ((pcm[i - 1] < 0) != (pcm[i] < 0)) count++
        }
        return count
    }

    private fun allSounds(): List<Pair<String, ShortArray>> = listOf(
        "perfect" to GameHitSound.pcm(HitSound.PERFECT),
        "good" to GameHitSound.pcm(HitSound.GOOD),
        "miss" to GameHitSound.pcm(HitSound.MISS),
        "countdown-tick" to GameHitSound.countdownPcm(go = false),
        "countdown-go" to GameHitSound.countdownPcm(go = true),
        "milestone" to GameHitSound.milestonePcm(),
    )

    @Test
    fun lengthMatchesDuration() {
        val judgements = listOf(
            HitSound.PERFECT to GameHitSound.PERFECT_DURATION_SECONDS,
            HitSound.GOOD to GameHitSound.GOOD_DURATION_SECONDS,
            HitSound.MISS to GameHitSound.MISS_DURATION_SECONDS,
        )
        for (rate in listOf(48_000, 44_100)) {
            for ((kind, seconds) in judgements) {
                assertEquals(
                    "$kind@$rate",
                    (seconds * rate).roundToInt(),
                    GameHitSound.pcm(kind, rate).size,
                )
            }
            for (go in listOf(true, false)) {
                assertEquals(
                    "countdown(go=$go)@$rate",
                    (GameHitSound.COUNTDOWN_DURATION_SECONDS * rate).roundToInt(),
                    GameHitSound.countdownPcm(go = go, sampleRate = rate).size,
                )
            }
            assertEquals(
                "milestone@$rate",
                (GameHitSound.MILESTONE_DURATION_SECONDS * rate).roundToInt(),
                GameHitSound.milestonePcm(rate).size,
            )
        }
    }

    @Test
    fun loudButNotClipping() {
        // 归一化在 0.72 满刻度:要听得见,但不能削波(削波会把判定音变成"糊"的一声)
        val ceiling = (Short.MAX_VALUE * 0.75).toInt()
        for ((name, pcm) in allSounds()) {
            val peak = peakOf(pcm)
            assertTrue("$name peak=$peak 太轻", peak > 12_000)
            assertTrue("$name peak=$peak 会削波", peak <= ceiling)
        }
    }

    @Test
    fun generationIsDeterministic() {
        // 噪声头用固定种子:同样的参数两次生成必须逐采样一致,否则连击里每次听感都在变
        assertArrayEquals(GameHitSound.pcm(HitSound.PERFECT), GameHitSound.pcm(HitSound.PERFECT))
        assertArrayEquals(GameHitSound.pcm(HitSound.GOOD), GameHitSound.pcm(HitSound.GOOD))
        assertArrayEquals(GameHitSound.pcm(HitSound.MISS), GameHitSound.pcm(HitSound.MISS))
        assertArrayEquals(
            GameHitSound.countdownPcm(go = false),
            GameHitSound.countdownPcm(go = false),
        )
        assertArrayEquals(
            GameHitSound.countdownPcm(go = true),
            GameHitSound.countdownPcm(go = true),
        )
        assertArrayEquals(GameHitSound.milestonePcm(), GameHitSound.milestonePcm())
    }

    @Test
    fun noDcOffset() {
        // 低音重的音(失误)如果带直流偏置,扬声器会多做一次冲程,听起来发闷
        for ((name, pcm) in allSounds()) {
            val mean = pcm.sumOf { it.toDouble() } / pcm.size
            assertTrue("$name mean=$mean", abs(mean) < 100.0)
        }
    }

    @Test
    fun startsAndEndsAtSilence() {
        for ((name, pcm) in allSounds()) {
            // 首尾采样都乘了 0,起落处不会因为硬截断产生"啪"
            assertTrue("$name 起音不是淡入", abs(pcm.first().toInt()) <= 1)
            assertTrue("$name 末尾不是淡出", abs(pcm.last().toInt()) <= 1)
            val lastTwoMs = pcm.copyOfRange(pcm.size - 2 * SAMPLE_RATE / 1_000, pcm.size)
            assertTrue(
                "$name tail=${peakOf(lastTwoMs)} peak=${peakOf(pcm)}",
                peakOf(lastTwoMs) < peakOf(pcm) / 20,
            )
        }
    }

    @Test
    fun judgementSoundsDiffer() {
        val perfect = GameHitSound.pcm(HitSound.PERFECT)
        val good = GameHitSound.pcm(HitSound.GOOD)
        val miss = GameHitSound.pcm(HitSound.MISS)
        assertFalse(perfect.contentEquals(good))
        assertFalse(perfect.contentEquals(miss))
        assertFalse(good.contentEquals(miss))
    }

    @Test
    fun perfectIsBrighterThanMiss() {
        val perfect = GameHitSound.pcm(HitSound.PERFECT)
        val miss = GameHitSound.pcm(HitSound.MISS)
        // 完美是几千赫的铃铛,失误只有 55/110 Hz,过零率应该差一个数量级
        val perfectRate = zeroCrossings(perfect) / GameHitSound.PERFECT_DURATION_SECONDS
        val missRate = zeroCrossings(miss) / GameHitSound.MISS_DURATION_SECONDS
        assertTrue("perfect=$perfectRate miss=$missRate", perfectRate > missRate * 5)
    }

    @Test
    fun countdownTickAndGoSoundDifferent() {
        val tick = GameHitSound.countdownPcm(go = false)
        val go = GameHitSound.countdownPcm(go = true)
        assertFalse(tick.contentEquals(go))
        // 滴答是 1.2 kHz 左右:每个周期两次过零,100 ms 里约 240 次
        val tickCrossings = zeroCrossings(tick)
        assertTrue("tick=$tickCrossings", tickCrossings in 150..400)
        // 起跑音更高更亮,过零次数明显更多,一耳朵能和三声滴答分开
        assertTrue("tick=$tickCrossings go=${zeroCrossings(go)}", zeroCrossings(go) > tickCrossings)
    }

    @Test
    fun milestoneRises() {
        val pcm = GameHitSound.milestonePcm()
        // 三个音是 880 → 1318.5 → 1760 Hz,第一个音的窗口和最后一个音的窗口比过零率
        val firstWindow = zeroCrossings(
            pcm,
            (0.02 * SAMPLE_RATE).toInt(),
            (0.08 * SAMPLE_RATE).toInt(),
        ) / 0.06
        val lastWindow = zeroCrossings(
            pcm,
            (0.40 * SAMPLE_RATE).toInt(),
            (0.50 * SAMPLE_RATE).toInt(),
        ) / 0.10
        assertTrue("first=$firstWindow last=$lastWindow", lastWindow > firstWindow * 1.4)
    }

    /** 把六种声音写成 WAV,不戴头显也能先在电脑上听一遍(和 SwitchClickTest 一样写到 build/sample-preview/)。 */
    @Test
    fun writesPreviewWav() {
        val dir = File("build/sample-preview")
        dir.mkdirs()
        for ((name, pcm) in allSounds()) {
            writeWav(File(dir, "game-hit-$name.wav"), pcm)
        }
    }

    private fun writeWav(file: File, pcm: ShortArray) {
        val dataSize = pcm.size * 2
        val header = java.nio.ByteBuffer.allocate(44).order(java.nio.ByteOrder.LITTLE_ENDIAN)
        header.put("RIFF".toByteArray(Charsets.US_ASCII))
        header.putInt(36 + dataSize)
        header.put("WAVEfmt ".toByteArray(Charsets.US_ASCII))
        header.putInt(16)
        header.putShort(1)
        header.putShort(1)
        header.putInt(SAMPLE_RATE)
        header.putInt(SAMPLE_RATE * 2)
        header.putShort(2)
        header.putShort(16)
        header.put("data".toByteArray(Charsets.US_ASCII))
        header.putInt(dataSize)
        val body = java.nio.ByteBuffer.allocate(dataSize).order(java.nio.ByteOrder.LITTLE_ENDIAN)
        pcm.forEach { body.putShort(it) }
        file.outputStream().use { out ->
            out.write(header.array())
            out.write(body.array())
        }
    }

    private companion object {
        const val SAMPLE_RATE = 48_000
    }
}
