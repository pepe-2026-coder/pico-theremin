package com.example.theremin.audio

import kotlin.math.exp

/**
 * 演奏规则:把一份乐谱([Song])变成"手应该在哪、左手应该多高"。
 *
 * 曲子文件里只有音高和时值,滑音、音头、收音都在这里按规则生成 —— 因为:
 *  - MIDI 导入的曲子没有左手数据,不给一套默认规则,《小星星》的 "C C" 会粘成一个长音;
 *  - 手在音与音之间必须平滑移动(滑音),否则特雷门琴会爆音、也不像这件乐器。
 *
 * 规则本身和曲目无关,同一首曲子换音色、换音域都走这一份。
 * 真正录下来的左手动态属于一次具体的演奏(Take),会覆盖这里的默认规则,但那是后面的事。
 */
object SongPhrasing {
    /** 换音高时,手在多少个音之前开始滑过去(秒)。短音符里最多占一半时值。 */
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

    /**
     * 第 [index] 个音开始时左手的音量(0..1):上一个音在这里收下去。
     * 和上一个音同音高时收得深([REPEATED_DIP]),否则收得浅([SLUR_DIP]);
     * 再乘上本音的力度,弱的音连音头也轻,不会出现"pp 的音从 0.3 涨到 0.4"这种跳变。
     */
    fun onsetLevel(song: Song, index: Int): Float {
        val i = index.mod(song.notes.size)
        val previous = song.notes[(i - 1).mod(song.notes.size)].midi
        val dip = if (song.notes[i].midi == previous) REPEATED_DIP else SLUR_DIP
        return dip * song.notes[i].velocity
    }

    /** 第 [index] 个音音头的峰值音量(0..1):旋律里越高的音越响,再乘上这个音的力度。 */
    fun peakLevel(song: Song, index: Int): Float {
        val note = song.notes[index.mod(song.notes.size)]
        val span = song.highMidi - song.lowMidi
        val contour = if (span == 0) 0.5f else (note.midi - song.lowMidi).toFloat() / span
        return (PEAK_MIN + CONTOUR_RANGE * contour) * note.velocity
    }

    /**
     * 第 [time] 秒时,手到音高天线的距离(米)。
     * @param distances 每个音对应的距离,与 [Song.notes] 一一对应。
     *
     * 每个音在自己的时值里手是不动的;下一个音开始之前 [glideSeconds] 秒开始平滑移动过去,
     * 所以音与音之间是特雷门琴特有的滑音,没有静音间隙。
     */
    fun distanceAt(song: Song, time: Float, distances: FloatArray): Float {
        require(distances.size == song.notes.size) {
            "${song.id}: 距离数组有 ${distances.size} 个,曲子里有 ${song.notes.size} 个音"
        }
        val t = song.wrap(time)
        val i = song.indexAt(t)
        val next = (i + 1) % song.notes.size
        val glide = minOf(
            GLIDE_SECONDS,
            song.durationSeconds(i) * 0.5f,
            song.durationSeconds(next) * 0.5f,
        )
        val glideStart = song.endSeconds(i) - glide
        if (glide <= 0f || t <= glideStart) return distances[i]
        val w = ((t - glideStart) / glide).coerceIn(0f, 1f)
        return distances[i] + (distances[next] - distances[i]) * smoothStep(w)
    }

    /**
     * 第 [time] 秒时左手的目标音量(0..1),也就是左手抬离音量环的高度对应的增益。
     * 每个音都是"收音 → 音头 → 停留 → 回落 → 保持(长音渐弱)→ 收音",全程连续,首尾相接。
     * 休止期间停在收音电平上(静音)。
     */
    fun volumeAt(song: Song, time: Float): Float {
        val t = song.wrap(time)
        val i = song.indexAt(t)
        val local = t - song.startSeconds(i)
        val duration = song.durationSeconds(i)
        // 很短的音里,音头和收音各最多占三成,中间留出一段保持
        val attack = minOf(ATTACK_SECONDS, duration * 0.3f)
        val release = minOf(RELEASE_SECONDS, duration * 0.3f)
        val releaseStart = duration - release
        val next = (i + 1) % song.notes.size
        return when {
            local < attack ->
                lerp(onsetLevel(song, i), peakLevel(song, i), smoothStep(local / attack))
            local <= releaseStart ->
                heldLevel(song, i, local, attack, releaseStart)
            else ->
                lerp(
                    heldLevel(song, i, releaseStart, attack, releaseStart),
                    onsetLevel(song, next),
                    smoothStep((local - releaseStart) / release),
                )
        }
    }

    /** 第 [index] 个音在音头之后、第 [t] 秒(从本音开始算起)的保持音量(0..1)。 */
    private fun heldLevel(song: Song, index: Int, t: Float, attack: Float, releaseStart: Float): Float {
        val peak = peakLevel(song, index)
        val afterAttack = t - attack
        // 长音一路渐弱
        val fade = if (song.notes[index.mod(song.notes.size)].beats >= LONG_NOTE_BEATS) {
            val span = (releaseStart - attack).coerceAtLeast(MIN_SPAN_SECONDS)
            1f - (1f - LONG_NOTE_END_RATIO) * (afterAttack / span).coerceIn(0f, 1f)
        } else {
            1f
        }
        val sustain = peak * SUSTAIN_RATIO * fade
        // 先在峰值停留一小段,再按指数回落到保持音量
        val afterAccent = (afterAttack - ACCENT_HOLD_SECONDS).coerceAtLeast(0f)
        return sustain + (peak - sustain) * exp(-afterAccent / DECAY_SECONDS)
    }

    private fun lerp(from: Float, to: Float, w: Float): Float = from + (to - from) * w

    private fun smoothStep(w: Float): Float {
        val x = w.coerceIn(0f, 1f)
        return x * x * (3f - 2f * x)
    }

    /** 极短的音符里防止除零。 */
    private const val MIN_SPAN_SECONDS = 1e-4f
}
