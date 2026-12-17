package com.example.theremin.content

import android.graphics.Bitmap
import android.graphics.BlurMaskFilter
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Shader
import android.graphics.Typeface
import com.pico.spatial.core.ecs.resource.TextureResource
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.pow
import kotlin.math.sqrt

/**
 * 游戏跑道用的程序生成贴图(不依赖图片资源):
 *  - 跑道台面、拍线、延音尾迹和侧边刻纹；
 *  - 音符光晕条:横向中间亮、两端透明的柔边条(导轨、音符光晕用);
 *  - 径向光斑 / 星形爆闪 / 冲击环:打击闪光、光标柔光、扩散波纹;
 *  - 飘字与分数数字(白字 + 多层外发光)。
 *
 * 全部是 ARGB_8888 位图,alpha 直接进材质,配合 [com.pico.spatial.core.ecs.resource.BlendingMode]
 * 做半透明和叠加发光。贴图字形按正常阅读方向绘制。
 */
internal object RunwayTextures {

    /** 跑道台面:中央低对比度，两侧高亮。 */
    fun laneSurface(): TextureResource = TextureResource.create(laneSurfaceBitmap())

    /** 柔边发光条:横向中间亮、两端透明,用来给导轨/音符做光晕。 */
    fun softBar(): TextureResource = TextureResource.create(softBarBitmap())

    /** 径向白色光斑:打击闪光、光标光晕、判定线柔光。 */
    fun radialGlow(): TextureResource = TextureResource.create(radialGlowBitmap())

    /** 星形爆闪:中间一个亮核 + 八条放射光,用在"完美"的冲击瞬间。 */
    fun burstGlow(): TextureResource = TextureResource.create(burstGlowBitmap())

    /** 冲击环:一圈柔和的光环,用来做落在台面上的扩散波纹。 */
    fun rippleRing(): TextureResource = TextureResource.create(rippleRingBitmap())

    /** 各音级共用的延音贴图。 */
    fun noteBar(): TextureResource = TextureResource.create(noteBarBitmap())

    /**
     * 分数数字用的单字贴图(0-9、+);和飘字同一套字形,方便组合成 "+120"。
     * 这些贴图要在游戏运行中换给材质,必须转成 global,否则搭完场景就被资源回收关掉了
     * (setBaseColorTexture 会抛 "closed TextureResource")。
     */
    fun glyph(char: Char): TextTexture {
        val text = feedback(char.toString())
        text.texture.toGlobal()
        return text
    }

    /** 飘字:白字 + 柔和外发光,材质底色负责上色。 */
    fun feedback(text: String): TextTexture {
        val bitmap = feedbackBitmap(text)
        return TextTexture(TextureResource.create(bitmap), bitmap.width.toFloat() / bitmap.height)
    }

    /** 一张飘字贴图 + 宽高比(画正方形盒子时按它取尺寸,字才不变形)。 */
    data class TextTexture(val texture: TextureResource, val aspect: Float)

    // ───── 台面 ─────

    /** 深胡桃木和旧金镶边沿用控制台配色。静态纹理只在搭台时生成。 */
    private fun laneSurfaceBitmap(): Bitmap {
        val bmp = Bitmap.createBitmap(768, 1024, Bitmap.Config.ARGB_8888)
        val c = Canvas(bmp)
        val p = Paint(Paint.ANTI_ALIAS_FLAG)
        val wood = LinearGradient(0f, 0f, 768f, 0f, intArrayOf(
            0xff1c100b.toInt(), 0xff5e3d26.toInt(), 0xff291b12.toInt(),
            0xff291b12.toInt(), 0xff5e3d26.toInt(), 0xff1c100b.toInt()),
            floatArrayOf(0f, .055f, .12f, .88f, .945f, 1f), Shader.TileMode.CLAMP)
        p.shader = wood
        c.drawPaint(p)
        p.shader = null
        val random = kotlin.random.Random(1920)
        p.style = Paint.Style.STROKE
        repeat(220) {
            val x = random.nextFloat() * 76f
            val offset = if (it % 2 == 0) x else 768f - x
            val bend = random.nextFloat() * 30f - 15f
            p.color = if (it % 3 == 0) 0x19ffcf87 else 0x290d0704
            p.strokeWidth = random.nextFloat() * 2.7f + .6f
            c.drawPath(android.graphics.Path().apply {
                moveTo(offset, 0f)
                cubicTo(offset + bend, 450f, offset - bend, 650f, offset, 1024f)
            }, p)
        }
        // 中段如琴盒里的深色衬面，避开透视环境中复杂的纹理。
        p.style = Paint.Style.FILL
        p.shader = android.graphics.RadialGradient(384f, 438f, 570f,
            intArrayOf(0xff362921.toInt(), 0xff211b16.toInt(), 0xff110e0c.toInt()),
            floatArrayOf(0f,.62f,1f), Shader.TileMode.CLAMP)
        c.drawRect(59f, 0f, 709f, 1024f, p)
        p.shader = null
        repeat(18_000) {
            p.color = if (it % 2 == 0) 0x0bddbf8c else 0x18060201
            p.strokeWidth = 1.5f
            c.drawPoint(60f + random.nextFloat() * 648f, random.nextFloat() * 1024f, p)
        }
        val gilt = 0xffd5af6d.toInt()
        for (i in 1..15) {
            val y = 64f * i
            p.color = if (i % 4 == 0) 0x42c9a35c else 0x16c9a35c
            p.strokeWidth = if (i % 4 == 0) 2f else 1.5f
            c.drawLine(68f, y, 700f, y, p)
            if (i % 4 == 0) {
                p.color = 0x75c9a35c
                for (x in listOf(84f, 384f, 684f)) {
                    c.save()
                    c.rotate(45f, x, y)
                    c.drawRect(x-3.5f, y-3.5f, x+3.5f, y+3.5f, p)
                    c.restore()
                }
            }
        }
        for (side in 0..1) {
            c.save()
            if (side == 1) c.scale(-1f, 1f, 384f, 512f)
            p.shader = LinearGradient(9f, 0f, 24f, 0f,
                intArrayOf(0xff563619.toInt(), 0xffffdea0.toInt(), 0xffad8042.toInt(), 0xff5d3717.toInt()),
                null, Shader.TileMode.CLAMP)
            c.drawRect(9f, 0f, 24f, 1024f, p)
            p.shader = null
            p.color = gilt
            c.drawRect(56f, 0f, 59f, 1024f, p)
            p.color = 0x80c9a35c.toInt()
            c.drawRect(65f, 0f, 67f, 1024f, p)
            repeat(8) { i ->
                val y = i*128f+64f
                p.color = 0xffb3874b.toInt()
                c.drawOval(38f, y-52f, 41f, y-16f, p)
                c.drawOval(38f, y+16f, 41f, y+52f, p)
                p.style = Paint.Style.STROKE
                p.strokeWidth = 1.7f
                c.drawPath(android.graphics.Path().apply {
                    moveTo(40f,y-17f)
                    quadTo(54f,y,40f,y+17f)
                    quadTo(26f,y,40f,y-17f)
                }, p)
                p.style = Paint.Style.FILL
                p.color = gilt
                c.drawCircle(40f,y,2.6f,p)
            }
            c.restore()
        }
        return bmp
    }

    /** 延音沿用琴弦和琴桥的细线，中央保留音级色。 */
    private fun noteBarBitmap(): Bitmap {
        val bmp = Bitmap.createBitmap(128, 256, Bitmap.Config.ARGB_8888)
        val c = Canvas(bmp)
        val p = Paint(Paint.ANTI_ALIAS_FLAG)
        val stops = intArrayOf(63, 242, 242, 105, 105, 150, 198, 150, 105, 105, 242, 242, 63)
        p.shader = LinearGradient(0f, 0f, 128f, 0f, stops.map { Color.rgb(it,it,it) }.toIntArray(),
            floatArrayOf(0f,.055f,.10f,.13f,.25f,.46f,.5f,.54f,.75f,.87f,.90f,.945f,1f),
            Shader.TileMode.CLAMP)
        c.drawPaint(p)
        p.shader = null
        p.style = Paint.Style.STROKE
        p.strokeWidth = 4f
        p.color = 0xb0fff1cc.toInt()
        c.drawPath(android.graphics.Path().apply {
            moveTo(64f, 84f); lineTo(87f, 128f); lineTo(64f, 172f); lineTo(41f, 128f); close()
        }, p)
        return bmp
    }

    /** 谱架的拱形木雕与黄铜里拉琴。留出完整透明轮廓，避免遮住剧院。 */
    fun horizon(): TextureResource {
        val bmp = Bitmap.createBitmap(1024, 320, Bitmap.Config.ARGB_8888)
        val c = Canvas(bmp)
        val p = Paint(Paint.ANTI_ALIAS_FLAG)
        val brass = LinearGradient(0f, 32f, 0f, 298f,
            intArrayOf(0xff9f7039.toInt(), 0xfff1d19b.toInt(), 0xffb98b48.toInt(), 0xffedcb89.toInt(), 0xff815329.toInt()),
            null, Shader.TileMode.CLAMP)
        val panel = android.graphics.Path().apply {
            moveTo(48f, 320f)
            lineTo(48f, 243f)
            cubicTo(66f, 205f, 86f, 195f, 148f, 195f)
            cubicTo(328f, 195f, 321f, 162f, 372f, 144f)
            cubicTo(415f, 5f, 609f, 5f, 652f, 144f)
            cubicTo(703f, 162f, 696f, 195f, 876f, 195f)
            cubicTo(938f, 195f, 958f, 205f, 976f, 243f)
            lineTo(976f, 320f)
            close()
        }
        p.shader = LinearGradient(0f, 45f, 0f, 305f,
            intArrayOf(0xff271810.toInt(), 0xff513320.toInt(), 0xff311e13.toInt(), 0xff190f0a.toInt()),
            null, Shader.TileMode.CLAMP)
        c.drawPath(panel, p)
        p.shader = brass
        p.style = Paint.Style.STROKE
        p.strokeWidth = 6f
        c.drawPath(panel, p)
        c.save()
        c.scale(.975f, .946f, 512f, 315f)
        p.strokeWidth = 2f
        c.drawPath(panel, p)
        c.restore()

        p.shader = null
        p.style = Paint.Style.FILL
        p.color = 0xff211813.toInt()
        c.drawCircle(512f, 177f, 116f, p)
        p.shader = brass
        p.style = Paint.Style.STROKE
        for (radius in listOf(119f, 109f)) {
            p.strokeWidth = if (radius == 119f) 5f else 2f
            c.drawCircle(512f, 177f, radius, p)
        }
        p.strokeCap = Paint.Cap.ROUND
        // 里拉琴弦与琴枕
        p.strokeWidth = 3f
        for (n in -3..3) c.drawLine(512f+n*9f,144f,512f+n*9f,224f,p)
        p.strokeWidth = 7f
        c.drawLine(457f,144f,567f,144f,p)
        c.drawLine(478f,244f,546f,244f,p)
        for (side in 0..1) {
            c.save()
            if (side == 1) c.scale(-1f,1f,512f,160f)
            p.strokeWidth = 10f
            c.drawPath(android.graphics.Path().apply {
                moveTo(512f,228f)
                cubicTo(445f,228f,432f,190f,452f,153f)
                cubicTo(459f,138f,466f,121f,448f,113f)
                cubicTo(479f,115f,478f,140f,471f,159f)
                cubicTo(453f,201f,475f,225f,512f,228f)
            },p)
            p.strokeWidth = 4f
            c.drawPath(android.graphics.Path().apply {
                moveTo(99f,253f)
                cubicTo(222f,253f,293f,250f,373f,198f)
                cubicTo(355f,234f,300f,282f,261f,266f)
                cubicTo(226f,253f,254f,218f,270f,238f)
                quadTo(276f,248f,267f,249f)
            },p)
            p.strokeWidth = 2.5f
            c.drawLine(104f,267f,222f,267f,p)
            p.style = Paint.Style.FILL
            for (i in 0..3) {
                c.save()
                c.translate(304f+i*24f, 277f-i*10f)
                c.rotate(-30f-i*8f)
                c.drawOval(-16f,-4f,16f,4f,p)
                c.restore()
            }
            c.drawCircle(94f,253f,6f,p)
            p.style = Paint.Style.STROKE
            c.restore()
        }
        return TextureResource.create(bmp)
    }

    /** 分段的侧灯。贴图自带暗底和高光，随乐曲起伏时仍能看出厚度。 */
    fun lightKey(): TextureResource {
        val bmp = Bitmap.createBitmap(64, 128, Bitmap.Config.ARGB_8888)
        val c = Canvas(bmp)
        val p = Paint(Paint.ANTI_ALIAS_FLAG)
        p.shader = LinearGradient(0f, 0f, 0f, 128f,
            intArrayOf(0xff686868.toInt(), Color.WHITE, 0xff797979.toInt(), 0xff373737.toInt(), 0xff191919.toInt()),
            floatArrayOf(0f, .12f, .28f, .76f, 1f), Shader.TileMode.CLAMP)
        c.drawPaint(p)
        p.shader = null
        p.color = 0x9f231610.toInt()
        for (y in 28..124 step 20) c.drawRect(0f, y.toFloat(), 64f, y + 3f, p)
        return TextureResource.create(bmp)
    }

    /** 拍点扫线。中央只有细线，跑道两侧各有一个加亮的尖端。 */
    fun beatLine(): TextureResource {
        val bmp = Bitmap.createBitmap(512, 64, Bitmap.Config.ARGB_8888)
        val c = Canvas(bmp)
        val p = Paint(Paint.ANTI_ALIAS_FLAG)
        p.shader = LinearGradient(0f, 0f, 0f, 64f,
            intArrayOf(0x00000000, 0x38865f31, 0xaaf8d49c.toInt(), 0x38865f31, 0),
            floatArrayOf(0f,.41f,.50f,.59f,1f), Shader.TileMode.CLAMP)
        c.drawPaint(p)
        p.shader = null
        p.color = 0xffffe1a2.toInt()
        p.strokeWidth = 6f
        c.drawLine(0f, 32f, 38f, 32f, p)
        c.drawLine(474f, 32f, 512f, 32f, p)
        return TextureResource.create(bmp)
    }

    private fun softBarBitmap(): Bitmap {
        val width = 128
        val height = 24
        val bitmap = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
        val pixels = IntArray(width * height)
        for (y in 0 until height) {
            val v = y.toFloat() / (height - 1)
            val edgeY = (1f - abs(v - 0.5f) * 2f * 0.35f).coerceIn(0f, 1f)
            for (x in 0 until width) {
                val u = x.toFloat() / (width - 1)
                val d = abs(u - 0.5f) * 2f
                val alpha = ((1f - d * d).pow(1.4f) * 255f * edgeY).toInt().coerceIn(0, 255)
                pixels[y * width + x] = argb(alpha, 1f, 1f, 1f)
            }
        }
        bitmap.setPixels(pixels, 0, width, 0, 0, width, height)
        return bitmap
    }

    private fun radialGlowBitmap(): Bitmap {
        val size = 256
        val bitmap = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888)
        val pixels = IntArray(size * size)
        val center = (size - 1) / 2f
        for (y in 0 until size) {
            for (x in 0 until size) {
                val dx = (x - center) / center
                val dy = (y - center) / center
                val d = sqrt(dx * dx + dy * dy).coerceAtMost(1f)
                // 主体是平方衰减的柔光,中间再补一个很小的亮核,闪光才有"芯"
                val soft = (1f - d).pow(2.2f)
                val core = (1f - d).pow(10f) * 0.35f
                val alpha = ((soft + core).coerceAtMost(1f) * 255f).toInt().coerceIn(0, 255)
                pixels[y * size + x] = argb(alpha, 1f, 1f, 1f)
            }
        }
        bitmap.setPixels(pixels, 0, size, 0, 0, size, size)
        return bitmap
    }

    private fun burstGlowBitmap(): Bitmap {
        val size = 256
        val bitmap = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888)
        val pixels = IntArray(size * size)
        val center = (size - 1) / 2f
        for (y in 0 until size) {
            for (x in 0 until size) {
                val dx = (x - center) / center
                val dy = (y - center) / center
                val d = sqrt(dx * dx + dy * dy).coerceAtMost(1f)
                val theta = atan2(dy, dx)
                // 八条放射光:|cos(4θ)| 越接近 1 越亮,再压成尖刺
                val rays = abs(cos(4f * theta)).pow(24f)
                val base = (1f - d).pow(2f)
                val cross = abs(cos(2f * theta)).pow(40f) * (1f - d).pow(3f)
                val alpha = ((base * (0.20f + 0.85f * rays) + cross * 0.35f) * 255f)
                    .toInt().coerceIn(0, 255)
                pixels[y * size + x] = argb(alpha, 1f, 1f, 1f)
            }
        }
        bitmap.setPixels(pixels, 0, size, 0, 0, size, size)
        return bitmap
    }

    private fun rippleRingBitmap(): Bitmap {
        val size = 256
        val bitmap = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888)
        val pixels = IntArray(size * size)
        val center = (size - 1) / 2f
        for (y in 0 until size) {
            for (x in 0 until size) {
                val dx = (x - center) / center
                val dy = (y - center) / center
                val d = sqrt(dx * dx + dy * dy)
                // 半径 0.62 附近一圈最亮,往里往外迅速衰减
                val ring = exp(-((d - 0.62f) / 0.085f).pow(2f))
                val inner = exp(-((d - 0.40f) / 0.16f).pow(2f)) * 0.16f
                val alpha = ((ring + inner).coerceAtMost(1f) * 255f).toInt().coerceIn(0, 255)
                pixels[y * size + x] = argb(alpha, 1f, 1f, 1f)
            }
        }
        bitmap.setPixels(pixels, 0, size, 0, 0, size, size)
        return bitmap
    }

    // ───── 飘字 / 分数数字 ─────

    /**
     * 飘字贴图:白字 + 两层外发光 + 一点暗边,材质底色负责上色。
     *
     * 注意:盒子的正面就是按贴图原样显示的(不镜像、不转),所以字直接画正。
     * 之前在这里转过 180° 预补偿,结果游戏里的飘字变成倒着的,就是在模拟器截图里确认的
     * (artifacts/gamefix/80-text-fixed.png 里"失误"整个翻了 180°)。
     */
    private fun feedbackBitmap(text: String): Bitmap {
        val textSize = 132f
        val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            typeface = Typeface.create("sans-serif", Typeface.BOLD)
            this.textSize = textSize
            color = Color.WHITE
        }
        val padding = 48f
        val width = (paint.measureText(text) + padding * 2f).toInt().coerceAtLeast(96)
        val height = (textSize * 1.42f + padding * 1.7f).toInt()
        val bitmap = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bitmap)
        val x = (width - paint.measureText(text)) / 2f
        val y = height / 2f - (paint.descent() + paint.ascent()) / 2f
        // 外发光:两层模糊白,外面大而虚、里面小而亮
        val outerGlow = Paint(paint).apply {
            alpha = 120
            maskFilter = BlurMaskFilter(textSize * 0.20f, BlurMaskFilter.Blur.NORMAL)
        }
        val innerGlow = Paint(paint).apply {
            alpha = 190
            maskFilter = BlurMaskFilter(textSize * 0.085f, BlurMaskFilter.Blur.NORMAL)
        }
        // 一层暗描边:飘字压在亮背景(舞台灯/白墙)上时也能读清
        val shadow = Paint(paint).apply {
            color = Color.BLACK
            alpha = 110
            maskFilter = BlurMaskFilter(textSize * 0.06f, BlurMaskFilter.Blur.NORMAL)
            style = Paint.Style.STROKE
            strokeWidth = textSize * 0.05f
        }
        canvas.drawText(text, x, y + 5f, shadow)
        canvas.drawText(text, x, y, outerGlow)
        canvas.drawText(text, x, y, innerGlow)
        // 字面用一点自上而下的亮到暖渐变,底边略暗,像被灯照着
        val face = Paint(paint).apply {
            shader = LinearGradient(
                0f, y + paint.ascent(), 0f, y + paint.descent(),
                Color.WHITE, Color.rgb(238, 226, 210),
                Shader.TileMode.CLAMP,
            )
        }
        canvas.drawText(text, x, y, face)
        return bitmap
    }

    // ───── 工具 ─────

    private fun argb(alpha: Int, r: Float, g: Float, b: Float): Int {
        val a = alpha.coerceIn(0, 255)
        val ri = (r.coerceIn(0f, 1f) * 255f).toInt()
        val gi = (g.coerceIn(0f, 1f) * 255f).toInt()
        val bi = (b.coerceIn(0f, 1f) * 255f).toInt()
        return (a shl 24) or (ri shl 16) or (gi shl 8) or bi
    }
}
