package com.example.theremin.game

import com.example.theremin.audio.ThereminCircuit

/**
 * 游戏里的"音量 = 高度"换算:左手抬得越高,音量面越高;音符块悬浮在跑道面上方,
 * 音量面够到音符块才算击中。
 *
 * 音符块的高度由曲子里的**力度**决定(`.song` 的第三段,0..1):
 *  - 有力度标记的曲子(比如《甜蜜的家》的 p/f):弱音块低、强音块高,左手要跟着力度起伏;
 *  - 没写力度的曲子:解析器统一给 1(满力度),所以所有音符块一样高,和"统一力度"一致。
 *
 * 换算关系固定在这里,跑道(画多高)、判定(要多高的音量)和面板(读数)都用这一份,
 * 改手感只改这几个常量。
 */
object GameDynamics {
    /** 最弱的音要抬到的音量高度(0..1):大约手离音量环 6 cm。 */
    const val MIN_REQUIRED_VOLUME = 0.20f

    /** 最强的音要抬到的音量高度(0..1):大约手离音量环 20 cm。 */
    const val MAX_REQUIRED_VOLUME = 0.68f

    /** 音量高度 1(手抬到音量环最远端)对应跑道面上方多少米。 */
    const val MAX_HEIGHT_M = 0.16f

    /** 判定时允许比目标音量低一点也算够(手抖、追踪延迟)。 */
    const val VOLUME_TOLERANCE = 0.03f

    /** 手离音量环多远算满音量(米),和电路里的 [ThereminCircuit.VOLUME_FAR_M] 一致。 */
    const val FULL_VOLUME_HEIGHT_M = ThereminCircuit.VOLUME_FAR_M.toFloat()

    /** 音符力度(0..1)→ 要抬到的音量高度(0..1)。 */
    fun requiredVolume(velocity: Float): Float {
        val v = velocity.coerceIn(0f, 1f)
        return MIN_REQUIRED_VOLUME + (MAX_REQUIRED_VOLUME - MIN_REQUIRED_VOLUME) * v
    }

    /** 音量高度(0..1)→ 跑道面上方的米数(音符块的高度也用这个)。 */
    fun heightM(volumeLevel: Float): Float =
        volumeLevel.coerceIn(0f, 1f) * MAX_HEIGHT_M

    /**
     * 左手在音量环上方的高度(米)→ 音量高度(0..1)。
     * 手不在环上方(或高度无效)时是 0:音量面落回跑道,不会误判成有音量。
     */
    fun volumeLevel(heightAboveRingM: Float, aboveRing: Boolean): Float {
        if (!aboveRing || !heightAboveRingM.isFinite()) return 0f
        return (heightAboveRingM / FULL_VOLUME_HEIGHT_M).coerceIn(0f, 1f)
    }

    /** 这一帧的音量够不够这个音:判定和画面(音量面碰到音符块)共用。 */
    fun volumeReaches(volumeLevel: Float, requiredVolume: Float): Boolean =
        volumeLevel >= requiredVolume - VOLUME_TOLERANCE
}
