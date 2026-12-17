package com.example.theremin.content

import com.pico.spatial.ui.platform.containers.StageStyle

/**
 * 保持 Mixed + 100%：在真实房间上叠加琴和面板，关闭 MR 模式时显示剧院网格。
 * Progressive 会连琴和面板一起淡出。剧院随 Stage 加载一次，退出即随场景释放。
 */
val PLAY_STAGE_STYLE: StageStyle = StageStyle.Mixed
