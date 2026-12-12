package com.example.theremin.audio

import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioTrack
import android.util.Log
import java.util.concurrent.Executors

/**
 * 拨动开关的咔哒声播放器。
 *
 * 为什么单独一个 AudioTrack,而不是塞进 [HeterodyneSynth]:
 *  - POWER 拨到 OFF 时整台琴是静音的,咔哒声却必须还听得到;
 *  - 不演奏的时候琴的音频线程是停着的,也不能指望它来发声。
 *
 * 波形由纯 Kotlin 的 [SwitchClick] 生成;这里只负责在后台线程上把 PCM 送到设备。
 * 两条静态音轨(ON / OFF)第一次用的时候建好,之后每次都从头重放:
 * 静态音轨重放要先停、`reloadStaticData()` 回到开头再 `play()`,否则第二次就没声了。
 */
class SwitchClickAudio(private val sampleRate: Int = 48_000) {

    private val executor = Executors.newSingleThreadExecutor { runnable ->
        Thread(runnable, "ThereminClick").apply { isDaemon = true }
    }

    private var onTrack: AudioTrack? = null
    private var offTrack: AudioTrack? = null
    private val onPcm: ShortArray by lazy { SwitchClick.pcm(on = true, sampleRate = sampleRate) }
    private val offPcm: ShortArray by lazy { SwitchClick.pcm(on = false, sampleRate = sampleRate) }

    /** 播放一声;不阻塞调用线程(每帧逻辑里可以直接调)。 */
    fun play(on: Boolean) {
        executor.execute {
            runCatching { playBlocking(on) }
                .onFailure { Log.w(TAG, "switch click failed", it) }
        }
    }

    private fun playBlocking(on: Boolean) {
        val track = trackFor(on) ?: return
        if (track.playState == AudioTrack.PLAYSTATE_PLAYING) track.stop()
        track.reloadStaticData()
        track.play()
    }

    private fun trackFor(on: Boolean): AudioTrack? {
        val cached = if (on) onTrack else offTrack
        // 同 GameHitAudio:MODE_STATIC 建好时是 STATE_NO_STATIC_DATA(2),只有 0 才是真的失败
        if (cached != null && cached.state != AudioTrack.STATE_UNINITIALIZED) return cached

        val pcm = if (on) onPcm else offPcm
        val track = AudioTrack.Builder()
            .setAudioAttributes(
                AudioAttributes.Builder()
                    .setUsage(AudioAttributes.USAGE_MEDIA)
                    .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
                    .build()
            )
            .setAudioFormat(
                AudioFormat.Builder()
                    .setEncoding(AudioFormat.ENCODING_PCM_16BIT)
                    .setSampleRate(sampleRate)
                    .setChannelMask(AudioFormat.CHANNEL_OUT_MONO)
                    .build()
            )
            .setTransferMode(AudioTrack.MODE_STATIC)
            .setBufferSizeInBytes(pcm.size * BYTES_PER_SAMPLE)
            .build()
        if (track.state == AudioTrack.STATE_UNINITIALIZED) {
            Log.e(TAG, "switch click AudioTrack not initialised: state=${track.state}")
            track.release()
            return null
        }
        val written = track.write(pcm, 0, pcm.size)
        if (written < 0) {
            Log.e(TAG, "switch click AudioTrack.write failed: $written")
            track.release()
            return null
        }
        if (track.state != AudioTrack.STATE_INITIALIZED) {
            Log.e(TAG, "switch click AudioTrack still has no static data: state=${track.state}")
            track.release()
            return null
        }
        if (on) onTrack = track else offTrack = track
        return track
    }

    /** 释放两条音轨(整个应用只有一个实例,一般跟引擎一起回收)。 */
    fun release() {
        executor.execute {
            runCatching { onTrack?.release() }
            runCatching { offTrack?.release() }
            onTrack = null
            offTrack = null
        }
    }

    private companion object {
        const val TAG = "ThereminAudio"
        const val BYTES_PER_SAMPLE = 2
    }
}
