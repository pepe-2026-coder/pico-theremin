package com.example.theremin.content

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Path
import android.graphics.Typeface
import com.pico.spatial.core.ecs.resource.TextureResource
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin
import kotlin.random.Random

/**
 * 程序生成的贴图:木纹和前面板印字。
 * 都是用 Canvas 画出来的位图,不依赖任何图片资源;改尺寸、改字样只需要改这里的代码。
 */
internal object ThereminTextures {

    /** 前面板上要印字的位置(米)。坐标原点在面板中心,+X 向右,+Y 向上。 */
    data class PanelPrint(
        val width: Float,
        val height: Float,
        val knobX: FloatArray,
        val knobLabels: List<String>,
        val switchX: Float,
        val ledX: Float,
    )

    /**
     * 木纹:接近白色的底色上画深色条纹,乘上材质的底色就是木色,所以一张贴图可以配几种木头颜色。
     * 条纹沿贴图的 U 方向(左右)。
     */
    fun wood(seed: Int): TextureResource = TextureResource.create(woodBitmap(seed))

    /** 前面板:黑底,旋钮周围的刻度、旋钮下方的名称、开关和指示灯的名称、顶部的一行字。 */
    fun frontPanel(print: PanelPrint): TextureResource = TextureResource.create(frontPanelBitmap(print))

    private fun woodBitmap(seed: Int): Bitmap {
        val width = 1024
        val height = 512
        val random = Random(seed)
        val bitmap = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bitmap)
        canvas.drawColor(Color.rgb(240, 236, 230))

        val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE
            strokeCap = Paint.Cap.ROUND
        }
        val dark = Color.rgb(48, 28, 14)
        // 一条沿左右方向的波浪线:两端的相位相同,画出去以后相邻的线不会交叉
        fun streak(y: Float, amplitude: Float, wavelength: Float, phase: Float, thickness: Float, alpha: Int) {
            paint.color = dark
            paint.alpha = alpha
            paint.strokeWidth = thickness
            val path = Path()
            var x = -24f
            path.moveTo(x, y + amplitude * sin(phase))
            while (x < width + 24f) {
                x += 24f
                path.lineTo(x, y + amplitude * sin(x / wavelength * 2f * PI.toFloat() + phase))
            }
            canvas.drawPath(path, paint)
        }

        // 宽而淡的色带:年轮
        repeat(18) {
            streak(
                y = random.nextFloat() * height,
                amplitude = 6f + random.nextFloat() * 14f,
                wavelength = 700f + random.nextFloat() * 900f,
                phase = random.nextFloat() * 2f * PI.toFloat(),
                thickness = 10f + random.nextFloat() * 34f,
                alpha = 8 + random.nextInt(10),
            )
        }
        // 细密的木纤维
        repeat(440) {
            streak(
                y = random.nextFloat() * height,
                amplitude = 1.5f + random.nextFloat() * 5f,
                wavelength = 260f + random.nextFloat() * 700f,
                phase = random.nextFloat() * 2f * PI.toFloat(),
                thickness = 0.6f + random.nextFloat() * 1.6f,
                alpha = 10 + random.nextInt(38),
            )
        }
        // 零星的深色导管
        repeat(280) {
            val x = random.nextFloat() * width
            val y = random.nextFloat() * height
            paint.color = dark
            paint.alpha = 40 + random.nextInt(50)
            paint.strokeWidth = 1f + random.nextFloat() * 0.8f
            canvas.drawLine(x, y, x + 10f + random.nextFloat() * 46f, y + random.nextFloat() * 2f - 1f, paint)
        }
        return bitmap
    }

    private fun frontPanelBitmap(print: PanelPrint): Bitmap {
        // 每米约 4300 像素:面板宽 0.476 米时贴图宽 2048,凑近看文字也是清楚的
        val scale = 4300f
        val width = (print.width * scale).toInt()
        val height = (print.height * scale).toInt()
        val bitmap = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bitmap)
        canvas.drawColor(PANEL_BLACK)
        fun px(x: Float) = (x + print.width / 2f) * scale
        fun py(y: Float) = (print.height / 2f - y) * scale

        val ivory = Color.rgb(224, 216, 192)
        val line = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE
            color = ivory
            strokeCap = Paint.Cap.BUTT
        }
        val text = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = ivory
            textAlign = Paint.Align.CENTER
            typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
            letterSpacing = 0.14f
        }

        // 四周一圈细线
        line.alpha = 110
        line.strokeWidth = 1.3f
        val inset = 0.0025f
        canvas.drawRect(
            px(-print.width / 2f + inset),
            py(print.height / 2f - inset),
            px(print.width / 2f - inset),
            py(-print.height / 2f + inset),
            line,
        )

        // 每个旋钮:一圈刻度(-135° 到 +135°,0° 朝上)+ 下方的名称
        val tickCount = 11
        for (i in print.knobX.indices) {
            val x = print.knobX[i]
            for (t in 0 until tickCount) {
                val angle = (-135f + t * 270f / (tickCount - 1)) * PI.toFloat() / 180f
                val major = t == 0 || t == tickCount - 1 || t == tickCount / 2
                val inner = 0.0158f
                val outer = if (major) 0.0198f else 0.0182f
                line.alpha = if (major) 235 else 170
                line.strokeWidth = if (major) 2.6f else 1.9f
                canvas.drawLine(
                    px(x + sin(angle) * inner),
                    py(cos(angle) * inner),
                    px(x + sin(angle) * outer),
                    py(cos(angle) * outer),
                    line,
                )
            }
            text.alpha = 235
            text.textSize = 0.0052f * scale
            canvas.drawText(print.knobLabels[i], px(x), py(-0.0246f), text)
        }

        // 开关和指示灯的名称
        text.alpha = 200
        text.textSize = 0.0034f * scale
        canvas.drawText("POWER", px(print.switchX), py(-0.0175f), text)
        canvas.drawText("ON", px(print.ledX), py(-0.0175f), text)

        // 顶部:一行字,两侧各一条细线
        val topY = 0.0262f
        text.alpha = 235
        text.textSize = 0.0036f * scale
        text.letterSpacing = 0.32f
        canvas.drawText("THEREMIN", px(0f), py(topY - 0.0013f), text)
        line.alpha = 150
        line.strokeWidth = 1.3f
        canvas.drawLine(px(-0.034f), py(topY), px(-0.017f), py(topY), line)
        canvas.drawLine(px(0.017f), py(topY), px(0.034f), py(topY), line)

        return bitmap
    }

    private val PANEL_BLACK = Color.rgb(30, 30, 33)
}
