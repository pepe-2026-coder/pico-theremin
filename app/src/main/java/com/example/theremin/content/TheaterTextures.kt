package com.example.theremin.content

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.RectF
import com.pico.spatial.core.ecs.resource.TextureResource
import kotlin.random.Random

/**
 * 演奏 Stage 里"剧院"的程序化贴图(全部用 Canvas 画,不依赖图片资源)。
 *
 * 只要两张:舞台木地板和幕布织物。观众席刻意用纯色、压到最暗 —— 它只负责"远处有观众席"的轮廓,
 * 不能抢走台上乐器和面板的注意力。
 */
internal object TheaterTextures {

    /** 舞台木地板:深色长条木板 + 细缝 + 木纹,贴图里直接烘焙好颜色。 */
    fun planks(seed: Int = 17): TextureResource = TextureResource.create(planksBitmap(seed))

    /** 幕布织物:偏白的布纹底,材质再用深酒红/近黑乘出颜色。 */
    fun fabric(seed: Int = 5): TextureResource = TextureResource.create(fabricBitmap(seed))

    /**
     * 观众席座椅布:浅色底上画"每张椅子一道竖缝 + 坐垫的横向分块",
     * 材质再乘成近黑,于是一整条长条也能看出是一排椅子,而不用为每张椅子建实体。
     *
     * 每排座椅段现在有 9.4 米长(四面台的看台比舞台边长还宽),所以贴图里画 16 张椅子:
     * 一张约 0.59 米,和真实剧院座椅的间距差不多;原来 8 张会被拉宽成 1.2 米,远看像一块灰板。
     */
    fun seats(): TextureResource = TextureResource.create(seatBitmap())

    private fun seatBitmap(): Bitmap {
        val width = 512
        val height = 256
        val bitmap = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bitmap)
        canvas.drawColor(Color.rgb(196, 198, 204))
        // 椅子上下的明暗:靠背上沿略亮、底部略暗
        val shade = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL }
        for (i in 0 until 8) {
            shade.color = Color.argb(10 + i * 3, 60, 64, 74)
            val y = height * i / 8f
            canvas.drawRect(RectF(0f, y, width.toFloat(), y + height / 8f), shade)
        }
        // 每张椅子的竖缝:一排 16 张
        val seam = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.rgb(96, 100, 110)
            strokeWidth = 3f
        }
        for (i in 1 until 16) {
            val x = width * i / 16f
            canvas.drawLine(x, 0f, x, height.toFloat(), seam)
        }
        // 竖缝两侧的浅色高光,让椅子有体积
        val edge = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.rgb(214, 216, 220)
            strokeWidth = 1.5f
        }
        for (i in 1 until 16) {
            val x = width * i / 16f
            canvas.drawLine(x - 2f, 0f, x - 2f, height.toFloat(), edge)
        }
        // 细布纹
        val random = Random(9)
        val grain = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.rgb(120, 122, 130)
            strokeWidth = 1f
        }
        repeat(220) {
            val x = random.nextFloat() * width
            val y = random.nextFloat() * height
            grain.alpha = 12 + random.nextInt(16)
            canvas.drawLine(x, y, x + 1f, y + 3f + random.nextFloat() * 5f, grain)
        }
        return bitmap
    }

    private fun planksBitmap(seed: Int): Bitmap {
        val width = 1024
        val height = 512
        val random = Random(seed)
        val bitmap = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bitmap)
        val paint = Paint(Paint.ANTI_ALIAS_FLAG)
        // 木板底色:深胡桃到深棕之间随机,但整体压暗,避免和面板的木色混在一起
        val tones = listOf(
            Color.rgb(74, 52, 36),
            Color.rgb(66, 46, 33),
            Color.rgb(81, 57, 39),
            Color.rgb(59, 42, 30),
        )
        val plankHeight = 64f
        var y = 0f
        var row = 0
        while (y < height) {
            val h = plankHeight + random.nextFloat() * 10f - 5f
            val tone = tones[row % tones.size]
            paint.color = tone
            canvas.drawRect(RectF(0f, y, width.toFloat(), y + h), paint)

            // 木纹:沿板子方向的长短不一的细线
            val grain = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                style = Paint.Style.STROKE
                strokeWidth = 1f
                color = Color.rgb(40, 27, 18)
            }
            repeat(26) {
                val gy = y + random.nextFloat() * h
                grain.alpha = 18 + random.nextInt(26)
                val gx = random.nextFloat() * width
                canvas.drawLine(gx, gy, gx + 40f + random.nextFloat() * 260f, gy + random.nextFloat() * 2f - 1f, grain)
            }
            // 板与板之间的深缝
            paint.color = Color.rgb(26, 18, 12)
            canvas.drawRect(RectF(0f, y + h - 2.5f, width.toFloat(), y + h), paint)
            // 木板端头的短接缝,错开排列
            paint.color = Color.rgb(30, 21, 14)
            val seamX = random.nextFloat() * width
            canvas.drawRect(RectF(seamX, y, seamX + 2.5f, y + h), paint)
            y += h
            row++
        }
        // 大面积光照不均:台口有顶灯,中间稍亮
        val glow = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL }
        repeat(6) {
            glow.color = Color.argb(10 + random.nextInt(8), 255, 236, 210)
            canvas.drawCircle(random.nextFloat() * width, random.nextFloat() * height, 120f + random.nextFloat() * 160f, glow)
        }
        return bitmap
    }

    private fun fabricBitmap(seed: Int): Bitmap {
        val width = 512
        val height = 512
        val random = Random(seed)
        val bitmap = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bitmap)
        canvas.drawColor(Color.rgb(238, 234, 228))

        val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE
            color = Color.rgb(70, 62, 56)
            strokeWidth = 1f
        }
        // 幕布是竖着垂下来的褶皱:用竖向条纹 + 明暗条带
        for (x in 0 until width step 3) {
            paint.alpha = 10 + random.nextInt(8)
            canvas.drawLine(x.toFloat(), 0f, x.toFloat(), height.toFloat(), paint)
        }
        val fold = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL }
        var x = 0f
        while (x < width) {
            val w = 26f + random.nextFloat() * 40f
            fold.color = Color.argb(14 + random.nextInt(18), 20, 12, 14)
            canvas.drawRect(RectF(x, 0f, x + w, height.toFloat()), fold)
            x += w
        }
        repeat(160) {
            val cx = random.nextFloat() * width
            val cy = random.nextFloat() * height
            paint.alpha = 16 + random.nextInt(20)
            paint.strokeWidth = 1.4f
            canvas.drawLine(cx, cy, cx + 1f + random.nextFloat() * 4f, cy + 2f + random.nextFloat() * 6f, paint)
        }
        return bitmap
    }
}
