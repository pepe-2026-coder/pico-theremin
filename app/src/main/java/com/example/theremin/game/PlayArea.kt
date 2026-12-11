package com.example.theremin.game

import com.example.theremin.audio.NoteNames
import com.example.theremin.audio.ThereminCircuit
import kotlin.math.roundToInt

/**
 * 演奏区域:音高天线旁右手横向移动的那一整段(米)。
 *
 * 音高由"手到天线的距离"决定,所以演奏区域就是 [nearM]..[farM] 这一段距离;
 * 跑道和它同宽 —— 左手边贴着天线(高音),右手边到感应范围远端(低音)。
 * 跑道上的 0..1 位置 = 手在这段区域里的位置(0 = 靠天线,1 = 最远)。
 *
 * [rodX] 是音高天线当前的 x(会随乐器加宽一起往外移,见 `ThereminLayout.pitchRodBaseAt`)。
 */
class PlayArea(
    val rodX: Float,
    val nearM: Float = 0.03f,
    val farM: Float = 0.60f,
) {
    /** 演奏区域的宽度(米):跑道也用它。 */
    val widthM: Float get() = (farM - nearM).coerceAtLeast(0.01f)

    /** 跑道中心在桌面本地坐标里的 x(米)。 */
    val centerXM: Float get() = rodX + nearM + widthM / 2f

    /** 手到天线的距离 → 演奏区域里的位置 0..1。 */
    fun normalizedForDistance(distanceM: Float): Float =
        ((distanceM - nearM) / widthM).coerceIn(0f, 1f)

    /** 手的横向位置 → 演奏区域里的位置 0..1;手在左侧(越过天线)会被夹到 0。 */
    fun normalizedForHandX(handX: Float): Float =
        ((handX - (rodX + nearM)) / widthM).coerceIn(0f, 1f)

    /** 演奏区域里的位置 0..1 → 手的横向位置(米)。 */
    fun handXFor(position: Float): Float =
        rodX + nearM + widthM * position.coerceIn(0f, 1f)
}

/**
 * 音高 ⇄ 跑道位置 的换算,按演奏模式走两套映射:
 *
 *  - [GamePlayMode.REAL]:音符画在"手该在的位置"上(电路反解出的真实距离),
 *    所以跑道上的位置和右手在演奏区域里的实际位置一一对应。
 *  - [GamePlayMode.SIMPLE]:当前曲子音域均匀铺满整条跑道(和跑道音符完全对齐),
 *    手在哪一格就发哪个音。
 */
class RunwayMapper(
    private val circuit: ThereminCircuit,
    val playArea: PlayArea,
    private val lane: LaneLayout,
    val mode: GamePlayMode,
) {
    /** 某个音高在跑道上的位置 0..1(0 = 最左/靠天线,1 = 最右/最远)。 */
    fun positionForMidi(midi: Int): Float = when (mode) {
        GamePlayMode.REAL -> playArea.normalizedForDistance(
            circuit.distanceForBeatHz(NoteNames.hzFromMidi(midi)).toFloat(),
        )

        GamePlayMode.SIMPLE -> lane.positionOf(midi)
    }

    /**
     * 右手现在在跑道上的位置 0..1。
     * 真实模式按"手到天线的距离"(音高);简单模式按手本身的横向位置。
     */
    fun positionForHand(distanceM: Float, handX: Float): Float = when (mode) {
        GamePlayMode.REAL -> playArea.normalizedForDistance(distanceM)
        GamePlayMode.SIMPLE -> playArea.normalizedForHandX(handX)
    }

    /** 简单演奏:手所在的这一格是哪个音(四舍五入到最近的半音)。 */
    fun noteAtPosition(position: Float): Int = lane.midiAtFloat(position).roundToInt()

    /** 八度参考线(C)在跑道上的位置。 */
    fun octavePositions(): List<Float> {
        val result = ArrayList<Float>(6)
        for (midi in lane.bottomMidi..lane.topMidi) {
            if (((midi % 12) + 12) % 12 != 0) continue
            result += positionForMidi(midi)
        }
        return result
    }
}
