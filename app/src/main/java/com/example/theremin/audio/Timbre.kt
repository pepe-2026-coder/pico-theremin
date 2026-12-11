package com.example.theremin.audio

import kotlin.math.exp
import kotlin.math.pow

/** 可选的音色。 */
enum class Timbre(val label: String) {
    /** 原来的特雷门琴音色:正弦波经 tanh 整形,只有奇次谐波。 */
    THEREMIN("特雷门琴"),

    /** 二胡:弓弦乐器,蛇皮琴筒让 1–3 kHz 的谐波很强,音色明亮、略带鼻音。 */
    ERHU("二胡"),

    /** 小提琴:弓弦乐器,琴箱在 300–500 Hz 和 2–3 kHz 有共鸣,音色温暖、歌唱性强。 */
    VIOLIN("小提琴"),

    /** 笛子:吹管乐器,基音为主,笛膜让 3 kHz 附近的高次谐波突出,带气息声。 */
    DIZI("笛子"),
    ;

    companion object {
        /**
         * 现在开放的音色。二胡、小提琴、笛子的演示曲还不准,先只开特雷门琴,
         * 免得它们的录音和曲子被听到;加回来只改这一行。
         */
        val enabled: List<Timbre> = listOf(THEREMIN)
    }
}

/**
 * 一种音色的参数(加法合成用)。
 *
 * @param maxHarmonics 最多叠加的谐波个数。
 * @param attackSeconds 起音时间常数(秒):从静音到正常音量。
 * @param releaseSeconds 收音时间常数(秒)。
 * @param vibratoRateHz 颤音频率(Hz)。
 * @param vibratoDepthCents 颤音深度(音分)。
 * @param vibratoDelaySeconds 起音后多久开始出现颤音(秒)。
 * @param noiseLevel 气息/弓噪声的相对音量。
 * @param noiseCenterHz 噪声带通的中心频率(Hz)。
 * @param onsetNoise 起音瞬间额外的噪声倍数(气息的"喷口"声)。
 * @param loudness 响度补偿。
 * @param spectrum 第 k 个谐波(频率 hz)的相对幅度。
 */
class TimbreProfile(
    val maxHarmonics: Int,
    val attackSeconds: Double,
    val releaseSeconds: Double,
    val vibratoRateHz: Double,
    val vibratoDepthCents: Double,
    val vibratoDelaySeconds: Double,
    val noiseLevel: Double,
    val noiseCenterHz: Double,
    val onsetNoise: Double,
    val loudness: Double,
    val spectrum: (harmonic: Int, hz: Double) -> Double,
)

object Timbres {
    private fun bump(hz: Double, center: Double, width: Double): Double =
        exp(-((hz - center) / width).pow(2))

    private val ERHU = TimbreProfile(
        maxHarmonics = 28,
        attackSeconds = 0.045,
        releaseSeconds = 0.09,
        vibratoRateHz = 5.8,
        vibratoDepthCents = 18.0,
        vibratoDelaySeconds = 0.18,
        noiseLevel = 0.02,
        noiseCenterHz = 2500.0,
        onsetNoise = 0.5,
        loudness = 1.0,
    ) { k, hz ->
        // 弓弦的谐波按 1/k 衰减;琴筒在 1.1 kHz、2.6 kHz、4.2 kHz 有共鸣峰
        val source = 1.0 / k
        val body = 0.30 + 1.0 * bump(hz, 1100.0, 500.0) + 1.5 * bump(hz, 2600.0, 700.0) +
            0.5 * bump(hz, 4200.0, 900.0)
        val rolloff = 1.0 / (1.0 + (hz / 6000.0).pow(2))
        source * body * rolloff
    }

    private val VIOLIN = TimbreProfile(
        maxHarmonics = 28,
        attackSeconds = 0.06,
        releaseSeconds = 0.10,
        vibratoRateHz = 6.2,
        vibratoDepthCents = 12.0,
        vibratoDelaySeconds = 0.20,
        noiseLevel = 0.012,
        noiseCenterHz = 3000.0,
        onsetNoise = 0.3,
        loudness = 1.0,
    ) { k, hz ->
        // 弓弦的谐波按 1/k 衰减;琴箱在 300 Hz、480 Hz 有共鸣,2.4–3.5 kHz 是"琴桥峰"
        val source = 1.0 / k
        val body = 0.35 + 0.9 * bump(hz, 300.0, 120.0) + 0.7 * bump(hz, 480.0, 150.0) +
            0.9 * bump(hz, 2400.0, 900.0) + 0.3 * bump(hz, 3500.0, 800.0)
        val rolloff = 1.0 / (1.0 + (hz / 4500.0).pow(2))
        source * body * rolloff
    }

    private val DIZI = TimbreProfile(
        maxHarmonics = 20,
        attackSeconds = 0.07,
        releaseSeconds = 0.12,
        vibratoRateHz = 5.2,
        vibratoDepthCents = 8.0,
        vibratoDelaySeconds = 0.25,
        noiseLevel = 0.05,
        noiseCenterHz = 3500.0,
        onsetNoise = 2.0,
        loudness = 1.0,
    ) { k, hz ->
        // 基音为主,二、三次谐波较弱;四次以上来自笛膜的振动,在 3.2 kHz 附近最强
        val base = when (k) {
            1 -> 1.0
            2 -> 0.32
            3 -> 0.20
            else -> 0.16 / k.toDouble().pow(0.5)
        }
        val membrane = if (k >= 4) 1.0 + 2.5 * bump(hz, 3200.0, 1500.0) else 1.0
        val rolloff = 1.0 / (1.0 + (hz / 6500.0).pow(2))
        base * membrane * rolloff
    }

    /** 特雷门琴音色不用加法合成(见 [TimbreVoice]),这里只给出起音、收音时间。 */
    private val THEREMIN = TimbreProfile(
        maxHarmonics = 1,
        attackSeconds = 0.005,
        releaseSeconds = 0.005,
        vibratoRateHz = 0.0,
        vibratoDepthCents = 0.0,
        vibratoDelaySeconds = 0.0,
        noiseLevel = 0.0,
        noiseCenterHz = 1000.0,
        onsetNoise = 0.0,
        loudness = 1.0,
    ) { _, _ -> 1.0 }

    fun profileOf(timbre: Timbre): TimbreProfile = when (timbre) {
        Timbre.THEREMIN -> THEREMIN
        Timbre.ERHU -> ERHU
        Timbre.VIOLIN -> VIOLIN
        Timbre.DIZI -> DIZI
    }
}
