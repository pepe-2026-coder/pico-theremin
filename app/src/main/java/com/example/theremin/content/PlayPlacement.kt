package com.example.theremin.content

import android.content.Context
import android.content.SharedPreferences
import android.util.Log
import com.pico.spatial.core.ecs.Entity
import com.pico.spatial.core.ecs.TransformComponent
import com.example.theremin.audio.PitchRange
import com.example.theremin.engine.PitchControlMode
import com.example.theremin.engine.ThereminLayout
import com.example.theremin.game.GameDifficulty
import com.example.theremin.game.GameSpeed
import com.example.theremin.game.GamePlayMode
import com.pico.spatial.core.math.EulerAngles
import com.pico.spatial.core.math.Quat
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.sign

private const val TWO_PI = (2.0 * PI).toFloat()

/**
 * 演奏小桌的摆放:相对 Stage 原点的位置和绕竖直轴的朝向(弧度)。
 *
 * Stage 每次打开都会重新对齐到用户身上(原点是用户双脚,−Z 是用户当时的正前方),
 * 所以这个相对位姿下次演奏时仍然成立,可以直接恢复。
 *
 * 位置用 [z] 存(−Z 在身前),读的时候用 [distanceM] 更直观。
 */
data class TablePose(val x: Float, val y: Float, val z: Float, val yaw: Float) {
    /** 桌面中心离用户双脚的水平距离(米)。 */
    val distanceM: Float get() = -z

    /** 桌面高度(米)。 */
    val heightM: Float get() = y

    /** 把非有限或者越界的值拉回可用范围(范围和双手抓桌时的限制一致)。 */
    fun sanitized(): TablePose = TablePose(
        x = finiteOr(x, 0f).coerceIn(-PlayPlacement.MAX_SIDE_M, PlayPlacement.MAX_SIDE_M),
        y = finiteOr(y, PlayPlacement.MIN_HEIGHT_M).coerceIn(PlayPlacement.MIN_HEIGHT_M, PlayPlacement.MAX_HEIGHT_M),
        z = finiteOr(z, -PlayPlacement.MAX_DISTANCE_M)
            .coerceIn(-PlayPlacement.MAX_DISTANCE_M, -PlayPlacement.MIN_DISTANCE_M),
        yaw = normalizeYaw(finiteOr(yaw, 0f)),
    )
}

/**
 * 从四元数里读出绕竖直轴的朝向,单位**弧度**。
 *
 * 坑:SDK 的 [Quat] 构造和 `setQuaternion` 都用弧度,但 [EulerAngles] 的 yaw 是**度**。
 * 把 `toEulerAngles().yaw` 直接塞回 `Quat(axis, angle)` 会放大约 57.3 倍 ——
 * 抓一次桌就跳一个角度,存下来的朝向也是错的。所以朝向只在这里取,并统一换成弧度。
 */
internal fun yawRadians(quaternion: Quat): Float =
    EulerAngles.degreeToRadian(quaternion.toEulerAngles().yaw)

/** 把角度收进 (−π, π]。 */
fun normalizeYaw(angle: Float): Float {
    var a = angle % TWO_PI
    if (a > PI.toFloat()) a -= TWO_PI
    if (a <= -PI.toFloat()) a += TWO_PI
    return a
}

/** 抓桌时,两手连线转过这个角度以内不转桌子(弧度,约 3°)。 */
const val GRAB_ROTATE_DEADZONE_RAD = 0.05f

/**
 * 抓桌期间桌子的朝向(弧度):以抓住那一刻为基准,两只手拧了多少,桌子就转多少。
 *
 * [rigYaw] 是抓取开始时的朝向,[grabAngle] 是那一刻两手连线的水平角度,
 * [handAngle] 是当前两手连线的水平角度。刚抓住时后两个相同,结果正好是 [rigYaw] ——
 * 抓住的瞬间桌子不转;之后手往哪拧,桌子才往哪转。
 *
 * 死区 [GRAB_ROTATE_DEADZONE_RAD] 吃掉手部追踪的几度抖动:挪高度、拉距离时两只手不会完全同步,
 * 连线会飘一点点,桌子不该跟着歪。过了死区就按剩余角度连续转,不会卡住。
 */
internal fun grabYaw(rigYaw: Float, grabAngle: Float, handAngle: Float): Float {
    val twist = normalizeYaw(handAngle - grabAngle)
    if (abs(twist) <= GRAB_ROTATE_DEADZONE_RAD) return normalizeYaw(rigYaw)
    return normalizeYaw(rigYaw - (twist - sign(twist) * GRAB_ROTATE_DEADZONE_RAD))
}

private fun finiteOr(value: Float, fallback: Float): Float = if (value.isFinite()) value else fallback

/**
 * 记住用户调好的小桌摆放,下次打开演奏 Stage 直接摆回这里。
 *
 * 第一次演奏用 [PlayStage] 里的默认值;用户用双手抓桌调过之后(或者中途结束演奏),
 * 就在 `theremin` 的 SharedPreferences 里留一份,以后不用再每次把桌子拉到身前。
 */
object PlayPlacement {
    /** 抓桌时允许的高度范围(米)。 */
    const val MIN_HEIGHT_M = 0.45f
    const val MAX_HEIGHT_M = 1.60f

    /** 抓桌时允许的距离范围(米),[TablePose.distanceM] 为正。 */
    const val MIN_DISTANCE_M = 0.20f
    const val MAX_DISTANCE_M = 1.00f

    /** 抓桌时允许的左右范围(米)。 */
    const val MAX_SIDE_M = 0.80f

    /**
     * 乐器宽度的默认倍数:1 就是原来那台的宽度。
     * 原来那台对成年人来说偏窄(两根天线只隔 0.57 米),默认就宽 25%,用户还能双手捏着边继续拉。
     */
    const val DEFAULT_STRETCH = 1.25f

    private const val TAG = "Theremin"
    private const val PREFS = "theremin"

    /** 乐器宽度倍数(1–[ThereminLayout.MAX_STRETCH])。 */
    private const val KEY_INSTRUMENT_STRETCH = "instrumentStretch"

    /** 当前记录的键:yaw 是弧度,和 `Quat` 一致。 */
    private const val KEY_TABLE_POSE = "playTablePose2"

    /**
     * 已废弃的旧键:以前演奏 Stage 可以切成虚拟剧院。
     * 现在演奏背景固定是真实房间,启动时把这条记录清掉,免得设置里留着没人读的旧值。
     */
    private const val KEY_VIRTUAL_ENVIRONMENT_OBSOLETE = "playVirtualEnvironment"

    /** 音高控制方式(真实距离 / X 轴 / Y 轴)。 */
    private const val KEY_PITCH_CONTROL_MODE = "pitchControlMode"

    /** 音高吸附(打开后音高吸到最近的半音)。 */
    private const val KEY_PITCH_SNAP = "pitchSnap"

    // ───── 会话设置 ─────
    // 这些是"用户改过就该记住"的设置。以前音域、曲目、线性度、明亮度、音高标尺、自动演示、
    // 游戏难度和演奏模式全都只在进程内,重启就回默认 —— 用户会以为"设置没保存",反复重调。
    private const val KEY_LOW_MIDI = "lowMidi"
    private const val KEY_HIGH_MIDI = "highMidi"
    private const val KEY_SOFTENING = "softening"
    private const val KEY_BRIGHTNESS = "brightness"
    private const val KEY_PITCH_RULER = "pitchRuler"
    private const val KEY_DEMO_ENABLED = "demoEnabled"
    private const val KEY_SONG_ID = "songId"
    private const val KEY_GAME_DIFFICULTY = "gameDifficulty"
    private const val KEY_GAME_PLAY_MODE = "gamePlayMode"

    /** 旧记录的键:yaw 当时把 SDK 的度数直接当弧度用了,朝向不可信,只拿回位置和高度。 */
    private const val KEY_TABLE_POSE_LEGACY = "playTablePose"

    @Volatile
    private var appContext: Context? = null

    /** 由 Application 在启动时装上,之后 [load] / [save] 都能用。 */
    fun install(context: Context) {
        appContext = context.applicationContext
    }

    /** 上次演奏时小桌的摆放;没有记录或者记录坏了返回 null(调用方用默认值)。 */
    fun load(): TablePose? {
        val prefs = prefs() ?: return null
        prefs.getString(KEY_TABLE_POSE, null)?.let { raw ->
            parseTablePose(raw)?.let { return it }
        }
        // 旧记录:位置、高度仍然有效,但朝向是"度数当弧度"算出来的,只能先摆正(0),让用户重新转
        val legacy = prefs.getString(KEY_TABLE_POSE_LEGACY, null)?.let { parseTablePose(it) } ?: return null
        val migrated = legacy.copy(yaw = 0f).sanitized()
        save(migrated)
        prefs.edit().remove(KEY_TABLE_POSE_LEGACY).apply()
        Log.i(TAG, "migrated legacy table pose, yaw reset to 0")
        return migrated
    }

    /** 上次调好的乐器宽度倍数;没有记录或者坏了用 [DEFAULT_STRETCH]。 */
    fun loadStretch(): Float {
        val raw = prefs()?.getFloat(KEY_INSTRUMENT_STRETCH, DEFAULT_STRETCH) ?: DEFAULT_STRETCH
        return ThereminLayout.clampStretch(raw)
    }

    fun saveStretch(stretch: Float) {
        val prefs = prefs()
        if (prefs == null) {
            Log.w(TAG, "no context; instrument stretch not saved")
            return
        }
        prefs.edit().putFloat(KEY_INSTRUMENT_STRETCH, ThereminLayout.clampStretch(stretch)).apply()
    }

    /**
     * 上次选的音高控制方式;没有记录、或者记录里是一个已经删掉的枚举名,
     * 都回到默认的「真实距离」,不能因为一个坏字符串就让设置页读不出来。
     */
    fun loadPitchControlMode(): PitchControlMode {
        val raw = prefs()?.getString(KEY_PITCH_CONTROL_MODE, null) ?: return PitchControlMode.DEFAULT
        return runCatching { PitchControlMode.valueOf(raw) }.getOrDefault(PitchControlMode.DEFAULT)
    }

    fun savePitchControlMode(mode: PitchControlMode) {
        val prefs = prefs()
        if (prefs == null) {
            Log.w(TAG, "no context; pitch control mode not saved")
            return
        }
        prefs.edit().putString(KEY_PITCH_CONTROL_MODE, mode.name).apply()
    }

    /** 上次选的音高吸附开关;没有记录默认关(保持原来的连续音高)。 */
    fun loadPitchSnap(): Boolean = prefs()?.getBoolean(KEY_PITCH_SNAP, false) ?: false

    fun savePitchSnap(on: Boolean) {
        val prefs = prefs()
        if (prefs == null) {
            Log.w(TAG, "no context; pitch snap not saved")
            return
        }
        prefs.edit().putBoolean(KEY_PITCH_SNAP, on).apply()
    }

    fun save(pose: TablePose) {
        val prefs = prefs()
        if (prefs == null) {
            Log.w(TAG, "no context; table pose not saved")
            return
        }
        prefs.edit().putString(KEY_TABLE_POSE, formatTablePose(pose.sanitized())).apply()
    }

    /**
     * 启动时把上次的设置恢复进 [ThereminSession];没有记录或者值不合法就用当前默认。
     *
     * 和桌子位姿/宽度/环境这些"场景设置"分开存,但都在同一个 `theremin` SharedPreferences 里。
     * 音域用 [PitchRange.clampLow] 校一遍:手改过的值、旧版本写坏的值都不会把琴顶到音域外。
     */
    fun restoreSession() {
        val p = prefs() ?: return
        // 新剧院单独存偏好，避免原先的四面台用户未经选择就进入全包围场景。
        ThereminSession.mrMode.value = p.getBoolean("mrMode", !p.getBoolean("moonHall", false))
        ThereminSession.singleHand.value = p.getBoolean("singleHand", false)
        ThereminSession.gameSpeed.value = GameSpeed.entries.firstOrNull { it.name == p.getString("gameSpeed", null) }
            ?: GameSpeed.NORMAL
        ThereminSession.reduceJuice.value = p.getBoolean("reduceJuice", false)
        ThereminSession.view.value = PlayView.entries.firstOrNull { it.name == p.getString("playView", null) }
            ?: PlayView.LESSON
        if (p.contains(KEY_VIRTUAL_ENVIRONMENT_OBSOLETE)) {
            p.edit().remove(KEY_VIRTUAL_ENVIRONMENT_OBSOLETE).apply()
        }
        val (low, high) = PitchRange.clampLow(
            p.getInt(KEY_LOW_MIDI, ThereminSession.lowMidi.value),
            p.getInt(KEY_HIGH_MIDI, ThereminSession.highMidi.value),
        )
        ThereminSession.lowMidi.value = low
        ThereminSession.highMidi.value = high
        ThereminSession.softening.value =
            p.getFloat(KEY_SOFTENING, ThereminSession.softening.value).coerceIn(0f, 0.15f)
        ThereminSession.brightness.value =
            p.getFloat(KEY_BRIGHTNESS, ThereminSession.brightness.value).coerceIn(0f, 3f)
        ThereminSession.pitchRuler.value = p.getBoolean(KEY_PITCH_RULER, ThereminSession.pitchRuler.value)
        ThereminSession.demoEnabled.value = p.getBoolean(KEY_DEMO_ENABLED, ThereminSession.demoEnabled.value)
        p.getString(KEY_SONG_ID, null)?.let { ThereminSession.songId.value = it }
        p.getString(KEY_GAME_DIFFICULTY, null)
            ?.let { raw -> GameDifficulty.entries.firstOrNull { it.name == raw } }
            ?.let { ThereminSession.gameDifficulty.value = it }
        p.getString(KEY_GAME_PLAY_MODE, null)
            ?.let { raw -> GamePlayMode.entries.firstOrNull { it.name == raw } }
            ?.let { ThereminSession.gamePlayMode.value = it }
    }

    /**
     * 把当前的会话设置写回 SharedPreferences。
     *
     * 调用点:改设置时立刻存一份(音域/曲目/开关/难度/模式),离开 Stage 和窗口销毁时再兜底存一次。
     */
    fun saveSession() {
        prefs()?.edit()
            ?.putBoolean("mrMode", ThereminSession.mrMode.value)
            ?.remove("moonHall")
            ?.putBoolean("singleHand", ThereminSession.singleHand.value)
            ?.putString("gameSpeed", ThereminSession.gameSpeed.value.name)
            ?.putBoolean("reduceJuice", ThereminSession.reduceJuice.value)
            ?.putString("playView", ThereminSession.view.value.name)
            ?.putInt(KEY_LOW_MIDI, ThereminSession.lowMidi.value)
            ?.putInt(KEY_HIGH_MIDI, ThereminSession.highMidi.value)
            ?.putFloat(KEY_SOFTENING, ThereminSession.softening.value)
            ?.putFloat(KEY_BRIGHTNESS, ThereminSession.brightness.value)
            ?.putBoolean(KEY_PITCH_RULER, ThereminSession.pitchRuler.value)
            ?.putBoolean(KEY_DEMO_ENABLED, ThereminSession.demoEnabled.value)
            ?.putString(KEY_SONG_ID, ThereminSession.songId.value)
            ?.putString(KEY_GAME_DIFFICULTY, ThereminSession.gameDifficulty.value.name)
            ?.putString(KEY_GAME_PLAY_MODE, ThereminSession.gamePlayMode.value.name)
            ?.apply()
    }

    /** 把场景里这张桌子现在的实际变换记下来(抓完桌、结束演奏时调用)。 */
    fun saveFrom(root: Entity?) {
        val transform = root?.components[TransformComponent::class.java] ?: return
        val position = transform.position
        save(TablePose(position.x, position.y, position.z, yawRadians(transform.quaternion)))
    }

    /** 只比较同一首曲子、同一难度和演奏方式的成绩。 */
    fun bestScore(songId: String, difficulty: GameDifficulty, mode: GamePlayMode, score: Int = 0): Int {
        val key = ThereminSession.gameSpeed.value.recordKey(songId, difficulty, mode, ThereminSession.singleHand.value)
        val prefs = prefs() ?: return score
        val previous = prefs.getInt(key, 0)
        if (score > previous) prefs.edit().putInt(key, score).apply()
        return maxOf(previous, score)
    }

    private fun prefs(): SharedPreferences? =
        appContext?.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
}

internal fun formatTablePose(pose: TablePose): String =
    listOf(pose.x, pose.y, pose.z, pose.yaw).joinToString(",")

internal fun parseTablePose(raw: String): TablePose? {
    val values = raw.split(',').map { it.trim().toFloatOrNull() }
    if (values.size != 4 || values.any { it == null || !it.isFinite() }) return null
    val (x, y, z, yaw) = values.map { it!! }
    return TablePose(x, y, z, yaw).sanitized()
}
