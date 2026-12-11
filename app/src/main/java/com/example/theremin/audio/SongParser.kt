package com.example.theremin.audio

/**
 * `.song` 文本格式的解析器。
 *
 * 一个曲子就是一个文本文件,放在 `assets/songs/` 下,文件名(去掉 `.song`)就是曲子的 id。
 * 这么选是因为要方便导入通用资源:用 `tools/midi2song.py` 把 `.mid` 转成这个格式,
 * 转完就是普通文本,能看、能 diff、能改、能写清楚作者和许可,运行时也不用带 MIDI 解析器。
 *
 * ```
 * # title: 一闪一闪亮晶晶
 * # composer: 法国民谣
 * # license: public-domain
 * # bpm: 133.33          ← 一拍多少拍/分钟,必填
 * # beats: 4             ← 每小节几拍,只影响显示,可省
 * # order: 1             ← 曲库里的显示顺序,小的在前,可省
 *
 * C4:1 C4:1 G4:1 G4:1 A4:1 A4:1 G4:2 |
 * F4:1 F4:1 E4:1 E4:1 D4:1 D4:1 C4:2
 * ```
 *
 * 规则:
 *  - `#` 开头的行是注释;其中 `# 键: 值` 形式的已知键会被读成元数据。
 *  - 其余行是音符,按空白分隔,`|`(小节线)只为人眼,解析时忽略。
 *  - 一个音写作 `音高:拍数:力度`,后两段可以省略(默认 1 拍、力度 1)。
 *  - 音高可以是音名(`C4`、`F#5`、`Bb3`)或 MIDI 音符号(`60`);`r` 或 `-` 是休止。
 *  - 音符首尾相接排下去;休止也会占用时间。
 */
object SongParser {
    /** `# 键: 值` 里会被读成元数据的键。其他 `#` 行当普通注释。 */
    private val METADATA_KEYS = setOf("title", "composer", "license", "bpm", "beats", "order", "source")

    private val NOTE_NAME = Regex("^([A-Ga-g])([#b]?)(-?\\d{1,2})$")
    private val WHITESPACE = Regex("\\s+")

    /** 解析一首曲子。[id] 一般是文件名去掉扩展名;文本里没写 title 时用它当标题。 */
    fun parse(text: String, id: String): Song {
        require(id.isNotBlank()) { "曲子 id 不能为空" }

        var title = id
        var composer: String? = null
        var license: String? = null
        var bpm: Double? = null
        var beatsPerBar = Song.DEFAULT_BEATS_PER_BAR
        var order = Int.MAX_VALUE
        val notes = ArrayList<Song.Note>()
        var cursor = 0f

        text.lineSequence().forEachIndexed { index, raw ->
            val line = raw.trim()
            if (line.isEmpty()) return@forEachIndexed
            if (line.startsWith("#")) {
                val (key, value) = metadata(line) ?: return@forEachIndexed
                when (key) {
                    "title" -> title = value
                    "composer" -> composer = value
                    "license" -> license = value
                    "bpm" -> bpm = value.toDoubleOrNull()
                        ?: throw IllegalArgumentException("$id 第 ${index + 1} 行: bpm '$value' 不是数字")
                    "beats" -> beatsPerBar = value.toIntOrNull()?.takeIf { it > 0 }
                        ?: throw IllegalArgumentException("$id 第 ${index + 1} 行: beats '$value' 不是正整数")
                    "order" -> order = value.toIntOrNull()
                        ?: throw IllegalArgumentException("$id 第 ${index + 1} 行: order '$value' 不是整数")
                    // source 只是给人看的出处,不进模型
                }
                return@forEachIndexed
            }
            for (token in line.replace("|", " ").split(WHITESPACE)) {
                if (token.isEmpty()) continue
                val note = parseToken(token, id, index + 1)
                if (note.midi == null) {
                    cursor += note.beats
                } else {
                    notes += Song.Note(cursor, note.midi, note.beats, note.velocity)
                    cursor += note.beats
                }
            }
        }

        val tempo = bpm ?: throw IllegalArgumentException("$id: 缺少 '# bpm: ...'(一拍多少拍/分钟)")
        return Song(
            id = id,
            title = title,
            composer = composer,
            license = license,
            bpm = tempo,
            beatsPerBar = beatsPerBar,
            notes = notes,
            order = order,
        )
    }

    /** 把 `# 键: 值` 拆开;不是已知键就返回 null(当普通注释)。 */
    private fun metadata(line: String): Pair<String, String>? {
        val body = line.removePrefix("#").trim()
        val colon = body.indexOf(':')
        if (colon <= 0) return null
        val key = body.substring(0, colon).trim().lowercase()
        val value = body.substring(colon + 1).trim()
        if (key !in METADATA_KEYS || value.isEmpty()) return null
        return key to value
    }

    private class ParsedNote(val midi: Int?, val beats: Float, val velocity: Float)

    private fun parseToken(token: String, songId: String, line: Int): ParsedNote {
        val parts = token.split(':')
        require(parts.size <= 3) { "$songId 第 $line 行: '$token' 最多三段(音高:拍数:力度)" }
        val midi = parsePitch(parts[0], songId, line)
        val beats = if (parts.size >= 2) positiveFloat(parts[1], songId, line, "拍数") else 1f
        val velocity = if (parts.size == 3) velocity(parts[2], songId, line) else 1f
        return ParsedNote(midi, beats, velocity)
    }

    /** 音名或 MIDI 音符号;`r` / `-` 是休止(返回 null)。 */
    private fun parsePitch(token: String, songId: String, line: Int): Int? {
        if (token == "r" || token == "-") return null
        token.toIntOrNull()?.let { midi ->
            require(midi in 0..127) { "$songId 第 $line 行: 音高 $midi 超出 MIDI 范围(0..127)" }
            return midi
        }
        val match = NOTE_NAME.matchEntire(token)
            ?: throw IllegalArgumentException("$songId 第 $line 行: 看不懂的音高 '$token'(写成 C4、F#5、Bb3 或 60)")
        val step = match.groupValues[1].uppercase()[0]
        val accidental = match.groupValues[2]
        val octave = match.groupValues[3].toInt()
        var pitchClass = when (step) {
            'C' -> 0
            'D' -> 2
            'E' -> 4
            'F' -> 5
            'G' -> 7
            'A' -> 9
            else -> 11 // 'B'
        }
        pitchClass += when (accidental) {
            "#" -> 1
            "b" -> -1
            else -> 0
        }
        val midi = (octave + 1) * 12 + pitchClass
        require(midi in 0..127) { "$songId 第 $line 行: '$token' 超出 MIDI 范围(0..127)" }
        return midi
    }

    private fun positiveFloat(text: String, songId: String, line: Int, what: String): Float {
        val value = text.toFloatOrNull()
            ?: throw IllegalArgumentException("$songId 第 $line 行: $what '$text' 不是数字")
        require(value > 0f) { "$songId 第 $line 行: $what 必须是正数,当前是 $value" }
        return value
    }

    private fun velocity(text: String, songId: String, line: Int): Float {
        val value = text.toFloatOrNull()
            ?: throw IllegalArgumentException("$songId 第 $line 行: 力度 '$text' 不是数字")
        require(value in 0f..1f) { "$songId 第 $line 行: 力度必须是 0..1,当前是 $value" }
        return value
    }
}
