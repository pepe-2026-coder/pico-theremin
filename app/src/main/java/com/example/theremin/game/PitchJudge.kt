package com.example.theremin.game

import java.util.Arrays
import kotlin.math.abs

/** 单个音的判定结果。基础分由这里给,连击加成在 [GameSession] 里算。 */
enum class GameRating(val points: Int, val label: String) {
    PERFECT(100, "完美"),
    GOOD(60, "良好"),
    MISS(0, "失误"),
}

/**
 * 音没打中的原因,用来给场景里的飘字反馈:
 *  - [PITCH]:音准不够(手在动,但没对到那一格);
 *  - [VOLUME]:音准够了,但左手音量面没够到音符块的高度;
 *  - [NO_HAND]:判定段里基本没有有效的手(没抬手 / 不在感应范围)。
 */
enum class MissReason { PITCH, VOLUME, NO_HAND }

/**
 * 音准判定:只看音高,不看起音时刻、不判节奏。
 *
 * 玩家音高是"浮点 MIDI 音符号"(见 [com.example.theremin.audio.NoteNames.midiFromHz]);
 * 和目标音高相减再乘 100 就是音分误差(正数 = 玩家偏高)。
 *
 * 一个音只在它的稳定段里采样(开始后留 [SETTLE_SECONDS],结束前让出滑音段),
 * 采样先按 [SMOOTH_SECONDS] 的中值做时间平滑(吃掉手抖),再做评级。
 *
 * 平滑是"离线"做的:把这个音判定段里的采样攒下来,音结束时再一起算 ——
 * 如果每帧实时平滑,短音开头会有一段平滑窗口还没攒够历史,容易把整段判坏。
 *
 * 关于延迟补偿:判定段本身就是"目标不变"的一段,把玩家采样整体挪 [LATENCY_SECONDS]
 * 等价于把判定段往后挪同样时间;而判定段开头已经留了 [SETTLE_SECONDS](大于延迟),
 * 所以这里不再单独挪采样,避免和起音留白重复扣时间。
 */
object PitchJudge {
    /** 一个音开始后先不判这么久(秒):给手滑音和追踪延迟留余量,不判起点时刻。 */
    const val SETTLE_SECONDS = 0.12f

    /** 采样平滑窗口(秒):吃掉手抖和追踪噪声。 */
    const val SMOOTH_SECONDS = 0.12f

    /** 手部追踪 + 音频链路的延迟(秒);判定段开头的 [SETTLE_SECONDS] 已经覆盖它。 */
    const val LATENCY_SECONDS = 0.08f

    /** 有效帧不到这个比例就算失误(手一直不在,或者一直不在感应范围内)。 */
    const val MIN_VALID_RATIO = 0.5f

    /** 完美要求至少这么多比例的样本落在"良好"容差内。 */
    const val PERFECT_IN_RATIO = 0.85f

    /** 良好要求至少这么多比例的样本落在容差内。 */
    const val GOOD_IN_RATIO = 0.60f

    /** 玩家音高比目标高多少音分(浮点 MIDI 差 × 100)。 */
    fun centsOff(playerMidi: Float, targetMidi: Int): Float = (playerMidi - targetMidi) * 100f

    /** 一个音的评级明细,给 [GameSession] 累计总结用。 */
    data class NoteResult(
        val rating: GameRating,
        /** 平滑后有效采样的平均绝对音分偏差;没有有效采样时是 NaN。 */
        val meanAbsCents: Float,
        /** 判定段里有效帧的数量。 */
        val validFrames: Int,
        /** 没打中的原因;打中了是 null。 */
        val missReason: MissReason? = null,
    )

    /**
     * 一个音在判定段里攒下来的采样。
     *
     * 每帧除了音高还要看**音量高度够不够这个音**([requiredVolume]):
     * 左手音量面没抬到音符块的高度时,这一帧不算有效音高帧 —— 和"手不在场"一样,
     * 有效帧太少就判失误。这样"音准对、音量没抬到"也会被识别出来(见 [MissReason.VOLUME])。
     *
     * [playerMidi] 为 null 表示这一帧没有有效音高(没有手 / 不在感应范围);volumeLevel 是
     * 这一帧左手音量面的高度 0..1。两者都满足才计入有效采样。
     */
    class NoteSamples(private val requiredVolume: Float = 0f) {
        private val times = ArrayList<Float>(DEFAULT_CAPACITY)
        private val midi = ArrayList<Float?>(DEFAULT_CAPACITY)

        /** 判定段里一共多少帧(含无效帧)。 */
        val frameCount: Int
            get() = times.size

        /** 这一帧的音高是有效的帧数(不管音量)。 */
        private var pitchFrames = 0

        /** 音高有效、但音量面没够到音符块的帧数。 */
        private var volumeBlockedFrames = 0

        fun add(timeSeconds: Float, playerMidi: Float?, volumeLevel: Float = 1f) {
            times += timeSeconds
            val pitchOk = playerMidi != null && playerMidi.isFinite()
            if (pitchOk) pitchFrames++
            val volumeOk = volumeLevel >= requiredVolume - VOLUME_TOLERANCE
            if (pitchOk && !volumeOk) volumeBlockedFrames++
            midi += if (pitchOk && volumeOk) playerMidi else null
        }

        /** 判定这个音。 */
        fun evaluate(targetMidi: Int, difficulty: GameDifficulty): NoteResult {
            if (times.isEmpty()) return NoteResult(GameRating.MISS, Float.NaN, 0, MissReason.NO_HAND)
            val validIndices = ArrayList<Int>(times.size)
            for (index in times.indices) {
                val value = midi[index]
                if (value != null && value.isFinite()) validIndices += index
            }
            if (validIndices.isEmpty()) {
                return NoteResult(GameRating.MISS, Float.NaN, 0, missReason())
            }
            val validRatio = validIndices.size.toFloat() / times.size

            var absSum = 0.0
            var inTolerance = 0
            var count = 0
            val scratch = FloatArray(validIndices.size)
            for (index in validIndices) {
                val smoothed = smoothedAt(index, validIndices, scratch) ?: continue
                val cents = centsOff(smoothed, targetMidi)
                absSum += abs(cents.toDouble())
                if (abs(cents) <= difficulty.goodCents) inTolerance++
                count++
            }
            if (count == 0) return NoteResult(GameRating.MISS, Float.NaN, 0, missReason())
            val meanAbs = (absSum / count).toFloat()
            val inRatio = inTolerance.toFloat() / count
            val rating = when {
                validRatio < MIN_VALID_RATIO -> GameRating.MISS
                meanAbs <= difficulty.perfectCents && inRatio >= PERFECT_IN_RATIO -> GameRating.PERFECT
                meanAbs <= difficulty.goodCents && inRatio >= GOOD_IN_RATIO -> GameRating.GOOD
                else -> GameRating.MISS
            }
            return NoteResult(rating, meanAbs, count, if (rating == GameRating.MISS) missReason() else null)
        }

        /** 判失误时区分是"手没跟上"、"音准错"还是"音量不够"。 */
        private fun missReason(): MissReason = when {
            pitchFrames == 0 -> MissReason.NO_HAND
            // 音高有帧、但一大半时间音量面没够到音符块 —— 用户看到的就是"我音对了但不响"
            volumeBlockedFrames * 2 >= pitchFrames -> MissReason.VOLUME
            else -> MissReason.PITCH
        }

        /** 第 [index] 个有效采样在 [SMOOTH_SECONDS] 时间窗内的中值;窗口里只有它自己时返回它。 */
        private fun smoothedAt(index: Int, validIndices: List<Int>, scratch: FloatArray): Float? {
            val centerTime = times[index]
            val from = centerTime - SMOOTH_SECONDS
            var count = 0
            // validIndices 按时间顺序(采样是顺序加进来的),先找到窗口左端
            for (valid in validIndices) {
                val time = times[valid]
                if (time < from) continue
                if (time > centerTime) break
                if (count < scratch.size) {
                    scratch[count] = midi[valid]!!
                    count++
                }
            }
            if (count == 0) return null
            Arrays.sort(scratch, 0, count)
            return scratch[count / 2]
        }

        private companion object {
            const val DEFAULT_CAPACITY = 256

            /** 音量面允许比音符块低一点也算够(和跑道画面上的一点点误差对齐)。 */
            const val VOLUME_TOLERANCE = GameDynamics.VOLUME_TOLERANCE
        }
    }

    /**
     * 玩家音高的实时采样缓冲:面板显示"当前偏高/偏低"用。
     *
     * 判定不读它(判定用 [NoteSamples] 离线算),它只负责给演奏页一个平滑过的实时读数,
     * 所以可以很便宜地按帧查询。
     */
    class PitchTrace(private val capacity: Int = 512) {
        private val times = FloatArray(capacity)
        private val midi = FloatArray(capacity)
        private val scratch = FloatArray(capacity)
        private var size = 0
        private var head = 0

        fun reset() {
            size = 0
            head = 0
        }

        fun push(timeSeconds: Float, playerMidi: Float?) {
            times[head] = timeSeconds
            midi[head] = playerMidi ?: Float.NaN
            head = (head + 1) % capacity
            if (size < capacity) size++
        }

        /**
         * 取 [timeSeconds] 之前 [windowSeconds] 内、且不早于 [notBefore] 的有效采样中位数;
         * 没有有效采样时返回 null。
         */
        fun smoothedAt(
            timeSeconds: Float,
            windowSeconds: Float,
            notBefore: Float = Float.NEGATIVE_INFINITY,
        ): Float? {
            if (size == 0) return null
            val from = maxOf(timeSeconds - windowSeconds, notBefore)
            var count = 0
            for (offset in 0 until size) {
                val index = (head - 1 - offset + capacity) % capacity
                val time = times[index]
                if (time > timeSeconds || time < from) continue
                val value = midi[index]
                if (!value.isFinite()) continue
                if (count < scratch.size) {
                    scratch[count] = value
                    count++
                }
            }
            if (count == 0) return null
            Arrays.sort(scratch, 0, count)
            return scratch[count / 2]
        }
    }
}
