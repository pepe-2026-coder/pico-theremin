# midi2song

一个独立的离线小工具:把标准 MIDI 文件(`.mid`)转成项目自己的曲子格式(`.song`)。

它和 App、Gradle 构建都没有关系:App 只读 `.song`,不读 `.mid`,APK 里也不带任何 MIDI 解析代码。
这个工具的作用只是"快速把现成的 MIDI 变成能放进 `assets/songs/` 的文本"。

## 用法

在仓库根目录:

```bash
python3 tools/midi2song/midi2song.py 曲子.mid -o app/src/main/assets/songs/曲子.song
python3 tools/midi2song/midi2song.py 曲子.mid --track 1 --grid 0.125 --title 小星星
python3 tools/midi2song/midi2song.py 曲子.mid            # 不写 -o 就打印到屏幕
```

| 参数 | 说明 |
|---|---|
| `-o, --output` | 输出文件;省略时打到标准输出 |
| `--title` / `--composer` / `--license` | 写进曲子头部的元数据,`--license` 默认是"未知" |
| `--order` | 曲库里的显示顺序,小的在前,默认 100 |
| `--track` / `--channel` | 指定用哪条轨道/通道;默认自动挑旋律 |
| `--grid` | 量化网格(拍),默认 0.25,也就是 1/16 |
| `--bpm` | 覆盖文件里的速度 |

只依赖 Python 标准库,不需要 pip 装东西。

## 转换规则

- **时间以拍为单位**,和 MIDI 的 PPQ 对齐;速度取文件里的第一个 tempo,写进 `# bpm`。
- **自动挑旋律**:音符最多的那条轨道/通道;一样多时取平均音高更高的那条(通常是旋律而不是低音)。
- **单声部化**:后一个音开始时截断前一个音;同一时刻叠着的和弦只留最高的音。
- **量化**:起点和时值吸到 `--grid` 上;量化后时值不足一格按一格算。
- **力度**按整首里最响的音归一化,只有明显更轻的音才写出来(`音高:拍数:力度`),免得文件里全是数字。

## 已知限制

- **变速不处理**:文件里有多个 tempo 时只用一个,并且会警告。这个乐器按恒速播放,变速需要人工改。
- **只取一条声部**:复调、多声部的曲子只能取其中一条;伴奏不会保留。
- **SMPTE 计时**的文件直接拒绝(请先导出成 PPQ 计时)。
- 不需要鼓轨、歌词、弯音轮:这些信息在 `.song` 里没有意义。

## 自测

```bash
python3 tools/midi2song/test_midi2song.py
```

测试里现造 MIDI(不依赖二进制素材),覆盖:挑轨、量化、休止、力度归一、和弦去重、
变速警告、拒绝非 MIDI / SMPTE 文件,以及"输出的文本符合 App 那边 `.song` 解析器的语法"。
