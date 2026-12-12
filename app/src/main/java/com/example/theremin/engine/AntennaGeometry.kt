package com.example.theremin.engine

import kotlin.math.sqrt

/**
 * 特雷门琴本地坐标系里的点(米)。右手系:+X 向右,+Y 向上,+Z 朝向演奏者。
 * 这里故意不用 SDK 的 Vector3,这样几何计算可以在 JVM 上做单元测试。
 */
data class Vec3(val x: Float, val y: Float, val z: Float)

/**
 * 特雷门琴各部件在本地坐标系里的位置和尺寸(米),建模和测距共用这一份。
 * 坐标原点在桌面中心(机箱底面所在的平面),整机坐在一张小桌上。
 */
object ThereminLayout {
    val cabinetCenter = Vec3(0f, 0.05f, 0f)
    val cabinetSize = Vec3(0.52f, 0.10f, 0.22f)

    /** 音高天线:右侧竖直的金属杆。 */
    val pitchRodBase = Vec3(0.24f, 0.10f, 0f)
    val pitchRodTop = Vec3(0.24f, 0.60f, 0f)

    /** 音量天线:左侧水平伸出的金属环。手只在环的正上方才算数(见 [HandSkeleton.closestAboveRing])。 */
    val volumeLoopCenter = Vec3(-0.33f, 0.10f, 0f)
    val volumeLoopRadius = 0.065f
    val volumeLoopNormal = Vec3(0f, 1f, 0f)

    /**
     * 手在环的"正上方"允许的水平余量(米):水平投影落在环孔半径 + 这个余量以内才算在环上方。
     * 环半径 6.5 cm,加上 6 cm 的余量,手在环边上晃一点也还认;再往外就是"在侧面",不发声。
     */
    const val VOLUME_APERTURE_MARGIN_M = 0.06f

    /** 小桌:桌面、立柱、底座。立柱长度随桌面高度伸缩,始终落在地面上。 */
    val tableTopSize = Vec3(0.80f, 0.03f, 0.40f)
    const val TABLE_TOP_THICKNESS = 0.03f
    const val COLUMN_RADIUS = 0.025f
    const val BASE_RADIUS = 0.17f

    /** 底盘高度(米)。加重后的底盘,立柱和底座一起坐在地面上。 */
    const val BASE_THICKNESS = 0.024f

    /** 手离特雷门琴中心超过这个距离就不显示手部标记(米)。 */
    const val HAND_VISIBLE_RANGE_M = 0.9f

    /**
     * 手部标记的半径(米):标出"手上离天线最近的点"。
     * 只比标尺刻度粗一点 —— 太大就把连线上的刻度盖住,没法对准了。
     */
    const val MARKER_RADIUS = 0.005f

    /** 测距连线的粗细(米)。 */
    const val LINE_RADIUS = 0.0012f

    /**
     * 乐器宽度倍数。1 就是现在这台琴的宽度 —— 它是最窄,不能再窄。
     *
     * 加宽只把两根天线和机箱沿 X 往外拉开(见 [pitchRodBaseAt] 等),杆、环、旋钮本身的
     * 尺寸和形状都不变;演奏手感上的效果是:两只手可以站得更开,音高/音量的
     * "距离 → 声音"对应关系不变。
     */
    const val MIN_STRETCH = 1f
    const val MAX_STRETCH = 1.45f

    fun clampStretch(value: Float): Float =
        if (!value.isFinite()) MIN_STRETCH else value.coerceIn(MIN_STRETCH, MAX_STRETCH)

    /** 机箱在乐器本地坐标里的半宽(米),随加宽倍数变化。 */
    fun cabinetHalfWidth(stretch: Float): Float = cabinetSize.x / 2f * stretch

    /** 音高天线离机箱右边沿的固定距离(米):天线装在机箱上,加宽时跟着机箱边一起走。 */
    val pitchRodEdgeInset: Float get() = cabinetHalfWidth(1f) - pitchRodBase.x

    /** 音量环中心离机箱左边沿的固定距离(米),同理跟着机箱边走。 */
    val volumeLoopEdgeOffset: Float get() = -volumeLoopCenter.x - cabinetHalfWidth(1f)

    /**
     * 加宽 [stretch] 倍之后的天线位置。
     *
     * 两根天线都装在机箱侧板上,所以它们离机箱边沿的距离是固定的:机箱一宽,天线跟着边沿往外,
     * 不会出现"天线飘在半空、和机箱脱开"。Y/Z 不动,杆和环自己也不变形。
     */
    fun pitchRodBaseAt(stretch: Float): Vec3 = Vec3(
        cabinetHalfWidth(stretch) - pitchRodEdgeInset,
        pitchRodBase.y,
        pitchRodBase.z,
    )

    fun pitchRodTopAt(stretch: Float): Vec3 = Vec3(
        cabinetHalfWidth(stretch) - pitchRodEdgeInset,
        pitchRodTop.y,
        pitchRodTop.z,
    )

    fun volumeLoopCenterAt(stretch: Float): Vec3 = Vec3(
        -(cabinetHalfWidth(stretch) + volumeLoopEdgeOffset),
        volumeLoopCenter.y,
        volumeLoopCenter.z,
    )

    /** 游戏演奏区域的右边界比音高天线再收进来多少(米):右手一般在音高天线左边活动。 */
    const val PLAY_AREA_ANTENNA_CLEARANCE_M = 0.035f

    /** 游戏演奏区域最小半宽(米):乐器收到最窄时也留够左右移动的余地。 */
    const val PLAY_AREA_MIN_HALF_WIDTH_M = 0.22f

    /**
     * 游戏演奏区域的半宽(米):以乐器中线对称,右边界收到音高天线内侧一点。
     * 跑道宽度 = 2 × 这个值,跟着加宽一起变。
     */
    fun playAreaHalfWidth(stretch: Float): Float =
        (pitchRodBaseAt(stretch).x - PLAY_AREA_ANTENNA_CLEARANCE_M)
            .coerceAtLeast(PLAY_AREA_MIN_HALF_WIDTH_M)
}

object AntennaGeometry {
    fun distance(p: Vec3, q: Vec3): Float {
        val dx = p.x - q.x
        val dy = p.y - q.y
        val dz = p.z - q.z
        return sqrt(dx * dx + dy * dy + dz * dz)
    }

    /** 点 [p] 在圆环平面之上(沿 [normal] 方向)的高度(米);在平面下方为负。 */
    fun heightAbovePlane(p: Vec3, center: Vec3, normal: Vec3): Float =
        (p.x - center.x) * normal.x + (p.y - center.y) * normal.y + (p.z - center.z) * normal.z

    /** 线段 ab 上离 p 最近的点。 */
    fun closestOnSegment(p: Vec3, a: Vec3, b: Vec3): Vec3 {
        val abx = b.x - a.x
        val aby = b.y - a.y
        val abz = b.z - a.z
        val lengthSquared = abx * abx + aby * aby + abz * abz
        if (lengthSquared < 1e-12f) return a
        val t = (((p.x - a.x) * abx + (p.y - a.y) * aby + (p.z - a.z) * abz) / lengthSquared)
            .coerceIn(0f, 1f)
        return Vec3(a.x + abx * t, a.y + aby * t, a.z + abz * t)
    }

    /**
     * 圆环上离 p 最近的点。圆环由圆心、单位法线和半径确定。
     * p 恰好落在环的轴线上时,环上各点等距,返回其中任意一点(这样算出的距离仍然正确)。
     */
    fun closestOnRing(p: Vec3, center: Vec3, normal: Vec3, radius: Float): Vec3 {
        val dx = p.x - center.x
        val dy = p.y - center.y
        val dz = p.z - center.z
        val height = dx * normal.x + dy * normal.y + dz * normal.z
        var px = dx - height * normal.x
        var py = dy - height * normal.y
        var pz = dz - height * normal.z
        var inPlane = sqrt(px * px + py * py + pz * pz)
        if (inPlane < 1e-6f) {
            // 任取一个不与法线平行的方向,再投影到环所在平面
            val ax = if (kotlin.math.abs(normal.x) < 0.9f) 1f else 0f
            val az = if (ax == 0f) 1f else 0f
            val along = ax * normal.x + az * normal.z
            px = ax - along * normal.x
            py = -along * normal.y
            pz = az - along * normal.z
            inPlane = sqrt(px * px + py * py + pz * pz)
        }
        val scale = radius / inPlane
        return Vec3(center.x + px * scale, center.y + py * scale, center.z + pz * scale)
    }

    /**
     * 两条线段 p1q1 和 p2q2 上距离最近的一对点,返回 (第一条线段上的点, 第二条线段上的点)。
     * 平行、重合、退化成点的情况都做了处理。
     */
    fun closestBetweenSegments(p1: Vec3, q1: Vec3, p2: Vec3, q2: Vec3): Pair<Vec3, Vec3> {
        val d1x = q1.x - p1.x
        val d1y = q1.y - p1.y
        val d1z = q1.z - p1.z
        val d2x = q2.x - p2.x
        val d2y = q2.y - p2.y
        val d2z = q2.z - p2.z
        val rx = p1.x - p2.x
        val ry = p1.y - p2.y
        val rz = p1.z - p2.z

        val a = d1x * d1x + d1y * d1y + d1z * d1z
        val e = d2x * d2x + d2y * d2y + d2z * d2z
        val f = d2x * rx + d2y * ry + d2z * rz
        val epsilon = 1e-10f

        var s: Float
        var t: Float
        when {
            a <= epsilon && e <= epsilon -> return p1 to p2
            a <= epsilon -> {
                s = 0f
                t = (f / e).coerceIn(0f, 1f)
            }
            else -> {
                val c = d1x * rx + d1y * ry + d1z * rz
                if (e <= epsilon) {
                    t = 0f
                    s = (-c / a).coerceIn(0f, 1f)
                } else {
                    val b = d1x * d2x + d1y * d2y + d1z * d2z
                    val denominator = a * e - b * b
                    s = if (denominator > epsilon) ((b * f - c * e) / denominator).coerceIn(0f, 1f) else 0f
                    t = (b * s + f) / e
                    if (t < 0f) {
                        t = 0f
                        s = (-c / a).coerceIn(0f, 1f)
                    } else if (t > 1f) {
                        t = 1f
                        s = ((b - c) / a).coerceIn(0f, 1f)
                    }
                }
            }
        }
        return Vec3(p1.x + d1x * s, p1.y + d1y * s, p1.z + d1z * s) to
            Vec3(p2.x + d2x * t, p2.y + d2y * t, p2.z + d2z * t)
    }
}
