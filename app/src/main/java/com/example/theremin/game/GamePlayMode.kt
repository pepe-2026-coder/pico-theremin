package com.example.theremin.game

/**
 * 游戏里的两种演奏方式。
 *
 * 不管哪种模式,判定和计分规则都一样(音准和音量),区别只在"右手的音高从哪来":
 *  - [REAL]:真实特雷门琴 —— 音高由手到音高天线的距离决定;跑道上的音符画在它们"该有的手位"上,
 *    右手跟着音高标尺上的目标环去找音。
 *  - [SIMPLE]:简单演奏 —— 跑道就是一把"琴键":右手在跑道上的横向位置决定音高(落在哪个音符的
 *    那一格就发哪个音),完全和跑道音符对齐,不用再按距离去找。
 */
enum class GamePlayMode(
    val label: String,
    val summary: String,
) {
    REAL("真实演奏", "音高按手到天线的距离,和自由演奏一样;左手抬高波峰触碰音头"),
    SIMPLE("简单演奏", "右手横移到跑道哪一格就是哪个音;左手抬高波峰触碰音头"),
    ;

    companion object {
        val DEFAULT = SIMPLE
    }
}
