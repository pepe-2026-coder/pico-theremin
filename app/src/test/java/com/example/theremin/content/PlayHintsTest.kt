package com.example.theremin.content

import com.example.theremin.engine.Telemetry
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** 演奏面板底部提示与追踪状态翻译(纯逻辑,不需要设备)。 */
class PlayHintsTest {
    /** 一帧"两只手都没在琴前"的遥测:引擎给出的距离是感应范围上限,没有实际意义。 */
    private fun telemetry(
        pitchHandPresent: Boolean = false,
        pitchInRange: Boolean = false,
        volumeHandPresent: Boolean = false,
        volumeInRange: Boolean = false,
    ) = Telemetry(
        fixedOscillatorHz = 480_000.0,
        variableOscillatorHz = 479_568.2,
        beatHz = 431.8,
        note = null,
        pitchCapacitancePF = 0.76,
        volumeCapacitancePF = 0.1,
        volumeGain = 0.0,
        pitchDistanceM = 0.3f,
        volumeDistanceM = 0.3f,
        pitchHandPresent = pitchHandPresent,
        volumeHandPresent = volumeHandPresent,
        pitchInRange = pitchInRange,
        volumeInRange = volumeInRange,
    )

    private val started = "SUPPORTED / STARTED"

    @Test
    fun trackingUnsupportedExplainsWhyNothingHappens() {
        val hint = PlayHints.gestureHint("SUPPORTED / UNSUPPORTED", telemetry())
        assertEquals("手部追踪不可用 · 检查头显的手部追踪权限", hint)
    }

    @Test
    fun trackingStoppedIsReportedAsDisconnected() {
        // SDK 的状态是 "supportState / state":SUPPORTED / STOPPED 以前会被 contains 误判成"可用"
        assertEquals("已断开", PlayHints.trackingLabel("SUPPORTED / STOPPED"))
        assertTrue(PlayHints.trackingBroken("SUPPORTED / STOPPED", granted = true, inFullSpace = true))
        assertEquals(
            "手部追踪不可用 · 检查头显的手部追踪权限",
            PlayHints.gestureHint("SUPPORTED / STOPPED", telemetry()),
        )
    }

    @Test
    fun sharedSpacePendingIsNotAnError() {
        // 真机在共享空间里报的就是 DEVICE_NOT_SUPPORTED / PENDING:手部追踪只在 Full Space 可用,
        // 这是正常待命,主界面不能红灯报警、也不能写"不可用"。
        val pending = "DEVICE_NOT_SUPPORTED / PENDING"
        assertEquals("共享空间待命", PlayHints.trackingLabel(pending))
        assertFalse(PlayHints.trackingBroken(pending, granted = true, inFullSpace = false))
        assertFalse(PlayHints.trackingBroken(pending, granted = true, inFullSpace = true))
        assertEquals(
            "点开始演奏进入空间,再用手控制音高和音量",
            PlayHints.gestureHint(pending, telemetry(), inFullSpace = false),
        )
    }

    @Test
    fun fullSpaceWithoutStartStillAsksToWait() {
        assertEquals("正在启动手部追踪…", PlayHints.gestureHint("SUPPORTED / PENDING", telemetry(), inFullSpace = true))
        assertEquals("正在启动手部追踪…", PlayHints.gestureHint("", telemetry(), inFullSpace = true))
    }

    @Test
    fun deniedPermissionIsCalledOutFirst() {
        assertEquals(
            "手部追踪未授权 · 到共享控制台重新申请",
            PlayHints.gestureHint(started, telemetry(), trackingGranted = false),
        )
        assertTrue(PlayHints.trackingBroken(started, granted = false, inFullSpace = false))
    }

    @Test
    fun noTelemetryYetSaysWaitingForSensor() {
        assertEquals("正在等待传感器…", PlayHints.gestureHint(started, null))
    }

    @Test
    fun powerOffIsExplainedBeforeAnyHandGuidance() {
        // POWER OFF 时手怎么动都不会响,提示必须先说拨杆
        assertEquals(
            "前面板 POWER 是 OFF · 捏一下拨到 ON",
            PlayHints.gestureHint(started, telemetry(), powerOn = false),
        )
    }

    @Test
    fun noRightHandAsksForPitchHandFirst() {
        val hint = PlayHints.gestureHint(started, telemetry(volumeInRange = true))
        assertEquals("把右手伸向右侧的音高天线", hint)
    }

    @Test
    fun rightHandTooFarAsksToGetCloser() {
        val hint = PlayHints.gestureHint(started, telemetry(pitchHandPresent = true))
        assertEquals("右手再靠近一点音高天线", hint)
    }

    @Test
    fun pitchReadyButNoLeftHandAsksForVolume() {
        val hint = PlayHints.gestureHint(started, telemetry(pitchHandPresent = true, pitchInRange = true))
        assertEquals("左手抬到左侧音量环上方来出声", hint)
    }

    @Test
    fun leftHandBesideRingAsksToMoveAboveIt() {
        val hint = PlayHints.gestureHint(
            started,
            telemetry(pitchHandPresent = true, pitchInRange = true, volumeHandPresent = true),
        )
        assertEquals("左手移到音量环正上方", hint)
    }

    @Test
    fun bothHandsReadySuggestsGrabbingTheTable() {
        val hint = PlayHints.gestureHint(
            started,
            telemetry(pitchHandPresent = true, pitchInRange = true, volumeHandPresent = true, volumeInRange = true),
        )
        assertEquals("握拳抓住桌面 · 可调高度与角度", hint)
    }

    @Test
    fun trackingStatusIsTranslatedForTheFooter() {
        assertEquals("未启动", PlayHints.trackingLabel(""))
        assertEquals("不可用", PlayHints.trackingLabel("SUPPORTED / UNSUPPORTED"))
        assertEquals("追踪中", PlayHints.trackingLabel("SUPPORTED / STARTED"))
        assertEquals("共享空间待命", PlayHints.trackingLabel("PENDING"))
        assertEquals("可用", PlayHints.trackingLabel("SUPPORTED"))
    }
}
