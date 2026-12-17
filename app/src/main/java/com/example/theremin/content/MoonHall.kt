package com.example.theremin.content

import android.content.res.AssetManager
import android.graphics.BitmapFactory
import android.util.Log
import com.pico.spatial.core.container.SpatialViewContent
import com.pico.spatial.core.ecs.BoundingBox
import com.pico.spatial.core.ecs.ModelEntity
import com.pico.spatial.core.ecs.resource.MaterialCullingMode
import com.pico.spatial.core.ecs.resource.MeshIndexSizeType
import com.pico.spatial.core.ecs.resource.MeshResource
import com.pico.spatial.core.ecs.resource.MeshVertexAttribute
import com.pico.spatial.core.ecs.resource.MeshVertexAttributeType
import com.pico.spatial.core.ecs.resource.PrimitiveType
import com.pico.spatial.core.ecs.resource.RawMesh
import com.pico.spatial.core.ecs.resource.RawMeshDescriptorBuilder
import com.pico.spatial.core.ecs.resource.RawMeshStreamAttribute
import com.pico.spatial.core.ecs.resource.RawMeshStreamLayout
import com.pico.spatial.core.ecs.resource.TextureResource
import com.pico.spatial.core.ecs.resource.UnlitMaterial
import com.pico.spatial.core.math.Color4
import com.pico.spatial.core.math.Vector3
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.nio.ByteBuffer
import java.nio.ByteOrder

/** 弦月厅的舞台原点在脚下。与琴台分开挂载，抓桌子时整座大厅保持静止。 */
internal suspend fun buildMoonHall(content: SpatialViewContent, assets: AssetManager): ModelEntity? {
    try {
        val (data, bitmap) = withContext(Dispatchers.IO) {
            val bytes = assets.open("hall/moon.mesh").use { it.readBytes() }
            val image = assets.open("hall/moon.png").use { checkNotNull(BitmapFactory.decodeStream(it)) }
            bytes to image
        }
        val mesh = hallMesh(data)
        val material = UnlitMaterial.create().apply {
            setBaseColorTexture(TextureResource.create(bitmap))
            setBaseColor(Color4(1f, 1f, 1f, 1f))
            setApplyToneMapping(false)
            // 这是单层不透明曲面，侧幕和包厢上下两面都可能被看见。
            setCullingMode(MaterialCullingMode.NONE)
            setDepthWrite(true)
        }
        val hall = ModelEntity(mesh, material)
        hall.enabled = !ThereminSession.mrMode.value
        content.addEntity(hall)
        Log.i("Theremin", "弦月剧院已就绪")
        return hall
    } catch (e: CancellationException) {
        throw e
    } catch (e: Exception) {
        Log.e("Theremin", "剧院加载失败，保留真实房间", e)
        return null
    }
}

/** tools/hall/build.py 输出小端字节：顶点数、索引数、交错 XYZ/UV、三角形索引。 */
private fun hallMesh(data: ByteArray): MeshResource {
    val bytes = ByteBuffer.wrap(data).order(ByteOrder.LITTLE_ENDIAN)
    val vertices = bytes.int
    val indices = bytes.int
    val stride = 5 * Float.SIZE_BYTES
    val vertexBytes = vertices * stride
    val indexBytes = indices * Int.SIZE_BYTES
    check(vertices in 1..100_000 && indices in 3..600_000 && indices % 3 == 0)
    check(bytes.remaining() == vertexBytes + indexBytes)
    val descriptor = RawMeshDescriptorBuilder().use { builder ->
        // 真机上未声明 COLOR 时，贴图会被杂色顶点值调制（红绿条纹、暗部全黑）。
        // 显式写入不透明白色，保留图集里烘焙好的暖灯与木材层次。
        builder.streamLayout(RawMeshStreamLayout(bufferSlot = 0, stride = stride + 4))
            .streamAttribute(RawMeshStreamAttribute(MeshVertexAttribute.POSITION, MeshVertexAttributeType.FLOAT3))
            .streamAttribute(RawMeshStreamAttribute(MeshVertexAttribute.UV0, MeshVertexAttributeType.FLOAT2, recordByteOffset = 12))
            .streamAttribute(RawMeshStreamAttribute(MeshVertexAttribute.COLOR, MeshVertexAttributeType.UBYTE4, isNormalized = true, recordByteOffset = stride))
            .vertexCount(vertices)
            .indexCount(indices)
            .indexType(MeshIndexSizeType.UNSIGNED_INT)
            .isDynamic(false)
            .boundingBox(BoundingBox(center = Vector3(0f, 3f, 0f), halfExtent = Vector3(12f, 5f, 12f)))
            .addSubMesh(0, indices, 0, "hall", PrimitiveType.TRIANGLES)
            .build()
    }
    return descriptor.use {
        RawMesh.create(it).use { raw ->
            check(raw.populateVertexBuffer(0) { buffer ->
                val out = buffer.duplicate()
                repeat(vertices) { i -> out.put(data, 8 + i * stride, stride).putInt(-1) }
                true
            })
            check(raw.populateIndicesBuffer { buffer ->
                buffer.duplicate().put(data, 8 + vertexBytes, indexBytes)
                true
            })
            MeshResource.createWithRawMesh(raw, "MoonHall")
        }
    }
}
