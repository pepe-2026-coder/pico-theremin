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
 *  - 跑道台面:远端淡出 + 两侧收暗 + 中央光带 + 细横线 + 一点颗粒,叠在深色玻璃上;
 *  - 音量面:柔和的横向渐变,边缘淡、中间亮;
 *  - 音符光晕条:横向中间亮、两端透明的柔边条(导轨、音符光晕用);
 *  - 径向光斑 / 星形爆闪 / 冲击环:打击闪光、光标柔光、扩散波纹;
 *  - 飘字与分数数字(白字 + 多层外发光)。
 *
 * 全部是 ARGB_8888 位图,alpha 直接进材质,配合 [com.pico.spatial.core.ecs.resource.BlendingMode]
 * 做半透明和叠加发光。贴图都是**对称**的(左右、上下不依赖朝向),这样盒子任意一面贴上去都不会出现
 * "图案倒过来"的问题 —— 只有飘字的字形是有方向的,单独处理(见 [feedbackBitmap])。
 */
internal object RunwayTextures {

    /** 跑道台面:横向两侧淡出、纵向从远端渐亮到判定线,上面再叠细横线和颗粒。 */
    fun laneSurface(): TextureResource = TextureResource.create(laneSurfaceBitmap())

    /** 音量面:柔和的横向渐变,边缘淡、中间亮一点。 */
    fun volumeSheet(): TextureResource = TextureResource.create(volumeSheetBitmap())

    /** 柔边发光条:横向中间亮、两端透明,用来给导轨/音符做光晕。 */
    fun softBar(): TextureResource = TextureResource.create(softBarBitmap())

    /** 径向白色光斑:打击闪光、光标光晕、判定线柔光。 */
    fun radialGlow(): TextureResource = TextureResource.create(radialGlowBitmap())

    /** 星形爆闪:中间一个亮核 + 八条放射光,用在"完美"的冲击瞬间。 */
    fun burstGlow(): TextureResource = TextureResource.create(burstGlowBitmap())

    /** 冲击环:一圈柔和的光环,用来做落在台面上的扩散波纹。 */
    fun rippleRing(): TextureResource = TextureResource.create(rippleRingBitmap())

    /**
     * 音符块的亮度贴图:中间亮、两端稍微收一点,再叠一道顶边高光。
     * 只做亮度(白色不透明),颜色仍由材质的底色决定 —— 这样音符块不至于像一块纯色塑料。
     */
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

    private fun laneSurfaceBitmap(): Bitmap {
        val width = 512
        val height = 1024
        val bitmap = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
        val pixels = IntArray(width * height)
        for (y in 0 until height) {
            // v = 0 在远端(淡出),1 在判定线(最亮)
            val v = y.toFloat() / (height - 1)
            val farFade = smoothStep(0.02f, 0.58f, v)
            // 判定线后面一小段稍微收一点,免得整块台面一直亮到玩家脚下
            val nearFade = 1f - smoothStep(0.92f, 1f, v) * 0.30f
            // 每 64px 一道细横线:给跑道一点"刻度"感,方向无关,盒子转哪面都一样
            val band = if (y % 64 < 2) 1f else 0f
            val grain = ((hash01(y * 977 + 13) - 0.5f) * 0.06f)
            for (x in 0 until width) {
                val u = x.toFloat() / (width - 1)
                val centered = abs(u - 0.5f) * 2f
                val side = (1f - centered * centered).coerceIn(0f, 1f)
                val sideFade = side.pow(0.62f)
                // 中央一条淡淡的光带,引导视线沿跑道走
                val corridor = exp(-((centered / 0.34f).pow(2f)))
                val line = if (x < 3 || x > width - 4) 0.16f else 0f
                // 基础亮度给够:判定线这一半是玩家真正在看的地方,不能是黑的
                val alpha = (farFade * nearFade *
                    (52f + 104f * sideFade * sideFade + 40f * corridor) +
                    band * 30f * sideFade + line * 255f + grain * 90f)
                    .toInt().coerceIn(0, 255)
                // 远端偏青蓝,近端偏暖紫
                val r = lerp(0.16f, 0.46f, v)
                val g = lerp(0.36f, 0.32f, v)
                val b = lerp(0.66f, 0.70f, v)
                pixels[y * width + x] = argb(alpha, r, g, b)
            }
        }
        bitmap.setPixels(pixels, 0, width, 0, 0, width, height)
        return bitmap
    }

    // ───── 音符块 ─────

    private fun noteBarBitmap(): Bitmap {
        val size = 64
        val bitmap = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888)
        val pixels = IntArray(size * size)
        for (y in 0 until size) {
            val v = y.toFloat() / (size - 1)
            // 顶边一道很淡的高光,读起来像一块有厚度的亚克力条
            val gloss = 0.92f + 0.08f * (1f - abs(v - 0.22f) * 3f).coerceIn(0f, 1f)
            for (x in 0 until size) {
                val u = x.toFloat() / (size - 1)
                val centered = abs(u - 0.5f) * 2f
                val body = 0.74f + 0.26f * (1f - centered * centered)
                val l = (body * gloss).coerceIn(0f, 1f)
                pixels[y * size + x] = argb(255, l, l, l)
            }
        }
        bitmap.setPixels(pixels, 0, size, 0, 0, size, size)
        return bitmap
    }

    // ───── 音量面 ─────

    private fun volumeSheetBitmap(): Bitmap {
        val size = 512
        val bitmap = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888)
        val pixels = IntArray(size * size)
        for (y in 0 until size) {
            val v = y.toFloat() / (size - 1)
            for (x in 0 until size) {
                val u = x.toFloat() / (size - 1)
                val side = (1f - abs(u - 0.5f) * 2f).coerceIn(0f, 1f)
                val along = (1f - abs(v - 0.5f) * 1.2f).coerceIn(0f, 1f)
                // 一层很淡的竖向条纹:音量面升起来的时候能看出它在动
                val stripe = if (x % 48 < 2) 0.10f else 0f
                val alpha = ((side * along * (96f + 64f * side) + stripe * side) * 0.85f)
                    .toInt().coerceIn(0, 255)
                pixels[y * size + x] = argb(alpha, 0.55f, 0.86f, 0.98f)
            }
        }
        bitmap.setPixels(pixels, 0, size, 0, 0, size, size)
        return bitmap
    }

    // ───── 发光条 / 光斑 ─────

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

    /** 便宜的确定性噪声:纹理里加一点颗粒,免得大片纯色看着像塑料。 */
    private fun hash01(seed: Int): Float {
        val h = seed * 374761393 + 668265263
        var v = h.toLong() * 1274126177L
        v = v xor (v shr 13)
        return ((v and 0xFFFF).toFloat() / 65535f)
    }

    private fun argb(alpha: Int, r: Float, g: Float, b: Float): Int {
        val a = alpha.coerceIn(0, 255)
        val ri = (r.coerceIn(0f, 1f) * 255f).toInt()
        val gi = (g.coerceIn(0f, 1f) * 255f).toInt()
        val bi = (b.coerceIn(0f, 1f) * 255f).toInt()
        return (a shl 24) or (ri shl 16) or (gi shl 8) or bi
    }

    private fun smoothStep(edge0: Float, edge1: Float, x: Float): Float {
        val t = ((x - edge0) / (edge1 - edge0)).coerceIn(0f, 1f)
        return t * t * (3f - 2f * t)
    }

    private fun lerp(a: Float, b: Float, t: Float): Float = a + (b - a) * t
}
