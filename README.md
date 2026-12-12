# 特雷门琴 · PICO Spatial

**在 PICO OS 6 的空间里，用裸手演奏一台真正的特雷门琴。**

![PICO OS 6](https://img.shields.io/badge/PICO%20OS-6-5C2D91)
![Spatial SDK](https://img.shields.io/badge/Spatial%20SDK-6.3.4-C9A35C)
![Kotlin](https://img.shields.io/badge/Kotlin-2.1-7F52FF?logo=kotlin&logoColor=white)
![License](https://img.shields.io/badge/License-MIT-3DA639)

特雷门琴（Theremin）是 1920 年问世的电子乐器：演奏者不接触琴身，双手与两根天线的距离改变电容，
进而改变振荡器的频率和增益。这个项目把整条链路搬进了 PICO 的空间——共享空间里摆一台琴，
点「开始演奏」进入 Full Space，用手部追踪演奏。

![特雷门琴在 PICO 共享空间中](docs/showcase/screenshots/Screenshot_2026.12.12-13.05.14.jpeg)

> PICO 4 Ultra 真机实拍：共享空间中的体积窗口、控制台与小桌上的特雷门琴。
> 更多画面与录屏见 [docs/showcase](docs/showcase/README.md)。

## 功能

- **裸手演奏**：右手靠近右侧音高天线，音高升高；取手上离天线最近的部位，手指微调即可精确控制。
  左手在左侧音量环正上方抬高音量，手不在环上方时静音。
- **真实发声模型**：手 → 天线电容 → 可变振荡器 → 与固定振荡器混频出差频；音量天线控制增益。
  音域、线性度、吸附到标准音都可调。
- **空间交互**：握拳抓桌调整高度、距离和朝向；捏住琴身两侧拉宽；捏一下 POWER 开关。
  摆放、宽度和全部设置都会记住。
- **沉浸舞台**：演奏 Stage 是一座四面台剧院，也可以一键切回真实房间；琴、桌面和面板始终清晰。
- **游戏模式**：3D 音符跑道，音准 + 音量双判定，连击、得分和 S/A/B/C 评级。
- **可扩展内容**：8 首公有领域 / CC 授权旋律，`.song` 纯文本格式，附带 MIDI 导入工具。

## 快速开始

### 环境要求

| 项目 | 要求 |
|---|---|
| 设备 | PICO OS 6 设备（已在 PICO 4 Ultra 上验证）；手部追踪需要 Full Space |
| 构建 | JDK 17+、Android Studio 或命令行 Gradle；PICO Spatial SDK 6.3.4 由 Gradle 自动下载 |
| 可选工具 | `pico-cli`（安装、启动、日志、模拟器）、Python 3（曲库与采样工具） |

### 构建

```bash
git clone https://github.com/pepe-2026-coder/pico-theremin.git
cd pico-theremin

./gradlew testDebugUnitTest      # 单元测试（纯 JVM，不需要设备）
./gradlew assembleDebug          # 产物：app/build/outputs/apk/debug/app-debug.apk
```

### 安装与运行

`<设备ID>` 用 `pico-cli device list` 查看。

```bash
pico-cli app install app/build/outputs/apk/debug/app-debug.apk --replace --device <设备ID>
pico-cli app launch com.example.theremin --activity .platform.LaunchActivity --device <设备ID>
pico-cli app logcat --package com.example.theremin --device <设备ID>
```

首次启动会请求手部追踪权限（`com.picovr.permission.HAND_TRACKING`），需要允许。

## 使用

### 共享空间

启动后，应用在默认体积窗口中显示：短桌上的特雷门琴，加一块深色控制台
（排版 600×520dp，真机按 1.7 倍显示，约 0.82 × 0.71 米）。
共享空间里无法获取手部位姿，所以默认由**虚拟手**循环演示当前曲目。

控制台主页面提供「开始演奏」「游戏模式」「设置」、曲目卡和自动演示开关；
设置页调整音域、音高控制方式、吸附、线性度和明亮度。

### 演奏手势

| 手势 | 作用 |
|---|---|
| 右手靠近 / 远离右侧音高天线 | 音高。取手上离天线最近的部位，60 cm 内有效，越近越高 |
| 左手在左侧音量环正上方抬高 | 音量。贴环静音，抬高 30 cm 满音量；手不在环上方时静音 |
| 双手握拳，靠近桌面两侧并移动 | 抓桌：上下调高度、前后调距离、两手错开调朝向；桌面始终水平 |
| 双手拇指 + 食指捏住琴身两侧，向外 / 向内 | 调宽，范围 1.0–1.45 倍；天线跟着侧板走，控制面板不缩放 |
| 拇指 + 食指捏一下 POWER 开关 | 开 / 关整台琴；关闭时静音、指示灯熄灭 |
| 「结束演奏」 | 关闭 Stage，回到共享空间 |

演奏时，正前方是**示波器**（音高轨迹、音量柱、波形），左前方是**演奏面板**
（当前音名、音分、频率、天线读数、音准表、音域位置条）。
右手到天线的连线上会显示**音高标尺**：每个标准音一道刻度，八度内 12 个音级各有颜色，C 的刻度更长。

### 面板与设置

| 控件 | 说明 |
|---|---|
| 音域（最低 / 最高音） | 最低 A1–C5，最高 C4–C7，至少相隔一个八度；默认 C2–C6 |
| 音高控制 | 真实距离（默认）/ X 轴（只算左右）/ Y 轴（只算前后） |
| 吸附到标准音 | 把发声量化到最近的十二平均律半音，带 6 音分滞回；默认关 |
| 音高标尺 | 右手连线上是否绘制标准音刻度；默认开 |
| 线性度 | 0 最接近真实电路（靠近天线极敏感），越大越好弹 |
| 明亮度 | 波形整形强度或高次谐波量 |
| 虚拟环境 | 开 = 四面台剧院，关 = 真实房间；只切背景，不影响琴和面板 |

共享控制台与演奏面板的设置页改的是同一份状态，选择写入 `SharedPreferences`，下次启动自动恢复。

### 游戏模式

```text
共享控制台「游戏模式」
  → 准备页：曲目 / 难度 / 演奏模式
  → 3-2-1 倒计时
  → 演奏：音准 + 音量面判定、连击、实时得分
  → 结算：S/A/B/C 评级、得分、完美/良好/失误、最大连击、平均偏差
```

- **跑道**：琴身顶面向外延伸的 3D 斜面，判定线贴着琴的外侧边缘，横轴左低音、右高音，纵深表示时间。
- **判定 = 音准 + 音量**：每个音只看稳定段，音分做 120ms 中值平滑；
  左手音量面没够到音符块的帧按无效帧处理，有效帧太少即失误，并提示「音量不足」。
- **两种演奏模式**：真实演奏按手到天线的距离定音高；简单演奏按右手在跑道上的横向位置定音高。
- **目标环**：真实演奏时，目标音高在右手连线上的位置会显示为目标环和引导线。
- **三档难度**只改音分容差（完美 / 良好：宽松 30/80、标准 20/50、严格 10/30 音分）。
- **打击反馈**按评级成束播放：抖动、冲击环、星爆、台面波纹、判定线横扫、动态点光、火花与飘字。
  判定音走独立合成轨，不受琴的音量门限和 POWER 开关影响。
- **舒适性**：VR 里不晃相机、不做 hit-stop，抖动只作用在跑道实体上；
  调整模式里的「减少震动 / 闪光」会统一减半。

准备页的「调整模式」会临时放开抓桌、加宽和设置，开局后自动锁定。
详细设计见 [docs/game-mode-design.md](docs/game-mode-design.md)。

## 界面

控制台、演奏面板、示波器和游戏面板共用一套「1920 年代乐器」的视觉语言：
深胡桃木底、黄铜包边、象牙色文字、绿色指示灯，四角各一颗螺丝。
颜色、圆角、卡片和图标集中在 `content/ConsoleUi.kt`。

- **共享控制台**：主页面 + 设置页，600×520dp 排版，真机放大 1.7 倍显示。
- **演奏面板**：演奏页 + 设置页，400×600dp，位于演奏者左前方。
- **示波器**：820×640dp，位于视野正前方，画音高轨迹、音量柱和波形。
- **游戏面板**：准备 / 曲目选择 / 倒计时 / 演奏 / 结算，配合 3D 跑道。

更多真机画面与录屏见 [docs/showcase](docs/showcase/README.md)。

## 技术实现

### 空间方案

共享空间里的 `HandTrackingProvider` 标注了 `@RequiredFullSpace`，无法直接获取手部位姿。
因此应用采用混合方案：共享空间负责摆放、演示和设置；点「开始演奏」后打开 `StageStyle.Mixed` 的 Stage，
切到 Full Space 获取手部追踪。

Stage 每次打开都会把原点对齐到用户双脚、−Z 对齐到正前方，所以桌面位姿跨次稳定。
默认位置在正前方 0.55 米、高 1.0 米，用户抓桌调整后的位置和角度会被记住。

Stage 的沉浸度锁定为 100：`Mixed` 下它控制整个 Stage 虚拟内容的不透明度，
默认 50 会让琴和面板在真机上变淡。背景是剧院还是真实房间，由应用内的「虚拟环境」开关决定。

### 声音

```text
手 → 天线电容 C → 可变振荡器 f₂ → 混频 |f₁ − f₂| → 差频 → 音色合成 → AudioTrack
```

`audio/ThereminCircuit.kt` 用集总参数模型模拟这条链路，固定振荡器取 480 kHz：
手越靠近音高天线，电容越大，差频越低。`HeterodyneSynth` 把距离映射成音高、音量与门限，
`ThereminAudioOutput` 用独立线程和低延迟 `AudioTrack` 输出。

模型和合成器都是纯 Kotlin，可以在 JVM 上直接测试，不需要头显。

### 渲染与场景

场景全部由 `Entity` + `MeshResource` 基本体在代码里搭建，没有编辑器产物。
为了控制真机上的网格创建开销，整台琴和剧院只使用长方体、圆柱、球、圆环四种单位网格，
各部件靠缩放得到尺寸；搭建过程逐个实体让出主线程。
示波器和面板用 `AttachmentPanel` 的 Canvas 绘制；跑道与剧院的光效来自程序生成的贴图。

### 代码结构

| 目录 | 职责 |
|---|---|
| `content/` | 体积窗口、演奏 Stage、场景、面板、3D 跑道、手势判定 |
| `engine/` | 手部关节 → 音高 / 音量，测距、音高控制方式与吸附 |
| `audio/` | 电路模型、合成器、曲库与乐句、采样、音频线程 |
| `game/` | 游戏状态机、音准判定、计分、跑道映射（纯 Kotlin） |
| `platform/` | Application 与 Activity 入口 |

`engine/`、`game/`，以及 `audio/` 里的电路模型、合成器和曲库、`content/` 中的手势判定，
都不依赖 Android，可以直接跑 JVM 单元测试。

## 曲库与素材

### 曲库

| # | 曲目 | 来源 | 许可 |
|---|---|---|---|
| 1 | 一闪一闪亮晶晶 | 法国民谣 | 公有领域 |
| 2 | 欢乐颂 | 贝多芬，[Mutopia](https://www.mutopiaproject.org/ftp/BeethovenLv/ode/ode.mid) | 公有领域 |
| 3 | 绿袖子 | 英国传统民谣，[Mutopia](https://www.mutopiaproject.org/ftp/Traditional/greensleeves/greensleeves.mid) | 公有领域 |
| 4 | 爱的罗曼史 | 西班牙传统民谣，[Mutopia](https://www.mutopiaproject.org/ftp/Anonymous/spanish-romance/spanish-romance.mid) | CC BY-SA 2.5 |
| 5 | 甜蜜的家 | 亨利·毕晓普，[Mutopia](https://www.mutopiaproject.org/ftp/BishopHR/homeshome/homeshome.mid) | 公有领域 |
| 6 | 夏日最后的玫瑰 | 托马斯·摩尔 / 爱尔兰民谣，[Mutopia](https://www.mutopiaproject.org/ftp/MooreT/lrose/lrose.mid) | 公有领域 |
| 7 | 送别 | 约翰·庞德·奥特威 / 李叔同词，手工转录 | 公有领域 |
| 8 | 友谊地久天长 | 苏格兰民谣，[Mutopia](https://www.mutopiaproject.org/ftp/HoretzkyF/horetzky31/horetzky31.mid) | 公有领域 |

《送别》没有现成的 PD/CC MIDI，按三份简谱人工转录成 MIDI 后再走同一个转换工具；
源文件在 [tools/songs](tools/songs/README.md)。
《爱的罗曼史》使用的 Mutopia 转录（jeff covey）为 CC BY-SA 2.5，曲谱数据沿用同一许可。
每首 `.song` 头部的 `# source` 记录了确切出处。

### `.song` 格式

```text
# title: 一闪一闪亮晶晶
# composer: 法国民谣
# license: 公有领域
# bpm: 133.3333
# beats: 4
# order: 1

C4:1 C4:1 G4:1 G4:1 A4:1 A4:1 G4:2 |
F4:1 F4:1 E4:1 E4:1 D4:1 D4:1 C4:2
```

- 一个音写作 `音高:拍数:力度`，后两段可省略（默认 1 拍、力度 1）。
- 音高可用音名 `C4`、`F#5`、`Bb3`，也可直接写 MIDI 号；`r` 或 `-` 是休止。
- 谱面只记录音高、时值、力度。滑音、音头、收音、重复音收深和长音渐弱由 `SongPhrasing` 按固定规则生成，
  MIDI 导入的曲子同样有分句。
- 曲目与音色解耦；播放时会按当前音域整首移调，游戏曲目选择页会标出当前音域放不下的曲子。

### MIDI 导入

```bash
python3 tools/midi2song/midi2song.py 曲子.mid \
  -o app/src/main/assets/songs/mysong.song \
  --title "我的曲子" --composer "某某" --license "公有领域" --order 9 \
  --source "Mutopia Project ftp/...（许可）"
```

工具只依赖 Python 标准库：自动挑选旋律轨、量化到 1/16 拍、跟踪最高音线保持单声部，
并读取 CC7/CC11 上的强弱标记。变速文件会给出警告。
详见 [tools/midi2song](tools/midi2song/README.md)。

### 音色与采样

| 音色 | 录音音域 | 来源 | 许可 |
|---|---|---|---|
| 特雷门琴 | 算法合成 | — | — |
| 二胡 | D4–A5（20 个半音） | [sfzinstruments/aliexpress-erhu](https://github.com/sfzinstruments/aliexpress-erhu) | CC0 1.0 |
| 小提琴 | G3–G6（9 个音） | [VSCO-2 CE](https://github.com/sgossner/VSCO-2-CE) 独奏小提琴 Arco Vib | CC0 1.0 |
| 笛子 | F5–G6（15 个半音） | [Hypnotriod / Freesound](https://freesound.org/people/Hypnotriod/sounds/384956/) | CC0 1.0 |

当前界面只开放**特雷门琴**一种音色。二胡、小提琴、笛子的采样与合成代码已经实现，
但因为演示曲还不够准确，入口暂时收起（`Timbre.enabled`）。

重新生成采样（需要 ffmpeg）：

```bash
python3 -m venv .venv && .venv/bin/pip install numpy
.venv/bin/python tools/prepare_instruments.py   # 读取 tools/instruments.config.json
```

## 开发

```bash
./gradlew testDebugUnitTest
```

当前 290 个 JVM 单元测试，覆盖电路与合成、曲库 / 乐句 / 移调、音高标尺与吸附、手势判定、
游戏判定与计分、采样与打击音效。

构建环境、模拟器、图标生成和真机调试清单见 [docs/development.md](docs/development.md)；
工程约定与逐项设计说明见 [AGENTS.md](AGENTS.md)。

## 已知限制

- 手部追踪只在 PICO OS 6 设备的 Full Space 中可用；模拟器只能借助摄像头模拟，演奏手感以真机为准。
- 模拟器不能采集音频，音质与延迟需要真机验证。
- 包名 `com.example.theremin` 是占位名，发布前需要替换。
- 二胡、小提琴、笛子的音色入口暂未开放。
- 首次冷启动约 10 秒（着色器首次编译），之后约 2 秒。

## 文档

- [真机实拍与录屏](docs/showcase/README.md)
- [游戏模式设计](docs/game-mode-design.md)
- [开发与调试](docs/development.md)
- [MIDI 导入工具](tools/midi2song/README.md) · [手工转录曲谱](tools/songs/README.md)

## 许可

代码以 [MIT](LICENSE) 发布。

内置曲目和采样为公有领域或 CC0；《爱的罗曼史》的曲谱数据为 CC BY-SA 2.5。
曲谱主要来自 [Mutopia Project](https://www.mutopiaproject.org/)；二胡采样来自 sfzinstruments，
小提琴来自 VSCO-2 CE，笛子来自 Hypnotriod（Freesound）；启动图标由字节 Seedream 生成后处理。
第三方素材的出处与许可见上方表格及各资源目录中的 `manifest.json` / `# source`。
