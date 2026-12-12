package com.example.theremin.content

import com.example.theremin.engine.Telemetry

/**
 * 演奏时"下一步该做什么"的提示文案,以及手部追踪状态的翻译。
 *
 * 演奏面板只有一块,底部那行提示是用户唯一能当场读到的引导 —— 它必须跟着手的位置变,
 * 而不是永远写"双手握拳抓住桌面":刚进 Stage 时手还在身侧,那时最有用的话是"右手靠近音高天线";
 * 右手到位了但左手没抬起来,琴是不响的,就要说"左手抬到音量环上方";
 * 两只手都到位了,才轮到"握拳抓桌"这条进阶手势。
 *
 * 优先级(先解决"为什么没声音",再教手势):
 * 权限/追踪状态 → POWER 开关 → 传感器数据 → 右手(音高) → 左手(音量) → 抓桌。
 *
 * 全部是纯 Kotlin 判断,方便 JVM 单测(面板只是把结果画出来)。
 */
internal object PlayHints {
    /**
     * 把 SDK 的英文追踪状态翻成面板上能读的中文。
     *
     * 状态字符串是 `"$supportState / $state"` 拼起来的(见 ThereminSystem),
     * 所以要分别看两段:之前只用 contains 找 SUPPORTED,`SUPPORTED / STOPPED` 会被误报成"可用"。
     */
    fun trackingLabel(status: String): String {
        val s = status.uppercase()
        return when {
            s.isBlank() -> "未启动"
            s.contains("UNSUPPORTED") -> "不可用"
            s.contains("STOPPED") || s.contains("ERROR") || s.contains("DENIED") -> "已断开"
            s.contains("STARTED") -> "追踪中"
            s.contains("PENDING") -> "共享空间待命"
            s.contains("SUPPORTED") -> "可用"
            else -> status
        }
    }

    /**
     * 追踪是不是真的坏了(而不是"还在共享空间里待命")。
     * 权限被拒也算坏:系统不会再弹窗,手部数据永远拿不到。
     */
    fun trackingBroken(status: String, granted: Boolean?): Boolean {
        if (granted == false) return true
        val s = status.uppercase()
        return s.contains("UNSUPPORTED") ||
            s.contains("STOPPED") ||
            s.contains("ERROR") ||
            s.contains("DENIED")
    }

    /**
     * 演奏面板底部的上下文提示。
     *
     * @param status [ThereminSession.trackingStatus] 的原样字符串
     * @param telemetry 最近一帧遥测;为 null 表示引擎还没吐出第一帧
     * @param powerOn 琴前面板的 POWER 拨杆状态(关掉时整台琴静音)
     * @param trackingGranted 手部追踪权限是否授予;null = 还没检查
     */
    fun gestureHint(
        status: String,
        telemetry: Telemetry?,
        powerOn: Boolean = true,
        trackingGranted: Boolean? = null,
    ): String {
        if (trackingGranted == false) return "手部追踪未授权 · 到共享控制台重新申请"
        if (status.uppercase().contains("UNSUPPORTED")) return "手部追踪不可用 · 检查头显的手部追踪权限"
        if (trackingBroken(status, trackingGranted)) return "手部追踪已断开 · 请重新进入演奏"
        if (status.isBlank() || status.uppercase().contains("PENDING")) return "正在启动手部追踪…"
        // POWER OFF 时手怎么动都不会有声音,先让用户看见拨杆
        if (!powerOn) return "前面板 POWER 是 OFF · 捏一下拨到 ON"
        if (telemetry == null) return "正在等待传感器…"
        if (!telemetry.pitchHandPresent) return "把右手伸向右侧的音高天线"
        if (!telemetry.pitchInRange) return "右手再靠近一点音高天线"
        if (!telemetry.volumeHandPresent) return "左手抬到左侧音量环上方来出声"
        if (!telemetry.volumeInRange) return "左手移到音量环正上方"
        return "握拳抓住桌面 · 可调高度与角度"
    }
}
