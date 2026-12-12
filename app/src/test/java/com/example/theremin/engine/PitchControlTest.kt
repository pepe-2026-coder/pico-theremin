package com.example.theremin.engine

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.sqrt

/**
 * 三种音高控制方式的测距:真实距离 / 桌面 X 轴(左右)/ 桌面 Y 轴(前后)。
 *
 * 坐标系提醒:引擎里 +X 向右、+Y 向上、+Z 朝向演奏者;用户的"桌面 X 轴"就是引擎 X,
 * "桌面 Y 轴"是引擎 **Z**(前后),天线高度在引擎里是 Y、不参与轴模式的音高。
 */
class PitchControlTest {
    private val layout = ThereminLayout
    private val rodBase = layout.pitchRodBase
    private val rodTop = layout.pitchRodTop

    private fun handAt(x: Float, y: Float, z: Float) = HandSkeleton.single(Vec3(x, y, z))

    @Test
    fun `real distance is the three dimensional gap to the rod`() {
        val hand = handAt(rodBase.x + 0.10f, rodBase.y + 0.20f, 0.12f)
        val m = PitchControl.measure(PitchControlMode.REAL_DISTANCE, hand, rodBase, rodTop)!!
        // 手和杆在同一高度,最近点就在杆上同高度处,所以距离是 xy 平面里的斜边
        val expected = sqrt(0.10f * 0.10f + 0.12f * 0.12f)
        assertEquals(expected, m.distanceM, 1e-5f)
        // 真实距离时测距线直接连到手,没有那条"不参与音高"的垂线
        assertEquals(m.handPoint, m.foot)
        assertFalse(m.perpendicular)
    }

    @Test
    fun `x axis mode only counts the left right gap`() {
        val near = PitchControl.measure(
            PitchControlMode.X_AXIS,
            handAt(rodBase.x + 0.10f, rodBase.y + 0.10f, 0.02f),
            rodBase,
            rodTop,
        )!!
        // 高度和前后都变了,但 X 方向还是 10 厘米,音高不该动
        val far = PitchControl.measure(
            PitchControlMode.X_AXIS,
            handAt(rodBase.x + 0.10f, rodBase.y + 0.30f, 0.50f),
            rodBase,
            rodTop,
        )!!
        assertEquals(0.10f, near.distanceM, 1e-5f)
        assertEquals(0.10f, far.distanceM, 1e-5f)
        assertTrue(far.perpendicular)
    }

    @Test
    fun `x axis measurement line is horizontal and perpendicular to the antenna`() {
        val hand = handAt(rodBase.x + 0.25f, rodBase.y + 0.22f, 0.18f)
        val m = PitchControl.measure(PitchControlMode.X_AXIS, hand, rodBase, rodTop)!!
        // 测距线起点在天线杆上,终点在手的 x 上,中间只沿 X 走
        assertEquals(rodBase.x, m.contact.x, 1e-6f)
        assertEquals(m.contact.y, m.foot.y, 1e-6f)
        assertEquals(m.contact.z, m.foot.z, 1e-6f)
        assertEquals(m.handPoint.x, m.foot.x, 1e-6f)
        // 那条垂线正好补回不被计算的高度和前后差
        val perpendicular = AntennaGeometry.distance(m.foot, m.handPoint)
        val expected = sqrt(
            (hand.points[Joint.PALM]!!.y - m.foot.y) * (hand.points[Joint.PALM]!!.y - m.foot.y) +
                (hand.points[Joint.PALM]!!.z - m.foot.z) * (hand.points[Joint.PALM]!!.z - m.foot.z),
        )
        assertEquals(expected, perpendicular, 1e-5f)
        assertEquals(m.distanceM, AntennaGeometry.distance(m.contact, m.foot), 1e-5f)
    }

    @Test
    fun `y axis mode only counts the front back gap`() {
        // 用户说的桌面 Y 轴是前后方向 = 引擎的 Z
        val near = PitchControl.measure(
            PitchControlMode.Y_AXIS,
            handAt(rodBase.x + 0.05f, rodBase.y + 0.10f, 0.15f),
            rodBase,
            rodTop,
        )!!
        val far = PitchControl.measure(
            PitchControlMode.Y_AXIS,
            handAt(rodBase.x + 0.40f, rodBase.y + 0.35f, 0.15f),
            rodBase,
            rodTop,
        )!!
        assertEquals(0.15f, near.distanceM, 1e-5f)
        assertEquals(0.15f, far.distanceM, 1e-5f)
        assertTrue(far.perpendicular)
    }

    @Test
    fun `y axis measurement line runs along the table depth`() {
        val hand = handAt(rodBase.x + 0.20f, rodBase.y + 0.30f, 0.35f)
        val m = PitchControl.measure(PitchControlMode.Y_AXIS, hand, rodBase, rodTop)!!
        // 起点在杆上,终点只沿 Z(前后)挪:同一个 x/y
        assertEquals(m.contact.x, m.foot.x, 1e-6f)
        assertEquals(m.contact.y, m.foot.y, 1e-6f)
        assertEquals(m.handPoint.z, m.foot.z, 1e-6f)
        assertEquals(0.35f, m.distanceM, 1e-5f)
        assertEquals(m.distanceM, AntennaGeometry.distance(m.contact, m.foot), 1e-5f)
    }

    @Test
    fun `touching the antenna is zero in every axis mode`() {
        // 手正好在杆上:三种方式的距离都是 0(电路那边会钳到最高音)
        for (mode in PitchControlMode.entries) {
            val m = PitchControl.measure(mode, handAt(rodBase.x, rodBase.y + 0.2f, rodBase.z), rodBase, rodTop)
            assertNotNull(m)
            assertEquals(0f, m!!.distanceM, 1e-6f)
        }
    }

    @Test
    fun `no hand means no measurement`() {
        for (mode in PitchControlMode.entries) {
            assertNull(PitchControl.measure(mode, null, rodBase, rodTop))
        }
    }

    @Test
    fun `widened instrument keeps measuring real metres`() {
        // 加宽之后天线在更外面:轴模式的基准跟着天线走,量到的仍是真实米数
        val stretch = 1.4f
        val base = layout.pitchRodBaseAt(stretch)
        val top = layout.pitchRodTopAt(stretch)
        val hand = handAt(base.x + 0.08f, base.y + 0.2f, 0.3f)
        val x = PitchControl.measure(PitchControlMode.X_AXIS, hand, base, top)!!
        val y = PitchControl.measure(PitchControlMode.Y_AXIS, hand, base, top)!!
        assertEquals(0.08f, x.distanceM, 1e-5f)
        assertEquals(0.30f, y.distanceM, 1e-5f)
    }

    @Test
    fun `modes differ when the hand is off the measured axis`() {
        // 同一只手在三种方式下应当给出三个不同的距离 —— 手偏在所有方向上时它们不会重合
        val hand = handAt(rodBase.x + 0.12f, rodBase.y + 0.18f, 0.30f)
        val real = PitchControl.measure(PitchControlMode.REAL_DISTANCE, hand, rodBase, rodTop)!!
        val x = PitchControl.measure(PitchControlMode.X_AXIS, hand, rodBase, rodTop)!!
        val y = PitchControl.measure(PitchControlMode.Y_AXIS, hand, rodBase, rodTop)!!
        assertEquals(0.12f, x.distanceM, 1e-5f)
        assertEquals(0.30f, y.distanceM, 1e-5f)
        assertTrue(real.distanceM > x.distanceM)
        assertTrue(real.distanceM > y.distanceM)
    }
}
