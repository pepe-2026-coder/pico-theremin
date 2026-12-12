package com.example.theremin.content

import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import android.content.pm.PackageManager
import android.util.Log
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.core.app.ActivityCompat
import androidx.core.content.ContextCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.example.theremin.audio.SongAssets
import com.example.theremin.engine.ThereminEngine
import com.pico.spatial.core.ecs.TransformComponent
import com.pico.spatial.core.math.Vector3
import com.pico.spatial.tracking.hand.HandTrackingProvider
import com.pico.spatial.ui.foundation.content.SpatialView
import com.pico.spatial.ui.foundation.dsl.registerSystem
import com.pico.spatial.ui.foundation.dsl.unregisterSystem
import com.pico.spatial.ui.platform.containers.LocalSpatialNavigator

private const val TAG = "Theremin"

private const val HAND_TRACKING_PERMISSION = "com.picovr.permission.HAND_TRACKING"
private const val HAND_TRACKING_REQUEST_CODE = 4101

/**
 * 共享空间窗口里,桌面中心在窗口里的高度(米),以及立柱长度。
 * 窗口放不下一整张落地桌,只放一截短桌;桌面往下放了 12 厘米,好让面板往上还有地方(见 [HUD_POSITION])。
 */
private const val SHARED_TABLE_Y = -0.37f

/**
 * 桌面到地面的立柱长度。比演奏时的 0.25 米短一点:窗口的下沿会裁掉场景,
 * 立柱太长时底座正好落在窗口外面(真机上底座会整块消失)。
 */
private const val SHARED_COLUMN_LENGTH = 0.22f

/** 共享空间里用户离窗口多远(米):体积窗口默认在正前方约 1.75 米处。 */
private const val SHARED_USER_DISTANCE_M = 1.75f


/**
 * 面板挂在乐器正上方居中。位置是相对桌面中心的(米);朝向按"用户在 1.75 米外"算,
 * 居中的一块其实不用转,留着这个函数是为了以后挪位置时自动跟着转。
 *
 * 0.665 米不是随便挑的:共享窗口的内容区约 1500×1750dp,窗口的上下沿会把附件面板裁掉
 * (在窗口坐标系里,中心往上 0.70 米就是硬边界)。面板高 884dp(约 0.71 米),
 * 中心放在 0.665 米时上沿在窗口中心上方约 0.65 米,离窗口上沿还有约 4.5 厘米;
 * 再往上就会像原来 2 倍大小那样被窗口切掉标题。
 */
private val HUD_POSITION = Vector3(0f, 0.665f, 0.06f)

private tailrec fun Context.findActivity(): Activity? = when (this) {
    is Activity -> this
    is ContextWrapper -> baseContext.findActivity()
    else -> null
}

/**
 * 共享空间里的体积窗口:一张摆着特雷门琴的小桌,加一块挂在场景里的控制面板。
 * 演奏时这个窗口会被最小化,真正的演奏在 Stage 里的小桌上进行。
 */
@Composable
fun HomeVolume() {
    val context = LocalContext.current
    val activity = remember(context) { context.findActivity() }
    val density = LocalDensity.current
    val navigator = LocalSpatialNavigator.current
    val engine = remember { ThereminEngine(context) }
    val refs = remember { ThereminSceneRefs() }
    val provider = remember { HandTrackingProvider() }
    val consoleSize = with(density) {
        IntSize(HUD_WIDTH_DP.dp.roundToPx(), HUD_HEIGHT_DP.dp.roundToPx())
    }

    val stageOpen = ThereminSession.stageOpen.value
    val stopRequested = ThereminSession.stopRequested.value

    // Stage 打开后才能最小化窗口(SDK 要求先有 Stage);演奏期间把共享空间里的窗口收起来
    LaunchedEffect(stageOpen) {
        if (stageOpen) {
            val minimized = navigator.minimizeWindowContainer()
            ThereminSession.windowMinimized.value = minimized
            Log.i(TAG, "minimizeWindowContainer: $minimized")
        } else if (ThereminSession.windowMinimized.value) {
            ThereminSession.windowMinimized.value = false
            Log.i(TAG, "restoreWindowContainer after stage closed: ${navigator.restoreWindowContainer()}")
        }
    }

    // 结束演奏:先恢复窗口(需要 Stage 还开着),再关闭 Stage
    LaunchedEffect(stopRequested) {
        if (!stopRequested) return@LaunchedEffect
        ThereminSession.stopRequested.value = false
        if (ThereminSession.windowMinimized.value) {
            ThereminSession.windowMinimized.value = false
            Log.i(TAG, "restoreWindowContainer: ${navigator.restoreWindowContainer()}")
        }
        navigator.closeStage()
    }

    DisposableEffect(Unit) {
        ThereminSession.engine = engine
        ThereminSession.songs.value = SongAssets.load(context)
        // 上次调好的音域 / 调音 / 显示 / 曲目 / 游戏难度与模式:重启后接着用
        PlayPlacement.restoreSession()
        // 上次选的「虚拟环境」开关(剧院 / 真实房间),进 Stage 前先恢复
        ThereminSession.virtualEnvironment.value = PlayPlacement.loadVirtualEnvironment()
        // 上次选的音高控制方式(真实距离 / X 轴 / Y 轴)
        ThereminSession.pitchControlMode.value = PlayPlacement.loadPitchControlMode()
        // 上次选的音高吸附开关(吸附到标准音高)
        ThereminSession.pitchSnap.value = PlayPlacement.loadPitchSnap()
        ThereminSession.refs = refs
        ThereminSession.handTrackingProvider = provider
        // 共享空间里条件不满足,start() 会返回 PENDING;进入 Full Space 后数据自动开始提供
        provider.start()
        registerSystem<ThereminSystem>()
        registerSystem<GameSystem>()
        onDispose {
            Log.i(TAG, "HomeVolume disposed")
            // 窗口销毁时兜底存一次会话设置(音域/曲目/调音/显示/难度/模式)
            PlayPlacement.saveSession()
            unregisterSystem<GameSystem>()
            unregisterSystem<ThereminSystem>()
            provider.stop()
            engine.release()
            ThereminSession.engine = null
            ThereminSession.refs = null
            ThereminSession.handTrackingProvider = null
            ThereminSession.gameMode.value = false
            ThereminSession.gameCommand = null
            ThereminSession.gameHud.value = null
            ThereminSession.gameMarkers = null
            ThereminSession.gameRunway = null
            refs.root?.destroy()
            refs.root = null
        }
    }

    // 手部追踪是运行时权限:启动时申请一次,用户允许后进入 Full Space 才能拿到手部数据
    LaunchedEffect(activity) {
        val granted = activity != null &&
            ContextCompat.checkSelfPermission(activity, HAND_TRACKING_PERMISSION) == PackageManager.PERMISSION_GRANTED
        ThereminSession.handTrackingGranted.value = granted
        if (!granted && activity != null) {
            ActivityCompat.requestPermissions(
                activity,
                arrayOf(HAND_TRACKING_PERMISSION),
                HAND_TRACKING_REQUEST_CODE,
            )
        }
    }

    // 用户从系统权限框返回时再查一次:允许了就放行,拒绝则主界面显示「未授权 · 重新申请」。
    // 只在 ON_RESUME 查、不在每次重组里弹窗,免得拒绝后一直被系统框骚扰。
    val lifecycleOwner = LocalLifecycleOwner.current
    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) {
                ThereminSession.handTrackingGranted.value = activity != null &&
                    ContextCompat.checkSelfPermission(activity, HAND_TRACKING_PERMISSION) == PackageManager.PERMISSION_GRANTED
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    // 面板上的「重新申请权限」入口:自增计数触发一次系统权限框
    val permissionRetry = ThereminSession.handTrackingRetry.value
    LaunchedEffect(permissionRetry) {
        if (permissionRetry > 0 && activity != null) {
            ActivityCompat.requestPermissions(
                activity,
                arrayOf(HAND_TRACKING_PERMISSION),
                HAND_TRACKING_REQUEST_CODE,
            )
        }
    }

    SpatialView(
        modifier = Modifier.fillMaxSize(),
        attachments = {
            AttachmentPanel(ThereminSession.SHARED_HUD_PANEL_ID, size = consoleSize) {
                HudPanel()
            }
        },
        initial = { content, attachments ->
            buildThereminRig(
                content,
                attachments,
                refs,
                columnLength = SHARED_COLUMN_LENGTH,
                // 窗口里这台跟演奏的那台一样宽:用户调宽之后回到共享空间不会看到"又变窄了"
                stretch = PlayPlacement.loadStretch(),
                panels = listOf(
                    PanelAttachment(
                        ThereminSession.SHARED_HUD_PANEL_ID,
                        HUD_POSITION,
                        yawFacingUser(HUD_POSITION, SHARED_USER_DISTANCE_M),
                    ),
                ),
            )
            refs.root?.components[TransformComponent::class.java]?.setPosition(Vector3(0f, SHARED_TABLE_Y, 0f))
        },
    )
}
