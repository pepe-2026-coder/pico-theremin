package com.example.theremin.engine

import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * 手部关节(与 SDK 的 `HandJoint.Index` 同名,按名字一一对应)。
 * 自己定义一份,是为了让手部几何和手势判断保持纯 Kotlin,可以在 JVM 上做单元测试。
 */
enum class Joint {
    PALM, WRIST,
    THUMB_METACARPAL, THUMB_PROXIMAL, THUMB_DISTAL, THUMB_TIP,
    INDEX_METACARPAL, INDEX_PROXIMAL, INDEX_INTERMEDIATE, INDEX_DISTAL, INDEX_TIP,
    MIDDLE_METACARPAL, MIDDLE_PROXIMAL, MIDDLE_INTERMEDIATE, MIDDLE_DISTAL, MIDDLE_TIP,
    RING_METACARPAL, RING_PROXIMAL, RING_INTERMEDIATE, RING_DISTAL, RING_TIP,
    LITTLE_METACARPAL, LITTLE_PROXIMAL, LITTLE_INTERMEDIATE, LITTLE_DISTAL, LITTLE_TIP,
}

object HandModel {
    private val FINGERS = listOf(
        listOf(Joint.THUMB_METACARPAL, Joint.THUMB_PROXIMAL, Joint.THUMB_DISTAL, Joint.THUMB_TIP),
        listOf(
            Joint.INDEX_METACARPAL, Joint.INDEX_PROXIMAL, Joint.INDEX_INTERMEDIATE,
            Joint.INDEX_DISTAL, Joint.INDEX_TIP,
        ),
        listOf(
            Joint.MIDDLE_METACARPAL, Joint.MIDDLE_PROXIMAL, Joint.MIDDLE_INTERMEDIATE,
            Joint.MIDDLE_DISTAL, Joint.MIDDLE_TIP,
        ),
        listOf(
            Joint.RING_METACARPAL, Joint.RING_PROXIMAL, Joint.RING_INTERMEDIATE,
            Joint.RING_DISTAL, Joint.RING_TIP,
        ),
        listOf(
            Joint.LITTLE_METACARPAL, Joint.LITTLE_PROXIMAL, Joint.LITTLE_INTERMEDIATE,
            Joint.LITTLE_DISTAL, Joint.LITTLE_TIP,
        ),
    )

    /** 手的"骨头":相邻关节之间的线段,加上覆盖手掌的几段。用来求手到天线的最近点。 */
    val BONES: List<Pair<Joint, Joint>> = buildList {
        for (finger in FINGERS) {
            for (i in 0 until finger.size - 1) add(finger[i] to finger[i + 1])
        }
        add(Joint.WRIST to Joint.PALM)
        add(Joint.WRIST to Joint.INDEX_METACARPAL)
        add(Joint.WRIST to Joint.LITTLE_METACARPAL)
        add(Joint.INDEX_METACARPAL to Joint.LITTLE_METACARPAL)
        add(Joint.PALM to Joint.INDEX_PROXIMAL)
        add(Joint.PALM to Joint.LITTLE_PROXIMAL)
    }

    /** 判断握拳时看的四个指尖(拇指不算)。 */
    val FINGERTIPS = listOf(Joint.INDEX_TIP, Joint.MIDDLE_TIP, Joint.RING_TIP, Joint.LITTLE_TIP)

    /**
     * 握拳阈值:指尖到掌心的距离小于"掌宽"的这个比例就算收拢。
     * 真机实测:握拳约 0.55–0.75,张开约 1.1–1.9。
     */
    const val FIST_TIP_TO_PALM_RATIO = 0.85f

    /** 松手阈值:已经在抓取时,比例回到这个值以上才算松开(比握拳阈值宽松,防止抖动)。 */
    const val FIST_RELEASE_RATIO = 1.05f

    /**
     * 捏合判定:拇指尖到食指尖的距离占掌宽的比例小于它是捏住,回到更大的值才算松开。
     * 加宽手势和前面板上的 POWER 拨动开关共用这一套阈值。
     */
    const val PINCH_START_RATIO = 0.45f
    const val PINCH_RELEASE_RATIO = 0.60f
}

/**
 * 一只手的关节位置(特雷门琴本地坐标,米)。
 *
 * 特雷门琴的"手"是电容的另一半,真实演奏时手基本不动、用手指微调音高,
 * 所以这里不用手掌中心,而是取**手上离天线最近的部位**(任意一根骨头上的点)。
 */
class HandSkeleton(val points: Map<Joint, Vec3>) {
    val palm: Vec3? get() = points[Joint.PALM]

    /**
     * 四个指尖到掌心的最大距离占掌宽的比例:越小握得越紧。
     * 握拳约 0.3–0.5,自然放松约 0.8–1.0,张开约 1.1 以上。关节缺失时返回 null。
     */
    fun curlRatio(): Float? {
        val palm = points[Joint.PALM] ?: return null
        val indexKnuckle = points[Joint.INDEX_PROXIMAL] ?: return null
        val littleKnuckle = points[Joint.LITTLE_PROXIMAL] ?: return null
        val palmWidth = AntennaGeometry.distance(indexKnuckle, littleKnuckle)
        if (palmWidth < 1e-4f) return null
        var worst = 0f
        for (tip in HandModel.FINGERTIPS) {
            val p = points[tip] ?: return null
            val ratio = AntennaGeometry.distance(p, palm) / palmWidth
            if (ratio > worst) worst = ratio
        }
        return worst
    }

    /** 握拳:四个手指的指尖都收回到掌心附近。 */
    fun isFist(): Boolean = curlRatio()?.let { it < HandModel.FIST_TIP_TO_PALM_RATIO } == true

    /**
     * 捏合比例:拇指尖到食指尖的距离占掌宽的比例。捏住约 0.2–0.4,张开约 1.0 以上。
     * 加宽手势用它区分"捏住琴边缘"和演奏时自然张开的手。关节缺失时返回 null。
     */
    fun pinchRatio(): Float? {
        val thumbTip = points[Joint.THUMB_TIP] ?: return null
        val indexTip = points[Joint.INDEX_TIP] ?: return null
        val indexKnuckle = points[Joint.INDEX_PROXIMAL] ?: return null
        val littleKnuckle = points[Joint.LITTLE_PROXIMAL] ?: return null
        val palmWidth = AntennaGeometry.distance(indexKnuckle, littleKnuckle)
        if (palmWidth < 1e-4f) return null
        return AntennaGeometry.distance(thumbTip, indexTip) / palmWidth
    }

    /**
     * 捏住时的"接触点":拇指尖与食指尖的中点。
     * 面板上的开关靠它判断手捏在哪个零件上;关节缺失时返回 null。
     */
    fun pinchPoint(): Vec3? {
        val thumb = points[Joint.THUMB_TIP] ?: return null
        val index = points[Joint.INDEX_TIP] ?: return null
        return Vec3(
            (thumb.x + index.x) / 2f,
            (thumb.y + index.y) / 2f,
            (thumb.z + index.z) / 2f,
        )
    }

    /** 手上离线段 ab 最近的部位。返回 (线段上的点, 手上的点);没有关节时返回 null。 */
    fun closestToSegment(a: Vec3, b: Vec3): Pair<Vec3, Vec3>? {
        var bestAntenna: Vec3? = null
        var bestHand: Vec3? = null
        var bestDistance = Float.POSITIVE_INFINITY

        fun consider(antennaPoint: Vec3, handPoint: Vec3) {
            val d = AntennaGeometry.distance(antennaPoint, handPoint)
            if (d < bestDistance) {
                bestDistance = d
                bestAntenna = antennaPoint
                bestHand = handPoint
            }
        }

        for ((j1, j2) in HandModel.BONES) {
            val p = points[j1] ?: continue
            val q = points[j2] ?: continue
            val (antennaPoint, handPoint) = AntennaGeometry.closestBetweenSegments(a, b, p, q)
            consider(antennaPoint, handPoint)
        }
        if (bestHand == null) {
            val p = palm ?: return null
            consider(AntennaGeometry.closestOnSegment(p, a, b), p)
        }
        return bestAntenna!! to bestHand!!
    }

    /** 手上离圆环最近的部位。圆环用 24 边形近似。返回 (圆环上的点, 手上的点);没有关节时返回 null。 */
    fun closestToRing(center: Vec3, normal: Vec3, radius: Float): Pair<Vec3, Vec3>? {
        val (u, v) = planeBasis(normal)
        val ring = List(RING_SEGMENTS) { k ->
            val angle = 2.0 * Math.PI * k / RING_SEGMENTS
            val c = cos(angle).toFloat() * radius
            val s = sin(angle).toFloat() * radius
            Vec3(center.x + u.x * c + v.x * s, center.y + u.y * c + v.y * s, center.z + u.z * c + v.z * s)
        }

        var bestAntenna: Vec3? = null
        var bestHand: Vec3? = null
        var bestDistance = Float.POSITIVE_INFINITY

        fun consider(antennaPoint: Vec3, handPoint: Vec3) {
            val d = AntennaGeometry.distance(antennaPoint, handPoint)
            if (d < bestDistance) {
                bestDistance = d
                bestAntenna = antennaPoint
                bestHand = handPoint
            }
        }

        for ((j1, j2) in HandModel.BONES) {
            val p = points[j1] ?: continue
            val q = points[j2] ?: continue
            for (k in 0 until RING_SEGMENTS) {
                val (antennaPoint, handPoint) =
                    AntennaGeometry.closestBetweenSegments(ring[k], ring[(k + 1) % RING_SEGMENTS], p, q)
                consider(antennaPoint, handPoint)
            }
        }
        if (bestHand == null) {
            val p = palm ?: return null
            consider(AntennaGeometry.closestOnRing(p, center, normal, radius), p)
        }
        return bestAntenna!! to bestHand!!
    }

    /**
     * 音量环上方的控制点。音量环是**水平**的,只有从上方靠近才有意义:
     * 只考虑水平投影落在环孔正上方(环半径 + [apertureMargin] 以内)、并且在环平面之上的关节,
     * 取其中离环面最近(最低)的那个。返回 (环上的最近点, 手上的点);手不在环上方时返回 null。
     *
     * 手在环的侧面时不算 —— 侧面既不是"从上方靠近",也不该让音量跳变。
     */
    fun closestAboveRing(
        center: Vec3,
        normal: Vec3,
        radius: Float,
        apertureMargin: Float,
    ): Pair<Vec3, Vec3>? {
        val aperture = radius + apertureMargin
        val apertureSquared = aperture * aperture
        var best: Vec3? = null
        var bestHeight = Float.POSITIVE_INFINITY

        for (point in points.values) {
            val height = AntennaGeometry.heightAbovePlane(point, center, normal)
            if (height < 0f) continue
            // 水平投影到环所在平面,再量到环心(轴线)的距离
            val rx = point.x - center.x - height * normal.x
            val ry = point.y - center.y - height * normal.y
            val rz = point.z - center.z - height * normal.z
            if (rx * rx + ry * ry + rz * rz > apertureSquared) continue
            if (height < bestHeight) {
                bestHeight = height
                best = point
            }
        }

        val hand = best ?: return null
        return AntennaGeometry.closestOnRing(hand, center, normal, radius) to hand
    }

    companion object {
        private const val RING_SEGMENTS = 24

        /** 只有一个点的"手",用于虚拟手演示。 */
        fun single(point: Vec3): HandSkeleton = HandSkeleton(mapOf(Joint.PALM to point))

        /** 平面内两个互相垂直的单位向量,用来在圆环所在平面上取点。 */
        private fun planeBasis(normal: Vec3): Pair<Vec3, Vec3> {
            val helper = if (abs(normal.x) < 0.9f) Vec3(1f, 0f, 0f) else Vec3(0f, 0f, 1f)
            val dot = helper.x * normal.x + helper.y * normal.y + helper.z * normal.z
            var ux = helper.x - dot * normal.x
            var uy = helper.y - dot * normal.y
            var uz = helper.z - dot * normal.z
            val length = sqrt(ux * ux + uy * uy + uz * uz)
            ux /= length
            uy /= length
            uz /= length
            val u = Vec3(ux, uy, uz)
            val v = Vec3(
                normal.y * uz - normal.z * uy,
                normal.z * ux - normal.x * uz,
                normal.x * uy - normal.y * ux,
            )
            return u to v
        }
    }
}
