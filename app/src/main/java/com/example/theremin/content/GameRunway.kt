package com.example.theremin.content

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

/**
 * 判定线中心(桌面本地坐标,米):乐器前上方一点、胸口高度。
 * 太近会糊满视野:现在离人约 0.8 米,抬到 1.2 米高,音符从远上方滑下来。
 */
private val RUNWAY_JUDGE_POSITION = Vector3(0.24f, 0.40f, -0.42f)

/** 跑道向远处抬起的角度。 */
private const val RUNWAY_TILT_DEGREES = 30f

/** 跑道宽度和判定线到最远端的长度(米)。 */
private const val RUNWAY_WIDTH_M = 0.50f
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
 * 判定线在乐器后方、胸口高度;跑道向远处抬高 [RUNWAY_TILT_DEGREES] 度,
 * 音符块按"已经过去 / 还有多久"沿跑道滑下来,越过判定线时判定。
 * 横轴是音高(高音在左、低音在右,和手往右音变低一致),颜色跟音高标尺同一套音级色;
 * 判定线上有当前目标音的"闸门",还有一个跟着手走的反馈光标。
 *
 * 实体在 [buildGameRunway] 里搭好、挂在琴的 root 下(跟着桌子走);
 * 每帧只改 Transform 和材质颜色,不新建实体。没开游戏 / 准备页时音符和光标整组隐藏。
 */
class GameRunway {
    private var root: Entity? = null

    private val noteBars = ArrayList<ModelEntity>(NOTE_POOL)
    private val noteMaterials = ArrayList<UnlitMaterial>(NOTE_POOL)
    private val gridLines = ArrayList<Entity>(GRID_LINES)

    private var gateEntity: ModelEntity? = null
    private var gateMaterial: UnlitMaterial? = null
    private var cursorEntity: ModelEntity? = null
    private var cursorStick: ModelEntity? = null
    private var cursorMaterial: UnlitMaterial? = null

    internal fun bind(root: Entity) {
        this.root = root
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

    /** 每帧更新:八度参考线、音符、目标闸门、手部光标。 */
    fun update(frame: GameLaneFrame) {
        if (root == null) return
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

    private fun updateNotes(frame: GameLaneFrame, playing: Boolean) {
        var used = 0
        if (playing) {
            val columnWidth = RUNWAY_WIDTH_M / max(frame.lane.spanSemitones, 1)
            val barWidth = min(columnWidth * 0.58f, 0.055f).coerceAtLeast(0.012f)
            for (note in frame.notes) {
                val zStart = -(note.startSeconds - frame.songTime) * RUNWAY_SPEED_MPS
                val zEnd = -(note.startSeconds + note.durationSeconds - frame.songTime) * RUNWAY_SPEED_MPS
                // zStart > 0:这个音已经越过判定线;留 5 厘米让它滑出去再消失
                if (zStart > 0.05f) continue
                if (zEnd < -RUNWAY_LENGTH_M - 0.15f) continue
                if (used >= noteBars.size) break
                val centerZ = ((zStart + zEnd) / 2f).coerceAtMost(-0.002f)
                val length = abs(zStart - zEnd).coerceAtLeast(NOTE_MIN_LENGTH_M)
                val x = -RUNWAY_WIDTH_M / 2f + RUNWAY_WIDTH_M * frame.lane.positionOf(note.midi)
                val active = note.midi == frame.activeTargetMidi
                noteMaterials[used].setBaseColor(PITCH_CLASS_COLORS[note.pitchClass])
                noteBars[used].enabled = true
                noteBars[used].components[TransformComponent::class.java]?.apply {
                    setPosition(
                        Vector3(
                            x,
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
        val target = if (playing) frame.activeTargetMidi else null
        if (target == null) {
            if (gate.enabled) gate.enabled = false
            return
        }
        val columnWidth = RUNWAY_WIDTH_M / max(frame.lane.spanSemitones, 1)
        val barWidth = min(columnWidth * 0.58f, 0.055f).coerceAtLeast(0.012f)
        val x = -RUNWAY_WIDTH_M / 2f + RUNWAY_WIDTH_M * frame.lane.positionOf(target)
        val pitchClass = ((target % 12) + 12) % 12
        material.setBaseColor(PITCH_CLASS_COLORS[pitchClass])
        if (!gate.enabled) gate.enabled = true
        gate.components[TransformComponent::class.java]?.apply {
            setPosition(Vector3(x, NOTE_RESTING_Y_M + 0.004f, 0f))
            setScaleVector(Vector3(barWidth * 1.18f, GATE_HEIGHT_M, 0.014f))
        }
    }

    private fun updateCursor(frame: GameLaneFrame, playing: Boolean) {
        val cursor = cursorEntity ?: return
        val stick = cursorStick ?: return
        val material = cursorMaterial ?: return
        val midi = frame.playerMidi
        if (!playing || midi == null) {
            if (cursor.enabled) cursor.enabled = false
            if (stick.enabled) stick.enabled = false
            return
        }
        val x = -RUNWAY_WIDTH_M / 2f + RUNWAY_WIDTH_M * frame.lane.positionOfFloat(midi)
        material.setBaseColor(cursorColor(frame.currentCents, frame.difficulty))
        if (!cursor.enabled) cursor.enabled = true
        if (!stick.enabled) stick.enabled = true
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
        val lane = frame.lane
        for (midi in lane.bottomMidi..lane.topMidi) {
            if (((midi % 12) + 12) % 12 != 0) continue
            if (used >= gridLines.size) break
            val x = -RUNWAY_WIDTH_M / 2f + RUNWAY_WIDTH_M * lane.positionOf(midi)
            val line = gridLines[used]
            if (!line.enabled) line.enabled = true
            line.components[TransformComponent::class.java]?.setPosition(
                Vector3(x, 0.0025f, -RUNWAY_LENGTH_M / 2f),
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
 * 全部复用场景的单位网格/材质体系,只新建材质(材质很便宜),不新建网格。
 * 跑道挂在琴的 root 下面,抓桌挪动桌子时会一起走。
 */
suspend fun buildGameRunway(refs: ThereminSceneRefs): GameRunway? {
    val root: Entity = refs.root ?: return null
    val meshes: UnitMeshes = refs.unitMeshes ?: return null

    val runway = GameRunway()
    val laneRoot = Entity()
    laneRoot.components[TransformComponent::class.java]?.apply {
        setPosition(RUNWAY_JUDGE_POSITION)
        setQuaternion(Quat(Vector3(1f, 0f, 0f), (RUNWAY_TILT_DEGREES * PI.toFloat()) / 180f))
    }
    root.addChild(laneRoot)
    runway.bind(laneRoot)

    // 跑道面:深色薄板,让音符和房间背景分得开
    part(
        laneRoot,
        meshes.box,
        unlit(SURFACE_COLOR),
        Vector3(0f, -0.002f, -RUNWAY_LENGTH_M / 2f),
        Vector3(RUNWAY_WIDTH_M, 0.004f, RUNWAY_LENGTH_M),
    )
    // 两侧导轨 + 远端封边
    for (side in listOf(-1f, 1f)) {
        part(
            laneRoot,
            meshes.box,
            unlit(RAIL_COLOR),
            Vector3(side * RUNWAY_WIDTH_M / 2f, 0.003f, -RUNWAY_LENGTH_M / 2f),
            Vector3(0.006f, 0.008f, RUNWAY_LENGTH_M),
        )
    }
    part(
        laneRoot,
        meshes.box,
        unlit(RAIL_COLOR),
        Vector3(0f, 0.003f, -RUNWAY_LENGTH_M),
        Vector3(RUNWAY_WIDTH_M, 0.008f, 0.006f),
    )
    // 判定线:一根亮黄铜条
    part(
        laneRoot,
        meshes.box,
        unlit(JUDGE_COLOR),
        Vector3(0f, 0.004f, 0.004f),
        Vector3(RUNWAY_WIDTH_M + 0.02f, 0.006f, 0.016f),
    )
    // 八度参考线(每帧按当前音域重新摆位置)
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
