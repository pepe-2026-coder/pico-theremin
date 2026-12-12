package com.example.theremin.content

import com.pico.spatial.core.container.SpatialViewContent
import com.pico.spatial.core.ecs.DirectionalLightComponent
import com.pico.spatial.core.ecs.Entity
import com.pico.spatial.core.ecs.ModelEntity
import com.pico.spatial.core.ecs.PointLightComponent
import com.pico.spatial.core.ecs.SpotLightComponent
import com.pico.spatial.core.ecs.TransformComponent
import com.pico.spatial.core.ecs.resource.BlendingMode
import com.pico.spatial.core.ecs.resource.Material
import com.pico.spatial.core.ecs.resource.MaterialCullingMode
import com.pico.spatial.core.ecs.resource.MeshResource
import com.pico.spatial.core.ecs.resource.PhysicallyBasedMaterial
import com.pico.spatial.core.ecs.resource.TextureResource
import com.pico.spatial.core.ecs.resource.UnlitMaterial
import com.pico.spatial.core.math.Color4
import com.pico.spatial.core.math.Quat
import com.pico.spatial.core.math.Vector3
import kotlin.math.PI
import kotlin.math.acos
import kotlin.math.cos
import kotlin.math.sin
import kotlinx.coroutines.yield

/**
 * 四面台的尺寸(米)。Stage 原点是用户双脚,用户朝 −Z。
 *
 * 舞台是 [STAGE_HALF]×2 的**方形**,用户站在正中:前后左右到台边的距离一样,
 * 转身就能看到身后的观众席。观众席搭在舞台四边、一共 [SEAT_ROWS] 排阶梯座席,
 * 四角留出上下场的通道 —— 就是"四面台"(arena stage / theatre in the round)的摆法。
 */
private const val STAGE_HALF = 4.5f

/** 舞台木地板厚度(顶面在 y=0,用户站在台面上)。 */
private const val STAGE_FLOOR_THICKNESS = 0.12f

/** 台基高度:舞台比观众席高出来的一圈深色立面。 */
private const val STAGE_BASE_HEIGHT = 0.45f

/** 观众席地面比舞台顶面低多少米。四面台要让四周的看台"围"过来,所以只低一截。 */
private const val HOUSE_DROP = 0.45f

/** 观众席每面的排数(四面台:四面各 [SEAT_ROWS] 排)。排数多一点,看台才够高、能"围"起来。 */
private const val SEAT_ROWS = 5

/** 第一排座位前缘离舞台边缘的距离(米)。贴近一点,余光里就能看到两侧的看台。 */
private const val SEAT_GAP = 0.95f

/** 每排座位的进深(米)。 */
private const val SEAT_ROW_DEPTH = 1.55f

/** 每排比前一排抬高多少米(阶梯座席)。抬得高一些,看台才有"围上来"的高度。 */
private const val SEAT_RISE = 0.34f

/**
 * 每面座位段的长度(米)。比舞台边长(9 米)略宽,四角各伸出 0.2 米,上下场通道收窄到约 0.7 米 ——
 * 四段看台在台角处几乎接上,但仍是四段(四面台四角留通道),不围成一圈墙。
 */
private const val SEAT_SPAN = 9.4f

/** 台沿地脚灯的长度(比舞台边长略短,四边各一条)。 */
private const val FOOTLIGHT_SPAN = 8.6f

/** 外围幕布围成的方形离舞台中心多远(米)。要包住最后一排观众席(约 13 米)。 */
private const val HOUSE_WALL_DISTANCE = 15.5f

/** 外围幕布的高度(米)。底部埋进观众席地面以下,顶要到视野之上,否则抬头会看到一条"没墙"的黑缝。 */
private const val HOUSE_WALL_HEIGHT = 10f

/** 顶部灯架的高度和边长(米):抬得高一些,舞台才有"挑高"的感觉,抬头能看到一圈灯架和黑天幕。 */
private const val TRUSS_HEIGHT = 6.6f
private const val TRUSS_SPAN = 9.6f

/**
 * 大厅外壳球罩的半径(米)。要点:
 * - 必须罩住整座剧院(外围幕布在 15.5 米,球罩取 26 米留余量);
 * - 它是 Mixed 样式下"把真实房间挡住"的那一层 —— 剧院的零件之间有空隙(观众席上方、四角通道、
 *   墙顶和球罩之间),不罩住的话真实房间就会从这些空隙里直接露出来;
 * - 材质是近黑的 Unlit,后面但凡是朝内的零件都会画在它前面。
 */
private const val SHELL_RADIUS = 26f

/**
 * 演奏 Stage 的**虚拟环境:一座四面台剧院**。
 *
 * 为什么是四面台(而不是镜框式舞台):
 * - 镜框式舞台只有正前方一面观众席,左右和身后全是幕布,舞台显得又窄又小,像站在一个开间里;
 * - 四面台把观众席围在舞台四周,用户站在舞台正中,抬头有灯架、四边有逐排抬高的座席,
 *   空间的进深和"有人在看你"的包围感都来自**四面八方**,而不是只有眼前那一块;
 * - 四角是上下场通道,所以四面的座位段互不相接,观众席是"四面 + 四个缺口",不会围成一圈墙。
 *
 * 环境里的东西依然**少而暗**:
 * - 观众席压到近黑、只留每排靠背顶沿一道极暗的轮廓线(越远越暗),暂时不画观众;
 * - 四周是近黑的暗红幕布,把视线封住;大厅外壳再加一圈近黑球罩,挡住真实房间;
 * - 暖色只属于舞台木地板、那束追光和乐器/面板,观众席只剩冷色;
 * - 没有可摸的器材,不会误导用户去交互。
 *
 * 混在 Mixed 样式里(见 [PlayEnvironment.kt]):真实房间始终在背后,虚拟实体始终完整渲染;
 * 整座剧院能不能出现只由「虚拟环境」开关决定([setVisible]),琴、桌子、面板不参与。
 *
 * 和 [buildThereminRig] 的关系:
 * - 复用同一套四种单位网格([UnitMeshes]),不新建网格;
 * - 舞台/观众席/幕布/灯架都是**静态**的,直接挂在 content 下,不跟桌子走(抓桌挪桌子时舞台不能动);
 * - 灯是动态光(追光聚光 + 四面冷光 + 极暗的环境光),舞台地板是 PBR 材质吃光,地脚灯是 Unlit。
 *
 * 坐标:原点在用户双脚、即舞台地面上(y=0),用户朝 −Z。
 */
internal class TheaterScene(
    private val content: SpatialViewContent,
    private val meshes: UnitMeshes,
) {
    private val root = Entity()
    private val materials = TheaterMaterials()

    /** 上次写进材质的可见状态,用来跳过相邻帧里的重复调用。 */
    private var appliedVisible: Boolean? = null

    /**
     * 跟着虚拟环境一起开关的背景灯(四面观众席冷光、环境平行光)。
     * 打在琴上的那束追光**不在这里**:它是乐器的主光,切到真实房间时琴也要有光。
     */
    private val fadingLights = mutableListOf<(Float) -> Unit>()

    var partCount = 0
        private set

    /**
     * 显示/隐藏整座虚拟剧院。true = 完整剧院(外圈球罩把真实房间挡住),false = 剧院完全不渲染(只剩真实房间)。
     *
     * 只改剧院自己的材质和背景灯 —— 琴、桌子、面板是别的节点,不在这里,所以两种状态都不会跟着变。
     * 每帧都会被调用(状态由 [com.example.theremin.content.ThereminSession.virtualEnvironment] 提供),
     * 状态没变就直接返回。
     */
    fun setVisible(visible: Boolean) {
        if (visible == appliedVisible) return
        appliedVisible = visible
        val opacity = if (visible) 1f else 0f
        val blending = if (visible) BlendingMode.OPAQUE else BlendingMode.TRANSPARENT
        for (material in materials.pbrAll) {
            material.setOpacity(opacity)
            material.setBlendingMode(blending)
            // 透明时写深度会让靠后的幕布把前面的内容挡掉,关掉让 alpha 混合自己排
            material.setDepthWrite(visible)
        }
        for (material in materials.unlitAll) {
            material.setOpacity(opacity)
            material.setBlendingMode(blending)
            material.setDepthWrite(visible)
        }
        for (light in fadingLights) light(opacity)
    }

    /** 搭整座四面台(含灯光),挂到 content 下,返回根节点。 */
    suspend fun build(): Entity {
        buildShell()
        buildStage()
        buildHouse()
        buildWalls()
        buildTruss()
        buildLights()
        content.addEntity(root)
        return root
    }

    // ───── 大厅外壳 ─────

    /**
     * 一圈近黑的球罩,把真实房间挡在剧院外面(原因见 [SHELL_RADIUS])。
     * 它也参加 [setVisible]:切到真实房间时球罩和整座剧院一起不渲染。
     */
    private suspend fun buildShell() {
        model(
            meshes.sphere,
            materials.shell,
            Vector3(0f, 0f, 0f),
            Vector3(SHELL_RADIUS, SHELL_RADIUS, SHELL_RADIUS),
        )
    }

    // ───── 舞台 ─────

    private suspend fun buildStage() {
        // 舞台地板:9×9 的方形木地板,顶面正好在 y=0(用户站在上面)
        box(
            materials.planks,
            Vector3(0f, -STAGE_FLOOR_THICKNESS / 2f, 0f),
            Vector3(STAGE_HALF * 2f, STAGE_FLOOR_THICKNESS, STAGE_HALF * 2f),
        )
        // 台基:舞台比观众席高出来的一圈深色立面,四面台的四边都是同一块
        box(
            materials.stageEdge,
            Vector3(0f, -STAGE_FLOOR_THICKNESS - STAGE_BASE_HEIGHT / 2f, 0f),
            Vector3(STAGE_HALF * 2f + 0.3f, STAGE_BASE_HEIGHT, STAGE_HALF * 2f + 0.3f),
        )
        // 台沿地脚灯:四边各一条很暗的暖光,把"舞台的边界"勾出来;
        // 用户站在台上时余光里能看到脚边一圈光,知道舞台有多大
        val edge = STAGE_HALF - 0.06f
        box(materials.footlight, Vector3(0f, 0.012f, -edge), Vector3(FOOTLIGHT_SPAN, 0.02f, 0.045f))
        box(materials.footlight, Vector3(0f, 0.012f, edge), Vector3(FOOTLIGHT_SPAN, 0.02f, 0.045f))
        box(materials.footlight, Vector3(-edge, 0.012f, 0f), Vector3(0.045f, 0.02f, FOOTLIGHT_SPAN))
        box(materials.footlight, Vector3(edge, 0.012f, 0f), Vector3(0.045f, 0.02f, FOOTLIGHT_SPAN))
    }

    // ───── 观众席:四面环绕 ─────

    /**
     * 四面各 [SEAT_ROWS] 排阶梯座席,每面每排由四块长条拼成:
     * 台阶(看台地面)、靠背、坐垫、靠背顶沿的轮廓线。
     * 每块都是一整条长条、不做单个座椅 —— 越简单越暗,越不会让人以为能过去坐。
     *
     * 四角不摆座位(座位段长度比舞台边长小),那里是上下场通道。
     */
    private suspend fun buildHouse() {
        // 观众席地面:比舞台低 HOUSE_DROP,几乎全黑,只隐约看得出地面
        box(
            materials.house,
            Vector3(0f, -HOUSE_DROP - 0.06f, 0f),
            Vector3(28f, 0.12f, 28f),
        )
        for (side in 0 until 4) {
            val theta = side * (PI.toFloat() / 2f)
            for (row in 0 until SEAT_ROWS) {
                // 这一排的中心离舞台边缘多远
                val distance = STAGE_HALF + SEAT_GAP + (row + 0.5f) * SEAT_ROW_DEPTH
                // 阶梯:观众席地面比舞台低 HOUSE_DROP,每排再抬高一个 SEAT_RISE
                val floorY = -HOUSE_DROP + row * SEAT_RISE
                // 看台地面:做成一整块台阶,后一排的立面正好挡住排与排之间的空隙。
                // 立面用近黑的 houseRiser:看台本身退进黑里,一层层的"座椅"才浮得出来
                val stepHeight = SEAT_RISE + 0.11f
                seatPart(
                    materials.houseRiser, theta, along = 0f, out = distance,
                    y = floorY - stepHeight / 2f,
                    scale = Vector3(SEAT_SPAN, stepHeight, SEAT_ROW_DEPTH),
                )
                // 靠背:在座位段的外侧
                seatPart(
                    seatMaterial(row, back = true), theta, along = 0f, out = distance + 0.55f,
                    y = floorY + 0.40f,
                    scale = Vector3(SEAT_SPAN, 0.92f, 0.18f),
                )
                // 坐垫:在靠背和舞台之间
                seatPart(
                    seatMaterial(row, back = false), theta, along = 0f, out = distance + 0.18f,
                    y = floorY + 0.07f,
                    scale = Vector3(SEAT_SPAN, 0.14f, 0.55f),
                )
                // 靠背顶沿一道极暗的冷色细线:只靠它勾出"一排排座位",不照亮任何东西。
                // 越远的一排越暗,纵深就靠这条线一层层退进去。
                // 位置要贴着靠背顶端(靠背中心 0.40 + 半个高 0.46),不能悬在半空 —— 悬空就成了一条独立的亮线
                seatPart(
                    materials.seatEdges[row], theta, along = 0f, out = distance + 0.55f,
                    y = floorY + 0.835f,
                    scale = Vector3(SEAT_SPAN, 0.05f, 0.14f),
                )
            }
        }
    }

    /** 第 [row] 排的靠背/坐垫材质:前两排稍亮,后两排压得更暗。 */
    private fun seatMaterial(row: Int, back: Boolean): PhysicallyBasedMaterial = when {
        row <= 1 -> if (back) materials.seat else materials.seatDark
        else -> if (back) materials.seatFar else materials.seatFarDark
    }

    /**
     * 按"第几面 + 沿边偏移 + 离舞台中心多远 + 高度"摆一块座位长条。
     *
     * 局部坐标:局部 X 沿舞台边(along),局部 Z 朝观众席外侧(out),局部 Y 向上;
     * 第 [theta] 面(0°=+Z,90°=+X,180°=−Z,270°=−X)绕 Y 轴转过去。
     */
    private suspend fun seatPart(
        material: Material,
        theta: Float,
        along: Float,
        out: Float,
        y: Float,
        scale: Vector3,
    ): ModelEntity {
        val sinT = sin(theta)
        val cosT = cos(theta)
        return model(
            meshes.box,
            material,
            Vector3(
                along * cosT + out * sinT,
                y,
                -along * sinT + out * cosT,
            ),
            scale,
            Quat(Vector3(0f, 1f, 0f), theta),
        )
    }

    // ───── 外围幕布:方形围合 ─────

    /**
     * 四面近黑的暗红幕布拼成一个方盒,把观众席外侧封住 —— 视线不会穿到球罩的黑里。
     * 不做镜框式台口的檐幕/腿幕:四面台没有台口,四面都是观众。
     */
    private suspend fun buildWalls() {
        val distance = HOUSE_WALL_DISTANCE
        val length = distance * 2f + 0.4f
        val y = HOUSE_WALL_HEIGHT / 2f - 0.6f
        box(materials.curtain, Vector3(0f, y, -distance), Vector3(length, HOUSE_WALL_HEIGHT, 0.16f))
        box(materials.curtain, Vector3(0f, y, distance), Vector3(length, HOUSE_WALL_HEIGHT, 0.16f))
        box(materials.curtain, Vector3(-distance, y, 0f), Vector3(0.16f, HOUSE_WALL_HEIGHT, length))
        box(materials.curtain, Vector3(distance, y, 0f), Vector3(0.16f, HOUSE_WALL_HEIGHT, length))
    }

    // ───── 顶部灯架 ─────

    /** 舞台正上方一圈方框灯架:抬头就知道这是个大舞台,追光从中间打下来。 */
    private suspend fun buildTruss() {
        val half = TRUSS_SPAN / 2f
        box(materials.truss, Vector3(0f, TRUSS_HEIGHT, -half), Vector3(TRUSS_SPAN, 0.18f, 0.18f))
        box(materials.truss, Vector3(0f, TRUSS_HEIGHT, half), Vector3(TRUSS_SPAN, 0.18f, 0.18f))
        box(materials.truss, Vector3(-half, TRUSS_HEIGHT, 0f), Vector3(0.18f, 0.18f, TRUSS_SPAN))
        box(materials.truss, Vector3(half, TRUSS_HEIGHT, 0f), Vector3(0.18f, 0.18f, TRUSS_SPAN))
        // 四边中间各挂一盏灯:抬头能看到灯架上有东西,不是一圈空架子
        box(materials.lamp, Vector3(0f, TRUSS_HEIGHT - 0.16f, -half), Vector3(0.26f, 0.22f, 0.26f))
        box(materials.lamp, Vector3(0f, TRUSS_HEIGHT - 0.16f, half), Vector3(0.26f, 0.22f, 0.26f))
        box(materials.lamp, Vector3(-half, TRUSS_HEIGHT - 0.16f, 0f), Vector3(0.26f, 0.22f, 0.26f))
        box(materials.lamp, Vector3(half, TRUSS_HEIGHT - 0.16f, 0f), Vector3(0.26f, 0.22f, 0.26f))
    }

    // ───── 灯光:一束追光 + 四面冷光 + 极暗的环境 ─────

    private suspend fun buildLights() {
        // 追光:从灯架中心打到琴上,唯一明亮的暖光,让乐器和面板成为视觉重点。
        // 比原来的 4.2 米高了 1 米,强度相应加大,否则桌面会暗下去
        spotLight(
            position = Vector3(0f, TRUSS_HEIGHT - 0.2f, -0.55f),
            direction = Vector3(0f, -1f, 0f),
            color = Color4(1f, 0.93f, 0.82f, 1f),
            intensity = 22000f,
            attenuationRadius = 12f,
            innerAngle = 30f,
            outerAngle = 62f,
        )
        // 四面观众席各一盏很暗的冷色点光:只让座位排的轮廓浮出来,不照亮细节。
        // 四面各一盏,包围感才来自"四个方向都有看台",而不是只有正前方
        val houseIntensity = 3000f
        for (side in 0 until 4) {
            val theta = side * (PI.toFloat() / 2f)
            val light = pointLight(
                position = Vector3(8.6f * sin(theta), 4.2f, 8.6f * cos(theta)),
                color = Color4(0.42f, 0.52f, 1f, 1f),
                intensity = houseIntensity,
                attenuationRadius = 20f,
            )
            fadingLights += { f -> light.intensity = houseIntensity * f }
        }
        // 极暗的冷色环境光:舞台地板边缘不至于完全看不见
        val ambientIntensity = 420f
        val ambient = directionalLight(
            direction = Vector3(0.12f, -1f, -0.5f),
            color = Color4(0.62f, 0.72f, 1f, 1f),
            intensity = ambientIntensity,
        )
        fadingLights += { f -> ambient.intensity = ambientIntensity * f }
    }

    // ───── 建实体的工具 ─────

    private suspend fun model(
        mesh: MeshResource,
        material: Material,
        position: Vector3,
        scale: Vector3,
        rotation: Quat? = null,
    ): ModelEntity {
        val entity = ModelEntity(mesh, material)
        entity.components[TransformComponent::class.java]?.apply {
            setPosition(position)
            setScaleVector(scale)
            if (rotation != null) setQuaternion(rotation)
        }
        root.addChild(entity)
        partCount++
        yield()
        return entity
    }

    private suspend fun box(material: Material, position: Vector3, scale: Vector3): ModelEntity =
        model(meshes.box, material, position, scale)

    private fun directionalLight(direction: Vector3, color: Color4, intensity: Float): DirectionalLightComponent {
        val entity = Entity()
        entity.components.set(TransformComponent().apply { setQuaternion(directionQuat(direction)) })
        val light = DirectionalLightComponent(color, intensity)
        entity.components.set(light)
        root.addChild(entity)
        return light
    }

    private fun spotLight(
        position: Vector3,
        direction: Vector3,
        color: Color4,
        intensity: Float,
        attenuationRadius: Float,
        innerAngle: Float,
        outerAngle: Float,
    ) {
        val entity = Entity()
        entity.components.set(
            TransformComponent().apply {
                setPosition(position)
                setQuaternion(directionQuat(direction))
            },
        )
        entity.components.set(SpotLightComponent(color, intensity, attenuationRadius, innerAngle, outerAngle))
        root.addChild(entity)
    }

    private fun pointLight(
        position: Vector3,
        color: Color4,
        intensity: Float,
        attenuationRadius: Float,
    ): PointLightComponent {
        val entity = Entity()
        entity.components.set(TransformComponent().apply { setPosition(position) })
        val light = PointLightComponent(color, intensity, attenuationRadius)
        entity.components.set(light)
        root.addChild(entity)
        return light
    }
}

/** 把"朝 −Z"旋到 [direction]:平行光和聚光都按实体的 −Z 方向发光。 */
private fun directionQuat(direction: Vector3): Quat {
    val dir = direction.normalize()
    val forward = Vector3(0f, 0f, -1f)
    val dot = Vector3.dot(forward, dir).coerceIn(-1f, 1f)
    if (dot > 0.9995f) return Quat()
    if (dot < -0.9995f) return Quat(Vector3(1f, 0f, 0f), PI.toFloat())
    val axis = Vector3.cross(forward, dir).normalize()
    return Quat(axis, acos(dot))
}

/**
 * 四面台用到的材质。
 * 环境整体是"近黑 + 冷色",暖色只留给舞台木地板和那束追光 ——
 * 这样面板的胡桃木/黄铜/象牙字会明显从背景里跳出来,而观众席和幕布退到最暗。
 */
private class TheaterMaterials {
    private val planksTexture: TextureResource = TheaterTextures.planks()
    private val fabric: TextureResource = TheaterTextures.fabric()
    private val seatFabric: TextureResource = TheaterTextures.seats()

    /** 舞台木地板:贴图里已经烘焙好颜色,材质保持白色只调粗糙度。 */
    val planks: PhysicallyBasedMaterial = pbr(1f, 1f, 1f, 0.55f).apply { setBaseColorTexture(planksTexture) }

    /** 台基/舞台立面:近黑的深色木头。 */
    val stageEdge: PhysicallyBasedMaterial = pbr(0.028f, 0.022f, 0.018f, 0.6f)

    /**
     * 四面外围幕布:深酒红,压得很暗。
     * 加一点点自发光:十几米外也能看出是"幕",但不足以照亮任何东西。
     */
    val curtain: PhysicallyBasedMaterial = fabricPbr(0.048f, 0.016f, 0.019f, 0.95f).apply {
        setEmissiveColor(Color4(0.017f, 0.006f, 0.007f, 1f))
    }

    /**
     * 观众席地面/台阶:几乎全黑的冷灰蓝。
     * 带一丝自发光,只把"看台"的轮廓描出来,不照亮周围
     */
    val house: PhysicallyBasedMaterial = pbr(0.03f, 0.033f, 0.04f, 0.92f).apply {
        setEmissiveColor(Color4(0.005f, 0.006f, 0.008f, 1f))
    }

    /** 前两排的靠背/坐垫:比后排稍亮,让第一排"最近、最实"。 */
    val seat: PhysicallyBasedMaterial = seatPbr(0.16f, 0.172f, 0.20f).apply {
        setEmissiveColor(Color4(0.010f, 0.012f, 0.016f, 1f))
    }
    val seatDark: PhysicallyBasedMaterial = seatPbr(0.10f, 0.11f, 0.13f).apply {
        setEmissiveColor(Color4(0.006f, 0.007f, 0.009f, 1f))
    }

    /**
     * 看台台阶的立面/踏板:近黑、几乎不自发光。
     * 观众席"一排排座椅"的轮廓靠靠背和顶沿线,看台本身完全退进黑里 —— 否则整面看台会亮成一块灰色台阶。
     */
    val houseRiser: PhysicallyBasedMaterial = pbr(0.018f, 0.02f, 0.024f, 0.95f).apply {
        setEmissiveColor(Color4(0.002f, 0.0025f, 0.003f, 1f))
    }

    /** 后两排的靠背/坐垫:压得更暗,越远越退进黑里。 */
    val seatFar: PhysicallyBasedMaterial = seatPbr(0.10f, 0.108f, 0.128f).apply {
        setEmissiveColor(Color4(0.007f, 0.008f, 0.010f, 1f))
    }
    val seatFarDark: PhysicallyBasedMaterial = seatPbr(0.06f, 0.066f, 0.078f).apply {
        setEmissiveColor(Color4(0.004f, 0.0045f, 0.0055f, 1f))
    }

    /**
     * 每排靠背顶沿的轮廓线:Unlit 的极暗冷色。四排一档比一档暗,
     * 一排排座位就靠这几道线"一层层退进去",不用把观众席照亮。
     */
    val seatEdges: List<UnlitMaterial> = List(SEAT_ROWS) { row ->
        val level = 0.42f - row * 0.075f
        unlit(level, level * 1.13f, level * 1.33f)
    }

    /**
     * 顶灯架:暗金属的 Unlit 轮廓。
     * 不能用 PBR:追光朝下、平行光又极暗,灯架会黑到看不见;
     * 抬头要看到的是一圈"桁架 + 灯",用 Unlit 才稳定。
     */
    val truss: UnlitMaterial = unlit(0.09f, 0.09f, 0.10f)

    /** 灯架下挂的灯盏:一点很暗的暖色,提示"灯架上有灯"。 */
    val lamp: UnlitMaterial = unlit(0.42f, 0.33f, 0.22f)

    /** 台沿地脚灯:很暗的暖色,Unlit 自发光。 */
    val footlight: UnlitMaterial = unlit(0.72f, 0.46f, 0.24f)

    /**
     * 大厅外壳球罩:近黑、Unlit(不受真实房间的 IBL 影响),从内侧看所以要关背面剔除。
     * 开虚拟环境时它把真实房间挡在外面,只留剧院的轮廓;关掉时它和整座剧院一起消失。
     */
    val shell: UnlitMaterial = unlit(0.012f, 0.013f, 0.016f).apply {
        setCullingMode(MaterialCullingMode.NONE)
    }

    /**
     * 改剧院浓淡时要一起动的材质,两类分开列(两边的 setOpacity / setBlendingMode / setDepthWrite
     * 都是各自类上的方法,没法合成一个 Material 列表)。
     */
    val pbrAll: List<PhysicallyBasedMaterial> =
        listOf(planks, stageEdge, curtain, house, houseRiser, seat, seatDark, seatFar, seatFarDark)

    val unlitAll: List<UnlitMaterial> = listOf(footlight, shell, truss, lamp) + seatEdges

    private fun fabricPbr(r: Float, g: Float, b: Float, roughness: Float): PhysicallyBasedMaterial =
        pbr(r, g, b, roughness = roughness).apply { setBaseColorTexture(fabric) }

    private fun seatPbr(r: Float, g: Float, b: Float): PhysicallyBasedMaterial =
        pbr(r, g, b, roughness = 0.9f).apply { setBaseColorTexture(seatFabric) }
}

private fun pbr(r: Float, g: Float, b: Float, roughness: Float, metallic: Float = 0f): PhysicallyBasedMaterial =
    PhysicallyBasedMaterial.create().apply {
        setBaseColor(Color4(r, g, b, 1f))
        setRoughness(roughness)
        setMetallic(metallic)
    }

private fun unlit(r: Float, g: Float, b: Float): UnlitMaterial =
    UnlitMaterial.create().apply { setBaseColor(Color4(r, g, b, 1f)) }
