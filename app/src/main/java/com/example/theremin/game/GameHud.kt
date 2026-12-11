package com.example.theremin.game

/**
 * 游戏画面的一帧快照。
 *
 * [GameSession] 是可变的、每帧被 [GameSession.update] 推进的状态;
 * 面板和音高带不直接读它,而是读这里拷贝出来的一份不可变数据 ——
 * Compose 只在快照变化时重组,也方便在 JVM 上单独测。
 *
 * 由 `content/GameSystem` 每 33ms 生成一次。
 */
data class GameHud(
    val songTitle: String,
    val difficulty: GameDifficulty,
    /** 当前音域能不能放下这首曲子;false 时准备页禁用开始。 */
    val playable: Boolean,
    val phase: GameSession.Phase,
    val countdown: Float,
    val score: Int,
    val combo: Int,
    val maxCombo: Int,
    val progress: Float,
    /** 现在该对的音(目标音高,已移调);还没开始或已结束时是 null。 */
    val currentTargetMidi: Int?,
    /** 下一个要弹的音;没有下一个时是 null。 */
    val nextTargetMidi: Int?,
    /** 当前音高相对目标偏多少音分(正数 = 偏高);没有有效音高时是 null。 */
    val currentCents: Float?,
    val summary: GameSession.Summary?,
    /** 底部脚注:手部追踪状态之类的提示。 */
    val hint: String = "",
) {
    companion object {
        fun from(
            session: GameSession?,
            songTitle: String,
            difficulty: GameDifficulty,
            playable: Boolean,
            now: Float,
            hint: String = "",
        ): GameHud {
            if (session == null) {
                return GameHud(
                    songTitle = songTitle,
                    difficulty = difficulty,
                    playable = playable,
                    phase = GameSession.Phase.READY,
                    countdown = 0f,
                    score = 0,
                    combo = 0,
                    maxCombo = 0,
                    progress = 0f,
                    currentTargetMidi = null,
                    nextTargetMidi = null,
                    currentCents = null,
                    summary = null,
                    hint = hint,
                )
            }
            val songTime = session.songTimeAt(now)
            return GameHud(
                songTitle = songTitle,
                difficulty = difficulty,
                playable = playable,
                phase = session.phase,
                countdown = session.countdownRemaining,
                score = session.score,
                combo = session.combo,
                maxCombo = session.maxCombo,
                progress = session.progressAt(now),
                currentTargetMidi = session.displayTargetMidi(songTime),
                nextTargetMidi = session.upcomingTargetMidi(songTime),
                currentCents = session.currentCents,
                summary = session.summary,
                hint = hint,
            )
        }
    }
}

/**
 * 音高带（谱面）的一帧快照。
 *
 * 横轴 = 音高(高音在左、低音在右),纵深 = 时间:音符从远处往下滑,越过判定线时判定。
 */
data class GameLaneFrame(
    val lane: LaneLayout,
    val songTime: Float,
    val phase: GameSession.Phase,
    val countdown: Float,
    /** 判定线前后要画的音。 */
    val notes: List<GameSession.LaneNote>,
    /** 手当前所在的(浮点)音高;没有手时是 null。 */
    val playerMidi: Float?,
    /** 现在正在判定的音的目标音高;间歇里是 null。 */
    val activeTargetMidi: Int?,
    val currentCents: Float?,
    /** 当前难度(跑道光标按它的容差变色)。 */
    val difficulty: GameDifficulty = GameDifficulty.DEFAULT,
) {
    companion object {
        /** 判定线往远处显示几秒的音符。 */
        const val LOOKAHEAD_SECONDS = 3f

        /** 判定线往近处(已经过去的音)保留几秒,让音符滑出画面而不是突然消失。 */
        const val PAST_SECONDS = 0.4f

        fun from(
            session: GameSession?,
            playerMidi: Float?,
            now: Float,
        ): GameLaneFrame {
            if (session == null) {
                return GameLaneFrame(
                    lane = LaneLayout(48, 84),
                    songTime = 0f,
                    phase = GameSession.Phase.READY,
                    countdown = 0f,
                    notes = emptyList(),
                    playerMidi = null,
                    activeTargetMidi = null,
                    currentCents = null,
                )
            }
            val songTime = session.songTimeAt(now)
            return GameLaneFrame(
                lane = session.lane,
                songTime = songTime,
                phase = session.phase,
                countdown = session.countdownRemaining,
                notes = session.laneNotes(songTime, LOOKAHEAD_SECONDS, PAST_SECONDS),
                playerMidi = playerMidi,
                activeTargetMidi = session.displayTargetMidi(songTime),
                currentCents = session.currentCents,
                difficulty = session.difficulty,
            )
        }
    }
}
