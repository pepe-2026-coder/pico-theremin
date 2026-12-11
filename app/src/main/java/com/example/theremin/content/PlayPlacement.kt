package com.example.theremin.content

import android.content.Context
import android.content.SharedPreferences
import android.util.Log
import com.pico.spatial.core.ecs.Entity
import com.pico.spatial.core.ecs.TransformComponent
import kotlin.math.PI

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

/** 把角度收进 (−π, π]。 */
fun normalizeYaw(angle: Float): Float {
    var a = angle % TWO_PI
    if (a > PI.toFloat()) a -= TWO_PI
    if (a <= -PI.toFloat()) a += TWO_PI
    return a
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

    private const val TAG = "Theremin"
    private const val PREFS = "theremin"
    private const val KEY_TABLE_POSE = "playTablePose"

    @Volatile
    private var appContext: Context? = null

    /** 由 Application 在启动时装上,之后 [load] / [save] 都能用。 */
    fun install(context: Context) {
        appContext = context.applicationContext
    }

    /** 上次演奏时小桌的摆放;没有记录或者记录坏了返回 null(调用方用默认值)。 */
    fun load(): TablePose? {
        val raw = prefs()?.getString(KEY_TABLE_POSE, null) ?: return null
        return parseTablePose(raw)
    }

    fun save(pose: TablePose) {
        val prefs = prefs()
        if (prefs == null) {
            Log.w(TAG, "no context; table pose not saved")
            return
        }
        prefs.edit().putString(KEY_TABLE_POSE, formatTablePose(pose.sanitized())).apply()
    }

    /** 把场景里这张桌子现在的实际变换记下来(抓完桌、结束演奏时调用)。 */
    fun saveFrom(root: Entity?) {
        val transform = root?.components[TransformComponent::class.java] ?: return
        val position = transform.position
        save(TablePose(position.x, position.y, position.z, transform.quaternion.toEulerAngles().yaw))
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
