package com.example.theremin.audio

import kotlin.math.pow
import kotlin.math.sqrt

/**
 * 特雷门琴"电路"的物理仿真。纯 Kotlin,不依赖 Android,可以直接在 JVM 上做单元测试。
 *
 * 真实特雷门琴的原理是外差(差拍):
 *  - 两根金属天线各是一个电容的一半,演奏者的手是另一半(手通过人体对地形成电容)。
 *  - 音高天线接在可变振荡器的 LC 谐振回路上。手靠近 → 天线对地电容增大 → 可变振荡器频率 f2 下降;
 *    固定振荡器 f1 不变,两者在混频器里相乘,滤掉和频后剩下差频 |f1 - f2|,就是听到的音高。
 *  - 音量天线接在音量振荡器的谐振回路上。手靠近 → 电容增大 → 振荡幅度下降 → 压控放大器增益变小。
 *  - 混频器并不理想,输出的差频还要经过波形整形,才有了特雷门琴特有的略带鼻音的音色。
 *
 * 这里只做"集总参数"近似:手到天线的耦合度随距离按 1/(d + s) 衰减。
 * s = [softeningM] 对应真实电路里串联在线性化线圈的"音场线性化":s = 0 时最接近最简单的电路,
 * 音高随距离变化非常不均匀(靠近天线时极敏感);s 越大越接近线性,越好弹。默认 s = 0。
 *
 * 音域由两个电容决定:
 *  - 天线自身的基础电容([baseCapacitanceF]):手不在场时天线对周围环境的电容,决定**最低音** [lowBeatHz];
 *  - 手贴到天线时带来的附加电容([pitchAntennaCapacitanceF]):决定**最高音** [topBeatHz]。
 */
class ThereminCircuit(
    /** 固定振荡器频率(Hz)。真实特雷门琴的两个振荡器都在 500 kHz 以下,以减少无线电干扰。 */
    val fixedOscillatorHz: Double = FIXED_OSCILLATOR_HZ,
    /** 可变振荡器谐振回路的固有电容(F)。天线电容并联在它上面。 */
    val tankCapacitanceF: Double = TANK_CAPACITANCE_F,
) {
    /** 手离开到音高天线最远端时的差频(Hz):音域的**最低音**。 */
    var lowBeatHz: Double = DEFAULT_LOW_BEAT_HZ
        set(value) {
            field = value.coerceIn(MIN_BEAT_HZ, MAX_LOW_BEAT_HZ)
        }

    /** 手贴到音高天线时的差频(Hz):音域的**最高音**。 */
    var topBeatHz: Double = DEFAULT_TOP_BEAT_HZ
        set(value) {
            field = value.coerceIn(MIN_TOP_BEAT_HZ, MAX_BEAT_HZ)
        }

    /** 音场线性化:耦合度随距离衰减的软化距离(米)。0 = 最接近真实电路,也最难弹。 */
    var softeningM: Double = DEFAULT_SOFTENING_M
        set(value) {
            field = value.coerceIn(0.0, MAX_SOFTENING_M)
        }

    /** 手离音高天线这么近时到达最高音(米)。 */
    var pitchNearM: Double = PITCH_NEAR_M

    /** 手离音高天线这么远时到达最低音(米)。再远就出了感应范围,静音。 */
    var pitchFarM: Double = PITCH_FAR_M

    /** 手离音量天线这么近时完全静音(米)。 */
    var volumeNearM: Double = VOLUME_NEAR_M

    /** 手离音量天线这么远时达到满音量(米)。 */
    var volumeFarM: Double = VOLUME_FAR_M

    /**
     * 归一化的耦合度:手在 [nearM] 处为 1,在 [farM] 处为 0,中间按 1/(d + s) 衰减。
     * 超出范围的距离被钳位。
     */
    fun coupling(distanceM: Double, nearM: Double, farM: Double): Double {
        val d = distanceM.coerceIn(nearM, farM)
        val shape = 1.0 / (d + softeningM) - 1.0 / (farM + softeningM)
        val norm = 1.0 / (nearM + softeningM) - 1.0 / (farM + softeningM)
        return shape / norm
    }

    /** 手离音高天线 [distanceM] 米时,手给谐振回路增加的电容量(F)。 */
    fun pitchCapacitanceF(distanceM: Double): Double =
        pitchAntennaCapacitanceF * coupling(distanceM, pitchNearM, pitchFarM)

    /** 天线自身的基础电容(F):手不在场时天线对周围环境的电容,决定最低音。 */
    val baseCapacitanceF: Double
        get() = tankCapacitanceF * ((fixedOscillatorHz / (fixedOscillatorHz - lowBeatHz)).pow(2) - 1.0)

    /**
     * 手贴到音高天线时,手给回路增加的电容量(F)。
     * 由 [topBeatHz] 反推:基础电容加上这个值时,可变振荡器恰好比固定振荡器低 [topBeatHz]。
     */
    val pitchAntennaCapacitanceF: Double
        get() = (tankCapacitanceF * ((fixedOscillatorHz / (fixedOscillatorHz - topBeatHz)).pow(2) - 1.0) -
            baseCapacitanceF).coerceAtLeast(1e-15)

    /** 可变振荡器频率(Hz)。回路电容 = 固有电容 + 天线基础电容 + 手带来的电容。 */
    fun variableOscillatorHz(pitchCapacitanceF: Double): Double =
        fixedOscillatorHz / sqrt(1.0 + (baseCapacitanceF + pitchCapacitanceF) / tankCapacitanceF)

    /** 手离音高天线 [distanceM] 米时的可变振荡器频率(Hz)。 */
    fun variableOscillatorHzAt(distanceM: Double): Double =
        variableOscillatorHz(pitchCapacitanceF(distanceM))

    /** 混频器输出的差频(Hz),就是听到的音高。 */
    fun beatHz(distanceM: Double): Double =
        fixedOscillatorHz - variableOscillatorHzAt(distanceM)

    /** 手离音量天线 [distanceM] 米时,天线给音量振荡器回路增加的电容量(F)。 */
    fun volumeCapacitanceF(distanceM: Double): Double =
        VOLUME_ANTENNA_CAPACITANCE_F * coupling(distanceM, volumeNearM, volumeFarM)

    /** 音量振荡器的相对幅度(0..1):天线电容越大,振荡幅度越小。 */
    fun volumeOscillatorAmplitude(distanceM: Double): Double =
        1.0 - coupling(distanceM, volumeNearM, volumeFarM)

    /** 压控放大器的增益(0..1)。手贴近音量天线为 0,远离到 [volumeFarM] 为 1。 */
    fun volumeGain(distanceM: Double): Double =
        volumeOscillatorAmplitude(distanceM).pow(VOLUME_CURVE)

    /**
     * 反解:要得到 [gain] 的音量增益,手需要离音量天线多远(米)。
     * 增益为 0 返回最近端,为 1 返回最远端。
     */
    fun distanceForVolumeGain(gain: Double): Double {
        val target = gain.coerceIn(0.0, 1.0)
        if (target <= 0.0) return volumeNearM
        if (target >= 1.0) return volumeFarM
        // gain = (1 - 耦合度)^VOLUME_CURVE,耦合度 = (1/(d+s) - 1/(远+s)) / (1/(近+s) - 1/(远+s))
        val coupling = 1.0 - target.pow(1.0 / VOLUME_CURVE)
        val norm = 1.0 / (volumeNearM + softeningM) - 1.0 / (volumeFarM + softeningM)
        val distance = 1.0 / (coupling * norm + 1.0 / (volumeFarM + softeningM)) - softeningM
        return distance.coerceIn(volumeNearM, volumeFarM)
    }

    /**
     * 反解:要得到 [beatHz] 的差频,手需要离音高天线多远(米)。
     * 低于最低音返回最远端,高于最高音返回最近端。
     */
    fun distanceForBeatHz(beatHz: Double): Double {
        if (beatHz <= lowBeatHz) return pitchFarM
        if (beatHz >= topBeatHz) return pitchNearM
        var lo = pitchNearM
        var hi = pitchFarM
        repeat(60) {
            val mid = 0.5 * (lo + hi)
            if (this.beatHz(mid) > beatHz) lo = mid else hi = mid
        }
        return 0.5 * (lo + hi)
    }

    companion object {
        const val FIXED_OSCILLATOR_HZ = 480_000.0
        const val TANK_CAPACITANCE_F = 500e-12
        const val VOLUME_ANTENNA_CAPACITANCE_F = 2.0e-12

        /** 默认音域 C2 – C6。 */
        const val DEFAULT_LOW_BEAT_HZ = 65.4064
        const val DEFAULT_TOP_BEAT_HZ = 1046.5023

        const val MIN_BEAT_HZ = 20.0
        const val MAX_LOW_BEAT_HZ = 1100.0
        const val MIN_TOP_BEAT_HZ = 100.0
        const val MAX_BEAT_HZ = 4000.0

        /** 默认不做线性化(0):音高随距离的分布最接近真实电路,靠近天线时最敏感。 */
        const val DEFAULT_SOFTENING_M = 0.0
        const val MAX_SOFTENING_M = 0.20

        const val PITCH_NEAR_M = 0.03
        const val PITCH_FAR_M = 0.60
        const val VOLUME_NEAR_M = 0.02
        const val VOLUME_FAR_M = 0.30

        /** 增益曲线指数:让中距离的音量变化更均匀。 */
        const val VOLUME_CURVE = 2.0
    }
}
