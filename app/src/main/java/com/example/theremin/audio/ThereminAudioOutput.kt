package com.example.theremin.audio

import android.content.Context
import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioManager
import android.media.AudioTrack
import android.os.Process
import android.util.Log

/**
 * 把 [HeterodyneSynth] 渲染的 PCM 送到扬声器。
 *
 * 做法:一个独立的高优先级线程,循环渲染很小的音频块并阻塞写入 AudioTrack。
 * 缓冲区取系统最小缓冲区的一半(不小于两个硬件突发),在延迟和抗抖动之间折中。
 * 合成器参数由外部线程写入,这里只读。
 */
class ThereminAudioOutput(
    context: Context,
    private val synth: HeterodyneSynth,
    /** 示波器面板用的波形缓冲;传 null 表示不需要。 */
    private val scope: ScopeTrace? = null,
) {
    private val audioManager = context.applicationContext.getSystemService(AudioManager::class.java)

    private var track: AudioTrack? = null
    private var thread: Thread? = null

    @Volatile
    private var running = false

    @Synchronized
    fun start() {
        if (running) return
        val sampleRate = synth.sampleRate
        val minBufferBytes = AudioTrack.getMinBufferSize(
            sampleRate,
            AudioFormat.CHANNEL_OUT_MONO,
            AudioFormat.ENCODING_PCM_16BIT,
        )
        if (minBufferBytes <= 0) {
            Log.e(TAG, "AudioTrack.getMinBufferSize failed: $minBufferBytes")
            return
        }
        val burstFrames = audioManager
            ?.getProperty(AudioManager.PROPERTY_OUTPUT_FRAMES_PER_BUFFER)
            ?.toIntOrNull()
            ?.coerceIn(64, 512)
            ?: DEFAULT_CHUNK_FRAMES
        val bufferBytes = maxOf(minBufferBytes / 2, burstFrames * BYTES_PER_FRAME * 2)

        val audioTrack = AudioTrack.Builder()
            .setAudioAttributes(
                AudioAttributes.Builder()
                    .setUsage(AudioAttributes.USAGE_MEDIA)
                    .setContentType(AudioAttributes.CONTENT_TYPE_MUSIC)
                    .build()
            )
            .setAudioFormat(
                AudioFormat.Builder()
                    .setEncoding(AudioFormat.ENCODING_PCM_16BIT)
                    .setSampleRate(sampleRate)
                    .setChannelMask(AudioFormat.CHANNEL_OUT_MONO)
                    .build()
            )
            .setBufferSizeInBytes(bufferBytes)
            .setTransferMode(AudioTrack.MODE_STREAM)
            .setPerformanceMode(AudioTrack.PERFORMANCE_MODE_LOW_LATENCY)
            .build()
        if (audioTrack.state != AudioTrack.STATE_INITIALIZED) {
            Log.e(TAG, "AudioTrack not initialised: state=${audioTrack.state}")
            audioTrack.release()
            return
        }

        track = audioTrack
        running = true
        thread = Thread({ renderLoop(audioTrack, burstFrames, bufferBytes) }, "ThereminAudio").apply { start() }
    }

    @Synchronized
    fun stop() {
        // 不要因为 running 已经是 false 就直接返回:上一次 stop 的线程可能还卡在
        // AudioTrack.write() 里,没退出就再次 start() 会留下两个渲染线程同时写(会出持续音)。
        running = false
        // 先停 track 打断阻塞的 write,线程才会看到 running=false 并退出
        runCatching { track?.stop() }
        thread?.join(STOP_TIMEOUT_MS)
        thread = null
        track = null
    }

    private fun renderLoop(audioTrack: AudioTrack, chunkFrames: Int, bufferBytes: Int) {
        Process.setThreadPriority(Process.THREAD_PRIORITY_URGENT_AUDIO)
        val pcm = ShortArray(chunkFrames)
        var framesWritten = 0L
        var nextReportFrames = REPORT_INTERVAL_FRAMES
        Log.i(
            TAG,
            "audio started: sampleRate=${synth.sampleRate} chunkFrames=$chunkFrames " +
                "bufferBytes=$bufferBytes (${bufferBytes * 1000 / (BYTES_PER_FRAME * synth.sampleRate)} ms)",
        )
        try {
            audioTrack.play()
            while (running) {
                synth.render(pcm)
                scope?.pushWave(pcm, chunkFrames)
                val written = audioTrack.write(pcm, 0, chunkFrames, AudioTrack.WRITE_BLOCKING)
                if (written < 0) {
                    Log.e(TAG, "AudioTrack.write failed: $written")
                    break
                }
                framesWritten += written
                if (framesWritten >= nextReportFrames) {
                    nextReportFrames += REPORT_INTERVAL_FRAMES
                    report(audioTrack, framesWritten)
                }
            }
        } catch (t: Throwable) {
            Log.e(TAG, "audio loop stopped", t)
        } finally {
            runCatching { audioTrack.stop() }
            audioTrack.release()
            Log.i(TAG, "audio stopped after $framesWritten frames")
        }
    }

    private fun report(audioTrack: AudioTrack, framesWritten: Long) {
        Log.i(TAG, "audio: frames=$framesWritten underruns=${audioTrack.underrunCount}")
    }

    private companion object {
        const val TAG = "ThereminAudio"
        const val BYTES_PER_FRAME = 2
        const val DEFAULT_CHUNK_FRAMES = 192
        const val STOP_TIMEOUT_MS = 500L
        const val REPORT_INTERVAL_FRAMES = 96_000L
    }
}
