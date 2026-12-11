package com.example.theremin.audio

import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.exp
import kotlin.math.roundToInt
import kotlin.math.sin
import kotlin.random.Random

/**
 * 拨动开关的"咔哒"声:直接生成 16 位单声道 PCM,纯 Kotlin,可以在 JVM 上验。
 *
 * 一声由几层叠出来,才像机械开关,而不是一个电子哔声:
 *  - 接触瞬间的一小段噪声("咔"),衰减极快(约 2 ms);
 *  - 金属簧片的余振,约 1 kHz,衰减约 10 ms("哒"的那点金属味);
 *  - 一点点低频闷响,约 150 Hz,衰减约 20 ms,像开关里的机构;
 *  - 21 ms 处还有一下更轻的回位声(接触弹开)。
 *
 * 拨到 ON 和 OFF 用不同的音高(ON 更亮、OFF 更闷),所以听得出现在是开还是关。
 */
object SwitchClick {
    /** 一声的总长度(秒)。 */
    const val DURATION_SECONDS = 0.06

    /** 归一化后的峰值(相对满刻度):比琴的满音量略小,拨一下不至于吓一跳,也不削波。 */
    const val PEAK = 0.70f

    /** 末尾淡出的采样数,避免 PCM 被硬截断产生额外的"啪"。 */
    private const val FADE_SAMPLES = 96

    /**
     * 生成一声。[on] = 拨到 ON(更亮)还是 OFF(更闷);[sampleRate] 要和播放端一致。
     * 同样的参数每次生成的波形完全一样(随机数种子固定),测试才好断言。
     */
    fun pcm(on: Boolean, sampleRate: Int = 48_000): ShortArray {
        val count = (DURATION_SECONDS * sampleRate).toInt()
        val out = ShortArray(count)
        val random = Random(if (on) 0x5EED_1F else 0x0FF5EED)
        val contactTau = if (on) 0.0015 else 0.0026
        val pingHz = if (on) 1_600.0 else 620.0
        val pingTau = if (on) 0.0070 else 0.0130
        val thumpHz = if (on) 175.0 else 96.0
        val thumpTau = if (on) 0.017 else 0.021
        val releaseAt = 0.021

        val samples = DoubleArray(count)
        var peak = 0.0
        for (i in 0 until count) {
            val t = i.toDouble() / sampleRate
            val contact = (random.nextDouble() * 2.0 - 1.0) * exp(-t / contactTau)
            val ping = sin(2.0 * PI * pingHz * t) * exp(-t / pingTau)
            val thump = sin(2.0 * PI * thumpHz * t) * exp(-t / thumpTau)
            val dt = t - releaseAt
            val release = if (dt > 0.0) {
                ((random.nextDouble() * 2.0 - 1.0) * 0.55 + sin(2.0 * PI * pingHz * 0.82 * dt) * 0.35) *
                    exp(-dt / 0.0028)
            } else {
                0.0
            }
            val v = contact * 0.80 + ping * 0.30 + thump * 0.26 + release * 0.30
            samples[i] = v
            if (abs(v) > peak) peak = abs(v)
        }

        val scale = if (peak > 1e-9) PEAK / peak else 0.0
        for (i in 0 until count) {
            val remaining = count - i
            val fade = if (remaining < FADE_SAMPLES) remaining.toDouble() / FADE_SAMPLES else 1.0
            out[i] = (samples[i] * scale * fade * Short.MAX_VALUE).roundToInt().toShort()
        }
        return out
    }
}
