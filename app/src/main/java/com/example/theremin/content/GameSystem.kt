package com.example.theremin.content

import android.os.Handler
import android.os.Looper
import android.util.Log
import com.example.theremin.audio.GameHitAudio
import com.example.theremin.audio.HitSound
import com.example.theremin.audio.NoteNames
import com.example.theremin.audio.SongLibrary
import com.example.theremin.engine.Joint
import com.example.theremin.engine.ThereminEngine
import com.example.theremin.engine.ThereminLayout
import com.example.theremin.game.GameAutoPlayer
import com.example.theremin.game.GameCommand
import com.example.theremin.game.GameController
import com.example.theremin.game.GameDifficulty
import com.example.theremin.game.GameSpeed
import com.example.theremin.game.GameDynamics
import com.example.theremin.game.GameLaneFrame
import com.example.theremin.game.GamePlayMode
import com.example.theremin.game.GameRating
import com.example.theremin.game.GameSession
import com.example.theremin.game.LaneLayout
import com.example.theremin.game.PlayArea
import com.example.theremin.game.RunwayMapper
import kotlin.math.ceil
import kotlin.math.roundToInt
import com.pico.spatial.core.ecs.SceneUpdateContext
import com.pico.spatial.core.ecs.System

/** 面板刷新间隔:约 30 帧/秒,和示波器一样。 */
private const val PUBLISH_INTERVAL_S = 0.033f

/** 低于这个频率不算出声(和面板音高读数的门限一致)。 */
private const val MIN_SOUNDING_HZ = 20.0

/**
 * 调试开关:没有手部追踪的设备(模拟器)上让 SongPerformance 的理想演奏自动喂判定。
 * 打开后进游戏模式会自动开始、自动演奏,用来验证判定/连击/结算和面板排版。发布前保持 false。
 */
internal const val GAME_AUTOPLAY_DEBUG = false

/**
 * 游戏模式的每帧驱动。
 *
 * 和 [ThereminSystem] 分开注册:它只管游戏状态机、跑道/目标环和面板快照,不改演奏逻辑。
 * 每帧:
 *  1. 同步曲目 / 音域 / 难度;
 *  2. 消费面板动作(开始 / 重来 / 结束 / 换难度);
 *  3. 把手部音高和左手波峰高度喂给 [GameController];
 *  4. 更新场景里的跑道、目标环和引导线;
 *  5. 以 30fps 把 [com.example.theremin.game.GameHud] / [com.example.theremin.game.GameLaneFrame] 发布给面板。
 *
 * 没在游戏模式 / Stage 没开 / 没有琴时自动清空状态并停下。
 */
class GameSystem : System() {
    private val controller = GameController()
    private val mainHandler = Handler(Looper.getMainLooper())
    private var time = 0f
    private var nextPublishAt = 0f
    private var running = false

    /**
     * 打击/倒计时/里程碑音效。和琴的音频线程分开:判定音不跟音高走、也不该被 POWER 开关
     * 或音量门限影响(见 [com.example.theremin.audio.GameHitAudio])。
     */
    private val hitAudio = GameHitAudio()

    /** 简单演奏时最近一次的覆盖音高:手滑出演奏区域时保留,只把门限关掉。 */
    private var lastSimplePitchHz: Double? = null

    /** 已经放过的打击/飘字事件对应到第几个音;换一局时归零。 */
    private var reportedJudgements = 0
    private var sessionSeen: GameSession? = null

    /** 倒计时上次响到第几秒 / 上一帧的阶段 / 上一帧的连击:只在变化那一刻出声。 */
    private var lastCountdownTick = -1
    private var previousPhase: GameSession.Phase? = null
    private var lastCombo = 0

    override fun update(context: SceneUpdateContext) {
        time += context.deltaTime
        val engine = ThereminSession.engine
        val refs = ThereminSession.playRefs
        val tutorial = ThereminSession.guide.value?.takeIf { it.rhythm }
        val active = ThereminSession.runwayActive &&
            ThereminSession.stageOpen.value &&
            engine != null &&
            refs?.root != null
        if (!active) {
            if (running) stop()
            return
        }
        if (!running) {
            running = true
            nextPublishAt = 0f
            controller.setDifficulty(if (tutorial != null) GameDifficulty.EASY else ThereminSession.gameDifficulty.value)
            if (GAME_AUTOPLAY_DEBUG) Log.i(TAG, "game autoplay debug is ON")
        }

        // 曲目 / 音域同步(演奏中不会被重建)
        if (tutorial != null) {
            controller.refresh(tutorial.phrase, tutorial.phrase.title, FirstLesson.LOW, FirstLesson.HIGH, GameSpeed.HALF)
        } else {
            val song = SongLibrary.select(ThereminSession.songs.value, ThereminSession.songId.value)
            controller.refresh(song, song?.title ?: "", ThereminSession.lowMidi.value, ThereminSession.highMidi.value,
                ThereminSession.gameSpeed.value)
        }

        // 面板动作
        ThereminSession.gameCommand?.let { command ->
            ThereminSession.gameCommand = null
            if (command is GameCommand.SetDifficulty) {
                ThereminSession.gameDifficulty.value = command.difficulty
                PlayPlacement.saveSession()
            }
            controller.submit(command)
        }
        if (GAME_AUTOPLAY_DEBUG && controller.phase == GameSession.Phase.READY) {
            controller.submit(GameCommand.Start)
        }

        // 演奏区域:琴身正前方、音高天线左边的这块,宽度跟着乐器加宽
        val stretch = engine.stretch
        val halfWidth = ThereminLayout.playAreaHalfWidth(stretch)
        val mode = when {
            tutorial != null -> GamePlayMode.SIMPLE
            ThereminSession.gameAdjusting.value -> GamePlayMode.REAL
            else -> ThereminSession.gamePlayMode.value
        }
        val mapper = RunwayMapper(
            playArea = PlayArea(halfWidthM = halfWidth),
            lane = controller.session?.lane ?: LaneLayout(48, 84),
            mode = mode,
        )

        val palm = engine.rightHand?.palm
        val handX = palm?.x
        var currentPlayerMidi: Float? = null
        var playerPosition: Float? = null
        var pitchOverrideHz: Double? = null
        var pitchGate: Double? = null
        if (GAME_AUTOPLAY_DEBUG) {
            currentPlayerMidi = controller.session?.let { GameAutoPlayer.pitchMidi(it, controller.time) }
            playerPosition = currentPlayerMidi?.let { mapper.positionForMidi(it.roundToInt()) }
        } else if (mode == GamePlayMode.SIMPLE) {
            // 简单演奏:右手在跑道哪一格就发哪个音;手不在琴正前方时只关声音门限,音高不跳
            if (palm != null && handX != null && mapper.playArea.containsHand(handX, palm.z)) {
                val position = mapper.positionForHandX(handX)
                val note = mapper.noteAtPosition(position)
                currentPlayerMidi = note.toFloat()
                playerPosition = position
                lastSimplePitchHz = NoteNames.hzFromMidi(note)
                pitchGate = 1.0
            } else {
                pitchGate = 0.0
            }
            pitchOverrideHz = lastSimplePitchHz
        } else {
            currentPlayerMidi = realPlayerMidi(engine)
            // 横轴按曲子音域铺开;光标显示"当前音高落在哪一格",音高来源仍是距离
            playerPosition = currentPlayerMidi?.let { mapper.positionForPlayerMidi(it) }
        }
        // 给 ThereminSystem 拿去覆盖引擎(它每帧读这两个值)
        ThereminSession.gamePitchOverrideHz = pitchOverrideHz
        ThereminSession.gamePitchGate = pitchGate

        // 只辅助音量。右手未到位时不向计分器送音高，也不显示波峰。
        val assisted = ThereminSession.autoVolume && !ThereminSession.gameAdjusting.value
        if (engine.synth.muted || (assisted && !engine.assistReady)) {
            currentPlayerMidi = null
            playerPosition = null
        }
        val volumeLevel = if (assisted) {
            controller.session?.assistedLevel(controller.time + context.deltaTime, currentPlayerMidi != null) ?: 0f
        } else GameDynamics.volumeLevel(engine.volumeDistanceM, engine.volumeActive)
        ThereminSession.gameAssistGain = if (assisted && volumeLevel > 0f) .24 + .48 * volumeLevel else 0.0

        // 无障碍:怕晕/怕闪的玩家可以在调整模式里把跑道抖动和闪光减半
        ThereminSession.gameRunway?.reduceJuice = ThereminSession.reduceJuice.value

        controller.tick(context.deltaTime, currentPlayerMidi, volumeLevel)

        // 这一帧新判出来的音 → 跑道的打击光效和飘字
        val session = controller.session
        if (session !== sessionSeen) {
            sessionSeen = session
            reportedJudgements = 0
            lastCombo = 0
            lastCountdownTick = -1
            previousPhase = session?.phase
        }
        // 倒计时滴答 / 起跑音 / 连击里程碑:也只在变化的那一刻响一次
        if (tutorial == null && !GAME_AUTOPLAY_DEBUG && session?.phase == GameSession.Phase.FINISHED &&
            previousPhase != GameSession.Phase.FINISHED) {
            PlayPlacement.bestScore(session.song.id, session.difficulty, mode, session.score)
        }
        onGameAudio(session)
        if (session == null) {
            reportedJudgements = 0
        } else {
            if (session.judgedCount < reportedJudgements) reportedJudgements = 0
            val hits = ArrayList<GameLaneFrame.Hit>(2)
            for (index in reportedJudgements until session.judgedCount) {
                val rating = session.ratingOf(index) ?: continue
                val midi = session.targetMidiOf(index)
                hits += GameLaneFrame.Hit(
                    position = mapper.positionForMidi(midi),
                    pitchClass = ((midi % 12) + 12) % 12,
                    rating = rating,
                    missReason = session.missReasonOf(index),
                    scoreGain = session.scoreGainOf(index),
                    requiredVolume = session.requiredVolumeOf(index) ?: GameDynamics.MIN_REQUIRED_VOLUME,
                )
                playHitSound(rating)
            }
            reportedJudgements = session.judgedCount
            ThereminSession.gameRunway?.update(
                GameLaneFrame.from(
                    session = session,
                    now = controller.time,
                    mapper = mapper,
                    playerPosition = playerPosition,
                    volumeLevel = volumeLevel,
                    hits = hits,
                ),
                context.deltaTime,
            )
        }

        // 3D 跑道在其他阶段(准备/结算)也要摆好宽度和隐藏状态
        if (session == null) {
            ThereminSession.gameRunway?.update(
                GameLaneFrame.from(session, controller.time, mapper, null, volumeLevel),
                context.deltaTime,
            )
        }

        if (controller.exitRequested) {
            controller.reset()
            ThereminSession.stopRequested.value = true
        }

        // 真实演奏才画"手 → 目标环":简单演奏的音高不看距离,那个环会误导
        ThereminSession.gameMarkers?.update(
            engine = engine,
            targetMidi = controller.currentTargetMidi,
            enabled = controller.session != null && mode == GamePlayMode.REAL,
        )

        if (time >= nextPublishAt) {
            publish(engine, volumeLevel)
        }
    }

    /**
     * 倒计时/起跑/连击里程碑的音效:只在这些状态真的变化的那一帧响一次。
     * 判定音跟着判出来的那一个音走(见上面的 [playHitSound]),不在这里。
     */
    private fun onGameAudio(session: GameSession?) {
        val phase = session?.phase
        if (phase != previousPhase) {
            if (phase == GameSession.Phase.PLAYING) hitAudio.playCountdown(go = true)
            if (phase != GameSession.Phase.COUNTDOWN) lastCountdownTick = -1
            previousPhase = phase
        }
        if (session != null && session.phase == GameSession.Phase.COUNTDOWN) {
            val tick = ceil(session.countdownRemaining).toInt().coerceAtLeast(1)
            if (tick != lastCountdownTick) {
                lastCountdownTick = tick
                hitAudio.playCountdown(go = false)
            }
        }
        val combo = session?.combo ?: 0
        if (combo > lastCombo && combo >= 10 && combo % 10 == 0) hitAudio.playMilestone()
        lastCombo = combo
    }

    /** 一个音判完时的那一下打击音:不同评级音色不同,闭着眼也能听出刚才打得怎么样。 */
    private fun playHitSound(rating: GameRating) {
        hitAudio.play(
            when (rating) {
                GameRating.PERFECT -> HitSound.PERFECT
                GameRating.GOOD -> HitSound.GOOD
                GameRating.MISS -> HitSound.MISS
            },
        )
    }

    /** 真实演奏:这一帧的玩家音高(浮点 MIDI);没有手 / 不在感应范围内时返回 null。 */
    private fun realPlayerMidi(engine: ThereminEngine): Float? {
        val distance = engine.pitchDistanceM
        if (engine.pitchHandPoint == null || !distance.isFinite() || distance > engine.circuit.pitchFarM) {
            return null
        }
        // 打开音高吸附时,判定也认引擎**真正发出来**的标准音:听到什么就判什么。
        // 手在两格之间时,判定用的就是吸过去的那个音,和耳朵一致。
        val hz = if (engine.soundingBeatHz.isFinite()) {
            engine.soundingBeatHz
        } else {
            engine.circuit.beatHz(distance.toDouble())
        }
        if (!hz.isFinite() || hz < MIN_SOUNDING_HZ) return null
        return NoteNames.midiFromHz(hz).toFloat()
    }

    private fun publish(engine: ThereminEngine, volumeLevel: Float) {
        nextPublishAt = time + PUBLISH_INTERVAL_S
        val requiredVolume = controller.session?.let { session ->
            val active = session.activeNoteIndex
            if (active >= 0) session.requiredVolumeOf(active) else null
        }
        val hud = controller.hud(
            hint(engine, volumeLevel, requiredVolume),
            volumeLevel,
            trackingOk = !PlayHints.trackingBroken(
                ThereminSession.trackingStatus.value,
                ThereminSession.handTrackingGranted.value,
                inFullSpace = ThereminSession.stageOpen.value,
            ),
        )
        val guide = ThereminSession.guide.value
        val frame = if (guide?.rhythm == true) {
            val session = controller.session
            hud.copy(missedNotes = (0 until hud.judgedCount).filterTo(mutableSetOf()) {
                session?.ratingOf(it) == GameRating.MISS
            })
        } else hud
        mainHandler.post {
            if (ThereminSession.guide.value === guide && ThereminSession.runwayActive)
                ThereminSession.gameHud.value = frame
        }
    }

    private fun hint(engine: ThereminEngine, volumeLevel: Float, requiredVolume: Float?): String {
        val tracking = ThereminSession.trackingStatus.value
        val granted = ThereminSession.handTrackingGranted.value
        // 翻成中文再拼:以前这里直接把 SDK 的 "DEVICE_NOT_SUPPORTED / PENDING" 塞进脚注,
        // 玩家在头显里看到一串大写英文,和共享面板的中文状态也对不上。
        val trackingText = PlayHints.trackingLabel(tracking)
        return when {
            GAME_AUTOPLAY_DEBUG -> "调试自动演奏 · $trackingText"
            PlayHints.trackingBroken(tracking, granted, ThereminSession.stageOpen.value) -> "手部追踪不可用 · 检查头显的手部追踪权限"
            engine.synth.muted -> "琴已静音 · 检查 POWER 开关"
            ThereminSession.autoVolume && !ThereminSession.gameAdjusting.value ->
                if (engine.assistReady) "单手辅助 · 右手放低收音" else "把右手抬到琴身上方 · 自动控音量"
            engine.pitchHandPoint == null -> "把手抬到琴正前方 · $trackingText"
            requiredVolume != null && !GameDynamics.volumeReaches(volumeLevel, requiredVolume) ->
                "左手抬高 · 波峰 ${(volumeLevel * 100).roundToInt()}% / ${(requiredVolume * 100).roundToInt()}%"

            else -> "${ThereminSession.handSource.value} · $trackingText"
        }
    }

    /** 离开游戏模式:清空这一局和面板状态(曲目/难度设置保留在会话里)。 */
    private fun stop() {
        running = false
        controller.reset()
        ThereminSession.gameMarkers?.hide()
        ThereminSession.gameRunway?.hide()
        ThereminSession.gameCommand = null
        ThereminSession.gamePitchOverrideHz = null
        ThereminSession.gamePitchGate = null
        ThereminSession.gameAssistGain = 0.0
        lastSimplePitchHz = null
        reportedJudgements = 0
        sessionSeen = null
        lastCombo = 0
        lastCountdownTick = -1
        previousPhase = null
        mainHandler.post {
            ThereminSession.gameHud.value = null
        }
        Log.i(TAG, "game stopped")
    }

    private companion object {
        const val TAG = "ThereminGame"
    }
}
