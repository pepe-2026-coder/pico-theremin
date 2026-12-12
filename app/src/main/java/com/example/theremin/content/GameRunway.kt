package com.example.theremin.content

import com.example.theremin.engine.ThereminLayout
import com.example.theremin.game.GameDifficulty
import com.example.theremin.game.GameDynamics
import com.example.theremin.game.GameLaneFrame
import com.example.theremin.game.GameRating
import com.example.theremin.game.GameSession
import com.example.theremin.game.MissReason
import com.pico.spatial.core.ecs.Entity
import com.pico.spatial.core.ecs.ModelEntity
import com.pico.spatial.core.ecs.PointLightComponent
import com.pico.spatial.core.ecs.TransformComponent
import com.pico.spatial.core.ecs.resource.BlendingMode
import com.pico.spatial.core.ecs.resource.Material
import com.pico.spatial.core.ecs.resource.MaterialCullingMode
import com.pico.spatial.core.ecs.resource.MeshResource
import com.pico.spatial.core.ecs.resource.TextureResource
import com.pico.spatial.core.ecs.resource.UnlitMaterial
import com.pico.spatial.core.math.Color4
import com.pico.spatial.core.math.Quat
import com.pico.spatial.core.math.Vector3
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin
import kotlinx.coroutines.yield

/**
 * 跑道的位置(桌面本地坐标,米):
 *  - 判定线在琴身**前沿**(琴身进深 ±0.11,前沿在 z = +0.11),抬到琴顶上方一点;
 *  - 跑道从琴沿朝演奏者方向伸出去、略微抬起,像把琴身平面(qin 顶面)往前延长了一块斜的台面;
 *  - 右手在音高天线左边活动,所以横轴左低右高,右端贴着天线。
 *
 * 判定线在琴的外侧边缘,跑道不再盖住琴身:玩家向下看是跑道,抬头就是琴和天线。
 */
private const val RUNWAY_JUDGE_Z_M = -0.115f
private const val RUNWAY_JUDGE_Y_M = 0.18f

/** 跑道从判定线向远处抬起的角度。 */
private const val RUNWAY_TILT_DEGREES = 22f

/** 判定线到远端的长度(米)。 */
private const val RUNWAY_LENGTH_M = 0.55f

/** 音符池大小:2.4 秒预瞄 + 余量,一首曲子里同时最多十来个音。 */
private const val NOTE_POOL = 24

/** 八度参考线条数。 */
private const val GRID_LINES = 7

/** 打击特效池:同时最多几组扩散环 / 闪光。 */
private const val IMPACT_POOL = 5

/** 判定线横扫光效池:同时最多几道。 */
private const val SLASH_POOL = 3

/** 音符块厚度(米)、最短长度、光柱粗细。 */
private const val BAR_THICKNESS_M = 0.005f
private const val BAR_MIN_LENGTH_M = 0.02f
private const val STEM_WIDTH_M = 0.0022f

/** 手部光标、目标闸门的尺寸。 */
private const val CURSOR_SIZE_M = 0.014f
private const val GATE_RING_SCALE = 0.019f

/** 音量面厚度(米)。 */
private const val VOLUME_SHEET_THICKNESS_M = 0.0015f

/** 飘字:字高(米)、生命周期(秒)、上浮高度(米)。 */
private const val FEEDBACK_HEIGHT_M = 0.085f
private const val FEEDBACK_LIFE_S = 0.85f
private const val FEEDBACK_RISE_M = 0.15f

/** 打击特效生命周期(秒):环和波纹比闪光长,闪光只留一个瞬间。 */
private const val IMPACT_LIFE_S = 0.42f
private const val IMPACT_FLASH_LIFE_S = 0.15f
private const val IMPACT_BURST_LIFE_S = 0.22f
private const val IMPACT_RIPPLE_LIFE_S = 0.38f

/** 判定线横扫光效生命周期(秒)。 */
private const val SLASH_LIFE_S = 0.17f

/** 火花数量 / 生命周期 / 基础大小。 */
private const val SPARK_POOL = 20
private const val SPARK_LIFE_S = 0.36f
private const val SPARK_BASE_SIZE_M = 0.0072f

/** 分数飘字:池大小 / 每条最多几个字 / 生命周期 / 字高。 */
private const val SCORE_POP_POOL = 2
private const val SCORE_GLYPHS_PER_POP = 5
private const val SCORE_POP_LIFE_S = 0.72f
private const val SCORE_GLYPH_HEIGHT_M = 0.032f

/** 目标闸门被击中时的缩放回弹时长(秒)。 */
private const val GATE_POP_SECONDS = 0.22f

/** 场上的浮尘数量:很淡的小光点,给斜台面一点空气感。 */
private const val MOTE_COUNT = 12

/** 台面上向判定线流动的"能量带"条数:让静止的跑道也一直在动。 */
private const val ENERGY_FLOW_COUNT = 3

/** 起跑扫光 / 连击里程碑扫光的时长(秒)。 */
private const val SWEEP_LIFE_S = 0.55f

/**
 * 跑道抖动(画面抖动,不是相机抖动):VR 里晃相机很容易晕,
 * 所以只让跑道这一组实体轻微抖一下,幅度很小(毫米级),衰减完一定回正。
 */
private const val SHAKE_MAX_X_M = 0.017f
private const val SHAKE_MAX_Y_M = 0.009f
private const val SHAKE_MAX_Z_M = 0.008f
private const val SHAKE_MAX_ROLL_RAD = 0.014f
private const val SHAKE_DECAY_PER_S = 2.6f

/** 命中点那盏动态点光:峰值亮度(和舞台主光同一套单位)和衰减速度。 */
private const val HIT_LIGHT_PEAK = 1500f
private const val HIT_LIGHT_MILESTONE_PEAK = 2200f
private const val HIT_LIGHT_RADIUS_M = 0.45f
private const val HIT_LIGHT_DECAY_PER_S = 5.2f

private val SURFACE_COLOR = Color4(0.055f, 0.075f, 0.16f, 1f)
private val RAIL_GLOW_COLOR = Color4(0.34f, 0.24f, 0.11f, 1f)
private val RAIL_COLOR = Color4(0.85f, 0.58f, 0.24f, 1f)
private val FAR_COLOR = Color4(0.38f, 0.66f, 0.88f, 1f)
private val JUDGE_COLOR = Color4(0.86f, 0.62f, 0.26f, 1f)
private val GRID_COLOR = Color4(0.42f, 0.40f, 0.36f, 1f)
private val SHEET_COLOR = Color4(0.55f, 0.86f, 0.98f, 1f)
private val SHEET_RIM_COLOR = Color4(0.45f, 0.92f, 1.0f, 1f)
private val STEM_COLOR = Color4(0.30f, 0.58f, 0.76f, 1f)
private val TIP_COLOR = Color4(0.95f, 0.98f, 1.0f, 1f)
private val SPARK_COLOR = Color4(1.0f, 0.86f, 0.48f, 1f)
private val SPARK_WHITE_COLOR = Color4(1.0f, 0.98f, 0.90f, 1f)
private val CURSOR_IDLE_COLOR = Color4(0.95f, 0.93f, 0.86f, 1f)
private val CURSOR_PERFECT_COLOR = Color4(0.50f, 1.0f, 0.60f, 1f)
private val CURSOR_WARN_COLOR = Color4(1.0f, 0.82f, 0.42f, 1f)
private val CURSOR_BAD_COLOR = Color4(1.0f, 0.52f, 0.42f, 1f)
private val FEEDBACK_PERFECT_COLOR = Color4(0.50f, 1.0f, 0.60f, 1f)
private val FEEDBACK_GOOD_COLOR = Color4(1.0f, 0.85f, 0.45f, 1f)
private val FEEDBACK_MISS_COLOR = Color4(1.0f, 0.48f, 0.40f, 1f)
private val FEEDBACK_VOLUME_COLOR = Color4(0.55f, 0.88f, 1.0f, 1f)
private val MILESTONE_COLOR = Color4(0.72f, 1.0f, 0.86f, 1f)
private val MOTE_COLOR = Color4(0.34f, 0.44f, 0.62f, 1f)
private val ENERGY_COLOR = Color4(0.36f, 0.62f, 0.95f, 1f)
private val WHITE = Color4(1f, 1f, 1f, 1f)

/** 音符滚动速度(米/秒):[GameLaneFrame.LOOKAHEAD_SECONDS] 秒正好走完整条跑道。 */
private const val RUNWAY_SPEED_MPS = RUNWAY_LENGTH_M / GameLaneFrame.LOOKAHEAD_SECONDS

/** 跑道抬起的弧度;飘字定位要用。 */
private val TILT_RADIANS: Float = (RUNWAY_TILT_DEGREES * PI.toFloat()) / 180f

/** 飘字槽位:一种结果一段字,互不覆盖。 */
internal enum class FeedbackKind(val text: String, val tint: Color4) {
    PERFECT("完美", FEEDBACK_PERFECT_COLOR),
    GOOD("良好", FEEDBACK_GOOD_COLOR),
    MISS("失误", FEEDBACK_MISS_COLOR),
    VOLUME("音量不足", FEEDBACK_VOLUME_COLOR),
    ;

    companion object {
        fun of(hit: GameLaneFrame.Hit): FeedbackKind = when {
            hit.rating == GameRating.PERFECT -> PERFECT
            hit.rating == GameRating.GOOD -> GOOD
            hit.missReason == MissReason.VOLUME -> VOLUME
            else -> MISS
        }
    }
}

/**
 * 游戏模式的 3D 斜音符跑道。
 *
 * 几何按"琴身平面向演奏者方向延长"摆:判定线贴着琴的前沿,跑道面朝演奏者抬起来,
 * 横轴 = 右手在演奏区域的横向位置(左低右高,右端贴着音高天线),纵深 = 时间。
 *
 * 视觉上做成一整块半透明发光的斜台面:
 *  - 跑道面:纵向渐变 + 细横线 + 颗粒 + 两侧淡出的半透明贴图,远端融入背景;
 *  - 两条导轨、判定线、远端封边都是叠加发光的亮条;
 *  - 八度参考线是暗一些的细分隔;
 *  - 每个音符块悬浮在跑道面上方,高度由谱面力度决定;下方一根光柱标出高度;
 *  - 左手音量面从跑道面升起,够到音符块高度才算击中;
 *  - 击中时判定线闪一下、扩散光环 + 星形爆闪 + 台面波纹 + 火花 + 动态点光,
 *    并飘出"完美 / 良好 / 失误 / 音量不足";每 10 连击放一次整条跑道的扫光。
 *
 * 所有实体在 [buildGameRunway] 里搭好、挂在琴的 root 下;每帧只改 Transform、材质颜色和可见性,
 * 不新建实体,也不新建网格/贴图。
 *
 * @param laneRoot 挂在琴的 root 下的跑道父节点(判定线在它的原点)
 * @param shipRoot 琴的 root 本身;飘字挂在它下面,面向演奏者(+Z),不跟着跑道倾斜
 */
class GameRunway {
    /** 无障碍:把抖动、闪光和粒子量减半(怕晕/怕闪的玩家)。由 GameSystem 每帧写。 */
    var reduceJuice: Boolean = false

    private var laneRoot: Entity? = null
    private var joltRoot: Entity? = null
    private var shipRoot: Entity? = null
    private var widthM = 0f
    private var time = 0f

    /** 判定线闪光强度 0..1,命中时抬高、很快衰减。 */
    private var pulse = 0f

    /** 闸门环被击中的回弹 0..1。 */
    private var gatePop = 0f

    /** 台面闪光(完美时整块台面亮一下)。 */
    private var surfacePulse = 0f

    /** 失误时台面泛红 0..1。 */
    private var missPulse = 0f

    /** 连击里程碑时台面泛绿白 0..1。 */
    private var milestonePulse = 0f

    /** 跑道抖动的 trauma 值:命中时累加,按真实时间衰减;实际幅度用 trauma²。 */
    private var trauma = 0f
    private var shakeTime = 0f

    /** 上一帧的阶段 / 倒计时整秒 / 连击数:用来只在变化的那一刻放出起跑扫光和里程碑。 */
    private var previousPhase: GameSession.Phase? = null
    private var lastCountdownTick = -1
    private var previousCombo = 0
    private var sweepAge = SWEEP_LIFE_S

    /** 命中点动态点光:亮度和颜色由命中触发,按真实时间衰减。 */
    private var hitLightLevel = 0f
    private var hitLightPeak = HIT_LIGHT_PEAK
    private var hitLightColor = WHITE

    private val notes = ArrayList<NoteVisual>(NOTE_POOL)
    private val gridLines = ArrayList<Entity>(GRID_LINES)
    private val impacts = ArrayList<ImpactVisual>(IMPACT_POOL)
    private val feedbacks = ArrayList<FeedbackVisual>(FeedbackKind.entries.size)
    private val sparks = ArrayList<SparkVisual>(SPARK_POOL)
    private val scorePops = ArrayList<ScorePopVisual>(SCORE_POP_POOL)
    private val slashes = ArrayList<SlashVisual>(SLASH_POOL)
    private val motes = ArrayList<ModelEntity>(MOTE_COUNT)
    private val energyFlows = ArrayList<ModelEntity>(ENERGY_FLOW_COUNT)
    private var sparkCursor = 0

    private var surface: ModelEntity? = null
    private var surfaceGradient: ModelEntity? = null
    private var surfaceGradientMaterial: UnlitMaterial? = null
    private var railGlowLeft: ModelEntity? = null
    private var railGlowRight: ModelEntity? = null
    private var railLeft: ModelEntity? = null
    private var railRight: ModelEntity? = null
    private var farBar: ModelEntity? = null
    private var judgeBar: ModelEntity? = null
    private var judgeGlow: ModelEntity? = null
    private var judgeMaterial: UnlitMaterial? = null
    private var judgeGlowMaterial: UnlitMaterial? = null
    private var judgeFlash: ModelEntity? = null
    private var judgeFlashMaterial: UnlitMaterial? = null
    private var landingGlow: ModelEntity? = null
    private var landingMaterial: UnlitMaterial? = null
    private var sweep: ModelEntity? = null
    private var sweepMaterial: UnlitMaterial? = null

    private var sheet: ModelEntity? = null
    private var sheetMaterial: UnlitMaterial? = null
    private var sheetRimLeft: ModelEntity? = null
    private var sheetRimRight: ModelEntity? = null
    private var sheetRimFar: ModelEntity? = null
    private var sheetRimNear: ModelEntity? = null
    private var sheetRimMaterial: UnlitMaterial? = null
    private var sheetSideMaterial: UnlitMaterial? = null

    private var gateBar: ModelEntity? = null
    private var gateRing: ModelEntity? = null
    private var gateMaterial: UnlitMaterial? = null
    private var gateRingMaterial: UnlitMaterial? = null

    private var cursorBar: ModelEntity? = null
    private var cursorGlow: ModelEntity? = null
    private var cursorLock: ModelEntity? = null
    private var cursorMaterial: UnlitMaterial? = null
    private var cursorGlowMaterial: UnlitMaterial? = null
    private var cursorLockMaterial: UnlitMaterial? = null

    private var hitLight: Entity? = null
    private var hitLightComponent: PointLightComponent? = null

    internal fun bind(laneRoot: Entity, joltRoot: Entity, shipRoot: Entity, widthM: Float) {
        this.laneRoot = laneRoot
        this.joltRoot = joltRoot
        this.shipRoot = shipRoot
        this.widthM = widthM
        layout(widthM)
    }

    internal fun addSpark(visual: SparkVisual) {
        sparks += visual
    }

    internal fun addScorePop(visual: ScorePopVisual) {
        scorePops += visual
    }

    internal fun addNote(visual: NoteVisual) {
        notes += visual
    }

    internal fun addGridLine(entity: Entity) {
        gridLines += entity
    }

    internal fun addImpact(visual: ImpactVisual) {
        impacts += visual
    }

    internal fun addFeedback(visual: FeedbackVisual) {
        feedbacks += visual
    }

    internal fun addSlash(visual: SlashVisual) {
        slashes += visual
    }

    internal fun addMote(entity: ModelEntity) {
        motes += entity
    }

    internal fun addEnergyFlow(entity: ModelEntity) {
        energyFlows += entity
    }

    internal fun setHitLight(entity: Entity, component: PointLightComponent) {
        hitLight = entity
        hitLightComponent = component
    }

    internal fun setFixedParts(
        surface: ModelEntity,
        railLeft: ModelEntity,
        railRight: ModelEntity,
        farBar: ModelEntity,
        judgeBar: ModelEntity,
        judgeGlow: ModelEntity,
        judgeMaterial: UnlitMaterial,
        judgeGlowMaterial: UnlitMaterial,
    ) {
        this.surface = surface
        this.railLeft = railLeft
        this.railRight = railRight
        this.farBar = farBar
        this.judgeBar = judgeBar
        this.judgeGlow = judgeGlow
        this.judgeMaterial = judgeMaterial
        this.judgeGlowMaterial = judgeGlowMaterial
    }

    internal fun setSurfaceGradient(entity: ModelEntity, material: UnlitMaterial) {
        surfaceGradient = entity
        surfaceGradientMaterial = material
    }

    internal fun setJudgeFlash(entity: ModelEntity, material: UnlitMaterial) {
        judgeFlash = entity
        judgeFlashMaterial = material
    }

    internal fun setLandingGlow(entity: ModelEntity, material: UnlitMaterial) {
        landingGlow = entity
        landingMaterial = material
    }

    internal fun setSweep(entity: ModelEntity, material: UnlitMaterial) {
        sweep = entity
        sweepMaterial = material
    }

    internal fun setRailGlows(left: ModelEntity, right: ModelEntity) {
        railGlowLeft = left
        railGlowRight = right
    }

    internal fun setSheet(
        sheet: ModelEntity,
        sheetMaterial: UnlitMaterial,
        rimLeft: ModelEntity,
        rimRight: ModelEntity,
        rimFar: ModelEntity,
        rimNear: ModelEntity,
        rimMaterial: UnlitMaterial,
        sideMaterial: UnlitMaterial,
    ) {
        this.sheet = sheet
        this.sheetMaterial = sheetMaterial
        sheetRimLeft = rimLeft
        sheetRimRight = rimRight
        sheetRimFar = rimFar
        sheetRimNear = rimNear
        sheetRimMaterial = rimMaterial
        sheetSideMaterial = sideMaterial
    }

    internal fun setGate(bar: ModelEntity, ring: ModelEntity, barMaterial: UnlitMaterial, ringMaterial: UnlitMaterial) {
        gateBar = bar
        gateRing = ring
        gateMaterial = barMaterial
        gateRingMaterial = ringMaterial
    }

    internal fun setCursor(
        bar: ModelEntity,
        glow: ModelEntity,
        lock: ModelEntity,
        barMaterial: UnlitMaterial,
        glowMaterial: UnlitMaterial,
        lockMaterial: UnlitMaterial,
    ) {
        cursorBar = bar
        cursorGlow = glow
        cursorLock = lock
        cursorMaterial = barMaterial
        cursorGlowMaterial = glowMaterial
        cursorLockMaterial = lockMaterial
    }

    /** 每帧更新:跑道宽度、八度参考线、音符、音量面、目标闸门、光标、打击特效和飘字。 */
    fun update(frame: GameLaneFrame, deltaSeconds: Float) {
        val lane = laneRoot ?: return
        time += deltaSeconds
        if (frame.laneWidthM > 0f && abs(frame.laneWidthM - widthM) > 1e-4f) {
            widthM = frame.laneWidthM
            layout(widthM)
        }
        val playing = frame.phase == GameSession.Phase.PLAYING || frame.phase == GameSession.Phase.COUNTDOWN
        onPhaseChanged(frame)
        gatePop = (gatePop - deltaSeconds / GATE_POP_SECONDS).coerceAtLeast(0f)
        updateJolt(deltaSeconds)

        // 先放这一帧新判出来的音,再更新所有特效:同一帧里就能看到闪光/飘字
        for (hit in frame.hits) {
            onHit(hit, frame)
        }

        updateGrid(frame)
        updateNotes(frame, deltaSeconds)
        updateVolumeSheet(frame, playing)
        updateGate(frame, playing)
        updateCursor(frame, playing)
        updateImpacts(deltaSeconds)
        updateFeedbacks(deltaSeconds)
        updateSparks(deltaSeconds)
        updateScorePops(deltaSeconds)
        updateSlashes(deltaSeconds)
        updateJudge(deltaSeconds)
        updateSweep(deltaSeconds)
        updateMotes(playing)
        updateEnergyFlows(playing)
        updateLandingGlow(playing)
        updateHitLight(deltaSeconds)

        lane.enabled = true
        if (!playing) {
            // 准备 / 结算页:只有跑道面和导轨留作舞台背景
            for (note in notes) note.hide()
            gateBar?.let { if (it.enabled) it.enabled = false }
            gateRing?.let { if (it.enabled) it.enabled = false }
            cursorBar?.let { if (it.enabled) it.enabled = false }
            cursorGlow?.let { if (it.enabled) it.enabled = false }
            cursorLock?.let { if (it.enabled) it.enabled = false }
            sheet?.let { if (it.enabled) it.enabled = false }
            sheetRimLeft?.let { if (it.enabled) it.enabled = false }
            sheetRimRight?.let { if (it.enabled) it.enabled = false }
            sheetRimFar?.let { if (it.enabled) it.enabled = false }
            sheetRimNear?.let { if (it.enabled) it.enabled = false }
            for (mote in motes) if (mote.enabled) mote.enabled = false
            for (flow in energyFlows) if (flow.enabled) flow.enabled = false
        }
    }

    /** 藏掉音符、音量面、闸门、光标和特效(跑道面和判定线留着)。 */
    fun hide() {
        for (note in notes) note.hide()
        for (impact in impacts) impact.hide()
        for (feedback in feedbacks) feedback.hide()
        for (spark in sparks) spark.hide()
        for (pop in scorePops) pop.hide()
        for (slash in slashes) slash.hide()
        for (mote in motes) if (mote.enabled) mote.enabled = false
        for (flow in energyFlows) if (flow.enabled) flow.enabled = false
        landingGlow?.let { if (it.enabled) it.enabled = false }
        resetJolt()
        gatePop = 0f
        pulse = 0f
        surfacePulse = 0f
        missPulse = 0f
        milestonePulse = 0f
        sweepAge = SWEEP_LIFE_S
        hitLightLevel = 0f
        hitLight?.let { if (it.enabled) it.enabled = false }
        judgeFlash?.let { if (it.enabled) it.enabled = false }
        sweep?.let { if (it.enabled) it.enabled = false }
        surfaceGradientMaterial?.setBaseColor(WHITE)
        gateBar?.let { if (it.enabled) it.enabled = false }
        gateRing?.let { if (it.enabled) it.enabled = false }
        cursorBar?.let { if (it.enabled) it.enabled = false }
        cursorGlow?.let { if (it.enabled) it.enabled = false }
        cursorLock?.let { if (it.enabled) it.enabled = false }
        sheet?.let { if (it.enabled) it.enabled = false }
        sheetRimLeft?.let { if (it.enabled) it.enabled = false }
        sheetRimRight?.let { if (it.enabled) it.enabled = false }
        sheetRimFar?.let { if (it.enabled) it.enabled = false }
        sheetRimNear?.let { if (it.enabled) it.enabled = false }
    }

    private fun xFor(position: Float): Float =
        -widthM / 2f + widthM * position.coerceIn(0f, 1f)

    private fun barWidthFor(frame: GameLaneFrame): Float {
        val columnWidth = widthM / max(frame.laneSpanSemitones, 1)
        return min(columnWidth * 0.62f, 0.055f).coerceAtLeast(0.008f)
    }

    /** 宽度变了:跑道面、导轨、判定线、远端封边、音量面、音量面镶边按新宽度重摆。 */
    private fun layout(width: Float) {
        val half = width / 2f
        surface?.components?.get(TransformComponent::class.java)?.apply {
            setPosition(Vector3(0f, -0.002f, -RUNWAY_LENGTH_M / 2f))
            setScaleVector(Vector3(width, 0.004f, RUNWAY_LENGTH_M))
        }
        railLeft?.components?.get(TransformComponent::class.java)?.apply {
            setPosition(Vector3(-half + 0.003f, 0.0015f, -RUNWAY_LENGTH_M / 2f))
            setScaleVector(Vector3(0.006f, 0.006f, RUNWAY_LENGTH_M))
        }
        railRight?.components?.get(TransformComponent::class.java)?.apply {
            setPosition(Vector3(half - 0.003f, 0.0015f, -RUNWAY_LENGTH_M / 2f))
            setScaleVector(Vector3(0.006f, 0.006f, RUNWAY_LENGTH_M))
        }
        farBar?.components?.get(TransformComponent::class.java)?.apply {
            setPosition(Vector3(0f, 0.002f, -RUNWAY_LENGTH_M))
            setScaleVector(Vector3(width, 0.006f, 0.007f))
        }
        judgeBar?.components?.get(TransformComponent::class.java)?.apply {
            setPosition(Vector3(0f, 0.006f, -0.004f))
            setScaleVector(Vector3(width + 0.02f, 0.008f, 0.014f))
        }
        judgeGlow?.components?.get(TransformComponent::class.java)?.apply {
            setPosition(Vector3(0f, 0.007f, -0.02f))
            setScaleVector(Vector3(width * 1.16f, 0.001f, 0.16f))
        }
        judgeFlash?.components?.get(TransformComponent::class.java)?.apply {
            setPosition(Vector3(0f, 0.009f, -0.012f))
            setScaleVector(Vector3(width * 1.06f, 0.001f, 0.06f))
        }
        surfaceGradient?.components?.get(TransformComponent::class.java)?.apply {
            setPosition(Vector3(0f, 0.0004f, -RUNWAY_LENGTH_M / 2f))
            setScaleVector(Vector3(width, 0.0006f, RUNWAY_LENGTH_M))
        }
        railGlowLeft?.components?.get(TransformComponent::class.java)?.apply {
            setPosition(Vector3(-half + 0.003f, 0.0012f, -RUNWAY_LENGTH_M / 2f))
            setScaleVector(Vector3(0.030f, 0.003f, RUNWAY_LENGTH_M))
        }
        railGlowRight?.components?.get(TransformComponent::class.java)?.apply {
            setPosition(Vector3(half - 0.003f, 0.0012f, -RUNWAY_LENGTH_M / 2f))
            setScaleVector(Vector3(0.030f, 0.003f, RUNWAY_LENGTH_M))
        }
        sheet?.components?.get(TransformComponent::class.java)?.apply {
            setScaleVector(Vector3(width, VOLUME_SHEET_THICKNESS_M, RUNWAY_LENGTH_M))
        }
        sheetRimLeft?.components?.get(TransformComponent::class.java)?.apply {
            setPosition(Vector3(-half + 0.0025f, 0f, -RUNWAY_LENGTH_M / 2f))
            setScaleVector(Vector3(0.004f, 0.004f, RUNWAY_LENGTH_M))
        }
        sheetRimRight?.components?.get(TransformComponent::class.java)?.apply {
            setPosition(Vector3(half - 0.0025f, 0f, -RUNWAY_LENGTH_M / 2f))
            setScaleVector(Vector3(0.004f, 0.004f, RUNWAY_LENGTH_M))
        }
        sheetRimFar?.components?.get(TransformComponent::class.java)?.apply {
            setPosition(Vector3(0f, 0f, -RUNWAY_LENGTH_M))
            setScaleVector(Vector3(width, 0.004f, 0.005f))
        }
        sheetRimNear?.components?.get(TransformComponent::class.java)?.apply {
            setPosition(Vector3(0f, 0f, 0f))
            setScaleVector(Vector3(width, 0.004f, 0.005f))
        }
    }

    /**
     * 阶段/倒计时/连击的变化只在"变化的那一帧"放一次效果:
     * 倒计时每过一秒台面脉冲一下、进演奏时放一道起跑扫光、每 10 连击放一次里程碑。
     */
    private fun onPhaseChanged(frame: GameLaneFrame) {
        if (frame.phase != previousPhase) {
            if (frame.phase == GameSession.Phase.PLAYING) triggerSweep()
            if (frame.phase != GameSession.Phase.PLAYING) previousCombo = 0
            if (frame.phase == GameSession.Phase.READY) lastCountdownTick = -1
            previousPhase = frame.phase
        }
        if (frame.phase == GameSession.Phase.COUNTDOWN) {
            val tick = ceil(frame.countdown).toInt().coerceAtLeast(1)
            if (tick != lastCountdownTick) {
                lastCountdownTick = tick
                // 每一下倒计时:台面亮一下、闸门环弹一下,像节拍器
                surfacePulse = maxOf(surfacePulse, 0.55f)
                gatePop = maxOf(gatePop, 0.45f)
                hitLightPeak = 700f
                hitLightColor = WHITE
                hitLightLevel = maxOf(hitLightLevel, 0.55f)
            }
        }
        val combo = frame.combo
        if (combo > previousCombo && combo >= 10 && combo % 10 == 0) {
            triggerMilestone()
        }
        previousCombo = combo
    }

    private fun updateGrid(frame: GameLaneFrame) {
        var used = 0
        for (position in frame.octavePositions) {
            if (used >= gridLines.size) break
            val line = gridLines[used]
            if (!line.enabled) line.enabled = true
            line.components[TransformComponent::class.java]?.apply {
                setPosition(Vector3(xFor(position), 0.0015f, -RUNWAY_LENGTH_M / 2f))
                setScaleVector(Vector3(0.0032f, 0.002f, RUNWAY_LENGTH_M))
            }
            used++
        }
        for (index in used until gridLines.size) {
            if (gridLines[index].enabled) gridLines[index].enabled = false
        }
    }

    private fun updateNotes(frame: GameLaneFrame, deltaSeconds: Float) {
        var used = 0
        val barWidth = barWidthFor(frame)
        val activePosition = frame.activePosition
        for (note in frame.notes) {
            if (used >= notes.size) break
            // 判定线在局部 z = 0;远端是 -z,音符从远处滑到判定线
            val zStart = -(note.startSeconds - frame.songTime) * RUNWAY_SPEED_MPS
            val zEnd = zStart - note.durationSeconds * RUNWAY_SPEED_MPS
            if (zStart > 0.06f) continue
            if (zStart < -(RUNWAY_LENGTH_M + 0.02f)) continue
            if (zEnd < -(RUNWAY_LENGTH_M + 0.15f)) continue
            val visual = notes[used]
            used++
            // 超出远端的那一截裁掉(盒子不会自己被裁),只画跑道范围内的部分
            val visualStart = zStart.coerceAtMost(0.02f)
            val visualEnd = zEnd.coerceAtLeast(-RUNWAY_LENGTH_M)
            if (visualStart <= visualEnd) continue
            val centerZ = (visualStart + visualEnd) / 2f
            val length = (visualStart - visualEnd).coerceAtLeast(BAR_MIN_LENGTH_M)
            val height = GameDynamics.heightM(note.requiredVolume)
            val x = xFor(note.position)
            val color = PITCH_CLASS_COLORS[note.pitchClass]
            val isActive = activePosition != null && abs(note.position - activePosition) < 1e-4f
            // 命中瞬间:音符块刷白、撑大一下(0.18 秒内收回去),读起来像"被敲碎了"
            visual.viewPosition = note.position
            val flash = visual.flash
            val barColor = if (flash > 0f) mix(color, WHITE, flash) else color
            visual.bar.enabled = true
            visual.barMaterial.setBaseColor(barColor)
            visual.bar.components[TransformComponent::class.java]?.apply {
                setPosition(Vector3(x, height + BAR_THICKNESS_M / 2f, centerZ))
                val pop = 1f + 0.65f * flash
                setScaleVector(Vector3(barWidth * pop, BAR_THICKNESS_M * (1f + 1.2f * flash), length))
            }
            val haloBase = if (flash > 0f) {
                Color4(
                    mix(color.red * 0.50f, 1.2f, flash),
                    mix(color.green * 0.50f, 1.2f, flash),
                    mix(color.blue * 0.50f, 1.2f, flash),
                    1f,
                )
            } else {
                Color4(color.red * 0.50f, color.green * 0.50f, color.blue * 0.50f, 1f)
            }
            visual.halo.enabled = true
            visual.haloMaterial.setBaseColor(haloBase)
            visual.halo.components[TransformComponent::class.java]?.apply {
                setPosition(Vector3(x, height + BAR_THICKNESS_M / 2f, centerZ))
                // 当前目标音的光晕呼吸一下,帮玩家锁定"现在该打哪个"
                val breathe = if (isActive) 1f + 0.09f * sin(time * 7.5f) else 1f
                val haloScale = (if (isActive) 2.7f else 2.0f) * breathe * (1f + 0.6f * flash)
                setScaleVector(Vector3(barWidth * haloScale, 0.0008f, length * 1.12f))
            }
            // 光柱:从跑道面标到音符块底部,把"要多高的音量"画出来
            visual.stem.enabled = height > 0.004f
            visual.stem.components[TransformComponent::class.java]?.apply {
                setPosition(Vector3(x, height / 2f, centerZ))
                setScaleVector(Vector3(STEM_WIDTH_M, height, STEM_WIDTH_M))
            }
            // 前缘亮线:贴着判定线那一侧,让音符有"在动"的方向感
            visual.tip.enabled = true
            visual.tip.components[TransformComponent::class.java]?.apply {
                setPosition(Vector3(x, height + BAR_THICKNESS_M / 2f, visualStart - 0.002f))
                setScaleVector(Vector3(barWidth * 1.05f, BAR_THICKNESS_M * 1.7f, 0.006f))
            }
        }
        for (index in used until notes.size) {
            notes[index].hide()
            notes[index].viewPosition = -1f
        }
        for (visual in notes) {
            if (visual.flash > 0f) visual.flash = (visual.flash - deltaSeconds * 5.5f).coerceAtLeast(0f)
        }
    }

    private fun updateVolumeSheet(frame: GameLaneFrame, playing: Boolean) {
        val sheet = sheet ?: return
        val rimMaterial = sheetRimMaterial ?: return
        if (!playing || frame.volumeLevel < 0.02f) {
            if (sheet.enabled) sheet.enabled = false
            sheetRimLeft?.let { if (it.enabled) it.enabled = false }
            sheetRimRight?.let { if (it.enabled) it.enabled = false }
            sheetRimFar?.let { if (it.enabled) it.enabled = false }
            sheetRimNear?.let { if (it.enabled) it.enabled = false }
            return
        }
        val height = GameDynamics.heightM(frame.volumeLevel)
        if (!sheet.enabled) sheet.enabled = true
        sheet.components[TransformComponent::class.java]?.setPosition(
            Vector3(0f, height, -RUNWAY_LENGTH_M / 2f),
        )
        // 音量面越接近目标高度越亮:够到音符块的那一下会明显"亮起来"
        val nearTarget = frame.requiredVolume?.let {
            GameDynamics.volumeReaches(frame.volumeLevel, it)
        } == true
        val glow = if (nearTarget) 1.35f else 1f
        sheetMaterial?.setOpacity(((0.10f + 0.42f * frame.volumeLevel) * glow).coerceIn(0f, 1f))
        // 镶边只做"高度提示":太亮会变成一圈罩在跑道上方的亮框,抢走音符和判定线
        val rimBoost = (0.16f + 0.34f * frame.volumeLevel) * glow
        val rimColor = Color4(
            SHEET_RIM_COLOR.red * rimBoost,
            SHEET_RIM_COLOR.green * rimBoost,
            SHEET_RIM_COLOR.blue * rimBoost,
            1f,
        )
        rimMaterial.setBaseColor(rimColor)
        // 两条侧边只留一点点存在感:它们贯穿整条跑道,亮一点就变成罩在头上的铁丝网
        sheetSideMaterial?.setBaseColor(
            Color4(
                SHEET_RIM_COLOR.red * rimBoost * 0.30f,
                SHEET_RIM_COLOR.green * rimBoost * 0.30f,
                SHEET_RIM_COLOR.blue * rimBoost * 0.30f,
                1f,
            ),
        )
        for (rim in listOf(sheetRimLeft, sheetRimRight)) {
            val entity = rim ?: continue
            if (!entity.enabled) entity.enabled = true
            entity.components[TransformComponent::class.java]?.setPosition(
                if (entity === sheetRimLeft) {
                    Vector3(-widthM / 2f + 0.0025f, height, -RUNWAY_LENGTH_M / 2f)
                } else {
                    Vector3(widthM / 2f - 0.0025f, height, -RUNWAY_LENGTH_M / 2f)
                },
            )
        }
        sheetRimFar?.let {
            if (!it.enabled) it.enabled = true
            it.components[TransformComponent::class.java]?.setPosition(Vector3(0f, height, -RUNWAY_LENGTH_M))
        }
        sheetRimNear?.let {
            if (!it.enabled) it.enabled = true
            it.components[TransformComponent::class.java]?.setPosition(Vector3(0f, height, 0f))
        }
    }

    private fun updateGate(frame: GameLaneFrame, playing: Boolean) {
        val bar = gateBar ?: return
        val ring = gateRing ?: return
        val barMaterial = gateMaterial ?: return
        val ringMaterial = gateRingMaterial ?: return
        val position = if (playing) frame.activePosition else null
        if (position == null) {
            if (bar.enabled) bar.enabled = false
            if (ring.enabled) ring.enabled = false
            return
        }
        val height = GameDynamics.heightM(frame.requiredVolume ?: 0.5f)
        val x = xFor(position)
        if (!bar.enabled) bar.enabled = true
        if (!ring.enabled) ring.enabled = true
        // 击中时闸门刷白一下,平时保持黄铜色
        val gateColor = mix(JUDGE_COLOR, WHITE, gatePop * gatePop)
        barMaterial.setBaseColor(gateColor)
        ringMaterial.setBaseColor(gateColor)
        bar.components[TransformComponent::class.java]?.apply {
            setPosition(Vector3(x, height / 2f, -0.006f))
            setScaleVector(Vector3(0.005f, height.coerceAtLeast(0.005f), 0.005f))
        }
        // 命中时闸门环弹一下:横向撑开、管径压扁(squash & stretch),再回正
        val pop = gatePop
        val ringXZ = GATE_RING_SCALE * (1f + 0.60f * pop)
        val ringY = GATE_RING_SCALE * (1f - 0.38f * pop)
        ring.components[TransformComponent::class.java]?.apply {
            setPosition(Vector3(x, height + 0.003f, -0.006f))
            setScaleVector(Vector3(ringXZ, ringY, ringXZ))
        }
    }

    private fun updateCursor(frame: GameLaneFrame, playing: Boolean) {
        val bar = cursorBar ?: return
        val glow = cursorGlow ?: return
        val lock = cursorLock ?: return
        val barMaterial = cursorMaterial ?: return
        val glowMaterial = cursorGlowMaterial ?: return
        val lockMaterial = cursorLockMaterial ?: return
        val position = frame.playerPosition
        if (!playing || position == null) {
            if (bar.enabled) bar.enabled = false
            if (glow.enabled) glow.enabled = false
            if (lock.enabled) lock.enabled = false
            return
        }
        val color = cursorColor(frame.currentCents, frame.difficulty)
        barMaterial.setBaseColor(color)
        glowMaterial.setBaseColor(color)
        lockMaterial.setBaseColor(CURSOR_PERFECT_COLOR)
        if (!bar.enabled) bar.enabled = true
        if (!glow.enabled) glow.enabled = true
        val x = xFor(position)
        bar.components[TransformComponent::class.java]?.apply {
            setPosition(Vector3(x, 0.006f, -0.02f))
            setScaleVector(Vector3(CURSOR_SIZE_M, 0.005f, CURSOR_SIZE_M))
        }
        // 光晕呼吸:手不动的时候光标也是"活"的,对准目标音时呼吸变快
        val lockOn = frame.currentCents?.let { abs(it) <= frame.difficulty.perfectCents } == true
        val beat = if (lockOn) 9.5f else 5.5f
        val breath = 1f + 0.10f * sin(time * beat)
        glow.components[TransformComponent::class.java]?.apply {
            setPosition(Vector3(x, 0.007f, -0.02f))
            setScaleVector(Vector3(0.115f * breath, 0.001f, 0.115f * breath))
        }
        // 音准进完美窗口:脚下一圈小环锁住,给出"现在就是这一格"的反馈
        if (lockOn) {
            if (!lock.enabled) lock.enabled = true
            val ringBreath = 1f + 0.06f * sin(time * 11f)
            lock.components[TransformComponent::class.java]?.apply {
                setPosition(Vector3(x, 0.008f, -0.02f))
                val s = 0.022f * ringBreath
                setScaleVector(Vector3(s, 0.0025f, s))
            }
        } else if (lock.enabled) {
            lock.enabled = false
        }
    }

    private fun cursorColor(cents: Float?, difficulty: GameDifficulty): Color4 = when {
        cents == null -> CURSOR_IDLE_COLOR
        abs(cents) <= difficulty.perfectCents -> CURSOR_PERFECT_COLOR
        abs(cents) <= difficulty.goodCents -> CURSOR_WARN_COLOR
        else -> CURSOR_BAD_COLOR
    }

    /**
     * 刚判完一个音:按 tier 一次放出一整套反馈(游戏感 skill 的"一个事件一束反馈"):
     *  完美 = 大抖动 + 星形爆闪 + 双光环 + 台面波纹 + 动态点光 + 10 颗火花 + 扫光 + 分数数字;
     *  良好 = 中抖动 + 闪光 + 光环 + 波纹 + 点光 + 5 颗火花 + 数字;
     *  失误 = 轻微红/青脉冲 + 小光环 + 台面泛红 + 飘字,不抖、不喷火花。
     * 所有通道都只动视觉实体,不改判定、不冻结时间(VR 里不做 hit-stop,会晕也会断音频)。
     */
    private fun onHit(hit: GameLaneFrame.Hit, frame: GameLaneFrame) {
        val tier = when (hit.rating) {
            GameRating.PERFECT -> 1f
            GameRating.GOOD -> 0.6f
            else -> 0.12f
        }
        val juice = if (reduceJuice) 0.5f else 1f
        trauma = (trauma + (0.10f + 0.52f * tier) * juice).coerceAtMost(1f)
        pulse = maxOf(pulse, 0.35f + 0.65f * tier)
        gatePop = maxOf(gatePop, 0.35f + 0.65f * tier)
        when (hit.rating) {
            GameRating.PERFECT -> surfacePulse = maxOf(surfacePulse, 1f)
            GameRating.GOOD -> surfacePulse = maxOf(surfacePulse, 0.45f)
            else -> missPulse = maxOf(missPulse, 1f)
        }
        val height = GameDynamics.heightM(frame.requiredVolume ?: 0.5f)
        val x = xFor(hit.position)
        val color = when (hit.rating) {
            GameRating.PERFECT -> FEEDBACK_PERFECT_COLOR
            GameRating.GOOD -> FEEDBACK_GOOD_COLOR
            GameRating.MISS -> if (hit.missReason == MissReason.VOLUME) FEEDBACK_VOLUME_COLOR else FEEDBACK_MISS_COLOR
        }
        impacts.minByOrNull { it.age }?.trigger(x, height, color, tier, juice)
        // 飘字和数字都往跑道中间收一点:贴到最左/最右的音不要把字飘到面板或视野外面
        val textX = x.coerceIn(-widthM / 2f + 0.11f, widthM / 2f - 0.11f)
        feedbacks.firstOrNull { it.kind == FeedbackKind.of(hit) }?.trigger(textX, height)
        slashes.minByOrNull { it.age }?.trigger(x, color, tier, juice)
        // 命中点那盏动态点光:真的照亮周围的桌面/机箱,而不是只有叠加贴图在发亮
        hitLightPeak = HIT_LIGHT_PEAK * (0.55f + 0.45f * tier) * juice
        hitLightColor = mix(color, WHITE, 0.45f)
        hitLightLevel = maxOf(hitLightLevel, 0.65f)
        // 被敲中的那个音符块刷白撑大一下
        for (visual in notes) {
            if (visual.viewPosition >= 0f && abs(visual.viewPosition - hit.position) < 0.004f) {
                visual.flash = 1f
            }
        }
        if (hit.rating == GameRating.MISS) return
        val sparkCount = when (hit.rating) {
            GameRating.PERFECT -> 10
            else -> 5
        }
        triggerSparks(x, height, if (reduceJuice) sparkCount / 2 else sparkCount, hit.rating)
        if (hit.scoreGain > 0) {
            val scoreX = x.coerceIn(-widthM / 2f + 0.08f, widthM / 2f - 0.08f)
            scorePops.minByOrNull { it.age }?.trigger(hit.scoreGain, scoreX, height, color, hit.position)
        }
    }

    /** 连击里程碑(每 10 连):整条跑道扫光 + 中间一大团光 + 白绿点光。 */
    private fun triggerMilestone() {
        milestonePulse = 1f
        surfacePulse = maxOf(surfacePulse, 0.9f)
        triggerSweep()
        val x = 0f
        impacts.minByOrNull { it.age }?.trigger(x, 0.12f, MILESTONE_COLOR, 1.2f, if (reduceJuice) 0.5f else 1f)
        hitLightPeak = HIT_LIGHT_MILESTONE_PEAK * (if (reduceJuice) 0.5f else 1f)
        hitLightColor = mix(MILESTONE_COLOR, WHITE, 0.5f)
        hitLightLevel = 1f
        triggerSparks(x, 0.12f, if (reduceJuice) 6 else 14, GameRating.PERFECT, white = true)
        trauma = (trauma + 0.12f).coerceAtMost(1f)
    }

    private fun triggerSweep() {
        sweepAge = 0f
        sweep?.let { if (!it.enabled) it.enabled = true }
    }

    private fun triggerSparks(x: Float, height: Float, count: Int, rating: GameRating, white: Boolean = false) {
        if (sparks.isEmpty() || count <= 0) return
        repeat(count) { index ->
            sparks[sparkCursor % sparks.size].trigger(x, height, index, count, rating, white)
            sparkCursor++
        }
    }

    private fun updateImpacts(deltaSeconds: Float) {
        for (impact in impacts) impact.update(deltaSeconds)
    }

    private fun updateFeedbacks(deltaSeconds: Float) {
        for (feedback in feedbacks) feedback.update(deltaSeconds)
    }

    private fun updateSparks(deltaSeconds: Float) {
        for (spark in sparks) spark.update(deltaSeconds)
    }

    private fun updateScorePops(deltaSeconds: Float) {
        for (pop in scorePops) pop.update(deltaSeconds)
    }

    private fun updateSlashes(deltaSeconds: Float) {
        for (slash in slashes) slash.update(deltaSeconds)
    }

    /** 判定线闪光、台面脉冲、失误泛红、里程碑泛色都收在这里。 */
    private fun updateJudge(deltaSeconds: Float) {
        pulse = (pulse - deltaSeconds * 3.4f).coerceAtLeast(0f)
        surfacePulse = (surfacePulse - deltaSeconds * 2.8f).coerceAtLeast(0f)
        missPulse = (missPulse - deltaSeconds * 2.2f).coerceAtLeast(0f)
        milestonePulse = (milestonePulse - deltaSeconds * 1.6f).coerceAtLeast(0f)
        val juice = if (reduceJuice) 0.55f else 1f

        judgeMaterial?.let { material ->
            val boost = 1f + 0.85f * pulse * juice
            material.setBaseColor(
                Color4(
                    (JUDGE_COLOR.red * boost).coerceAtMost(1.8f),
                    (JUDGE_COLOR.green * boost).coerceAtMost(1.8f),
                    (JUDGE_COLOR.blue * boost).coerceAtMost(1.8f),
                    1f,
                ),
            )
        }
        judgeGlowMaterial?.setOpacity((0.35f + 0.55f * pulse * juice).coerceIn(0f, 1f))
        val judgeFlashAmount = (0.85f * pulse * pulse * juice).coerceIn(0f, 1f)
        judgeFlashMaterial?.setOpacity(judgeFlashAmount)
        judgeFlashMaterial?.setBaseColor(tint(JUDGE_COLOR, judgeFlashAmount))
        judgeFlash?.let {
            val show = judgeFlashAmount > 0.01f
            if (it.enabled != show) it.enabled = show
        }

        // 台面:完美→亮一下,失误→泛红,连击里程碑→泛青绿。这些瞬间只叠在渐变层上,不动底色。
        val gradientMaterial = surfaceGradientMaterial ?: return
        var color = WHITE
        if (missPulse > 0.01f) color = mix(color, Color4(1.0f, 0.32f, 0.28f, 1f), missPulse * 0.85f)
        if (milestonePulse > 0.01f) color = mix(color, MILESTONE_COLOR, milestonePulse * 0.7f)
        val boost = 1f + (0.95f * surfacePulse + 0.55f * milestonePulse) * juice
        gradientMaterial.setBaseColor(Color4(color.red * boost, color.green * boost, color.blue * boost, 1f))
    }

    /** 起跑/里程碑扫光:一道亮条从判定线扫到远端,再淡出。 */
    private fun updateSweep(deltaSeconds: Float) {
        val entity = sweep ?: return
        val material = sweepMaterial ?: return
        if (sweepAge >= SWEEP_LIFE_S) {
            if (entity.enabled) entity.enabled = false
            return
        }
        sweepAge = (sweepAge + deltaSeconds).coerceAtMost(SWEEP_LIFE_S)
        if (!entity.enabled) entity.enabled = true
        val t = sweepAge / SWEEP_LIFE_S
        val z = -RUNWAY_LENGTH_M * easeOutCubic(t)
        val alpha = (1f - t) * (1f - t) * (if (reduceJuice) 0.55f else 0.95f)
        material.setOpacity(alpha.coerceIn(0f, 1f))
        material.setBaseColor(tint(Color4(0.82f, 0.95f, 1f, 1f), alpha.coerceIn(0f, 1f)))
        entity.components[TransformComponent::class.java]?.apply {
            setPosition(Vector3(0f, 0.0035f, z))
            setScaleVector(Vector3(widthM * 1.02f, 0.001f, 0.075f))
        }
    }

    /** 场上的浮尘:缓慢上飘 + 横向摆动,循环出现;只在演奏/倒计时里显示。 */
    private fun updateMotes(playing: Boolean) {
        if (motes.isEmpty()) return
        for ((index, mote) in motes.withIndex()) {
            if (!playing) {
                if (mote.enabled) mote.enabled = false
                continue
            }
            if (!mote.enabled) mote.enabled = true
            val phase = index * 0.618f
            val up = (time * (0.020f + 0.008f * (index % 3)) + phase) % 1f
            val sway = sin(time * 0.55f + phase * 7f) * widthM * 0.42f
            val x = sway
            val y = 0.03f + up * 0.26f
            val z = -RUNWAY_LENGTH_M * ((index * 0.37f + 0.13f) % 1f)
            val size = 0.0016f + 0.0007f * ((index * 7) % 3)
            mote.components[TransformComponent::class.java]?.apply {
                setPosition(Vector3(x, y, z))
                setScaleVector(Vector3(size, size, size))
            }
        }
    }

    /**
     * 台面能量带:几条淡光带从远端匀速流向判定线,循环出现。
     * 跑道本身是静止的,这几条光带让它在待机时也一直"有速度",不然像一块黑板。
     */
    private fun updateEnergyFlows(playing: Boolean) {
        if (energyFlows.isEmpty()) return
        for ((index, flow) in energyFlows.withIndex()) {
            if (!playing) {
                if (flow.enabled) flow.enabled = false
                continue
            }
            if (!flow.enabled) flow.enabled = true
            val speed = 0.10f + 0.04f * index
            val t = (time * speed + index * 0.37f) % 1f
            val z = -RUNWAY_LENGTH_M * (1f - t)
            flow.components[TransformComponent::class.java]?.apply {
                setPosition(Vector3(0f, 0.0026f, z))
                setScaleVector(Vector3(widthM * 0.94f, 0.001f, 0.075f))
            }
        }
    }

    /** 判定区柔光:常亮一点底光,命中时跟着判定线一起亮;不在演奏里就收起来。 */
    private fun updateLandingGlow(playing: Boolean) {
        val entity = landingGlow ?: return
        val material = landingMaterial ?: return
        if (!playing) {
            if (entity.enabled) entity.enabled = false
            return
        }
        if (!entity.enabled) entity.enabled = true
        val juice = if (reduceJuice) 0.6f else 1f
        val amount = (0.34f + 0.60f * pulse) * juice
        material.setBaseColor(tint(JUDGE_COLOR, amount))
        entity.components[TransformComponent::class.java]?.apply {
            setPosition(Vector3(0f, 0.0018f, -0.085f))
            setScaleVector(Vector3(widthM * 1.04f, 0.001f, 0.17f))
        }
    }

    /** 命中点动态点光:按真实时间指数衰减,衰减完一定关掉(diff 0 时不占灯)。 */
    private fun updateHitLight(deltaSeconds: Float) {
        val entity = hitLight ?: return
        val component = hitLightComponent ?: return
        if (hitLightLevel <= 0.01f) {
            hitLightLevel = 0f
            if (entity.enabled) entity.enabled = false
            return
        }
        hitLightLevel = (hitLightLevel - deltaSeconds * HIT_LIGHT_DECAY_PER_S).coerceAtLeast(0f)
        if (hitLightLevel <= 0f) {
            if (entity.enabled) entity.enabled = false
            return
        }
        if (!entity.enabled) entity.enabled = true
        val level = hitLightLevel * hitLightLevel
        component.color = hitLightColor
        component.intensity = hitLightPeak * level
        component.attenuationRadius = HIT_LIGHT_RADIUS_M
    }

    /** 跑道抖动:trauma² × 两个不同频率的正弦叠加,衰减完一定回正(不晃相机)。 */
    private fun updateJolt(deltaSeconds: Float) {
        val root = joltRoot ?: return
        if (trauma <= 0f) {
            if (shakeTime != 0f) resetJolt()
            return
        }
        trauma = (trauma - SHAKE_DECAY_PER_S * deltaSeconds).coerceAtLeast(0f)
        shakeTime += deltaSeconds
        if (trauma <= 0f) {
            resetJolt()
            return
        }
        val amp = trauma * trauma
        val ox = shakeAxis(0.3f, shakeTime) * SHAKE_MAX_X_M * amp
        val oy = shakeAxis(1.7f, shakeTime) * SHAKE_MAX_Y_M * amp
        val oz = shakeAxis(4.1f, shakeTime) * SHAKE_MAX_Z_M * amp
        val roll = shakeAxis(2.9f, shakeTime) * SHAKE_MAX_ROLL_RAD * amp
        root.components[TransformComponent::class.java]?.apply {
            setPosition(Vector3(ox, oy, oz))
            setQuaternion(Quat(Vector3(0f, 0f, 1f), roll))
        }
    }

    private fun resetJolt() {
        trauma = 0f
        shakeTime = 0f
        joltRoot?.components[TransformComponent::class.java]?.apply {
            setPosition(Vector3.ZERO)
            setQuaternion(Quat())
        }
    }

    private fun shakeAxis(seed: Float, t: Float): Float =
        0.6f * sin(t * 11f + seed) + 0.4f * sin(t * 23f + seed * 2f)

    /** 一个音符块 + 光晕 + 光柱 + 前缘亮线。 */
    internal class NoteVisual(
        val bar: ModelEntity,
        val barMaterial: UnlitMaterial,
        val halo: ModelEntity,
        val haloMaterial: UnlitMaterial,
        val stem: ModelEntity,
        val tip: ModelEntity,
    ) {
        /** 这个视觉当前对应的跑道位置 0..1;用来在命中时找到被敲中的音符块。 */
        var viewPosition: Float = -1f

        /** 命中刷白 0..1,随时间衰减。 */
        var flash: Float = 0f

        fun hide() {
            if (bar.enabled) bar.enabled = false
            if (halo.enabled) halo.enabled = false
            if (stem.enabled) stem.enabled = false
            if (tip.enabled) tip.enabled = false
        }
    }

    /**
     * 一组打击特效:横向扩散环 + 台面波纹 + 星形爆闪 + 一片柔光。
     * 环和波纹在跑道面上摊开(像冲击波扫过桌面),星形爆闪竖着面向玩家(最"响"的那一下)。
     */
    internal class ImpactVisual(
        private val ring: ModelEntity,
        private val ringMaterial: UnlitMaterial,
        private val echo: ModelEntity,
        private val echoMaterial: UnlitMaterial,
        private val ripple: ModelEntity,
        private val rippleMaterial: UnlitMaterial,
        private val burst: ModelEntity,
        private val burstMaterial: UnlitMaterial,
        private val glow: ModelEntity,
        private val glowMaterial: UnlitMaterial,
    ) {
        var age = IMPACT_LIFE_S
            private set
        private var x = 0f
        private var height = 0f
        private var color = FEEDBACK_PERFECT_COLOR
        private var tier = 1f
        private var juice = 1f

        fun trigger(x: Float, height: Float, color: Color4, tier: Float, juice: Float) {
            this.x = x
            this.height = height
            this.color = color
            this.tier = tier
            this.juice = juice
            age = 0f
        }

        fun update(deltaSeconds: Float) {
            if (age >= IMPACT_LIFE_S) {
                hideEntities()
                return
            }
            age = (age + deltaSeconds).coerceAtMost(IMPACT_LIFE_S)

            // 扩散环:半透明的粗环在台面高度摊开
            val ringT = (age / 0.30f).coerceIn(0f, 1f)
            val ringGrow = easeOutCubic(ringT)
            val ringFade = (1f - ringT) * (1f - ringT) * juice * 1.35f
            if (ringT < 1f) {
                ring.enabled = true
                ringMaterial.setBaseColor(tint(color, ringFade.coerceAtMost(1.6f)))
                val ringScale = 0.012f + (0.050f + 0.052f * tier) * ringGrow
                ring.components[TransformComponent::class.java]?.apply {
                    setPosition(Vector3(x, height + 0.004f, -0.008f))
                    setScaleVector(Vector3(ringScale, 0.002f, ringScale))
                }
            } else if (ring.enabled) {
                ring.enabled = false
            }

            // 回声环:比主环晚 80ms、更细更快,两圈先后炸开
            val echoT = ((age - 0.08f) / 0.24f).coerceIn(0f, 1f)
            val echoFade = if (age < 0.08f) 0f else (1f - echoT).let { it * it * it } * juice * 0.9f
            if (echoFade > 0.01f) {
                echo.enabled = true
                echoMaterial.setBaseColor(tint(WHITE, echoFade))
                val echoScale = 0.018f + (0.072f + 0.060f * tier) * easeOutCubic(echoT)
                echo.components[TransformComponent::class.java]?.apply {
                    setPosition(Vector3(x, height + 0.005f, -0.008f))
                    setScaleVector(Vector3(echoScale, 0.0015f, echoScale))
                }
            } else if (echo.enabled) {
                echo.enabled = false
            }

            // 台面波纹:贴着跑道面的一圈光,比环慢、比环大
            val rippleT = (age / IMPACT_RIPPLE_LIFE_S).coerceIn(0f, 1f)
            val rippleFade = (1f - rippleT).let { it * it } * 0.85f * juice
            if (rippleT < 1f) {
                ripple.enabled = true
                rippleMaterial.setOpacity(rippleFade.coerceIn(0f, 1f))
                // ADD 混合下 opacity 不一定参与,底色自己乘一遍衰减,任何设备上都能淡出
                rippleMaterial.setBaseColor(tint(color, rippleFade))
                val rippleScale = 0.05f + (0.12f + 0.08f * tier) * easeOutCubic(rippleT)
                ripple.components[TransformComponent::class.java]?.apply {
                    // 中心放在判定线往后 12cm:波纹最外圈也留在台面上,不会飘到桌子外面
                    setPosition(Vector3(x, 0.0035f, -0.120f))
                    setScaleVector(Vector3(rippleScale, 0.001f, rippleScale))
                }
            } else if (ripple.enabled) {
                ripple.enabled = false
            }

            // 星形爆闪:竖着面向玩家,扩张最快、消失也最快
            val burstT = (age / IMPACT_BURST_LIFE_S).coerceIn(0f, 1f)
            val burstFade = (1f - burstT).let { it * it } * juice
            if (burstT < 1f) {
                burst.enabled = true
                val burstAmount = (burstFade * (0.65f + 0.35f * tier)).coerceIn(0f, 1f)
                burstMaterial.setOpacity(burstAmount)
                burstMaterial.setBaseColor(tint(mix(color, WHITE, 0.45f), burstAmount))
                val burstScale = 0.055f + (0.12f + 0.16f * tier) * easeOutCubic(burstT)
                burst.components[TransformComponent::class.java]?.apply {
                    setPosition(Vector3(x, height + 0.010f, -0.012f))
                    setScaleVector(Vector3(burstScale, burstScale, 0.001f))
                }
            } else if (burst.enabled) {
                burst.enabled = false
            }

            // 柔光:留在判定线上的一团残留光,把头几帧的亮度"烘"一下
            val glowT = (age / IMPACT_FLASH_LIFE_S).coerceIn(0f, 1f)
            val glowFade = (1f - glowT).let { it * it } * 0.75f * juice
            if (glowT < 1f) {
                glow.enabled = true
                glowMaterial.setOpacity(glowFade.coerceIn(0f, 1f))
                glowMaterial.setBaseColor(tint(color, glowFade))
                val glowScale = 0.07f + (0.10f + 0.06f * tier) * easeOutCubic(glowT)
                glow.components[TransformComponent::class.java]?.apply {
                    // 这团光贴着判定线放而不是贴着音符块:打击是"落在线上"而不是"飘在半空"
                    setPosition(Vector3(x, 0.0065f, -0.010f))
                    setScaleVector(Vector3(glowScale, 0.001f, glowScale))
                }
            } else if (glow.enabled) {
                glow.enabled = false
            }
        }

        private fun hideEntities() {
            if (ring.enabled) ring.enabled = false
            if (echo.enabled) echo.enabled = false
            if (ripple.enabled) ripple.enabled = false
            if (burst.enabled) burst.enabled = false
            if (glow.enabled) glow.enabled = false
        }

        fun hide() {
            age = IMPACT_LIFE_S
            hideEntities()
        }
    }

    /** 一段飘字:命中后从判定线上方升起、边升边淡出。 */
    internal class FeedbackVisual(
        val kind: FeedbackKind,
        private val quad: ModelEntity,
        private val material: UnlitMaterial,
        private val aspect: Float,
    ) {
        private var age = FEEDBACK_LIFE_S
        private var startY = 0f
        private var x = 0f

        fun trigger(x: Float, height: Float) {
            this.x = x
            // 只借一小部分音符高度:飘字要贴着判定线出现,不能跟着高音量块飘到眼睛高度
            startY = RUNWAY_JUDGE_Y_M + height * 0.30f + 0.075f
            age = 0f
            quad.enabled = true
            material.setOpacity(1f)
            quad.components[TransformComponent::class.java]?.apply {
                setPosition(Vector3(x, startY, RUNWAY_JUDGE_Z_M + 0.06f))
                setScaleVector(Vector3(FEEDBACK_HEIGHT_M * aspect, FEEDBACK_HEIGHT_M, 0.001f))
            }
        }

        fun update(deltaSeconds: Float) {
            if (!quad.enabled) return
            if (age >= FEEDBACK_LIFE_S) {
                quad.enabled = false
                return
            }
            age = (age + deltaSeconds).coerceAtMost(FEEDBACK_LIFE_S)
            val t = age / FEEDBACK_LIFE_S
            val rise = FEEDBACK_RISE_M * easeOutCubic(t)
            // ease-out-back:先弹过 1 再落回,读起来是"啪"地一下出现;末尾再稍微缩一点,像飞走
            val pop = 1f + 0.34f * (1f - easeOutBack((t / 0.16f).coerceIn(0f, 1f)))
            val shrink = 1f - 0.12f * t * t
            val alpha = when {
                t < 0.58f -> 1f
                else -> (1f - (t - 0.58f) / 0.42f).coerceIn(0f, 1f)
            }
            material.setOpacity(alpha)
            val scale = pop * shrink
            quad.components[TransformComponent::class.java]?.apply {
                setPosition(Vector3(x, startY + rise, RUNWAY_JUDGE_Z_M + 0.06f))
                setScaleVector(
                    Vector3(FEEDBACK_HEIGHT_M * aspect * scale, FEEDBACK_HEIGHT_M * scale, 0.001f),
                )
            }
        }

        fun hide() {
            age = FEEDBACK_LIFE_S
            if (quad.enabled) quad.enabled = false
        }
    }

    /** 判定线横扫:命中瞬间判定线上向两侧扫出的一道软边亮光。 */
    internal class SlashVisual(
        private val left: ModelEntity,
        private val right: ModelEntity,
        private val material: UnlitMaterial,
    ) {
        var age = SLASH_LIFE_S
            private set
        private var x = 0f
        private var tier = 1f
        private var juice = 1f
        private var color = FEEDBACK_PERFECT_COLOR

        fun trigger(x: Float, color: Color4, tier: Float, juice: Float) {
            this.x = x
            this.tier = tier
            this.juice = juice
            this.color = color
            age = 0f
        }

        fun update(deltaSeconds: Float) {
            if (age >= SLASH_LIFE_S) {
                hideEntities()
                return
            }
            age = (age + deltaSeconds).coerceAtMost(SLASH_LIFE_S)
            val t = age / SLASH_LIFE_S
            val grow = easeOutCubic(t)
            val fade = (1f - t).let { it * it } * juice * 0.9f
            material.setOpacity(fade.coerceIn(0f, 1f))
            material.setBaseColor(tint(color, fade.coerceIn(0f, 1f)))
            val length = (0.03f + (0.13f + 0.10f * tier) * grow)
            val drift = (0.02f + 0.08f * grow)
            left.enabled = true
            right.enabled = true
            left.components[TransformComponent::class.java]?.apply {
                setPosition(Vector3(x - drift, 0.0085f, -0.012f))
                setScaleVector(Vector3(length, 0.002f, 0.022f))
            }
            right.components[TransformComponent::class.java]?.apply {
                setPosition(Vector3(x + drift, 0.0085f, -0.012f))
                setScaleVector(Vector3(length, 0.002f, 0.022f))
            }
        }

        private fun hideEntities() {
            if (left.enabled) left.enabled = false
            if (right.enabled) right.enabled = false
        }

        fun hide() {
            age = SLASH_LIFE_S
            hideEntities()
        }
    }

    /** 一颗火花:命中点向四周喷出的发光小点,受一点重力,缩小到消失。 */
    internal class SparkVisual(private val spark: ModelEntity, private val material: UnlitMaterial) {
        var age = SPARK_LIFE_S
            private set
        private var startX = 0f
        private var startY = 0f
        private var vx = 0f
        private var vy = 0f
        private var vz = 0f
        private var life = SPARK_LIFE_S

        fun trigger(x: Float, height: Float, index: Int, count: Int, rating: GameRating, white: Boolean) {
            age = 0f
            startX = x
            startY = height + 0.012f
            val angle = (index.toFloat() / count.coerceAtLeast(1)) * 2f * PI.toFloat() +
                (index * 0.37f)
            // 固定的小伪随机:每颗火花速度和方向略不同,但不用每帧 random
            val speed = 0.20f + 0.13f * ((index * 37) % 5) / 4f
            vx = cos(angle) * speed
            vy = 0.34f + 0.22f * ((index * 53) % 7) / 6f
            vz = sin(angle) * 0.10f
            life = 0.28f + 0.10f * ((index * 29) % 4) / 3f
            material.setBaseColor(if (white || rating == GameRating.PERFECT) SPARK_COLOR else SPARK_WHITE_COLOR)
            material.setOpacity(1f)
            spark.enabled = true
        }

        fun update(deltaSeconds: Float) {
            if (age >= life) {
                if (spark.enabled) spark.enabled = false
                return
            }
            age = (age + deltaSeconds).coerceAtMost(life)
            val t = age / life
            val x = startX + vx * age
            val y = startY + vy * age - 0.75f * age * age
            val z = -0.010f + vz * age
            val size = SPARK_BASE_SIZE_M * (1f - t).let { it * it + 0.15f }
            spark.components[TransformComponent::class.java]?.apply {
                setPosition(Vector3(x, y, z))
                setScaleVector(Vector3(size, size, size))
            }
        }

        fun hide() {
            age = life
            if (spark.enabled) spark.enabled = false
        }
    }

    /**
     * 分数数字飘字:把 "+分数" 拆成一个个字形贴图方块,命中时从判定线上方升起、淡出。
     * 字形贴图在搭场景时一次性生成(0-9 和 +),运行时只换材质上的贴图,不新建贴图。
     */
    internal class ScorePopVisual(
        private val quads: List<ModelEntity>,
        private val materials: List<UnlitMaterial>,
        private val glyphs: Map<Char, RunwayTextures.TextTexture>,
        private val glow: ModelEntity,
        private val glowMaterial: UnlitMaterial,
    ) {
        var age = SCORE_POP_LIFE_S
            private set
        private var startX = 0f
        private var startY = 0f
        private var startZ = 0f
        private var glyphCount = 0
        private var glowTint = FEEDBACK_PERFECT_COLOR
        private val offsets = FloatArray(quads.size)
        private val widths = FloatArray(quads.size)

        fun trigger(value: Int, x: Float, height: Float, tint: Color4, seed: Float) {
            val text = "+" + value
            val show = text.takeLast(quads.size)
            if (show.isEmpty()) return
            var total = 0f
            for (i in show.indices) {
                val aspect = glyphs[show[i]]?.aspect ?: 0.6f
                widths[i] = SCORE_GLYPH_HEIGHT_M * aspect
                total += widths[i]
            }
            glyphCount = show.length
            // 让叠在一起的连击数字往两边错开一点,不然会糊成一团
            val drift = ((seed * 37f) % 1f - 0.5f) * 0.030f
            startX = x + drift
            // 分数数字压得更低一点:它和"完美/良好"的飘字同时出现,不能叠在一起
            startY = RUNWAY_JUDGE_Y_M + height * 0.12f + 0.012f
            startZ = RUNWAY_JUDGE_Z_M + 0.07f
            var cursor = -total / 2f
            for (i in 0 until glyphCount) {
                val texture = glyphs[show[i]] ?: continue
                offsets[i] = cursor + widths[i] / 2f
                cursor += widths[i]
                val material = materials[i]
                val quad = quads[i]
                material.setBaseColor(tint)
                material.setBaseColorTexture(texture.texture)
                material.setOpacity(1f)
                quad.enabled = true
                quad.components[TransformComponent::class.java]?.apply {
                    setPosition(Vector3(startX + offsets[i], startY, startZ))
                    setScaleVector(Vector3(widths[i], SCORE_GLYPH_HEIGHT_M, 0.001f))
                }
            }
            for (i in glyphCount until quads.size) quads[i].enabled = false
            // 数字背后垫一片同色柔光,让 "+120" 从跑道上"跳"出来
            glow.enabled = true
            glowTint = tint
            glowMaterial.setBaseColor(tint)
            glowMaterial.setOpacity(0.55f)
            glow.components[TransformComponent::class.java]?.apply {
                setPosition(Vector3(startX, startY + SCORE_GLYPH_HEIGHT_M * 0.5f, startZ - 0.002f))
                setScaleVector(Vector3(total * 1.5f + 0.03f, 0.045f, 0.001f))
            }
            age = 0f
        }

        fun update(deltaSeconds: Float) {
            if (glyphCount == 0) return
            if (age >= SCORE_POP_LIFE_S) {
                hide()
                return
            }
            age = (age + deltaSeconds).coerceAtMost(SCORE_POP_LIFE_S)
            val t = age / SCORE_POP_LIFE_S
            val rise = 0.12f * easeOutCubic(t)
            val pop = 1f + 0.30f * (1f - easeOutBack((t / 0.16f).coerceIn(0f, 1f)))
            val alpha = if (t < 0.48f) 1f else (1f - (t - 0.48f) / 0.52f).coerceIn(0f, 1f)
            for (i in 0 until glyphCount) {
                materials[i].setOpacity(alpha)
                quads[i].components[TransformComponent::class.java]?.apply {
                    setPosition(Vector3(startX + offsets[i], startY + rise, startZ))
                    setScaleVector(
                        Vector3(widths[i] * pop, SCORE_GLYPH_HEIGHT_M * pop, 0.001f),
                    )
                }
            }
            glowMaterial.setOpacity((alpha * 0.55f).coerceIn(0f, 1f))
            glowMaterial.setBaseColor(tint(glowTint, alpha * 0.55f))
            glow.components[TransformComponent::class.java]?.setPosition(
                Vector3(startX, startY + rise + SCORE_GLYPH_HEIGHT_M * 0.5f, startZ - 0.002f),
            )
        }

        fun hide() {
            age = SCORE_POP_LIFE_S
            glyphCount = 0
            for (quad in quads) if (quad.enabled) quad.enabled = false
            if (glow.enabled) glow.enabled = false
        }
    }
}

/** ease-out cubic:0→1 先快后慢,用来做"打出去"的扩张/上升。 */
private fun easeOutCubic(t: Float): Float {
    val m = 1f - t.coerceIn(0f, 1f)
    return 1f - m * m * m
}

/** ease-out back:会冲过 1 再回落,用来做"啪"地一下的弹出。 */
private fun easeOutBack(t: Float): Float {
    val k = t.coerceIn(0f, 1f)
    val c1 = 1.70158f
    val c3 = c1 + 1f
    val m = k - 1f
    return 1f + c3 * m * m * m + c1 * m * m
}

/** 两个颜色按 t(0..1)混一下;超过 1 的 t 外推,方便把颜色压亮。 */
private fun mix(a: Color4, b: Color4, t: Float): Color4 {
    return Color4(
        mix(a.red, b.red, t),
        mix(a.green, b.green, t),
        mix(a.blue, b.blue, t),
        mix(a.alpha, b.alpha, t),
    )
}

/** 标量插值,给颜色通道和亮度用。 */
private fun mix(a: Float, b: Float, t: Float): Float = a + (b - a) * t

/**
 * 按亮度缩放颜色。ADD 混合的材质里 opacity 不一定参与运算,
 * 所以发光类特效统一把"淡出"乘进底色,换到哪台设备上都不会一直亮着。
 */
private fun tint(color: Color4, amount: Float): Color4 = Color4(
    color.red * amount,
    color.green * amount,
    color.blue * amount,
    color.alpha,
)

/**
 * 搭 3D 斜音符跑道:判定线 + 半透明跑道面 + 发光导轨 + 八度参考线 + 音符实体池 +
 * 音量面 + 目标闸门 + 手部光标 + 打击特效池 + 飘字 + 浮尘 + 命中点动态光。
 *
 * 宽度按演奏区域([ThereminLayout.playAreaHalfWidth])来,每帧由 [GameRunway.update] 跟着乐器加宽重新摆。
 * 全部复用场景的单位网格,只新建材质和贴图;跑道挂在琴的 root 下面,抓桌挪动桌子时会一起走。
 */
suspend fun buildGameRunway(refs: ThereminSceneRefs): GameRunway? {
    val root: Entity = refs.root ?: return null
    val meshes: UnitMeshes = refs.unitMeshes ?: return null

    val textures = RunwayTextureSet(
        lane = RunwayTextures.laneSurface(),
        sheet = RunwayTextures.volumeSheet(),
        glow = RunwayTextures.radialGlow(),
        softBar = RunwayTextures.softBar(),
        burst = RunwayTextures.burstGlow(),
        ripple = RunwayTextures.rippleRing(),
        noteBar = RunwayTextures.noteBar(),
    )

    val runway = GameRunway()
    val widthM = ThereminLayout.playAreaHalfWidth(refs.stretch) * 2f
    // 中间夹一层"抖动父节点":命中时只动它,跑道、音符、粒子一起轻轻抖,
    // 相机和乐器都不动(VR 里晃相机最容易晕)。
    val joltRoot = Entity()
    root.addChild(joltRoot)
    val laneRoot = Entity()
    laneRoot.components[TransformComponent::class.java]?.apply {
        setPosition(Vector3(0f, RUNWAY_JUDGE_Y_M, RUNWAY_JUDGE_Z_M))
        // 局部 +Z = 朝演奏者、向上抬;局部 +X 仍是世界 +X(左低右高)
        setQuaternion(Quat(Vector3(1f, 0f, 0f), (RUNWAY_TILT_DEGREES * PI.toFloat()) / 180f))
    }
    joltRoot.addChild(laneRoot)

    // 跑道面:深色玻璃底 + 一层纵向渐变的光 + 细横线;远端融进背景,判定线这一端更亮
    val surfaceMaterial = UnlitMaterial.create(BlendingMode.TRANSPARENT).apply {
        setBaseColor(SURFACE_COLOR)
        setOpacity(0.82f)
        setDepthWrite(false)
        setCullingMode(MaterialCullingMode.BACK)
    }
    val surface = part(
        laneRoot, meshes.box, surfaceMaterial,
        Vector3(0f, -0.002f, -RUNWAY_LENGTH_M / 2f),
        Vector3(widthM, 0.004f, RUNWAY_LENGTH_M),
    )
    val gradientMaterial = UnlitMaterial.create(BlendingMode.TRANSPARENT).apply {
        setBaseColor(WHITE)
        setBaseColorTexture(textures.lane)
        setDepthWrite(false)
        setCullingMode(MaterialCullingMode.BACK)
    }
    val gradient = part(
        laneRoot, meshes.box, gradientMaterial,
        Vector3(0f, 0.0004f, -RUNWAY_LENGTH_M / 2f),
        Vector3(widthM, 0.0006f, RUNWAY_LENGTH_M),
    )

    // 导轨外侧的柔光,让亮条有一点"溢出来"的光晕
    val railGlowMaterial = UnlitMaterial.create(BlendingMode.ADD).apply {
        setBaseColor(RAIL_GLOW_COLOR)
        setBaseColorTexture(textures.softBar)
        setDepthWrite(false)
        setCullingMode(MaterialCullingMode.BACK)
    }
    val railGlowLeft = part(
        laneRoot, meshes.box, railGlowMaterial,
        Vector3(-widthM / 2f + 0.003f, 0.0012f, -RUNWAY_LENGTH_M / 2f),
        Vector3(0.030f, 0.003f, RUNWAY_LENGTH_M),
    )
    val railGlowRight = part(
        laneRoot, meshes.box, railGlowMaterial,
        Vector3(widthM / 2f - 0.003f, 0.0012f, -RUNWAY_LENGTH_M / 2f),
        Vector3(0.030f, 0.003f, RUNWAY_LENGTH_M),
    )

    // 两侧导轨:叠加发光的暖铜色
    val railMaterial = additive(RAIL_COLOR)
    val railLeft = part(
        laneRoot, meshes.box, railMaterial,
        Vector3(-widthM / 2f + 0.003f, 0.0015f, -RUNWAY_LENGTH_M / 2f),
        Vector3(0.006f, 0.006f, RUNWAY_LENGTH_M),
    )
    val railRight = part(
        laneRoot, meshes.box, railMaterial,
        Vector3(widthM / 2f - 0.003f, 0.0015f, -RUNWAY_LENGTH_M / 2f),
        Vector3(0.006f, 0.006f, RUNWAY_LENGTH_M),
    )
    // 演奏者这一端的封边:淡蓝,提示"最远端的音从这里冒出来"
    val farMaterial = additive(FAR_COLOR)
    val farBar = part(
        laneRoot, meshes.box, farMaterial,
        Vector3(0f, 0.002f, -RUNWAY_LENGTH_M),
        Vector3(widthM, 0.006f, 0.007f),
    )

    // 判定线:贴着琴沿的亮黄铜条 + 一片柔光 + 一层只在下劈时出现的横扫光
    val judgeMaterial = additive(JUDGE_COLOR)
    val judgeBar = part(
        laneRoot, meshes.box, judgeMaterial,
        Vector3(0f, 0.006f, -0.004f),
        Vector3(widthM + 0.02f, 0.008f, 0.014f),
    )
    val judgeGlowMaterial = UnlitMaterial.create(BlendingMode.TRANSPARENT).apply {
        setBaseColor(JUDGE_COLOR)
        setBaseColorTexture(textures.glow)
        setOpacity(0.42f)
        setDepthWrite(false)
        setCullingMode(MaterialCullingMode.BACK)
    }
    val judgeGlow = part(
        laneRoot, meshes.box, judgeGlowMaterial,
        Vector3(0f, 0.007f, -0.012f),
        Vector3(widthM * 1.08f, 0.001f, 0.085f),
    )
    val judgeFlashMaterial = UnlitMaterial.create(BlendingMode.ADD).apply {
        setBaseColor(JUDGE_COLOR)
        setBaseColorTexture(textures.softBar)
        setOpacity(0f)
        setDepthWrite(false)
        setCullingMode(MaterialCullingMode.BACK)
    }
    val judgeFlash = part(
        laneRoot, meshes.box, judgeFlashMaterial,
        Vector3(0f, 0.009f, -0.012f),
        Vector3(widthM * 1.06f, 0.001f, 0.06f),
        visible = false,
    )

    // 起跑 / 里程碑扫光:一条亮带沿着跑道扫过去
    val sweepMaterial = UnlitMaterial.create(BlendingMode.ADD).apply {
        setBaseColor(Color4(0.82f, 0.95f, 1f, 1f))
        setBaseColorTexture(textures.softBar)
        setOpacity(0f)
        setDepthWrite(false)
        setCullingMode(MaterialCullingMode.BACK)
    }
    val sweep = part(
        laneRoot, meshes.box, sweepMaterial,
        Vector3(0f, 0.0035f, 0f),
        Vector3(widthM, 0.001f, 0.075f),
        visible = false,
    )

    // 判定区柔光:判定线前面一小块一直是亮的,玩家一眼知道"打这里"
    val landingMaterial = UnlitMaterial.create(BlendingMode.ADD).apply {
        setBaseColor(tint(JUDGE_COLOR, 0.30f))
        setBaseColorTexture(textures.softBar)
        setDepthWrite(false)
        setCullingMode(MaterialCullingMode.BACK)
    }
    val landingGlow = part(
        laneRoot, meshes.box, landingMaterial,
        Vector3(0f, 0.0018f, -0.085f),
        Vector3(widthM * 1.04f, 0.001f, 0.17f),
        visible = false,
    )

    // 八度参考线:暗一点的分隔,落在跑道面上
    val gridMaterial = UnlitMaterial.create(BlendingMode.TRANSPARENT).apply {
        setBaseColor(GRID_COLOR)
        setOpacity(0.35f)
        setDepthWrite(false)
        setCullingMode(MaterialCullingMode.BACK)
    }
    repeat(GRID_LINES) {
        val line = part(
            laneRoot, meshes.box, gridMaterial,
            Vector3(0f, 0.0015f, -RUNWAY_LENGTH_M / 2f),
            Vector3(0.0032f, 0.002f, RUNWAY_LENGTH_M),
            visible = false,
        )
        runway.addGridLine(line)
    }

    // 音量面:从跑道面升起的一层薄光;两条镶边 + 远端镶边标出它的高度
    val sheetMaterial = UnlitMaterial.create(BlendingMode.TRANSPARENT).apply {
        setBaseColor(SHEET_COLOR)
        setBaseColorTexture(textures.sheet)
        setOpacity(0.7f)
        setDepthWrite(false)
        setCullingMode(MaterialCullingMode.BACK)
    }
    val sheet = part(
        laneRoot, meshes.box, sheetMaterial,
        Vector3(0f, 0f, -RUNWAY_LENGTH_M / 2f),
        Vector3(widthM, VOLUME_SHEET_THICKNESS_M, RUNWAY_LENGTH_M),
        visible = false,
    )
    val rimMaterial = additive(SHEET_RIM_COLOR)
    val sideRimMaterial = additive(SHEET_RIM_COLOR)
    val rimLeft = part(
        laneRoot, meshes.box, rimMaterial,
        Vector3(-widthM / 2f + 0.0025f, 0f, -RUNWAY_LENGTH_M / 2f),
        Vector3(0.004f, 0.004f, RUNWAY_LENGTH_M),
        visible = false,
    )
    val rimRight = part(
        laneRoot, meshes.box, sideRimMaterial,
        Vector3(widthM / 2f - 0.0025f, 0f, -RUNWAY_LENGTH_M / 2f),
        Vector3(0.004f, 0.004f, RUNWAY_LENGTH_M),
        visible = false,
    )
    val rimFar = part(
        laneRoot, meshes.box, rimMaterial,
        Vector3(0f, 0f, -RUNWAY_LENGTH_M),
        Vector3(widthM, 0.004f, 0.005f),
        visible = false,
    )
    val rimNear = part(
        laneRoot, meshes.box, rimMaterial,
        Vector3(0f, 0f, 0f),
        Vector3(widthM, 0.004f, 0.005f),
        visible = false,
    )

    // 音符池:每块自带材质(按音级换色),外加一条柔边光晕和一根高度光柱
    repeat(NOTE_POOL) {
        val barMaterial = UnlitMaterial.create().apply {
            setBaseColor(PITCH_CLASS_COLORS[0])
            setBaseColorTexture(textures.noteBar)
        }
        val bar = part(
            laneRoot, meshes.box, barMaterial,
            Vector3.ZERO, Vector3(0.03f, BAR_THICKNESS_M, BAR_MIN_LENGTH_M),
            visible = false,
        )
        val haloMaterial = additive(
            Color4(
                PITCH_CLASS_COLORS[0].red * 0.34f,
                PITCH_CLASS_COLORS[0].green * 0.34f,
                PITCH_CLASS_COLORS[0].blue * 0.34f,
                1f,
            ),
        ).apply { setBaseColorTexture(textures.softBar) }
        val halo = part(
            laneRoot, meshes.box, haloMaterial,
            Vector3.ZERO, Vector3(0.06f, 0.0008f, BAR_MIN_LENGTH_M),
            visible = false,
        )
        val stem = part(
            laneRoot, meshes.box, additive(STEM_COLOR),
            Vector3.ZERO, Vector3(STEM_WIDTH_M, 0.01f, STEM_WIDTH_M),
            visible = false,
        )
        val tip = part(
            laneRoot, meshes.box, additive(TIP_COLOR),
            Vector3.ZERO, Vector3(0.03f, BAR_THICKNESS_M * 1.6f, 0.006f),
            visible = false,
        )
        runway.addNote(GameRunway.NoteVisual(bar, barMaterial, halo, haloMaterial, stem, tip))
    }

    // 目标闸门:判定线上一根光柱 + 顶部一个环,标出"音符块要多高"
    val gateMaterial = additive(JUDGE_COLOR)
    val gateBar = part(
        laneRoot, meshes.box, gateMaterial,
        Vector3.ZERO, Vector3(0.005f, 0.05f, 0.005f),
        visible = false,
    )
    val gateRingMaterial = additive(JUDGE_COLOR)
    val gateRing = part(
        laneRoot, meshes.torus, gateRingMaterial,
        Vector3.ZERO, Vector3(GATE_RING_SCALE, GATE_RING_SCALE, GATE_RING_SCALE),
        visible = false,
    )

    // 手部光标:贴地的小方块 + 呼吸的光晕 + 音准进完美窗口时的一圈锁定环
    val cursorMaterial = additive(CURSOR_IDLE_COLOR)
    val cursorBar = part(
        laneRoot, meshes.box, cursorMaterial,
        Vector3.ZERO, Vector3(CURSOR_SIZE_M, 0.005f, CURSOR_SIZE_M),
        visible = false,
    )
    val cursorGlowMaterial = UnlitMaterial.create(BlendingMode.TRANSPARENT).apply {
        setBaseColor(CURSOR_IDLE_COLOR)
        setBaseColorTexture(textures.glow)
        setOpacity(0.55f)
        setDepthWrite(false)
        setCullingMode(MaterialCullingMode.BACK)
    }
    val cursorGlow = part(
        laneRoot, meshes.box, cursorGlowMaterial,
        Vector3.ZERO, Vector3(0.11f, 0.001f, 0.11f),
        visible = false,
    )
    val cursorLockMaterial = additive(CURSOR_PERFECT_COLOR)
    val cursorLock = part(
        laneRoot, meshes.torus, cursorLockMaterial,
        Vector3.ZERO, Vector3(0.022f, 0.0025f, 0.022f),
        visible = false,
    )

    // 打击特效:扩散环 + 台面波纹 + 星形爆闪 + 柔光
    repeat(IMPACT_POOL) {
        val ringMaterial = additive(FEEDBACK_PERFECT_COLOR)
        val ring = part(
            laneRoot, meshes.torus, ringMaterial,
            Vector3.ZERO, Vector3(0.02f, 0.002f, 0.02f),
            visible = false,
        )
        val echoMaterial = additive(WHITE)
        val echo = part(
            laneRoot, meshes.torus, echoMaterial,
            Vector3.ZERO, Vector3(0.02f, 0.0015f, 0.02f),
            visible = false,
        )
        val rippleMaterial = UnlitMaterial.create(BlendingMode.ADD).apply {
            setBaseColor(FEEDBACK_PERFECT_COLOR)
            setBaseColorTexture(textures.ripple)
            setDepthWrite(false)
            setCullingMode(MaterialCullingMode.BACK)
        }
        val ripple = part(
            laneRoot, meshes.box, rippleMaterial,
            Vector3.ZERO, Vector3(0.10f, 0.001f, 0.10f),
            visible = false,
        )
        val burstMaterial = UnlitMaterial.create(BlendingMode.ADD).apply {
            setBaseColor(FEEDBACK_PERFECT_COLOR)
            setBaseColorTexture(textures.burst)
            setDepthWrite(false)
            setCullingMode(MaterialCullingMode.BACK)
        }
        val burst = part(
            laneRoot, meshes.box, burstMaterial,
            Vector3.ZERO, Vector3(0.10f, 0.10f, 0.001f),
            visible = false,
        )
        val flashMaterial = UnlitMaterial.create(BlendingMode.ADD).apply {
            setBaseColor(FEEDBACK_PERFECT_COLOR)
            setBaseColorTexture(textures.glow)
            setDepthWrite(false)
            setCullingMode(MaterialCullingMode.BACK)
        }
        val flash = part(
            laneRoot, meshes.box, flashMaterial,
            Vector3.ZERO, Vector3(0.08f, 0.001f, 0.08f),
            visible = false,
        )
        runway.addImpact(
            GameRunway.ImpactVisual(
                ring, ringMaterial, echo, echoMaterial, ripple, rippleMaterial, burst, burstMaterial, flash, flashMaterial,
            ),
        )
    }

    // 判定线横扫光:命中时从判定线上向两侧扫出的软边亮条
    repeat(SLASH_POOL) {
        val slashMaterial = UnlitMaterial.create(BlendingMode.ADD).apply {
            setBaseColor(FEEDBACK_PERFECT_COLOR)
            setBaseColorTexture(textures.softBar)
            setOpacity(0f)
            setDepthWrite(false)
            setCullingMode(MaterialCullingMode.BACK)
        }
        val left = part(
            laneRoot, meshes.box, slashMaterial,
            Vector3.ZERO, Vector3(0.05f, 0.002f, 0.022f),
            visible = false,
        )
        val right = part(
            laneRoot, meshes.box, slashMaterial,
            Vector3.ZERO, Vector3(0.05f, 0.002f, 0.022f),
            visible = false,
        )
        runway.addSlash(GameRunway.SlashVisual(left, right, slashMaterial))
    }

    // 飘字:挂在琴的 root 下、面向演奏者(+Z),不跟着跑道倾斜
    for (kind in FeedbackKind.entries) {
        val text = RunwayTextures.feedback(kind.text)
        val material = UnlitMaterial.create(BlendingMode.TRANSPARENT).apply {
            setBaseColor(kind.tint)
            setBaseColorTexture(text.texture)
            setOpacity(1f)
            setDepthWrite(false)
            setCullingMode(MaterialCullingMode.BACK)
        }
        val quad = part(
            root, meshes.box, material,
            Vector3(0f, RUNWAY_JUDGE_Y_M + 0.1f, RUNWAY_JUDGE_Z_M + 0.05f),
            Vector3(FEEDBACK_HEIGHT_M * text.aspect, FEEDBACK_HEIGHT_M, 0.001f),
            visible = false,
        )
        runway.addFeedback(GameRunway.FeedbackVisual(kind, quad, material, text.aspect))
    }

    // 火花池:命中时从判定线喷出的发光小点(用球体,从任何角度都是圆的)
    repeat(SPARK_POOL) {
        val sparkMaterial = UnlitMaterial.create(BlendingMode.ADD).apply {
            setBaseColor(SPARK_COLOR)
            setDepthWrite(false)
            setCullingMode(MaterialCullingMode.BACK)
        }
        val spark = part(
            laneRoot, meshes.sphere, sparkMaterial,
            Vector3.ZERO, Vector3(SPARK_BASE_SIZE_M, SPARK_BASE_SIZE_M, SPARK_BASE_SIZE_M),
            visible = false,
        )
        runway.addSpark(GameRunway.SparkVisual(spark, sparkMaterial))
    }

    // 分数数字飘字:字形贴图 + 两套数字方块(够两次命中同时显示)+ 背后一片柔光
    val glyphs = "+0123456789".map { it to RunwayTextures.glyph(it) }.toMap()
    repeat(SCORE_POP_POOL) {
        val quads = ArrayList<ModelEntity>(SCORE_GLYPHS_PER_POP)
        val materials = ArrayList<UnlitMaterial>(SCORE_GLYPHS_PER_POP)
        repeat(SCORE_GLYPHS_PER_POP) {
            val material = UnlitMaterial.create(BlendingMode.TRANSPARENT).apply {
                setBaseColor(FEEDBACK_PERFECT_COLOR)
                setOpacity(1f)
                setDepthWrite(false)
                setCullingMode(MaterialCullingMode.BACK)
            }
            val quad = part(
                root, meshes.box, material,
                Vector3.ZERO, Vector3(0.02f, SCORE_GLYPH_HEIGHT_M, 0.001f),
                visible = false,
            )
            quads += quad
            materials += material
        }
        val scoreGlowMaterial = UnlitMaterial.create(BlendingMode.ADD).apply {
            setBaseColor(FEEDBACK_PERFECT_COLOR)
            setBaseColorTexture(textures.glow)
            setOpacity(0f)
            setDepthWrite(false)
            setCullingMode(MaterialCullingMode.BACK)
        }
        val scoreGlow = part(
            root, meshes.box, scoreGlowMaterial,
            Vector3.ZERO, Vector3(0.12f, 0.045f, 0.001f),
            visible = false,
        )
        runway.addScorePop(
            GameRunway.ScorePopVisual(quads, materials, glyphs, scoreGlow, scoreGlowMaterial),
        )
    }

    // 浮尘:很淡的小光点,慢慢上飘,让斜台面有一点空气感
    val moteMaterial = UnlitMaterial.create(BlendingMode.ADD).apply {
        setBaseColor(MOTE_COLOR)
        setOpacity(0.42f)
        setDepthWrite(false)
        setCullingMode(MaterialCullingMode.BACK)
    }
    repeat(MOTE_COUNT) {
        val mote = part(
            laneRoot, meshes.sphere, moteMaterial,
            Vector3.ZERO, Vector3(0.002f, 0.002f, 0.002f),
            visible = false,
        )
        runway.addMote(mote)
    }

    // 台面能量带:几条淡光带循环流向判定线,让静止的跑道也有速度感
    val energyMaterial = UnlitMaterial.create(BlendingMode.ADD).apply {
        setBaseColor(ENERGY_COLOR)
        setBaseColorTexture(textures.softBar)
        setOpacity(0.24f)
        setDepthWrite(false)
        setCullingMode(MaterialCullingMode.BACK)
    }
    repeat(ENERGY_FLOW_COUNT) {
        val flow = part(
            laneRoot, meshes.box, energyMaterial,
            Vector3(0f, 0.0026f, -RUNWAY_LENGTH_M / 2f),
            Vector3(widthM * 0.94f, 0.001f, 0.055f),
            visible = false,
        )
        runway.addEnergyFlow(flow)
    }

    // 命中点的动态点光:照在琴和桌面上,打击才不只是"屏幕上闪了一下"
    val lightEntity = Entity()
    lightEntity.components.set(TransformComponent().apply {
        setPosition(Vector3(0f, RUNWAY_JUDGE_Y_M + 0.05f, RUNWAY_JUDGE_Z_M + 0.05f))
    })
    val lightComponent = PointLightComponent(WHITE, 0f, HIT_LIGHT_RADIUS_M)
    lightEntity.components.set(lightComponent)
    lightEntity.enabled = false
    root.addChild(lightEntity)

    runway.bind(laneRoot, joltRoot, root, widthM)
    runway.setFixedParts(
        surface = surface,
        railLeft = railLeft,
        railRight = railRight,
        farBar = farBar,
        judgeBar = judgeBar,
        judgeGlow = judgeGlow,
        judgeMaterial = judgeMaterial,
        judgeGlowMaterial = judgeGlowMaterial,
    )
    runway.setSurfaceGradient(gradient, gradientMaterial)
    runway.setJudgeFlash(judgeFlash, judgeFlashMaterial)
    runway.setLandingGlow(landingGlow, landingMaterial)
    runway.setSweep(sweep, sweepMaterial)
    runway.setSheet(sheet, sheetMaterial, rimLeft, rimRight, rimFar, rimNear, rimMaterial, sideRimMaterial)
    runway.setGate(gateBar, gateRing, gateMaterial, gateRingMaterial)
    runway.setCursor(cursorBar, cursorGlow, cursorLock, cursorMaterial, cursorGlowMaterial, cursorLockMaterial)
    runway.setRailGlows(railGlowLeft, railGlowRight)
    runway.setHitLight(lightEntity, lightComponent)
    return runway
}

/** 跑道用到的几张程序贴图,搭场景时创建一次。 */
private class RunwayTextureSet(
    val lane: TextureResource,
    val sheet: TextureResource,
    val glow: TextureResource,
    val softBar: TextureResource,
    val burst: TextureResource,
    val ripple: TextureResource,
    val noteBar: TextureResource,
)

private fun additive(color: Color4): UnlitMaterial =
    UnlitMaterial.create(BlendingMode.ADD).apply {
        setBaseColor(color)
        setDepthWrite(false)
        setCullingMode(MaterialCullingMode.BACK)
    }

private suspend fun part(
    parent: Entity,
    mesh: MeshResource,
    material: Material,
    position: Vector3,
    scale: Vector3,
    visible: Boolean = true,
): ModelEntity {
    val entity = ModelEntity(mesh, material)
    entity.components[TransformComponent::class.java]?.apply {
        setPosition(position)
        setScaleVector(scale)
    }
    entity.enabled = visible
    parent.addChild(entity)
    yield()
    return entity
}
