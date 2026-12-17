package com.example.theremin.content

import android.util.Log
import com.example.theremin.audio.PitchRuler
import com.example.theremin.engine.ThereminLayout
import com.example.theremin.engine.Vec3
import com.pico.spatial.core.container.SpatialViewContent
import com.pico.spatial.core.ecs.DirectionalLightComponent
import com.pico.spatial.core.ecs.Entity
import com.pico.spatial.core.ecs.ModelEntity
import com.pico.spatial.core.ecs.SpotLightComponent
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
import kotlin.math.acos
import kotlin.math.cos
import kotlin.math.sin
import kotlin.math.sqrt
import kotlinx.coroutines.yield

/** 场景里需要每帧更新的实体引用。System 拿到的是这一份,而不是实体本身。 */
class ThereminSceneRefs {
    /** 桌面中心。整台琴和小桌都挂在它下面,移动或转动它就等于移动整张桌子。 */
    var root: Entity? = null
    var column: Entity? = null

    /** 立柱上的两道黄铜箍:位置按柱长的比例算,抓桌改高度时跟着走。 */
    var columnCollars: List<Entity> = emptyList()

    /** 底座组件的父节点(圆盘、台阶、装饰环都挂在它下面),位置在圆盘中心。 */
    var base: Entity? = null
    var tableTopMaterial: PhysicallyBasedMaterial? = null
    var hud: Entity? = null
    internal var lessonMarkers: GameMarkers? = null
    internal var hall: Entity? = null
    internal var scopePanel: Entity? = null

    var rightMarker: Entity? = null
    var leftMarker: Entity? = null

    /** 音高测距线:参与音高的那一段(天线最近点 → 手部控制点在测量轴上的投影)。 */
    var pitchLine: Entity? = null

    /** 音高测距的垂线:轴模式下从测量轴垂到手,不参与音高计算,只画出来做参照。 */
    var pitchAuxLine: Entity? = null
    var volumeLine: Entity? = null

    /** 右手音高连线上的音高标尺(标准音的刻度)。 */
    val ruler = PitchRulerVisual()

    /**
     * 游戏模式复用场景的单位网格和材质(见 [buildGameMarkers]):
     * 真机上新建网格是搭场景的主要开销,目标环不该再单独建一套。
     */
    internal var unitMeshes: UnitMeshes? = null
    internal var rigMaterials: RigMaterials? = null

    /**
     * 前面板 POWER 开关:拨杆的转轴(桌面本地坐标,米)和拨杆父节点。
     * 手部逻辑靠 [powerSwitchPivot] 判断捏合点有没有落在开关上。
     */
    var powerSwitchPivot: Vec3? = null
    private var powerSwitchLever: Entity? = null
    private var powerLamp: UnlitMaterial? = null
    private var powerState: Boolean? = null

    // 上一次写入的值,用来跳过没有变化的小数帧,避免每帧分配和同步
    var rightMarkerAt: Vec3? = null
    var leftMarkerAt: Vec3? = null
    var pitchLineKey: Long = Long.MIN_VALUE
    var pitchAuxLineKey: Long = Long.MIN_VALUE
    var volumeLineKey: Long = Long.MIN_VALUE
    private var lastColumnLength = -1f
    private var highlighted = false

    /**
     * 调整立柱长度,让底座始终落在桌面向下的 [lengthM] 处(地面)。
     *
     * 柱顶固定在 [COLUMN_TOP_Y](藏在黄铜套筒里),柱底坐在底座喇叭口的顶端;
     * 两根黄铜箍按柱长的固定比例摆放,所以桌子升高/降低时箍不会跑到桌面或底座里去。
     */
    fun setColumnLength(lengthM: Float) {
        if (lengthM == lastColumnLength) return
        lastColumnLength = lengthM
        val baseCenterY = -ThereminLayout.TABLE_TOP_THICKNESS - lengthM - ThereminLayout.BASE_THICKNESS / 2f
        val columnBottom = baseCenterY + BASE_STEP_TOP_Y + BASE_FLARE_HEIGHT
        val columnHeight = (COLUMN_TOP_Y - columnBottom).coerceAtLeast(0.01f)
        column?.components[TransformComponent::class.java]?.apply {
            setScaleVector(Vector3(ThereminLayout.COLUMN_RADIUS, columnHeight, ThereminLayout.COLUMN_RADIUS))
            setPosition(Vector3(0f, columnBottom + columnHeight / 2f, 0f))
        }
        base?.components[TransformComponent::class.java]
            ?.setPosition(Vector3(0f, baseCenterY, 0f))
        for ((index, collar) in columnCollars.withIndex()) {
            val fraction = COLUMN_COLLAR_FRACTIONS.getOrElse(index) { 0.5f }
            collar.components[TransformComponent::class.java]
                ?.setPosition(Vector3(0f, COLUMN_TOP_Y - columnHeight * fraction, 0f))
        }
    }

    /** 双手抓住桌面时,桌面微微发亮作为反馈。 */
    fun setGrabHighlight(on: Boolean) {
        if (on == highlighted) return
        highlighted = on
        tableTopMaterial?.setEmissiveColor(
            if (on) Color4(0.22f, 0.16f, 0.05f, 1f) else Color4(0f, 0f, 0f, 1f)
        )
    }

    /** 记录 POWER 开关的拨杆和指示灯(搭场景时调用一次)。 */
    internal fun setPowerSwitch(lever: Entity, pivot: Vector3, lamp: UnlitMaterial?) {
        powerSwitchLever = lever
        powerSwitchPivot = Vec3(pivot.x, pivot.y, pivot.z)
        powerLamp = lamp
    }

    /**
     * 开关状态:ON 拨杆朝上、指示灯亮绿;OFF 拨杆朝下、指示灯灭。
     * 只改拨杆一个四元数和灯的颜色;状态没变就直接跳过(每帧都会调用)。
     */
    fun setPower(on: Boolean) {
        if (powerState == on) return
        powerState = on
        powerSwitchLever?.components[TransformComponent::class.java]
            ?.setQuaternion(powerLeverQuaternion(on))
        powerLamp?.setBaseColor(if (on) POWER_LAMP_ON else POWER_LAMP_OFF)
    }

    /** 当前乐器宽度倍数(1 = 原始宽度,见 [ThereminLayout.MIN_STRETCH])。 */
    var stretch: Float = ThereminLayout.MIN_STRETCH
        private set

    /** 机箱当前的半宽(米);加宽手势用它判断手是不是捏在琴的左右两边。 */
    fun cabinetHalfWidth(): Float = ThereminLayout.cabinetHalfWidth(stretch)

    /** 机身和桌面:整组沿 X 缩放(它们左右对称,单纯拉长不会变形)。 */
    private var bodyGroup: Entity? = null
    private var tableTopGroup: Entity? = null

    /** 两块侧板:位置跟着机身半宽走,自身不拉伸。 */
    private var leftCheek: Entity? = null
    private var rightCheek: Entity? = null

    /** 只沿 X 往外挪的零件(脚垫、两根天线):记录建好时的位置,加宽时 x 按倍数放大。 */
    private val scaledParts = ArrayList<ScaledPart>()

    /** 两根天线(各自挂成一组):加宽时跟着机箱侧板往外,和机箱边沿的距离不变。 */
    private var pitchAntenna: Entity? = null
    private var volumeAntenna: Entity? = null

    /** 机身木料:加宽时微微发亮,给一点反馈。 */
    var bodyMaterial: PhysicallyBasedMaterial? = null
    private var stretchHighlighted = false

    private class ScaledPart(val entity: Entity, val base: Vector3)

    /** 登记一个"加宽时只移动、不缩放"的节点:参数是它建好时的位置。 */
    fun trackScaled(entity: Entity, base: Vector3) {
        scaledParts += ScaledPart(entity, base)
    }

    internal fun setBodyGroup(entity: Entity) {
        bodyGroup = entity
    }

    internal fun setTableTopGroup(entity: Entity) {
        tableTopGroup = entity
    }

    internal fun setCheeks(left: Entity, right: Entity) {
        leftCheek = left
        rightCheek = right
    }

    internal fun setAntennas(pitch: Entity, volume: Entity) {
        pitchAntenna = pitch
        volumeAntenna = volume
    }

    /**
     * 把乐器调成 [stretch] 倍宽。只拉 X:
     * 机身和桌面整组缩放;侧板、脚垫、两根天线按比例往外挪(自己不变形);
     * 前面板、旋钮、背板留在中间不动 —— 琴变宽,控制面板还是原来那么大。
     */
    fun setInstrumentStretch(stretch: Float) {
        val next = ThereminLayout.clampStretch(stretch)
        this.stretch = next
        bodyGroup?.components[TransformComponent::class.java]?.setScaleVector(Vector3(next, 1f, 1f))
        tableTopGroup?.components[TransformComponent::class.java]?.setScaleVector(Vector3(next, 1f, 1f))

        // 侧板内侧贴着机身边缘:机身本身按 next 拉伸,侧板厚度不变,所以按机身半宽重新摆
        val halfBody = (ThereminLayout.cabinetSize.x / 2f - CHEEK_THICKNESS) * next
        leftCheek?.components[TransformComponent::class.java]
            ?.setPosition(Vector3(-(halfBody + CHEEK_THICKNESS / 2f), 0f, 0f))
        rightCheek?.components[TransformComponent::class.java]
            ?.setPosition(Vector3(halfBody + CHEEK_THICKNESS / 2f, 0f, 0f))

        for (part in scaledParts) {
            part.entity.components[TransformComponent::class.java]
                ?.setPosition(Vector3(part.base.x * next, part.base.y, part.base.z))
        }

        // 天线装在侧板上:位置由"机箱边沿 + 固定间距"算,不是简单按倍数放大
        pitchAntenna?.components[TransformComponent::class.java]
            ?.setPosition(Vector3(ThereminLayout.pitchRodBaseAt(next).x, 0f, 0f))
        volumeAntenna?.components[TransformComponent::class.java]
            ?.setPosition(Vector3(ThereminLayout.volumeLoopCenterAt(next).x, 0f, 0f))
    }

    /** 双手捏住琴的两侧往两边拉时,机身微微发亮作为反馈。 */
    fun setStretchHighlight(on: Boolean) {
        if (on == stretchHighlighted) return
        stretchHighlighted = on
        bodyMaterial?.setEmissiveColor(
            if (on) Color4(0.10f, 0.11f, 0.13f, 1f) else Color4(0f, 0f, 0f, 1f)
        )
    }
}

private val AMBER = Color4(1.0f, 0.62f, 0.16f, 1f)
private val CYAN = Color4(0.20f, 0.80f, 1.0f, 1f)
private const val BUILD_TAG = "Theremin"

/**
 * 八度内 12 个音级(C、C#、…、B)的刻度颜色。
 * 同一个音级跨八度同色,所以数八度看刻度的长短(C 最长),认音级看颜色。
 * 颜色都在中高明度上拉开色相,深色桌面上也分得清。
 */
internal val PITCH_CLASS_COLORS: List<Color4> = listOf(
    Color4(0.90f, 0.32f, 0.18f, 1f), // C  朱红
    Color4(0.94f, 0.52f, 0.12f, 1f), // C# 橙
    Color4(0.92f, 0.74f, 0.14f, 1f), // D  金
    Color4(0.64f, 0.78f, 0.16f, 1f), // D# 黄绿
    Color4(0.26f, 0.70f, 0.32f, 1f), // E  绿
    Color4(0.14f, 0.66f, 0.50f, 1f), // F  青绿
    Color4(0.16f, 0.62f, 0.82f, 1f), // F# 青
    Color4(0.22f, 0.46f, 0.88f, 1f), // G  蓝
    Color4(0.42f, 0.36f, 0.84f, 1f), // G# 靛
    Color4(0.60f, 0.32f, 0.80f, 1f), // A  紫
    Color4(0.82f, 0.28f, 0.64f, 1f), // A# 品红
    Color4(0.92f, 0.36f, 0.48f, 1f), // B  玫红
)

/** 音高标尺的两种刻度(米):普通标准音一道短横,每个 C(八度)一道长横。 */
private val RULER_MINOR_TICK = Vector3(0.0075f, 0.0013f, 0.0013f)
private val RULER_MAJOR_TICK = Vector3(0.016f, 0.0018f, 0.0018f)

/**
 * 右手音高连线上的音高标尺。
 *
 * 结构是"一根尺子 + 一排刻度":尺子的原点在天线上离手最近的点,局部 +Y 指向手,
 * 刻度都是它的子节点,只沿局部 +Y 摆位置。所以手移动时每帧只改尺子一个 Transform;
 * 刻度之间的疏密、长短只在音域或线性度变了的时候重写。
 *
 * 刻度按音级上色:12 个音级各有自己的实体池,颜色是搭场景时定好的。
 * 换音域时只从池里取实体、改位置和长短,不新建实体(真机上新建实体不便宜)。
 */
class PitchRulerVisual {
    var root: Entity? = null

    /** 按音级分组的刻度实体池,索引 0 = C、……、11 = B。 */
    var ticksByPitchClass: List<List<Entity>> = emptyList()

    /** 当前音域 / 线性度对应的刻度,按离天线的距离由近到远。 */
    var marks: List<PitchRuler.Mark> = emptyList()

    /** 与 [marks] 一一对应的刻度实体。 */
    var activeTicks: List<Entity> = emptyList()

    /** [marks] 是由哪套音域 / 线性度算出来的,没变就不用重算。 */
    var marksKey: Long = Long.MIN_VALUE

    /** 已经亮起来的刻度数量:[marks] 里前 [visible] 根落在连线上。 */
    var visible: Int = 0

    /** 上一次写进 Transform 的连线状态;手没动就不重写。 */
    var lineKey: Long = Long.MIN_VALUE

    /** 换了一套刻度:按音级取实体、重排位置和长短,并先把它们全部藏起来。 */
    fun applyMarks(marks: List<PitchRuler.Mark>) {
        for (pool in ticksByPitchClass) {
            for (tick in pool) if (tick.enabled) tick.enabled = false
        }
        visible = 0

        val used = IntArray(PitchRuler.PITCH_CLASS_COUNT)
        val activeMarks = ArrayList<PitchRuler.Mark>(marks.size)
        val activeEntities = ArrayList<Entity>(marks.size)
        for (mark in marks) {
            val pitchClass = PitchRuler.pitchClass(mark.midi)
            val tick = ticksByPitchClass.getOrNull(pitchClass)?.getOrNull(used[pitchClass]) ?: continue
            used[pitchClass]++
            tick.components[TransformComponent::class.java]?.apply {
                setPosition(Vector3(0f, mark.distanceM, 0f))
                setScaleVector(if (mark.octaveMark) RULER_MAJOR_TICK else RULER_MINOR_TICK)
            }
            activeMarks += mark
            activeEntities += tick
        }
        this.marks = activeMarks
        activeTicks = activeEntities
    }

    /** 只显示离天线不超过 [lengthM] 的刻度,也就是落在连线上的那一段。 */
    fun showUpTo(lengthM: Float) {
        var target = 0
        while (target < marks.size && marks[target].distanceM <= lengthM) target++
        target = target.coerceAtMost(activeTicks.size)
        if (target > visible) {
            for (i in visible until target) activeTicks[i].enabled = true
        } else if (target < visible) {
            for (i in target until visible) activeTicks[i].enabled = false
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

/** 拨动开关的拨杆倾斜角(弧度):ON 朝上、OFF 朝下。 */
private const val POWER_LEVER_TILT = 0.35f

/** 电源指示灯的两种颜色:亮起的暖绿、断电时的暗绿(还留着一点,与整块面板的哑光一致)。 */
private val POWER_LAMP_ON = Color4(0.25f, 1.0f, 0.45f, 1f)
private val POWER_LAMP_OFF = Color4(0.09f, 0.13f, 0.10f, 1f)

/**
 * 拨杆从"垂直于面板(+Z)"转到 ON / OFF 的四元数。
 * 拨杆本体挂在转轴父节点下、只沿局部 +Y 摆放,所以翻开关只需要改这一个四元数。
 */
private fun powerLeverQuaternion(on: Boolean): Quat {
    val tilt = if (on) POWER_LEVER_TILT else -POWER_LEVER_TILT
    return Quat(Vector3(1f, 0f, 0f), (PI / 2.0).toFloat() - tilt)
}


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
 * 桌下结构(米,桌面顶面为 0):
 *  - 立柱顶端藏在黄铜套筒里,不再顶到桌面下表面;
 *  - 底座顶面依次是台阶、黄铜配重环和五段锥形过渡,立柱落在锥顶;
 *  - 两根黄铜箍按立柱长度的比例固定在 24.5% / 68.8% 处,抓桌改高度时跟着走。
 */
private const val COLUMN_TOP_Y = -0.060f
private const val BASE_STEP_TOP_Y = 0.020f
private const val BASE_FLARE_HEIGHT = 0.100f
private const val COLUMN_COLLAR_RADIUS = 0.0275f
private const val COLUMN_COLLAR_HEIGHT = 0.012f
private val COLUMN_COLLAR_FRACTIONS = listOf(0.245f, 0.688f)

/** 底座锥形过渡的半径(从底到顶),用八段圆柱拼出喇叭形 —— 不新增圆锥网格。 */
private val BASE_FLARE_RADII = listOf(0.076f, 0.069f, 0.062f, 0.055f, 0.048f, 0.041f, 0.035f, 0.029f)
private const val BASE_FLARE_SEGMENT_HEIGHT = 0.0125f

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
 * 挂到场景里的一块面板:附件 id、位置(米)、绕竖直轴的朝向(弧度)。
 * [yaw] 一般用 [yawFacingUser] 算,让每块面板都转向用户,而不是并排朝同一个方向。
 *
 * [worldSpace] 决定 [position] 是哪个坐标系:
 *  - false(默认)= 桌子本地坐标,面板是桌子 root 的子节点,会跟着桌子一起动。共享空间窗口里桌子从不移动,用这个。
 *  - true = Stage 世界坐标(原点在用户双脚),面板挂到场景根上,抓桌挪桌子时面板**不动**。
 *    演奏 HUD 必须用这个:否则用户按提示抓桌调完位置,示波器和演奏面板会被一起搬到头顶/侧后方、跟着转向。
 */
data class PanelAttachment(
    val id: String,
    val position: Vector3,
    val yaw: Float = 0f,
    val worldSpace: Boolean = false,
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

/**
 * @param stageLighting 演奏 Stage 里要不要给乐器打光。
 *   共享空间窗口不搭(窗口里的琴由系统环境光照着);Stage 里真实房间在背后、
 *   虚拟内容没有别的光源,必须自己给一盏主光,否则琴和面板是黑的。
 */
suspend fun buildThereminRig(
    content: SpatialViewContent,
    attachments: SpatialViewAttachments,
    refs: ThereminSceneRefs,
    columnLength: Float,
    panels: List<PanelAttachment>,
    stretch: Float = ThereminLayout.MIN_STRETCH,
    stageLighting: Boolean = false,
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
    rig.buildCabinet(refs, materials)
    rig.buildAntennas(refs, materials)
    rig.buildHandMarkers(refs, materials)
    // 建完再按保存的宽度摆一次:加宽只动 Transform,不重建网格
    refs.setInstrumentStretch(stretch)

    content.addEntity(root)
    refs.root = root
    refs.unitMeshes = meshes
    refs.rigMaterials = materials
    Log.i(
        BUILD_TAG,
        "scene built in ${(System.nanoTime() - buildStart) / 1_000_000} ms " +
            "(mesh ${meshNanos / 1_000_000} ms, textures ${textureNanos / 1_000_000} ms, " +
            "entity ${rig.entityNanos / 1_000_000} ms, addChild ${rig.addChildNanos / 1_000_000} ms, " +
            "${rig.partCount} parts)",
    )

    // 演奏 Stage 的主光(静态,不跟桌子走)
    if (stageLighting) buildStageLighting(content)

    // 面板:世界坐标的挂在场景根上(抓桌时不动),桌子本地坐标的挂在桌子 root 下。
    // 控制台在左斜前,动作按钮在正前。
    var worldPanelRoot: Entity? = null
    for (panel in panels) {
        val entity = attachments.entity(panel.id) ?: continue
        entity.components[TransformComponent::class.java]?.apply {
            setPosition(panel.position)
            if (panel.yaw != 0f) setQuaternion(Quat(Vector3(0f, 1f, 0f), panel.yaw))
        }
        if (panel.worldSpace) {
            // 场景根:一个不动的空节点,面板的本地 Transform 就是世界坐标
            val panelRoot = worldPanelRoot ?: Entity().also {
                content.addEntity(it)
                worldPanelRoot = it
            }
            panelRoot.addChild(entity)
        } else {
            root.addChild(entity)
        }
        // 挂上场景之后才显示(Stage 的面板会被提前组合出来,之前一直是藏着的)
        entity.enabled = true
        if (panel.id == ThereminSession.SCOPE_PANEL_ID) refs.scopePanel = entity
        refs.hud = entity
    }
}

/**
 * 演奏 Stage 的灯光:一盏从上方打下来的暖白主光,加一点极暗的冷色环境补光。
 *
 * 背景固定是真实房间以后,场景里没有别的光源了 —— 虚拟物体(ModelEntity)不会自己发光,
 * 不打光的话琴、桌子、面板和跑道全是黑的。主光挂在默认桌面正上方、锥角开得比较大,
 * 抓桌把桌子挪开十几厘米也还在光斑里;环境光只做极暗补光,不把真实房间的明暗关系盖掉。
 *
 * 灯光和舞台一样是静态的、挂在 content 下,不跟桌子走。
 */
private fun buildStageLighting(content: SpatialViewContent) {
    val root = Entity()
    val spot = Entity().also {
        it.components.set(
            TransformComponent().apply {
                setPosition(Vector3(0f, STAGE_LIGHT_HEIGHT_M, -0.55f))
                setQuaternion(lightDirectionQuat(Vector3(0f, -1f, 0f)))
            },
        )
        it.components.set(
            SpotLightComponent(
                Color4(1f, 0.93f, 0.82f, 1f),
                STAGE_LIGHT_INTENSITY,
                STAGE_LIGHT_RADIUS_M,
                34f,
                72f,
            ),
        )
        root.addChild(it)
    }
    val fill = Entity().also {
        it.components.set(
            TransformComponent().apply {
                setQuaternion(lightDirectionQuat(Vector3(0.15f, -1f, -0.45f)))
            },
        )
        it.components.set(DirectionalLightComponent(Color4(0.72f, 0.80f, 1f, 1f), STAGE_FILL_INTENSITY))
        root.addChild(it)
    }
    content.addEntity(root)
    Log.i(BUILD_TAG, "stage lighting built (spot ${STAGE_LIGHT_INTENSITY.toInt()} + fill ${STAGE_FILL_INTENSITY.toInt()})")
}

/**
 * 主光参数(米/坎德拉):灯挂在默认桌面上方 2.2 米(桌面高 1.0 米),照到桌面的半径约 2.9 米。
 *
 * 760 是按 2.2 米距离和乐器尺寸在模拟器上调出来的:再暗胡桃木就发灰,再亮木纹和铜件会过曝。
 * 抓桌把桌子挪开十几厘米时仍然落在光斑里。
 */
private const val STAGE_LIGHT_HEIGHT_M = 3.2f
private const val STAGE_LIGHT_INTENSITY = 760f
private const val STAGE_LIGHT_RADIUS_M = 9f

/** 极暗的冷色环境光:只让背光面不至于全黑,不参与主光的明暗关系。 */
private const val STAGE_FILL_INTENSITY = 90f

/** 把"朝 −Z"旋到 [direction]:平行光和聚光都按实体的 −Z 方向发光。 */
private fun lightDirectionQuat(direction: Vector3): Quat {
    val dir = direction.normalize()
    val forward = Vector3(0f, 0f, -1f)
    val dot = Vector3.dot(forward, dir).coerceIn(-1f, 1f)
    if (dot > 0.9995f) return Quat()
    if (dot < -0.9995f) return Quat(Vector3(1f, 0f, 0f), PI.toFloat())
    val axis = Vector3.cross(forward, dir).normalize()
    return Quat(axis, acos(dot))
}

/** 四种单位网格:长方体、圆柱、球、圆环。所有部件都靠缩放它们得到尺寸。 */
internal class UnitMeshes(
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
internal class RigMaterials {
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

    /**
     * 音高测距的垂线:轴模式下那条"不参与音高"的线,颜色比主测距线暗一半,
     * 一眼能看出它只是参照,不是量出来的距离。
     */
    val pitchAuxTint = UnlitMaterial.create().apply { setBaseColor(Color4(0.45f, 0.29f, 0.09f, 1f)) }

    /** 音高标尺的刻度:12 个音级(C…B)各一种颜色,同一个音级跨八度同色。 */
    val pitchClassTicks: List<UnlitMaterial> = PITCH_CLASS_COLORS.map { color ->
        UnlitMaterial.create().apply { setBaseColor(color) }
    }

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

    /** 建一个空的父节点(不建网格),用来把一组零件当作整体移动或缩放。 */
    fun group(parent: Entity = root): Entity {
        val entity = Entity()
        parent.addChild(entity)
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
        parent: Entity = root,
    ) {
        val half = floatArrayOf(size.x / 2f, size.y / 2f, size.z / 2f)
        // 方块在每个面上内缩一个圆角半径(不圆角的面除外),圆角正好补回原来的外形
        val low = FloatArray(3) { axis -> -half[axis] + if (Side.of(axis, false) in unrounded) 0f else radius }
        val high = FloatArray(3) { axis -> half[axis] - if (Side.of(axis, true) in unrounded) 0f else radius }
        val mid = FloatArray(3) { axis -> (low[axis] + high[axis]) / 2f }
        val span = FloatArray(3) { axis -> high[axis] - low[axis] }
        fun at(x: Float, y: Float, z: Float) = Vector3(center.x + x, center.y + y, center.z + z)
        fun vec(x: Float, y: Float, z: Float) = Vector3(x, y, z)

        box(material, at(mid[0], mid[1], mid[2]), vec(span[0], span[1], span[2]), parent = parent)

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
                    cylinder(material, at(p[0], p[1], p[2]), radius, span[axis], rotation, parent = parent)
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
                    sphere(material, at(x, y, z), radius, parent = parent)
                }
            }
        }
    }

    /** 小桌:圆角桌面 + 四爪托架 + 锥形柱脚的立柱 + 加重底座。 */
    suspend fun buildTable(refs: ThereminSceneRefs, m: RigMaterials, columnLength: Float) {
        val layout = ThereminLayout
        val under = -layout.TABLE_TOP_THICKNESS

        // 桌面:上沿圆角,底面保持平直。整块桌面挂在 [tableTopGroup] 下,
        // 乐器加宽时桌面跟着沿 X 拉长,琴才不会悬在桌沿外面(立柱和底座不动)。
        val tableTop = group()
        refs.setTableTopGroup(tableTop)
        roundedBox(
            m.tableWood,
            Vector3(0f, under / 2f, 0f),
            Vector3(layout.tableTopSize.x, layout.tableTopSize.y, layout.tableTopSize.z),
            TABLE_RADIUS,
            unrounded = setOf(Side.Y_NEG),
            parent = tableTop,
        )
        refs.tableTopMaterial = m.tableWood

        // 桌面下的钢制安装盘 + 黄铜套筒:立柱顶端藏进套筒,不再是一根杆直接顶在板下
        cylinder(m.darkMetal, Vector3(0f, under - 0.003f, 0f), 0.070f, 0.006f)
        cylinder(m.brass, Vector3(0f, under - 0.019f, 0f), 0.034f, 0.026f)

        // 四爪托架:从套筒底部斜向桌面四角,把桌面和立柱连成一个整体。
        // 圆柱默认沿 +Y,这里用"把 +Y 转到斜杆方向"的四元数摆过去;端点埋进桌面 2 毫米。
        val braceStartY = -0.052f
        val braceEndY = -0.028f
        for (sx in listOf(-1f, 1f)) {
            for (sz in listOf(-1f, 1f)) {
                val dx = sx * 0.30f
                val dz = sz * 0.148f
                val dy = braceEndY - braceStartY
                val length = sqrt(dx * dx + dy * dy + dz * dz)
                val axisLength = sqrt(dx * dx + dz * dz)
                val angle = acos((dy / length).coerceIn(-1f, 1f))
                part(
                    meshes.cylinder,
                    m.darkMetal,
                    Vector3(dx / 2f, (braceStartY + braceEndY) / 2f, dz / 2f),
                    Vector3(0.0065f, length, 0.0065f),
                    Quat(Vector3(dz / axisLength, 0f, -dx / axisLength), angle),
                )
            }
        }

        // 立柱:顶在上面的黄铜套筒里,底部坐在底座喇叭口的顶端;长度随桌面高度伸缩
        refs.column = cylinder(m.darkMetal, Vector3.ZERO, layout.COLUMN_RADIUS, 1f)

        // 两道黄铜箍:位置按柱长的比例算(见 [ThereminSceneRefs.setColumnLength])
        refs.columnCollars = COLUMN_COLLAR_FRACTIONS.map {
            cylinder(m.brass, Vector3.ZERO, COLUMN_COLLAR_RADIUS, COLUMN_COLLAR_HEIGHT)
        }

        // 底座:加重底盘 + 台阶 + 黄铜配重环 + 黄铜包边 + 橡胶防滑垫 + 五段喇叭形柱脚,
        // 全部挂在 [base] 下,立柱伸缩时整组跟着移动
        val base = Entity()
        root.addChild(base)
        refs.base = base
        cylinder(m.darkMetal, Vector3.ZERO, layout.BASE_RADIUS, layout.BASE_THICKNESS, parent = base)
        cylinder(m.darkMetal, Vector3(0f, 0.012f, 0f), 0.116f, 0.016f, parent = base)
        cylinder(m.brass, Vector3(0f, 0.020f, 0f), 0.064f, 0.004f, parent = base)
        cylinder(m.brass, Vector3(0f, 0.010f, 0f), 0.1705f, 0.003f, parent = base)
        cylinder(m.rubber, Vector3(0f, -0.010f, 0f), 0.171f, 0.004f, parent = base)
        for ((index, radius) in BASE_FLARE_RADII.withIndex()) {
            val y = BASE_STEP_TOP_Y + BASE_FLARE_SEGMENT_HEIGHT * (index + 0.5f)
            cylinder(m.darkMetal, Vector3(0f, y, 0f), radius, BASE_FLARE_SEGMENT_HEIGHT, parent = base)
        }

        refs.setColumnLength(columnLength)
    }

    /** 机箱:脚垫、机身、两侧侧板、前面板(黄铜底板、面板、旋钮、指示灯、开关)和背板。 */
    suspend fun buildCabinet(refs: ThereminSceneRefs, m: RigMaterials) {
        val layout = ThereminLayout
        val center = layout.cabinetCenter
        val size = layout.cabinetSize
        val bodyTop = size.y
        val bodyHeight = bodyTop - FOOT_HEIGHT
        val bodyDepth = size.z - 0.006f
        val bodyFront = bodyDepth / 2f
        val bodyFace = bodyFront - BODY_RADIUS
        val bodyWidth = size.x - 2f * CHEEK_THICKNESS

        // 四个橡胶脚垫:加宽时跟着机身往外挪,自己不变形
        for (x in listOf(-0.215f, 0.215f)) {
            for (z in listOf(-0.08f, 0.08f)) {
                val at = Vector3(x, FOOT_HEIGHT / 2f, z)
                val foot = cylinder(m.rubber, at, 0.013f, FOOT_HEIGHT)
                refs.trackScaled(foot, at)
            }
        }

        // 机身和背板:整组沿 X 缩放。左右对称,单纯拉长不会变形
        val body = group()
        refs.setBodyGroup(body)
        refs.bodyMaterial = m.wood
        // 机身:左右两面贴着侧板,不需要圆角
        roundedBox(
            m.wood,
            Vector3(0f, FOOT_HEIGHT + bodyHeight / 2f, 0f),
            Vector3(bodyWidth, bodyHeight, bodyDepth),
            BODY_RADIUS,
            unrounded = setOf(Side.X_NEG, Side.X_POS),
            parent = body,
        )

        // 两侧的深色侧板:比机身高 1.5 毫米,前后各多出 3 毫米,内侧贴着机身。
        // 侧板挂在自己的父节点下、用相对坐标:加宽时只把它摆到机身新的边缘,板子本身不变厚
        val cheekHeight = bodyHeight + CHEEK_RISE
        val cheekCenterY = FOOT_HEIGHT + cheekHeight / 2f
        val cheekSize = Vector3(CHEEK_THICKNESS, cheekHeight, size.z)
        val leftCheek = group()
        roundedBox(
            m.cheekWood,
            Vector3(0f, cheekCenterY, 0f),
            cheekSize,
            CHEEK_RADIUS,
            setOf(Side.X_POS),
            parent = leftCheek,
        )
        val rightCheek = group()
        roundedBox(
            m.cheekWood,
            Vector3(0f, cheekCenterY, 0f),
            cheekSize,
            CHEEK_RADIUS,
            setOf(Side.X_NEG),
            parent = rightCheek,
        )
        // 父节点摆到位:侧板内侧正好贴着机身边缘(见 setInstrumentStretch)
        refs.setCheeks(leftCheek, rightCheek)

        // 每块侧板前面两颗镀铬螺丝:挂在侧板自己的组下,加宽时跟着侧板平移(本身不变形)
        for ((cheek, outerX) in listOf(leftCheek to -0.007f, rightCheek to 0.007f)) {
            for (height in listOf(0.020f, 0.082f)) {
                part(
                    meshes.cylinder,
                    m.chrome,
                    Vector3(outerX, height, 0.085f),
                    Vector3(0.0022f, 0.0012f, 0.0022f),
                    ALONG_X,
                    parent = cheek,
                )
            }
        }

        // 顶面的黄铜嵌线
        box(
            m.brass,
            Vector3(0f, bodyTop + 0.0005f, bodyFace - 0.011f),
            Vector3(bodyWidth - 0.03f, 0.001f, 0.0025f),
            parent = body,
        )

        // 顶面靠后的黄铜铭牌(不挂机身组:琴加宽时铭牌留在正中间,不被拉长)
        box(
            m.brass,
            Vector3(0f, bodyTop + 0.001f, 0.045f),
            Vector3(0.120f, 0.002f, 0.030f),
        )

        // 前面板:黄铜底板四边比面板多露出 4 毫米;面板表面比侧板正面低 2.5 毫米,像嵌在两块侧板之间。
        // 面板和旋钮不跟着加宽:琴变宽,控制面板还是原来大小,停在正中间
        val panelFace = bodyFace + 0.0045f
        box(m.brass, Vector3(center.x, center.y, bodyFace + 0.00125f), Vector3(PANEL_WIDTH + 0.008f, PANEL_HEIGHT + 0.008f, 0.0025f))
        box(m.panel, Vector3(center.x, center.y, bodyFace + 0.0035f), Vector3(PANEL_WIDTH, PANEL_HEIGHT, 0.002f))

        // 四个旋钮:黄铜裙边 + 黑色旋钮体 + 象牙色指针,指针各停在不同位置
        val pointerAngle = listOf(-2.1f, -0.6f, 0.5f, 1.9f)
        val knobFace = panelFace + 0.016f
        for (i in KNOB_X.indices) {
            val x = center.x + KNOB_X[i]
            // 旋钮外围的黄铜刻度环:平贴在面板上、比裙边大一圈
            part(
                meshes.torus,
                m.brass,
                Vector3(x, center.y, panelFace + 0.0010f),
                Vector3(0.0165f, 0.0165f, 0.0165f),
                ALONG_Z,
            )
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

        // 拨动开关:螺母(用圆柱近似)+ 可翻转的拨杆。
        // 拨杆挂在"转轴"父节点下、本体用相对坐标:翻到 ON/OFF 只改转轴一个四元数(见 [ThereminSceneRefs.setPower])
        val switchX = center.x + SWITCH_X
        cylinder(m.chrome, Vector3(switchX, center.y, panelFace + 0.001f), 0.0055f, 0.002f, ALONG_Z)
        val leverLength = 0.013f
        val leverPivot = Vector3(switchX, center.y, panelFace + 0.002f)
        val lever = group()
        part(
            meshes.cylinder,
            m.chrome,
            Vector3(0f, leverLength / 2f, 0f),
            Vector3(0.0016f, leverLength, 0.0016f),
            parent = lever,
        )
        lever.components[TransformComponent::class.java]?.apply {
            setPosition(leverPivot)
            setQuaternion(powerLeverQuaternion(on = true))
        }
        // 拨杆和指示灯记进 refs:开关状态由每帧逻辑统一写(场景、声音、灯只有一个状态源)
        refs.setPowerSwitch(lever, leverPivot, m.led)

        // 背板:黑色面板 + 三个插孔(镀铬环 + 黑色孔)。跟着机身一起加宽
        val backFace = -bodyFace
        box(m.backPanel, Vector3(center.x, center.y, backFace - 0.001f), Vector3(0.40f, 0.05f, 0.002f), parent = body)
        for (x in listOf(0.09f, 0.12f, 0.15f)) {
            part(
                meshes.torus,
                m.chrome,
                Vector3(center.x + x, center.y, backFace - 0.0022f),
                Vector3(0.0065f, 0.0065f, 0.0065f),
                ALONG_Z,
                parent = body,
            )
            cylinder(m.rubber, Vector3(center.x + x, center.y, backFace - 0.0024f), 0.0042f, 0.0012f, ALONG_Z, parent = body)
        }
    }

    /**
     * 两根天线。感应用的几何(竖杆的线段、横环的圆环)取自 [ThereminLayout],
     * 这里加的法兰、绝缘座、球头、夹座都只是外观,不改变测距。
     *
     * 每根天线挂在自己的父节点下、子零件用相对坐标:加宽时只把父节点往外挪,
     * 杆还是圆的、环还是圆的(位置变,形状不变)。
     */
    suspend fun buildAntennas(refs: ThereminSceneRefs, m: RigMaterials) {
        val layout = ThereminLayout

        // 音高天线:法兰盘 + 绝缘座 + 黄铜箍 + 竖杆 + 球头
        val base = layout.pitchRodBase
        val top = layout.pitchRodTop
        val pitchRod = group()
        val rodX = 0f
        cylinder(m.chrome, Vector3(rodX, base.y + 0.0015f, base.z), 0.017f, 0.003f, parent = pitchRod)
        cylinder(m.bakelite, Vector3(rodX, base.y + 0.011f, base.z), 0.0105f, 0.016f, parent = pitchRod)
        cylinder(m.brass, Vector3(rodX, base.y + 0.023f, base.z), 0.0068f, 0.008f, parent = pitchRod)
        cylinder(m.chrome, Vector3(rodX, (base.y + top.y) / 2f, base.z), 0.0035f, top.y - base.y, parent = pitchRod)
        sphere(m.chrome, Vector3(rodX, top.y, top.z), 0.0062f, parent = pitchRod)

        // 音量天线:横环 + 支臂 + 固定在左侧板上的绝缘夹(环离机箱最近的那一段从夹子里穿过去)
        val loop = layout.volumeLoopCenter
        val radius = layout.volumeLoopRadius
        val volumeAntenna = group()
        refs.setAntennas(pitchRod, volumeAntenna)
        part(meshes.torus, m.chrome, Vector3(0f, loop.y, loop.z), Vector3(radius, radius, radius), parent = volumeAntenna)
        val jointX = radius
        // 支臂:从环边伸到机箱侧板,加粗一点,远看才不是悬空的环
        cylinder(
            m.chrome,
            Vector3(jointX - 0.004f, loop.y, loop.z),
            0.0065f,
            0.034f,
            ALONG_X,
            parent = volumeAntenna,
        )
        box(
            m.bakelite,
            Vector3(jointX - 0.0015f, loop.y - 0.0025f, loop.z),
            Vector3(0.022f, 0.030f, 0.034f),
            parent = volumeAntenna,
        )
        sphere(m.chrome, Vector3(jointX - 0.0015f, loop.y - 0.0085f, loop.z + 0.012f), 0.0016f, parent = volumeAntenna)
        sphere(m.chrome, Vector3(jointX - 0.0015f, loop.y + 0.0035f, loop.z + 0.012f), 0.0016f, parent = volumeAntenna)
    }

    /**
     * 手部标记(标出"手上离天线最近的点")和测距连线:初始隐藏。
     * 标记只是一个小球,外面不再套圆环 —— 套了环会挡住连线上的刻度,没法对准。
     *
     * 音高这边有两根线:主测距线画"参与音高"的那一段,轴模式下再画一根更细更暗的垂线,
     * 把测量轴和手连起来(垂线不参与音高,见 [com.example.theremin.engine.PitchControl])。
     */
    suspend fun buildHandMarkers(refs: ThereminSceneRefs, m: RigMaterials) {
        val layout = ThereminLayout
        val markerScale = Vector3(layout.MARKER_RADIUS, layout.MARKER_RADIUS, layout.MARKER_RADIUS)

        refs.rightMarker = part(meshes.sphere, m.rightTint, Vector3.ZERO, markerScale, visible = false)
        refs.leftMarker = part(meshes.sphere, m.leftTint, Vector3.ZERO, markerScale, visible = false)

        val lineScale = Vector3(layout.LINE_RADIUS, 1f, layout.LINE_RADIUS)
        refs.pitchLine = part(meshes.cylinder, m.rightTint, Vector3.ZERO, lineScale, visible = false)
        val auxScale = Vector3(layout.LINE_RADIUS * 0.6f, 1f, layout.LINE_RADIUS * 0.6f)
        refs.pitchAuxLine = part(meshes.cylinder, m.pitchAuxTint, Vector3.ZERO, auxScale, visible = false)
        refs.volumeLine = part(meshes.cylinder, m.leftTint, Vector3.ZERO, lineScale, visible = false)

        // 音高标尺:一根"尺子"父节点 + 一排按音级配色的刻度。父节点每帧对准"参与音高的测距线",
        // 刻度只沿局部 +Y 摆位置,所以每帧只动父节点一个 Transform。
        // 12 个音级各有一个实体池(每个音级最多 [PitchRuler.MARKS_PER_PITCH_CLASS] 根),
        // 换音域时按音级从池里取实体、只改位置和长短,不再新建实体(真机上新建实体不便宜)。
        val rulerRoot = Entity()
        root.addChild(rulerRoot)
        refs.ruler.root = rulerRoot
        val pools = ArrayList<List<Entity>>(PitchRuler.PITCH_CLASS_COUNT)
        for (pitchClass in 0 until PitchRuler.PITCH_CLASS_COUNT) {
            val ticks = ArrayList<Entity>(PitchRuler.MARKS_PER_PITCH_CLASS)
            repeat(PitchRuler.MARKS_PER_PITCH_CLASS) {
                ticks += part(
                    meshes.box,
                    m.pitchClassTicks[pitchClass],
                    Vector3.ZERO,
                    RULER_MINOR_TICK,
                    parent = rulerRoot,
                    visible = false,
                )
            }
            pools += ticks
        }
        refs.ruler.ticksByPitchClass = pools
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
