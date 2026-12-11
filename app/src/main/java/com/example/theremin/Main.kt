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
        Stage(id = ThereminSession.PLAY_STAGE_ID) {
            PicoTheme {
                PlayStage()
            }
        }
    }
