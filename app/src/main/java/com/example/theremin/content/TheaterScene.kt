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
import kotlinx.coroutines.yield

/** 舞台尺寸(米)。Stage 原点是用户双脚,用户朝 −Z;舞台前沿在 z≈−2.5,再往外就是观众席。 */
private const val STAGE_WIDTH = 7.0f
private const val STAGE_FRONT_Z = -3.6f
private const val STAGE_BACK_Z = 2.4f
private const val CURTAIN_HEIGHT = 4.0f

/** 观众席:比舞台低 [HOUSE_DROP] 米,座位排数不多,越远越暗。 */
private const val HOUSE_DROP = 0.45f
private const val SEAT_ROWS = 3

/**
 * 大厅外壳球罩的半径(米)。要点:
 * - 必须罩住整座剧院(观众席最远在 z≈−15 米),所以取 26 米,留出余量;
 * - 它是 Mixed 样式下"把真实房间挡住"的那一层 —— 剧院的零件之间有空隙(观众席上方、座椅之间、
 *   幕布和地板之间),不罩住的话真实房间就会从这些空隙里直接露出来,100% 时也不像剧院。
 * - 材质是近黑的 Unlit,自然后面的座位轮廓、幕布和追光都还在它前面。
 */
private const val SHELL_RADIUS = 26f

/**
 * 演奏 Stage 的**虚拟环境:一座剧院**。
 *
 * 为什么需要它:Mixed 样式下真实房间本来就在背景里,但一屋子真实家具会把注意力从琴和面板上拉走;
 * 一座压暗的剧院能把视线框住、给乐器一个"舞台"。它也是「虚拟环境」开关的一端 ——
 * 关掉时整座剧院(连同挡真实房间的球罩)一起不渲染,只剩真实房间。
 *
 * 为什么不是系统沉浸度:Progressive 的沉浸度是整个 Stage 的混合比例,调低时连琴、桌子和面板
 * 都会一起淡掉(见 [PlayEnvironment.kt] 的说明)。所以样式用 Mixed,背景该不该出现由 [setVisible] 决定,
 * 琴和面板不参与,任何档位都保持清晰。
 *
 * 为什么是剧院而不是"工作室":
 * - 环境里的东西必须**少**,否则会把注意力从琴和面板上抢走,还会让人误以为能去摸;
 * - 观众席压到几乎全黑、只留座位排的轮廓,远处有一点极暗的冷色反光;
 * - 脚下是一块木地板舞台,台口一圈很暗的地脚灯;后面和两侧是近黑的幕布,只用来把视线框住;
 * - 只有一束暖白色的追光打在琴上,暖色只属于乐器和面板(面板是胡桃木+黄铜),
 *   环境本身是冷调的深黑,所以 UI 会明显"亮"出来。
 *
 * 和 [buildThereminRig] 的关系:
 * - 复用同一套四种单位网格([UnitMeshes]),不新建网格;
 * - 舞台/幕布/观众席都是**静态**的,直接挂在 content 下,不跟桌子走(抓桌挪桌子时舞台不能动);
 * - 灯是动态光(追光聚光 + 极暗的环境光),舞台地板是 PBR 材质吃光,地脚灯是 Unlit。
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
     * 跟着虚拟环境一起开关的背景灯(观众席冷光、台口暖光、环境平行光)。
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

    /** 搭整座剧院(含灯光),挂到 content 下,返回根节点。 */
    suspend fun build(): Entity {
        buildShell()
        buildStage()
        buildHouse()
        buildCurtains()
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
        val depth = STAGE_BACK_Z - STAGE_FRONT_Z
        val centerZ = (STAGE_BACK_Z + STAGE_FRONT_Z) / 2f
        // 舞台地板:木地板,顶面正好在 y=0
        box(
            materials.planks,
            Vector3(0f, -0.06f, centerZ),
            Vector3(STAGE_WIDTH, 0.12f, depth),
        )
        // 台口立面:舞台比观众席高,正面一块深色挡板
        box(
            materials.stageEdge,
            Vector3(0f, -0.06f - HOUSE_DROP / 2f, STAGE_FRONT_Z - 0.08f),
            Vector3(STAGE_WIDTH, HOUSE_DROP, 0.16f),
        )
        // 台口地脚灯:一条很暗的暖光,只在台沿提一下轮廓
        box(
            materials.footlight,
            Vector3(0f, 0.012f, STAGE_FRONT_Z + 0.03f),
            Vector3(STAGE_WIDTH - 0.4f, 0.02f, 0.045f),
        )
    }

    // ───── 观众席 ─────

    private suspend fun buildHouse() {
        // 观众席地面:比舞台低,几乎全黑,只隐约看得出地面
        box(
            materials.house,
            Vector3(0f, -HOUSE_DROP - 0.05f, -8.5f),
            Vector3(16f, 0.1f, 13f),
        )
        // 中间过道的一条暗红地毯:只加深"剧院"的印象,不照亮任何东西
        box(
            materials.aisleRunner,
            Vector3(0f, -HOUSE_DROP + 0.006f, -7.0f),
            Vector3(0.9f, 0.012f, 7.4f),
        )
        // 三排座位:每排中间留一条过道,逐排抬高一级(像剧院那种阶梯座席)。
        // 只做"台阶 + 靠背 + 坐垫"几条长条,不做单个座椅 —— 越简单越暗,越不会让人以为能过去坐。
        for (row in 0 until SEAT_ROWS) {
            val z = STAGE_FRONT_Z - 1.7f - row * 1.65f
            val floorY = -HOUSE_DROP + row * 0.11f
            box(
                materials.house,
                Vector3(0f, floorY + 0.055f, z + 0.3f),
                Vector3(10.6f, 0.11f, 1.55f),
            )
            for (side in listOf(-1f, 1f)) {
                val x = side * 3.0f
                box(materials.seat, Vector3(x, floorY + 0.40f, z), Vector3(4.9f, 0.8f, 0.18f))
                box(materials.seatDark, Vector3(x, floorY + 0.07f, z + 0.32f), Vector3(4.9f, 0.14f, 0.55f))
                // 靠背顶沿一道极暗的冷色细线:只靠它勾出"一排排座位",不照亮任何东西
                box(materials.seatEdge, Vector3(x, floorY + 0.805f, z), Vector3(4.9f, 0.012f, 0.05f))
            }
        }
    }

    // ───── 幕布 ─────

    private suspend fun buildCurtains() {
        // 背幕:用户身后的深色幕布,只用来封住背景,不参与视觉重点
        box(
            materials.curtainDark,
            Vector3(0f, CURTAIN_HEIGHT / 2f, 2.35f),
            Vector3(7.4f, CURTAIN_HEIGHT, 0.12f),
        )
        // 两侧的侧幕条:从台口一直拉到背幕,把舞台两侧框住
        for (side in listOf(-1f, 1f)) {
            box(
                materials.curtain,
                Vector3(side * 3.58f, CURTAIN_HEIGHT / 2f, -0.55f),
                Vector3(0.12f, CURTAIN_HEIGHT, 5.9f),
            )
            // 台口腿幕:观众席开口两侧的竖幕
            box(
                materials.curtainDark,
                Vector3(side * 3.35f, 2.1f, STAGE_FRONT_Z - 0.02f),
                Vector3(0.45f, 4.2f, 0.16f),
            )
        }
        // 台口上沿的檐幕:从上方压住画面边缘
        box(
            materials.curtain,
            Vector3(0f, 3.38f, STAGE_FRONT_Z - 0.02f),
            Vector3(7.7f, 0.85f, 0.16f),
        )
    }

    // ───── 灯光:一束追光 + 极暗的环境 ─────

    private suspend fun buildLights() {
        // 追光:从舞台上方打到琴上,唯一明亮的暖光,让乐器和面板成为视觉重点
        spotLight(
            position = Vector3(0f, 4.2f, -0.55f),
            direction = Vector3(0f, -1f, 0f),
            color = Color4(1f, 0.93f, 0.82f, 1f),
            intensity = 6000f,
            attenuationRadius = 8f,
            innerAngle = 30f,
            outerAngle = 64f,
        )
        // 观众席那边一盏很暗的冷色点光:只让座位排的轮廓浮出来,不照亮细节
        val houseIntensity = 9000f
        val houseLight = pointLight(
            position = Vector3(0f, 3.0f, -6.0f),
            color = Color4(0.42f, 0.52f, 1f, 1f),
            intensity = houseIntensity,
            attenuationRadius = 18f,
        )
        fadingLights += { f -> houseLight.intensity = houseIntensity * f }
        // 台口地面一盏极暗的暖光:让台沿和舞台地板边缘不至于全黑
        val footIntensity = 380f
        val footLight = pointLight(
            position = Vector3(0f, 2.6f, STAGE_FRONT_Z + 0.5f),
            color = Color4(1f, 0.82f, 0.62f, 1f),
            intensity = footIntensity,
            attenuationRadius = 5f,
        )
        fadingLights += { f -> footLight.intensity = footIntensity * f }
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
 * 剧院用到的材质。
 * 环境整体是"近黑 + 冷色",暖色只留给舞台木地板和那束追光 ——
 * 这样面板的胡桃木/黄铜/象牙字会明显从背景里跳出来,而观众席和幕布退到最暗。
 */
private class TheaterMaterials {
    private val planksTexture: TextureResource = TheaterTextures.planks()
    private val fabric: TextureResource = TheaterTextures.fabric()
    private val seatFabric: TextureResource = TheaterTextures.seats()

    /** 舞台木地板:贴图里已经烘焙好颜色,材质保持白色只调粗糙度。 */
    val planks: PhysicallyBasedMaterial = pbr(1f, 1f, 1f, 0.55f).apply { setBaseColorTexture(planksTexture) }

    /** 台口立面/台沿:近黑的深色木头。 */
    val stageEdge: PhysicallyBasedMaterial = pbr(0.028f, 0.022f, 0.018f, 0.6f)

    /**
     * 背幕/侧幕:深酒红,压得很暗。
     * 加一点点自发光:暗处也能看出是"幕",但不足以照亮任何东西。
     */
    val curtain: PhysicallyBasedMaterial = fabricPbr(0.085f, 0.028f, 0.032f, 0.95f).apply {
        setEmissiveColor(Color4(0.034f, 0.012f, 0.013f, 1f))
    }
    val curtainDark: PhysicallyBasedMaterial = fabricPbr(0.045f, 0.016f, 0.018f, 0.95f).apply {
        setEmissiveColor(Color4(0.016f, 0.006f, 0.007f, 1f))
    }

    /**
     * 观众席地面/座椅:几乎全黑的冷灰蓝。
     * 靠背/坐垫带一丝自发光,只把"一排排座位"的轮廓描出来,不照亮周围 ——
     * 这样观众席始终是暗的,但不会黑到看不出是剧院。
     */
    val house: PhysicallyBasedMaterial = pbr(0.03f, 0.033f, 0.04f, 0.92f).apply {
        setEmissiveColor(Color4(0.008f, 0.009f, 0.011f, 1f))
    }
    val seat: PhysicallyBasedMaterial = seatPbr(0.14f, 0.15f, 0.175f).apply {
        setEmissiveColor(Color4(0.024f, 0.028f, 0.036f, 1f))
    }
    val seatDark: PhysicallyBasedMaterial = seatPbr(0.085f, 0.092f, 0.11f).apply {
        setEmissiveColor(Color4(0.012f, 0.014f, 0.018f, 1f))
    }

    /** 台口地脚灯:很暗的暖色,Unlit 自发光。 */
    val footlight: UnlitMaterial = unlit(0.95f, 0.62f, 0.34f)

    /** 观众席靠背顶沿:极暗的冷色 Unlit,勾出排与排的轮廓 */
    val seatEdge: UnlitMaterial = unlit(0.15f, 0.17f, 0.20f)

    /**
     * 大厅外壳球罩:近黑、Unlit(不受真实房间的 IBL 影响),从内侧看所以要关背面剔除。
     * 开虚拟环境时它把真实房间挡在外面,只留剧院的轮廓;关掉时它和整座剧院一起消失。
     */
    val shell: UnlitMaterial = unlit(0.012f, 0.013f, 0.016f).apply {
        setCullingMode(MaterialCullingMode.NONE)
    }

    /** 过道地毯:近黑的酒红,几乎不反光 */
    val aisleRunner: PhysicallyBasedMaterial = fabricPbr(0.075f, 0.022f, 0.025f, 0.95f).apply {
        setEmissiveColor(Color4(0.018f, 0.006f, 0.007f, 1f))
    }

    /**
     * 改剧院浓淡时要一起动的材质,两类分开列(两边的 setOpacity / setBlendingMode / setDepthWrite
     * 都是各自类上的方法,没法合成一个 Material 列表)。
     */
    val pbrAll: List<PhysicallyBasedMaterial> =
        listOf(planks, stageEdge, curtain, curtainDark, house, seat, seatDark, aisleRunner)

    val unlitAll: List<UnlitMaterial> = listOf(footlight, seatEdge, shell)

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
