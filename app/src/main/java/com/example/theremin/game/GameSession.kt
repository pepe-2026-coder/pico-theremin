package com.example.theremin.game

import com.example.theremin.audio.Song
import com.example.theremin.audio.SongPhrasing
import kotlin.math.roundToInt

/**
 * 一局游戏的状态机:准备 → 3-2-1 倒计时 → 演奏 → 结算。
 *
 * 纯 Kotlin,不依赖 Android:每帧由 `content/GameSystem` 调 [update],
 * 单元测试用假时钟 + 假的玩家音高直接驱动。
 *
 * 判定只看音准(见 [PitchJudge]):曲子按当前音域整体移调 [shift],
 * 目标音高 = 谱面音高 + [shift];玩家音高是浮点 MIDI 音符号(null = 这一帧没有手 / 不在感应范围)。
 *
 * 不判起音时刻、不判节奏:每个音只在稳定段里判定,滑音段和起音段不计分。
 */
class GameSession private constructor(
    val song: Song,
    /** 整首曲子的移调量(半音),由当前的音域决定。 */
    val shift: Int,
    val difficulty: GameDifficulty,
) {
    enum class Phase { READY, COUNTDOWN, PLAYING, FINISHED }

    /** 一局的结算数据。 */
    data class Summary(
        val score: Int,
        val maxCombo: Int,
        val perfect: Int,
        val good: Int,
        val miss: Int,
        val noteCount: Int,
        /** 全程有效采样的平均绝对音分偏差;一次有效采样都没有时是 NaN。 */
        val meanAbsCents: Float,
        /** 完美 + 良好的占比。 */
        val hitRatio: Float,
        /** S / A / B / C。 */
        val rank: String,
        val pitchMiss: Int,
        val volumeMiss: Int,
        val trackingMiss: Int,
    ) {
        fun practiceHint(singleHand: Boolean = false): String = when {
            miss == 0 -> "全曲命中 · 试试更高难度"
            trackingMiss >= maxOf(pitchMiss, volumeMiss) ->
                if (singleHand) "让右手保持在视野内" else "让双手保持在视野内"
            volumeMiss >= pitchMiss -> if (singleHand) "右手保持在琴身上方" else "音量不足，左手再抬高一点"
            else -> "右手对准后稍停一下"
        }
    }

    /**
     * 最近判完的一个音。演奏页用它在面板上直接显示"上一音 完美 +120",
     * 不用回头看 3D 跑道上的飘字才知道刚才那个音怎么样。
     */
    data class Judgement(
        val index: Int,
        val rating: GameRating,
        val missReason: MissReason?,
        /** 这个音实际加的分(含连击加成);失误是 0。 */
        val scoreGain: Int,
    )

    /** 音高带上要画的一个音。 */
    data class LaneNote(
        val index: Int,
        val startSeconds: Float,
        val durationSeconds: Float,
        /** 实际要弹的音高(谱面 + 移调)。 */
        val midi: Int,
        /** 0 = C,11 = B。音高带上用和音高标尺同一套音级色板。 */
        val pitchClass: Int,
        /** 这个音要求的音量高度 0..1(由谱面力度换算,见 [GameDynamics]):音符块画多高。 */
        val requiredVolume: Float,
    )

    /** 音高带的横轴换算。 */
    val lane = LaneLayout(song.lowMidi + shift, song.highMidi + shift)

    var phase: Phase = Phase.READY
        private set

    /** 倒计时还剩几秒;不在倒计时时是 0。 */
    var countdownRemaining: Float = 0f
        private set

    /** 当前音高相对目标偏了多少音分(正数 = 偏高);在间歇或没有有效音高时是 null。 */
    var currentCents: Float? = null
        private set

    var combo: Int = 0
        private set

    var maxCombo: Int = 0
        private set

    var score: Int = 0
        private set

    /** 结算数据;只有 [Phase.FINISHED] 之后才有。 */
    var summary: Summary? = null
        private set

    /** 最近判完的一个音;开局前和重来后是 null。 */
    var lastJudgement: Judgement? = null
        private set

    /** 每个音的目标音高(谱面 + 移调)。 */
    private val targets = IntArray(song.notes.size) { song.notes[it].midi + shift }

    /** 每个音要求的音量高度 0..1:按谱面力度换算,音符块就画这么高(见 [GameDynamics])。 */
    private val requiredVolumes = FloatArray(song.notes.size) {
        GameDynamics.requiredVolume(song.notes[it].velocity)
    }

    private val starts = FloatArray(song.notes.size) { song.startSeconds(it) }

    /** 每个音稳定段的结束时间:音结束减去滑音时长。 */
    private val windowEnds = FloatArray(song.notes.size) { song.endSeconds(it) - glideSeconds(it) }

    /** 每个音稳定段的开始时间:音开始后留出 [PitchJudge.SETTLE_SECONDS]。 */
    private val judgeStarts = FloatArray(song.notes.size) { index ->
        (starts[index] + PitchJudge.SETTLE_SECONDS)
            .coerceAtMost(windowEnds[index] - MIN_JUDGE_SECONDS)
            .coerceAtLeast(starts[index])
    }

    private val noteRatings = arrayOfNulls<GameRating>(song.notes.size)
    private val noteMissReasons = arrayOfNulls<MissReason>(song.notes.size)

    /** 每个音实际加了多少分(含连击加成),用来做飘字里的分数数字。 */
    private val noteScoreGains = IntArray(song.notes.size)
    private val trace = PitchJudge.PitchTrace()

    /** 曲子一共有多少个音。 */
    val noteCount: Int get() = song.notes.size

    /** 已经结算了多少个音(判定按顺序推进,所以已结算的就是前 [judgedCount] 个)。 */
    var judgedCount: Int = 0
        private set

    /** 正在判定的音的下标;-1 表示音与音之间的间歇。 */
    private var activeIndex = -1

    /** 已经结算过的音的下标上界(从这个下标开始还没结算)。 */
    private var closedUpTo = 0

    private var tally: PitchJudge.NoteSamples? = null

    /** 这一局有没有真正开始过(倒计时/演奏);准备页时是 false,别把 now 当成曲子时间。 */
    private var started = false
    private var playingStart = 0f
    private var totalAbsCents = 0.0
    private var totalValidFrames = 0

    /**
     * 开始一局:进入 3-2-1 倒计时。[now] 是外部时钟(秒),之后每帧 [update] 必须传同一个时钟。
     */
    fun start(now: Float) {
        if (phase != Phase.READY) return
        started = true
        playingStart = now + COUNTDOWN_SECONDS
        countdownRemaining = COUNTDOWN_SECONDS
        phase = Phase.COUNTDOWN
    }

    /**
     * 每帧调一次。
     * [playerMidi] 是这一帧的玩家音高(浮点 MIDI),没有手 / 不在感应范围时传 null。
     * [volumeLevel] 是这一帧左手音量面的高度 0..1(见 [GameDynamics]):不够音符块高度时
     * 这一帧不算有效判定帧。
     */
    fun update(now: Float, playerMidi: Float?, volumeLevel: Float = 1f) {
        if (phase != Phase.COUNTDOWN && phase != Phase.PLAYING) return
        val songTime = now - playingStart
        if (phase == Phase.COUNTDOWN) {
            countdownRemaining = (-songTime).coerceAtLeast(0f)
            if (songTime < 0f) {
                // 倒计时期间也收集采样:手已经在动了,进场时判定缓冲不会空
                trace.push(now, playerMidi)
                currentCents = null
                return
            }
            phase = Phase.PLAYING
            countdownRemaining = 0f
        }

        trace.push(now, playerMidi)
        val next = activeWindowAt(songTime)
        if (next != activeIndex) switchTo(next)

        val active = tally
        if (active != null) {
            // 判定用的采样攒到音结束时再一起平滑、评级(见 [PitchJudge.NoteSamples])
            active.add(now, playerMidi, volumeLevel)
            // 面板上的实时读数:用"过去"的玩家音高做延迟补偿,但不提前跑指示器
            val notBefore = starts.getOrElse(activeIndex) { Float.NEGATIVE_INFINITY }
            val smoothed = trace.smoothedAt(
                now - PitchJudge.LATENCY_SECONDS,
                PitchJudge.SMOOTH_SECONDS,
                notBefore,
            )
            currentCents = smoothed?.let { PitchJudge.centsOff(it, targets[activeIndex]) }
        } else {
            currentCents = null
        }

        if (songTime >= song.totalSeconds + TAIL_SECONDS) finish()
    }

    /**
     * 从一局的开始时刻算起,曲子已经走到第几秒;倒计时里是负数。
     * 还没开始(准备页)时返回负无穷 —— 别把"面板已经开了一会儿"当成曲子正在播放。
     */
    fun songTimeAt(now: Float): Float =
        if (started) now - playingStart else Float.NEGATIVE_INFINITY

    /** 曲子进度 0..1,用来画进度条。 */
    fun progressAt(now: Float): Float =
        if (!started) 0f else (songTimeAt(now) / song.totalSeconds).coerceIn(0f, 1f)

    /**
     * 面板 / 目标环"现在该对的音":
     * 准备页和结算页是 null,倒计时里预告第一个音,演奏中跟正在判定的音(间歇里跟正在响的音)。
     */
    fun displayTargetMidi(songTime: Float): Int? = when (phase) {
        Phase.READY, Phase.FINISHED -> null
        Phase.COUNTDOWN -> targets.firstOrNull()
        Phase.PLAYING -> activeTargetMidi ?: soundingTargetMidi(songTime)
    }

    /** 第 [index] 个音实际要弹的音高(谱面 + 移调)。 */
    fun targetMidiOf(index: Int): Int = targets[index.coerceIn(0, targets.size - 1)]

    /** 第 [index] 个音的判定结果;还没判到是 null。 */
    fun ratingOf(index: Int): GameRating? = noteRatings.getOrNull(index)

    /** 第 [index] 个音没打中的原因;打中了或者还没判到是 null。 */
    fun missReasonOf(index: Int): MissReason? = noteMissReasons.getOrNull(index)

    /** 第 [index] 个音要求的音量高度 0..1(由力度换算);面板和跑道画音符块高度用。 */
    fun requiredVolumeOf(index: Int): Float? = requiredVolumes.getOrNull(index)

    /** 用当前音的力度驱动辅助波峰；滑音窗口内留出收音空隙，连续同音也有音头。 */
    internal fun assistedLevel(now: Float, rightReady: Boolean): Float {
        if (!rightReady || !started || phase == Phase.FINISHED) return 0f
        val t = songTimeAt(now)
        if (t < 0f || t >= song.totalSeconds || !song.soundingAt(t)) return 0f
        val i = song.indexAt(t)
        if (t >= song.endSeconds(i) - minOf(.05f, glideSeconds(i))) return 0f
        return requiredVolumes[i] + .04f
    }

    /** 第 [index] 个音实际加的分(含连击加成);失误是 0。 */
    fun scoreGainOf(index: Int): Int = noteScoreGains.getOrNull(index) ?: 0

    /** 现在正在判定的音的下标;间歇里是 -1。 */
    val activeNoteIndex: Int
        get() = activeIndex

    /** 现在正在判定的音的目标音高;间歇里是 null。 */
    val activeTargetMidi: Int?
        get() = if (activeIndex in targets.indices) targets[activeIndex] else null

    /** [songTime] 时刻正在响的音的目标音高;落在休止或曲子还没开始时是 null。 */
    fun soundingTargetMidi(songTime: Float): Int? =
        if (songTime >= 0f && song.soundingAt(songTime)) targets[song.indexAt(songTime)] else null

    /** [songTime] 之后(不含)最近一个还没开始的音的目标音高;没有就返回 null。 */
    fun upcomingTargetMidi(songTime: Float): Int? {
        for (index in starts.indices) {
            if (starts[index] > songTime) return targets[index]
        }
        return null
    }

    /**
     * 音高带上要画的音:[songTime] 往前 [past] 秒、往后 [lookahead] 秒这一段。
     * 返回按开始时间排好序的音。
     */
    fun laneNotes(songTime: Float, lookahead: Float, past: Float = 0f): List<LaneNote> {
        val from = songTime - past
        val to = songTime + lookahead
        val result = ArrayList<LaneNote>(8)
        for (index in starts.indices) {
            val start = starts[index]
            val end = start + song.durationSeconds(index)
            if (end < from || start > to) continue
            val midi = targets[index]
            result += LaneNote(
                index = index,
                startSeconds = start,
                durationSeconds = song.durationSeconds(index),
                midi = midi,
                pitchClass = ((midi % 12) + 12) % 12,
                requiredVolume = requiredVolumes[index],
            )
        }
        return result
    }

    /** 重来一局:清空得分和判定,重新进入倒计时。 */
    fun restart(now: Float) {
        noteRatings.fill(null)
        noteMissReasons.fill(null)
        noteScoreGains.fill(0)
        judgedCount = 0
        activeIndex = -1
        closedUpTo = 0
        tally = null
        trace.reset()
        combo = 0
        maxCombo = 0
        score = 0
        totalAbsCents = 0.0
        totalValidFrames = 0
        currentCents = null
        summary = null
        lastJudgement = null
        countdownRemaining = 0f
        started = false
        phase = Phase.READY
        start(now)
    }

    /** [songTime] 时刻正在判定的音的下标;间歇或还在起音段时是 -1。 */
    private fun activeWindowAt(songTime: Float): Int {
        if (judgeStarts.isEmpty() || songTime < judgeStarts[0]) return -1
        var low = 0
        var high = judgeStarts.size - 1
        while (low < high) {
            val mid = (low + high + 1) / 2
            if (judgeStarts[mid] <= songTime) low = mid else high = mid - 1
        }
        return if (songTime < windowEnds[low]) low else -1
    }

    /** 切到新的判定段:结算上一个音、把卡顿跳过的音按失误补上、清掉旧采样。 */
    private fun switchTo(index: Int) {
        val previous = activeIndex
        if (previous >= 0) {
            closeTally(previous)
            closedUpTo = previous + 1
        }
        if (index > closedUpTo) {
            // 正常不会发生(帧率太低、或者调试跳时间):跳过的音按失误记,别让它悄悄消失
            for (skipped in closedUpTo until index) record(skipped, GameRating.MISS, MissReason.NO_HAND)
            closedUpTo = index
        }
        activeIndex = index
        tally = if (index >= 0) PitchJudge.NoteSamples(requiredVolumes[index]) else null
    }

    /** 结算一个攒完采样的音:评级、连击、总分,并把整曲的平均偏差累计起来。 */
    private fun closeTally(index: Int) {
        val result = tally?.evaluate(targets[index], difficulty)
            ?: PitchJudge.NoteResult(GameRating.MISS, Float.NaN, 0, MissReason.NO_HAND)
        if (result.validFrames > 0 && result.meanAbsCents.isFinite()) {
            totalAbsCents += result.meanAbsCents.toDouble() * result.validFrames
            totalValidFrames += result.validFrames
        }
        record(index, result.rating, result.missReason)
        tally = null
    }

    private fun record(index: Int, rating: GameRating, missReason: MissReason? = null) {
        if (index !in noteRatings.indices) return
        noteRatings[index] = rating
        noteMissReasons[index] = missReason
        judgedCount = maxOf(judgedCount, index + 1)
        when (rating) {
            GameRating.PERFECT, GameRating.GOOD -> {
                combo++
                maxCombo = maxOf(maxCombo, combo)
                val multiplier = 1f + COMBO_BONUS_STEP * combo.coerceAtMost(COMBO_BONUS_CAP)
                val gained = (rating.points * multiplier).roundToInt()
                noteScoreGains[index] = gained
                score += gained
            }

            GameRating.MISS -> combo = 0
        }
        lastJudgement = Judgement(index, rating, missReason, noteScoreGains[index])
    }

    private fun finish() {
        if (activeIndex >= 0) {
            closeTally(activeIndex)
            closedUpTo = maxOf(closedUpTo, activeIndex + 1)
            activeIndex = -1
        }
        for (index in noteRatings.indices) {
            if (noteRatings[index] == null) record(index, GameRating.MISS, MissReason.NO_HAND)
        }
        phase = Phase.FINISHED
        countdownRemaining = 0f
        currentCents = null

        val perfect = noteRatings.count { it == GameRating.PERFECT }
        val good = noteRatings.count { it == GameRating.GOOD }
        val miss = noteRatings.count { it == GameRating.MISS }
        val meanAbs = if (totalValidFrames == 0) {
            Float.NaN
        } else {
            (totalAbsCents / totalValidFrames).toFloat()
        }
        val hitRatio = if (noteRatings.isEmpty()) 0f else (perfect + good).toFloat() / noteRatings.size
        summary = Summary(
            score = score,
            maxCombo = maxCombo,
            perfect = perfect,
            good = good,
            miss = miss,
            noteCount = noteRatings.size,
            meanAbsCents = meanAbs,
            hitRatio = hitRatio,
            rank = rankOf(hitRatio),
            pitchMiss = noteMissReasons.count { it == MissReason.PITCH },
            volumeMiss = noteMissReasons.count { it == MissReason.VOLUME },
            trackingMiss = noteMissReasons.count { it == MissReason.NO_HAND },
        )
    }

    /** 滑音时长:和 [SongPhrasing.distanceAt] 用同一套规则,判定窗口要把这一段让出去。 */
    private fun glideSeconds(index: Int): Float {
        val duration = song.durationSeconds(index)
        val nextDuration = song.durationSeconds((index + 1) % song.notes.size)
        return minOf(SongPhrasing.GLIDE_SECONDS, duration * 0.5f, nextDuration * 0.5f)
    }

    private fun rankOf(hitRatio: Float): String = when {
        hitRatio >= 0.9f -> "S"
        hitRatio >= 0.75f -> "A"
        hitRatio >= 0.6f -> "B"
        else -> "C"
    }

    companion object {
        /** 3-2-1 倒计时(秒)。 */
        const val COUNTDOWN_SECONDS = 3f

        /** 最后一个音结束后再多等一会儿才结算(留给收音和判定收尾)。 */
        const val TAIL_SECONDS = 0.8f

        /** 判定段最短长度(秒):极短的音也至少判这么久。 */
        private const val MIN_JUDGE_SECONDS = 0.05f

        /** 连击加成:每连一个音 +5%,最多 20 连(= 2 倍)。 */
        private const val COMBO_BONUS_STEP = 0.05f
        private const val COMBO_BONUS_CAP = 20

        /**
         * 准备一局。
         *
         * 当前音域放不下整首曲子时返回 null —— 面板上提示去设置里放宽音域,
         * 不要在游戏里偷偷改用户的音域设置。
         */
        fun prepare(
            song: Song,
            lowMidi: Int,
            highMidi: Int,
            difficulty: GameDifficulty,
        ): GameSession? {
            val shift = song.transposition(lowMidi, highMidi) ?: return null
            return GameSession(song, shift, difficulty)
        }
    }
}
