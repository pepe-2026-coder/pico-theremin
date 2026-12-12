package com.example.theremin.audio

/**
 * 演奏时正前方那块面板的数据:最近几秒的音高轨迹、音量,和一小段波形。
 *
 * 写入方有两个线程:渲染线程每帧写一个音高/音量采样([pushPitch]),音频线程每块写一次波形([pushWave]);
 * 读取方是面板线程,先 [snapshot] 拷一份再画,不在锁里做绘制。
 *
 * 纯 Kotlin,不依赖 Android:顺序、环绕、静音都能在 JVM 上测。
 */
class ScopeTrace(
    val tracePoints: Int = TRACE_POINTS,
    val wavePoints: Int = WAVE_POINTS,
) {
    private val pitch = FloatArray(tracePoints) { Float.NaN }
    private val gain = FloatArray(tracePoints)
    private var traceHead = 0
    private var traceCount = 0

    private val wave = FloatArray(wavePoints)
    private var waveHead = 0
    private var waveCount = 0

    /**
     * 每帧调用一次。[midi] 是浮点音高(53.25 = F3 高 25 音分),静音时传 [Float.NaN]。
     * 传 NaN 而不是 0,是因为 0 号音(C-1)是合法音高,面板要靠 NaN 断开轨迹。
     */
    @Synchronized
    fun pushPitch(midi: Float, gain: Float) {
        pitch[traceHead] = midi
        this.gain[traceHead] = gain.coerceIn(0f, 1f)
        traceHead = (traceHead + 1) % tracePoints
        if (traceCount < tracePoints) traceCount++
    }

    /** 音频线程每块调用一次,写最近一块 PCM(-1..1 的短整数)。 */
    @Synchronized
    fun pushWave(pcm: ShortArray, count: Int) {
        val n = count.coerceAtMost(pcm.size)
        if (n <= 0) return
        for (i in 0 until n) {
            wave[waveHead] = pcm[i] / 32768f
            waveHead = (waveHead + 1) % wavePoints
            if (waveCount < wavePoints) waveCount++
        }
    }

    /** 拷贝一份按时间排好序的快照(最老的在前面),给面板线程画。 */
    fun snapshot(): Snapshot {
        val pitchOut = FloatArray(tracePoints)
        val gainOut = FloatArray(tracePoints)
        val waveOut = FloatArray(wavePoints)
        var count = 0
        var waveN = 0
        synchronized(this) {
            count = traceCount
            val start = (traceHead - count + tracePoints) % tracePoints
            for (i in 0 until count) {
                val j = (start + i) % tracePoints
                pitchOut[i] = pitch[j]
                gainOut[i] = gain[j]
            }
            waveN = waveCount
            val waveStart = (waveHead - waveN + wavePoints) % wavePoints
            for (i in 0 until waveN) {
                waveOut[i] = wave[(waveStart + i) % wavePoints]
            }
        }
        var lastPitch = Float.NaN
        for (i in count - 1 downTo 0) {
            if (!pitchOut[i].isNaN()) {
                lastPitch = pitchOut[i]
                break
            }
        }
        val lastGain = if (count == 0) 0f else gainOut[count - 1]
        // 最新一帧的音高(可能就是 NaN)。面板判断"此刻是否在发声"必须看它:
        // lastPitch 会往回找到几秒前的音,手拿开后它仍然是非 NaN。
        val newestPitch = if (count == 0) Float.NaN else pitchOut[count - 1]
        return Snapshot(pitchOut, gainOut, count, waveOut, waveN, lastPitch, lastGain, newestPitch)
    }

    /** 一份可以直接交给绘制代码的拷贝,数组长度固定为 [tracePoints] / [wavePoints]。 */
    class Snapshot(
        /** 音高轨迹(浮点 MIDI 音符号),`count` 之前的才是有效数据,NaN 表示这段时间没出声。 */
        val pitch: FloatArray,
        /** 与 [pitch] 一一对应的音量增益(0..1)。 */
        val volume: FloatArray,
        val count: Int,
        /** 最近的波形(-1..1),`waveCount` 之前的才是有效数据。 */
        val wave: FloatArray,
        val waveCount: Int,
        /** 最近一个有效音高;一直没出声时是 NaN。轨迹末端那个圆点用它。 */
        val lastPitchMidi: Float,
        /** 最新的音量增益(0..1)。 */
        val lastGain: Float,
        /**
         * 最新一帧的音高(浮点 MIDI),手此刻不在感应范围时是 NaN。
         * 面板右上角的大音名/频率用这个:手一离开就立刻回到"待命",不再显示几秒前的旧读数。
         */
        val newestPitchMidi: Float,
    )

    companion object {
        /** 5 秒左右(按 72 Hz 的帧率)。 */
        const val TRACE_POINTS = 360

        /** 波形只画最近这么多采样,够看出一两个周期。 */
        const val WAVE_POINTS = 512
    }
}
