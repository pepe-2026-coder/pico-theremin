package com.example.theremin.content

import com.example.theremin.audio.ThereminCircuit
import com.example.theremin.engine.ThereminLayout
import com.example.theremin.game.GameDifficulty
import com.example.theremin.game.GameLaneFrame
import com.example.theremin.game.GameSession
import com.pico.spatial.core.ecs.Entity
import com.pico.spatial.core.ecs.ModelEntity
import com.pico.spatial.core.ecs.TransformComponent
import com.pico.spatial.core.ecs.resource.Material
import com.pico.spatial.core.ecs.resource.MeshResource
import com.pico.spatial.core.ecs.resource.UnlitMaterial
import com.pico.spatial.core.math.Color4
import com.pico.spatial.core.math.Quat
import com.pico.spatial.core.math.Vector3
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min
import kotlinx.coroutines.yield

/** 判定线的高度和进深(桌面本地坐标,米):乐器前上方、胸口高度。 */
private const val RUNWAY_JUDGE_Y_M = 0.40f
private const val RUNWAY_JUDGE_Z_M = -0.42f

/** 跑道向远处抬起的角度:判定线在前下方,音符从远上方滑下来。 */
private const val RUNWAY_TILT_DEGREES = 30f

/** 判定线到最远端的长度(米)。宽度不用常量:和演奏区域同宽(见 [GameLaneFrame.laneWidthM])。 */
private const val RUNWAY_LENGTH_M = 0.95f

/** 音符滚动速度(米/秒):[GameLaneFrame.LOOKAHEAD_SECONDS] 秒正好走完整条跑道。 */
private const val RUNWAY_SPEED_MPS = RUNWAY_LENGTH_M / GameLaneFrame.LOOKAHEAD_SECONDS

/** 音符块的厚度、离跑道面的高度、最短长度。 */
private const val NOTE_THICKNESS_M = 0.004f
private const val NOTE_RESTING_Y_M = 0.006f
private const val NOTE_MIN_LENGTH_M = 0.025f

/** 音符实体池:3 秒预瞄 + 0.4 秒余量,一首曲子里同时最多十来个音。 */
private const val NOTE_POOL = 24

/** 八度参考线条数:音域最多 64 个半音、其中 C 最多 6~7 个。 */
private const val GRID_LINES = 7

/** 手部光标、目标闸门的尺寸。 */
private const val CURSOR_SIZE_M = 0.018f
private const val CURSOR_STICK_HEIGHT_M = 0.05f
private const val GATE_HEIGHT_M = 0.010f

private val SURFACE_COLOR = Color4(0.09f, 0.075f, 0.065f, 1f)
private val RAIL_COLOR = Color4(0.72f, 0.57f, 0.32f, 1f)
private val JUDGE_COLOR = Color4(0.98f, 0.80f, 0.42f, 1f)
private val GRID_COLOR = Color4(0.30f, 0.25f, 0.18f, 1f)
private val CURSOR_IDLE_COLOR = Color4(0.93f, 0.90f, 0.82f, 1f)
private val CURSOR_PERFECT_COLOR = Color4(0.50f, 0.85f, 0.50f, 1f)
private val CURSOR_WARN_COLOR = Color4(0.96f, 0.78f, 0.40f, 1f)
private val CURSOR_BAD_COLOR = Color4(0.95f, 0.52f, 0.38f, 1f)

/**
 * 游戏模式的 3D 斜音符跑道。
 *
 * **宽度和演奏区域同宽**(右手到音高天线的近端..远端,约 0.57 米),判定线在乐器前上方,
 * 跑道向远处抬起 [RUNWAY_TILT_DEGREES] 度。横轴 = 右手在演奏区域里的位置
 * (0 = 靠天线/高音,1 = 最远/低音),纵深 = 时间;音符按音级配色从远上方滑到判定线。
 *
 * 真实演奏模式下音符画在"手该在的距离"上;简单演奏模式下当前音域均匀铺满整条跑道
 * (位置由 [com.example.theremin.game.RunwayMapper] 统一算好,这里只管画)。
 *
 * 实体在 [buildGameRunway] 里搭好、挂在琴的 root 下(跟着桌子走);每帧只改 Transform
 * 和材质颜色,不新建实体。没开游戏 / 准备页时音符和光标整组隐藏。
 */
class GameRunway {
    private var root: Entity? = null
    private var laneWidthM: Float = 0f
    private var laneX: Float = Float.NaN

    private val noteBars = ArrayList<ModelEntity>(NOTE_POOL)
    private val noteMaterials = ArrayList<UnlitMaterial>(NOTE_POOL)
    private val gridLines = ArrayList<Entity>(GRID_LINES)

    private var gateEntity: ModelEntity? = null
    private var gateMaterial: UnlitMaterial? = null
    private var cursorEntity: ModelEntity? = null
    private var cursorStick: ModelEntity? = null
    private var cursorMaterial: UnlitMaterial? = null

    internal fun bind(root: Entity, widthM: Float) {
        this.root = root
        laneWidthM = widthM
    }

    internal fun addNote(bar: ModelEntity, material: UnlitMaterial) {
        noteBars += bar
        noteMaterials += material
    }

    internal fun addGridLine(line: Entity) {
        gridLines += line
    }

    internal fun setGate(entity: ModelEntity, material: UnlitMaterial) {
        gateEntity = entity
        gateMaterial = material
    }

    internal fun setCursor(entity: ModelEntity, stick: ModelEntity, material: UnlitMaterial) {
        cursorEntity = entity
        cursorStick = stick
        cursorMaterial = material
    }

    /** 每帧更新:跑道跟着乐器宽度挪、八度参考线、音符、目标闸门、手部光标。 */
    fun update(frame: GameLaneFrame) {
        val laneRoot = root ?: return
        if (frame.laneWidthM > 0f) laneWidthM = frame.laneWidthM
        if (frame.laneX != laneX) {
            laneX = frame.laneX
            laneRoot.components[TransformComponent::class.java]?.setPosition(
                Vector3(laneX, RUNWAY_JUDGE_Y_M, RUNWAY_JUDGE_Z_M),
            )
        }
        val playing = frame.phase == GameSession.Phase.PLAYING || frame.phase == GameSession.Phase.COUNTDOWN
        updateGrid(frame)
        updateNotes(frame, playing)
        updateGate(frame, playing)
        updateCursor(frame, playing)
    }

    /** 藏掉音符、闸门和光标(跑道面和判定线留着)。 */
    fun hide() {
        for (bar in noteBars) if (bar.enabled) bar.enabled = false
        gateEntity?.let { if (it.enabled) it.enabled = false }
        cursorEntity?.let { if (it.enabled) it.enabled = false }
        cursorStick?.let { if (it.enabled) it.enabled = false }
    }

    private fun xFor(position: Float): Float =
        -laneWidthM / 2f + laneWidthM * position.coerceIn(0f, 1f)

    private fun barWidthFor(frame: GameLaneFrame): Float {
        val columnWidth = laneWidthM / max(frame.laneSpanSemitones, 1)
        return min(columnWidth * 0.58f, 0.055f).coerceAtLeast(0.010f)
    }

    private fun updateNotes(frame: GameLaneFrame, playing: Boolean) {
        var used = 0
        if (playing) {
            val barWidth = barWidthFor(frame)
            for (note in frame.notes) {
                val zStart = -(note.startSeconds - frame.songTime) * RUNWAY_SPEED_MPS
                val zEnd = -(note.startSeconds + note.durationSeconds - frame.songTime) * RUNWAY_SPEED_MPS
                if (zStart > 0.05f) continue
                if (zEnd < -RUNWAY_LENGTH_M - 0.15f) continue
                if (used >= noteBars.size) break
                val centerZ = ((zStart + zEnd) / 2f).coerceAtMost(-0.002f)
                val length = abs(zStart - zEnd).coerceAtLeast(NOTE_MIN_LENGTH_M)
                val active = frame.activePosition != null &&
                    abs(note.position - frame.activePosition) < 1e-4f
                noteMaterials[used].setBaseColor(PITCH_CLASS_COLORS[note.pitchClass])
                noteBars[used].enabled = true
                noteBars[used].components[TransformComponent::class.java]?.apply {
                    setPosition(
                        Vector3(
                            xFor(note.position),
                            if (active) NOTE_RESTING_Y_M + 0.003f else NOTE_RESTING_Y_M,
                            centerZ,
                        ),
                    )
                    setScaleVector(Vector3(barWidth, NOTE_THICKNESS_M, length))
                }
                used++
            }
        }
        for (index in used until noteBars.size) {
            if (noteBars[index].enabled) noteBars[index].enabled = false
        }
    }

    private fun updateGate(frame: GameLaneFrame, playing: Boolean) {
        val gate = gateEntity ?: return
        val material = gateMaterial ?: return
        val position = if (playing) frame.activePosition else null
        if (position == null) {
            if (gate.enabled) gate.enabled = false
            return
        }
        material.setBaseColor(JUDGE_COLOR)
        if (!gate.enabled) gate.enabled = true
        gate.components[TransformComponent::class.java]?.apply {
            setPosition(Vector3(xFor(position), NOTE_RESTING_Y_M + 0.004f, 0f))
            setScaleVector(Vector3(barWidthFor(frame) * 1.2f, GATE_HEIGHT_M, 0.014f))
        }
    }

    private fun updateCursor(frame: GameLaneFrame, playing: Boolean) {
        val cursor = cursorEntity ?: return
        val stick = cursorStick ?: return
        val material = cursorMaterial ?: return
        val position = frame.playerPosition
        if (!playing || position == null) {
            if (cursor.enabled) cursor.enabled = false
            if (stick.enabled) stick.enabled = false
            return
        }
        material.setBaseColor(cursorColor(frame.currentCents, frame.difficulty))
        if (!cursor.enabled) cursor.enabled = true
        if (!stick.enabled) stick.enabled = true
        val x = xFor(position)
        cursor.components[TransformComponent::class.java]?.apply {
            setPosition(Vector3(x, NOTE_RESTING_Y_M + 0.004f, 0f))
            setScaleVector(Vector3(CURSOR_SIZE_M, 0.006f, CURSOR_SIZE_M))
        }
        stick.components[TransformComponent::class.java]?.apply {
            setPosition(Vector3(x, NOTE_RESTING_Y_M + 0.004f + CURSOR_STICK_HEIGHT_M / 2f, 0f))
            setScaleVector(Vector3(0.004f, CURSOR_STICK_HEIGHT_M, 0.004f))
        }
    }

    private fun updateGrid(frame: GameLaneFrame) {
        var used = 0
        for (position in frame.octavePositions) {
            if (used >= gridLines.size) break
            val line = gridLines[used]
            if (!line.enabled) line.enabled = true
            line.components[TransformComponent::class.java]?.setPosition(
                Vector3(xFor(position), 0.0025f, -RUNWAY_LENGTH_M / 2f),
            )
            used++
        }
        for (index in used until gridLines.size) {
            if (gridLines[index].enabled) gridLines[index].enabled = false
        }
    }

    private fun cursorColor(cents: Float?, difficulty: GameDifficulty): Color4 = when {
        cents == null -> CURSOR_IDLE_COLOR
        abs(cents) <= difficulty.perfectCents -> CURSOR_PERFECT_COLOR
        abs(cents) <= difficulty.goodCents -> CURSOR_WARN_COLOR
        else -> CURSOR_BAD_COLOR
    }
}

/**
 * 搭 3D 斜音符跑道:判定线 + 跑道面 + 两侧导轨 + 八度参考线 + 音符实体池 + 目标闸门 + 手部光标。
 *
 * 宽度按演奏区域([ThereminLayout.pitchFarM] - [ThereminLayout.pitchNearM])来,和右手横向移动的范围同宽;
 * 中心 x 每帧由 [GameRunway.update] 按当前乐器加宽重新摆(天线在加宽时会往外移)。
 * 全部复用场景的单位网格,只新建材质;跑道挂在琴的 root 下面,抓桌挪动桌子时会一起走。
 */
suspend fun buildGameRunway(refs: ThereminSceneRefs): GameRunway? {
    val root: Entity = refs.root ?: return null
    val meshes: UnitMeshes = refs.unitMeshes ?: return null

    val widthM = (ThereminCircuit.PITCH_FAR_M - ThereminCircuit.PITCH_NEAR_M).toFloat()
    val runway = GameRunway()
    val laneRoot = Entity()
    laneRoot.components[TransformComponent::class.java]?.apply {
        setPosition(Vector3(ThereminLayout.pitchRodBaseAt(refs.stretch).x + widthM / 2f, RUNWAY_JUDGE_Y_M, RUNWAY_JUDGE_Z_M))
        setQuaternion(Quat(Vector3(1f, 0f, 0f), (RUNWAY_TILT_DEGREES * PI.toFloat()) / 180f))
    }
    root.addChild(laneRoot)
    runway.bind(laneRoot, widthM)

    // 跑道面:深色薄板,让音符和房间背景分得开
    part(
        laneRoot,
        meshes.box,
        unlit(SURFACE_COLOR),
        Vector3(0f, -0.002f, -RUNWAY_LENGTH_M / 2f),
        Vector3(widthM, 0.004f, RUNWAY_LENGTH_M),
    )
    // 两侧导轨 + 远端封边
    for (side in listOf(-1f, 1f)) {
        part(
            laneRoot,
            meshes.box,
            unlit(RAIL_COLOR),
            Vector3(side * widthM / 2f, 0.003f, -RUNWAY_LENGTH_M / 2f),
            Vector3(0.006f, 0.008f, RUNWAY_LENGTH_M),
        )
    }
    part(
        laneRoot,
        meshes.box,
        unlit(RAIL_COLOR),
        Vector3(0f, 0.003f, -RUNWAY_LENGTH_M),
        Vector3(widthM, 0.008f, 0.006f),
    )
    // 判定线:一根亮黄铜条
    part(
        laneRoot,
        meshes.box,
        unlit(JUDGE_COLOR),
        Vector3(0f, 0.004f, 0.004f),
        Vector3(widthM + 0.02f, 0.006f, 0.016f),
    )
    // 八度参考线(每帧按当前音域和演奏模式重新摆位置)
    repeat(GRID_LINES) {
        val line = part(
            laneRoot,
            meshes.box,
            unlit(GRID_COLOR),
            Vector3(0f, 0.0025f, -RUNWAY_LENGTH_M / 2f),
            Vector3(0.004f, 0.003f, RUNWAY_LENGTH_M),
            visible = false,
        )
        runway.addGridLine(line)
    }
    // 音符实体池:每块自带一份 unlit 材质,按音级换颜色
    repeat(NOTE_POOL) {
        val material = unlit(PITCH_CLASS_COLORS[0])
        val bar = part(
            laneRoot,
            meshes.box,
            material,
            Vector3.ZERO,
            Vector3(0.03f, NOTE_THICKNESS_M, NOTE_MIN_LENGTH_M),
            visible = false,
        )
        runway.addNote(bar, material)
    }
    // 目标闸门 + 手部光标
    val gateMaterial = unlit(JUDGE_COLOR)
    val gate = part(
        laneRoot,
        meshes.box,
        gateMaterial,
        Vector3.ZERO,
        Vector3(0.03f, GATE_HEIGHT_M, 0.014f),
        visible = false,
    )
    runway.setGate(gate, gateMaterial)

    val cursorMaterial = unlit(CURSOR_IDLE_COLOR)
    val cursor = part(
        laneRoot,
        meshes.box,
        cursorMaterial,
        Vector3.ZERO,
        Vector3(CURSOR_SIZE_M, 0.006f, CURSOR_SIZE_M),
        visible = false,
    )
    val stick = part(
        laneRoot,
        meshes.box,
        cursorMaterial,
        Vector3.ZERO,
        Vector3(0.004f, CURSOR_STICK_HEIGHT_M, 0.004f),
        visible = false,
    )
    runway.setCursor(cursor, stick, cursorMaterial)
    return runway
}

private fun unlit(color: Color4): UnlitMaterial =
    UnlitMaterial.create().apply { setBaseColor(color) }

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
