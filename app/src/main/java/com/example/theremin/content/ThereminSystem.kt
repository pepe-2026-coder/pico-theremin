package com.example.theremin.content

import android.os.Handler
import android.os.Looper
import android.util.Log
import com.example.theremin.audio.InstrumentSamples
import com.example.theremin.audio.NoteNames
import com.example.theremin.audio.PitchRuler
import com.example.theremin.audio.SongLibrary
import com.example.theremin.audio.SongPerformance
import com.example.theremin.audio.SwitchClickAudio
import com.example.theremin.audio.Timbre
import com.example.theremin.audio.ThereminCircuit
import com.example.theremin.engine.AntennaGeometry
import com.example.theremin.engine.HandModel
import com.example.theremin.engine.HandSkeleton
import com.example.theremin.engine.Joint
import com.example.theremin.engine.PitchControlMode
import com.example.theremin.engine.ThereminEngine
import com.example.theremin.game.GamePlayMode
import com.example.theremin.engine.ThereminLayout
import com.example.theremin.engine.VolumeAssist
import com.example.theremin.engine.Vec3
import com.pico.spatial.core.ecs.Entity
import com.pico.spatial.core.ecs.SceneUpdateContext
import com.pico.spatial.core.ecs.System
import com.pico.spatial.core.ecs.TransformComponent
import com.pico.spatial.core.math.Quat
import com.pico.spatial.core.math.Vector3
import com.pico.spatial.tracking.DataProvider
import com.pico.spatial.tracking.hand.HandJoint
import com.pico.spatial.tracking.hand.HandPose
import com.pico.spatial.tracking.hand.HandTrackingData
import com.pico.spatial.tracking.hand.HandTrackingProvider
import java.util.Locale
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.acos
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.sqrt
import kotlin.math.roundToInt

/**
 * 每帧逻辑:读取手部位置 → 算出到两根天线的距离 → 更新声音和画面 → 刷新面板遥测。
 *
 * 当前驱动哪一台琴:
 *  - 共享空间:窗口里的那台,没有手部数据,用虚拟手演示(可关);
 *  - Full Space:Stage 里摆在身前小桌上的那台,用真实的手演奏。
 *
 * 音高和音量取的是手上离天线最近的部位(手指、手掌都可以),所以手指微调就能精确控制。
 *
 * Full Space 里还可以双手握拳抓住桌面,调整桌子的高度、位置和朝向(只绕竖直轴转,桌面始终水平)。
 *
 * 注册的 System 会在每个 Scene 里都被驱动,所以这里每次都先确认自己的实体还在。
 */
class ThereminSystem : System() {
    private val mainHandler = Handler(Looper.getMainLooper())
    private var time = 0f
    private var nextTelemetryAt = 0f
    private var nextLogAt = 0f
    private var loggedThread = false

    // 加宽状态(双手捏住琴的两侧往外拉)
    private val widthGesture = WidthGesture()
    private var stretching = false

    // 前面板 POWER 开关:拇指+食指捏一下翻转(判定见 [SwitchGesture]);咔哒声走独立音频轨
    private val switchGesture = SwitchGesture()
    private val switchClick = SwitchClickAudio()

    /** 共享空间那台琴当前用的宽度,用来在演奏结束后把窗口里的琴跟上去。 */
    private var sharedStretch = Float.NaN

    // 抓桌状态
    private var grabbing = false
    private var grabMid = Vector3.ZERO
    private var grabAngle = 0f
    private var grabRigPosition = Vector3.ZERO
    private var grabRigYaw = 0f
    private var leftFist = false
    private var rightFist = false

    // 演示用的"演奏方案":曲子、音域或线性度变了才重算每个音对应的距离
    private var demo: SongPerformance? = null
    private var demoSongId: String? = null
    private var demoStartedAt = 0f
    private var publishedBank: Map<Timbre, InstrumentSamples>? = null
    private var grabFrames = 0
    private var releaseFrames = 0
    private var leftCurl = -1f
    private var rightCurl = -1f
    private var leftNear = false
    private var rightNear = false
    private var tablePosition: Vector3? = null
    private var leftPalmPosition: Vector3? = null
    private var rightPalmPosition: Vector3? = null

    override fun update(context: SceneUpdateContext) {
        val engine = ThereminSession.engine ?: return

        // 采样库加载完成后,把每种乐器录音覆盖的音域告诉面板
        val bank = engine.synth.sampleBank
        if (bank !== publishedBank) {
            publishedBank = bank
            val ranges = bank.mapValues { (_, samples) -> samples.zones.first().midi..samples.zones.last().midi }
            mainHandler.post { ThereminSession.sampleRanges.value = ranges }
        }

        if (!loggedThread) {
            loggedThread = true
            Log.i(TAG, "system update thread: ${Thread.currentThread().name}")
        }
        time += context.deltaTime

        val guide = ThereminSession.guide.value.takeIf { ThereminSession.stageOpen.value }
        val intro = guide?.simplified == true
        engine.circuit.softeningM = if (intro) .15 else ThereminSession.softening.value.toDouble()
        engine.circuit.lowBeatHz = NoteNames.hzFromMidi(if (intro) FirstLesson.LOW else ThereminSession.lowMidi.value)
        engine.circuit.topBeatHz = NoteNames.hzFromMidi(if (intro) FirstLesson.HIGH else ThereminSession.highMidi.value)
        engine.synth.brightness = ThereminSession.brightness.value.toDouble()
        engine.synth.timbre = ThereminSession.timbre.value
        engine.synth.muted = ThereminSession.muted.value || !ThereminSession.powerOn.value

        val play = ThereminSession.stageOpen.value
        val playRefs = ThereminSession.playRefs
        val sharedRefs = ThereminSession.refs
        val refs = if (play && playRefs?.root != null) playRefs else sharedRefs ?: return
        val root = refs.root ?: return
        if (play) refs.hall?.let { hall ->
            val visible = !ThereminSession.mrMode.value
            if (hall.selfEnabled != visible) hall.enabled = visible
        }

        // 演奏时隐藏共享空间里的那台,避免出现两台琴
        val sharedRoot = sharedRefs?.root
        if (sharedRoot != null && sharedRoot.enabled == play) sharedRoot.enabled = !play

        // 共享窗口那台是启动时建好的,不会跟着重建:从演奏回来时把它的宽度调成刚保存的
        if (!play) {
            val savedStretch = PlayPlacement.loadStretch()
            if (savedStretch != sharedStretch) {
                sharedStretch = savedStretch
                refs.setInstrumentStretch(savedStretch)
            }
        }

        val provider = ThereminSession.handTrackingProvider
        val data = if (provider != null && provider.state == DataProvider.State.STARTED) provider.latestData else null

        // 乐器加宽只发生在演奏的那台琴上(共享空间那台按保存的宽度建好就不再动)。
        // 游戏模式里默认不抓桌、不捏边加宽:桌子在游戏中途被挪动或拉宽会打乱目标环和手感;
        // 游戏面板进"调整模式"时放开,和自由演奏完全一样,退出调整模式就重新锁死。
        val gameLocked = ThereminSession.runwayActive && !ThereminSession.gameAdjusting.value
        engine.stretch = refs.stretch
        // 音高控制方式(真实距离 / 桌面 X 轴 / 桌面 Y 轴):只改测哪一段距离,不影响音域和音量
        engine.pitchControlMode = when {
            intro -> PitchControlMode.X_AXIS
            guide != null -> PitchControlMode.REAL_DISTANCE
            else -> ThereminSession.pitchControlMode.value
        }
        // 音高吸附:打开后发声音高吸到最近的半音(标准音高),只改"距离 → 发声"这一步
        val view = ThereminSession.view.value
        val lesson = when {
            guide != null -> guide.practice
            play && !ThereminSession.gameMode.value && view == PlayView.LESSON -> ThereminSession.lesson.value
            else -> null
        }
        engine.pitchSnap = lesson != null || (guide == null && ThereminSession.pitchSnap.value)
        // 游戏"简单演奏":音高用跑道上的映射;音量仍然由左手在音量环上方的高度决定
        engine.pitchOverrideHz = if (gameLocked) ThereminSession.gamePitchOverrideHz else null
        engine.pitchGateOverride = if (gameLocked) ThereminSession.gamePitchGate else null

        val real = data?.let { realHands(root, it) }

        // 前面板 POWER 开关:切换静音/发声,拨杆和指示灯跟着走。
        // 捏着开关的时候手不算在演奏(不出声),也不抓桌、不加宽 —— 和捏边加宽是同一套规矩。
        refs.setPower(ThereminSession.powerOn.value)
        val switchHolding = if (play && real != null) {
            updatePowerSwitch(refs, real)
        } else {
            switchGesture.reset()
            false
        }
        val stretchingNow = if (play && !gameLocked && !switchHolding) updateStretch(refs, data) else endStretch(refs)

        if (play || !ThereminSession.demoEnabled.value) {
            demoSongId = null
            if (ThereminSession.demoIndex.value != -1) ThereminSession.demoIndex.value = -1
        }
        val hands = when {
            // 捏着琴边调宽、或正在拨开关的时候,手不在演奏:不出声,也不显示手部标记
            stretchingNow || switchHolding -> null
            real != null -> real
            !play && ThereminSession.demoEnabled.value -> demoHands(time, engine, refs.stretch)
            else -> null
        }
        val assistedGain = when {
            !play || refs !== playRefs || !ThereminSession.autoVolume -> null
            gameLocked -> ThereminSession.gameAssistGain
            lesson?.liftAgain == true -> 0.0
            else -> VolumeAssist.GAIN
        }
        engine.updateHands(hands?.first, hands?.second, assistedGain, guide?.practice?.target)
        engine.setSounding(hands != null)
        pushScope(engine)
        if (play && refs === playRefs && !ThereminSession.gameMode.value) {
            refs.scopePanel?.let { panel ->
                val show = guide == null && view == PlayView.SCOPE
                if (panel.selfEnabled != show) panel.enabled = show
            }
            guide?.observe(context.deltaTime, engine.effectiveGain >= .17 && !engine.synth.muted &&
                engine.pitchDistanceM <= engine.circuit.pitchFarM)
            if (lesson != null) {
                val hz = engine.soundingBeatHz
                val midi = if (hz.isFinite() && hz > MIN_SCOPE_HZ && engine.pitchDistanceM <= engine.circuit.pitchFarM)
                    NoteNames.midiFromHz(hz).roundToInt() else null
                val ready = if (engine.autoVolume) engine.assistReady else hands?.second != null && engine.volumeActive
                lesson.update(context.deltaTime, midi, engine.effectiveGain.toFloat(),
                    hands?.first != null && ready && !engine.synth.muted, assisted = engine.autoVolume)
            }
            refs.lessonMarkers?.update(engine, lesson?.target, lesson != null)
        }

        if (play && data != null && !gameLocked && !stretchingNow && !switchHolding) updateGrab(refs, data)
        // 共享空间里演示只出声:虚拟手的标记和测距线不放,免得挡面板
        updateVisuals(refs, engine, showHands = play)

        if (time >= nextTelemetryAt) {
            nextTelemetryAt = time + TELEMETRY_INTERVAL_S
            publish(engine, real != null, provider)
        }
    }

    /**
     * 把这一帧的音高和音量写进示波器面板的缓冲(见 [ScopeTrace])。
     * 手不在感应范围、也不在演示时写 NaN,面板在那一段断开轨迹。
     *
     * 音高用引擎**真正发出来**的差频:打开吸附时轨迹会变成一级一级的标准音,
     * 和耳朵听到的一致;关掉吸附时它就是手的位置对应的连续音。
     */
    private fun pushScope(engine: ThereminEngine) {
        val circuit = engine.circuit
        val distance = engine.pitchDistanceM
        val hz = engine.soundingBeatHz
        val sounding = hz.isFinite() && hz > MIN_SCOPE_HZ && distance <= circuit.pitchFarM
        val midi = if (sounding) NoteNames.midiFromHz(hz).toFloat() else Float.NaN
        engine.scope.pushPitch(midi, engine.effectiveGain.toFloat())
    }

    /** 读取手部追踪的全部关节并换算到特雷门琴本地坐标。两只手都不在场时返回 null。 */
    private fun realHands(root: Entity, data: HandTrackingData): Pair<HandSkeleton?, HandSkeleton?>? {
        val right = toSkeleton(root, data.right)
        val left = toSkeleton(root, data.left)
        return if (right == null && left == null) null else (right to left)
    }

    private fun toSkeleton(root: Entity, pose: HandPose?): HandSkeleton? {
        // 未追踪时 SDK 可能给出世界原点。先过滤，变到桌面坐标后它就不再是零了。
        if (pose == null || globalPalm(pose) == null) return null
        val points = jointMap(pose) { position ->
            val p = root.convertPositionFrom(position, null)
            Vec3(p.x, p.y, p.z)
        }
        val palm = points[Joint.PALM] ?: return null
        if (palm.x == 0f && palm.y == 0f && palm.z == 0f) return null
        return HandSkeleton(points)
    }

    /** 把 SDK 的关节列表转成"关节名 → 位置"。手势判断只看距离,用全局坐标即可。 */
    private fun jointMap(pose: HandPose, convert: (Vector3) -> Vec3): Map<Joint, Vec3> {
        val points = HashMap<Joint, Vec3>(Joint.entries.size)
        for (joint in pose.handJoints) {
            val position = joint.position
            if (!position.isFinite() || position == Vector3.ZERO) continue
            val id = runCatching { Joint.valueOf(joint.index.name) }.getOrNull() ?: continue
            points[id] = convert(position)
        }
        return points
    }

    /**
     * 虚拟手演示:放曲库里当前选中的那首(见 [SongLibrary]),循环播放。
     * 右手在音高之间平滑移动,所以是特雷门琴特有的滑音;左手在音量环正上方上下移动,
     * 抬起的高度就是音量(环面处静音,抬起 30 cm 满音量),
     * 每个音开头快速抬起(音头),随后回落,所以音量一直在变(规则见 [SongPhrasing])。
     * 曲子的调跟着当前音域自动平移;换了曲子就从头开始放,换音色不打断。
     */
    private fun demoHands(
        now: Float,
        engine: ThereminEngine,
        stretch: Float,
    ): Pair<HandSkeleton, HandSkeleton>? {
        val song = SongLibrary.select(ThereminSession.songs.value, ThereminSession.songId.value) ?: return null
        val circuit = engine.circuit
        val performance = demo?.takeIf { it.circuit === circuit } ?: SongPerformance(circuit).also { demo = it }
        if (song.id != demoSongId) {
            demoSongId = song.id
            demoStartedAt = now
        }
        val t = now - demoStartedAt
        val low = ThereminSession.lowMidi.value
        val high = ThereminSession.highMidi.value
        // 录音乐器:演示优先用录音覆盖的音域
        val zones = engine.synth.sampleBank[ThereminSession.timbre.value]?.zones
        val (demoLow, demoHigh) = if (zones != null) {
            song.preferRange(
                low,
                high,
                zones.first().midi - DEMO_SAMPLE_MARGIN,
                zones.last().midi + DEMO_SAMPLE_MARGIN,
            )
        } else {
            low to high
        }
        performance.update(song, demoLow, demoHigh)
        val index = if (performance.playable) song.indexAt(t) else -1
        if (ThereminSession.demoIndex.value != index) ThereminSession.demoIndex.value = index
        // 虚拟手放在"离音高天线 distance 米"的地方,音才准。放在哪一根轴上要跟着音高控制方式走:
        // 真实距离 / X 轴 → 往左让开 distance;Y 轴(桌面前后)→ 往演奏者这边让开 distance。
        val distance = performance.pitchDistanceAt(t)
        val rodBase = ThereminLayout.pitchRodBaseAt(stretch)
        val rodTop = ThereminLayout.pitchRodTopAt(stretch)
        val rodMidY = (rodBase.y + rodTop.y) / 2f
        val right = if (ThereminSession.pitchControlMode.value == PitchControlMode.Y_AXIS) {
            Vec3(rodBase.x, rodMidY, distance)
        } else {
            Vec3(rodBase.x + distance, rodMidY, 0f)
        }
        // 左手在音量环边缘的正上方:环面以上的高度就是音量,连线和环面垂直
        val volumeHeight = performance.volumeDistanceAt(t)
        val loopCenter = ThereminLayout.volumeLoopCenterAt(stretch)
        val left = Vec3(
            loopCenter.x + ThereminLayout.volumeLoopRadius,
            loopCenter.y + volumeHeight,
            0f,
        )
        return HandSkeleton.single(right) to HandSkeleton.single(left)
    }

    /**
     * 双手捏住乐器左右两侧的边往外拉 → 琴变宽;往中间捏 → 变窄,最窄就是原来那台。
     *
     * 返回这一帧是不是正在加宽。加宽期间手不算在演奏(不出声),也不抓桌 ——
     * 捏是拇指和食指,抓桌是握拳,两种手势不会同时成立。
     */
    private fun updateStretch(refs: ThereminSceneRefs, data: HandTrackingData?): Boolean {
        val root = refs.root ?: return endStretch(refs)
        val left = data?.left?.let { widthHand(root, it) }
        val right = data?.right?.let { widthHand(root, it) }
        val before = refs.stretch
        val gestureActive = widthGesture.active
        val next = widthGesture.update(
            left = left,
            right = right,
            stretch = before,
            halfWidth = refs.cabinetHalfWidth(),
            grabbingTable = grabbing,
        )
        if (widthGesture.active) {
            if (next != before) refs.setInstrumentStretch(next)
            if (!gestureActive) {
                refs.setStretchHighlight(true)
                Log.i(TAG, "stretch start at x${"%.2f".format(Locale.US, before)}")
            }
        } else if (gestureActive) {
            refs.setStretchHighlight(false)
            // 松手就把这次调好的宽度记住,下次打开直接是这个宽度
            PlayPlacement.saveStretch(refs.stretch)
            Log.i(TAG, "stretch end at x${"%.2f".format(Locale.US, refs.stretch)}")
        }
        stretching = widthGesture.active
        return stretching
    }

    /** 离开演奏(结束演奏、或手部追踪断了)时把加宽手势收干净,别让下一次进来接着算。 */
    private fun endStretch(refs: ThereminSceneRefs): Boolean {
        if (!widthGesture.active && !stretching) return false
        widthGesture.reset()
        stretching = false
        refs.setStretchHighlight(false)
        PlayPlacement.saveStretch(refs.stretch)
        return false
    }

    /**
     * 前面板 POWER 开关:拇指+食指在开关附近捏一下,翻一次。
     *
     * ON = 正常发声,OFF = 整台琴静音;每次翻动都放一声咔哒(见 [SwitchClickAudio],
     * 它走独立的音频轨,所以琴静音时也听得到)。
     * 返回这一帧手是不是正捏在开关上 —— 捏着的时候不算在演奏,也不抓桌、不加宽。
     */
    private fun updatePowerSwitch(
        refs: ThereminSceneRefs,
        hands: Pair<HandSkeleton?, HandSkeleton?>,
    ): Boolean {
        val pivot = refs.powerSwitchPivot
        if (pivot == null) {
            switchGesture.reset()
            return false
        }
        val handsWithRatio = listOfNotNull(hands.first, hands.second).mapNotNull { hand ->
            // 握拳是"抓桌",拇指和食指也会靠得很近,不能当成捏开关
            if (hand.isFist()) return@mapNotNull null
            val ratio = hand.pinchRatio() ?: return@mapNotNull null
            ratio to hand
        }
        // 捏合比例取两只手里较小的那只(做"捏住/松开"的迟滞),
        // 接触点取"捏着并且离开关最近"的那只:开关在面板中央偏左,通常就是左手。
        val tightest = handsWithRatio.minOfOrNull { it.first }
        val nearest = handsWithRatio
            .filter { it.first <= HandModel.PINCH_START_RATIO }
            .mapNotNull { it.second.pinchPoint() }
            .minByOrNull { AntennaGeometry.distance(it, pivot) }
        if (switchGesture.update(nearest, tightest, pivot)) {
            val next = !ThereminSession.powerOn.value
            // 状态只有一个写入点:放到主线程改,渲染线程和面板不会同时写
            mainHandler.post { ThereminSession.powerOn.value = next }
            switchClick.play(next)
            Log.i(TAG, "power switch ${if (next) "ON" else "OFF"}")
        }
        return switchGesture.active
    }

    /** 加宽手势要的手部信息:掌心在**桌面坐标**里的位置 + 捏合比例。 */
    private fun widthHand(root: Entity, pose: HandPose): WidthHand? {
        val skeleton = HandSkeleton(
            jointMap(pose) { position ->
                val local = root.convertPositionFrom(position, null)
                Vec3(local.x, local.y, local.z)
            },
        )
        val palm = skeleton.palm ?: return null
        val pinch = skeleton.pinchRatio() ?: return null
        return WidthHand(palm, pinch)
    }

    /**
     * 双手抓桌:两只手同时握拳、并且都靠近桌面时进入抓取。
     * 抓取期间,桌面跟随双手中点平移(高度、距离、左右),并跟随两手连线的方向绕竖直轴转动;
     * 不做俯仰和侧倾,所以桌面始终与地面平行。
     */
    private fun updateGrab(refs: ThereminSceneRefs, data: HandTrackingData) {
        val root = refs.root ?: return
        val transform = root.components[TransformComponent::class.java] ?: return
        val leftPalm = globalPalm(data.left)
        val rightPalm = globalPalm(data.right)
        val leftSkeleton = data.left?.let { HandSkeleton(jointMap(it) { p -> Vec3(p.x, p.y, p.z) }) }
        val rightSkeleton = data.right?.let { HandSkeleton(jointMap(it) { p -> Vec3(p.x, p.y, p.z) }) }
        leftCurl = leftSkeleton?.curlRatio() ?: -1f
        rightCurl = rightSkeleton?.curlRatio() ?: -1f
        leftFist = leftSkeleton?.isFist() == true
        rightFist = rightSkeleton?.isFist() == true

        val table = transform.position
        tablePosition = table
        leftPalmPosition = leftPalm
        rightPalmPosition = rightPalm
        leftNear = leftPalm != null && isNearTable(leftPalm, table, 1f)
        rightNear = rightPalm != null && isNearTable(rightPalm, table, 1f)

        if (grabbing) {
            // 已经在抓:用更宽松的条件保持,连续几帧不满足才真正松开
            val holding = leftPalm != null && rightPalm != null &&
                isNearTable(leftPalm, table, GRAB_HOLD_REACH_SCALE) &&
                isNearTable(rightPalm, table, GRAB_HOLD_REACH_SCALE) &&
                leftCurl in 0f..HandModel.FIST_RELEASE_RATIO && rightCurl in 0f..HandModel.FIST_RELEASE_RATIO
            releaseFrames = if (holding) 0 else releaseFrames + 1
            if (releaseFrames >= GRAB_DEBOUNCE_FRAMES) {
                releaseGrab(refs)
                grabFrames = 0
            }
        } else {
            // 还没抓:两只手同时握拳并靠近桌面,连续几帧满足才开始抓
            val starting = leftFist && rightFist && leftNear && rightNear
            grabFrames = if (starting) grabFrames + 1 else 0
            if (grabFrames >= GRAB_DEBOUNCE_FRAMES) {
                grabbing = true
                releaseFrames = 0
                grabMid = Vector3(
                    (leftPalm!!.x + rightPalm!!.x) / 2f,
                    (leftPalm.y + rightPalm.y) / 2f,
                    (leftPalm.z + rightPalm.z) / 2f,
                )
                grabAngle = atan2(rightPalm.z - leftPalm.z, rightPalm.x - leftPalm.x)
                grabRigPosition = table
                // 桌子可能恢复成了上次调好的角度,所以从当前朝向起算,不要假设是 0。
                // 这里必须用 yawRadians:SDK 的 EulerAngles 是度,直接当弧度用会让桌子一抓就跳角度。
                grabRigYaw = yawRadians(transform.quaternion)
                refs.setGrabHighlight(true)
                Log.i(TAG, "grab start at y=${table.y} z=${table.z} yaw=$grabRigYaw")
            }
        }
        if (!grabbing) return

        val midX = (leftPalm!!.x + rightPalm!!.x) / 2f
        val midY = (leftPalm.y + rightPalm.y) / 2f
        val midZ = (leftPalm.z + rightPalm.z) / 2f
        val newPosition = Vector3(
            (grabRigPosition.x + midX - grabMid.x).coerceIn(-PlayPlacement.MAX_SIDE_M, PlayPlacement.MAX_SIDE_M),
            (grabRigPosition.y + midY - grabMid.y)
                .coerceIn(PlayPlacement.MIN_HEIGHT_M, PlayPlacement.MAX_HEIGHT_M),
            (grabRigPosition.z + midZ - grabMid.z)
                .coerceIn(-PlayPlacement.MAX_DISTANCE_M, -PlayPlacement.MIN_DISTANCE_M),
        )
        // 两手连线转了多少,桌子就跟着转多少(方向见 README:两手一前一后错开)。
        // 只有真的"拧"了才转,而且抓住的那一刻一定不转 —— 见 [grabYaw]。
        val handAngle = atan2(rightPalm.z - leftPalm.z, rightPalm.x - leftPalm.x)
        val yaw = grabYaw(grabRigYaw, grabAngle, handAngle)

        transform.setPosition(newPosition)
        transform.setQuaternion(Quat(Vector3(0f, 1f, 0f), yaw))
        refs.setColumnLength(newPosition.y - ThereminLayout.TABLE_TOP_THICKNESS - ThereminLayout.BASE_THICKNESS)
    }

    private fun releaseGrab(refs: ThereminSceneRefs) {
        if (!grabbing) return
        grabbing = false
        refs.setGrabHighlight(false)
        // 记住这次调好的位置,下次打开演奏 Stage 直接摆回来
        PlayPlacement.saveFrom(refs.root)
        Log.i(TAG, "grab end")
    }

    /** 手掌是否在桌面附近。[scale] 用来在抓取保持阶段放宽范围。 */
    private fun isNearTable(point: Vector3, table: Vector3, scale: Float): Boolean =
        abs(point.x - table.x) < GRAB_REACH_X_M * scale &&
            abs(point.z - table.z) < GRAB_REACH_Z_M * scale &&
            abs(point.y - table.y) < GRAB_REACH_Y_M * scale

    private fun globalPalm(pose: HandPose?): Vector3? {
        if (pose == null) return null
        val position = runCatching { pose[HandJoint.Index.PALM].position }.getOrNull() ?: return null
        return position.takeIf { it.isFinite() && it != Vector3.ZERO }
    }

    private fun updateVisuals(refs: ThereminSceneRefs, engine: ThereminEngine, showHands: Boolean) {
        // 手离琴太远时标记和测距线一起收起来,不要留一根横穿房间的线
        val pitchPoint = if (showHands) engine.pitchHandPoint?.takeIf { inHandRange(it) } else null
        // 参与音高的那一段测距线的终点:真实距离时就是手的最近点,轴模式时是它在测量轴上的投影
        val pitchFoot = if (pitchPoint != null) engine.pitchFootPoint else null
        // 左手不在音量环上方时标记照样显示(看得出偏到哪了),但测距连线收起来
        val volumePoint = if (showHands && !engine.autoVolume) engine.volumeHandPoint?.takeIf { inHandRange(it) } else null
        val volumeLineEnd = if (showHands && !engine.autoVolume && engine.volumeActive) {
            engine.volumeHandPoint?.takeIf { inHandRange(it) }
        } else {
            null
        }
        refs.rightMarkerAt = placeMarker(refs.rightMarker, pitchPoint, refs.rightMarkerAt)
        refs.leftMarkerAt = placeMarker(refs.leftMarker, volumePoint, refs.leftMarkerAt)
        refs.pitchLineKey = placeSegment(
            refs.pitchLine,
            if (pitchPoint != null) engine.pitchContact else null,
            if (pitchPoint != null) pitchFoot else null,
            refs.pitchLineKey,
        )
        // 轴模式:再画一条从测量轴垂到手的线。它不参与音高计算,颜色和粗细都比主测距线弱。
        val auxVisible = pitchPoint != null && engine.pitchHasPerpendicular
        refs.pitchAuxLineKey = placeSegment(
            refs.pitchAuxLine,
            if (auxVisible) pitchFoot else null,
            if (auxVisible) pitchPoint else null,
            refs.pitchAuxLineKey,
            radius = ThereminLayout.LINE_RADIUS * AUX_LINE_RADIUS_SCALE,
        )
        refs.volumeLineKey = placeSegment(
            refs.volumeLine,
            if (volumeLineEnd != null) engine.volumeContact else null,
            volumeLineEnd,
            refs.volumeLineKey,
        )
        updatePitchRuler(refs, engine, showHands)
    }

    /** 手(或手上的某个点)是否在"看得见"的范围内:离开琴太远就不画标记、测距线和标尺。 */
    private fun inHandRange(point: Vec3): Boolean =
        AntennaGeometry.distance(point, ThereminLayout.cabinetCenter) < ThereminLayout.HAND_VISIBLE_RANGE_M

    /**
     * 音高标尺:把当前音域里每个标准音的位置画成刻度,贴在"参与音高的测距线"上。
     *
     * 音高只由量出来的那段距离决定,所以每个标准音在这根线上有确定的位置 ——
     * 刻度只画到手的投影点为止,于是手停在哪一格、就是哪个音;更低的音在另一侧,不画。
     * 真实距离时这根线连到手;X 轴 / Y 轴模式下它就是沿桌面 X / Y 轴的那一段(垂线不在上面)。
     * 关掉开关、简单演奏或手不在场时整排刻度一起收起来。
     */
    private fun updatePitchRuler(refs: ThereminSceneRefs, engine: ThereminEngine, showHands: Boolean) {
        val ruler = refs.ruler
        val hand = if (showHands) engine.pitchHandPoint else null
        val foot = if (showHands) engine.pitchFootPoint else null
        val inRange = hand != null && foot != null && inHandRange(hand)
        // 简单演奏时音高已经不看距离了,标尺会误导,整排收起
        val simplePlay = ThereminSession.rhythmLesson || (ThereminSession.gameMode.value &&
            ThereminSession.gamePlayMode.value == GamePlayMode.SIMPLE)
        if (!ThereminSession.pitchRuler.value || simplePlay || !inRange) {
            if (ruler.visible > 0) ruler.hide()
            ruler.lineKey = Long.MIN_VALUE
            return
        }

        val contact = engine.pitchContact
        val point = foot!!
        val dx = point.x - contact.x
        val dy = point.y - contact.y
        val dz = point.z - contact.z
        val length = sqrt(dx * dx + dy * dy + dz * dz)
        if (length < MIN_RULER_LENGTH_M) {
            if (ruler.visible > 0) ruler.hide()
            return
        }

        // 音域或线性度变了才重算刻度:位置要重新反解,刻度的长短也可能变
        val intro = ThereminSession.guide.value?.simplified == true
        val low = if (intro) FirstLesson.LOW else ThereminSession.lowMidi.value
        val high = if (intro) FirstLesson.HIGH else ThereminSession.highMidi.value
        val key = rulerKey(engine.circuit, low, high)
        if (key != ruler.marksKey) {
            ruler.marksKey = key
            ruler.applyMarks(
                PitchRuler.marks(
                    engine.circuit,
                    low, high,
                ),
            )
        }

        // 尺子原点在天线最近点,局部 +Y 指向手;方向没变就不重写 Transform
        val lineKey = keyOf(point, contact)
        if (lineKey != ruler.lineKey) {
            ruler.lineKey = lineKey
            ruler.root?.components[TransformComponent::class.java]?.apply {
                setPosition(Vector3(contact.x, contact.y, contact.z))
                setQuaternion(lineQuaternion(dx, dy, dz, length))
            }
        }
        ruler.showUpTo(length)
    }

    /** 刻度只跟音域和线性度有关;它们没变就不用重新反解距离。 */
    private fun rulerKey(circuit: ThereminCircuit, low: Int, high: Int): Long {
        var hash = low * 1000L + high
        hash = hash * 31 + (circuit.softeningM * 1000.0).toLong()
        return hash
    }

    /** 把手标记放到"手上离天线最近的点";手不在场或离得太远时隐藏。返回新的缓存位置。 */
    private fun placeMarker(marker: Entity?, hand: Vec3?, last: Vec3?): Vec3? {
        if (marker == null) return null
        val visible = hand != null && inHandRange(hand)
        if (!visible) {
            if (marker.enabled) marker.enabled = false
            return null
        }
        if (!marker.enabled) marker.enabled = true
        if (last != null && AntennaGeometry.distance(hand!!, last) < MOVE_EPSILON_M) return last
        marker.components[TransformComponent::class.java]?.setPosition(Vector3(hand!!.x, hand.y, hand.z))
        return hand
    }

    /**
     * 把一根单位高度的细圆柱拉成 [from] → [to] 的线段;任一端是 null、或者线段短得看不见时把线收起来。
     * 返回新的缓存键,端点没动就不重写 Transform(每帧都会调用)。
     */
    private fun placeSegment(
        line: Entity?,
        from: Vec3?,
        to: Vec3?,
        lastKey: Long,
        radius: Float = ThereminLayout.LINE_RADIUS,
    ): Long {
        if (line == null) return Long.MIN_VALUE
        if (from == null || to == null) {
            if (line.enabled) line.enabled = false
            return Long.MIN_VALUE
        }
        val dx = to.x - from.x
        val dy = to.y - from.y
        val dz = to.z - from.z
        val length = sqrt(dx * dx + dy * dy + dz * dz)
        if (length < 1e-4f) {
            if (line.enabled) line.enabled = false
            return Long.MIN_VALUE
        }
        if (!line.enabled) line.enabled = true

        val key = keyOf(from, to)
        if (key == lastKey) return lastKey
        val transform = line.components[TransformComponent::class.java] ?: return lastKey

        transform.setPosition(
            Vector3((from.x + to.x) / 2f, (from.y + to.y) / 2f, (from.z + to.z) / 2f)
        )
        transform.setScaleVector(Vector3(radius, length, radius))
        transform.setQuaternion(lineQuaternion(dx, dy, dz, length))
        return key
    }

    /**
     * 把默认沿 +Y 的单位圆柱转到"从天线指向手"的方向:
     * 旋转轴 = Y × 方向,角度 = 两者夹角。音高标尺的尺子用的是同一个朝向。
     */
    private fun lineQuaternion(dx: Float, dy: Float, dz: Float, length: Float): Quat {
        val ux = dx / length
        val uz = dz / length
        val dot = (dy / length).coerceIn(-1f, 1f)
        return when {
            dot > 0.99999f -> Quat()
            dot < -0.99999f -> Quat(Vector3(1f, 0f, 0f), PI.toFloat())
            else -> Quat(Vector3(uz, 0f, -ux), acos(dot))
        }
    }

    private fun keyOf(a: Vec3, b: Vec3): Long {
        fun q(v: Float): Long = (v * 2000f).toLong()
        var h = 17L
        h = h * 31 + q(a.x)
        h = h * 31 + q(a.y)
        h = h * 31 + q(a.z)
        h = h * 31 + q(b.x)
        h = h * 31 + q(b.y)
        h = h * 31 + q(b.z)
        return h
    }

    private fun publish(engine: ThereminEngine, realHands: Boolean, provider: HandTrackingProvider?) {
        val telemetry = engine.telemetry()
        val source = when {
            realHands -> "裸手"
            ThereminSession.demoEnabled.value && !ThereminSession.stageOpen.value -> "虚拟手"
            else -> "无"
        }
        val status = if (provider == null) "未启动" else "${provider.supportState} / ${provider.state}"
        mainHandler.post {
            ThereminSession.telemetry.value = telemetry
            ThereminSession.handSource.value = source
            ThereminSession.trackingStatus.value = status
        }
        if (time >= nextLogAt) {
            nextLogAt = time + LOG_INTERVAL_S
            // raw = 手的位置对应的连续音高(没吸附时听到的就是它);snap 打开时 beat 会被换成最近的标准音,
            // 真机上直接对比这两个数就能确认吸附有没有在起作用。
            val rawBeat = engine.circuit.beatHz(engine.pitchDistanceM.toDouble())
            Log.i(
                TAG,
                String.format(
                    Locale.US,
                    "source=%s timbre=%s power=%b snap=%b beat=%.1fHz raw=%.1fHz gain=%.2f pitch=%.3fm volume=%.3fm above=%b tracking=%s " +
                        "curl=%.2f/%.2f fist=%b/%b near=%b/%b grab=%b table=%s palmL=%s palmR=%s",
                    source,
                    ThereminSession.timbre.value.name,
                    ThereminSession.powerOn.value,
                    engine.pitchSnap,
                    telemetry.beatHz,
                    rawBeat,
                    telemetry.volumeGain,
                    telemetry.pitchDistanceM,
                    telemetry.volumeDistanceM,
                    telemetry.volumeInRange,
                    status,
                    leftCurl,
                    rightCurl,
                    leftFist,
                    rightFist,
                    leftNear,
                    rightNear,
                    grabbing,
                    formatVector(tablePosition),
                    formatVector(leftPalmPosition),
                    formatVector(rightPalmPosition),
                ),
            )
        }
    }

    private fun formatVector(v: Vector3?): String =
        if (v == null) "-" else String.format(Locale.US, "(%.2f,%.2f,%.2f)", v.x, v.y, v.z)

    private companion object {
        const val TAG = "Theremin"

        /**
         * 遥测发布间隔:30 Hz,和示波器面板(33 ms)与游戏快照对齐。
         * 原来是 100 ms,演奏面板的大音名/音分/音量条会比示波器慢半拍,
         * 同一只手在两块面板上显示不同时刻的读数。
         */
        const val TELEMETRY_INTERVAL_S = 0.033f
        const val LOG_INTERVAL_S = 0.5f
        const val MOVE_EPSILON_M = 0.0005f

        /** 连线短到几乎没有时不画音高标尺(会退化成一根竖线)。 */
        const val MIN_RULER_LENGTH_M = 0.002f

        /** 轴模式那条"不参与音高"的垂线比主测距线细多少。 */
        const val AUX_LINE_RADIUS_SCALE = 0.6f

        const val GRAB_REACH_X_M = 0.60f
        const val GRAB_REACH_Z_M = 0.60f
        const val GRAB_REACH_Y_M = 0.30f

        /** 演示时允许超出录音音域多少个半音。 */
        const val DEMO_SAMPLE_MARGIN = 2

        /** 抓取保持阶段,判定范围放大的倍数。 */
        const val GRAB_HOLD_REACH_SCALE = 1.3f

        /** 低于这个频率不算出声(和面板上音高读数的门限一致)。 */
        const val MIN_SCOPE_HZ = 20.0

        /** 开始抓取和松手都要连续满足这么多帧才生效(防抖)。 */
        const val GRAB_DEBOUNCE_FRAMES = 3
    }
}
