package com.example.theremin.audio

import kotlin.math.exp

/**
 * 差拍合成器:把"手到两根天线的距离"实时变成 PCM 波形。纯 Kotlin,不依赖 Android。
 *
 * 每一帧做的事:
 *  1. 对两个距离做十几毫秒的一阶平滑(手部追踪有抖动,平滑后听感更稳);
 *  2. 用 [ThereminCircuit] 算出差频(音高)和音量增益;
 *  3. 手离开感应范围时按 [rangeGate] 淡出静音,重新进入时直接对齐到当前距离(没有滑音);
 *  4. 把音高、音量、门限交给 [TimbreVoice] 生成波形(特雷门琴、二胡、小提琴、笛子)。
 *
 * 外部线程只写目标参数,渲染线程只读,两边不加锁。
 */
class HeterodyneSynth(
    val circuit: ThereminCircuit,
    val sampleRate: Int = 48_000,
) {
    /** 右手到音高天线的距离(米)。 */
    @Volatile
    var targetPitchDistanceM: Double = Double.POSITIVE_INFINITY

    /** 左手到音量天线的距离(米)。 */
    @Volatile
    var targetVolumeDistanceM: Double = Double.POSITIVE_INFINITY

    /** 总音量(0..1)。 */
    @Volatile
    var masterGain: Double = DEFAULT_MASTER_GAIN

    @Volatile
    var muted: Boolean = false

    /**
     * 音高感应范围的门限(0..1):手在范围内为 1,离开范围后渐变到 0(静音)。
     * 从静音回来时,距离直接对齐到目标值,所以重新进入范围时没有滑音。
     */
    @Volatile
    var rangeGate: Double = 1.0

    /**
     * 音量门限(0..1):左手在音量环正上方时为 1;不在环上方(在侧面)或没有左手时为 0,直接静音。
     * 和 [rangeGate] 一样做几毫秒的淡入淡出,避免突然出声或静音时的爆音。
     */
    @Volatile
    var volumeGate: Double = 1.0

    /**
     * 最近一次由场景逻辑写入手部位置的时间(纳秒)。
     *
     * 音频线程用它做看门狗:Stage 关闭 / 窗口不可见时每帧逻辑会停,但音频线程还在跑。
     * 没有这个兜底,合成器会一直保持最后一次的 gate —— 听起来就是"没人碰,一个音一直在响"。
     * 超过 [STALE_TIMEOUT_NANOS] 没更新就当作没人演奏,把两个门限都拉到 0。
     */
    @Volatile
    var lastHandsUpdateNanos: Long = 0L

    /** 手部距离的一阶平滑时间常数(秒)。手部追踪有抖动,取 15 ms。 */
    @Volatile
    var smoothingSeconds: Double = DEFAULT_SMOOTHING_SECONDS
        set(value) {
            field = value.coerceIn(0.001, 0.2)
            smoothingCoefficient = 1.0 - exp(-1.0 / (field * sampleRate))
        }

    private val voice = TimbreVoice(sampleRate)

    /** 录音采样库:加载完成后由外部线程写入。 */
    var sampleBank: Map<Timbre, InstrumentSamples>
        get() = voice.sampleBank
        set(value) {
            voice.sampleBank = value
        }

    /** 音色:特雷门琴、二胡、小提琴、笛子。 */
    var timbre: Timbre
        get() = voice.timbre
        set(value) {
            voice.timbre = value
        }

    /** 明亮度。特雷门琴:整形强度;其他音色:高次谐波的增减。 */
    var brightness: Double
        get() = voice.brightness
        set(value) {
            voice.brightness = value
        }

    private var smoothingCoefficient = 1.0 - exp(-1.0 / (DEFAULT_SMOOTHING_SECONDS * sampleRate))
    private val gateCoefficient = 1.0 - exp(-1.0 / (GATE_SMOOTHING_SECONDS * sampleRate))

    private var pitchM = 0.0
    private var volumeM = 0.0
    private var primed = false
    private var lastGate = 0.0
    private var lastVolumeGate = 1.0
    private var gateSmoothed = 0.0
    private var volumeGateSmoothed = 0.0

    /**
     * 渲染 [count] 帧 16 位单声道 PCM。
     * 这个方法只在音频线程里调用;同一实例不要并发调用。
     */
    fun render(out: ShortArray, offset: Int = 0, count: Int = out.size - offset) {
        val targetPitch = sanitize(targetPitchDistanceM)
        val targetVolume = sanitize(targetVolumeDistanceM)
        // 看门狗:场景逻辑超过 0.5 秒没写手部位置(Stage 关闭、窗口不可见、进程被挂起),
        // 就当作没人演奏 —— 否则最后一个音的 gate 会一直保持,听起来是一个音一直响。
        val lastUpdate = lastHandsUpdateNanos
        val stale = lastUpdate != 0L && System.nanoTime() - lastUpdate > STALE_TIMEOUT_NANOS
        val gate = if (stale) 0.0 else rangeGate.coerceIn(0.0, 1.0)
        val volumeGate = if (stale) 0.0 else volumeGate.coerceIn(0.0, 1.0)
        if (!primed || lastGate <= 0.0 || lastVolumeGate <= 0.0) {
            // 上一帧是静音(或第一次渲染):距离直接对齐到目标,重新进入范围时没有滑音
            pitchM = targetPitch
            volumeM = targetVolume
            primed = true
            if (lastGate <= 0.0) gateSmoothed = 0.0
            if (lastVolumeGate <= 0.0) volumeGateSmoothed = 0.0
        }
        lastGate = gate
        lastVolumeGate = volumeGate
        val k = smoothingCoefficient
        val gain = if (muted) 0.0 else masterGain.coerceIn(0.0, 1.0)

        var i = 0
        while (i < count) {
            val n = minOf(CONTROL_BLOCK, count - i)
            // 距离和门限逐采样平滑,每 32 个采样把音高和音量交给音色合成器
            for (j in 0 until n) {
                pitchM += k * (targetPitch - pitchM)
                volumeM += k * (targetVolume - volumeM)
                gateSmoothed += gateCoefficient * (gate - gateSmoothed)
                volumeGateSmoothed += gateCoefficient * (volumeGate - volumeGateSmoothed)
            }
            val beat = circuit.beatHz(pitchM)
            val audible = ((beat - SILENCE_BELOW_HZ) / (SILENCE_ABOVE_HZ - SILENCE_BELOW_HZ)).coerceIn(0.0, 1.0)
            val level = gain * circuit.volumeGain(volumeM) * audible * volumeGateSmoothed
            voice.render(out, offset + i, n, beat, level, gateSmoothed)
            i += n
        }
    }

    private fun sanitize(distanceM: Double): Double = when {
        distanceM.isNaN() -> MAX_TRACKED_DISTANCE_M
        distanceM > MAX_TRACKED_DISTANCE_M -> MAX_TRACKED_DISTANCE_M
        distanceM < 0.0 -> 0.0
        else -> distanceM
    }

    companion object {
        const val DEFAULT_BRIGHTNESS = 1.2
        const val MAX_BRIGHTNESS = 4.0
        const val DEFAULT_MASTER_GAIN = 0.8

        /** 手部距离的一阶平滑时间常数(秒)。 */
        const val DEFAULT_SMOOTHING_SECONDS = 0.015

        /** 感应范围门限的淡入淡出时间常数(秒),避免突然出声或静音时的爆音。 */
        const val GATE_SMOOTHING_SECONDS = 0.005

        /** 差频低于这个值时完全静音(Hz),避免次声和直流"噗"声。 */
        const val SILENCE_BELOW_HZ = 15.0

        /** 差频高于这个值时完全发声(Hz)。 */
        const val SILENCE_ABOVE_HZ = 40.0

        /** 追踪距离的上限(米),超过视为"手不在场"。 */
        const val MAX_TRACKED_DISTANCE_M = 10.0

        private const val CONTROL_BLOCK = 32

        /** 手部位置超过这么久没更新,就认为场景已经不在驱动,自动静音(见 [lastHandsUpdateNanos])。 */
        private const val STALE_TIMEOUT_NANOS = 500_000_000L
    }
}
