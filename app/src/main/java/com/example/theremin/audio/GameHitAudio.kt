package com.example.theremin.audio

import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioTrack
import android.util.Log
import java.util.concurrent.Executors

/**
 * 游戏打击音的播放器。
 *
 * 为什么不塞进 [HeterodyneSynth]:打击音不跟音高走,也不该被琴的音量门限、POWER 开关或者
 * 音色影响 —— 它由判定结果直接触发,和琴的音频线程是两回事。所以和 [SwitchClickAudio] 一样
 * 单独开一条后台线程、用静态音轨播放,判定音再密也不会去抢琴的音频缓冲。
 *
 * 波形由纯 Kotlin 的 [GameHitSound] 生成;这里只负责把 PCM 送到设备。
 * 每类声音第一次用的时候才建音轨(惰性),之后每次重放都是"停 → 回到开头 → 播"。
 * 静态音轨如果不先 `stop()` + `reloadStaticData()`,第二次就没声了 —— 这几行的顺序不能动。
 *
 * 注意:同一类声音连着来两次时,后一次会截断前一次的余音(每类只有一条音轨)。
 * 打击音最长 0.55 秒,而判定音之间的间隔通常更长,所以宁可截断也不叠出一堆音轨。
 */
class GameHitAudio(private val sampleRate: Int = 48_000) {

    private val executor = Executors.newSingleThreadExecutor { runnable ->
        Thread(runnable, "ThereminHit").apply { isDaemon = true }
    }

    // 音轨和 PCM 都只在 executor 线程上读写,不用加锁
    private val tracks = HashMap<Slot, AudioTrack>()
    private val pcmCache = HashMap<Slot, ShortArray>()

    /** 播一次判定音;不阻塞调用线程(每帧逻辑里可以直接调)。 */
    fun play(kind: HitSound) {
        playSlot(
            when (kind) {
                HitSound.PERFECT -> Slot.PERFECT
                HitSound.GOOD -> Slot.GOOD
                HitSound.MISS -> Slot.MISS
            }
        )
    }

    /** 倒计时的一声:[go] = true 是起跑音,false 是 3-2-1 的滴答。 */
    fun playCountdown(go: Boolean) {
        playSlot(if (go) Slot.COUNTDOWN_GO else Slot.COUNTDOWN_TICK)
    }

    /** 连击里程碑的上扬三音。 */
    fun playMilestone() {
        playSlot(Slot.MILESTONE)
    }

    private fun playSlot(slot: Slot) {
        executor.execute {
            runCatching { playBlocking(slot) }
                .onFailure { Log.w(TAG, "game hit sound failed: ${slot.label}", it) }
        }
    }

    private fun playBlocking(slot: Slot) {
        val track = trackFor(slot) ?: return
        if (track.playState == AudioTrack.PLAYSTATE_PLAYING) track.stop()
        track.reloadStaticData()
        track.play()
    }

    private fun trackFor(slot: Slot): AudioTrack? {
        val cached = tracks[slot]
        // MODE_STATIC 在写入数据之前是 STATE_NO_STATIC_DATA(2),不是"坏掉":
        // 只有 STATE_UNINITIALIZED(0) 才真的建不出来。以前只认 STATE_INITIALIZED,
        // 真机上就会每帧重建、每帧打一条 "not initialised",判定音永远出不来(模拟器里碰巧不触发)。
        if (cached != null && cached.state != AudioTrack.STATE_UNINITIALIZED) return cached

        val pcm = pcmFor(slot)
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
        // 建不出来只记日志不抛:没有音频设备的模拟器/被占用的机器上,游戏逻辑还得照常跑
        if (track.state == AudioTrack.STATE_UNINITIALIZED) {
            Log.w(TAG, "game hit AudioTrack not initialised: ${slot.label} state=${track.state}")
            track.release()
            return null
        }
        val written = track.write(pcm, 0, pcm.size)
        if (written < 0) {
            Log.w(TAG, "game hit AudioTrack.write failed: ${slot.label} written=$written")
            track.release()
            return null
        }
        // 写满静态缓冲后状态会变成 INITIALIZED;要是仍然是 NO_STATIC_DATA,说明这一条不能放,
        // 释放掉下次重试,别留下一条永远播不出声的音轨。
        if (track.state != AudioTrack.STATE_INITIALIZED) {
            Log.w(TAG, "game hit AudioTrack still has no static data: ${slot.label} state=${track.state}")
            track.release()
            return null
        }
        tracks[slot] = track
        return track
    }

    /** 每类声音的 PCM 只生成一次,生成完就缓存(和波形一样是确定性的,重复生成没必要)。 */
    private fun pcmFor(slot: Slot): ShortArray = pcmCache.getOrPut(slot) {
        when (slot) {
            Slot.PERFECT -> GameHitSound.pcm(HitSound.PERFECT, sampleRate)
            Slot.GOOD -> GameHitSound.pcm(HitSound.GOOD, sampleRate)
            Slot.MISS -> GameHitSound.pcm(HitSound.MISS, sampleRate)
            Slot.COUNTDOWN_TICK -> GameHitSound.countdownPcm(go = false, sampleRate = sampleRate)
            Slot.COUNTDOWN_GO -> GameHitSound.countdownPcm(go = true, sampleRate = sampleRate)
            Slot.MILESTONE -> GameHitSound.milestonePcm(sampleRate)
        }
    }

    /** 释放所有音轨(整个应用只有一个实例,一般跟游戏系统一起回收)。 */
    fun release() {
        executor.execute {
            tracks.values.forEach { runCatching { it.release() } }
            tracks.clear()
            pcmCache.clear()
        }
    }

    /** 一条静态音轨放一种声音:长度各不相同,混用会把缓冲算错。 */
    private enum class Slot(val label: String) {
        PERFECT("perfect"),
        GOOD("good"),
        MISS("miss"),
        COUNTDOWN_TICK("countdown-tick"),
        COUNTDOWN_GO("countdown-go"),
        MILESTONE("milestone"),
    }

    private companion object {
        const val TAG = "ThereminAudio"
        const val BYTES_PER_SAMPLE = 2
    }
}
