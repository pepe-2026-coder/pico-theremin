package com.example.theremin.game

import com.example.theremin.audio.Song

/** 在准备页构建变速乐谱。真实时间的倒数、采样平滑、手势与反馈动画均不缩放。 */
enum class GameSpeed(val factor: Double, val label: String) {
    HALF(.5, "半速"),
    RELAXED(.75, "慢速"),
    NORMAL(1.0, "原速");

    fun score(song: Song): Song = if (this == NORMAL) song else Song(
        song.id, song.title, song.composer, song.license, song.bpm * factor,
        song.beatsPerBar, song.notes, song.order,
    )

    /** 保留已有的原速双手纪录。不同的辅助条件分开比较。 */
    fun recordKey(songId: String, difficulty: GameDifficulty, mode: GamePlayMode, singleHand: Boolean): String {
        val base = "best.$songId.${difficulty.name}.${mode.name}"
        return if (this == NORMAL && !singleHand) base else "$base.$name.${if (singleHand) "one" else "two"}"
    }
}
