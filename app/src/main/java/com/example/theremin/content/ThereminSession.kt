package com.example.theremin.content

import androidx.compose.runtime.mutableStateOf
import com.example.theremin.audio.HeterodyneSynth
import com.example.theremin.audio.Song
import com.example.theremin.audio.SongLibrary
import com.example.theremin.audio.Timbre
import com.example.theremin.audio.ThereminCircuit
import com.example.theremin.engine.Telemetry
import com.example.theremin.game.GameCommand
import com.example.theremin.game.GameDifficulty
import com.example.theremin.game.GameHud
import com.example.theremin.game.GamePlayMode
import com.example.theremin.engine.ThereminEngine
import com.pico.spatial.tracking.hand.HandTrackingProvider

/**
 * 进程内共享的会话状态。
 *
 * 共享空间的体积窗口和演奏用的 Stage(Full Space)是两套独立的组合,靠这里互通:
 * 面板改设置、Stage 上报生命周期、每帧 System 写遥测,都落到这一个对象上。
 */
object ThereminSession {
    const val PLAY_STAGE_ID = "ThereminPlayStage"
    const val SHARED_HUD_PANEL_ID = "thereminHudShared"
    const val SCOPE_PANEL_ID = "thereminScope"
    const val PLAY_HUD_PANEL_ID = "thereminHudPlay"
    const val GAME_PANEL_ID = "thereminGamePanel"

    var engine: ThereminEngine? = null

    /** 共享空间窗口里的那台(演示用)。 */
    var refs: ThereminSceneRefs? = null

    /** Full Space 里摆在身前小桌上的那台(演奏用)。 */
    var playRefs: ThereminSceneRefs? = null

    var handTrackingProvider: HandTrackingProvider? = null

    /** 拿不到真实手部位置时,用虚拟手自动演示(只在共享空间生效)。 */
    val demoEnabled = mutableStateOf(true)

    /** 曲库(`assets/songs/` 下的 `.song` 文件),启动时由共享空间窗口读入。 */
    val songs = mutableStateOf<List<Song>>(emptyList())

    /** 当前选中的曲子 id。曲子和音色没有绑定关系。 */
    val songId = mutableStateOf(SongLibrary.DEFAULT_ID)

    val muted = mutableStateOf(false)

    /**
     * 琴前面板上的 POWER 拨动开关:OFF 时整台琴静音、指示灯灭,ON 时正常发声。
     * 开关本身在 3D 面板上(捏一下拨动,见 [SwitchGesture]),这里只是它唯一的状态源。
     */
    val powerOn = mutableStateOf(true)

    /** 当前音色:特雷门琴、二胡、小提琴、笛子。 */
    val timbre = mutableStateOf(Timbre.THEREMIN)

    /** 每种乐器录音覆盖的音域(MIDI 音符号);没有录音的音色不在里面。 */
    val sampleRanges = mutableStateOf<Map<Timbre, IntRange>>(emptyMap())
    val softening = mutableStateOf(ThereminCircuit.DEFAULT_SOFTENING_M.toFloat())

    /** 音域的最低音(MIDI 音符号,36 = C2)。 */
    val lowMidi = mutableStateOf(36)

    /** 音域的最高音(MIDI 音符号,84 = C6)。 */
    val highMidi = mutableStateOf(84)
    val brightness = mutableStateOf(HeterodyneSynth.DEFAULT_BRIGHTNESS.toFloat())

    /** 演奏 Stage 是否打开(等价于是否处于 Full Space)。 */
    val stageOpen = mutableStateOf(false)

    /** 游戏模式:控制台点「游戏模式」时置位;Stage 打开时据此决定挂哪套面板。 */
    val gameMode = mutableStateOf(false)

    /** 游戏难度;准备页改的就是它,下一局按它重建。 */
    val gameDifficulty = mutableStateOf(GameDifficulty.DEFAULT)

    /**
     * 游戏的演奏模式:真实演奏(音高按到手到天线的距离)或简单演奏(右手在跑道哪一格就是哪个音)。
     * 准备页改的就是它,下一局按它重建。
     */
    val gamePlayMode = mutableStateOf(GamePlayMode.DEFAULT)

    /** 简单演奏时由 GameSystem 每帧写入的"音高覆盖"(Hz);真实演奏时是 null。 */
    var gamePitchOverrideHz: Double? = null

    /** 简单演奏时把音量固定住(不用左手在音量环上方也出声);真实演奏时是 null。 */
    var gameVolumeOverrideGain: Double? = null

    /**
     * 游戏面板的"调整模式":这时和自由演奏完全一样 —— 可以抓桌、捏边加宽、进设置页。
     * 退出调整模式回到游戏准备页,设置就锁死(演奏中不能再改)。
     */
    val gameAdjusting = mutableStateOf(false)

    /** 面板发给游戏状态机的动作(开始 / 重来 / 结束 / 换难度),由 GameSystem 每帧消费。 */
    var gameCommand: GameCommand? = null

    /** 游戏面板要的一帧快照,GameSystem 以 30fps 写入。 */
    val gameHud = mutableStateOf<GameHud?>(null)

    /** 场景里的 3D 斜音符跑道:PlayStage 搭好后放这里,GameSystem 每帧更新。 */
    var gameRunway: GameRunway? = null

    /** 场景里的目标环和手→目标连线:PlayStage 搭好后放这里,GameSystem 每帧更新。 */
    var gameMarkers: GameMarkers? = null

    /** 演奏期间共享空间窗口是否被最小化。 */
    val windowMinimized = mutableStateOf(false)

    /** 演奏面板点了"结束演奏":由共享空间窗口负责先恢复窗口,再关闭 Stage。 */
    val stopRequested = mutableStateOf(false)

    /**
     * 右手音高连线上是否画音高标尺(每个标准音一道刻度)。
     * 演奏面板设置页里的开关,默认开:演奏时一眼能看到手停在哪个音上。
     */
    val pitchRuler = mutableStateOf(true)

    val trackingStatus = mutableStateOf("未启动")
    val handSource = mutableStateOf("无")
    val telemetry = mutableStateOf<Telemetry?>(null)
}
