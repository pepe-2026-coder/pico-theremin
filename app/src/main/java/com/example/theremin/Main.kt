package com.example.theremin

import com.example.theremin.content.HomeVolume
import com.example.theremin.content.PlayStage
import com.example.theremin.content.ThereminSession
import com.pico.spatial.ui.design.PicoTheme
import com.pico.spatial.ui.foundation.dsl.DefaultWindowContainer
import com.pico.spatial.ui.foundation.dsl.SpatialAppScope
import com.pico.spatial.ui.foundation.dsl.Stage

fun mainApp(scope: SpatialAppScope) =
    with(scope) {
        // 默认容器:共享空间里的体积窗口,特雷门琴摆在这里
        DefaultWindowContainer {
            PicoTheme {
                HomeVolume()
            }
        }
        // 非默认 Stage:不自动打开,点"开始演奏"时才打开,把空间切到 Full Space
        // 样式在 openStage() 时传 Mixed(见 PLAY_STAGE_STYLE):真实房间始终可见,虚拟内容完整渲染,
        // 背景由应用自己的「虚拟环境」开关在剧院/真实房间之间切。不能用 Progressive 的沉浸度 ——
        // 那是整个 Stage 的混合比例,会连琴和面板一起淡掉,原因见 PlayEnvironment.kt。
        Stage(id = ThereminSession.PLAY_STAGE_ID) {
            PicoTheme {
                PlayStage()
            }
        }
    }
