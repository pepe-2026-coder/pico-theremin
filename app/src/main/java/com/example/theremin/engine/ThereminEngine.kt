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

    /** 左手到音量天线的最近距离(米)。 */
    var volumeDistanceM: Float = Float.POSITIVE_INFINITY
        private set

    /** 音高天线上离右手最近的点。 */
    var pitchContact: Vec3 = ThereminLayout.pitchRodTop
        private set

    /** 右手上离音高天线最近的点。 */
    var pitchHandPoint: Vec3? = null
        private set

    /** 音量天线上离左手最近的点。 */
    var volumeContact: Vec3 = ThereminLayout.volumeLoopCenter
        private set

    /** 左手上离音量天线最近的点。 */
    var volumeHandPoint: Vec3? = null
        private set

    /**
     * 每帧调用:更新两只手(本地坐标)。传 null 表示这只手不在场。
     * 这个方法在渲染线程调用,只做很轻的计算。
     */
    fun updateHands(right: HandSkeleton?, left: HandSkeleton?) {
        rightHand = right
        leftHand = left

        val pitch = right?.closestToSegment(ThereminLayout.pitchRodBase, ThereminLayout.pitchRodTop)
        if (pitch != null) {
            pitchContact = pitch.first
            pitchHandPoint = pitch.second
            pitchDistanceM = AntennaGeometry.distance(pitch.first, pitch.second)
        } else {
            pitchHandPoint = null
            pitchDistanceM = Float.POSITIVE_INFINITY
        }

        val volume = left?.closestToRing(
            ThereminLayout.volumeLoopCenter,
            ThereminLayout.volumeLoopNormal,
            ThereminLayout.volumeLoopRadius,
        )
        if (volume != null) {
            volumeContact = volume.first
            volumeHandPoint = volume.second
            volumeDistanceM = AntennaGeometry.distance(volume.first, volume.second)
        } else {
            volumeHandPoint = null
            volumeDistanceM = Float.POSITIVE_INFINITY
        }

        synth.targetPitchDistanceM = pitchDistanceM.toDouble()
        synth.targetVolumeDistanceM = volumeDistanceM.toDouble()
        // 手不在场,或离音高天线超过感应范围:渐变到静音,不会一直响最低音
        val far = circuit.pitchFarM
        synth.rangeGate = when {
            right == null -> 0.0
            pitchDistanceM <= far -> 1.0
            pitchDistanceM >= far + RANGE_MARGIN_M -> 0.0
            else -> 1.0 - (pitchDistanceM - far) / RANGE_MARGIN_M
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
    }

    /** 面板显示用的遥测数据。 */
    fun telemetry(): Telemetry {
        val pitch = pitchDistanceM.toDouble()
        val volume = volumeDistanceM.toDouble()
        val beat = circuit.beatHz(pitch)
        return Telemetry(
            fixedOscillatorHz = circuit.fixedOscillatorHz,
            variableOscillatorHz = circuit.variableOscillatorHzAt(pitch),
            beatHz = beat,
            note = if (beat > 20.0) NoteNames.nearest(beat) else null,
            pitchCapacitancePF = circuit.pitchCapacitanceF(pitch) * 1e12,
            volumeCapacitancePF = circuit.volumeCapacitanceF(volume) * 1e12,
            volumeGain = circuit.volumeGain(volume),
            pitchDistanceM = pitchDistanceM,
            volumeDistanceM = volumeDistanceM,
            pitchHandPresent = rightHand != null,
            volumeHandPresent = leftHand != null,
            pitchInRange = rightHand != null && pitch <= circuit.pitchFarM,
            volumeInRange = leftHand != null && volume <= circuit.volumeFarM,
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
    /** 左手是否在音量天线的感应范围内。 */
    val volumeInRange: Boolean = false,
)
