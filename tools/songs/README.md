# songs — 手工转录的曲子源

这个目录放"没有现成 MIDI、但旋律是公有领域"的曲子的源文件。

为什么要有它:项目里所有曲子都是 `MIDI → tools/midi2song → .song` 转出来的,
这样音高、节奏、速度都经过一次机器转换,不会在手抄 `.song` 时敲错。
但《送别》这类曲子在 Mutopia / IMSLP / Commons 上找不到可以直接用的 PD/CC MIDI
(只有简谱、扫描谱或录音),于是先把简谱上的音符写成 MIDI,再走同一条转换链。

## 送别

- 旋律:John P. Ordway《Dreaming of Home and Mother》(1851),公有领域;
  李叔同 1915 年填词。曲子里只用了旋律。
- 转录依据:三份互相独立的 1=C / 1=E / 1=F 简谱(马氏制谱 2021 版、词曲网版等),
  逐音核对一致;`# bpm: 76` 取简谱标注的 ♩=76。
- 源文件:`midi/songbie.mid`,1=F、4/4、16 小节(64 拍),力度统一;
  `.song` 由 `tools/midi2song/midi2song.py` 转出,没有再手改。

## 重新生成

```bash
python3 tools/midi2song/midi2song.py tools/songs/midi/songbie.mid --grid 0.25 \
    --title 送别 --composer "约翰·庞德·奥特威 / 李叔同 词" --license 公有领域 --order 7 \
    --source "手工按公有领域简谱转录(1=F 4/4, ♩=76);旋律 John P. Ordway 1851《Dreaming of Home and Mother》" \
    -o app/src/main/assets/songs/songbie.song
```
