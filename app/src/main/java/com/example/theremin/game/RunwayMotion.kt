package com.example.theremin.game

import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.exp

/** 视觉层的时间和形状。与音高、音量和计分的采样分开，避免平滑引入判定延迟。 */
internal object RunwayMotion {
    /** 从峰顶到边缘的半个余弦周期。两端切线水平，收进台面时不出现硬折角。 */
    fun envelope(distance: Float): Float =
        (0.5 + 0.5 * cos(PI * distance.coerceIn(-1f, 1f))).toFloat()

    /** 时间常数以秒表示，在不同刷新率下有相同的跟随手感。 */
    fun approach(value: Float, target: Float, dt: Float, seconds: Float): Float =
        value + (target - value) * (1f - exp(-dt.coerceAtLeast(0f) / seconds))

    /** 只裁掉判定线之前和远端之后的部分，长音的头一直停在判定线上直到收音。 */
    data class Span(val head: Float, val tail: Float)

    fun visibleSpan(start: Float, duration: Float, now: Float): Span? {
        val head = (start - now).coerceAtLeast(0f)
        val tail = (start + duration - now).coerceAtMost(GameLaneFrame.LOOKAHEAD_SECONDS)
        return if (tail > head) Span(head, tail) else null
    }

    /** 每个拍点与音符以相同速度到达判定线。 */
    fun secondsToBeat(now: Float, secondsPerBeat: Float): Float =
        (-now).mod(secondsPerBeat)
}
