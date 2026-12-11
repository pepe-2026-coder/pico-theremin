package com.example.theremin.audio

import android.content.Context
import android.util.Log
import org.json.JSONObject
import java.io.IOException

/**
 * 从 `assets/instruments/<音色小写名>/` 读取录音采样:`manifest.json` 加各音区的 WAV(16 位单声道)。
 * 读取失败(文件不存在、格式不对)时返回 null,应用会退回合成音色。
 */
object InstrumentLibrary {
    private const val TAG = "Theremin"
    private const val ROOT = "instruments"

    /** 后台线程加载所有乐器的采样,完成后在调用线程回调。 */
    fun loadAll(context: Context, onLoaded: (Map<Timbre, InstrumentSamples>) -> Unit) {
        val appContext = context.applicationContext
        Thread({
            // 只加载开放的音色;特雷门琴本来就是合成的,没有采样
            val bank = Timbre.enabled.filter { it != Timbre.THEREMIN }.mapNotNull { timbre ->
                load(appContext, timbre)?.let { timbre to it }
            }.toMap()
            Log.i(TAG, "instrument samples loaded: ${bank.keys}")
            onLoaded(bank)
        }, "ThereminSamples").apply { isDaemon = true }.start()
    }

    /** 读取一种乐器的采样。 */
    fun load(context: Context, timbre: Timbre): InstrumentSamples? {
        val directory = "$ROOT/${timbre.name.lowercase()}"
        return try {
            val manifest = JSONObject(readText(context, "$directory/manifest.json"))
            val zonesJson = manifest.getJSONArray("zones")
            val zones = ArrayList<SampleZone>(zonesJson.length())
            for (i in 0 until zonesJson.length()) {
                val zone = zonesJson.getJSONObject(i)
                val data = readWavMono16(context, "$directory/${zone.getString("file")}")
                zones += SampleZone(
                    midi = zone.getInt("midi"),
                    baseHz = zone.getDouble("baseHz"),
                    data = data,
                    loopStart = zone.getInt("loopStart"),
                    loopEnd = zone.getInt("loopEnd"),
                )
            }
            InstrumentSamples(zones)
        } catch (e: IOException) {
            Log.i(TAG, "no samples for ${timbre.name}: ${e.message}")
            null
        } catch (t: Throwable) {
            Log.w(TAG, "bad samples for ${timbre.name}", t)
            null
        }
    }

    private fun readText(context: Context, path: String): String =
        context.assets.open(path).use { it.readBytes().toString(Charsets.UTF_8) }

    /** 读 16 位单声道 PCM WAV,返回 -1..1 的浮点采样。 */
    private fun readWavMono16(context: Context, path: String): FloatArray {
        val bytes = context.assets.open(path).use { it.readBytes() }
        require(bytes.size > 44 && String(bytes, 0, 4, Charsets.US_ASCII) == "RIFF") { "not a WAV: $path" }
        require(String(bytes, 8, 4, Charsets.US_ASCII) == "WAVE") { "not a WAV: $path" }

        var offset = 12
        var dataStart = -1
        var dataSize = 0
        var channels = 0
        var bits = 0
        var format = 0
        while (offset + 8 <= bytes.size) {
            val id = String(bytes, offset, 4, Charsets.US_ASCII)
            val size = littleEndianInt(bytes, offset + 4)
            val body = offset + 8
            when (id) {
                "fmt " -> {
                    format = littleEndianShort(bytes, body)
                    channels = littleEndianShort(bytes, body + 2)
                    bits = littleEndianShort(bytes, body + 14)
                }
                "data" -> {
                    dataStart = body
                    dataSize = size.coerceAtMost(bytes.size - body)
                }
            }
            offset = body + size + (size and 1)
        }
        require(format == 1 && channels == 1 && bits == 16) { "WAV must be 16-bit mono PCM: $path" }
        require(dataStart >= 0) { "WAV has no data chunk: $path" }

        val count = dataSize / 2
        val samples = FloatArray(count)
        for (i in 0 until count) {
            val p = dataStart + i * 2
            val value = (bytes[p].toInt() and 0xFF) or (bytes[p + 1].toInt() shl 8)
            samples[i] = value.toShort() / 32768f
        }
        return samples
    }

    private fun littleEndianInt(bytes: ByteArray, offset: Int): Int =
        (bytes[offset].toInt() and 0xFF) or
            ((bytes[offset + 1].toInt() and 0xFF) shl 8) or
            ((bytes[offset + 2].toInt() and 0xFF) shl 16) or
            ((bytes[offset + 3].toInt() and 0xFF) shl 24)

    private fun littleEndianShort(bytes: ByteArray, offset: Int): Int =
        (bytes[offset].toInt() and 0xFF) or ((bytes[offset + 1].toInt() and 0xFF) shl 8)
}
