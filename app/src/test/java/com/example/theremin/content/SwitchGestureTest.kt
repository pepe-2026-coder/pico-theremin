package com.example.theremin.content

import com.example.theremin.engine.HandModel
import com.example.theremin.engine.Vec3
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** 前面板 POWER 拨动开关的判定(纯逻辑,不需要设备)。 */
class SwitchGestureTest {
    /** 开关拨杆的转轴:面板中心偏左 21.3 cm、桌面以上 5 cm、面板前方 10.95 cm。 */
    private val pivot = Vec3(-0.213f, 0.05f, 0.1095f)

    private val pinched = HandModel.PINCH_START_RATIO - 0.1f
    private val open = HandModel.PINCH_RELEASE_RATIO + 0.2f

    /** 捏在开关上:手在面板前方 3 cm 处。 */
    private fun onSwitch(dx: Float = 0f, dy: Float = 0f, dz: Float = 0.03f) =
        Vec3(pivot.x + dx, pivot.y + dy, pivot.z + dz)

    @Test
    fun pinchOnSwitchFlipsOnce() {
        val gesture = SwitchGesture()
        assertTrue(gesture.update(onSwitch(), pinched, pivot))
        assertTrue(gesture.active)
    }

    @Test
    fun holdingPinchDoesNotFlipAgain() {
        val gesture = SwitchGesture()
        assertTrue(gesture.update(onSwitch(), pinched, pivot))
        repeat(10) {
            assertFalse(gesture.update(onSwitch(), pinched, pivot))
        }
    }

    @Test
    fun jitterAroundStartThresholdDoesNotFlipRepeatedly() {
        val gesture = SwitchGesture()
        assertTrue(gesture.update(onSwitch(), pinched, pivot))
        // 手指在捏住阈值附近抖:比例在阈值上下晃,但没松到释放阈值,不能算第二次捏
        repeat(10) {
            assertFalse(gesture.update(onSwitch(), HandModel.PINCH_START_RATIO + 0.05f, pivot))
            assertFalse(gesture.update(onSwitch(), HandModel.PINCH_START_RATIO - 0.02f, pivot))
        }
    }

    @Test
    fun releaseAndPinchAgainFlipsAgain() {
        val gesture = SwitchGesture()
        assertTrue(gesture.update(onSwitch(), pinched, pivot))
        assertFalse(gesture.update(null, open, pivot))
        assertFalse(gesture.active)
        assertTrue(gesture.update(onSwitch(), pinched, pivot))
    }

    @Test
    fun pinchAwayFromSwitchDoesNotFlip() {
        val gesture = SwitchGesture()
        // 捏在最左边的 VOLUME 旋钮上(离开关 6.3 cm):不能算拨开关
        val knob = Vec3(-0.15f, 0.05f, 0.1235f)
        assertFalse(gesture.update(knob, pinched, pivot))
        assertFalse(gesture.active)
    }

    @Test
    fun pinchBehindThePanelDoesNotFlip() {
        val gesture = SwitchGesture()
        // 手在面板后面(机箱里面)不算
        assertFalse(gesture.update(onSwitch(dz = -0.05f), pinched, pivot))
    }

    @Test
    fun pinchTooFarInFrontDoesNotFlip() {
        val gesture = SwitchGesture()
        // 手离面板 25 cm:那不是"按在开关上"
        assertFalse(gesture.update(onSwitch(dz = 0.25f), pinched, pivot))
    }

    @Test
    fun pinchStartingAwayThenMovingOntoSwitchDoesNotFlip() {
        val gesture = SwitchGesture()
        assertFalse(gesture.update(Vec3(0f, 0.2f, 0.2f), pinched, pivot))
        // 一直捏着挪到开关上:只在"开始捏"的那一刻判定,所以还是不翻
        repeat(5) {
            assertFalse(gesture.update(onSwitch(), pinched, pivot))
        }
        // 但捏着站在开关上时,开关算"正在被操作"(这段时间不出声)
        assertTrue(gesture.active)
    }

    @Test
    fun resetClearsHeldPinch() {
        val gesture = SwitchGesture()
        assertTrue(gesture.update(onSwitch(), pinched, pivot))
        gesture.reset()
        assertFalse(gesture.active)
        assertTrue(gesture.update(onSwitch(), pinched, pivot))
    }
}
