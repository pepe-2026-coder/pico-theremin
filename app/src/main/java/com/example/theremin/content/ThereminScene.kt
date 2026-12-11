package com.example.theremin.content

import android.util.Log
import com.example.theremin.audio.PitchRuler
import com.example.theremin.engine.ThereminLayout
import com.example.theremin.engine.Vec3
import com.pico.spatial.core.container.SpatialViewContent
import com.pico.spatial.core.ecs.Entity
import com.pico.spatial.core.ecs.ModelEntity
import com.pico.spatial.core.ecs.TransformComponent
import com.pico.spatial.core.ecs.resource.Material
import com.pico.spatial.core.ecs.resource.MeshResource
import com.pico.spatial.core.ecs.resource.PhysicallyBasedMaterial
import com.pico.spatial.core.ecs.resource.UnlitMaterial
import com.pico.spatial.core.math.Color4
import com.pico.spatial.core.math.Quat
import com.pico.spatial.core.math.Vector3
import com.pico.spatial.ui.foundation.content.SpatialViewAttachments
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin
import kotlinx.coroutines.yield

/** 场景里需要每帧更新的实体引用。System 拿到的是这一份,而不是实体本身。 */
class ThereminSceneRefs {
    /** 桌面中心。整台琴和小桌都挂在它下面,移动或转动它就等于移动整张桌子。 */
    var root: Entity? = null
    var column: Entity? = null

    /** 底座组件的父节点(圆盘、台阶、装饰环都挂在它下面),位置在圆盘中心。 */
    var base: Entity? = null
    var tableTopMaterial: PhysicallyBasedMaterial? = null
    var hud: Entity? = null

    var rightMarker: Entity? = null
    var leftMarker: Entity? = null
    var pitchLine: Entity? = null
    var volumeLine: Entity? = null

    /** 右手音高连线上的音高标尺(标准音的刻度)。 */
    val ruler = PitchRulerVisual()

    // 上一次写入的值,用来跳过没有变化的小数帧,避免每帧分配和同步
    var rightMarkerAt: Vec3? = null
    var leftMarkerAt: Vec3? = null
    var pitchLineKey: Long = Long.MIN_VALUE
    var volumeLineKey: Long = Long.MIN_VALUE
    private var lastColumnLength = -1f
    private var highlighted = false

    /** 调整立柱长度,让底座始终落在桌面向下的 [lengthM] 处(地面)。 */
    fun setColumnLength(lengthM: Float) {
        if (lengthM == lastColumnLength) return
        lastColumnLength = lengthM
        column?.components[TransformComponent::class.java]?.apply {
            setScaleVector(Vector3(ThereminLayout.COLUMN_RADIUS, lengthM, ThereminLayout.COLUMN_RADIUS))
            setPosition(Vector3(0f, -ThereminLayout.TABLE_TOP_THICKNESS - lengthM / 2f, 0f))
        }
        base?.components[TransformComponent::class.java]
            ?.setPosition(Vector3(0f, -ThereminLayout.TABLE_TOP_THICKNESS - lengthM - ThereminLayout.BASE_THICKNESS / 2f, 0f))
    }

    /** 双手抓住桌面时,桌面微微发亮作为反馈。 */
    fun setGrabHighlight(on: Boolean) {
        if (on == highlighted) return
        highlighted = on
        tableTopMaterial?.setEmissiveColor(
            if (on) Color4(0.22f, 0.16f, 0.05f, 1f) else Color4(0f, 0f, 0f, 1f)
        )
    }
}

private val AMBER = Color4(1.0f, 0.62f, 0.16f, 1f)
private val CYAN = Color4(0.20f, 0.80f, 1.0f, 1f)
private const val BUILD_TAG = "Theremin"

/** 音高标尺的两种刻度(米):普通标准音一道短横,每个 C(八度)一道长横。 */
private val RULER_MINOR_TICK = Vector3(0.0075f, 0.0013f, 0.0013f)
private val RULER_MAJOR_TICK = Vector3(0.016f, 0.0018f, 0.0018f)

/**
 * 右手音高连线上的音高标尺。
 *
 * 结构是"一根尺子 + 一排刻度":尺子的原点在天线上离手最近的点,局部 +Y 指向手,
 * 刻度都是它的子节点,只沿局部 +Y 摆位置。所以手移动时每帧只改尺子一个 Transform;
 * 刻度之间的疏密、长短只在音域或线性度变了的时候重写。
 */
class PitchRulerVisual {
    var root: Entity? = null

    /** 刻度实体池,固定 [PitchRuler.MAX_MARKS] 根;超出的(更低的)音不画,实体保持隐藏。 */
    var ticks: List<Entity> = emptyList()

    /** 当前音域 / 线性度对应的刻度,按离天线的距离由近到远。 */
    var marks: List<PitchRuler.Mark> = emptyList()
    var marksKey: Long = Long.MIN_VALUE

    /** 已经亮起来的刻度数量:[PitchRuler.Mark] 里前 [visible] 根落在连线上。 */
    var visible: Int = 0

    /** 上一次写进 Transform 的连线状态;手没动就不重写。 */
    var lineKey: Long = Long.MIN_VALUE

    /** 换了一套刻度:重排每根刻度的位置和长短,并先把它们全部藏起来。 */
    fun applyMarks(marks: List<PitchRuler.Mark>) {
        this.marks = marks
        visible = 0
        ticks.forEachIndexed { index, tick ->
            val mark = marks.getOrNull(index)
            if (tick.enabled) tick.enabled = false
            if (mark == null) return@forEachIndexed
            tick.components[TransformComponent::class.java]?.apply {
                setPosition(Vector3(0f, mark.distanceM, 0f))
                setScaleVector(if (mark.octaveMark) RULER_MAJOR_TICK else RULER_MINOR_TICK)
            }
        }
    }

    /** 只显示离天线不超过 [lengthM] 的刻度,也就是落在连线上的那一段。 */
    fun showUpTo(lengthM: Float) {
        var target = 0
        while (target < marks.size && marks[target].distanceM <= lengthM) target++
        target = target.coerceAtMost(ticks.size)
        if (target > visible) {
            for (i in visible until target) ticks[i].enabled = true
        } else if (target < visible) {
            for (i in target until visible) ticks[i].enabled = false
        }
        visible = target
    }

    fun hide() = showUpTo(0f)
}

/** 圆环单位网格的管径占比:外半径 1、内半径 0.8,即管半径 0.1。 */
private const val UNIT_TORUS_INNER = 0.8f

/** 把默认沿 +Y 的圆柱转到沿 X / 沿 Z(旋钮、天线横杆、插孔)。 */
private val ALONG_X = Quat(Vector3(0f, 0f, 1f), (PI / 2.0).toFloat())
private val ALONG_Z = Quat(Vector3(1f, 0f, 0f), (PI / 2.0).toFloat())

/** 机身圆角半径(米)。 */
private const val BODY_RADIUS = 0.004f

/** 侧板圆角半径(米)。 */
private const val CHEEK_RADIUS = 0.003f

/** 桌面圆角半径(米)。 */
private const val TABLE_RADIUS = 0.006f

/** 机箱脚垫高度(米)。机箱的总体高度不变,脚垫占掉最底下这一截。 */
private const val FOOT_HEIGHT = 0.006f

/** 侧板厚度(米)。 */
private const val CHEEK_THICKNESS = 0.014f

/** 侧板比机身高出多少(米)。 */
private const val CHEEK_RISE = 0.0015f

/**
 * 用代码搭出一张摆着特雷门琴的小桌:桌面、立柱、底座,加上机箱、侧板、面板、旋钮、
 * 音高天线(右侧竖杆)、音量天线(左侧横环),以及手部标记和测距连线。
 *
 * 坐标单位是米,原点在桌面中心;调用方负责设置 [ThereminSceneRefs.root] 的位置(桌面高度)和朝向。
 *
 * 网格只建四种"单位网格"(长方体、圆柱、球、圆环),各部件靠缩放得到自己的尺寸。
 * 真机上创建网格是搭建场景里最慢的一步(冷启动时每个约 0.6 秒),这样可以把网格数量从 14 个减到 4 个。
 * 圆角也用这四种网格拼出来(见 [RigBuilder.roundedBox]),所以整机不新增任何网格。
 * 搭建过程每建一个实体就让出一次主线程,避免长时间阻塞。
 *
 * @param hudPanelId 面板附件的 id;传 null 表示这个场景不挂面板。
 * @param columnLength 立柱长度(米),即桌面到地面的距离。
 * @param hudPosition 面板在桌面坐标系里的位置(米)。
 */
/**
 * 挂到场景里的一块面板:附件 id、在桌面坐标系里的位置(米)、绕竖直轴的朝向(弧度)。
 * [yaw] 一般用 [yawFacingUser] 算,让每块面板都转向用户,而不是并排朝同一个方向。
 */
data class PanelAttachment(
    val id: String,
    val position: Vector3,
    val yaw: Float = 0f,
)

/**
 * 面板摆在 [position] 时,要绕竖直轴转多少才能正对用户。
 *
 * 面板默认朝 +Z(用户方向),用户约在桌子坐标的 (0, 0, [userDistanceM]),
 * 所以朝向就是"从面板指向用户"的水平方向。
 *
 * 这个距离很关键:两米外看窗口时,横移 0.3 米只要转 9°;演奏时人在 0.55 米,
 * 同样的偏移要转 30°。按错了面板就会斜得读不了。
 */
internal fun yawFacingUser(position: Vector3, userDistanceM: Float): Float =
    kotlin.math.atan2(-position.x, userDistanceM - position.z)

suspend fun buildThereminRig(
    content: SpatialViewContent,
    attachments: SpatialViewAttachments,
    refs: ThereminSceneRefs,
    columnLength: Float,
    panels: List<PanelAttachment>,
) {
    val buildStart = System.nanoTime()

    // 四种单位网格
    buildMeshNanos = 0L
    val meshes = UnitMeshes(
        box = timedMesh("box") { MeshResource.createBox(Vector3(1f, 1f, 1f)) },
        cylinder = timedMesh("cylinder") { MeshResource.createCylinder(1f, 1f) },
        sphere = timedMesh("sphere") { MeshResource.createSphere(1f) },
        torus = timedMesh("torus") { MeshResource.createTorus(1f, UNIT_TORUS_INNER) },
    )
    val meshNanos = buildMeshNanos

    val materials = RigMaterials()
    val textureNanos = System.nanoTime() - buildStart - meshNanos
    val root = Entity()
    val rig = RigBuilder(root, meshes)
    rig.buildTable(refs, materials, columnLength)
    rig.buildCabinet(materials)
    rig.buildAntennas(materials)
    rig.buildHandMarkers(refs, materials)

    content.addEntity(root)
    refs.root = root
    Log.i(
        BUILD_TAG,
        "scene built in ${(System.nanoTime() - buildStart) / 1_000_000} ms " +
            "(mesh ${meshNanos / 1_000_000} ms, textures ${textureNanos / 1_000_000} ms, " +
            "entity ${rig.entityNanos / 1_000_000} ms, addChild ${rig.addChildNanos / 1_000_000} ms, " +
            "${rig.partCount} parts)",
    )

    // 面板挂在桌子上方(控制台在左斜前,动作按钮在正前)
    for (panel in panels) {
        val entity = attachments.entity(panel.id) ?: continue
        entity.components[TransformComponent::class.java]?.apply {
            setPosition(panel.position)
            if (panel.yaw != 0f) setQuaternion(Quat(Vector3(0f, 1f, 0f), panel.yaw))
        }
        root.addChild(entity)
        // 挂上场景之后才显示(Stage 的面板会被提前组合出来,之前一直是藏着的)
        entity.enabled = true
        refs.hud = entity
    }
}

/** 四种单位网格:长方体、圆柱、球、圆环。所有部件都靠缩放它们得到尺寸。 */
private class UnitMeshes(
    val box: MeshResource,
    val cylinder: MeshResource,
    val sphere: MeshResource,
    val torus: MeshResource,
)

/** 前面板的尺寸(米),以及面板上各个零件的位置(米,原点在面板中心)。 */
private const val PANEL_WIDTH = 0.476f
private const val PANEL_HEIGHT = 0.066f
private val KNOB_X = listOf(-0.15f, -0.05f, 0.05f, 0.15f)
private val KNOB_LABELS = listOf("VOLUME", "PITCH", "WAVEFORM", "TIMBRE")
private const val SWITCH_X = -0.213f
private const val LED_X = 0.213f

/**
 * 整机用到的材质。
 * 三种木头共用一张木纹贴图,靠底色区分深浅;前面板的刻度和文字印在贴图里(底色留白)。
 */
private class RigMaterials {
    private val grain = ThereminTextures.wood(seed = 7)

    val tableWood = woodMaterial(0.30f, 0.195f, 0.125f, roughness = 0.50f)
    val wood = woodMaterial(0.46f, 0.28f, 0.16f, roughness = 0.45f)
    val cheekWood = woodMaterial(0.27f, 0.155f, 0.085f, roughness = 0.42f)
    val darkMetal = pbr(0.09f, 0.09f, 0.10f, roughness = 0.42f, metallic = 0.85f)
    val panel = pbr(1f, 1f, 1f, roughness = 0.40f, metallic = 0.35f).apply {
        setBaseColorTexture(
            ThereminTextures.frontPanel(
                ThereminTextures.PanelPrint(
                    PANEL_WIDTH,
                    PANEL_HEIGHT,
                    KNOB_X.toFloatArray(),
                    KNOB_LABELS,
                    SWITCH_X,
                    LED_X,
                )
            )
        )
    }
    val backPanel = pbr(0.045f, 0.045f, 0.05f, roughness = 0.40f, metallic = 0.5f)
    val chrome = pbr(0.86f, 0.87f, 0.90f, roughness = 0.18f, metallic = 1f)
    val brass = pbr(0.83f, 0.62f, 0.30f, roughness = 0.28f, metallic = 1f)
    val bakelite = pbr(0.03f, 0.03f, 0.035f, roughness = 0.28f)
    val rubber = pbr(0.02f, 0.02f, 0.02f, roughness = 0.90f)
    val ivory = pbr(0.86f, 0.83f, 0.74f, roughness = 0.50f)
    val led = UnlitMaterial.create().apply { setBaseColor(Color4(0.25f, 1.0f, 0.45f, 1f)) }
    val rightTint = UnlitMaterial.create().apply { setBaseColor(AMBER) }
    val leftTint = UnlitMaterial.create().apply { setBaseColor(CYAN) }

    private fun woodMaterial(r: Float, g: Float, b: Float, roughness: Float): PhysicallyBasedMaterial =
        pbr(r, g, b, roughness).apply { setBaseColorTexture(grain) }
}

private fun pbr(r: Float, g: Float, b: Float, roughness: Float, metallic: Float = 0f) =
    PhysicallyBasedMaterial.create().apply {
        setBaseColor(Color4(r, g, b, 1f))
        setRoughness(roughness)
        setMetallic(metallic)
    }

/** 长方体的六个面,用来告诉 [RigBuilder.roundedBox] 哪些面贴着别的零件、不需要圆角。 */
private enum class Side(val axis: Int, val positive: Boolean) {
    X_NEG(0, false), X_POS(0, true),
    Y_NEG(1, false), Y_POS(1, true),
    Z_NEG(2, false), Z_POS(2, true);

    companion object {
        fun of(axis: Int, positive: Boolean) = entries[axis * 2 + if (positive) 1 else 0]
    }
}

/**
 * 往场景里逐个添加零件。建实体、挂到父节点分步计时;每建一个实体让出一次主线程。
 */
private class RigBuilder(private val root: Entity, private val meshes: UnitMeshes) {
    var entityNanos = 0L
        private set
    var addChildNanos = 0L
        private set
    var partCount = 0
        private set

    suspend fun part(
        mesh: MeshResource,
        material: Material,
        position: Vector3,
        scale: Vector3,
        rotation: Quat? = null,
        parent: Entity = root,
        visible: Boolean = true,
    ): ModelEntity {
        val t1 = System.nanoTime()
        val entity = ModelEntity(mesh, material)
        entity.components[TransformComponent::class.java]?.apply {
            setPosition(position)
            setScaleVector(scale)
            if (rotation != null) setQuaternion(rotation)
        }
        entity.enabled = visible
        val t2 = System.nanoTime()
        parent.addChild(entity)
        val t3 = System.nanoTime()
        entityNanos += t2 - t1
        addChildNanos += t3 - t2
        partCount++
        yield()
        return entity
    }

    suspend fun box(material: Material, center: Vector3, size: Vector3, parent: Entity = root): ModelEntity =
        part(meshes.box, material, center, size, parent = parent)

    suspend fun cylinder(
        material: Material,
        center: Vector3,
        radius: Float,
        height: Float,
        rotation: Quat? = null,
        parent: Entity = root,
    ): ModelEntity = part(meshes.cylinder, material, center, Vector3(radius, height, radius), rotation, parent)

    suspend fun sphere(material: Material, center: Vector3, radius: Float, parent: Entity = root): ModelEntity =
        part(meshes.sphere, material, center, Vector3(radius, radius, radius), parent = parent)

    /**
     * 圆角长方体:一个方块,加上每条棱边一根圆柱、每个角一个球。
     * 圆柱和球都和方块的表面相切,法线也连续,所以外形与真正的"圆角长方体网格"一样;
     * 但不用为每种尺寸新建网格 —— 真机上每多一种网格,冷启动就多约 0.5 秒。
     * 代价是每个圆角长方体多 4~20 个实体。
     *
     * [unrounded] 列出不需要圆角的面(它们贴着别的零件,看不见):
     * 落在这些面上的棱边和角都不生成,方块在这些面上也不内缩。
     */
    suspend fun roundedBox(
        material: Material,
        center: Vector3,
        size: Vector3,
        radius: Float,
        unrounded: Set<Side> = emptySet(),
    ) {
        val half = floatArrayOf(size.x / 2f, size.y / 2f, size.z / 2f)
        // 方块在每个面上内缩一个圆角半径(不圆角的面除外),圆角正好补回原来的外形
        val low = FloatArray(3) { axis -> -half[axis] + if (Side.of(axis, false) in unrounded) 0f else radius }
        val high = FloatArray(3) { axis -> half[axis] - if (Side.of(axis, true) in unrounded) 0f else radius }
        val mid = FloatArray(3) { axis -> (low[axis] + high[axis]) / 2f }
        val span = FloatArray(3) { axis -> high[axis] - low[axis] }
        fun at(x: Float, y: Float, z: Float) = Vector3(center.x + x, center.y + y, center.z + z)
        fun vec(x: Float, y: Float, z: Float) = Vector3(x, y, z)

        box(material, at(mid[0], mid[1], mid[2]), vec(span[0], span[1], span[2]))

        // 棱边:沿 axis 方向的圆柱,位置由另外两个方向上的正负号决定
        for (axis in 0..2) {
            val a = (axis + 1) % 3
            val b = (axis + 2) % 3
            for (positiveA in listOf(false, true)) {
                for (positiveB in listOf(false, true)) {
                    if (Side.of(a, positiveA) in unrounded || Side.of(b, positiveB) in unrounded) continue
                    val p = FloatArray(3)
                    p[a] = (if (positiveA) 1f else -1f) * (half[a] - radius)
                    p[b] = (if (positiveB) 1f else -1f) * (half[b] - radius)
                    p[axis] = mid[axis]
                    val rotation = when (axis) {
                        0 -> ALONG_X
                        2 -> ALONG_Z
                        else -> null
                    }
                    cylinder(material, at(p[0], p[1], p[2]), radius, span[axis], rotation)
                }
            }
        }

        // 角:三个方向上各取一个正负号
        for (positiveX in listOf(false, true)) {
            for (positiveY in listOf(false, true)) {
                for (positiveZ in listOf(false, true)) {
                    if (Side.of(0, positiveX) in unrounded ||
                        Side.of(1, positiveY) in unrounded ||
                        Side.of(2, positiveZ) in unrounded
                    ) {
                        continue
                    }
                    val x = (if (positiveX) 1f else -1f) * (half[0] - radius)
                    val y = (if (positiveY) 1f else -1f) * (half[1] - radius)
                    val z = (if (positiveZ) 1f else -1f) * (half[2] - radius)
                    sphere(material, at(x, y, z), radius)
                }
            }
        }
    }

    /** 小桌:圆角桌面 + 立柱 + 底座。 */
    suspend fun buildTable(refs: ThereminSceneRefs, m: RigMaterials, columnLength: Float) {
        val layout = ThereminLayout
        val under = -layout.TABLE_TOP_THICKNESS

        // 桌面:上沿圆角,底面保持平直
        roundedBox(
            m.tableWood,
            Vector3(0f, under / 2f, 0f),
            Vector3(layout.tableTopSize.x, layout.tableTopSize.y, layout.tableTopSize.z),
            TABLE_RADIUS,
            unrounded = setOf(Side.Y_NEG),
        )
        refs.tableTopMaterial = m.tableWood

        // 立柱顶部的安装盘和黄铜装饰环
        cylinder(m.darkMetal, Vector3(0f, under - 0.003f, 0f), 0.065f, 0.006f)
        cylinder(m.brass, Vector3(0f, under - 0.006f - 0.005f, 0f), 0.031f, 0.010f)

        // 立柱:长度随桌面高度伸缩
        refs.column = cylinder(m.darkMetal, Vector3.ZERO, layout.COLUMN_RADIUS, 1f)

        // 底座:圆盘 + 一圈台阶 + 黄铜装饰环,挂在同一个父节点下,立柱伸缩时一起移动
        val base = Entity()
        root.addChild(base)
        refs.base = base
        val baseTop = layout.BASE_THICKNESS / 2f
        cylinder(m.darkMetal, Vector3.ZERO, layout.BASE_RADIUS, layout.BASE_THICKNESS, parent = base)
        cylinder(m.darkMetal, Vector3(0f, baseTop + 0.004f, 0f), 0.135f, 0.008f, parent = base)
        cylinder(m.brass, Vector3(0f, baseTop + 0.008f + 0.003f, 0f), 0.034f, 0.006f, parent = base)

        refs.setColumnLength(columnLength)
    }

    /** 机箱:脚垫、机身、两侧侧板、前面板(黄铜底板、面板、旋钮、指示灯、开关)和背板。 */
    suspend fun buildCabinet(m: RigMaterials) {
        val layout = ThereminLayout
        val center = layout.cabinetCenter
        val size = layout.cabinetSize
        val bodyTop = size.y
        val bodyHeight = bodyTop - FOOT_HEIGHT
        val bodyDepth = size.z - 0.006f
        val bodyFront = bodyDepth / 2f
        val bodyFace = bodyFront - BODY_RADIUS
        val bodyWidth = size.x - 2f * CHEEK_THICKNESS

        // 四个橡胶脚垫
        for (x in listOf(-0.215f, 0.215f)) {
            for (z in listOf(-0.08f, 0.08f)) {
                cylinder(m.rubber, Vector3(x, FOOT_HEIGHT / 2f, z), 0.013f, FOOT_HEIGHT)
            }
        }

        // 机身:左右两面贴着侧板,不需要圆角
        roundedBox(
            m.wood,
            Vector3(0f, FOOT_HEIGHT + bodyHeight / 2f, 0f),
            Vector3(bodyWidth, bodyHeight, bodyDepth),
            BODY_RADIUS,
            unrounded = setOf(Side.X_NEG, Side.X_POS),
        )

        // 两侧的深色侧板:比机身高 1.5 毫米,前后各多出 3 毫米,内侧贴着机身
        val cheekHeight = bodyHeight + CHEEK_RISE
        val cheekCenter = Vector3(size.x / 2f - CHEEK_THICKNESS / 2f, FOOT_HEIGHT + cheekHeight / 2f, 0f)
        val cheekSize = Vector3(CHEEK_THICKNESS, cheekHeight, size.z)
        roundedBox(m.cheekWood, Vector3(-cheekCenter.x, cheekCenter.y, 0f), cheekSize, CHEEK_RADIUS, setOf(Side.X_POS))
        roundedBox(m.cheekWood, cheekCenter, cheekSize, CHEEK_RADIUS, setOf(Side.X_NEG))

        // 顶面的黄铜嵌线
        box(
            m.brass,
            Vector3(0f, bodyTop + 0.0005f, bodyFace - 0.011f),
            Vector3(bodyWidth - 0.03f, 0.001f, 0.0025f),
        )

        // 前面板:黄铜底板四边比面板多露出 4 毫米;面板表面比侧板正面低 2.5 毫米,像嵌在两块侧板之间
        val panelFace = bodyFace + 0.0045f
        box(m.brass, Vector3(center.x, center.y, bodyFace + 0.00125f), Vector3(PANEL_WIDTH + 0.008f, PANEL_HEIGHT + 0.008f, 0.0025f))
        box(m.panel, Vector3(center.x, center.y, bodyFace + 0.0035f), Vector3(PANEL_WIDTH, PANEL_HEIGHT, 0.002f))

        // 四个旋钮:黄铜裙边 + 黑色旋钮体 + 象牙色指针,指针各停在不同位置
        val pointerAngle = listOf(-2.1f, -0.6f, 0.5f, 1.9f)
        val knobFace = panelFace + 0.016f
        for (i in KNOB_X.indices) {
            val x = center.x + KNOB_X[i]
            cylinder(m.brass, Vector3(x, center.y, panelFace + 0.0015f), 0.0135f, 0.003f, ALONG_Z)
            cylinder(m.bakelite, Vector3(x, center.y, panelFace + 0.0095f), 0.0105f, 0.013f, ALONG_Z)
            val angle = pointerAngle[i]
            val reach = 0.0052f
            part(
                meshes.box,
                m.ivory,
                Vector3(x - sin(angle) * reach, center.y + cos(angle) * reach, knobFace + 0.0004f),
                Vector3(0.0016f, 0.0075f, 0.0008f),
                Quat(Vector3(0f, 0f, 1f), angle),
            )
        }

        // 电源指示灯:镀铬灯座 + 发光罩
        val ledX = center.x + LED_X
        cylinder(m.chrome, Vector3(ledX, center.y, panelFace + 0.0012f), 0.0052f, 0.0024f, ALONG_Z)
        part(
            meshes.sphere,
            m.led,
            Vector3(ledX, center.y, panelFace + 0.0024f),
            Vector3(0.0034f, 0.0034f, 0.0024f),
        )

        // 拨动开关:螺母(用圆柱近似)+ 向上翘起的拨杆
        val switchX = center.x + SWITCH_X
        cylinder(m.chrome, Vector3(switchX, center.y, panelFace + 0.001f), 0.0055f, 0.002f, ALONG_Z)
        val leverTilt = 0.35f
        val leverLength = 0.013f
        part(
            meshes.cylinder,
            m.chrome,
            Vector3(
                switchX,
                center.y + sin(leverTilt) * leverLength / 2f,
                panelFace + 0.002f + cos(leverTilt) * leverLength / 2f,
            ),
            Vector3(0.0016f, leverLength, 0.0016f),
            Quat(Vector3(1f, 0f, 0f), (PI / 2.0).toFloat() - leverTilt),
        )

        // 背板:黑色面板 + 三个插孔(镀铬环 + 黑色孔)
        val backFace = -bodyFace
        box(m.backPanel, Vector3(center.x, center.y, backFace - 0.001f), Vector3(0.40f, 0.05f, 0.002f))
        for (x in listOf(0.09f, 0.12f, 0.15f)) {
            part(
                meshes.torus,
                m.chrome,
                Vector3(center.x + x, center.y, backFace - 0.0022f),
                Vector3(0.0065f, 0.0065f, 0.0065f),
                ALONG_Z,
            )
            cylinder(m.rubber, Vector3(center.x + x, center.y, backFace - 0.0024f), 0.0042f, 0.0012f, ALONG_Z)
        }
    }

    /**
     * 两根天线。感应用的几何(竖杆的线段、横环的圆环)取自 [ThereminLayout],
     * 这里加的法兰、绝缘座、球头、夹座都只是外观,不改变测距。
     */
    suspend fun buildAntennas(m: RigMaterials) {
        val layout = ThereminLayout

        // 音高天线:法兰盘 + 绝缘座 + 黄铜箍 + 竖杆 + 球头
        val base = layout.pitchRodBase
        val top = layout.pitchRodTop
        cylinder(m.chrome, Vector3(base.x, base.y + 0.0015f, base.z), 0.017f, 0.003f)
        cylinder(m.bakelite, Vector3(base.x, base.y + 0.011f, base.z), 0.0105f, 0.016f)
        cylinder(m.brass, Vector3(base.x, base.y + 0.023f, base.z), 0.0068f, 0.008f)
        cylinder(m.chrome, Vector3(base.x, (base.y + top.y) / 2f, base.z), 0.0035f, top.y - base.y)
        sphere(m.chrome, Vector3(top.x, top.y, top.z), 0.0062f)

        // 音量天线:横环 + 固定在左侧板上的绝缘夹(环离机箱最近的那一段从夹子里穿过去)
        val loop = layout.volumeLoopCenter
        val radius = layout.volumeLoopRadius
        part(meshes.torus, m.chrome, Vector3(loop.x, loop.y, loop.z), Vector3(radius, radius, radius))
        val jointX = loop.x + radius
        box(m.bakelite, Vector3(jointX - 0.0015f, loop.y - 0.0025f, loop.z), Vector3(0.015f, 0.023f, 0.024f))
        sphere(m.chrome, Vector3(jointX - 0.0015f, loop.y - 0.0085f, loop.z + 0.012f), 0.0016f)
        sphere(m.chrome, Vector3(jointX - 0.0015f, loop.y + 0.0035f, loop.z + 0.012f), 0.0016f)
    }

    /** 手部标记(标出"手上离天线最近的点")和测距连线:初始隐藏。标记外面套一圈细环,更显眼。 */
    suspend fun buildHandMarkers(refs: ThereminSceneRefs, m: RigMaterials) {
        val layout = ThereminLayout
        val markerScale = Vector3(layout.MARKER_RADIUS, layout.MARKER_RADIUS, layout.MARKER_RADIUS)
        val haloScale = Vector3(1.7f, 1.7f, 1.7f)

        refs.rightMarker = part(meshes.sphere, m.rightTint, Vector3.ZERO, markerScale, visible = false)
        refs.leftMarker = part(meshes.sphere, m.leftTint, Vector3.ZERO, markerScale, visible = false)
        // 细环挂在标记下面:标记的缩放是 0.01,所以环的缩放写成相对值
        part(meshes.torus, m.rightTint, Vector3.ZERO, haloScale, parent = refs.rightMarker!!)
        part(meshes.torus, m.leftTint, Vector3.ZERO, haloScale, parent = refs.leftMarker!!)

        val lineScale = Vector3(layout.LINE_RADIUS, 1f, layout.LINE_RADIUS)
        refs.pitchLine = part(meshes.cylinder, m.rightTint, Vector3.ZERO, lineScale, visible = false)
        refs.volumeLine = part(meshes.cylinder, m.leftTint, Vector3.ZERO, lineScale, visible = false)

        // 音高标尺:一根"尺子"父节点 + 一排刻度。父节点每帧对准"天线最近点 → 手"的连线,
        // 刻度只沿局部 +Y 摆位置,所以每帧只动父节点一个 Transform。
        // 刻度按音域预建到上限,换音域时只改位置和长短,不再新建实体(真机上新建实体不便宜)。
        val rulerRoot = Entity()
        root.addChild(rulerRoot)
        refs.ruler.root = rulerRoot
        val ticks = ArrayList<Entity>(PitchRuler.MAX_MARKS)
        repeat(PitchRuler.MAX_MARKS) {
            ticks += part(
                meshes.box,
                m.rightTint,
                Vector3.ZERO,
                RULER_MINOR_TICK,
                parent = rulerRoot,
                visible = false,
            )
        }
        refs.ruler.ticks = ticks
    }
}

/** 临时调试:打印网格的顶点位置、法线和 UV,用来确定贴图方向。 */
private var buildMeshNanos = 0L

/** 创建网格并记录耗时。真机上这一步是场景搭建的主要开销。 */
private suspend fun timedMesh(name: String, create: () -> MeshResource): MeshResource {
    val start = System.nanoTime()
    val mesh = create()
    val elapsed = System.nanoTime() - start
    buildMeshNanos += elapsed
    Log.i(BUILD_TAG, "mesh $name created in ${elapsed / 1_000_000} ms")
    yield()
    return mesh
}
