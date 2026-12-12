package com.example.theremin.content

import com.pico.spatial.ui.platform.containers.StageStyle

/**
 * 打开演奏 Stage 时必须用的样式。
 *
 * 演奏背景固定是**真实房间**:应用不搭任何虚拟环境,只搭琴、桌子和面板。
 * 舞台灯光由 [buildThereminRig] 的 `stageLighting` 提供(一盏主光 + 一点极暗环境光),
 * 虚拟物体不会自己发光,没有主光的话琴和面板在真实房间里就是黑的。
 *
 * 为什么用 [StageStyle.Mixed]:
 * PICO 文档写明 `Progressive` 的沉浸度是把"真实环境的 VST"和"**整个 Stage 的虚拟内容**"按比例混合,
 * immersion = 0 时虚拟实体完全不渲染。它不区分"环境"和"应用内容",用户把系统沉浸度旋钮往回旋时,
 * 琴、桌子、附件面板会一起变淡甚至消失 —— 那不是"只让背景透明"。
 * `Mixed` 下真实房间始终在背后、虚拟实体始终按原样完整渲染,正是"直接用现实空间"要的效果。
 *
 * 别改回 [StageStyle.Progressive]:原因就是上面这条。
 */
val PLAY_STAGE_STYLE: StageStyle = StageStyle.Mixed
