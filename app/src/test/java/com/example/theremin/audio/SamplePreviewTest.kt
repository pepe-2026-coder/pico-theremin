package com.example.theremin.audio

import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.ln
import kotlin.math.sqrt

/**
 * 用仓库里真实的采样文件和真实的播放代码,把演示曲各渲染一遍:
 *  1. 写出试听文件到 `build/sample-preview/<音色>.wav`;
 *  2. 检查每个音的音高是否准确、有没有八度错误、静音空隙、削波。
 *     真实录音自带颤音和滑音(音区内部音高有 ±25 音分的起伏),所以每个音取 3 个时间点求平均,
 *     允许 ±30 音分;整首曲子的平均偏差要在 ±12 音分以内。
 *
 * 这不是常规单元测试,而是一次性的离线验证,所以只在采样目录存在时运行。
 */
class SamplePreviewTest {
    private val sampleRate = 48_000
    private val assets = File("src/main/assets/instruments")
    private val outDir = File("build/sample-preview")

    @Test
    fun `render the demo with every timbre and check tuning`() {
        if (!assets.isDirectory) return
        outDir.mkdirs()
        val bank = loadBank()
        assertTrue("expected samples for erhu, violin, dizi", bank.keys == setOf(Timbre.ERHU, Timbre.VIOLIN, Timbre.DIZI))
        val report = StringBuilder()
        for (timbre in Timbre.entries) {
            val rendered = renderDemo(timbre, bank)
            writeWav(File(outDir, "${timbre.name.lowercase()}.wav"), rendered.pcm)
            report.append(
                String.format(
                    java.util.Locale.US,
                    "%-9s 各音偏差 %+.1f ~ %+.1f 音分(平均 %+.1f), 峰值 %.2f, 满幅采样 %d, 音间静音 %d, 八度错误 %d\n",
                    timbre.name,
                    rendered.minCents,
                    rendered.maxCents,
                    rendered.meanCents,
                    rendered.peak,
                    rendered.clipped,
                    rendered.silentNotes,
                    rendered.octaveErrors,
                )
            )
            assertTrue("${timbre.name}: 音高偏差过大 ${rendered.minCents}..${rendered.maxCents}", rendered.maxCents < 30.0)
            assertTrue("${timbre.name}: 音高偏差过大 ${rendered.minCents}..${rendered.maxCents}", rendered.minCents > -30.0)
            assertTrue("${timbre.name}: 整体音高偏了 ${rendered.meanCents}", kotlin.math.abs(rendered.meanCents) < 12.0)
            assertTrue("${timbre.name}: 有八度错误", rendered.octaveErrors == 0)
            assertTrue("${timbre.name}: 有音是静音的", rendered.silentNotes == 0)
            assertTrue("${timbre.name}: 削波 ${rendered.clipped}", rendered.clipped < 50)
            assertTrue("${timbre.name}: 峰值太小 ${rendered.peak}", rendered.peak > 0.3)
        }
        println("演示曲离线验证(默认音域 C2–C6):\n$report")
    }

    private class Rendered(
        val pcm: ShortArray,
        val minCents: Double,
        val maxCents: Double,
        val meanCents: Double,
        val peak: Double,
        val clipped: Int,
        val silentNotes: Int,
        val octaveErrors: Int,
    )

    private fun renderDemo(timbre: Timbre, bank: Map<Timbre, InstrumentSamples>): Rendered {
        val circuit = ThereminCircuit()
        // 这个测试只关心采样本身的音准/音色,和"线性度"这个演奏手感参数无关:
        // 固定成做过线性化的设定,免得默认线性度改动(现在是 0)让音高场过陡、干扰频域检查。
        circuit.softeningM = 0.07
        circuit.lowBeatHz = NoteNames.hzFromMidi(36)
        circuit.topBeatHz = NoteNames.hzFromMidi(84)
        val synth = HeterodyneSynth(circuit, sampleRate)
        synth.timbre = timbre
        synth.sampleBank = bank

        val song = SongFixtures.forTimbre(timbre)
        val notes = song.notes.map { it.midi }
        val low = 36
        val high = 84
        val zones = bank[timbre]?.zones
        val (demoLow, demoHigh) = if (zones != null) {
            song.preferRange(low, high, zones.first().midi - 2, zones.last().midi + 2)
        } else {
            low to high
        }
        val performance = SongPerformance(circuit)
        performance.update(song, demoLow, demoHigh)
        val shift = song.transposition(demoLow, demoHigh)!!

        // 渲染两个循环:头一遍里,手每进入一个新的录音音区,都会听到那段录音自带的起音(音高会滑);
        // 音准只在第二遍里检查。试听文件也只写第二遍
        val loopSeconds = song.totalSeconds
        val pcm = ShortArray(((2 * loopSeconds + 0.3f) * sampleRate).toInt())
        val block = 64
        var t = 0f
        var i = 0
        while (i < pcm.size) {
            val n = minOf(block, pcm.size - i)
            synth.targetPitchDistanceM = performance.pitchDistanceAt(t).toDouble()
            synth.targetVolumeDistanceM = performance.volumeDistanceAt(t).toDouble()
            synth.render(pcm, i, n)
            i += n
            t += n.toFloat() / sampleRate
        }

        var minCents = 0.0
        var maxCents = 0.0
        var sumCents = 0.0
        var silent = 0
        var octaveErrors = 0
        for (note in notes.indices) {
            val expected = NoteNames.hzFromMidi(notes[note] + shift)
            // 在音高稳定的保持段里取 3 个时间点(滑音开始之前)
            val duration = song.durationSeconds(note)
            val stable = duration - minOf(
                SongPhrasing.GLIDE_SECONDS,
                duration * 0.5f,
                song.durationSeconds(note + 1) * 0.5f,
            )
            val first = stable * 0.3f
            val last = stable * 0.62f
            val offsets = floatArrayOf(first, (first + last) / 2f, last)
            // 很短的音用窄一些的窗,免得窗里带进滑音
            val half = if (duration < 0.35f) 1024 else 2048
            var noteCents = 0.0
            var quiet = false
            for (offset in offsets) {
                val centre = ((song.startSeconds(note) + loopSeconds + offset) * sampleRate).toInt()
                val window = pcm.copyOfRange(centre - half, centre + half)
                if (rms(window) < 0.02) quiet = true
                noteCents += harmonicSumCents(window, expected)
                // 八度检查只在这个音的最后一个取样点做:那时滑音刚结束时新进入的音区已经播过了起音段
                if (offset == offsets.last() && hasSubharmonic(window, expected)) octaveErrors++
            }
            if (quiet) silent++
            noteCents /= offsets.size
            sumCents += noteCents
            if (noteCents < minCents) minCents = noteCents
            if (noteCents > maxCents) maxCents = noteCents
        }
        val secondLoop = pcm.copyOfRange((loopSeconds * sampleRate).toInt(), (2 * loopSeconds * sampleRate).toInt())
        val peak = secondLoop.maxOf { abs(it.toDouble()) } / Short.MAX_VALUE
        val clipped = secondLoop.count { it == Short.MAX_VALUE || it == Short.MIN_VALUE }
        return Rendered(secondLoop, minCents, maxCents, sumCents / notes.size, peak, clipped, silent, octaveErrors)
    }

    /**
     * 谐波求和测基频:在期望频率 ±6% 的范围内,找让前 8 个谐波幅度之和最大的频率,返回偏差(音分)。
     * 即使基音很弱(笛子)也能锁定。
     */
    private fun harmonicSumCents(window: ShortArray, f0: Double): Double {
        var bestScore = -1.0
        var bestHz = f0
        var hz = f0 * 0.94
        while (hz <= f0 * 1.06) {
            var score = 0.0
            for (k in 1..8) {
                if (k * hz > sampleRate * 0.45) break
                score += goertzel(window, k * hz)
            }
            if (score > bestScore) {
                bestScore = score
                bestHz = hz
            }
            hz *= 1.0005
        }
        return 1200.0 * ln(bestHz / f0) / ln(2.0)
    }

    /**
     * 八度错误检查:如果实际音高低了一个八度,半频(以及 1.5 倍、2.5 倍频)处会有和基音相当的分量。
     * 阈值取 0.5:真实乐器在起音的瞬间会有空弦共鸣、弓噪声之类的成分落在这些频率上(实测约 20%),
     * 不到 0.5 不算错误。
     */
    private fun hasSubharmonic(window: ShortArray, f0: Double): Boolean {
        val reference = (1..6).maxOf { goertzel(window, it * f0) }
        val half = (1..3).maxOf { goertzel(window, (it - 0.5) * f0) }
        return half > 0.5 * reference
    }

    private fun goertzel(samples: ShortArray, hz: Double): Double {
        val n = samples.size
        val w = 2.0 * PI * hz / sampleRate
        val coeff = 2.0 * cos(w)
        var s1 = 0.0
        var s2 = 0.0
        for (i in 0 until n) {
            val hann = 0.5 - 0.5 * cos(2.0 * PI * i / (n - 1))
            val s0 = samples[i] * hann + coeff * s1 - s2
            s2 = s1
            s1 = s0
        }
        return sqrt(s1 * s1 + s2 * s2 - coeff * s1 * s2) / n
    }

    private fun rms(samples: ShortArray): Double {
        var sum = 0.0
        for (v in samples) sum += v.toDouble() * v.toDouble()
        return sqrt(sum / samples.size) / Short.MAX_VALUE
    }

    private fun loadBank(): Map<Timbre, InstrumentSamples> =
        Timbre.entries.filter { it != Timbre.THEREMIN }.mapNotNull { timbre ->
            val dir = File(assets, timbre.name.lowercase())
            val manifest = File(dir, "manifest.json").takeIf { it.isFile } ?: return@mapNotNull null
            val zones = Regex("\\{[^{}]*\\}").findAll(manifest.readText()).mapNotNull { match ->
                val body = match.value
                fun int(name: String) = Regex("\"$name\"\\s*:\\s*(-?\\d+)").find(body)?.groupValues?.get(1)?.toInt()
                fun number(name: String) = Regex("\"$name\"\\s*:\\s*(-?[0-9.]+)").find(body)?.groupValues?.get(1)?.toDouble()
                val file = Regex("\"file\"\\s*:\\s*\"([^\"]+)\"").find(body)?.groupValues?.get(1) ?: return@mapNotNull null
                SampleZone(
                    midi = int("midi") ?: return@mapNotNull null,
                    baseHz = number("baseHz") ?: return@mapNotNull null,
                    data = readWav(File(dir, file)),
                    loopStart = int("loopStart") ?: return@mapNotNull null,
                    loopEnd = int("loopEnd") ?: return@mapNotNull null,
                )
            }.toList()
            if (zones.isEmpty()) null else timbre to InstrumentSamples(zones)
        }.toMap()

    private fun readWav(file: File): FloatArray {
        val bytes = file.readBytes()
        var offset = 12
        while (offset + 8 <= bytes.size) {
            val id = String(bytes, offset, 4, Charsets.US_ASCII)
            val size = (bytes[offset + 4].toInt() and 0xFF) or
                ((bytes[offset + 5].toInt() and 0xFF) shl 8) or
                ((bytes[offset + 6].toInt() and 0xFF) shl 16) or
                ((bytes[offset + 7].toInt() and 0xFF) shl 24)
            if (id == "data") {
                val start = offset + 8
                val count = size / 2
                return FloatArray(count) { i ->
                    val p = start + i * 2
                    ((bytes[p].toInt() and 0xFF) or (bytes[p + 1].toInt() shl 8)).toShort() / 32768f
                }
            }
            offset += 8 + size + (size and 1)
        }
        error("no data chunk in ${file.name}")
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
