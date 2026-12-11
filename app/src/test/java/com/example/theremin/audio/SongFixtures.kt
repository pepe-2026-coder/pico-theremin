package com.example.theremin.audio

import java.io.File

/**
 * 测试用的曲库:直接读仓库里真实的 `assets/songs/` 下的曲子文件,这样曲子和解析器一起被验证,
 * 不会出现"测试里构造的曲子和真正发出去的不是一份"的情况。
 *
 * 路径两种都试:JVM 单元测试的工作目录是模块目录(`app/`),临时脚本从仓库根目录跑。
 */
object SongFixtures {
    private val directory: File =
        listOf(File("src/main/assets/songs"), File("app/src/main/assets/songs"))
            .firstOrNull { it.isDirectory }
            ?: error("找不到 assets/songs")

    /** 按曲库顺序排好的三首曲子。 */
    val songs: List<Song> by lazy {
        SongLibrary.sorted(
            directory.listFiles().orEmpty()
                .filter { it.isFile && it.name.endsWith(SongLibrary.EXTENSION) }
                .map { SongLibrary.parse(it.name, it.readText()) },
        )
    }

    val twinkle: Song get() = song("twinkle")
    val erquan: Song get() = song("erquan")
    val salutdamour: Song get() = song("salutdamour")

    fun song(id: String): Song = songs.first { it.id == id }

    /** 每种音色配一首曲子来渲染。曲子和音色本来没有绑定关系,这里只是为了每种音色都有素材。 */
    fun forTimbre(timbre: Timbre): Song = when (timbre) {
        Timbre.THEREMIN -> twinkle
        Timbre.ERHU -> erquan
        Timbre.VIOLIN -> salutdamour
        Timbre.DIZI -> twinkle
    }
}
