package com.example.theremin.content

import kotlin.math.PI
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** 演奏小桌摆放的取值(纯 Kotlin,不需要设备)。 */
class PlayPlacementTest {
    private val pi = PI.toFloat()

    @Test
    fun neutralDefaultsAreInRange() {
        val pose = TablePose(0f, DEFAULT_TABLE_HEIGHT, -DEFAULT_TABLE_DISTANCE, 0f).sanitized()
        assertEquals(DEFAULT_TABLE_HEIGHT, pose.heightM, 1e-6f)
        assertEquals(DEFAULT_TABLE_DISTANCE, pose.distanceM, 1e-6f)
    }

    @Test
    fun defaultDistanceLeavesRoomForTheBody() {
        // 桌面进深 0.40 米:桌沿比桌面中心近一半,0.40 米时桌沿正好贴着肚子
        val nearEdge = DEFAULT_TABLE_DISTANCE - 0.20f
        assertTrue("桌沿离双脚只有 $nearEdge 米,会和人重合", nearEdge >= 0.30f)
    }

    @Test
    fun sanitizedClampsToGrabLimits() {
        val pose = TablePose(9f, 9f, -9f, 0f).sanitized()
        assertEquals(PlayPlacement.MAX_SIDE_M, pose.x, 1e-6f)
        assertEquals(PlayPlacement.MAX_HEIGHT_M, pose.y, 1e-6f)
        assertEquals(PlayPlacement.MAX_DISTANCE_M, pose.distanceM, 1e-6f)

        val tooClose = TablePose(0f, 0f, 0f, 0f).sanitized()
        assertEquals(PlayPlacement.MIN_HEIGHT_M, tooClose.y, 1e-6f)
        assertEquals(PlayPlacement.MIN_DISTANCE_M, tooClose.distanceM, 1e-6f)
    }

    @Test
    fun nonFiniteValuesFallBack() {
        val pose = TablePose(Float.NaN, Float.POSITIVE_INFINITY, Float.NaN, Float.NaN).sanitized()
        assertEquals(0f, pose.x, 1e-6f)
        assertEquals(PlayPlacement.MIN_HEIGHT_M, pose.y, 1e-6f)
        assertEquals(PlayPlacement.MAX_DISTANCE_M, pose.distanceM, 1e-6f)
        assertEquals(0f, pose.yaw, 1e-6f)
    }

    @Test
    fun yawIsWrappedIntoMinusPiToPi() {
        assertEquals(0f, normalizeYaw(0f), 1e-6f)
        assertEquals(pi / 2f, normalizeYaw(pi / 2f), 1e-6f)
        assertEquals(pi, normalizeYaw(pi), 1e-6f)
        assertEquals(pi, normalizeYaw(-pi), 1e-6f)
        assertEquals(pi / 2f, normalizeYaw(-1.5f * pi), 1e-6f)
        assertEquals(-pi / 2f, normalizeYaw(1.5f * pi), 1e-6f)
        assertEquals(0.3f, normalizeYaw(0.3f + 8f * pi), 1e-4f)
    }

    @Test
    fun formattedPoseRoundTrips() {
        val pose = TablePose(0.12f, 1.05f, -0.62f, 0.35f).sanitized()
        assertEquals(pose, parseTablePose(formatTablePose(pose)))
    }

    @Test
    fun brokenRecordsAreRejected() {
        assertNull(parseTablePose(""))
        assertNull(parseTablePose("1,2,3"))
        assertNull(parseTablePose("1,2,3,4,5"))
        assertNull(parseTablePose("a,2,3,4"))
        assertNull(parseTablePose("1,NaN,3,4"))
    }
}
