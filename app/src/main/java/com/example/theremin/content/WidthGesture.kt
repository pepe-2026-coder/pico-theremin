package com.example.theremin.content

import com.example.theremin.engine.ThereminLayout
import com.example.theremin.engine.Vec3
import kotlin.math.abs

/** 加宽手势里的一只手:掌心位置(桌面坐标,米)和捏合比例(见 HandSkeleton.pinchRatio)。 */
data class WidthHand(val palm: Vec3, val pinchRatio: Float)

/**
 * 双手捏住乐器左右两侧的边,往外拉 → 乐器变宽;往中间捏 → 变窄,最窄就是现在这台琴。
 *
 * 和另外两个手势不冲突:
 *  - 演奏时手掌是张开的(捏合比例 > 1);
 *  - 抓桌用的是**握拳**(四指收拢),这里要的是**捏**(拇指和食指);
 *  - 抓住桌子的时候不会开始加宽(见 [update] 的 [grabbingTable])。
 *
 * 纯逻辑、不碰场景:每帧传入两只手、当前宽度倍数和机箱半宽,返回这一帧应该用的倍数,
 * 所以可以在 JVM 上直接测。
 */
class WidthGesture {
    /** 是不是正在加宽。 */
    var active: Boolean = false
        private set

    private var startSpread = 0f
    private var startStretch = ThereminLayout.MIN_STRETCH
    private var startFrames = 0

    /**
     * 每帧调用一次。
     *
     * [left] / [right] 是两只手(掌心在**桌面坐标**里的位置 + 捏合比例);不在场传 null。
     * [stretch] 是当前宽度倍数,[halfWidth] 是机箱当前的半宽(米),用来判断手是不是捏在琴的边上。
     * [grabbingTable] 为 true 表示正在抓桌挪桌子,这时不加宽。
     *
     * 返回新的宽度倍数(已经限制在 [ThereminLayout.MIN_STRETCH] 和 [ThereminLayout.MAX_STRETCH] 之间)。
     */
    fun update(
        left: WidthHand?,
        right: WidthHand?,
        stretch: Float,
        halfWidth: Float,
        grabbingTable: Boolean = false,
    ): Float {
        val current = ThereminLayout.clampStretch(stretch)
        val pinching = left != null && right != null &&
            left.pinchRatio <= PINCH_START_RATIO && right.pinchRatio <= PINCH_START_RATIO

        if (active) {
            // 松开任意一只手(或手丢了)就结束;结束时的倍数由调用方记住
            val holding = left != null && right != null &&
                left.pinchRatio <= PINCH_RELEASE_RATIO && right.pinchRatio <= PINCH_RELEASE_RATIO
            if (!holding) {
                active = false
                return current
            }
            val spread = abs(right!!.palm.x - left!!.palm.x)
            return ThereminLayout.clampStretch(startStretch * (spread / startSpread))
        }

        if (grabbingTable) {
            startFrames = 0
            return current
        }

        val atEdges = left != null && right != null &&
            onTheEdges(left.palm, halfWidth) && onTheEdges(right.palm, halfWidth) &&
            left.palm.x < 0f && right.palm.x > 0f
        startFrames = if (pinching && atEdges) startFrames + 1 else 0
        if (startFrames < START_FRAMES) return current

        // 抓住的这一刻只记基准,宽度不变:先抓到哪就是哪
        active = true
        startFrames = 0
        startStretch = current
        startSpread = abs(right!!.palm.x - left!!.palm.x).coerceAtLeast(MIN_SPREAD_M)
        return current
    }

    /** 丢掉正在进行的加宽(结束演奏、追踪丢失时用)。 */
    fun reset() {
        active = false
        startFrames = 0
    }

    /** 手是不是捏在琴的左右边缘上(机箱两侧,离桌面不高)。 */
    private fun onTheEdges(palm: Vec3, halfWidth: Float): Boolean {
        val distanceToEdge = abs(abs(palm.x) - halfWidth)
        return distanceToEdge <= EDGE_SLACK_M &&
            palm.y in HEIGHT_MIN_M..HEIGHT_MAX_M &&
            abs(palm.z) <= DEPTH_HALF_M
    }

    private companion object {
        /** 捏住:拇指尖到食指尖的距离小于掌宽的这个比例。 */
        const val PINCH_START_RATIO = 0.45f

        /** 松开:要捏合比例回到这个值以上才算松手(比捏住宽松,防抖)。 */
        const val PINCH_RELEASE_RATIO = 0.60f

        /** 手离机箱侧边的水平距离允许范围(米):在边内侧/外侧一点都算捏住了。 */
        const val EDGE_SLACK_M = 0.12f

        /** 手的高度范围(米):机箱坐在桌面(y=0)上,顶面约 0.10 米,捏边的手在这附近。 */
        const val HEIGHT_MIN_M = -0.05f
        const val HEIGHT_MAX_M = 0.32f

        /** 手的进深范围(米):机箱进深 0.22 米,手在前后一点都算。 */
        const val DEPTH_HALF_M = 0.24f

        /** 两手距离太小(几乎捏在一起)时不做基准,免得放大倍数发散。 */
        const val MIN_SPREAD_M = 0.08f

        /** 连续满足这么多帧才开始,避免抬手时蹭到一下就把琴扯宽。 */
        const val START_FRAMES = 2
    }
}
