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
}
