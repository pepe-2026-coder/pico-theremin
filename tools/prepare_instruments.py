#!/usr/bin/env python3
"""把下载的单音录音处理成应用能用的采样音区。

用法:
    python3 tools/prepare_instruments.py [config.json]

config.json 例子(仓库里有一份 tools/instruments.config.json):
{
  "outDir": "app/src/main/assets/instruments",
  "cacheDir": "downloads/instruments",
  "instruments": {
    "erhu": [
      {
        "url": "https://example.org/erhu_a4.wav",
        "midi": 69,
        "license": "CC0 1.0",
        "attribution": "..."
      }
    ]
  }
}

每个条目的 source(本地路径)或 url(下载地址)二选一。给了 url 时,文件会先下载到 cacheDir
(已存在则不重复下载);下载先直连,失败再走环境变量里的代理。

每个文件依次:
  1. 用 ffmpeg 解码成单声道 48 kHz;
  2. 裁掉首尾静音,如果后面还有别的音,只保留第一个音;
  3. 跳过起音,取持续段的前 1 秒左右作为循环段,长度对齐到整数个周期;
  4. 测基频(自相关 + 八度纠正),作为这个音区的基准频率;配置里给了 "midi" 提示音高时,八度以提示为准;
  5. 循环段的末尾与循环起点之前的一小段做线性交叉淡化,这样循环播放时接缝处波形连续;
  6. 归一化到统一的响度,写成 16 位单声道 WAV;
  7. 写 manifest.json(音区、循环点、来源和授权信息)。

依赖:ffmpeg、numpy。
"""
import json
import os
import subprocess
import sys
import wave

import numpy as np

SR = 48000
TARGET_RMS = 0.16
MAX_PEAK = 0.98
CROSSFADE_SECONDS = 0.03
MAX_LOOP_SECONDS = 1.0


def download(url, target):
    """下载到 target(已存在则跳过)。先直连,失败再走代理。"""
    if os.path.exists(target) and os.path.getsize(target) > 1000:
        return
    os.makedirs(os.path.dirname(target), exist_ok=True)
    for args in (["--noproxy", "*"], []):
        result = subprocess.run(
            ["curl", "-fsSL", "-m", "120", "--retry", "1", *args, "-o", target, url],
            capture_output=True, text=True,
        )
        if result.returncode == 0 and os.path.exists(target) and os.path.getsize(target) > 1000:
            return
    raise RuntimeError(f"download failed: {url}")


def decode(path):
    cmd = ["ffmpeg", "-v", "error", "-i", path, "-ac", "1", "-ar", str(SR), "-f", "f32le", "-"]
    raw = subprocess.run(cmd, check=True, capture_output=True).stdout
    x = np.frombuffer(raw, dtype=np.float32).astype(np.float64)
    if len(x) < SR // 10:
        raise ValueError("decoded audio is too short")
    return x


def trim(x, threshold_db=-40.0, margin=0.02):
    peak = float(np.max(np.abs(x)))
    if peak <= 0:
        raise ValueError("silent file")
    threshold = peak * 10 ** (threshold_db / 20)
    idx = np.nonzero(np.abs(x) > threshold)[0]
    start = max(0, int(idx[0]) - int(margin * SR))
    end = min(len(x), int(idx[-1]) + int(margin * SR))
    return start, end


def first_note_end(x, start, end, gap=0.15):
    """如果录音里接着还有别的音,在第一个足够长的静音间隙处截断。"""
    env = np.abs(x[start:end])
    win = int(0.01 * SR)
    smooth = np.convolve(env, np.ones(win) / win, mode="same")
    threshold = float(smooth.max()) * 10 ** (-45 / 20)
    run = 0
    need = int(gap * SR)
    earliest = int(0.3 * SR)
    for i, quiet in enumerate(smooth < threshold):
        run = run + 1 if quiet else 0
        if run >= need and i > earliest:
            return start + i - run + 1
    return end


def autocorr_f0(x):
    """自相关测基频:取第一个足够高的自相关峰(避免选到倍周期)。返回 (频率 Hz, 清晰度)。"""
    n = len(x)
    w = x * np.hanning(n)
    nfft = 1 << (2 * n - 1).bit_length()
    spec = np.fft.rfft(w, nfft)
    ac = np.fft.irfft(spec * np.conj(spec))[:n]
    ac = ac / ac[0]
    lo = int(SR / 3000)
    hi = min(int(SR / 50), n - 2)
    region = ac[lo:hi]
    peak = float(region.max())
    lag = lo
    for i in range(1, len(region) - 1):
        if region[i] >= region[i - 1] and region[i] >= region[i + 1] and region[i] >= 0.85 * peak:
            lag = lo + i
            break
    a, b, c = ac[lag - 1], ac[lag], ac[lag + 1]
    denom = a - 2 * b + c
    if denom != 0:
        lag = lag + 0.5 * (a - c) / denom
    return SR / lag, float(ac[int(round(lag))])


def peak_near(freqs, spec, target, tolerance=0.03):
    mask = (freqs >= target * (1 - tolerance)) & (freqs <= target * (1 + tolerance))
    return float(spec[mask].max()) if mask.any() else 0.0


def detect_f0(x, hint_midi=None):
    """测基频。返回 (频率 Hz, 清晰度)。

    自相关给出的候选可能偏高一个八度(高次谐波很强时,半周期的自相关峰也很高)。
    两种办法纠正:
      1. 频谱里如果存在"候选频率的一半或三分之一"的分量,说明真正的基频更低;
      2. 给了提示音高 [hint_midi] 时(来源页面或人工核对过的音高),直接取最接近提示值的那个八度。
    """
    hz, clarity = autocorr_f0(x)

    n = len(x)
    spec = np.abs(np.fft.rfft(x * np.hanning(n)))
    freqs = np.fft.rfftfreq(n, 1.0 / SR)
    strong = float(spec.max())
    for divisor in (2, 3):
        if peak_near(freqs, spec, hz / divisor) >= 0.10 * strong:
            hz = hz / divisor
            break

    if hint_midi is not None:
        target = 440.0 * 2 ** ((hint_midi - 69) / 12.0)
        hz = min((hz * 2.0 ** k for k in range(-3, 4)), key=lambda c: abs(12 * np.log2(c / target)))
    return hz, clarity


def choose_loop(x, start, end):
    """选循环段:跳过起音,取持续段的前 1 秒左右,避开尾音。返回 (循环起点, 循环长度)。"""
    length = end - start
    attack = min(int(0.15 * SR), length // 4)
    s = start + attack
    steady = int((end - s) * 0.75)
    loop_length = min(int(MAX_LOOP_SECONDS * SR), steady)
    if loop_length < int(0.1 * SR):
        raise ValueError("note is too short to loop")
    return s, loop_length


def write_wav(path, x):
    pcm = np.clip(np.round(x * 32767.0), -32768, 32767).astype("<i2")
    with wave.open(path, "wb") as w:
        w.setnchannels(1)
        w.setsampwidth(2)
        w.setframerate(SR)
        w.writeframes(pcm.tobytes())


def midi_from_hz(hz):
    return 69 + 12 * np.log2(hz / 440.0)


def process_zone(entry, out_dir, index, cache_dir):
    if entry.get("source"):
        source = entry["source"]
    else:
        source = os.path.join(cache_dir, entry["url"].rsplit("/", 1)[-1])
        download(entry["url"], source)
    x = decode(source)
    start, end = trim(x)
    end = first_note_end(x, start, end)
    if "end" in entry:
        end = min(end, start + int(float(entry["end"]) * SR))

    loop_start, loop_length = choose_loop(x, start, end)
    hint = entry.get("midi")
    hz, clarity = detect_f0(x[loop_start:loop_start + loop_length], hint)
    # 循环长度对齐到整数个周期,交叉淡化时相位更一致
    period = SR / hz
    loop_length = max(1, int(round(loop_length / period))) * period
    loop_end = loop_start + int(round(loop_length))
    cross = min(int(CROSSFADE_SECONDS * SR), loop_end - loop_start, loop_start - start)
    if cross < 8:
        raise ValueError("not enough room before the loop for a crossfade")

    # 只保留起音到循环终点之后一点点(循环之后的尾音用不到)
    tail = int(0.03 * SR)
    data = x[start:min(len(x), loop_end + tail)].copy()
    loop_start -= start
    loop_end -= start

    rms = float(np.sqrt(np.mean(data[loop_start:loop_end] ** 2)))
    scale = TARGET_RMS / rms if rms > 1e-9 else 1.0
    peak = float(np.max(np.abs(data))) * scale
    if peak > MAX_PEAK:
        scale *= MAX_PEAK / peak
    data *= scale

    # 循环末尾与循环起点之前的一小段线性交叉淡化:循环跳回起点时波形连续
    before = data[loop_start - cross:loop_start].copy()
    weight = np.linspace(0.0, 1.0, cross)
    data[loop_end - cross:loop_end] = data[loop_end - cross:loop_end] * (1.0 - weight) + before * weight

    fade_in = int(0.003 * SR)
    fade_out = int(0.005 * SR)
    data[:fade_in] *= np.linspace(0.0, 1.0, fade_in)
    data[-fade_out:] *= np.linspace(1.0, 0.0, fade_out)

    midi = int(round(float(midi_from_hz(hz))))
    if hint is not None and abs(float(midi_from_hz(hz)) - hint) > 0.5:
        print(f"    警告: 实测音高 {midi_from_hz(hz):.2f} 与提示值 {hint} 相差超过半音,请核对")
    name = f"{midi}_{index}.wav"
    write_wav(os.path.join(out_dir, name), data)
    print(
        f"    {os.path.basename(source)}: {midi} ({hz:.1f} Hz, 清晰度 {clarity:.2f}), "
        f"长度 {len(data) / SR:.2f}s, 循环 {loop_start / SR:.2f}-{loop_end / SR:.2f}s"
    )
    if clarity < 0.5:
        print("    警告: 基频不够清晰(可能有噪声或混响)")
    zone = {
        "midi": midi,
        "file": name,
        "baseHz": round(hz, 3),
        "loopStart": int(loop_start),
        "loopEnd": int(loop_end),
    }
    for key in ("url", "license", "attribution"):
        if entry.get(key):
            zone[key] = entry[key]
    return zone


def main():
    if len(sys.argv) > 2:
        print(__doc__)
        sys.exit(1)
    config_path = sys.argv[1] if len(sys.argv) == 2 else os.path.join(os.path.dirname(__file__), "instruments.config.json")
    with open(config_path, encoding="utf-8") as f:
        config = json.load(f)
    out_root = config.get("outDir", "app/src/main/assets/instruments")
    cache_dir = config.get("cacheDir", "downloads/instruments")
    for instrument, entries in config["instruments"].items():
        out_dir = os.path.join(out_root, instrument.lower())
        os.makedirs(out_dir, exist_ok=True)
        for old in os.listdir(out_dir):
            if old.endswith(".wav"):
                os.remove(os.path.join(out_dir, old))
        print(f"{instrument}:")
        zones = {}
        for index, entry in enumerate(entries):
            try:
                zone = process_zone(entry, out_dir, index, cache_dir)
            except Exception as error:  # noqa: BLE001
                print(f"    跳过 {entry.get('source') or entry.get('url')}: {error}")
                continue
            # 同一个音高只留循环段最长的那个
            previous = zones.get(zone["midi"])
            if previous is None or zone["loopEnd"] - zone["loopStart"] > previous["loopEnd"] - previous["loopStart"]:
                if previous is not None:
                    os.remove(os.path.join(out_dir, previous["file"]))
                zones[zone["midi"]] = zone
            else:
                os.remove(os.path.join(out_dir, zone["file"]))
        manifest = {"sampleRate": SR, "zones": [zones[k] for k in sorted(zones)]}
        with open(os.path.join(out_dir, "manifest.json"), "w", encoding="utf-8") as f:
            json.dump(manifest, f, ensure_ascii=False, indent=2)
        notes = [z["midi"] for z in manifest["zones"]]
        print(f"    写入 {len(notes)} 个音区 ({min(notes)}–{max(notes)}) -> {out_dir}/manifest.json")


if __name__ == "__main__":
    main()
