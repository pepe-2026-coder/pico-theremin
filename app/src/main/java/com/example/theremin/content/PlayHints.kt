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
 * 注意"共享空间待命"和"追踪坏了"不是一回事:手部追踪只在 Full Space 可用,共享空间里
 * SDK 的 supportState 会报 `DEVICE_NOT_SUPPORTED`、state 是 `PENDING` —— 这是正常状态。
 * 只有进了 Full Space 之后仍然拿不到 STARTED,才需要报警。
 *
 * 全部是纯 Kotlin 判断,方便 JVM 单测(面板只是把结果画出来)。
 */
internal object PlayHints {
    /**
     * 把 SDK 的英文追踪状态翻成面板上能读的中文。
     *
     * 状态字符串是 `"$supportState / $state"` 拼起来的(见 ThereminSystem),
     * 所以要分别看两段。顺序很重要:`PENDING` 要排在 `UNSUPPORTED` 前面 ——
     * 共享空间里的 `DEVICE_NOT_SUPPORTED / PENDING` 是"待命",不是"不可用"。
     */
    fun trackingLabel(status: String): String {
        val s = status.uppercase()
        return when {
            s.isBlank() -> "未启动"
            s.contains("STARTED") -> "追踪中"
            s.contains("PENDING") -> "共享空间待命"
            s.contains("STOPPED") -> "已断开"
            s.contains("ERROR") -> "异常"
            s.contains("DENIED") -> "未授权"
            s.contains("UNSUPPORTED") -> "不可用"
            s.contains("SUPPORTED") -> "可用"
            else -> status
        }
    }

    /**
     * 追踪是不是真的坏了(而不是"在共享空间里待命"或"刚进 Full Space 还没起来")。
     *
     * @param inFullSpace 当前是否在演奏 Stage 里(共享空间里手部追踪本来就拿不到数据)
     */
    fun trackingBroken(status: String, granted: Boolean?, inFullSpace: Boolean): Boolean {
        if (granted == false) return true
        val s = status.uppercase()
        // 共享空间:只有明确断开/错误/拒绝才算坏;PENDING / DEVICE_NOT_SUPPORTED 都是待命
        if (!inFullSpace) {
            return s.contains("STOPPED") || s.contains("ERROR") || s.contains("DENIED")
        }
        // Full Space 里:PENDING 表示"正在启动",不报警;其余非 STARTED 的不支持/断开会报警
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
     * @param inFullSpace 当前是否在演奏 Stage 里(共享空间里没有手部数据,提示要说清"进空间之后")
     */
    fun gestureHint(
        status: String,
        telemetry: Telemetry?,
        powerOn: Boolean = true,
        trackingGranted: Boolean? = null,
        inFullSpace: Boolean = true,
    ): String {
        if (trackingGranted == false) return "手部追踪未授权 · 到共享控制台重新申请"
        if (trackingBroken(status, trackingGranted, inFullSpace)) {
            return "手部追踪不可用 · 检查头显的手部追踪权限"
        }
        // 共享空间里还没有手部数据,别教用户抬手;这里只说明进演奏空间后怎么用
        if (!inFullSpace) return "点开始演奏进入空间,再用手控制音高和音量"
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
