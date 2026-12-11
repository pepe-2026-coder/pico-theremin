package com.example.theremin.content

import com.example.theremin.engine.HandModel
import com.example.theremin.engine.Vec3
import kotlin.math.abs

/**
 * 前面板上的 POWER 拨动开关:拇指和食指在开关附近捏一下,开关翻一次。
 *
 * 为什么用"捏"而不是"碰一下":
 *  - 演奏时手掌是张开的(捏合比例 > 1),手指只会靠近天线,不会捏;
 *  - 加宽用的是"双手捏在机箱左右边缘",这里只有一只手、位置在面板中央偏左,不会撞上;
 *  - 抓桌用的是握拳(四指收拢),和捏也不冲突。
 *
 * 捏住和松开用两个不同的阈值([HandModel.PINCH_START_RATIO] / [HandModel.PINCH_RELEASE_RATIO]):
 * 手指在阈值附近抖动时不会反复"捏住—松开—捏住",也就不会连着翻好几次。
 *
 * 纯逻辑、不碰场景:每帧传入捏合比例和捏住时的接触点,返回这一帧是不是刚好翻转了一次;
 * 开关转轴的位置由场景建好时记下来传进来。所以可以在 JVM 上直接做单元测试。
 */
class SwitchGesture {
    /** 手正捏在开关附近:这段时间算"在操作开关",不出声,也不抓桌、不加宽。 */
    var active: Boolean = false
        private set

    private var pinching = false

    /**
     * 每帧调用一次。
     *
     * [pinchPoint] 是捏住时的接触点(没捏着传 null),[pinchRatio] 是捏合比例(两只手取较小的),
     * [pivot] 是开关拨杆的转轴。
     * 只在"开始捏"的那一帧翻转:一直捏着不放不会连续翻,松手再捏才会翻下一次。
     */
    fun update(pinchPoint: Vec3?, pinchRatio: Float?, pivot: Vec3): Boolean {
        val wasPinching = pinching
        // 迟滞:已经捏着时要松到更大的比例才算松开
        val nowPinching = when {
            pinchRatio == null -> false
            wasPinching -> pinchRatio <= HandModel.PINCH_RELEASE_RATIO
            else -> pinchRatio <= HandModel.PINCH_START_RATIO
        }
        pinching = nowPinching
        active = nowPinching && pinchPoint != null && nearSwitch(pinchPoint, pivot)
        if (!nowPinching || wasPinching) return false
        return active
    }

    /** 丢掉正在进行的操作(离开演奏、手部追踪丢失时用)。 */
    fun reset() {
        active = false
        pinching = false
    }

    companion object {
        /**
         * 开关左右 / 上下的容差(米)。
         * 面板上离开关最近的旋钮(最左边的 VOLUME)在 6.3 cm 外,所以横向容差必须明显小于 6.3 cm,
         * 否则捏旋钮会被当成捏开关。
         */
        const val PICK_HALF_WIDTH_M = 0.04f
        const val PICK_HALF_HEIGHT_M = 0.045f

        /** 手在面板前方多远还认(面板朝 +Z):允许手在面板前面 0~16 cm 处捏,不必真的贴上去。 */
        const val DEPTH_BEHIND_M = 0.03f
        const val DEPTH_AHEAD_M = 0.16f

        /** 捏合点是不是落在开关上(面板平面内一小块范围 + 前方一段深度)。 */
        fun nearSwitch(point: Vec3, pivot: Vec3): Boolean {
            val dz = point.z - pivot.z
            return abs(point.x - pivot.x) <= PICK_HALF_WIDTH_M &&
                abs(point.y - pivot.y) <= PICK_HALF_HEIGHT_M &&
                dz >= -DEPTH_BEHIND_M && dz <= DEPTH_AHEAD_M
        }
    }
}
