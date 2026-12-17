package com.example.theremin.game

/**
 * 游戏面板发出来的动作请求。
 *
 * 面板是纯 Compose(只读 [GameHud]),动作先放进 [com.example.theremin.content.ThereminSession]
 * 的待处理队列,由 `content/GameSystem` 每帧消费 —— 这样面板不用直接持有游戏状态机。
 */
sealed interface GameCommand {
    /** 准备页点「开始」:进入 3-2-1 倒计时。 */
    data object Start : GameCommand

    /** 演奏页点「重来」或结算页点「再来一次」:清空得分,重新倒计时。 */
    data object Restart : GameCommand

    /** 结算后换曲、调整速度或辅助条件。 */
    data object Prepare : GameCommand

    /** 点「结束游戏」:和结束演奏走同一条路,回共享空间。 */
    data object Exit : GameCommand

    /** 准备页改难度:重建一局(还没开始,直接换)。 */
    data class SetDifficulty(val difficulty: GameDifficulty) : GameCommand
}
