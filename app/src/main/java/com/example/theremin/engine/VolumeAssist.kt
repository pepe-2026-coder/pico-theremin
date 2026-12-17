package com.example.theremin.engine

/** 单手时仍需真实右手；手放到琴身以下就收音。留 2 cm 滞回防止在边界断续发声。 */
internal class VolumeAssist {
    private var raised = false

    fun active(palmHeight: Float?, inRange: Boolean, muted: Boolean): Boolean {
        val top = ThereminLayout.cabinetCenter.y + ThereminLayout.cabinetSize.y / 2f
        raised = !muted && inRange && palmHeight != null && palmHeight.isFinite() &&
            palmHeight >= top + if (raised) 0f else .02f
        return raised
    }

    companion object {
        const val GAIN = .55
    }
}
