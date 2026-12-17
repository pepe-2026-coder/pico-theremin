package com.example.theremin.game

import com.example.theremin.audio.Song

/**
 * 游戏模式的控制器:管一局的生命周期、面板命令、时钟和快照。
 *
 * 纯 Kotlin(不依赖 Android)。Android 侧只有一层很薄的 `content/GameSystem`:
 * 每帧拿到手部音高后调 [tick],再把 [hud] / [laneFrame] 交给面板;场景里的目标环用它给的
 * [currentTargetMidi] 反解距离。
 *
 * 曲目 / 音域 / 难度可以随时通过 [refresh] 同步 —— 演奏中不会被打断;
 * 只有在准备页或结算页才会重建一局。
 */
class GameController {
    var song: Song? = null
        private set

    var songTitle: String = ""
        private set

    var difficulty: GameDifficulty = GameDifficulty.DEFAULT
        private set

    var speed = GameSpeed.NORMAL
        private set

    var lowMidi: Int = 36
        private set

    var highMidi: Int = 84
        private set

    /** 当前这一局;曲目放不下当前音域时是 null(准备页禁用开始)。 */
    var session: GameSession? = null
        private set

    /** 当前音域能不能放下这首曲子。 */
    var playable: Boolean = false
        private set

    /** 控制器自己的时钟(秒),由 [tick] 累加。 */
    var time: Float = 0f
        private set

    /** 最近一帧的玩家音高(浮点 MIDI);没有手 / 不在感应范围时是 null。 */
    var playerMidi: Float? = null
        private set

    /** 面板点了「结束游戏」;宿主(GameSystem)看到后走结束演奏那条路。 */
    var exitRequested: Boolean = false
        private set

    private var pending: GameCommand? = null

    /** 当前阶段;还没开始过一局时是 [GameSession.Phase.READY]。 */
    val phase: GameSession.Phase
        get() = session?.phase ?: GameSession.Phase.READY

    /** 现在该对的音(目标音高);没有一局、或者已结束时是 null。 */
    val currentTargetMidi: Int?
        get() = session?.let { it.displayTargetMidi(it.songTimeAt(time)) }

    /**
     * 同步曲目 / 音域:曲目或音域变了才重建一局。
     * 演奏中(倒计时/演奏)不重建,免得把正在进行的这局打断。
     */
    fun refresh(song: Song?, songTitle: String, lowMidi: Int, highMidi: Int, speed: GameSpeed = GameSpeed.NORMAL) {
        if (phase == GameSession.Phase.COUNTDOWN || phase == GameSession.Phase.PLAYING) return
        val sameSong = this.song === song && this.speed == speed
        this.speed = speed
        val sameRange = this.lowMidi == lowMidi && this.highMidi == highMidi
        this.song = song
        this.songTitle = songTitle
        this.lowMidi = lowMidi
        this.highMidi = highMidi
        if (sameSong && sameRange && session != null) return
        rebuild()
    }

    /** 换难度:还没开始(准备页 / 结算页)时直接重建这一局。 */
    fun setDifficulty(difficulty: GameDifficulty) {
        if (this.difficulty == difficulty) return
        this.difficulty = difficulty
        if (phase == GameSession.Phase.READY || phase == GameSession.Phase.FINISHED) rebuild()
    }

    /** 面板提交一个动作;同一帧里后一个覆盖前一个。 */
    fun submit(command: GameCommand) {
        pending = command
    }

    /**
     * 每帧推进:[deltaSeconds] 来自渲染时钟,[playerMidi] 是这一帧的手部音高,
     * [volumeLevel] 是左手音量面的高度 0..1(见 [GameDynamics])。
     * 先消费命令再推进游戏时钟,这样点「开始」的同一帧就进入倒计时。
     */
    fun tick(deltaSeconds: Float, playerMidi: Float?, volumeLevel: Float = 1f) {
        time += deltaSeconds
        this.playerMidi = playerMidi
        pending?.let {
            pending = null
            handle(it)
        }
        session?.update(time, playerMidi, volumeLevel)
    }

    /** 离开游戏(结束演奏)时清空这一局,保留曲目 / 音域 / 难度设置。 */
    fun reset() {
        session = null
        playable = false
        time = 0f
        playerMidi = null
        exitRequested = false
        pending = null
    }

    /** 面板要的一帧快照。 */
    fun hud(
        hint: String = "",
        volumeLevel: Float = 0f,
        trackingOk: Boolean = true,
    ): GameHud = GameHud.from(session, songTitle, difficulty, playable, time, hint, volumeLevel, trackingOk)

    private fun handle(command: GameCommand) {
        when (command) {
            GameCommand.Start -> session?.start(time)
            GameCommand.Restart -> session?.restart(time)
            GameCommand.Prepare -> if (phase == GameSession.Phase.FINISHED) rebuild()
            GameCommand.Exit -> exitRequested = true
            is GameCommand.SetDifficulty -> setDifficulty(command.difficulty)
        }
    }

    private fun rebuild() {
        session = song?.let { GameSession.prepare(speed.score(it), lowMidi, highMidi, difficulty) }
        playable = session != null
    }
}
