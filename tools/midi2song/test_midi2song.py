#!/usr/bin/env python3
"""midi2song 的自测。

    python3 tools/midi2song/test_midi2song.py

MIDI 文件在测试里现造(不依赖任何二进制素材),所以这个工具可以独立验证:
造一个两轨的文件 → 转成 .song → 检查挑轨、量化、休止、力度、和弦去重都对,
并且输出的文本符合 App 那边 `.song` 解析器的语法。
"""

import os
import re
import struct
import sys
import unittest

sys.path.insert(0, os.path.dirname(os.path.abspath(__file__)))

import midi2song  # noqa: E402


# --------------------------------------------------------------------------
# 造 MIDI 素材
# --------------------------------------------------------------------------


def vlq(value):
    out = bytearray([value & 0x7F])
    value >>= 7
    while value:
        out.insert(0, 0x80 | (value & 0x7F))
        value >>= 7
    return bytes(out)


def meta(delta, payload):
    return (delta, payload)


def conductor_track(tempo=500_000, beats_per_bar=4, denominator_power=2):
    """只有 tempo 和拍号,没有音符。[denominator_power] 是 2 的幂,2 = 4/4,3 = 6/8。"""
    body = bytearray()
    body += vlq(0) + b"\xff\x51\x03" + tempo.to_bytes(3, "big")
    body += vlq(0) + b"\xff\x58\x04" + bytes([beats_per_bar, denominator_power, 24, 8])
    body += vlq(0) + b"\xff\x2f\x00"
    return b"MTrk" + struct.pack(">I", len(body)) + bytes(body)


def note_and_cc_track(notes, ccs, name="", channel=0):
    """notes: [(start_tick, duration_ticks, pitch, velocity)];
    ccs: [(tick, controller, value)]。和音符写在同一条轨道里,控制器排在音符前。"""
    events = []
    for tick, controller, value in ccs:
        events.append((tick, 0, bytes([0xB0 | channel, controller, value])))
    for start, duration, pitch, velocity in notes:
        events.append((start, 1, bytes([0x90 | channel, pitch, velocity])))
        events.append((start + duration, 2, bytes([0x80 | channel, pitch, 0])))
    events.sort(key=lambda item: (item[0], item[1]))

    body = bytearray()
    if name:
        encoded = name.encode("utf-8")
        body += vlq(0) + b"\xff\x03" + vlq(len(encoded)) + encoded
    last = 0
    for tick, _, payload in events:
        body += vlq(tick - last) + payload
        last = tick
    body += vlq(0) + b"\xff\x2f\x00"
    return b"MTrk" + struct.pack(">I", len(body)) + bytes(body)


def note_track(notes, name="", channel=0):
    """notes: [(start_tick, duration_ticks, pitch, velocity)]。"""
    events = []
    for start, duration, pitch, velocity in notes:
        events.append((start, 1, bytes([0x90 | channel, pitch, velocity])))
        events.append((start + duration, 0, bytes([0x80 | channel, pitch, 0])))
    events.sort(key=lambda item: (item[0], item[1]))

    body = bytearray()
    if name:
        encoded = name.encode("utf-8")
        body += vlq(0) + b"\xff\x03" + vlq(len(encoded)) + encoded
    last = 0
    for tick, _, payload in events:
        body += vlq(tick - last) + payload
        last = tick
    body += vlq(0) + b"\xff\x2f\x00"
    return b"MTrk" + struct.pack(">I", len(body)) + bytes(body)


def smf(tracks, division=480, fmt=1):
    return b"MThd" + struct.pack(">IHHH", 6, fmt, len(tracks), division) + b"".join(tracks)


def two_track_song():
    """C4 | 休止 | E4(轻) | 和弦 C4+E4+G4 | G4,另有一条低音轨。"""
    melody = note_track(
        [
            (0, 480, 60, 100),
            (960, 480, 64, 50),
            (2400, 960, 60, 100),
            (2400, 960, 64, 100),
            (2400, 960, 67, 100),
            (3360, 960, 67, 100),
        ],
        name="melody",
    )
    bass = note_track([(0, 1920, 36, 60)], name="bass")
    return smf([conductor_track(), melody, bass])


# --------------------------------------------------------------------------
# 检查输出能不能被 App 那边的解析器接受
# --------------------------------------------------------------------------

NOTE_TOKEN = re.compile(r"^(r|[A-G]#?-?\d+):(\d+(?:\.\d+)?)(?::(\d*\.?\d+))?$")


def assert_parsable(test, text):
    notes = 0
    for line in text.splitlines():
        line = line.strip()
        if not line or line.startswith("#"):
            continue
        for token in line.replace("|", " ").split():
            match = NOTE_TOKEN.match(token)
            test.assertIsNotNone(match, f"App 的解析器看不懂这个记号: {token!r}")
            if match.group(1) != "r":
                notes += 1
    test.assertGreater(notes, 0, "输出的曲子里没有音符")


class MidiParseTest(unittest.TestCase):
    def test_reads_a_normal_file(self):
        division, voices, tempos, signatures = midi2song.parse_smf(two_track_song())
        self.assertEqual(480, division)
        self.assertEqual(500_000, tempos[0][1])
        self.assertEqual(4, signatures[0][1])
        self.assertEqual(2, len(voices))
        self.assertEqual("melody", voices[0].name)
        self.assertEqual(6, len(voices[0].notes))

    def test_rejects_files_that_are_not_midi(self):
        with self.assertRaises(midi2song.MidiError):
            midi2song.parse_smf(b"RIFF....WAVE")

    def test_rejects_smpte_timing(self):
        # 最高位为 1 表示 SMPTE 帧率计时,不是 PPQ,这种文件不处理
        with self.assertRaises(midi2song.MidiError):
            midi2song.parse_smf(smf([conductor_track()], division=0xE728))

    def test_rejects_a_file_without_notes(self):
        with self.assertRaises(midi2song.MidiError):
            midi2song.parse_smf(smf([conductor_track()]))


class ChooseVoiceTest(unittest.TestCase):
    def test_picks_the_voice_with_the_most_notes(self):
        _, voices, _, _ = midi2song.parse_smf(two_track_song())
        self.assertEqual("melody", midi2song.choose_voice(voices).name)

    def test_can_be_told_which_track_to_use(self):
        _, voices, _, _ = midi2song.parse_smf(two_track_song())
        self.assertEqual("bass", midi2song.choose_voice(voices, track=2).name)

    def test_missing_track_is_an_error(self):
        _, voices, _, _ = midi2song.parse_smf(two_track_song())
        with self.assertRaises(midi2song.MidiError):
            midi2song.choose_voice(voices, track=7)


class ConvertTest(unittest.TestCase):
    def convert(self, data=None, **kwargs):
        options = dict(
            title="测试曲",
            composer="自测",
            license_note="公有领域",
            order=9,
            grid=0.25,
            source="test.mid",
        )
        options.update(kwargs)
        return midi2song.convert(data or two_track_song(), **options)

    def test_writes_the_header(self):
        text, voice, notes, warnings = self.convert()
        self.assertIn("# title: 测试曲", text)
        self.assertIn("# composer: 自测", text)
        self.assertIn("# license: 公有领域", text)
        self.assertIn("# bpm: 120", text)
        self.assertIn("# beats: 4", text)
        self.assertIn("# order: 9", text)
        self.assertEqual([], warnings)
        self.assertEqual("melody", voice.name)

    def test_quantizes_to_beats(self):
        _, _, notes, _ = self.convert()
        self.assertEqual([0.0, 2.0, 5.0, 7.0], [n.start for n in notes])
        self.assertEqual([1.0, 1.0, 2.0, 2.0], [n.beats for n in notes])

    def test_drops_overlapping_notes(self):
        # 和弦(同一时刻三个音)在单声部乐器上只能留一个,取最高的
        _, _, notes, _ = self.convert()
        self.assertEqual([60, 64, 67, 67], [n.midi for n in notes])
        self.assertEqual({0.0, 2.0, 5.0, 7.0}, {n.start for n in notes})

    def test_finer_grid_keeps_sixteenth_notes(self):
        melody = note_track([(0, 240, 60, 100), (240, 240, 62, 100)])
        data = smf([conductor_track(), melody])
        _, _, fine, _ = self.convert(data, grid=0.25)
        self.assertEqual([0.0, 0.5], [n.start for n in fine])
        self.assertEqual([0.5, 0.5], [n.beats for n in fine])
        # 网格放到一拍:两个十六分音吸到同一格,去重后只剩一个
        _, _, coarse, _ = self.convert(data, grid=1.0)
        self.assertEqual(1, len(coarse))

    def test_rest_keeps_the_gap(self):
        text, _, _, _ = self.convert()
        self.assertIn("r:", text)
        self.assert_in_order(text, ["C4:1", "r:", "E4:1"])

    def assert_in_order(self, text, tokens):
        flat = text.replace("|", " ").split()
        positions = []
        for token in tokens:
            for i, item in enumerate(flat):
                if item.startswith(token):
                    positions.append(i)
                    break
            else:
                self.fail(f"输出里找不到 {token!r}")
        self.assertEqual(sorted(positions), positions, f"记号顺序不对: {flat}")

    def test_velocity_is_normalised_and_only_printed_when_quieter(self):
        text, _, notes, _ = self.convert()
        # 最响的音是 100,轻的那个是 50 → 0.5
        self.assertIn("E4:1:0.5", text)
        self.assertNotIn("C4:1:", text)

    def test_output_matches_the_app_parser_grammar(self):
        text, _, _, _ = self.convert()
        assert_parsable(self, text)

    def test_bpm_can_be_overridden(self):
        text, _, _, _ = self.convert(bpm_override=90)
        self.assertIn("# bpm: 90", text)

    def test_channel_volume_becomes_velocity(self):
        # LilyPond 把渐弱写在 CC7 上:第二个音开始时的通道音量是 64/127
        notes = [(0, 480, 60, 100), (480, 480, 62, 100), (960, 480, 64, 100)]
        ccs = [(0, 7, 127), (480, 7, 64)]
        data = smf([conductor_track(), note_and_cc_track(notes, ccs, name="melody")])
        text, _, converted, _ = self.convert(data)
        self.assertEqual(2, sum(1 for n in converted if n.velocity < 100))
        self.assertIn("D4:1:0.5", text)
        self.assertIn("E4:1:0.5", text)

    def test_expression_cc11_also_scales_velocity(self):
        notes = [(0, 480, 60, 100), (480, 480, 62, 100)]
        ccs = [(480, 11, 64)]
        data = smf([conductor_track(), note_and_cc_track(notes, ccs, name="melody")])
        text, _, _, _ = self.convert(data)
        self.assertIn("D4:1:0.5", text)

    def test_dynamics_can_be_switched_off(self):
        notes = [(0, 480, 60, 100), (480, 480, 62, 100)]
        ccs = [(480, 7, 32)]
        data = smf([conductor_track(), note_and_cc_track(notes, ccs, name="melody")])
        text, _, _, _ = self.convert(data, dynamics=False)
        self.assertIn("D4:1", text)
        self.assertNotIn("D4:1:", text)

    def test_inner_voice_does_not_cut_the_sustained_melody(self):
        # 旋律 B 长音还在响的时候,内声部在反拍起了一个低音:
        # 不能把长音截断、再把内声部音插进来。
        melody = note_track(
            [
                (0, 960, 71, 100),
                (960, 480, 69, 100),
                (0, 960, 67, 100),
                (240, 240, 64, 100),
                (720, 240, 62, 100),
            ],
            name="upper",
        )
        data = smf([conductor_track(), melody])
        _, _, notes, _ = self.convert(data)
        self.assertEqual([71, 69], [n.midi for n in notes])
        self.assertEqual([2.0, 1.0], [n.beats for n in notes])

    def test_repeated_note_stays_two_notes(self):
        melody = note_track([(0, 480, 60, 100), (480, 480, 60, 100)], name="melody")
        data = smf([conductor_track(), melody])
        _, _, notes, _ = self.convert(data)
        self.assertEqual([60, 60], [n.midi for n in notes])
        self.assertEqual([1.0, 1.0], [n.beats for n in notes])

    def test_six_eight_is_three_quarter_beats_per_bar(self):
        melody = note_track([(0, 720, 60, 100), (720, 720, 62, 100)])
        data = smf([conductor_track(beats_per_bar=6, denominator_power=3), melody])
        text, _, _, _ = self.convert(data)
        self.assertIn("# beats: 3", text)

    def test_warns_about_tempo_changes(self):
        melody = note_track([(0, 480, 60, 100), (480, 480, 62, 100)])
        # 两条轨道各带一个不同的 tempo,模拟变速
        data = smf([conductor_track(tempo=500_000), conductor_track(tempo=400_000), melody])
        _, _, _, warnings = self.convert(data)
        self.assertTrue(warnings, "变速应该给出警告")
        self.assertIn("速度", warnings[0])


if __name__ == "__main__":
    unittest.main(verbosity=2)
