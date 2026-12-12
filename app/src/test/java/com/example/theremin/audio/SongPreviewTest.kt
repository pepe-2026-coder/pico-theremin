package com.example.theremin.audio

import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import kotlin.math.abs

/**
 * 离线试听:把曲库里的每一首曲子用特雷门琴音色渲染一遍,写到
 * `build/sample-preview/songs/<曲子 id>.wav`。
 *
 * 这不是常规单元测试,而是给开发机试听用的 —— 戴上头显之前先在电脑上确认
 * 旋律对不对、强弱变化听不听得出来。渲染走的是 App 的真实代码
 * ([SongPerformance] + [HeterodyneSynth]),所以速度和音域和演示时一样。
 */
class SongPreviewTest {
    private val sampleRate = 24_000
    private val outDir = File("build/sample-preview/songs")

    @Test
    fun `render every library song with the theremin voice`() {
        val circuit = ThereminCircuit()
        circuit.lowBeatHz = NoteNames.hzFromMidi(36)
        circuit.topBeatHz = NoteNames.hzFromMidi(84)
        val synth = HeterodyneSynth(circuit, sampleRate)
        synth.timbre = Timbre.THEREMIN
        val performance = SongPerformance(circuit)
        outDir.mkdirs()
        val report = StringBuilder()
        for (song in SongFixtures.songs) {
            performance.update(song, 36, 84)
            val total = ((song.totalSeconds + 0.35f) * sampleRate).toInt()
            val pcm = ShortArray(total)
            var t = 0f
            var i = 0
            while (i < total) {
                val n = minOf(256, total - i)
                synth.targetPitchDistanceM = performance.pitchDistanceAt(t).toDouble()
                synth.targetVolumeDistanceM = performance.volumeDistanceAt(t).toDouble()
                synth.render(pcm, i, n)
                i += n
                t += n.toFloat() / sampleRate
            }
            writeWav(File(outDir, "${song.id}.wav"), pcm)
            val peak = pcm.maxOf { abs(it.toInt()) } / 32767.0
            assertTrue("${song.id}: 峰值 $peak", peak in 0.05..0.999)
            val minV = song.notes.minOf { it.velocity }
            val maxV = song.notes.maxOf { it.velocity }
            report.append(String.format("%-16s %5.1f 秒 %3d 音  力度 %.2f..%.2f%n", song.id, song.totalSeconds, song.notes.size, minV, maxV))
        }
        println("曲库离线试听(build/sample-preview/songs):\n$report")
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
        header.putInt(sampleRate)
        header.putInt(sampleRate * 2)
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
}
