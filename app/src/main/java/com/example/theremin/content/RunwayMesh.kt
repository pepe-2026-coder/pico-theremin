package com.example.theremin.content

import com.example.theremin.game.RunwayMotion
import com.pico.spatial.core.ecs.BoundingBox
import com.pico.spatial.core.ecs.resource.MeshIndexSizeType
import com.pico.spatial.core.ecs.resource.MeshResource
import com.pico.spatial.core.ecs.resource.MeshVertexAttribute
import com.pico.spatial.core.ecs.resource.MeshVertexAttributeType
import com.pico.spatial.core.ecs.resource.PrimitiveType
import com.pico.spatial.core.ecs.resource.RawMesh
import com.pico.spatial.core.ecs.resource.RawMeshDescriptorBuilder
import com.pico.spatial.core.ecs.resource.RawMeshStreamAttribute
import com.pico.spatial.core.ecs.resource.RawMeshStreamLayout
import com.pico.spatial.core.math.Vector3
import java.nio.ByteOrder
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin

/** 仅在搭建舞台时生成。使用静态顶点颜色表达曲面高光和渐变，每帧只改实例的变换。 */
internal class RunwayMesh {
    private class Point(val x: Float, val y: Float, val z: Float, val rgb: Int)
    private val vertices = ArrayList<Point>()
    private val indices = ArrayList<Int>()

    private fun point(x: Float, y: Float, z: Float, rgb: Int): Int {
        vertices.add(Point(x, y, z, rgb))
        return vertices.lastIndex
    }

    private fun quad(a: Int, b: Int, c: Int, d: Int) {
        indices.add(a); indices.add(b); indices.add(c)
        indices.add(a); indices.add(c); indices.add(d)
    }

    private fun build(name: String): MeshResource {
        val descriptor = RawMeshDescriptorBuilder().use { builder ->
            builder.streamLayout(RawMeshStreamLayout(bufferSlot = 0, stride = 24))
                .streamAttribute(RawMeshStreamAttribute(MeshVertexAttribute.POSITION, MeshVertexAttributeType.FLOAT3))
                .streamAttribute(RawMeshStreamAttribute(MeshVertexAttribute.UV0, MeshVertexAttributeType.FLOAT2, recordByteOffset = 12))
                .streamAttribute(RawMeshStreamAttribute(MeshVertexAttribute.COLOR, MeshVertexAttributeType.UBYTE4, isNormalized = true, recordByteOffset = 20))
                .vertexCount(vertices.size).indexCount(indices.size)
                .indexType(MeshIndexSizeType.UNSIGNED_INT)
                .isDynamic(false)
                .boundingBox(BoundingBox(center = Vector3.ZERO, halfExtent = Vector3(1.2f, 1.2f, 1.2f)))
                .addSubMesh(0, indices.size, 0, name, PrimitiveType.TRIANGLES)
                .build()
        }
        return descriptor.use {
            RawMesh.create(it).use { raw ->
                check(raw.populateVertexBuffer(0) { buffer ->
                    val out = buffer.duplicate().order(ByteOrder.LITTLE_ENDIAN)
                    for (v in vertices) {
                        out.putFloat(v.x).putFloat(v.y).putFloat(v.z)
                        out.putFloat(.5f + v.x * .5f).putFloat(.5f + v.z * .5f)
                        out.put((v.rgb shr 16).toByte()).put((v.rgb shr 8).toByte()).put(v.rgb.toByte()).put(255.toByte())
                    }
                    true
                })
                check(raw.populateIndicesBuffer { buffer ->
                    val out = buffer.duplicate().order(ByteOrder.LITTLE_ENDIAN)
                    for (index in indices) out.putInt(index)
                    true
                })
                MeshResource.createWithRawMesh(raw, name)
            }
        }
    }

    /** 单侧波峰，中心向两边各铺一份。三条光丝沿深度错开，曲面上的亮线在顶点汇聚。 */
    fun wave(): MeshResource {
        val segments = 56
        fun strip(z: Float, amplitude: Float, offset: Float, colors: IntArray, levels: FloatArray) {
            val first = vertices.size
            val n = levels.size
            for (i in 0..segments) {
                val x = i.toFloat() / segments
                val y = RunwayMotion.envelope(x) * amplitude
                val ripple = offset * sin(2f * PI.toFloat() * x) * y * (1f - y)
                for (j in levels.indices) {
                    val v = levels[j]
                    // 贴近侧缘时光丝逐渐融进底板。深度随曲线走，俯看也能读出起伏。
                    val lift = (y + ripple) * v
                    val fade = RunwayMotion.envelope((x - .58f).coerceAtLeast(0f) / .42f)
                    val rgb = colors[j]
                    val r = ((rgb shr 16) * fade).toInt()
                    val g = (((rgb shr 8) and 255) * fade).toInt()
                    val b = ((rgb and 255) * fade).toInt()
                    point(x, lift, z - .55f * lift, (r shl 16) or (g shl 8) or b)
                    if (i > 0 && j > 0) {
                        val k = first + i * n + j
                        quad(k - n - 1, k - 1, k, k - n)
                    }
                }
            }
        }
        strip(0f, 1f, 0f,
            intArrayOf(0x0a0501, 0x562c09, 0x995412, 0xffb943, 0xfff3c8, 0xffd088, 0x4b2710, 0x000000),
            floatArrayOf(0f, .50f, .82f, .96f, .997f, 1.017f, 1.06f, 1.11f))
        strip(-.09f, .80f, .52f, intArrayOf(0, 0xe49e4b, 0x956726, 0), floatArrayOf(.80f, .97f, 1.04f, 1.20f))
        strip(-.23f, .62f, -.74f, intArrayOf(0, 0xaf6734, 0), floatArrayOf(.78f, 1f, 1.24f))
        return build("VolumeWave")
    }

    /** 椭圆音头由抛光铜托和珐琅色内芯构成，内芯按音级换色。 */
    fun medallion(bezel: Boolean): MeshResource {
        val sides = 32
        var previous = -1
        fun rim(scale: Float, y: Float, color: Int, shine: Float = 0f) {
            val start = vertices.size
            for (i in 0 until sides) {
                val a = 2f * PI.toFloat() * i / sides
                val light = 1f - shine * (.5f + .5f * cos(2f * a + .9f))
                val red = ((color shr 16) * light).toInt()
                val green = (((color shr 8) and 255) * light).toInt()
                val blue = ((color and 255) * light).toInt()
                point(.5f * scale * sin(a), y, .5f * scale * cos(a), (red shl 16) or (green shl 8) or blue)
            }
            if (previous >= 0) for (i in 0 until sides) {
                val j = (i + 1) % sides
                quad(previous + i, previous + j, start + j, start + i)
            }
            previous = start
        }
        if (bezel) {
            rim(.87f, -.38f, 0x432413)
            rim(1f, -.22f, 0xbf8944, .62f)
            rim(1f, .13f, 0x75401d, .53f)
            rim(.94f, .28f, 0xffde96, .58f)
            rim(.83f, .31f, 0xffe7b3, .45f)
            rim(.77f, .23f, 0x673e17)
            rim(.69f, .24f, 0x201309)
        } else {
            rim(.705f, .23f, 0x696969)
            rim(.58f, .39f, 0xffffff, .35f)
            rim(.34f, .46f, 0xfefefe, .08f)
            rim(0f, .49f, 0xffffff)
        }
        return build(if (bezel) "BrassBezel" else "EnamelNote")
    }
}
