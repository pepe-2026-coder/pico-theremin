package com.example.theremin.audio

/**
 * 曲库:把 `assets/songs/` 下的 `.song` 文件变成 [Song],按 [Song.order] 排好。
 *
 * 曲子和音色没有对应关系:同一首曲子可以换任何音色、任何音域演奏,
 * 放不下时由 [Song.transposition] 整体移调。
 */
object SongLibrary {
    /** 默认曲目(没选、或者选中的 id 不在曲库里时用它)。 */
    const val DEFAULT_ID = "twinkle"

    /** 曲子文件的扩展名。 */
    const val EXTENSION = ".song"

    /** 解析一个曲子文件。[fileName] 可以是 `assets/songs/` 下的文件名,也可以是完整路径。 */
    fun parse(fileName: String, text: String): Song = SongParser.parse(text, idOf(fileName))

    /** 解析一组文本(文件名 → 内容),按显示顺序排好。任何一个文件有问题都会抛异常。 */
    fun parseAll(files: Map<String, String>): List<Song> =
        sorted(files.entries.filter { it.key.isSongFile() }.map { (name, text) -> parse(name, text) })

    /** 按 [Song.order] 排序,`order` 相同时按 id。 */
    fun sorted(songs: List<Song>): List<Song> =
        songs.sortedWith(compareBy({ it.order }, { it.id }))

    /** 从曲库里挑出 [id] 那首;找不到时退回第一首。 */
    fun select(songs: List<Song>, id: String): Song? =
        songs.firstOrNull { it.id == id } ?: songs.firstOrNull()

    /** 文件名去掉目录和扩展名就是曲子 id。 */
    fun idOf(fileName: String): String =
        fileName.substringAfterLast('/').substringBeforeLast('.')

    private fun String.isSongFile(): Boolean = endsWith(EXTENSION, ignoreCase = true)
}
