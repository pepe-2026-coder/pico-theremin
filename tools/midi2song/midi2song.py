#!/usr/bin/env python3
"""把标准 MIDI 文件(.mid)转成项目自己的曲子格式(.song)。

为什么要有这一步,而不是让 App 直接读 MIDI:
  * 运行时不用带 MIDI 解析器(多轨、running status、tempo map 都不用管);
  * 转出来是纯文本,能看、能 diff、能改,还能写清楚作者和许可;
  * 只保留这个乐器需要的东西(单声部的音高和时值),怀疑的地方一眼能看出来。

这是一个独立的离线工具,和 App、Gradle 构建都没有关系:App 只读 `.song`,不读 `.mid`。
用法(在仓库根目录):
    python3 tools/midi2song/midi2song.py 曲子.mid -o app/src/main/assets/songs/曲子.song
    python3 tools/midi2song/midi2song.py 曲子.mid --track 1 --grid 0.125 --title 小星星

自测:
    python3 tools/midi2song/test_midi2song.py

转换规则:
  * 时间以"拍"为单位(和 MIDI 的 PPQ 对齐),速度取文件里的第一个 tempo,写进 `# bpm`。
    文件里有变速时只发警告:这个乐器按恒速播放,变速要靠人工处理。
  * 自动挑一条轨道/通道当旋律(音符最多;一样多时取平均音高更高的那条),
    也可以用 --track / --channel 指定。
  * 单声部化:后一个音开始时截断前一个音,重叠会被去掉。
  * 起点和时值量化到 --grid(默认 1/16 拍);量化后时值不足一格的按一格算。
  * 力度按整首里最响的音归一化,只有明显更轻的音才写出来(:力度),免得文件里全是数字。

只依赖 Python 标准库。
"""

import argparse
import struct
import sys
from dataclasses import dataclass, field

NOTE_NAMES = ["C", "C#", "D", "D#", "E", "F", "F#", "G", "G#", "A", "A#", "B"]

# 力度低于最响的多少比例才写进文件
VELOCITY_PRINT_RATIO = 0.95


class MidiError(Exception):
    """MIDI 文件结构有问题。"""


@dataclass
class RawNote:
    start: int  # tick
    end: int  # tick
    midi: int
    velocity: int
    channel: int


@dataclass
class Voice:
    """一条轨道上的一个通道。"""

    track: int
    channel: int
    name: str = ""
    notes: list = field(default_factory=list)

    @property
    def mean_pitch(self):
        return sum(n.midi for n in self.notes) / len(self.notes) if self.notes else 0.0


@dataclass
class SongNote:
    start: float  # 拍
    beats: float
    midi: int
    velocity: float  # 0..1


# --------------------------------------------------------------------------
# MIDI 解析
# --------------------------------------------------------------------------


def read_vlq(data, pos):
    """读一个可变长度整数(delta time / meta 长度)。"""
    value = 0
    for _ in range(4):
        if pos >= len(data):
            raise MidiError("文件在可变长度整数处结束了")
        byte = data[pos]
        pos += 1
        value = (value << 7) | (byte & 0x7F)
        if byte < 0x80:
            return value, pos
    raise MidiError("可变长度整数超过 4 字节")


def parse_track(body, index, tempos, time_signatures):
    """解析一条轨道,返回它的 Voice 列表(按通道分组)。"""
    pos = 0
    tick = 0
    status = None
    name = ""
    open_notes = {}
    notes = []

    while pos < len(body):
        delta, pos = read_vlq(body, pos)
        tick += delta
        if pos >= len(body):
            break

        byte = body[pos]
        if byte == 0xFF:  # meta
            if pos + 1 >= len(body):
                raise MidiError(f"轨道 {index} 的 meta 事件不完整")
            meta_type = body[pos + 1]
            length, payload_pos = read_vlq(body, pos + 2)
            payload = body[payload_pos:payload_pos + length]
            if len(payload) != length:
                raise MidiError(f"轨道 {index} 的 meta 事件被截断")
            if meta_type == 0x51 and length == 3:  # tempo
                tempo = (payload[0] << 16) | (payload[1] << 8) | payload[2]
                if tempo > 0:
                    tempos.append((tick, tempo))
            elif meta_type == 0x58 and length >= 2:  # time signature
                time_signatures.append((tick, payload[0], 2 ** payload[1]))
            elif meta_type == 0x03:  # track name
                name = payload.decode("utf-8", "replace").strip()
            elif meta_type == 0x2F:  # end of track
                break
            pos = payload_pos + length
            continue

        if byte in (0xF0, 0xF7):  # sysex
            length, payload_pos = read_vlq(body, pos + 1)
            pos = payload_pos + length
            continue

        if byte & 0x80:
            status = byte
            pos += 1
        if status is None:
            raise MidiError(f"轨道 {index} 第一个事件没有状态字节")

        kind = status & 0xF0
        channel = status & 0x0F

        if kind in (0xC0, 0xD0):  # 单字节数据
            pos += 1
            continue
        if pos + 1 >= len(body):
            break
        first = body[pos]
        second = body[pos + 1]
        pos += 2

        if kind == 0x90 and second > 0:
            open_notes[(channel, first)] = (tick, second)
        elif kind == 0x80 or (kind == 0x90 and second == 0):
            opened = open_notes.pop((channel, first), None)
            if opened is not None and tick > opened[0]:
                notes.append(RawNote(opened[0], tick, first, opened[1], channel))

    # 没收尾的音按轨道结束时间算
    for (channel, pitch), (start, velocity) in open_notes.items():
        if tick > start:
            notes.append(RawNote(start, tick, pitch, velocity, channel))

    voices = {}
    for note in notes:
        voices.setdefault(note.channel, Voice(index, note.channel, name)).notes.append(note)
    return list(voices.values())


def parse_smf(data):
    """返回 (division, voices, tempos, time_signatures)。"""
    if len(data) < 14 or data[:4] != b"MThd":
        raise MidiError("不是 MIDI 文件(缺少 MThd)")
    header_len = struct.unpack(">I", data[4:8])[0]
    if header_len < 6:
        raise MidiError("MIDI 头长度不对")
    _, track_count, division = struct.unpack(">HHH", data[8:14])
    if division & 0x8000:
        raise MidiError("不支持 SMPTE 计时的 MIDI(SMPTE 帧率),请先导出成 PPQ 计时")

    pos = 8 + header_len
    voices = []
    tempos = []
    time_signatures = []
    for index in range(track_count):
        if data[pos:pos + 4] != b"MTrk":
            raise MidiError(f"第 {index} 条轨道不是 MTrk")
        length = struct.unpack(">I", data[pos + 4:pos + 8])[0]
        body = data[pos + 8:pos + 8 + length]
        if len(body) != length:
            raise MidiError(f"第 {index} 条轨道被截断")
        voices.extend(parse_track(body, index, tempos, time_signatures))
        pos += 8 + length

    voices = [v for v in voices if v.notes]
    if not voices:
        raise MidiError("文件里没有音符")
    return division, voices, tempos, time_signatures


# --------------------------------------------------------------------------
# 选旋律、量化、单声部化
# --------------------------------------------------------------------------


def choose_voice(voices, track=None, channel=None):
    candidates = [
        v for v in voices
        if (track is None or v.track == track) and (channel is None or v.channel == channel)
    ]
    if not candidates:
        raise MidiError("指定的轨道/通道上没有音符")
    # 音符最多的那条是旋律;一样多时取平均音高更高的(通常是旋律而不是低音)
    return max(candidates, key=lambda v: (len(v.notes), v.mean_pitch))


def quantize(notes, division, grid):
    """tick → 拍,并把起点和时值吸到网格上。"""
    snapped = []
    for note in notes:
        start = round(note.start / division / grid) * grid
        beats = round((note.end - note.start) / division / grid) * grid
        snapped.append((start, max(grid, beats), note.midi, note.velocity))
    snapped.sort(key=lambda item: (item[0], -item[2]))

    # 同一个位置上叠着的音只留一个(通常是和弦的最高音)
    unique = []
    for item in snapped:
        if unique and abs(item[0] - unique[-1][0]) < 1e-9:
            continue
        unique.append(item)

    # 单声部化:后一个音开始时截断前一个音
    mono = []
    for i, (start, beats, midi, velocity) in enumerate(unique):
        if i + 1 < len(unique):
            limit = unique[i + 1][0] - start
            if limit > 1e-9:
                beats = min(beats, limit)
            else:
                continue
        mono.append(SongNote(start, beats, midi, velocity))
    return mono


# --------------------------------------------------------------------------
# 生成 .song 文本
# --------------------------------------------------------------------------


def note_name(midi):
    return f"{NOTE_NAMES[midi % 12]}{midi // 12 - 1}"


def format_number(value):
    """整数就不带小数点,否则最多 4 位小数。"""
    if abs(value - round(value)) < 1e-6:
        return str(int(round(value)))
    return f"{value:.4f}".rstrip("0").rstrip(".")


def render_notes(notes, beats_per_bar):
    """把音符排成带小节线的几行。"""
    peak = max((n.velocity for n in notes), default=127)
    parts = []
    cursor = 0.0
    for note in notes:
        if note.start > cursor + 1e-6:
            parts.append(("rest", note.start - cursor))
            cursor = note.start
        parts.append(("note", note))
        cursor = note.start + note.beats

    lines = []
    line = []
    position = 0.0
    bar_end = float(beats_per_bar)
    for kind, item in parts:
        if kind == "rest":
            line.append(f"r:{format_number(item)}")
            position += item
        else:
            velocity = item.velocity / peak
            token = f"{note_name(item.midi)}:{format_number(item.beats)}"
            if velocity < VELOCITY_PRINT_RATIO:
                token += f":{velocity:.2f}"
            line.append(token)
            position += item.beats
        if position >= bar_end - 1e-6:
            line.append("|")
            lines.append(" ".join(line))
            line = []
            while bar_end <= position + 1e-6:
                bar_end += beats_per_bar
    if line:
        lines.append(" ".join(line))
    return "\n".join(lines)


def build_song_text(title, composer, license_note, order, bpm, beats_per_bar, notes, source):
    header = [f"# title: {title}"]
    if composer:
        header.append(f"# composer: {composer}")
    if license_note:
        header.append(f"# license: {license_note}")
    header += [
        f"# bpm: {bpm:.4f}".rstrip("0").rstrip("."),
        f"# beats: {beats_per_bar}",
        f"# order: {order}",
    ]
    if source:
        header.append(f"# source: {source}")
    return "\n".join(header) + "\n\n" + render_notes(notes, beats_per_bar) + "\n"


def convert(data, *, title, composer, license_note, order, track=None, channel=None,
            grid=0.25, bpm_override=None, source=""):
    division, voices, tempos, time_signatures = parse_smf(data)
    voice = choose_voice(voices, track, channel)

    tempos.sort(key=lambda item: item[0])
    bpm = 60_000_000 / tempos[0][1] if tempos else 120.0
    distinct = {tempo for _, tempo in tempos}
    warnings = []
    if len(distinct) > 1:
        warnings.append(
            f"文件里有 {len(distinct)} 种速度,只用了第一个({bpm:.2f});变速部分会变形,请人工确认"
        )
    if bpm_override is not None:
        bpm = bpm_override

    beats_per_bar = 4
    if time_signatures:
        time_signatures.sort(key=lambda item: item[0])
        beats_per_bar = time_signatures[0][1]

    notes = quantize(voice.notes, division, grid)
    if not notes:
        raise MidiError("量化之后没有剩下音符")

    text = build_song_text(
        title=title,
        composer=composer,
        license_note=license_note,
        order=order,
        bpm=bpm,
        beats_per_bar=beats_per_bar,
        notes=notes,
        source=source,
    )
    return text, voice, notes, warnings


# --------------------------------------------------------------------------


def main(argv=None):
    parser = argparse.ArgumentParser(description="把 .mid 转成项目的 .song 文本格式")
    parser.add_argument("input", nargs="?", help="输入 .mid 文件")
    parser.add_argument("-o", "--output", help="输出 .song 文件;省略时打印到标准输出")
    parser.add_argument("--title", default=None, help="曲子标题,默认用文件名")
    parser.add_argument("--composer", default="", help="作者")
    parser.add_argument("--license", dest="license_note", default="未知", help="许可,例如 公有领域 / CC0 / 已授权")
    parser.add_argument("--order", type=int, default=100, help="曲库里的显示顺序,小的在前")
    parser.add_argument("--track", type=int, default=None, help="只取这条轨道的音符")
    parser.add_argument("--channel", type=int, default=None, help="只取这个通道的音符")
    parser.add_argument("--grid", type=float, default=0.25, help="量化网格(拍),默认 0.25")
    parser.add_argument("--bpm", type=float, default=None, help="覆盖文件里的速度")
    args = parser.parse_args(argv)

    if not args.input:
        parser.error("需要输入 .mid 文件")

    with open(args.input, "rb") as handle:
        data = handle.read()
    title = args.title or args.input.rsplit("/", 1)[-1].rsplit(".", 1)[0]
    try:
        text, voice, notes, warnings = convert(
            data,
            title=title,
            composer=args.composer,
            license_note=args.license_note,
            order=args.order,
            track=args.track,
            channel=args.channel,
            grid=args.grid,
            bpm_override=args.bpm,
            source=args.input.rsplit("/", 1)[-1],
        )
    except MidiError as error:
        print(f"转换失败:{error}", file=sys.stderr)
        return 1

    for warning in warnings:
        print(f"注意:{warning}", file=sys.stderr)
    print(
        f"轨道 {voice.track} 通道 {voice.channel},用了 {len(notes)} 个音,"
        f"音域 {min(n.midi for n in notes)}..{max(n.midi for n in notes)}",
        file=sys.stderr,
    )

    if args.output:
        with open(args.output, "w", encoding="utf-8") as handle:
            handle.write(text)
        print(f"写入 {args.output}", file=sys.stderr)
    else:
        sys.stdout.write(text)
    return 0


if __name__ == "__main__":
    sys.exit(main())
