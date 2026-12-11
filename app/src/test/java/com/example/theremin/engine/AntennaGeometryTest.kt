package com.example.theremin.engine

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class AntennaGeometryTest {
    private val layout = ThereminLayout

    @Test
    fun `closest point on the pitch rod lies on the rod`() {
        val hand = Vec3(0.40f, 0.10f, 0.05f)
        val contact = AntennaGeometry.closestOnSegment(hand, layout.pitchRodBase, layout.pitchRodTop)
        assertEquals(layout.pitchRodBase.x, contact.x, 1e-6f)
        assertEquals(layout.pitchRodBase.z, contact.z, 1e-6f)
        assertEquals(0.10f, contact.y, 1e-6f)
    }

    @Test
    fun `hand beyond the rod tip measures to the tip`() {
        val hand = Vec3(layout.pitchRodTop.x, layout.pitchRodTop.y + 0.23f, layout.pitchRodTop.z)
        val contact = AntennaGeometry.closestOnSegment(hand, layout.pitchRodBase, layout.pitchRodTop)
        assertEquals(layout.pitchRodTop.y, contact.y, 1e-6f)
        assertEquals(0.23f, AntennaGeometry.distance(hand, contact), 1e-5f)
    }

    @Test
    fun `instrument stands on the table top`() {
        // 坐标原点在桌面中心:机箱底面贴着桌面,音高天线从机箱顶面立起
        assertEquals(0f, layout.cabinetCenter.y - layout.cabinetSize.y / 2f, 1e-6f)
        assertEquals(layout.cabinetCenter.y + layout.cabinetSize.y / 2f, layout.pitchRodBase.y, 1e-6f)
        assertEquals(layout.cabinetCenter.y + layout.cabinetSize.y / 2f, layout.volumeLoopCenter.y, 1e-6f)
    }

    @Test
    fun `hand above the volume loop centre measures to the ring`() {
        val hand = Vec3(layout.volumeLoopCenter.x, layout.volumeLoopCenter.y + 0.10f, layout.volumeLoopCenter.z)
        val contact = AntennaGeometry.closestOnRing(
            hand,
            layout.volumeLoopCenter,
            layout.volumeLoopNormal,
            layout.volumeLoopRadius,
        )
        val expected = kotlin.math.sqrt(0.10f * 0.10f + layout.volumeLoopRadius * layout.volumeLoopRadius)
        assertEquals(expected, AntennaGeometry.distance(hand, contact), 1e-5f)
    }

    @Test
    fun `hand beside the volume loop measures the gap to the ring`() {
        val hand = Vec3(layout.volumeLoopCenter.x - 0.165f, layout.volumeLoopCenter.y, layout.volumeLoopCenter.z)
        val contact = AntennaGeometry.closestOnRing(
            hand,
            layout.volumeLoopCenter,
            layout.volumeLoopNormal,
            layout.volumeLoopRadius,
        )
        assertEquals(0.10f, AntennaGeometry.distance(hand, contact), 1e-5f)
        assertTrue(contact.x < layout.volumeLoopCenter.x)
    }

    @Test
    fun `antennas do not overlap the cabinet`() {
        val leftEdge = layout.cabinetCenter.x - layout.cabinetSize.x / 2f
        val rightEdge = layout.cabinetCenter.x + layout.cabinetSize.x / 2f
        assertTrue(layout.volumeLoopCenter.x + layout.volumeLoopRadius <= leftEdge + 1e-4f)
        assertTrue(layout.pitchRodBase.x <= rightEdge)
        assertTrue(layout.pitchRodTop.y > layout.pitchRodBase.y)
    }

    /** 加宽只把天线沿 X 往外拉:y/z 不变,杆和环自己也不变形。 */
    @Test
    fun `stretching moves antennas outwards only`() {
        val stretch = 1.3f
        val base = layout.pitchRodBaseAt(stretch)
        val top = layout.pitchRodTopAt(stretch)
        // 天线装在侧板上:离机箱边沿的距离固定,加宽时跟着边沿走
        assertEquals(
            layout.cabinetHalfWidth(stretch) - layout.pitchRodEdgeInset,
            base.x,
            1e-6f,
        )
        assertEquals(layout.pitchRodBase.y, base.y, 1e-6f)
        assertEquals(base.x, top.x, 1e-6f)
        assertEquals(layout.pitchRodTop.y, top.y, 1e-6f)
        val loop = layout.volumeLoopCenterAt(stretch)
        assertEquals(
            -(layout.cabinetHalfWidth(stretch) + layout.volumeLoopEdgeOffset),
            loop.x,
            1e-6f,
        )
        assertEquals(layout.volumeLoopCenter.y, loop.y, 1e-6f)
        // 最窄(1 倍)时必须还是原来那台琴的位置,不能因为加宽代码整体挪了
        assertEquals(layout.pitchRodBase.x, layout.pitchRodBaseAt(1f).x, 1e-6f)
        assertEquals(layout.volumeLoopCenter.x, layout.volumeLoopCenterAt(1f).x, 1e-6f)
        // 环半径不跟着放大:环还是圆的
        assertEquals(0.065f, layout.volumeLoopRadius, 1e-6f)
        assertEquals(layout.cabinetSize.x / 2f * stretch, layout.cabinetHalfWidth(stretch), 1e-6f)
    }

    /** 宽度倍数只能落在 [最窄 = 现在这台, 最宽] 之间。 */
    @Test
    fun `stretch is clamped and never narrower than the original`() {
        assertEquals(ThereminLayout.MIN_STRETCH, layout.clampStretch(0.4f), 1e-6f)
        assertEquals(ThereminLayout.MIN_STRETCH, layout.clampStretch(Float.NaN), 1e-6f)
        assertEquals(ThereminLayout.MAX_STRETCH, layout.clampStretch(9f), 1e-6f)
        assertEquals(1.2f, layout.clampStretch(1.2f), 1e-6f)
        assertEquals(1f, ThereminLayout.MIN_STRETCH, 1e-6f)
    }
}
