package com.example.theremin.engine

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class HandModelTest {
    /**
     * 造一只手:手腕在原点,手指沿 +Y 伸出。
     * @param tipReach 指尖离掌心的距离(米)。握拳约 0.02,张开约 0.14。
     */
    private fun hand(tipReach: Float): Map<Joint, Vec3> {
        val points = mutableMapOf<Joint, Vec3>()
        points[Joint.WRIST] = Vec3(0f, 0f, 0f)
        points[Joint.PALM] = Vec3(0f, 0.04f, 0f)
        val fingers = listOf(
            listOf(Joint.INDEX_METACARPAL, Joint.INDEX_PROXIMAL, Joint.INDEX_INTERMEDIATE, Joint.INDEX_DISTAL, Joint.INDEX_TIP),
            listOf(Joint.MIDDLE_METACARPAL, Joint.MIDDLE_PROXIMAL, Joint.MIDDLE_INTERMEDIATE, Joint.MIDDLE_DISTAL, Joint.MIDDLE_TIP),
            listOf(Joint.RING_METACARPAL, Joint.RING_PROXIMAL, Joint.RING_INTERMEDIATE, Joint.RING_DISTAL, Joint.RING_TIP),
            listOf(Joint.LITTLE_METACARPAL, Joint.LITTLE_PROXIMAL, Joint.LITTLE_INTERMEDIATE, Joint.LITTLE_DISTAL, Joint.LITTLE_TIP),
        )
        // 四个掌指关节横向排开,掌宽约 6 cm
        val knuckleX = listOf(-0.03f, -0.01f, 0.01f, 0.03f)
        fingers.forEachIndexed { f, joints ->
            val x = knuckleX[f]
            points[joints[0]] = Vec3(x, 0.05f, 0f)
            points[joints[1]] = Vec3(x, 0.09f, 0f)
            // 中节、远节、指尖沿 +Y 等距排开,使指尖落在 y = 0.04 + tipReach(掌心在 y = 0.04)
            val start = 0.09f
            val step = (tipReach - 0.05f) / 3f
            points[joints[2]] = Vec3(x, start + step, 0f)
            points[joints[3]] = Vec3(x, start + 2f * step, 0f)
            points[joints[4]] = Vec3(x, start + 3f * step, 0f)
        }
        return points
    }

    @Test
    fun `open hand is not a fist`() {
        assertFalse(HandSkeleton(hand(tipReach = 0.14f)).isFist())
    }

    @Test
    fun `relaxed half-curled hand is not a fist`() {
        assertFalse(HandSkeleton(hand(tipReach = 0.07f)).isFist())
    }

    @Test
    fun `curled fingertips make a fist`() {
        assertTrue(HandSkeleton(hand(tipReach = 0.02f)).isFist())
    }

    @Test
    fun `curl ratio shrinks as the hand closes`() {
        // 掌宽 6 cm;指尖在掌指关节正上方 3 cm 处,纵向离掌心 tipReach
        fun expected(reach: Float): Float = kotlin.math.sqrt(0.03f * 0.03f + reach * reach) / 0.06f
        assertEquals(expected(0.02f), HandSkeleton(hand(tipReach = 0.02f)).curlRatio()!!, 1e-3f)
        assertEquals(expected(0.14f), HandSkeleton(hand(tipReach = 0.14f)).curlRatio()!!, 1e-3f)
        assertEquals(null, HandSkeleton(emptyMap()).curlRatio())
    }

    @Test
    fun `missing joints are not a fist`() {
        val points = hand(tipReach = 0.02f).toMutableMap()
        points.remove(Joint.RING_TIP)
        assertFalse(HandSkeleton(points).isFist())
        assertFalse(HandSkeleton(emptyMap()).isFist())
    }

    @Test
    fun `nearest part of the hand is the fingertip, not the palm`() {
        // 音高天线在 x = 0 的竖线上;手在右侧,食指指尖伸向天线
        val points = hand(tipReach = 0.14f).toMutableMap()
        val shiftX = 0.10f
        val shifted = points.mapValues { (_, p) -> Vec3(p.x + shiftX, p.y, p.z) }
        // 把食指掰向天线:指尖在 x = 0.02,其余不动
        val bent = shifted.toMutableMap()
        bent[Joint.INDEX_TIP] = Vec3(0.02f, 0.18f, 0f)
        bent[Joint.INDEX_DISTAL] = Vec3(0.06f, 0.17f, 0f)

        val rodBase = Vec3(0f, 0f, 0f)
        val rodTop = Vec3(0f, 0.50f, 0f)
        val (antennaPoint, handPoint) = HandSkeleton(bent).closestToSegment(rodBase, rodTop)!!
        assertEquals(0.02f, handPoint.x, 1e-5f)
        assertEquals(0.18f, handPoint.y, 1e-5f)
        assertEquals(0f, antennaPoint.x, 1e-5f)
        assertEquals(0.18f, antennaPoint.y, 1e-5f)
    }

    @Test
    fun `single point hand measures to that point`() {
        val rodBase = Vec3(0f, 0f, 0f)
        val rodTop = Vec3(0f, 0.50f, 0f)
        val (antennaPoint, handPoint) = HandSkeleton.single(Vec3(0.05f, 0.30f, 0f)).closestToSegment(rodBase, rodTop)!!
        assertEquals(0.05f, handPoint.x, 1e-6f)
        assertEquals(0.30f, antennaPoint.y, 1e-6f)
    }

    @Test
    fun `nearest part of the hand to the ring is the fingertip`() {
        // 音量环:圆心 (0,0,0),法线 +Y,半径 0.065,水平放置
        val center = Vec3(0f, 0f, 0f)
        val normal = Vec3(0f, 1f, 0f)
        val radius = 0.065f
        // 食指指尖在环外侧 1 cm 处
        val points = hand(tipReach = 0.14f).toMutableMap()
        val shifted = points.mapValues { (_, p) -> Vec3(p.x, p.y, p.z + 0.20f) }.toMutableMap()
        shifted[Joint.INDEX_TIP] = Vec3(0f, 0f, 0.075f)
        shifted[Joint.INDEX_DISTAL] = Vec3(0f, 0f, 0.12f)

        val (ringPoint, handPoint) = HandSkeleton(shifted).closestToRing(center, normal, radius)!!
        assertEquals(0.075f, handPoint.z, 1e-5f)
        assertEquals(0.065f, ringPoint.z, 2e-3f)
    }

    @Test
    fun `volume antenna only senses the hand from above`() {
        val center = Vec3(0f, 0f, 0f)
        val normal = Vec3(0f, 1f, 0f)
        val radius = 0.065f
        val margin = 0.06f

        // 环心正上方 12 cm:认,量到的高度就是 12 cm,环上的点是环边
        val (ringPoint, handPoint) = HandSkeleton.single(Vec3(0f, 0.12f, 0f))
            .closestAboveRing(center, normal, radius, margin)!!
        assertEquals(0.12f, AntennaGeometry.heightAbovePlane(handPoint, center, normal), 1e-6f)
        assertEquals(radius, AntennaGeometry.distance(ringPoint, center), 1e-5f)

        // 环的侧面、和环一样高:从旁边靠近不算"在环上方"
        assertEquals(
            null,
            HandSkeleton.single(Vec3(0.18f, 0f, 0f)).closestAboveRing(center, normal, radius, margin),
        )
        // 环面以下:不是从上方靠近
        assertEquals(
            null,
            HandSkeleton.single(Vec3(0f, -0.05f, 0f)).closestAboveRing(center, normal, radius, margin),
        )
        // 正上方、但水平方向偏出环孔(半径 + 余量)之外
        assertEquals(
            null,
            HandSkeleton.single(Vec3(0.14f, 0.10f, 0f)).closestAboveRing(center, normal, radius, margin),
        )
        // 余量以内还算:环半径 6.5 cm + 余量 6 cm = 12.5 cm,12 cm 处在上面
        assertTrue(
            HandSkeleton.single(Vec3(0.12f, 0.10f, 0f))
                .closestAboveRing(center, normal, radius, margin) != null,
        )
    }

    @Test
    fun `lowest hand part above the loop sets the volume height`() {
        // 掌心在环心上方 20 cm,一根手指垂到 6 cm:音量由最低的指尖决定
        val hand = HandSkeleton(
            mapOf(
                Joint.PALM to Vec3(0f, 0.20f, 0f),
                Joint.MIDDLE_PROXIMAL to Vec3(0f, 0.15f, 0f),
                Joint.MIDDLE_TIP to Vec3(0.02f, 0.06f, 0f),
            ),
        )
        val center = Vec3(0f, 0f, 0f)
        val normal = Vec3(0f, 1f, 0f)
        val (_, handPoint) = hand.closestAboveRing(center, normal, 0.065f, 0.06f)!!
        assertEquals(0.06f, AntennaGeometry.heightAbovePlane(handPoint, center, normal), 1e-6f)
    }

    @Test
    fun `closest points between segments`() {
        // 十字交叉:两条线段在 (0,0,0) 附近最近
        val (a, b) = AntennaGeometry.closestBetweenSegments(
            Vec3(-1f, 0f, 0f), Vec3(1f, 0f, 0f),
            Vec3(0f, -1f, 0.5f), Vec3(0f, 1f, 0.5f),
        )
        assertEquals(0f, a.x, 1e-5f)
        assertEquals(0f, b.y, 1e-5f)
        assertEquals(0.5f, AntennaGeometry.distance(a, b), 1e-5f)

        // 平行线段:最近点不唯一,但距离正确
        val (c, d) = AntennaGeometry.closestBetweenSegments(
            Vec3(0f, 0f, 0f), Vec3(0f, 1f, 0f),
            Vec3(0.3f, 0f, 0f), Vec3(0.3f, 1f, 0f),
        )
        assertEquals(0.3f, AntennaGeometry.distance(c, d), 1e-5f)

        // 一条退化成点:原点在线段所在直线上的投影落在端点之外,所以最近点是端点 (0, 0.2, 0.4)
        val (e, f) = AntennaGeometry.closestBetweenSegments(
            Vec3(0f, 0f, 0f), Vec3(0f, 0f, 0f),
            Vec3(0f, 0.2f, 0.4f), Vec3(0f, 1f, 0.4f),
        )
        assertEquals(0.2f, f.y, 1e-5f)
        assertEquals(0.4f, f.z, 1e-5f)
        assertEquals(kotlin.math.sqrt(0.2f * 0.2f + 0.4f * 0.4f), AntennaGeometry.distance(e, f), 1e-5f)
    }
}
