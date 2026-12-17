package com.example.theremin

import androidx.compose.ui.unit.dp
import com.example.theremin.content.HomeVolume
import com.example.theremin.content.ScoreWindow
import com.pico.spatial.ui.foundation.dsl.Form
import com.pico.spatial.ui.foundation.dsl.WindowContainer
import com.pico.spatial.ui.foundation.dsl.WindowContainerSize
import com.example.theremin.content.PlayStage
import com.example.theremin.content.ThereminSession
import com.pico.spatial.ui.design.PicoTheme
import com.pico.spatial.ui.foundation.dsl.DefaultWindowContainer
import com.pico.spatial.ui.foundation.dsl.Immersion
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
        WindowContainer(
            id = ThereminSession.SCORE_WINDOW_ID,
            form = Form.Planar,
            defaultSize = WindowContainerSize(width = 840.dp, height = 580.dp),
            enableMaterialBackground = false,
        ) {
            PicoTheme { ScoreWindow() }
        }
        // 非默认 Stage:不自动打开,点"开始演奏"时才打开,把空间切到 Full Space
        // MR 开关只控制剧院网格。Mixed 下的系统沉浸度影响包括琴和面板在内的整个舞台。
        Stage(
            id = ThereminSession.PLAY_STAGE_ID,
            immersion = Immersion(100, 100, 100),
        ) {
            PicoTheme {
                PlayStage()
            }
        }
    }
