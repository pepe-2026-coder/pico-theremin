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

/** 共享空间窗口里,桌面中心在窗口里的高度(米),以及立柱长度。窗口放不下一整张落地桌,只放一截短桌。 */
private const val SHARED_TABLE_Y = -0.25f
private const val SHARED_COLUMN_LENGTH = 0.25f

/** 共享空间里用户离窗口多远(米):体积窗口默认在正前方约 1.75 米处。 */
private const val SHARED_USER_DISTANCE_M = 1.75f

/** 在"朝向用户"的基础上再多转多少(弧度),两块面板一正一反,围成弧形。 */
private const val CONSOLE_EXTRA_YAW = 0.16f

/**
 * 两块面板围在用户面前:控制台在左边、按钮面板在右边,各自向用户转过去一点,
 * 形成一个浅浅的弧形(cockpit),而不是并排贴在同一张平面上。
 * 位置是相对桌面中心的(米);朝向按"用户在两米外"来算,转多了会歪到读不了。
 */
private val CONSOLE_POSITION = Vector3(-0.34f, 0.38f, 0.10f)
private val ACTIONS_POSITION = Vector3(0.30f, 0.44f, -0.02f)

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
    val actionsSize = with(density) { IntSize(ACTIONS_WIDTH_DP.dp.roundToPx(), ACTIONS_HEIGHT_DP.dp.roundToPx()) }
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
        ThereminSession.refs = refs
        ThereminSession.handTrackingProvider = provider
        // 共享空间里条件不满足,start() 会返回 PENDING;进入 Full Space 后数据自动开始提供
        provider.start()
        registerSystem<ThereminSystem>()
        onDispose {
            Log.i(TAG, "HomeVolume disposed")
            unregisterSystem<ThereminSystem>()
            provider.stop()
            engine.release()
            ThereminSession.engine = null
            ThereminSession.refs = null
            ThereminSession.handTrackingProvider = null
            refs.root?.destroy()
            refs.root = null
        }
    }

    // 手部追踪是运行时权限:启动时申请一次,用户允许后进入 Full Space 才能拿到手部数据
    LaunchedEffect(activity) {
        if (activity != null &&
            ContextCompat.checkSelfPermission(activity, HAND_TRACKING_PERMISSION) != PackageManager.PERMISSION_GRANTED
        ) {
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
                ConsolePanel()
            }
            AttachmentPanel(ThereminSession.ACTIONS_PANEL_ID, size = actionsSize) {
                ActionsPanel()
            }
        },
        initial = { content, attachments ->
            buildThereminRig(
                content,
                attachments,
                refs,
                columnLength = SHARED_COLUMN_LENGTH,
                panels = listOf(
                    PanelAttachment(
                        ThereminSession.SHARED_HUD_PANEL_ID,
                        CONSOLE_POSITION,
                        // 比"严格朝向用户"多转一点,让两块面板围成一个浅弧形
                        yawFacingUser(CONSOLE_POSITION, SHARED_USER_DISTANCE_M) + CONSOLE_EXTRA_YAW,
                    ),
                    PanelAttachment(
                        ThereminSession.ACTIONS_PANEL_ID,
                        ACTIONS_POSITION,
                        yawFacingUser(ACTIONS_POSITION, SHARED_USER_DISTANCE_M) - CONSOLE_EXTRA_YAW,
                    ),
                ),
            )
            refs.root?.components[TransformComponent::class.java]?.setPosition(Vector3(0f, SHARED_TABLE_Y, 0f))
        },
    )
}
