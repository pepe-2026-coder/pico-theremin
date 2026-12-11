package com.example.theremin.audio

import kotlin.math.abs
import kotlin.math.exp

/**
 * 共享空间里的虚拟手演示:每种音色弹各自的曲子(都只取高潮片段),循环播放。
 *
 * 在每个音的最后 [GLIDE_SECONDS] 秒里(短音符里最多占一半),手从当前音的位置平滑移动到下一个音的位置,
 * 所以音符之间是特雷门琴特有的滑音,没有静音间隙。
 *
 * 右手管音高,左手管音量([volumeAt]):每个音开头左手快速抬起(音头),随后回落到保持音量;
 * 音符结束前再收下去,给下一个音让出音头。特雷门琴没有拨弦、没有按键,音头只能靠左手这一下。
 */
object DemoMelody {
    // 各音色演示曲的音符(MIDI 音符号)和每个音的拍数。
    // 特雷门琴:《一闪一闪亮晶晶》(C 大调),每句最后一个音两拍
    private val TWINKLE_NOTES = intArrayOf(
        60, 60, 67, 67, 69, 69, 67, // C C G G A A G
        65, 65, 64, 64, 62, 62, 60, // F F E E D D C
        67, 67, 65, 65, 64, 64, 62, // G G F F E E D
        67, 67, 65, 65, 64, 64, 62, // G G F F E E D
        60, 60, 67, 67, 69, 69, 67, // C C G G A A G
        65, 65, 64, 64, 62, 62, 60, // F F E E D D C
    )
    private val TWINKLE_BEATS = FloatArray(TWINKLE_NOTES.size) { if (it % 7 == 6) 2f else 1f }

    // 二胡:《二泉映月》高潮的最后四小节(1=D,4/4)。阿炳曲,杨荫浏记谱,公有领域;
    // 音符和时值对照通行的二胡谱(D 调,内弦 D4、外弦 A4)录入
    private val ERHU_NOTES = intArrayOf(
        81, 83, 81, 81, 78, 81, 78, 81, 83, // 5' 6' 5' 5' 3' 5' 3' 5' 6'
        76, 85, 76, 85, 76, 85, 83, // 2' - 7' 2' 7' 2' 7' 6'
        81, 78, 81, 81, 83, 81, 83, 86, 85, // 5' 3' 5' 5' 6' 5' 6' 1'' 7'
        83, 83, 81, 83, 81, 83, 81, 81, // 6' 6' 5' 6' 5' 6' 5' 5'
    )
    private val ERHU_BEATS = floatArrayOf(
        1.5f, 0.5f, 0.5f, 0.25f, 0.25f, 0.25f, 0.25f, 0.25f, 0.25f,
        2f, 0.5f, 0.5f, 0.25f, 0.25f, 0.25f, 0.25f,
        1.5f, 0.5f, 0.5f, 0.25f, 0.25f, 0.25f, 0.25f, 0.25f, 0.25f,
        1.5f, 0.5f, 0.75f, 0.25f, 0.25f, 0.25f, 0.25f, 0.25f,
    )

    // 小提琴:《爱的礼赞》(Salut d'Amour,Op.12)主题(1=E,3/4)。埃尔加 1888 年作,公有领域。
    // 音符凭记忆录入(弱起 5̣,每小节"附点四分 + 八分"),请对照乐谱或录音核对
    private val VIOLIN_NOTES = intArrayOf(
        59, // 5, (弱起)
        64, 66, 68, 66, 64, 59, 61, 63, // 1 2 | 3 2 | 1 5, | 6, 7,
        64, 66, 68, 71, 69, 68, 66, // 1 2 | 3 5 | 4 3 | 2
    )
    private val VIOLIN_BEATS = floatArrayOf(
        1f,
        1.5f, 0.5f, 1.5f, 0.5f, 1.5f, 0.5f, 1.5f, 0.5f,
        1.5f, 0.5f, 1.5f, 0.5f, 1.5f, 0.5f, 3f,
    )

    // 笛子:《花妖》副歌前三小节(1=C,4/4)。刀郎 2023 年作品,仍在版权保护期内:
    // 这里只取很短的一段作个人演示,公开发布前请取得授权或换掉。
    // 音符和时值照网上流传的简谱(月照记谱)录入;那份谱子的小节不规整
    // (第 1 小节 2¾ 拍、第 3 小节 3½ 拍),照谱保留。
    // 只取前三小节是因为第四小节低到 3(E4),四小节合起来宽 12 个半音,
    // 放不进笛子录音的音域(收窄后只有 9 个半音),默认音域下会被降到很低
    private val DIZI_NOTES = intArrayOf(
        72, 72, 69, 76, 76, 74, 67, // 1' 1' 6 3' 3' 2' 5
        67, 69, 74, 74, 71, 69, // 5. 6 2' 2' 7 6 -
        69, 74, 76, 74, 71, 74, 69, 67, // 6 2' 3' 2' 7 2' 6 5
    )
    private val DIZI_BEATS = floatArrayOf(
        0.5f, 0.5f, 0.5f, 0.25f, 0.25f, 0.25f, 0.5f,
        0.75f, 0.25f, 0.25f, 0.25f, 0.5f, 2f,
        0.5f, 0.5f, 0.5f, 0.5f, 0.25f, 0.25f, 0.5f, 0.5f,
    )

    const val GLIDE_SECONDS = 0.16f

    /** 音头:音量从收音电平涨到本音峰值的时间(秒)。 */
    const val ATTACK_SECONDS = 0.045f

    /** 涨到峰值后停留多久才开始回落(秒):音头要有一小段满音量才听得出来。 */
    const val ACCENT_HOLD_SECONDS = 0.03f

    /** 音头过后,音量从峰值回落到保持电平的时间常数(秒)。 */
    const val DECAY_SECONDS = 0.09f

    /** 每个音结束前,音量收下去的时间(秒),落在音高滑音的后半段。 */
    const val RELEASE_SECONDS = 0.08f

    /** 保持音量占本音峰值的比例:音头比保持段响这么多。 */
    const val SUSTAIN_RATIO = 0.42f

    /** 重复音(和上一个音同音高)之前收到的音量:音高不变,只有音量能把它和上一个音分开,所以收得深。 */
    const val REPEATED_DIP = 0.08f

    /** 换音高(滑音)之前收到的音量:有音高变化帮忙分音,收得浅,听起来仍然连贯。 */
    const val SLUR_DIP = 0.30f

    /** 两拍及以上的长音:保持音量一路渐弱到这个比例。 */
    const val LONG_NOTE_END_RATIO = 0.7f
    private const val LONG_NOTE_BEATS = 2f

    /** 全曲最低的音的峰值音量;最高的音再加 [CONTOUR_RANGE]。 */
    const val PEAK_MIN = 0.80f
    const val CONTOUR_RANGE = 0.20f

    /** 选平移量时,非整八度平移(换调)的额外代价,用来优先保持原调。 */
    private const val NON_OCTAVE_PENALTY = 100

    /** 音色对应的演示曲音符。 */
    fun notes(timbre: Timbre): IntArray = when (timbre) {
        Timbre.THEREMIN -> TWINKLE_NOTES
        Timbre.ERHU -> ERHU_NOTES
        Timbre.VIOLIN -> VIOLIN_NOTES
        Timbre.DIZI -> DIZI_NOTES
    }

    /** 音色对应的演示曲里,每个音的拍数,与 [notes] 一一对应。 */
    fun beats(timbre: Timbre): FloatArray = when (timbre) {
        Timbre.THEREMIN -> TWINKLE_BEATS
        Timbre.ERHU -> ERHU_BEATS
        Timbre.VIOLIN -> VIOLIN_BEATS
        Timbre.DIZI -> DIZI_BEATS
    }

    /** 音色对应的演示曲里,一拍的秒数。 */
    fun beatSeconds(timbre: Timbre): Float = when (timbre) {
        Timbre.THEREMIN -> 0.45f
        Timbre.ERHU -> 0.9f
        Timbre.VIOLIN -> 0.9f
        Timbre.DIZI -> 1.1f
    }

    /** 音色对应的演示曲里,第 [index] 个音开始的时间(秒)。 */
    fun startSeconds(timbre: Timbre, index: Int): Float {
        val beats = beats(timbre)
        var t = 0f
        for (i in 0 until index) t += beats[i]
        return t * beatSeconds(timbre)
    }

    /** 音色对应的整首演示曲的时长(秒)。 */
    fun totalSeconds(timbre: Timbre): Float = beats(timbre).sum() * beatSeconds(timbre)

    /**
     * 选一个平移量(半音数),让曲子落在音域 [[lowMidi], [highMidi]] 里,并尽量居中。
     * 优先按八度平移(保持原调);原调放不下时,退而求其次移到别的调。
     * 音域比曲子还窄时返回 null。
     */
    fun transposition(timbre: Timbre, lowMidi: Int, highMidi: Int): Int? {
        val notes = notes(timbre)
        val melodyLow = notes.min()
        val melodyHigh = notes.max()
        var best: Int? = null
        var bestScore = Int.MAX_VALUE
        for (shift in -48..48) {
            if (melodyLow + shift < lowMidi || melodyHigh + shift > highMidi) continue
            // 离音域中心越近越好;不是整八度的平移要付出代价,只在必要时才用
            val score = abs((melodyLow + melodyHigh) / 2 + shift - (lowMidi + highMidi) / 2) +
                if (shift % 12 != 0) NON_OCTAVE_PENALTY else 0
            if (score < bestScore) {
                bestScore = score
                best = shift
            }
        }
        return best
    }

    /**
     * 演示时优先用乐器录音覆盖的音域:把 [lowMidi]..[highMidi] 收窄到 [naturalLow]..[naturalHigh] 之内,
     * 免得整首曲子被放慢或加快得不自然。收窄后放不下整首曲子时保持原样。
     */
    fun preferRange(
        timbre: Timbre,
        lowMidi: Int,
        highMidi: Int,
        naturalLow: Int,
        naturalHigh: Int,
    ): Pair<Int, Int> {
        val notes = notes(timbre)
        val low = maxOf(lowMidi, naturalLow)
        val high = minOf(highMidi, naturalHigh)
        return if (high - low >= notes.max() - notes.min()) low to high else lowMidi to highMidi
    }

    /**
     * 第 [time] 秒时,手到音高天线的距离(米)。
     * @param distances 每个音对应的距离,与 [notes] 一一对应。
     */
    fun distanceAt(timbre: Timbre, time: Float, distances: FloatArray): Float {
        if (distances.isEmpty()) return 0f
        val beats = beats(timbre)
        val beatSeconds = beatSeconds(timbre)
        var t = time.mod(totalSeconds(timbre))
        for (i in distances.indices) {
            val duration = beats[i] * beatSeconds
            if (t < duration) {
                val glide = minOf(GLIDE_SECONDS, duration * 0.5f)
                val glideStart = duration - glide
                if (t <= glideStart) return distances[i]
                val w = ((t - glideStart) / glide).coerceIn(0f, 1f)
                val next = distances[(i + 1) % distances.size]
                return distances[i] + (next - distances[i]) * smoothStep(w)
            }
            t -= duration
        }
        return distances[0]
    }

    /**
     * 第 [index] 个音开始时的音量(0..1):上一个音在这里收下去。
     * 和上一个音同音高时收得深([REPEATED_DIP]),否则收得浅([SLUR_DIP])。
     */
    fun onsetLevel(timbre: Timbre, index: Int): Float {
        val notes = notes(timbre)
        val i = index.mod(notes.size)
        val previous = notes[(i - 1).mod(notes.size)]
        return if (notes[i] == previous) REPEATED_DIP else SLUR_DIP
    }

    /** 第 [index] 个音音头的峰值音量(0..1):旋律里越高的音越响。 */
    fun peakLevel(timbre: Timbre, index: Int): Float {
        val notes = notes(timbre)
        val low = notes.min()
        val high = notes.max()
        val contour = (notes[index] - low).toFloat() / (high - low).toFloat()
        return PEAK_MIN + CONTOUR_RANGE * contour
    }

    /** 第 [index] 个音在音头之后、第 [t] 秒(从本音开始算起)的保持音量(0..1)。 */
    private fun heldLevel(timbre: Timbre, index: Int, t: Float, attack: Float, releaseStart: Float): Float {
        val peak = peakLevel(timbre, index)
        val afterAttack = t - attack
        // 长音一路渐弱
        val fade = if (beats(timbre)[index] >= LONG_NOTE_BEATS) {
            1f - (1f - LONG_NOTE_END_RATIO) * (afterAttack / (releaseStart - attack)).coerceIn(0f, 1f)
        } else {
            1f
        }
        val sustain = peak * SUSTAIN_RATIO * fade
        // 先在峰值停留一小段,再按指数回落到保持音量
        val afterAccent = (afterAttack - ACCENT_HOLD_SECONDS).coerceAtLeast(0f)
        return sustain + (peak - sustain) * exp(-afterAccent / DECAY_SECONDS)
    }

    /**
     * 第 [time] 秒时左手的目标音量(0..1),也就是左手抬离音量环的高度对应的增益。
     * 每个音都是"收音 → 音头 → 停留 → 回落 → 保持(长音渐弱)→ 收音",全程连续,首尾相接。
     */
    fun volumeAt(timbre: Timbre, time: Float): Float {
        val beats = beats(timbre)
        val beatSeconds = beatSeconds(timbre)
        var t = time.mod(totalSeconds(timbre))
        for (i in beats.indices) {
            val duration = beats[i] * beatSeconds
            if (t < duration) {
                // 很短的音里,音头和收音各最多占三成,中间留出一段保持
                val attack = minOf(ATTACK_SECONDS, duration * 0.3f)
                val release = minOf(RELEASE_SECONDS, duration * 0.3f)
                val releaseStart = duration - release
                return when {
                    t < attack ->
                        lerp(onsetLevel(timbre, i), peakLevel(timbre, i), smoothStep(t / attack))
                    t <= releaseStart ->
                        heldLevel(timbre, i, t, attack, releaseStart)
                    else ->
                        lerp(
                            heldLevel(timbre, i, releaseStart, attack, releaseStart),
                            onsetLevel(timbre, i + 1),
                            smoothStep((t - releaseStart) / release),
                        )
                }
            }
            t -= duration
        }
        return onsetLevel(timbre, 0)
    }

    private fun lerp(from: Float, to: Float, w: Float): Float = from + (to - from) * w

    private fun smoothStep(w: Float): Float {
        val x = w.coerceIn(0f, 1f)
        return x * x * (3f - 2f * x)
    }
}
