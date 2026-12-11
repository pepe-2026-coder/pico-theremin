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
import com.example.theremin.engine.ThereminLayout
import com.pico.spatial.core.ecs.TransformComponent
import com.pico.spatial.core.math.Vector3
import com.pico.spatial.ui.foundation.content.SpatialView

/** 演奏时桌面的默认高度(米)。没有头部位姿可用,取 1.0 米(腰部),可以双手抓桌调整。 */
const val DEFAULT_TABLE_HEIGHT = 1.0f

/** 演奏时桌面离用户的默认距离(米),半臂远。 */
const val DEFAULT_TABLE_DISTANCE = 0.40f

/**
 * 共享空间的控制面板。高度按"控件 56dp 高、相邻控件间隔 16dp"排完之后还留一点余量。
 * 面板中心仍在桌面中心上方 0.5 米(见 HomeVolume),所以底边比原来低 7 厘米,
 * 仍在机箱顶面(桌面以上 10 厘米)之上,不会被机箱挡住。
 */
internal const val HUD_WIDTH_DP = 680
internal const val HUD_HEIGHT_DP = 760

/**
 * 演奏时的紧凑面板:只留读数和"结束演奏",不挡视野。
 * 比原来宽 70dp:四个 56dp 高的音色按钮一行约 472dp(Max 尺寸最窄 104dp 一个),两侧各留 20dp,再留一点余量;
 * 高 20dp:按钮之间的间隔。
 */
private const val PLAY_HUD_WIDTH_DP = 540
private const val PLAY_HUD_HEIGHT_DP = 460
private val PLAY_HUD_POSITION = Vector3(-0.24f, 0.46f, -0.20f)

/**
 * 演奏用的 Stage(Full Space)。
 *
 * Stage 的坐标原点是打开那一刻用户脚下所在的位置,−Z 是用户当时的正前方。
 * 这里搭一张小桌,桌面中心放在用户正前方 [DEFAULT_TABLE_DISTANCE] 米、高 [DEFAULT_TABLE_HEIGHT] 米处,
 * 特雷门琴坐在桌上。Stage 里不放别的东西。
 */
@Composable
fun PlayStage() {
    val lifecycleOwner = LocalLifecycleOwner.current
    val density = LocalDensity.current
    val hudSize = with(density) { IntSize(PLAY_HUD_WIDTH_DP.dp.roundToPx(), PLAY_HUD_HEIGHT_DP.dp.roundToPx()) }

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
            ThereminSession.playRefs?.root?.destroy()
            ThereminSession.playRefs = null
        }
    }

    SpatialView(
        modifier = Modifier.fillMaxSize(),
        attachments = {
            AttachmentPanel(ThereminSession.PLAY_HUD_PANEL_ID, size = hudSize) {
                PlayHudPanel()
            }
        },
        initial = { content, attachments ->
            val refs = ThereminSceneRefs()
            buildThereminRig(
                content,
                attachments,
                refs,
                ThereminSession.PLAY_HUD_PANEL_ID,
                columnLength = DEFAULT_TABLE_HEIGHT - ThereminLayout.TABLE_TOP_THICKNESS - ThereminLayout.BASE_THICKNESS,
                hudPosition = PLAY_HUD_POSITION,
            )
            refs.root?.components[TransformComponent::class.java]
                ?.setPosition(Vector3(0f, DEFAULT_TABLE_HEIGHT, -DEFAULT_TABLE_DISTANCE))
            ThereminSession.playRefs = refs
        },
    )
}
