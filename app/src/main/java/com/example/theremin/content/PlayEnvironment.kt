package com.example.theremin.content

import com.pico.spatial.ui.platform.containers.StageStyle

/**
 * 打开演奏 Stage 时必须用的样式,以及"虚拟环境开关"这条设计。
 *
 * 演奏时的背景是二选一的:**整座虚拟剧院**,或者**真实房间** —— 不做百分比、不做渐变。
 * 选择存在 `ThereminSession.virtualEnvironment` 里:
 * - 开:剧院完整渲染(外圈的近黑球罩把真实房间挡在外面);
 * - 关:剧院完全不渲染,只剩真实房间 —— 琴、桌子、面板始终完整可见。
 *
 * 为什么不用系统的 Progressive 沉浸度:
 * PICO 文档写明它是把"真实环境的 VST"和"**整个 Stage 的虚拟内容**"按比例混合,
 * immersion = 0 时虚拟实体完全不渲染。它不区分"虚拟环境"和"应用内容",所以用户把系统
 * 沉浸度旋钮往回旋时,琴、桌子、附件面板会跟着剧院一起淡掉 —— 这不是"切到真实环境"。
 *
 * 所以 Stage 固定用 [StageStyle.Mixed]:真实房间始终在背后、虚拟实体始终按原样完整渲染;
 * 剧院该不该出现由应用自己的开关决定([TheaterScene.setVisible] 只改剧院材质和背景灯)。
 *
 * 别改回 [StageStyle.Progressive]:那个旋钮会把琴和面板一起淡出,上面就是原因。
 */
val PLAY_STAGE_STYLE: StageStyle = StageStyle.Mixed
