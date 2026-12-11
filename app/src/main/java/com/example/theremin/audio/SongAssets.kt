package com.example.theremin.audio

import android.content.Context
import android.util.Log

/**
 * 从 `assets/songs/` 读曲库。
 *
 * 一个文件坏了只跳过那一首、记一条日志,不影响其他曲子,也不会让应用起不来。
 * 加载是同步的:三个文本文件,读进来加解析不到一毫秒。
 */
object SongAssets {
    private const val TAG = "Theremin"
    private const val ROOT = "songs"

    fun load(context: Context): List<Song> {
        val names = try {
            context.assets.list(ROOT).orEmpty()
                .filter { it.endsWith(SongLibrary.EXTENSION, ignoreCase = true) }
                .sorted()
        } catch (t: Throwable) {
            Log.w(TAG, "读不到曲库目录 $ROOT", t)
            return emptyList()
        }

        val songs = ArrayList<Song>(names.size)
        for (name in names) {
            try {
                val text = context.assets.open("$ROOT/$name").use { it.readBytes().toString(Charsets.UTF_8) }
                songs += SongLibrary.parse(name, text)
            } catch (t: Throwable) {
                Log.w(TAG, "跳过坏掉的曲子 $name", t)
            }
        }
        val sorted = SongLibrary.sorted(songs)
        Log.i(TAG, "songs loaded: ${sorted.joinToString { it.id }}")
        return sorted
    }
}
