package com.example.theremin.audio

import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.exp
import kotlin.math.roundToInt
import kotlin.math.sin
import kotlin.random.Random

/** 一次判定的打击音:完美 / 良好 / 失误。音色由 [GameHitSound] 合成。 */
enum class HitSound { PERFECT, GOOD, MISS }

/**
 * 游戏模式的打击音效:直接生成 16 位单声道 PCM,纯 Kotlin。
 *
 * 为什么不交给 [HeterodyneSynth]:判定音是"提示",不跟着音高走,也不该被琴的音量门限
 * 或音色影响;它必须每次都一样、够短、随叫随到。放在这里生成还有一个好处——能在 JVM 上
 * 直接断言时长、峰值、过零率,不用戴头显。
 *
 * 三种判定的听感是分开的,玩家不看面板也能听出刚才怎么样:
 *  - 完美:亮铃铛。1318/1975/2637/3951 Hz 几个不成整数倍的泛音叠出金属味,基音衰减最慢,
 *    起音只有 1 ms 出头,前面还压了一小段金属噪声,听起来"叮"得干脆;
 *  - 良好:更软更短的双音(880 + 1174.7 Hz,纯四度),起音慢到 6 ms,高次泛音很少,
 *    所以不抢耳,也不至于和完美音混在一起;
 *  - 失误:低频闷响(55 + 110 Hz)加一下极短的噪声,像手背碰到木箱;没有高频,所以不刺耳,
 *    短促地"咚"一下就让位给下一次判定。
 *
 * 另外还有两个不按判定走的声音:倒计时(3-2-1 的滴答和起跑的"走")和连击里程碑的上扬三音。
 *
 * 所有波形都走 [finish] 同一套收尾:去直流偏置 → 归一化到 [PEAK] → 首尾淡入淡出。
 * 归一化到 0.72 而不是满刻度,是因为它只是提示音,要压得住琴声又不能把琴盖过去;
 * 去直流是因为失误音的低频很重,有偏置会让扬声器多做一次冲程,听起来发闷;
 * 首尾淡入淡出是因为硬起硬落会在边界产生宽带"啪"的一声。
 */
object GameHitSound {
    /** 完美:铃铛余音要留够,否则连击听起来像断的。 */
    const val PERFECT_DURATION_SECONDS: Double = 0.45

    /** 良好:比完美短一档,音色也软,连击里不至于糊成一片。 */
    const val GOOD_DURATION_SECONDS: Double = 0.28

    /** 失误:闷响越短越好,不要拖在后面。 */
    const val MISS_DURATION_SECONDS: Double = 0.26

    /** 倒计时的一声(滴答和"走"共用长度)。 */
    const val COUNTDOWN_DURATION_SECONDS: Double = 0.10

    /** 连击里程碑:三个音要放得下,末尾还得有余音。 */
    const val MILESTONE_DURATION_SECONDS: Double = 0.55

    /** 归一化后的峰值(相对满刻度):比琴的满音量小一档,叠在琴声上不削波也不盖住琴。 */
    const val PEAK = 0.72f

    /** 淡入时长:1.5 ms,只压掉起音处的硬边,听感上还是"立刻响"。 */
    private const val FADE_IN_SECONDS = 0.0015

    /** 淡出时长:5 ms,足够把尾巴平滑地收到 0,又短到听不出"渐弱"。 */
    private const val FADE_OUT_SECONDS = 0.005

    // 噪声头用固定种子:同样的参数每次生成的波形必须完全一样,否则听感不稳定,测试也没法断言。
    private const val PERFECT_SEED = 0x5EED_131
    private const val GOOD_SEED = 0x600D_131
    private const val MISS_SEED = 0x0BAD_131
    private const val COUNTDOWN_SEED = 0xC0DE_131
    private const val MILESTONE_SEED = 0x9175_131

    /**
     * 生成一次判定音。[kind] 决定音色,[sampleRate] 要和播放端一致。
     * 纯函数:同样的参数每次返回完全相同的 PCM。
     */
    fun pcm(kind: HitSound, sampleRate: Int = 48_000): ShortArray {
        require(sampleRate > 0) { "sampleRate must be positive: $sampleRate" }
        val samples = DoubleArray(sampleCount(durationSeconds(kind), sampleRate))
        when (kind) {
            HitSound.PERFECT -> perfect(samples, sampleRate, Random(PERFECT_SEED))
            HitSound.GOOD -> good(samples, sampleRate, Random(GOOD_SEED))
            HitSound.MISS -> miss(samples, sampleRate, Random(MISS_SEED))
        }
        return finish(samples, sampleRate)
    }

    /**
     * 倒计时的一声。[go] = true 是起跑("走",更亮的双音),[go] = false 是 3-2-1 的滴答。
     * 滴答用 1.2 kHz 的单音、短衰减,数数时不能喧宾夺主;起跑音换成两个更高的音,
     * 一耳朵就能和前面三声区分开。
     */
    fun countdownPcm(go: Boolean, sampleRate: Int = 48_000): ShortArray {
        require(sampleRate > 0) { "sampleRate must be positive: $sampleRate" }
        val samples = DoubleArray(sampleCount(COUNTDOWN_DURATION_SECONDS, sampleRate))
        val random = Random(if (go) COUNTDOWN_SEED else COUNTDOWN_SEED + 1)
        if (go) {
            for (i in samples.indices) {
                val t = i.toDouble() / sampleRate
                val attack = 1.0 - exp(-t / 0.0012)
                val body = sin(2.0 * PI * 1975.5 * t) * exp(-t / 0.035) * 0.55 +
                    sin(2.0 * PI * 2637.0 * t) * exp(-t / 0.028) * 0.40
                val head = (random.nextDouble() * 2.0 - 1.0) * exp(-t / 0.0015) * 0.22
                samples[i] = attack * body + head
            }
        } else {
            for (i in samples.indices) {
                val t = i.toDouble() / sampleRate
                val attack = 1.0 - exp(-t / 0.0015)
                val body = sin(2.0 * PI * 1_200.0 * t) * exp(-t / 0.022)
                val head = (random.nextDouble() * 2.0 - 1.0) * exp(-t / 0.0015) * 0.18
                samples[i] = attack * body + head
            }
        }
        return finish(samples, sampleRate)
    }

    /**
     * 连击里程碑:三个音往上走(A5 → E6 → A6,每个音隔 115 ms 起音)。
     * 用音高变化提示"越来越顺",比同一条短音重复三遍更不像警报。
     * 每个音都带一点高八度和五度,和完美音是同一族音色,不会突然变调。
     */
    fun milestonePcm(sampleRate: Int = 48_000): ShortArray {
        require(sampleRate > 0) { "sampleRate must be positive: $sampleRate" }
        val samples = DoubleArray(sampleCount(MILESTONE_DURATION_SECONDS, sampleRate))
        val random = Random(MILESTONE_SEED)
        val notes = doubleArrayOf(880.0, 1318.5, 1760.0)
        val starts = doubleArrayOf(0.0, 0.115, 0.230)
        for (i in samples.indices) {
            val t = i.toDouble() / sampleRate
            var value = 0.0
            for (n in notes.indices) {
                val dt = t - starts[n]
                if (dt < 0.0) continue
                val attack = 1.0 - exp(-dt / 0.004)
                value += attack * (
                    sin(2.0 * PI * notes[n] * dt) * exp(-dt / 0.14) * 0.55 +
                        sin(2.0 * PI * notes[n] * 1.5 * dt) * exp(-dt / 0.09) * 0.25 +
                        sin(2.0 * PI * notes[n] * 2.0 * dt) * exp(-dt / 0.05) * 0.10
                    )
                // 每个音头上一点极短的火花,三个音的起音才分得开
                if (dt < 0.006) {
                    value += (random.nextDouble() * 2.0 - 1.0) * exp(-dt / 0.0015) * 0.08
                }
            }
            samples[i] = value
        }
        return finish(samples, sampleRate)
    }

    /** 每种声音的标称长度;三处生成都从这里取,免得时长常量散落在代码里。 */
    private fun durationSeconds(kind: HitSound): Double = when (kind) {
        HitSound.PERFECT -> PERFECT_DURATION_SECONDS
        HitSound.GOOD -> GOOD_DURATION_SECONDS
        HitSound.MISS -> MISS_DURATION_SECONDS
    }

    /** 采样数用四舍五入,避免 0.45 * 48000 这类浮点乘法差一个采样,测试好对。 */
    private fun sampleCount(seconds: Double, sampleRate: Int): Int =
        (seconds * sampleRate).roundToInt()

    /** 完美:亮铃铛。基音 1318.5 Hz,泛音故意选得不太整(1975.5 / 2637 / 3951),才有金属味。 */
    private fun perfect(samples: DoubleArray, sampleRate: Int, random: Random) {
        for (i in samples.indices) {
            val t = i.toDouble() / sampleRate
            val attack = 1.0 - exp(-t / 0.0012)
            val fundamental = sin(2.0 * PI * 1_318.5 * t) * exp(-t / 0.17)
            val fifth = sin(2.0 * PI * 1_975.5 * t) * exp(-t / 0.10)
            val octave = sin(2.0 * PI * 2_637.0 * t) * exp(-t / 0.065)
            val top = sin(2.0 * PI * 3_951.0 * t) * exp(-t / 0.040)
            // 金属"叮"的噪声头:只有 1 ms 出头,给起音一点颗粒感,不影响余音
            val spark = (random.nextDouble() * 2.0 - 1.0) * exp(-t / 0.0011)
            samples[i] = attack * (
                fundamental * 0.55 + fifth * 0.30 + octave * 0.20 + top * 0.08
                ) + spark * 0.30
        }
    }

    /** 良好:更软更短的双音。起音慢、泛音少,和完美音一软一亮就分开了。 */
    private fun good(samples: DoubleArray, sampleRate: Int, random: Random) {
        for (i in samples.indices) {
            val t = i.toDouble() / sampleRate
            val attack = 1.0 - exp(-t / 0.006)
            val body = sin(2.0 * PI * 880.0 * t) * exp(-t / 0.085) * 0.50 +
                sin(2.0 * PI * 1_174.7 * t) * exp(-t / 0.070) * 0.42
            val warmth = sin(2.0 * PI * 440.0 * t) * exp(-t / 0.10) * 0.12
            val head = (random.nextDouble() * 2.0 - 1.0) * exp(-t / 0.003) * 0.10
            samples[i] = attack * (body + warmth) + head
        }
    }

    /** 失误:低频闷响。55 + 110 Hz 两层,加一个很短的低噪声和一点点 182 Hz 的木箱感。 */
    private fun miss(samples: DoubleArray, sampleRate: Int, random: Random) {
        for (i in samples.indices) {
            val t = i.toDouble() / sampleRate
            val attack = 1.0 - exp(-t / 0.0035)
            val low = sin(2.0 * PI * 55.0 * t) * exp(-t / 0.115) * 0.55
            val body = sin(2.0 * PI * 110.0 * t) * exp(-t / 0.075) * 0.50
            val knock = sin(2.0 * PI * 182.0 * t) * exp(-t / 0.030) * 0.18
            // 噪声只留 2 ms:再长就变成"沙",失误音要闷不要刺
            val dust = (random.nextDouble() * 2.0 - 1.0) * exp(-t / 0.0018) * 0.22
            samples[i] = attack * (low + body + knock) + dust
        }
    }

    /**
     * 统一收尾:去直流 → 归一化到 [PEAK] → 首尾淡入淡出。
     * 三个生成函数只负责"形状",响度和边界都在这里一次性处理,免得各写一套。
     */
    private fun finish(samples: DoubleArray, sampleRate: Int): ShortArray {
        val count = samples.size
        if (count == 0) return ShortArray(0)

        // 先减掉均值:低频重的音(失误)如果带直流偏置,扬声器会多做一次冲程,听感发闷
        var mean = 0.0
        for (value in samples) mean += value
        mean /= count
        var peak = 0.0
        for (i in 0 until count) {
            val value = samples[i] - mean
            samples[i] = value
            if (abs(value) > peak) peak = abs(value)
        }

        val scale = if (peak > 1e-9) PEAK.toDouble() / peak else 0.0
        val fadeIn = (FADE_IN_SECONDS * sampleRate).roundToInt().coerceAtLeast(1)
        val fadeOut = (FADE_OUT_SECONDS * sampleRate).roundToInt().coerceAtLeast(1)
        val out = ShortArray(count)
        for (i in 0 until count) {
            // 第一个采样和最后一个采样都乘 0,保证起落都是静音,不会"啪"
            val fadeInFactor = (i.toDouble() / fadeIn).coerceAtMost(1.0)
            val fadeOutFactor = ((count - 1 - i).toDouble() / fadeOut).coerceAtMost(1.0)
            val fade = minOf(fadeInFactor, fadeOutFactor)
            out[i] = (samples[i] * scale * fade * Short.MAX_VALUE).roundToInt().toShort()
        }
        return out
    }
}
