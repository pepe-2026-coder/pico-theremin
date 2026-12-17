package com.example.theremin.engine

import android.content.Context
import com.example.theremin.audio.HeterodyneSynth
import com.example.theremin.audio.InstrumentLibrary
import com.example.theremin.audio.NoteNames
import com.example.theremin.audio.ScopeTrace
import com.example.theremin.audio.ThereminAudioOutput
import com.example.theremin.audio.ThereminCircuit

/**
 * 特雷门琴引擎:持有"电路"模型、合成器和音频输出,
 * 负责把两只手的位置(特雷门琴本地坐标)变成到两根天线的距离、声音参数和遥测数据。
 *
 * 距离取的是**手上离天线最近的部位**到天线的距离(而不是手掌中心),
 * 这样手基本不动、手指微调就能精确控制音高,和真实演奏一致。
 */
class ThereminEngine(context: Context) {
    val circuit = ThereminCircuit()
    val synth = HeterodyneSynth(circuit)

    /** 演奏面板上的音高轨迹 / 波形 / 音量,由每帧逻辑和音频线程写入。 */
    val scope = ScopeTrace()
    private val audio = ThereminAudioOutput(context, synth, scope)

    init {
        // 录音采样在后台加载,加载好之前先用合成音色
        InstrumentLibrary.loadAll(context) { bank -> synth.sampleBank = bank }
    }

    /** 右手(音高);null 表示不在场。 */
    var rightHand: HandSkeleton? = null
        private set

    /** 左手(音量);null 表示不在场。 */
    var leftHand: HandSkeleton? = null
        private set

    /** 右手到音高天线的最近距离(米)。 */
    var pitchDistanceM: Float = Float.POSITIVE_INFINITY
        private set

    /**
     * 音高吸附:打开后发声的音高吸到最近的十二平均律半音(标准音高)。
     * 测距、手部控制点、音域和音量手势都不变,只改"距离 → 发声频率"这一步(见 [PitchSnap])。
     */
    var pitchSnap: Boolean = false

    private val pitchSnapQuantizer = PitchSnap()
    private val assist = VolumeAssist()
    var autoVolume = false
        private set
    var assistReady = false
        private set
    var effectiveGain = 0.0
        private set

    /**
     * 这一帧实际**发出来**的差频(Hz)。吸附打开时它是吸附后的标准音;没有手或超出感应范围是 NaN。
     * 面板读数、示波器轨迹和游戏判定都认它,免得"看到的音名"和"听到的音"不是同一个。
     */
    var soundingBeatHz: Double = Double.NaN
        private set

    /** 这一帧实际发声用的距离(米):吸附打开时是最近标准音对应的距离,否则就是 [pitchDistanceM]。 */
    var soundingDistanceM: Float = Float.POSITIVE_INFINITY
        private set

    /**
     * 左手在音量环**上方**的高度(米)。音量环是水平的,音量只由手越过环面的高度决定;
     * 手不在环的正上方时这个值是无穷大,并且 [volumeActive] 为 false。
     */
    var volumeDistanceM: Float = Float.POSITIVE_INFINITY
        private set

    /** 左手是不是在音量环的正上方(只有这时音量环才起作用;在侧面不算,不发声)。 */
    var volumeActive: Boolean = false
        private set

    /**
     * 面板读数用的"右手在感应范围内"。
     *
     * 声音那边本来就有 15 cm 的渐变门限(见 [RANGE_MARGIN_M]),但面板的 `pitchInRange` 原来是硬阈值:
     * 手停在感应范围边界上时,每 100 ms 一帧的遥测会让音名和"静音"来回切、44sp 的大字一直闪。
     * 这里给它 3 cm 迟滞(进入看 far,退出看 far + 3 cm),只影响面板状态,不影响发声门限。
     */
    private var panelPitchInRange: Boolean = false

    /**
     * 游戏"简单演奏"的音高覆盖(Hz):非 null 时声音用它对应的音,而不是手到天线的距离。
     * 由 GameSystem 每帧写入;真实演奏 / 自由演奏时保持 null。
     */
    var pitchOverrideHz: Double? = null

    /**
     * 游戏"简单演奏"的手部区域门限(0..1):手不在琴正前方那块区域里时由 GameSystem 写 0,
     * 把发声门限关掉(音高覆盖值还留着,但不出声)。非 null 时乘在 [HeterodyneSynth.rangeGate] 上。
     */
    var pitchGateOverride: Double? = null

    /**
     * 乐器当前的宽度倍数(1 = 原始宽度,见 [ThereminLayout.MIN_STRETCH])。
     * 由每帧逻辑按当前正在演奏的那台琴设置;加宽之后天线的位置跟着往外,测距仍按真实米数算。
     */
    var stretch: Float = ThereminLayout.MIN_STRETCH

    /**
     * 音高控制方式(真实距离 / 桌面 X 轴 / 桌面 Y 轴),由每帧逻辑从会话状态同步。
     * 只改"量哪一段距离",手部控制点和天线的几何完全不变(见 [PitchControl])。
     */
    var pitchControlMode: PitchControlMode = PitchControlMode.DEFAULT

    /** 音高天线上离右手最近的点,也就是测距线的起点。 */
    var pitchContact: Vec3 = ThereminLayout.pitchRodTopAt(ThereminLayout.MIN_STRETCH)
        private set

    /** 右手上离音高天线最近的点(手部控制点)。 */
    var pitchHandPoint: Vec3? = null
        private set

    /**
     * 参与音高的那一段测距线的终点:手部控制点在测量轴上的投影。
     * 真实距离时它就是 [pitchHandPoint];轴模式下它和 [pitchHandPoint] 之间还有一条不参与音高的垂线。
     */
    var pitchFootPoint: Vec3? = null
        private set

    /** 这次测距是不是轴模式(画不画那条不参与音高的垂线)。 */
    var pitchHasPerpendicular: Boolean = false
        private set

    /** 音量环上离左手最近的点(画测距连线用)。 */
    var volumeContact: Vec3 = ThereminLayout.volumeLoopCenterAt(ThereminLayout.MIN_STRETCH)
        private set

    /** 左手上离音量环最近、并且落在环上方的点。 */
    var volumeHandPoint: Vec3? = null
        private set

    /**
     * 每帧调用:更新两只手(本地坐标)。传 null 表示这只手不在场。
     * 这个方法在渲染线程调用,只做很轻的计算。
     */
    fun updateHands(
        right: HandSkeleton?, left: HandSkeleton?,
        assistedGain: Double? = null, guideTarget: Int? = null,
    ) {
        // 看门狗时间戳:场景逻辑每帧都会调到这里,音频线程据此判断"是不是还在被驱动"
        synth.lastHandsUpdateNanos = System.nanoTime()
        rightHand = right
        leftHand = left

        // 加宽之后天线在更外面:测距用加宽后的真实位置,所以"距离 → 声音"不变,手可以站得更开。
        // 量哪一段距离由 [pitchControlMode] 决定(真实距离 / 只算桌面 X 轴 / 只算桌面 Y 轴)。
        val stretch = ThereminLayout.clampStretch(this.stretch)
        val measurement = PitchControl.measure(
            pitchControlMode,
            right,
            ThereminLayout.pitchRodBaseAt(stretch),
            ThereminLayout.pitchRodTopAt(stretch),
        )
        if (measurement != null) {
            pitchContact = measurement.contact
            pitchHandPoint = measurement.handPoint
            pitchFootPoint = measurement.foot
            pitchDistanceM = measurement.distanceM
            pitchHasPerpendicular = measurement.perpendicular
        } else {
            pitchHandPoint = null
            pitchFootPoint = null
            pitchDistanceM = Float.POSITIVE_INFINITY
            pitchHasPerpendicular = false
        }

        val loopCenter = ThereminLayout.volumeLoopCenterAt(stretch)
        val loopNormal = ThereminLayout.volumeLoopNormal
        val loopRadius = ThereminLayout.volumeLoopRadius
        // 音量只认"手在环的正上方":量的是手越过环面的高度。手在环的侧面时不算,直接静音。
        val volume = left?.closestAboveRing(
            loopCenter,
            loopNormal,
            loopRadius,
            ThereminLayout.VOLUME_APERTURE_MARGIN_M,
        )
        volumeActive = volume != null
        if (volume != null) {
            volumeContact = volume.first
            volumeHandPoint = volume.second
            volumeDistanceM = AntennaGeometry.heightAbovePlane(volume.second, loopCenter, loopNormal)
        } else {
            // 不在环上方:手部标记仍然指出离环最近的部位(方便看出手偏到哪了),但音量环不工作
            val nearest = left?.closestToRing(loopCenter, loopNormal, loopRadius)
            volumeContact = nearest?.first ?: loopCenter
            volumeHandPoint = nearest?.second
            volumeDistanceM = Float.POSITIVE_INFINITY
        }

        // 简单演奏:音高直接听覆盖值;音量仍然由左手在环上方的高度决定(游戏里音量也是演奏的一部分)
        val overrideHz = pitchOverrideHz
        // 手到天线这段距离本来对应的差频。吸附打开时,发声改用离它最近的标准音。
        val rawBeatHz = if (pitchDistanceM.isFinite()) circuit.beatHz(pitchDistanceM.toDouble()) else Double.NaN
        // 吸附只作用于自由演奏/真实演奏:游戏的简单演奏本来就用跑道上的标准音当音高,
        // 这时把量化器清掉,免得手回到自由演奏时还留着上一段的滞回。
        val snappedDistance: Double? = if (pitchSnap && overrideHz == null) {
            val range = circuit.midiRange()
            snappedSoundingDistance(pitchSnapQuantizer, circuit, pitchDistanceM, range.first, range.last, guideTarget)
        } else {
            pitchSnapQuantizer.reset()
            null
        }
        soundingBeatHz = overrideHz ?: snappedDistance?.let { circuit.beatHz(it) } ?: rawBeatHz
        val soundingDistance = when {
            overrideHz != null -> circuit.distanceForBeatHz(overrideHz)
            snappedDistance != null -> snappedDistance
            else -> pitchDistanceM.toDouble()
        }
        soundingDistanceM = soundingDistance.toFloat()
        synth.targetPitchDistanceM = soundingDistance
        // 手不在场,或离音高天线超过感应范围:渐变到静音,不会一直响最低音。
        // 吸附会把发声距离拉回音域内,所以门限必须看**手的真实距离**(简单演奏看覆盖值那段距离),
        // 否则手离开感应范围后还会被吸附成最低音一直响。
        val gateDistance = if (overrideHz != null) soundingDistance else pitchDistanceM.toDouble()
        val far = circuit.pitchFarM
        val baseGate = when {
            right == null -> 0.0
            gateDistance <= far -> 1.0
            gateDistance >= far + RANGE_MARGIN_M -> 0.0
            else -> 1.0 - (gateDistance - far) / RANGE_MARGIN_M
        }
        // 游戏简单演奏:手不在琴正前方那块区域里时也静音(音高覆盖值会留着,免得手一抖就换音)
        synth.rangeGate = baseGate * (pitchGateOverride?.coerceIn(0.0, 1.0) ?: 1.0)

        // 保留左手真实测距。辅助只改变发声和音量显示，绝不构造虚拟手。
        autoVolume = assistedGain != null
        assistReady = assist.active(right?.palm?.y, autoVolume && synth.rangeGate >= 1.0, synth.muted)
        effectiveGain = when {
            assistedGain != null -> if (assistReady) assistedGain.coerceIn(0.0, 1.0) else 0.0
            volumeActive -> circuit.volumeGain(volumeDistanceM.toDouble())
            else -> 0.0
        }
        synth.targetVolumeDistanceM = if (autoVolume) circuit.distanceForVolumeGain(effectiveGain)
            else volumeDistanceM.toDouble()
        val gateOpen = if (autoVolume) effectiveGain > 0.0 else volumeActive
        synth.volumeGate = if (gateOpen) 1.0 else 0.0

        // 面板状态:带 3 cm 迟滞,手停在感应范围边界上时音名不会一帧真一帧假
        val pitchFar = circuit.pitchFarM
        panelPitchInRange = when {
            right == null -> false
            pitchDistanceM <= pitchFar -> true
            panelPitchInRange -> pitchDistanceM <= pitchFar + PANEL_RANGE_HYSTERESIS_M
            else -> false
        }
    }

    /** 开启或停止发声。停止时音频线程会退出并释放 AudioTrack。 */
    fun setSounding(active: Boolean) {
        if (active) audio.start() else audio.stop()
    }

    fun release() {
        audio.stop()
    }

    private companion object {
        /** 超出最远端多少米后完全静音。 */
        const val RANGE_MARGIN_M = 0.15f

        /** 面板"在感应范围内"的迟滞(米):越过 far 再多 3 cm 才算离开,防止边界闪烁。 */
        const val PANEL_RANGE_HYSTERESIS_M = 0.03f
    }

    /** 面板显示用的遥测数据。 */
    fun telemetry(): Telemetry {
        val pitch = pitchDistanceM.toDouble()
        val volume = volumeDistanceM.toDouble()
        // 打开吸附时,面板上的差频和音名要显示**真正发出来**的那个标准音,
        // 不能还是手的位置对应的连续音 —— 否则看到的音名和听到的音对不上。
        val beat = if (soundingBeatHz.isFinite()) soundingBeatHz else circuit.beatHz(pitch)
        return Telemetry(
            fixedOscillatorHz = circuit.fixedOscillatorHz,
            variableOscillatorHz = circuit.fixedOscillatorHz - beat,
            beatHz = beat,
            note = if (beat > 20.0) NoteNames.nearest(beat) else null,
            pitchCapacitancePF = circuit.pitchCapacitanceF(pitch) * 1e12,
            volumeCapacitancePF = circuit.volumeCapacitanceF(volume) * 1e12,
            // 手不在环上方时音量环不工作:面板上按 0 显示,不要拿"离得很远 = 满音量"误导人
            volumeGain = effectiveGain,
            autoVolume = autoVolume,
            pitchDistanceM = pitchDistanceM,
            volumeDistanceM = volumeDistanceM,
            pitchHandPresent = rightHand != null,
            volumeHandPresent = leftHand != null,
            pitchInRange = panelPitchInRange,
            volumeInRange = if (autoVolume) assistReady else volumeActive,
        )
    }
}

data class Telemetry(
    val fixedOscillatorHz: Double,
    val variableOscillatorHz: Double,
    val beatHz: Double,
    val note: NoteNames.Note?,
    val pitchCapacitancePF: Double,
    val volumeCapacitancePF: Double,
    val volumeGain: Double,
    val pitchDistanceM: Float,
    val volumeDistanceM: Float,
    /** 右手是否在场。手不在时距离是感应范围的上限,面板不该把它当成一次真实读数。 */
    val pitchHandPresent: Boolean = false,
    /** 左手是否在场。 */
    val volumeHandPresent: Boolean = false,
    /** 右手是否在音高天线的感应范围内(决定此刻是否真的在发声)。 */
    val pitchInRange: Boolean = false,
    /** 手动时左手在环正上方，单手辅助时右手已抬到发声区域。 */
    val volumeInRange: Boolean = false,
    val autoVolume: Boolean = false,
)
