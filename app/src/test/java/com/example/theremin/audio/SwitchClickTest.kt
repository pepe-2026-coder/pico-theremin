package com.example.theremin.audio

import java.io.File
import kotlin.math.abs
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** 拨动开关的咔哒声(纯 PCM 生成,不需要设备)。 */
class SwitchClickTest {
    private fun peakOf(pcm: ShortArray): Int = pcm.maxOf { abs(it.toInt()) }

    private fun energy(pcm: ShortArray, from: Int, to: Int): Double {
        var sum = 0.0
        for (i in from until to) sum += pcm[i].toDouble() * pcm[i]
        return sum
    }

    @Test
    fun lengthMatchesDuration() {
        assertEquals(
            (SwitchClick.DURATION_SECONDS * 48_000).toInt(),
            SwitchClick.pcm(on = true, sampleRate = 48_000).size,
        )
        assertEquals(
            (SwitchClick.DURATION_SECONDS * 44_100).toInt(),
            SwitchClick.pcm(on = false, sampleRate = 44_100).size,
        )
    }

    @Test
    fun bothDirectionsAreAudibleAndBounded() {
        for (on in listOf(true, false)) {
            val peak = peakOf(SwitchClick.pcm(on))
            // 归一化到 0.85 满刻度附近:要够响,但不能削波
            assertTrue("peak=$peak", peak > 10_000)
            assertTrue("peak=$peak", peak <= (Short.MAX_VALUE * 0.9).toInt())
        }
    }

    @Test
    fun clickIsFrontLoadedAndDecays() {
        val sampleRate = 48_000
        val pcm = SwitchClick.pcm(on = true, sampleRate = sampleRate)
        val tenMs = sampleRate / 100
        val head = energy(pcm, 0, tenMs)
        val tail = energy(pcm, pcm.size - tenMs, pcm.size)
        assertTrue("head=$head tail=$tail", head > tail * 100.0)
        // 最后 2 ms 已经淡到几乎听不见
        val lastTwoMs = pcm.copyOfRange(pcm.size - 2 * sampleRate / 1000, pcm.size)
        assertTrue(peakOf(lastTwoMs) < peakOf(pcm) / 20)
    }

    @Test
    fun onAndOffSoundDifferent() {
        val on = SwitchClick.pcm(on = true)
        val off = SwitchClick.pcm(on = false)
        assertFalse(on.contentEquals(off))
        // 同一参数生成的波形必须完全一致(随机种子固定),否则测试和听感都不稳定
        assertArrayEquals(on, SwitchClick.pcm(on = true))
    }

    @Test
    fun noDcOffset() {
        val pcm = SwitchClick.pcm(on = true)
        val mean = pcm.sumOf { it.toDouble() } / pcm.size
        assertTrue("mean=$mean", abs(mean) < 200.0)
    }

    /** 把两声写成 WAV,不用戴头显也能先听一下(和 SamplePreviewTest 一样写到 build/sample-preview/)。 */
    @Test
    fun writesPreviewWav() {
        val dir = File("build/sample-preview")
        dir.mkdirs()
        for (on in listOf(true, false)) {
            val name = if (on) "on" else "off"
            writeWav(File(dir, "switch-click-$name.wav"), SwitchClick.pcm(on, 48_000))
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
