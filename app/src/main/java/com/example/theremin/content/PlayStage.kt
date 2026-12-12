package com.example.theremin.content

import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.example.theremin.audio.SongLibrary
import com.example.theremin.engine.ThereminLayout
import com.example.theremin.game.GameCommand
import com.example.theremin.game.GameHud
import com.example.theremin.game.GameSession
import com.pico.spatial.core.ecs.TransformComponent
import com.pico.spatial.core.math.Quat
import com.pico.spatial.core.math.Vector3
import com.pico.spatial.ui.foundation.content.SpatialView

/** 演奏时桌面的默认高度(米)。没有头部位姿可用,取 1.0 米(腰部),可以双手抓桌调整。 */
const val DEFAULT_TABLE_HEIGHT = 1.0f

/**
 * 演奏时桌面中心离双脚的默认距离(米)。
 *
 * 桌面进深 0.40 米,所以桌沿只比桌面中心近 0.20 米:按 0.40 米摆的时候桌沿正好压在肚子上
 * (Stage 原点是用户双脚,离身体正面只有十几厘米),每次都得先把桌子往外拉。
 * 0.55 米时桌沿离身体还有约 0.20 米,站着手能够到两根天线,也不挡身体。
 */
const val DEFAULT_TABLE_DISTANCE = 0.55f

/** 第一次演奏(还没有存过用户调好的位置)时小桌的摆放:正前方、不转向。 */
private val DEFAULT_PLAY_POSE =
    TablePose(0f, DEFAULT_TABLE_HEIGHT, -DEFAULT_TABLE_DISTANCE, 0f)

/**
 * 共享空间的控制台:内容仍按 600×520dp 排版(内边距 28 / 24 / 20,主按钮 76dp,次按钮 56dp),
 * 但真机在 1.75 米外看这个尺寸太小,所以外框和整块内容一起放大 [HUD_UI_SCALE] 倍。
 * 放大是靠 [com.example.theremin.content.ScaledDensity] 改面板内的 density 实现的,不是简单拉伸:
 * 字和控件会重新按 1.7 倍像素渲染,不会糊。
 *
 * 为什么是 1.7 倍而不是 2 倍:共享窗口的内容区只有约 1500×1750dp,窗口上沿会把附件面板裁掉,
 * 面板上沿不能高过窗口中心 0.70 米(详见 HomeVolume 的 HUD_POSITION)。2 倍时面板高 960dp(0.77 米),
 * 只能压到乐器天线的高度才能塞进窗口;1.7 倍(884dp,约 0.71 米)还能稳稳坐在乐器上方。
 * 高度从 480 加到 520 是给设置页的「音高控制」三选一腾位置(其余间距保持不变)。
 */
internal const val HUD_WIDTH_DP = 1020

/** 演奏时人离桌面中心约 0.55 米,和摆放的默认距离一致。 */
private const val PLAY_USER_DISTANCE_M = 0.55f

/**
 * 控制台显示尺寸:排版 600×520 的 1.7 倍,即 1020×884dp。
 * 按 SDK 的 dp→米换算(1dp ≈ 0.8mm),真机上约 0.82m × 0.71m;
 * 原来的 600×480 只有 0.48m × 0.38m,1.75 米外看确实太小。
 */
internal const val HUD_HEIGHT_DP = 884

/** 共享面板的整体放大倍数;改它的时候 [HUD_WIDTH_DP] / [HUD_HEIGHT_DP] 也要跟着乘。 */
internal const val HUD_UI_SCALE = 1.7f


/**
 * 演奏时的紧凑面板:只留读数和"结束演奏",不挡视野。
 * 比原来宽 70dp:四个 56dp 高的音色按钮一行约 472dp(Max 尺寸最窄 104dp 一个),两侧各留 20dp,再留一点余量;
 * 高 40dp(460 → 500):设置页里加了「音高控制」三选一和「吸附到标准音」开关,
 * 其余间距和调音滑块各压了一点;演奏页多出来的高度由中间的弹性空白吸收。
 */
private const val PLAY_HUD_WIDTH_DP = 400
private const val PLAY_HUD_HEIGHT_DP = 500

/**
 * 演奏模式两块面板:同一距离、上沿对齐。
 * 示波器占正前方视野中线(见 [SCOPE_POSITION]),演奏面板让到左前方,不和它抢中间。
 * 演奏面板高 500dp(0.400 米),示波器高 640dp(0.512 米),所以演奏面板的中心要比示波器低 0.076 米,
 * 两块的上沿才对得齐(示波器中心 0.62 + 0.256 = 演奏面板中心 0.676 + 0.200)。
 * 横向让位:示波器半宽 0.328 米,演奏面板半宽 0.16 米,中心放 -0.55 米时两者之间还留约 0.07 米空隙。
 */
private val PLAY_HUD_POSITION = Vector3(-0.55f, 0.676f, -0.60f)

/**
 * 正前方的示波器:音高轨迹 + 波形 + 音量柱。
 * 放在视野正中央(x = 0、正对 -Z),抬头就是这块大屏;演奏面板让到左前方。
 * 别放太近:0.3 米内会占掉半个视野;0.6 米刚好能一眼看全。
 * 原来 400dp 高够用,但现在音高轨迹要标出 C2–C6 里全部 29 个自然音音名(每行约 15dp),
 * 所以加高到 640dp;加宽到 820dp 是给右侧音名标签和时间轴留余地(轨迹区约 690dp 宽)。
 */
private const val SCOPE_WIDTH_DP = 820
private const val SCOPE_HEIGHT_DP = 640
private val SCOPE_POSITION = Vector3(0f, 0.62f, -0.60f)

/**
 * 游戏模式的音高带大屏:排版 1200×460dp(真机约 0.96m × 0.37m),
 * 挂在乐器上方、正对用户;判定线在屏幕下沿,正好对着琴和右手的位置。
 * 位置和尺寸先按演奏面板推,真机不合适直接改这几个常量。
 */
private const val LANE_WIDTH_DP = 1000
private const val LANE_HEIGHT_DP = 400
private val LANE_POSITION = Vector3(0.30f, 0.78f, -0.62f)
private const val LANE_USER_DISTANCE_M = 1.2f

/** 游戏面板:比演奏面板高一点(多一行演奏模式),还在左斜前。 */
private val GAME_PANEL_POSITION = Vector3(-0.46f, 0.60f, -0.60f)

/**
 * 演奏用的 Stage(Full Space)。
 *
 * Stage 的坐标原点是打开那一刻用户脚下所在的位置,−Z 是用户当时的正前方。
 * 这里搭一张小桌,桌面中心放在用户正前方 [DEFAULT_TABLE_DISTANCE] 米、高 [DEFAULT_TABLE_HEIGHT] 米处,
 * 特雷门琴坐在桌上。用户用双手抓桌调过位置之后,下一次打开直接摆回上次调好的地方。
 * Stage 里不放别的东西。
 */
@Composable
fun PlayStage() {
    val lifecycleOwner = LocalLifecycleOwner.current
    val density = LocalDensity.current
    val hudSize = with(density) { IntSize(PLAY_HUD_WIDTH_DP.dp.roundToPx(), PLAY_HUD_HEIGHT_DP.dp.roundToPx()) }
    val scopeSize = with(density) { IntSize(SCOPE_WIDTH_DP.dp.roundToPx(), SCOPE_HEIGHT_DP.dp.roundToPx()) }
    val gameSize = with(density) {
        IntSize(GAME_PANEL_WIDTH_DP.dp.roundToPx(), GAME_PANEL_HEIGHT_DP.dp.roundToPx())
    }

    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            when (event) {
                Lifecycle.Event.ON_RESUME -> ThereminSession.stageOpen.value = true
                Lifecycle.Event.ON_STOP, Lifecycle.Event.ON_DESTROY -> ThereminSession.stageOpen.value = false
                else -> Unit
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose {
            lifecycleOwner.lifecycle.removeObserver(observer)
            ThereminSession.stageOpen.value = false
            // 演奏中途结束(还在抓桌、还在加宽)时也要把当前的状态记下来
            PlayPlacement.saveFrom(ThereminSession.playRefs?.root)
            ThereminSession.playRefs?.let { PlayPlacement.saveStretch(it.stretch) }
            PlayPlacement.saveVirtualEnvironment(ThereminSession.virtualEnvironment.value)
            PlayPlacement.savePitchControlMode(ThereminSession.pitchControlMode.value)
            PlayPlacement.savePitchSnap(ThereminSession.pitchSnap.value)
            ThereminSession.playRefs?.root?.destroy()
            ThereminSession.playRefs = null
            // 离开 Stage:游戏模式、快照和标记一起清掉,下次进控制台重新选
            ThereminSession.gameMode.value = false
            ThereminSession.gameAdjusting.value = false
            ThereminSession.gameMarkers = null
            ThereminSession.gameRunway = null
            ThereminSession.gameCommand = null
            ThereminSession.gameHud.value = null
        }
    }

    SpatialView(
        modifier = Modifier.fillMaxSize(),
        attachments = {
            // Stage 的内容在应用启动时就会被组合出来,但这时候还没挂到演奏场景里,
            // 面板会飘在共享空间的原点。所以只在 Stage 真正打开之后才声明它们。
            if (ThereminSession.stageOpen.value) {
                if (ThereminSession.gameMode.value) {
                    AttachmentPanel(ThereminSession.GAME_PANEL_ID, size = gameSize) {
                        GamePanel(
                            hud = ThereminSession.gameHud.value ?: fallbackGameHud(),
                            adjusting = ThereminSession.gameAdjusting.value,
                            playMode = ThereminSession.gamePlayMode.value,
                            onStart = { ThereminSession.gameCommand = GameCommand.Start },
                            onRestart = { ThereminSession.gameCommand = GameCommand.Restart },
                            onExit = { ThereminSession.stopRequested.value = true },
                            onDifficulty = { ThereminSession.gameCommand = GameCommand.SetDifficulty(it) },
                            onPlayMode = { ThereminSession.gamePlayMode.value = it },
                            // 曲目和自由演奏共用同一个选择:GameSystem 下一帧就按新曲子重建这一局
                            onSongSelected = { ThereminSession.songId.value = it },
                            onAdjustStart = { ThereminSession.gameAdjusting.value = true },
                            onAdjustDone = { ThereminSession.gameAdjusting.value = false },
                        )
                    }
                } else {
                    AttachmentPanel(ThereminSession.PLAY_HUD_PANEL_ID, size = hudSize) {
                        PlayHudPanel()
                    }
                    AttachmentPanel(ThereminSession.SCOPE_PANEL_ID, size = scopeSize) {
                        ScopePanel()
                    }
                }
            }
        },
        initial = { content, attachments ->
            // 上次调好的摆放;第一次演奏用默认值(正前方,不转向)
            val pose = PlayPlacement.load() ?: DEFAULT_PLAY_POSE
            val refs = ThereminSceneRefs()
            val gameMode = ThereminSession.gameMode.value
            val panels = if (gameMode) {
                listOf(
                    PanelAttachment(
                        ThereminSession.GAME_PANEL_ID,
                        GAME_PANEL_POSITION,
                        yawFacingUser(GAME_PANEL_POSITION, PLAY_USER_DISTANCE_M),
                    ),
                )
            } else {
                listOf(
                    PanelAttachment(
                        ThereminSession.PLAY_HUD_PANEL_ID,
                        PLAY_HUD_POSITION,
                        yawFacingUser(PLAY_HUD_POSITION, PLAY_USER_DISTANCE_M),
                    ),
                    PanelAttachment(
                        ThereminSession.SCOPE_PANEL_ID,
                        SCOPE_POSITION,
                        yawFacingUser(SCOPE_POSITION, PLAY_USER_DISTANCE_M),
                    ),
                )
            }
            buildThereminRig(
                content,
                attachments,
                refs,
                columnLength = pose.y - ThereminLayout.TABLE_TOP_THICKNESS - ThereminLayout.BASE_THICKNESS,
                stretch = PlayPlacement.loadStretch(),
                panels = panels,
                // 演奏时把 Stage 包成一座剧院(Mixed 样式下真实房间在背后);
                // 显不显示由「虚拟环境」开关控制,关掉就只剩真实房间。
                environment = true,
            )
            if (gameMode) {
                // 游戏模式:3D 斜音符跑道 + 手里那把琴旁的目标环/引导线
                ThereminSession.gameRunway = buildGameRunway(refs)
                ThereminSession.gameMarkers = buildGameMarkers(refs)
            }
            refs.root?.components[TransformComponent::class.java]?.apply {
                setPosition(Vector3(pose.x, pose.y, pose.z))
                setQuaternion(Quat(Vector3(0f, 1f, 0f), pose.yaw))
            }
            ThereminSession.playRefs = refs
        },
    )
}

/**
 * 面板第一帧的兜底快照:Stage 刚打开时 GameSystem 还没来得及发布第一帧,
 * 先用当前曲目/音域算一个准备页,避免面板空着或者闪一下"音域不足"。
 */
private fun fallbackGameHud(): GameHud {
    val song = SongLibrary.select(ThereminSession.songs.value, ThereminSession.songId.value)
    val difficulty = ThereminSession.gameDifficulty.value
    val playable = song != null && GameSession.prepare(
        song,
        ThereminSession.lowMidi.value,
        ThereminSession.highMidi.value,
        difficulty,
    ) != null
    return GameHud.from(
        session = null,
        songTitle = song?.title ?: "",
        difficulty = difficulty,
        playable = playable,
        now = 0f,
    )
}
