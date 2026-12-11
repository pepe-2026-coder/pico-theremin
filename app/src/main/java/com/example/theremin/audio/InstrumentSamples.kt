package com.example.theremin.audio

import kotlin.math.log2
import kotlin.math.sqrt

/**
 * 一个采样音区:某个音高的一段录音,带循环点。
 *
 * @param midi 录音的音高(MIDI 音符号)。
 * @param baseHz 录音的实际基频(Hz)。播放速率 = 目标频率 / baseHz。
 * @param data 单声道采样,-1..1。
 * @param loopStart 循环起点(采样下标)。
 * @param loopEnd 循环终点(采样下标,不含)。播放到它时跳回 [loopStart]。
 */
class SampleZone(
    val midi: Int,
    val baseHz: Double,
    val data: FloatArray,
    val loopStart: Int,
    val loopEnd: Int,
) {
    init {
        require(data.isNotEmpty()) { "empty sample" }
        require(loopStart in 0 until loopEnd && loopEnd <= data.size) {
            "bad loop points $loopStart..$loopEnd for ${data.size} samples"
        }
    }
}

/**
 * 一种乐器的全部采样音区,按音高从低到高排列。
 *
 * 播放时按目标频率选相邻的两个音区,在交界处线性过渡,每个音区各自变速读取并循环,
 * 这样音高随手连续变化时,音色始终来自真实的录音。
 * 同一个实例只在音频线程里使用。
 */
class InstrumentSamples(zones: List<SampleZone>) {
    val zones: List<SampleZone> = zones.sortedBy { it.baseHz }

    // 读取器必须和排序后的音区一一对应
    private val readers = this.zones.map { ZoneReader(it) }

    // 当前选中的音区(由 [select] 更新)
    private var lower: ZoneReader = readers.first()
    private var upper: ZoneReader? = null
    private var mix = 0.0

    init {
        require(this.zones.isNotEmpty()) { "no zones" }
    }

    /** 回到录音开头(带上录音本身的起音)。 */
    fun restart() {
        readers.forEach { it.restart() }
    }

    /**
     * 按目标频率选音区。[mix] 是高音区的权重:0 = 只用低音区,1 = 只用高音区,
     * 在两个音区的交界处(±3 个半音)线性过渡。超出音区范围时用最近的那个音区。
     */
    fun select(frequencyHz: Double) {
        val zones = this.zones
        if (zones.size == 1) {
            lower = readers[0]
            upper = null
            mix = 0.0
            return
        }
        var low = 0
        for (i in zones.indices) {
            if (zones[i].baseHz <= frequencyHz) low = i else break
        }
        if (low == zones.size - 1) {
            // 高于最高音区
            lower = readers[low]
            upper = null
            mix = 0.0
            return
        }
        val mid = sqrt(zones[low].baseHz * zones[low + 1].baseHz)
        val w = ((log2(frequencyHz) - log2(mid)) / (2.0 * CROSSFADE_OCTAVES) + 0.5).coerceIn(0.0, 1.0)
        when {
            w <= 0.0 -> {
                lower = readers[low]
                upper = null
                mix = 0.0
            }
            w >= 1.0 -> {
                lower = readers[low + 1]
                upper = null
                mix = 0.0
            }
            else -> {
                lower = readers[low]
                upper = readers[low + 1]
                mix = w
            }
        }
    }

    /** 当前选中的 (低音区, 高音区或 null, 高音区权重)。测试用。 */
    internal fun selection(): Triple<SampleZone, SampleZone?, Double> = Triple(lower.zone, upper?.zone, mix)

    /** 读一帧:低音区和高音区按 [mix] 混合。调用前先 [select]。 */
    fun read(frequencyHz: Double): Float {
        val low = lower.read(frequencyHz / lower.zone.baseHz)
        val high = upper ?: return low
        if (mix <= 0.0) return low
        val highValue = high.read(frequencyHz / high.zone.baseHz)
        return low + (highValue - low) * mix.toFloat()
    }

    private class ZoneReader(val zone: SampleZone) {
        private var position = 0.0

        fun restart() {
            position = 0.0
        }

        /** 变速读取一个采样(线性插值),到循环终点时跳回循环起点。 */
        fun read(rate: Double): Float {
            val data = zone.data
            val loopStart = zone.loopStart
            val loopEnd = zone.loopEnd
            var i = position.toInt()
            if (i >= loopEnd) {
                position -= (loopEnd - loopStart).toDouble()
                i = position.toInt()
            }
            val fraction = (position - i).toFloat()
            val next = if (i + 1 >= loopEnd) loopStart else i + 1
            val value = data[i] + (data[next] - data[i]) * fraction
            position += rate.coerceIn(MIN_RATE, MAX_RATE)
            if (position >= loopEnd) position -= (loopEnd - loopStart).toDouble()
            return value
        }
    }

    private companion object {
        /** 相邻音区交界处的过渡宽度(八度):±3 个半音。 */
        const val CROSSFADE_OCTAVES = 0.5
        const val MIN_RATE = 0.25
        const val MAX_RATE = 4.0
    }
}
