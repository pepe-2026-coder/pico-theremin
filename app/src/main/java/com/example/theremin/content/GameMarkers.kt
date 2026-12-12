package com.example.theremin.content

import com.example.theremin.engine.ThereminEngine
import com.example.theremin.engine.Vec3
import com.example.theremin.game.GameTargets
import com.pico.spatial.core.ecs.Entity
import com.pico.spatial.core.ecs.ModelEntity
import com.pico.spatial.core.ecs.TransformComponent
import com.pico.spatial.core.ecs.resource.UnlitMaterial
import com.pico.spatial.core.math.Color4
import com.pico.spatial.core.math.Quat
import com.pico.spatial.core.math.Vector3
import kotlin.math.PI
import kotlin.math.acos
import kotlin.math.sqrt
import kotlinx.coroutines.yield

/** 目标环的半径(米):单位圆环外半径 1,缩到 3 厘米,管径约 3 毫米。 */
private const val TARGET_RING_SCALE = 0.03f

/** 手 → 目标连线的粗细(米)。 */
private const val GUIDE_LINE_RADIUS = 0.0016f

/** 环和连线的颜色:暖黄铜,和标尺/控制台一套。 */
private val GUIDE_COLOR = Color4(0.95f, 0.86f, 0.60f, 1f)

/**
 * 游戏模式里"右手该移到哪"的标记:
 *  - 目标环:套在音高标尺的连线上、目标音高对应的距离处,颜色跟着目标音级走;
 *  - 引导线:从手上离天线最近的点直接连到目标环。
 *
 * 只做 Transform/可见性更新,实体由 [buildGameMarkers] 搭好。没手(或者没在游戏模式)时整组隐藏。
 */
class GameMarkers {
    private val rings = ArrayList<ModelEntity>(PITCH_CLASS_COUNT)
    private var guide: ModelEntity? = null

    private var visible = false
    private var shownRing = -1
    private var lastKey = Long.MIN_VALUE

    internal fun addRing(entity: ModelEntity) {
        rings += entity
    }

    internal fun setGuide(entity: ModelEntity) {
        guide = entity
    }

    /** 整组藏起来(退出游戏 / 没有手)。 */
    fun hide() {
        if (!visible) return
        visible = false
        shownRing = -1
        lastKey = Long.MIN_VALUE
        for (ring in rings) if (ring.enabled) ring.enabled = false
        guide?.let { if (it.enabled) it.enabled = false }
    }

    /**
     * 每帧更新。[targetMidi] 是这一帧要对的音;没有目标、没有手或没开游戏时自动隐藏。
     */
    fun update(engine: ThereminEngine, targetMidi: Int?, enabled: Boolean) {
        val hand = engine.pitchHandPoint
        if (!enabled || targetMidi == null || hand == null) {
            hide()
            return
        }
        val contact = engine.pitchContact
        // 目标环落在"参与音高的测距线"上:真实距离时这根线连到手,轴模式时它是一根沿桌面轴的线
        val foot = engine.pitchFootPoint ?: hand
        val dx = foot.x - contact.x
        val dy = foot.y - contact.y
        val dz = foot.z - contact.z
        val handDistance = sqrt(dx * dx + dy * dy + dz * dz)
        if (handDistance < MIN_DIRECTION_M) {
            hide()
            return
        }
        val ux = dx / handDistance
        val uy = dy / handDistance
        val uz = dz / handDistance

        // 目标环落在测距线上,距离由电路反解 —— 也就是音高标尺上该音的那一格
        val targetDistance = GameTargets.handDistanceM(engine.circuit, targetMidi)
        if (!targetDistance.isFinite()) {
            hide()
            return
        }
        val target = Vec3(
            contact.x + ux * targetDistance,
            contact.y + uy * targetDistance,
            contact.z + uz * targetDistance,
        )

        val pitchClass = ((targetMidi % 12) + 12) % 12
        if (!visible || shownRing != pitchClass) {
            for (index in rings.indices) rings[index].enabled = index == pitchClass
            visible = true
            shownRing = pitchClass
            lastKey = Long.MIN_VALUE
        }

        val key = keyOf(hand, target)
        if (key == lastKey) return
        lastKey = key

        rings.getOrNull(pitchClass)?.components[TransformComponent::class.java]?.apply {
            setPosition(Vector3(target.x, target.y, target.z))
            setQuaternion(axisTo(ux, uy, uz))
        }

        // 引导线:手 → 目标环
        val gx = target.x - hand.x
        val gy = target.y - hand.y
        val gz = target.z - hand.z
        val lineLength = sqrt(gx * gx + gy * gy + gz * gz)
        val line = guide ?: return
        if (lineLength < MIN_LINE_M) {
            if (line.enabled) line.enabled = false
            return
        }
        if (!line.enabled) line.enabled = true
        line.components[TransformComponent::class.java]?.apply {
            setPosition(Vector3((hand.x + target.x) / 2f, (hand.y + target.y) / 2f, (hand.z + target.z) / 2f))
            setScaleVector(Vector3(GUIDE_LINE_RADIUS, lineLength, GUIDE_LINE_RADIUS))
            setQuaternion(axisTo(gx / lineLength, gy / lineLength, gz / lineLength))
        }
    }

    private fun keyOf(hand: Vec3, target: Vec3): Long {
        fun q(value: Float): Long = (value * 2000f).toLong()
        var hash = 17L
        hash = hash * 31 + q(hand.x)
        hash = hash * 31 + q(hand.y)
        hash = hash * 31 + q(hand.z)
        hash = hash * 31 + q(target.x)
        hash = hash * 31 + q(target.y)
        hash = hash * 31 + q(target.z)
        return hash
    }

    private companion object {
        const val PITCH_CLASS_COUNT = 12
        const val MIN_DIRECTION_M = 1e-4f
        const val MIN_LINE_M = 1e-3f
    }
}

/**
 * 把默认沿 +Y 的圆环/圆柱转到方向 (dx, dy, dz)(单位向量):
 * 旋转轴 = Y × 方向,角度 = 两者夹角。和音高标尺、测距连线用的是同一套朝向算法。
 */
private fun axisTo(dx: Float, dy: Float, dz: Float): Quat {
    val dot = dy.coerceIn(-1f, 1f)
    return when {
        dot > 0.99999f -> Quat()
        dot < -0.99999f -> Quat(Vector3(1f, 0f, 0f), PI.toFloat())
        else -> {
            val axisX = dz
            val axisZ = -dx
            val axisLength = sqrt(axisX * axisX + axisZ * axisZ)
            if (axisLength < 1e-6f) {
                Quat()
            } else {
                Quat(Vector3(axisX / axisLength, 0f, axisZ / axisLength), acos(dot))
            }
        }
    }
}

/**
 * 搭游戏模式的目标环和引导线:复用场景的单位网格和材质,不再新建网格(真机上建网格很贵)。
 * 环每种音级一个实体(12 个),每帧只显示当前音级那个;引导线一根。
 *
 * 必须挂在琴的 root 下面:目标环用的是桌面本地坐标,桌子被挪动/转动时会跟着走。
 */
suspend fun buildGameMarkers(refs: ThereminSceneRefs): GameMarkers? {
    val root: Entity = refs.root ?: return null
    val meshes = refs.unitMeshes ?: return null
    val materials = refs.rigMaterials ?: return null

    val markers = GameMarkers()
    val guideMaterial = UnlitMaterial.create().apply { setBaseColor(GUIDE_COLOR) }
    for (pitchClass in 0 until 12) {
        val ring = ModelEntity(meshes.torus, materials.pitchClassTicks[pitchClass])
        ring.components[TransformComponent::class.java]?.apply {
            setScaleVector(Vector3(TARGET_RING_SCALE, TARGET_RING_SCALE, TARGET_RING_SCALE))
        }
        ring.enabled = false
        root.addChild(ring)
        markers.addRing(ring)
        yield()
    }
    val guide = ModelEntity(meshes.cylinder, guideMaterial)
    guide.enabled = false
    root.addChild(guide)
    markers.setGuide(guide)
    return markers
}
