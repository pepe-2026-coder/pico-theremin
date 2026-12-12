package com.example.theremin.engine

import kotlin.math.abs

/**
 * 音高控制方式:音高由"右手离音高天线多远"决定,这里选的是**量哪一段距离**。
 *
 *  - [REAL_DISTANCE]:手到音高天线杆的绝对距离(默认,原来的模式);
 *  - [X_AXIS]:只量手沿桌面 X 轴(左右)离天线的距离,高度和前后都不参与;
 *  - [Y_AXIS]:只量手沿桌面 Y 轴(前后)离天线的距离,高度和左右都不参与。
 *
 * 坐标约定要小心:这里说的"桌面 X / Y 轴"是**演奏者眼睛看到的桌面**上的两根水平轴 ——
 * 桌面 X 轴 = 乐器本地 X 轴(左右),桌面 Y 轴 = 乐器本地 **Z 轴**(前后,正方向朝演奏者),
 * 桌面 Z 轴 = 乐器本地 Y 轴(高度,天线就沿这个方向立着)。
 * 引擎坐标里竖直方向叫 Y,所以 [Y_AXIS] 量的是本地 Z —— 枚举名跟着用户的说法走,别被引擎坐标带偏。
 */
enum class PitchControlMode(
    /** 面板上显示的名字。 */
    val label: String,
    /** 名字下面那行小字:一句话说清量的是哪段距离。 */
    val hint: String,
) {
    REAL_DISTANCE(
        label = "真实距离",
        hint = "三维绝对距离",
    ),
    X_AXIS(
        label = "X 轴",
        hint = "只算左右",
    ),
    Y_AXIS(
        label = "Y 轴",
        hint = "只算前后",
    );

    companion object {
        /** 默认:真实距离,和原来完全一样。 */
        val DEFAULT = REAL_DISTANCE
    }
}

/**
 * 一次音高测距的结果。
 *
 * 测距线由两段组成:参与音高的 [contact] → [foot](长度就是 [distanceM]),
 * 以及从 [foot] 垂到手部控制点 [handPoint] 的那条垂线 —— 垂线不参与音高计算,
 * 只是画出来让人看清"手偏在测量轴的哪一侧"。
 */
data class PitchMeasurement(
    /** 测距线在乐器上的起点:音高天线杆上离手最近的点。 */
    val contact: Vec3,
    /** 手部控制点:手上离音高天线最近的部位。 */
    val handPoint: Vec3,
    /** 手部控制点在测量轴上的投影,也就是参与音高的那一段测距线的终点。 */
    val foot: Vec3,
    /** 参与音高计算的距离(米)。 */
    val distanceM: Float,
    /** 这条测量线之外还有一条不参与音高的垂线(只有轴模式才有)。 */
    val perpendicular: Boolean,
)

/**
 * 把"右手 + 音高天线"换算成一段测距线。纯 Kotlin,可以在 JVM 上直接测。
 *
 * 三种方式共用同一个"手部控制点"(手上离天线杆最近的部位),区别只在测量线怎么走:
 *  - 真实距离:测量线就是天线最近点 → 手,长度是三维距离;
 *  - X 轴:测量线从天线最近点**沿桌面 X 轴**走到手的 x,长度 = |手.x − 天线.x|;
 *  - Y 轴:测量线从天线最近点**沿桌面 Y 轴**(本地 Z)走到手的 z,长度 = |手.z − 天线.z|。
 * 测量线都垂直于竖直的音高天线杆,平行于桌面 —— 这就是面板上"距离连线"的方向。
 */
object PitchControl {
    /**
     * 返回这一帧的测距结果;没有手(或手上一个关节都没有)时返回 null。
     *
     * [rodBase] / [rodTop] 是**加宽之后**的音高天线杆两端,所以加宽乐器后测到的仍是真实米数。
     */
    fun measure(
        mode: PitchControlMode,
        hand: HandSkeleton?,
        rodBase: Vec3,
        rodTop: Vec3,
    ): PitchMeasurement? {
        val nearest = hand?.closestToSegment(rodBase, rodTop) ?: return null
        val contact = nearest.first
        val handPoint = nearest.second

        val foot: Vec3
        val distance: Float
        when (mode) {
            PitchControlMode.REAL_DISTANCE -> {
                foot = handPoint
                distance = AntennaGeometry.distance(contact, handPoint)
                return PitchMeasurement(contact, handPoint, foot, distance, perpendicular = false)
            }
            PitchControlMode.X_AXIS -> {
                // 只留 X 方向的差:测量线在手的左右位置结束,高度/前后方向的差变成一条垂线
                foot = Vec3(handPoint.x, contact.y, contact.z)
                distance = abs(handPoint.x - contact.x)
            }
            PitchControlMode.Y_AXIS -> {
                // 桌面 Y 轴 = 本地 Z(前后):测量线从天线沿前后方向走到手,高度/左右不参与
                foot = Vec3(contact.x, contact.y, handPoint.z)
                distance = abs(handPoint.z - contact.z)
            }
        }
        return PitchMeasurement(contact, handPoint, foot, distance, perpendicular = true)
    }
}
