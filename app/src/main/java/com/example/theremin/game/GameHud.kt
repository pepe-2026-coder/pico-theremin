package com.example.theremin.game

/**
 * 游戏画面的一帧快照。
 *
 * [GameSession] 是可变的、每帧被 [GameSession.update] 推进的状态;
 * 面板和跑道不直接读它,而是读这里拷贝出来的一份不可变数据 ——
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
    /** 手部追踪是否正常;false 时面板底部的指示灯变红,演奏页会给出追踪故障提示。 */
    val trackingOk: Boolean = true,
    /** 最近判完的一个音(演奏页显示"上一音 完美 +120");开局前是 null。 */
    val lastJudgement: GameSession.Judgement? = null,
    /** 曲子一共多少个音,和已经判了多少个 —— 演奏页显示"剩余 N 音"。 */
    val noteCount: Int = 0,
    val judgedCount: Int = 0,
    /** 当前左手音量波峰的高度 0..1。 */
    val volumeLevel: Float = 0f,
    /** 当前目标音要求抬到的音量高度 0..1;都没有目标音时是 null。 */
    val targetVolume: Float? = null,
    /** 只在七音教学中传递判定，避免把错过的音也涂成命中。 */
    val missedNotes: Set<Int> = emptySet(),
) {
    companion object {
        fun from(
            session: GameSession?,
            songTitle: String,
            difficulty: GameDifficulty,
            playable: Boolean,
            now: Float,
            hint: String = "",
            volumeLevel: Float = 0f,
            trackingOk: Boolean = true,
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
                    volumeLevel = volumeLevel,
                    trackingOk = trackingOk,
                    lastJudgement = null,
                    noteCount = 0,
                    judgedCount = 0,
                    targetVolume = null,
                )
            }
            val songTime = session.songTimeAt(now)
            val active = session.activeNoteIndex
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
                volumeLevel = volumeLevel,
                trackingOk = trackingOk,
                lastJudgement = session.lastJudgement,
                noteCount = session.noteCount,
                judgedCount = session.judgedCount,
                targetVolume = if (active >= 0) session.requiredVolumeOf(active) else null,
            )
        }
    }
}

/**
 * 3D 斜音符跑道的一帧快照。
 *
 * 位置已经按演奏模式算好([RunwayMapper]):0 = 跑道最左(低音),
 * 1 = 最右(靠近音高天线 / 高音)。跑道宽度 = 演奏区域宽度(琴身正面那块区域),
 * 画在琴身平面的延长线上、朝演奏者抬起来。
 *
 * 每个音还带一个 [RunwayNote.requiredVolume](由谱面力度换算):音符块悬浮在跑道面上方
 * 这个高度,左手音量波峰抬到它才算击中。
 */
data class GameLaneFrame(
    val phase: GameSession.Phase,
    /** 曲子时间(秒);倒计时里是负数。 */
    val songTime: Float,
    val countdown: Float,
    val difficulty: GameDifficulty,
    /** 判定线附近要画的音符。 */
    val notes: List<RunwayNote>,
    /** 右手现在在跑道上的位置 0..1;没有手时是 null。 */
    val playerPosition: Float?,
    /** 当前目标音在跑道上的位置 0..1;准备页 / 结算页是 null。 */
    val activePosition: Float?,
    /** 八度参考线(C)的位置。 */
    val octavePositions: List<Float>,
    val currentCents: Float?,
    /** 跑道中心在桌面本地坐标里的 x(米)和宽度(米):跟着乐器加宽一起变。 */
    val laneX: Float,
    val laneWidthM: Float,
    /** 当前音域跨多少个半音(画音符条宽用)。 */
    val laneSpanSemitones: Int = 12,
    /** 左手音量波峰高度 0..1:音量波峰从跑道面升起这么高,碰到音符块才算击中。 */
    val volumeLevel: Float = 0f,
    /** 当前目标音要求的音量高度 0..1(判定线闸门和音量波峰的对照)。 */
    val requiredVolume: Float? = null,
    /** 当前连击数:跑道用它放每 10 连的里程碑扫光。 */
    val combo: Int = 0,
    /** 这一帧新判出来的音(用来放打击光效和飘字),由 GameSystem 消费后重建。 */
    val hits: List<Hit> = emptyList(),
    val secondsPerBeat: Float = .5f,
) {
    /** 跑道上的一个音。 */
    data class RunwayNote(
        val startSeconds: Float,
        val durationSeconds: Float,
        val midi: Int,
        /** 0 = C,11 = B。 */
        val pitchClass: Int,
        /** 跑道上的位置 0..1。 */
        val position: Float,
        /** 要求的音量高度 0..1:音符块悬浮的高度。 */
        val requiredVolume: Float,
    )

    /** 一个刚判完的音:位置、评级、没打中的原因,以及实际加了多少分(做数字飘字)。 */
    data class Hit(
        val position: Float,
        val pitchClass: Int,
        val rating: GameRating,
        val missReason: MissReason? = null,
        val scoreGain: Int = 0,
        val requiredVolume: Float = .5f,
    )

    companion object {
        /** 判定线往远处显示几秒的音符。 */
        const val LOOKAHEAD_SECONDS = 2.4f

        /** 判定线往近处(已经过去的音)保留几秒,让音符滑出画面而不是突然消失。 */
        const val PAST_SECONDS = 0.4f

        fun from(
            session: GameSession?,
            now: Float,
            mapper: RunwayMapper,
            playerPosition: Float?,
            volumeLevel: Float = 0f,
            hits: List<Hit> = emptyList(),
        ): GameLaneFrame {
            val playArea = mapper.playArea
            if (session == null) {
                return GameLaneFrame(
                    phase = GameSession.Phase.READY,
                    songTime = 0f,
                    countdown = 0f,
                    difficulty = GameDifficulty.DEFAULT,
                    notes = emptyList(),
                    playerPosition = null,
                    activePosition = null,
                    octavePositions = mapper.octavePositions(),
                    currentCents = null,
                    laneX = playArea.centerXM,
                    laneWidthM = playArea.widthM,
                    volumeLevel = volumeLevel,
                    hits = hits,
                )
            }
            val songTime = session.songTimeAt(now)
            val notes = session.laneNotes(songTime, LOOKAHEAD_SECONDS, PAST_SECONDS).map { note ->
                RunwayNote(
                    startSeconds = note.startSeconds,
                    durationSeconds = note.durationSeconds,
                    midi = note.midi,
                    pitchClass = note.pitchClass,
                    position = mapper.positionForMidi(note.midi),
                    requiredVolume = note.requiredVolume,
                )
            }
            val active = session.activeNoteIndex
            return GameLaneFrame(
                phase = session.phase,
                songTime = songTime,
                countdown = session.countdownRemaining,
                difficulty = session.difficulty,
                notes = notes,
                playerPosition = playerPosition,
                activePosition = session.displayTargetMidi(songTime)?.let { mapper.positionForMidi(it) },
                octavePositions = mapper.octavePositions(),
                currentCents = session.currentCents,
                laneX = playArea.centerXM,
                laneWidthM = playArea.widthM,
                laneSpanSemitones = session.lane.spanSemitones,
                volumeLevel = volumeLevel,
                requiredVolume = if (active >= 0) session.requiredVolumeOf(active) else null,
                combo = session.combo,
                secondsPerBeat = session.song.beatSeconds,
                hits = hits,
            )
        }
    }
}
