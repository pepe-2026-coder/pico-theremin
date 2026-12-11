package com.example.theremin.content

import android.os.Handler
import android.os.Looper
import android.util.Log
import com.example.theremin.audio.NoteNames
import com.example.theremin.audio.SongLibrary
import com.example.theremin.engine.ThereminEngine
import com.example.theremin.game.GameAutoPlayer
import com.example.theremin.game.GameCommand
import com.example.theremin.game.GameController
import com.example.theremin.game.GameSession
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
 * 和 [ThereminSystem] 分开注册:它只管游戏状态机、目标环和面板快照,不改演奏逻辑。
 * 每帧:
 *  1. 同步曲目 / 音域 / 难度;
 *  2. 消费面板动作(开始 / 重来 / 结束 / 换难度);
 *  3. 把这一帧的手部音高喂给 [GameController];
 *  4. 更新场景里的目标环和引导线;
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

    override fun update(context: SceneUpdateContext) {
        time += context.deltaTime
        val engine = ThereminSession.engine
        val refs = ThereminSession.playRefs
        val active = ThereminSession.gameMode.value &&
            ThereminSession.stageOpen.value &&
            engine != null &&
            refs?.root != null
        if (!active || engine == null) {
            if (running) stop()
            return
        }
        if (!running) {
            running = true
            nextPublishAt = 0f
            controller.setDifficulty(ThereminSession.gameDifficulty.value)
            if (GAME_AUTOPLAY_DEBUG) Log.i(TAG, "game autoplay debug is ON")
        }

        // 曲目 / 音域同步(演奏中不会被重建)
        val song = SongLibrary.select(ThereminSession.songs.value, ThereminSession.songId.value)
        controller.refresh(song, song?.title ?: "", ThereminSession.lowMidi.value, ThereminSession.highMidi.value)

        // 面板动作
        ThereminSession.gameCommand?.let { command ->
            ThereminSession.gameCommand = null
            if (command is GameCommand.SetDifficulty) {
                ThereminSession.gameDifficulty.value = command.difficulty
            }
            controller.submit(command)
        }
        if (GAME_AUTOPLAY_DEBUG && controller.phase == GameSession.Phase.READY) {
            controller.submit(GameCommand.Start)
        }

        controller.tick(context.deltaTime, playerMidi(engine))

        // 3D 斜音符跑道每帧更新(音符位置要跟手一样顺,不能等 30fps 的面板刷新)
        ThereminSession.gameRunway?.update(controller.laneFrame())

        if (controller.exitRequested) {
            controller.reset()
            ThereminSession.stopRequested.value = true
        }

        ThereminSession.gameMarkers?.update(
            engine = engine,
            targetMidi = controller.currentTargetMidi,
            enabled = controller.session != null,
        )

        if (time >= nextPublishAt) {
            publish(engine)
        }
    }

    /** 这一帧的玩家音高(浮点 MIDI);没有手 / 不在感应范围内时返回 null。 */
    private fun playerMidi(engine: ThereminEngine): Float? {
        if (GAME_AUTOPLAY_DEBUG) {
            val session = controller.session ?: return null
            return GameAutoPlayer.pitchMidi(session, controller.time)
        }
        val distance = engine.pitchDistanceM
        if (engine.pitchHandPoint == null || !distance.isFinite() || distance > engine.circuit.pitchFarM) {
            return null
        }
        val hz = engine.circuit.beatHz(distance.toDouble())
        if (!hz.isFinite() || hz < MIN_SOUNDING_HZ) return null
        return NoteNames.midiFromHz(hz).toFloat()
    }

    private fun publish(engine: ThereminEngine) {
        nextPublishAt = time + PUBLISH_INTERVAL_S
        val hud = controller.hud(hint(engine))
        mainHandler.post {
            ThereminSession.gameHud.value = hud
        }
    }

    private fun hint(engine: ThereminEngine): String {
        val tracking = ThereminSession.trackingStatus.value
        return when {
            GAME_AUTOPLAY_DEBUG -> "调试自动演奏 · $tracking"
            engine.pitchHandPoint == null -> "把手抬到音高天线旁 · $tracking"
            else -> "${ThereminSession.handSource.value} · $tracking"
        }
    }

    /** 离开游戏模式:清空这一局和面板状态(曲目/难度设置保留在会话里)。 */
    private fun stop() {
        running = false
        controller.reset()
        ThereminSession.gameMarkers?.hide()
        ThereminSession.gameRunway?.hide()
        ThereminSession.gameCommand = null
        mainHandler.post {
            ThereminSession.gameHud.value = null
        }
        Log.i(TAG, "game stopped")
    }

    private companion object {
        const val TAG = "ThereminGame"
    }
}
