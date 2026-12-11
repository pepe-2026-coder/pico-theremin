package com.example.theremin.audio

import kotlin.math.PI
import kotlin.math.exp
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.sin
import kotlin.math.sqrt
import kotlin.math.tanh

/**
 * 音色合成器:把"音高 + 音量 + 感应范围门限"变成 PCM 波形。纯 Kotlin,不依赖 Android。
 *
 *  - 特雷门琴:正弦波经 tanh 整形([brightness] 越大奇次谐波越多)。
 *  - 二胡、小提琴、笛子:加法合成,按当前音高叠加若干谐波。每个谐波的幅度由"发声体"(弓弦按 1/k 衰减,
 *    笛子基音为主)和"共鸣体"(琴筒、琴箱、笛膜的共鸣峰)共同决定,所以音高变化时音色也会跟着变。
 *    另有起音/收音包络、延迟出现的颤音和带通的气息/弓噪声。
 *
 * 谐波幅度每 [BLOCK] 个采样按当前音高重算一次,块内线性插值;谐波个数随音高自动收窄,避免混叠。
 * 同一个实例不要并发调用。
 */
class TimbreVoice(val sampleRate: Int) {
    @Volatile
    var timbre: Timbre = Timbre.THEREMIN

    /** 明亮度。特雷门琴:整形强度;其他音色:高次谐波的增减。 */
    @Volatile
    var brightness: Double = HeterodyneSynth.DEFAULT_BRIGHTNESS

    /**
     * 录音采样库:音色 → 采样。有采样的音色用录音播放(按音高变速、循环),
     * 没有采样的音色退回合成。加载完成后由外部线程一次性写入。
     */
    @Volatile
    var sampleBank: Map<Timbre, InstrumentSamples> = emptyMap()

    private var phase = 0.0
    private var vibratoPhase = 0.0
    private var envelope = 0.0
    private var timeSinceOnset = 0.0
    private var wasOn = false

    private val amplitudes = DoubleArray(MAX_HARMONICS + 1)
    private val targetAmplitudes = DoubleArray(MAX_HARMONICS + 1)
    private var harmonicCount = 0

    private var noiseState = 0x2545F491
    private var noiseLow = 0.0
    private var noiseBand = 0.0

    /**
     * 渲染 [count] 帧 16 位单声道 PCM。
     * @param frequencyHz 音高(Hz)。
     * @param level 音量(0..1)。
     * @param gate 感应范围门限(0..1),已经做过淡入淡出。
     */
    fun render(out: ShortArray, offset: Int, count: Int, frequencyHz: Double, level: Double, gate: Double) {
        var i = 0
        while (i < count) {
            val n = min(BLOCK, count - i)
            val samples = sampleBank[timbre]
            when {
                samples != null -> renderSampled(out, offset + i, n, frequencyHz, level, gate, samples)
                timbre == Timbre.THEREMIN -> renderTheremin(out, offset + i, n, frequencyHz, level, gate)
                else -> renderAdditive(out, offset + i, n, frequencyHz, level, gate)
            }
            i += n
        }
    }

    private fun renderTheremin(out: ShortArray, offset: Int, n: Int, frequencyHz: Double, level: Double, gate: Double) {
        val g = brightness.coerceIn(0.0, HeterodyneSynth.MAX_BRIGHTNESS)
        val norm = if (g > PURE_SINE_EPSILON) 1.0 / tanh(g) else 1.0 / g
        val increment = frequencyHz / sampleRate
        for (j in 0 until n) {
            phase += increment
            if (phase >= 1.0) phase -= 1.0
            val carrier = sin(TWO_PI * phase)
            val shaped = if (g > PURE_SINE_EPSILON) tanh(g * carrier) * norm else carrier
            out[offset + j] = toPcm(level * gate * shaped)
        }
    }

    /**
     * 录音采样:每个音区按"目标频率 / 录音基频"变速读取并循环,相邻音区之间线性过渡。
     * 每次起音都从录音开头播放(带录音本身的起音),颤音来自录音本身。
     */
    private fun renderSampled(
        out: ShortArray,
        offset: Int,
        n: Int,
        frequencyHz: Double,
        level: Double,
        gate: Double,
        samples: InstrumentSamples,
    ) {
        val on = gate > GATE_ON_THRESHOLD
        if (on && !wasOn) samples.restart()
        wasOn = on
        val target = if (on) 1.0 else 0.0
        val attack = 1.0 - exp(-1.0 / (SAMPLE_ATTACK_SECONDS * sampleRate))
        val release = 1.0 - exp(-1.0 / (SAMPLE_RELEASE_SECONDS * sampleRate))
        samples.select(frequencyHz)

        for (j in 0 until n) {
            envelope += (target - envelope) * (if (target > envelope) attack else release)
            // 录音按较低的均方根归一化,这里补偿音量;超过满幅的部分用 tanh 软限幅,不削波
            out[offset + j] = toPcm(tanh(level * envelope * gate * SAMPLE_GAIN * samples.read(frequencyHz)))
        }
    }

    private fun renderAdditive(out: ShortArray, offset: Int, n: Int, frequencyHz: Double, level: Double, gate: Double) {
        val profile = Timbres.profileOf(timbre)
        val on = gate > GATE_ON_THRESHOLD
        if (on && !wasOn) timeSinceOnset = 0.0
        wasOn = on
        val target = if (on) 1.0 else 0.0
        val attack = 1.0 - exp(-1.0 / (profile.attackSeconds * sampleRate))
        val release = 1.0 - exp(-1.0 / (profile.releaseSeconds * sampleRate))
        val vibratoDepth = if (on) {
            profile.vibratoDepthCents *
                smoothStep(profile.vibratoDelaySeconds, profile.vibratoDelaySeconds + VIBRATO_FADE_S, timeSinceOnset)
        } else {
            0.0
        }
        val vibratoIncrement = profile.vibratoRateHz / sampleRate
        val noiseFrequency = 2.0 * sin(PI * profile.noiseCenterHz / sampleRate)
        val noiseResonance = 1.0 / NOISE_Q
        val sampleSeconds = 1.0 / sampleRate

        updateAmplitudes(targetAmplitudes, frequencyHz, profile)

        for (j in 0 until n) {
            envelope += (target - envelope) * (if (target > envelope) attack else release)
            timeSinceOnset += sampleSeconds

            val frequency = if (vibratoDepth > 0.0) {
                frequencyHz * 2.0.pow(vibratoDepth * sin(TWO_PI * vibratoPhase) / 1200.0)
            } else {
                frequencyHz
            }
            vibratoPhase += vibratoIncrement
            if (vibratoPhase >= 1.0) vibratoPhase -= 1.0
            phase += frequency * sampleSeconds
            if (phase >= 1.0) phase -= 1.0

            val w = (j + 1).toDouble() / n
            var tone = 0.0
            for (k in 1..harmonicCount) {
                val a = amplitudes[k] + (targetAmplitudes[k] - amplitudes[k]) * w
                tone += a * sin(TWO_PI * k * phase)
            }

            // 带通白噪声:气息声(笛子)或弓噪声(弦乐),起音瞬间略强
            noiseState = noiseState xor (noiseState shl 13)
            noiseState = noiseState xor (noiseState ushr 17)
            noiseState = noiseState xor (noiseState shl 5)
            val white = (noiseState and 0xFFFF) / 32768.0 - 1.0
            noiseLow += noiseFrequency * noiseBand
            val high = white - noiseLow - noiseResonance * noiseBand
            noiseBand += noiseFrequency * high
            val noise = noiseBand * profile.noiseLevel *
                (1.0 + profile.onsetNoise * exp(-timeSinceOnset / ONSET_NOISE_DECAY_S))

            out[offset + j] = toPcm(level * envelope * gate * (tone + noise))
        }
        System.arraycopy(targetAmplitudes, 0, amplitudes, 0, amplitudes.size)
    }

    /** 按当前音高算出每个谐波的幅度(已归一化)。 */
    private fun updateAmplitudes(target: DoubleArray, frequencyHz: Double, profile: TimbreProfile) {
        val limit = HARMONIC_LIMIT_RATIO * sampleRate
        val count = min(profile.maxHarmonics, (limit / frequencyHz).toInt()).coerceAtLeast(1)
        harmonicCount = count
        val tilt = (brightness / HeterodyneSynth.DEFAULT_BRIGHTNESS).coerceIn(MIN_TILT, MAX_TILT)

        var sum = 0.0
        var sumSquares = 0.0
        for (k in 1..count) {
            val hz = k * frequencyHz
            // 接近采样率上限时渐隐到 0,避免混叠和杂音
            val fade = ((limit - hz) / FADE_HZ).coerceIn(0.0, 1.0)
            val a = profile.spectrum(k, hz) * fade * tilt.pow((k - 1) / TILT_OCTAVES)
            target[k] = a
            sum += a
            sumSquares += a * a
        }
        // 按均方根归一化到统一的响度,再保证峰值不削波
        val rms = sqrt(sumSquares / 2.0)
        var scale = if (rms > 1e-9) profile.loudness * TARGET_RMS / rms else 0.0
        val peak = sum * scale
        if (peak > MAX_PEAK) scale *= MAX_PEAK / peak
        for (k in 1..count) target[k] *= scale
        for (k in count + 1..MAX_HARMONICS) target[k] = 0.0
    }

    private fun toPcm(value: Double): Short =
        (value.coerceIn(-1.0, 1.0) * Short.MAX_VALUE).toInt().toShort()

    private companion object {
        const val TWO_PI = 2.0 * PI
        const val BLOCK = 32
        const val MAX_HARMONICS = 32
        const val PURE_SINE_EPSILON = 1e-4

        /** 谐波频率上限(采样率的比例),超过就渐隐。 */
        const val HARMONIC_LIMIT_RATIO = 0.45
        const val FADE_HZ = 2000.0

        const val TARGET_RMS = 0.22
        const val MAX_PEAK = 0.98

        const val MIN_TILT = 0.3
        const val MAX_TILT = 2.2

        /** TILT:每升高一个八度的谐波,幅度乘以 tilt 的这个次方。 */
        const val TILT_OCTAVES = 8.0

        const val GATE_ON_THRESHOLD = 0.02

        /** 录音采样的音量补偿倍数。 */
        const val SAMPLE_GAIN = 2.5

        /** 录音采样的起音、收音时间常数(秒)。 */
        const val SAMPLE_ATTACK_SECONDS = 0.012
        const val SAMPLE_RELEASE_SECONDS = 0.08
        const val VIBRATO_FADE_S = 0.3
        const val NOISE_Q = 1.5
        const val ONSET_NOISE_DECAY_S = 0.03

        fun smoothStep(from: Double, to: Double, x: Double): Double {
            if (to <= from) return if (x >= to) 1.0 else 0.0
            val t = ((x - from) / (to - from)).coerceIn(0.0, 1.0)
            return t * t * (3.0 - 2.0 * t)
        }
    }
}
