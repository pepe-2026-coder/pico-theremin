package com.example.theremin.game

import kotlin.math.roundToInt

/**
 * 演奏区域:琴身正前方、两只手够得着的那块空中区域(桌面本地坐标,+Z 朝向演奏者)。
 *
 * 右手在音高天线的**左边**活动 —— 所以这块区域以乐器中线左右对称,左右边界取在
 * 音高天线内侧一点,右边就是高音区(离天线近),左边是低音区。跑道就是这块平面的
 * 3D 倾斜版,两者同宽。
 *
 * 音高还是两种来源:
 *  - 真实演奏:手到音高天线的距离;
 *  - 简单演奏:右手在区域里的横向位置。
 * 两种来源最后都落到同一个"跑道位置 0..1"(0 = 最左 = 低音,1 = 最右 = 高音)。
 */
class PlayArea(
    /** 区域半宽(米):从乐器中线到音高天线内侧一点。 */
    val halfWidthM: Float,
    /** 手到天线这么近时是最高音(米)。 */
    val nearM: Float = 0.03f,
    /** 手到天线这么远时是最低音(米)。 */
    val farM: Float = 0.60f,
) {
    /** 区域宽度(米):跑道也用这个宽度。 */
    val widthM: Float get() = (halfWidthM * 2f).coerceAtLeast(0.01f)

    /** 跑道中心在桌面本地坐标里的 x:乐器中线。 */
    val centerXM: Float get() = 0f

    /** 手到音高天线的距离 → 距离比例 0(贴天线、最高音)..1(最远、最低音)。 */
    fun distanceFraction(distanceM: Float): Float =
        ((distanceM - nearM) / (farM - nearM)).coerceIn(0f, 1f)

    /**
     * 距离 → 跑道位置:0 = 最左 = 最远 = 低音,1 = 最右 = 贴天线 = 高音。
     * (手越靠右离天线越近,音越高,和真实特雷门琴一致。)
     */
    fun positionForDistance(distanceM: Float): Float = 1f - distanceFraction(distanceM)

    /** 右手横向位置 → 跑道位置:0 = 左端(低音),1 = 右端(高音)。 */
    fun positionForHandX(handX: Float): Float =
        ((handX + halfWidthM) / widthM).coerceIn(0f, 1f)

    /** 跑道位置 → 右手横向位置(米)。 */
    fun handXFor(position: Float): Float =
        -halfWidthM + widthM * position.coerceIn(0f, 1f)

    /**
     * 手是不是在"琴正前方"这块区域里。简单演奏用它挡掉手在身体侧面 / 背后时的误发音;
     * 横向留 [HAND_MARGIN_M] 余量,免得手刚到边上就断音。
     */
    fun containsHand(handX: Float, handZ: Float): Boolean =
        handX >= -halfWidthM - HAND_MARGIN_M &&
            handX <= halfWidthM + HAND_MARGIN_M &&
            handZ >= FRONT_NEAR_M &&
            handZ <= FRONT_FAR_M

    companion object {
        /**
         * 区域进深:跑道在琴外侧(桌子那一头),所以允许手一直伸到跑道远端;
         * 另外留出演奏者身前的空间,手在身体侧面或背后(更远)时才不算。
         */
        const val FRONT_NEAR_M = -0.75f
        const val FRONT_FAR_M = 0.60f

        /** 横向余量(米)。 */
        const val HAND_MARGIN_M = 0.06f
    }
}

/**
 * 音高 ⇄ 跑道位置 的换算。
 *
 * 两种演奏模式的**横轴是同一套**:当前曲子的音域均匀铺满整条跑道(左低右高),
 * 音符块按谱面音高铺开,不会因为当前音域比曲子宽就挤成一团。
 * 区别只在音高从哪来:
 *  - [GamePlayMode.REAL]:音高仍由手到音高天线的距离决定(自由演奏那套),
 *    右手跟着音高标尺上的目标环找音;跑道上的光标显示当前音高落在横轴的哪一格。
 *  - [GamePlayMode.SIMPLE]:音高直接由右手横向位置决定,手在哪一格就发哪个音。
 */
class RunwayMapper(
    val playArea: PlayArea,
    private val lane: LaneLayout,
    val mode: GamePlayMode,
) {
    /** 某个音高在跑道上的位置 0..1(0 = 最左/低音,1 = 最右/高音)。 */
    fun positionForMidi(midi: Int): Float = lane.positionOf(midi)

    /** 浮点音高在跑道上的位置:真实演奏的光标用它显示"我现在在横轴哪一格"。 */
    fun positionForPlayerMidi(midi: Float): Float = lane.positionOfFloat(midi)

    /** 简单演奏:右手横向位置 → 跑道位置 0..1。 */
    fun positionForHandX(handX: Float): Float = playArea.positionForHandX(handX)

    /** 简单演奏:手横移到的这一格是哪个音(四舍五入到最近的半音)。 */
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
