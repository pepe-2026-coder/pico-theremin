package com.example.theremin.content

import com.pico.spatial.core.math.Quat
import com.pico.spatial.core.math.Vector3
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

    /**
     * 四元数取出来的朝向必须还是弧度:SDK 的 EulerAngles 是度,
     * 曾经直接当弧度用,结果每抓一次桌就跳一个角度。
     */
    @Test
    fun quaternionYawIsReadBackInRadians() {
        for (yaw in listOf(0f, 0.3f, 1f, 2.4f, -0.7f, -2.6f)) {
            val quaternion = Quat(Vector3(0f, 1f, 0f), yaw)
            assertEquals(yaw, yawRadians(quaternion), 1e-3f)
        }
    }

    /** 抓住的那一刻角度没变,桌子就不该转 —— 这正是"每次抓都自动转个角度"的反例。 */
    @Test
    fun grabbingDoesNotRotateTheTable() {
        for (rigYaw in listOf(0f, 0.4f, -1.1f, 2.9f)) {
            for (angle in listOf(-pi + 0.1f, -0.8f, 0f, 1.2f, pi - 0.1f)) {
                assertEquals(rigYaw, grabYaw(rigYaw, angle, angle), 1e-5f)
            }
        }
    }

    /** 拧过死区之后,桌子按"拧了多少"连续地转,来回拧回原位也回原位。 */
    @Test
    fun twistingBeyondTheDeadzoneRotatesTheTable() {
        val twist = 0.5f
        val rotated = grabYaw(0f, 0.2f, 0.2f + twist)
        assertEquals(-(twist - GRAB_ROTATE_DEADZONE_RAD), rotated, 1e-5f)
        // 反方向拧:角度对称
        assertEquals(-rotated, grabYaw(0f, 0.2f, 0.2f - twist), 1e-5f)
        // 拧回抓取时的角度:回到抓取时的朝向
        assertEquals(0f, grabYaw(0f, 0.2f, 0.2f), 1e-5f)
    }

    /** 死区以内(手抖、抬高度时连线漂几度)桌子不动。 */
    @Test
    fun smallTwistInsideDeadzoneIsIgnored() {
        val rigYaw = 0.7f
        val jitter = GRAB_ROTATE_DEADZONE_RAD * 0.9f
        assertEquals(rigYaw, grabYaw(rigYaw, 0.1f, 0.1f + jitter), 1e-5f)
        assertEquals(rigYaw, grabYaw(rigYaw, 0.1f, 0.1f - jitter), 1e-5f)
    }

    /** 两手连线的角度跨过 ±π 时只差一点点,桌子不该被带着转半圈。 */
    @Test
    fun angleWrapDoesNotSpinTheTable() {
        val rigYaw = 0.25f
        val grabAngle = pi - 0.02f
        val handAngle = -pi + 0.02f
        assertEquals(rigYaw, grabYaw(rigYaw, grabAngle, handAngle), 1e-4f)
    }
}
