package com.example.theremin.content

import com.example.theremin.engine.ThereminLayout
import com.example.theremin.engine.Vec3
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** 双手捏住琴边加宽的判定(纯逻辑,不需要设备)。 */
class WidthGestureTest {
    /** 宽度 1.25 倍时,机箱半宽 = 0.26 * 1.25。 */
    private val halfWidth = ThereminLayout.cabinetSize.x / 2f * 1.25f

    private fun hand(x: Float, pinch: Float = PINCHED, y: Float = 0.12f, z: Float = 0f) =
        WidthHand(Vec3(x, y, z), pinch)

    private fun startGesture(
        gesture: WidthGesture,
        stretch: Float = 1.25f,
        spread: Float = halfWidth * 2f,
    ): Float {
        var now = stretch
        repeat(2) {
            now = gesture.update(
                left = hand(-spread / 2f),
                right = hand(spread / 2f),
                stretch = now,
                halfWidth = halfWidth,
            )
        }
        return now
    }

    @Test
    fun pinchingBothEdgesStartsWithoutChangingWidth() {
        val gesture = WidthGesture()
        val stretch = startGesture(gesture)
        assertTrue(gesture.active)
        // 抓住的那一刻先抓到哪就是哪:宽度一点没变
        assertEquals(1.25f, stretch, 1e-5f)
    }

    @Test
    fun pullingApartWidensWithTheSameRatio() {
        val gesture = WidthGesture()
        val start = startGesture(gesture)
        val spread0 = halfWidth * 2f
        val widened = gesture.update(
            left = hand(-spread0 * 0.55f),
            right = hand(spread0 * 0.55f),
            stretch = start,
            halfWidth = halfWidth,
        )
        assertEquals(start * 1.1f, widened, 1e-4f)
    }

    @Test
    fun pushingTogetherStopsAtTheOriginalWidth() {
        val gesture = WidthGesture()
        val start = startGesture(gesture)
        val spread0 = halfWidth * 2f
        val narrowed = gesture.update(
            left = hand(-spread0 * 0.2f),
            right = hand(spread0 * 0.2f),
            stretch = start,
            halfWidth = halfWidth,
        )
        // 最窄就是现在这台琴的宽度
        assertEquals(ThereminLayout.MIN_STRETCH, narrowed, 1e-5f)
    }

    @Test
    fun wideningStopsAtTheMaximum() {
        val gesture = WidthGesture()
        val start = startGesture(gesture)
        val spread0 = halfWidth * 2f
        val widened = gesture.update(
            left = hand(-spread0 * 3f),
            right = hand(spread0 * 3f),
            stretch = start,
            halfWidth = halfWidth,
        )
        assertEquals(ThereminLayout.MAX_STRETCH, widened, 1e-5f)
    }

    @Test
    fun openHandsDoNotStartIt() {
        val gesture = WidthGesture()
        val spread = halfWidth * 2f
        repeat(5) {
            gesture.update(hand(-spread / 2f, pinch = 1.2f), hand(spread / 2f, pinch = 1.2f), 1.25f, halfWidth)
        }
        assertFalse(gesture.active)
    }

    @Test
    fun handsAwayFromTheEdgesDoNotStartIt() {
        val gesture = WidthGesture()
        // 在琴的正前方、离两侧边缘很远:是在演奏,不是在捏边
        repeat(5) {
            gesture.update(hand(-0.05f), hand(0.05f), 1.25f, halfWidth)
        }
        assertFalse(gesture.active)
    }

    @Test
    fun oneHandOnlyDoesNotStartIt() {
        val gesture = WidthGesture()
        repeat(5) {
            gesture.update(hand(-halfWidth), right = null, stretch = 1.25f, halfWidth = halfWidth)
        }
        assertFalse(gesture.active)
    }

    @Test
    fun grabbingTheTableBlocksWidening() {
        val gesture = WidthGesture()
        val spread = halfWidth * 2f
        repeat(5) {
            gesture.update(
                left = hand(-spread / 2f),
                right = hand(spread / 2f),
                stretch = 1.25f,
                halfWidth = halfWidth,
                grabbingTable = true,
            )
        }
        assertFalse(gesture.active)
    }

    @Test
    fun releasingEndsTheGesture() {
        val gesture = WidthGesture()
        startGesture(gesture)
        assertTrue(gesture.active)
        gesture.update(hand(-halfWidth, pinch = 1.2f), hand(halfWidth), 1.3f, halfWidth)
        assertFalse(gesture.active)
    }

    private companion object {
        /** 捏住时拇指尖到食指尖约 0.3 掌宽。 */
        const val PINCHED = 0.3f
    }
}
