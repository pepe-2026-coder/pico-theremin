package com.example.theremin.game

/**
 * 游戏难度:只影响音准容差,不改曲子、不改速度。
 *
 * [perfectCents] / [goodCents] 都是"音分"单位(1 个半音 = 100 音分):
 * 一个音在判定段里的平均绝对偏差不超过它们,并且有足够比例的采样落在容差内,
 * 才算「完美」/「良好」;否则算失误。具体规则见 [PitchJudge.NoteTally.result]。
 */
enum class GameDifficulty(
    val label: String,
    val perfectCents: Int,
    val goodCents: Int,
) {
    EASY("宽松", 30, 80),
    NORMAL("标准", 20, 50),
    HARD("严格", 10, 30),
    ;

    companion object {
        /** 默认难度:标准。 */
        val DEFAULT = NORMAL
    }
}
