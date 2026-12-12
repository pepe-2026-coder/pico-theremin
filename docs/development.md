# 开发与调试

面向需要构建、在真机或模拟器上运行、调整场景常量的开发者。
产品用法见 [README](../README.md)，设计细节见 [AGENTS.md](../AGENTS.md)。

## 环境

- JDK 17 或更高（Android Studio 自带）
- Android SDK 35（`compileSdk = 35`，`minSdk = 35`）
- PICO Spatial SDK 6.3.4：版本写在 `gradle/libs.versions.toml`，由 Gradle 从配置的 Maven 仓库自动下载
- 设备：PICO OS 6（已在 PICO 4 Ultra 上验证）
- 可选：`pico-cli`（安装、启动、日志、模拟器）、Python 3（曲库与采样工具）

> 工程路径包含中文时，命令行构建需要加 `-Pkotlin.compiler.execution.strategy=in-process`。
> Kotlin 编译器回退到进程外编译时会把非 ASCII 路径转义坏；Android Studio 内构建不受影响。

## 构建与安装

```bash
./gradlew testDebugUnitTest      # 纯 JVM 单元测试，不需要设备
./gradlew assembleDebug          # 产物：app/build/outputs/apk/debug/app-debug.apk
```

```bash
pico-cli device list
pico-cli app install app/build/outputs/apk/debug/app-debug.apk --replace --device <设备ID>
pico-cli app launch com.example.theremin --activity .platform.LaunchActivity --device <设备ID>
pico-cli app logcat --package com.example.theremin --device <设备ID>
```

日志标签：

- `Theremin`：每 0.5 秒一条，包含手部来源、差频、音量、距离、追踪状态。
- `ThereminAudio`：每 2 秒一条，包含已写帧数和欠载次数。出现欠载时调大 `ThereminAudioOutput` 的缓冲区。

## 模拟器

```bash
pico-cli emulator start --avd Pico_Emulator_6_3
pico-cli emulator stop --avd Pico_Emulator_6_3
```

两个限制：

- 手部追踪只在眼手模式下用电脑摄像头模拟，不方便自动化验证。「手移动 → 音高变化」以真机为准。
- 不能采集音频。模拟器只能确认音频线程在跑、没有欠载，听感和延迟需要真机验证。

### 模拟器包的版本号坑

PICO 模拟器包 6.3.1 里的 `source.properties` 把版本写成 `6.3.0`，而 `package.xml` 是 6.3.1。
`pico-cli` 读前者、安装工具读后者，两者不一致时 `emulator start` 会报：

```text
No installed version matches '6.3.0'. Available versions: 6.3.1.
```

处理办法：把 `~/Library/PICO/sdk/6.3/emulator/source.properties` 里的 `Pkg.Revision` 改成 `6.3.1`。
重新安装模拟器包会还原这个文件，需要再改一次。

## 启动图标

启动图标母版是字节 Seedream（`doubao-seedream-5-5-261028`）生成后处理的位图：

- `tools/icon/source/icon-master-1024.png`：1024×1024 方形主图标
- `tools/icon/source/3d/icon_3d_{layer_0,layer_1}.png`：PICO 桌面 3D 图标的两个图层
- `tools/icon/source/3d/icon_3d_sdf_{0,1}.png`：对应的 SDF 高度图
- `tools/icon/source/prompt.txt`：生成提示词

改完后运行：

```bash
tools/icon/render.sh
```

脚本会把母版写入 `app/src/main/res/`，并生成各尺寸预览到 `artifacts/icon/`。
没有位图母版时回退到 `tools/icon/ic_spatial_launcher.svg`（需要 `rsvg-convert`）。

PICO OS 桌面读取的是 `icon.3d.list` / `icon.sdf.list`（见 `AndroidManifest.xml`），不是 `android:icon`。
3D 图标必须分层：圆底板放 `layer_0`，主体放 `layer_1`（只占圆内约 70%）；
两张 SDF 的 alpha 与各自图层一致（内部白、边缘灰）。`layer_1` 一旦铺满整个圆，桌面会直接不渲染图标。
装完 APK 后桌面可能缓存旧图标，`adb shell am force-stop com.picoxr.launcher` 再回桌面即可刷新。

## 面板与截图

面板的位置和尺寸是常量，真机上不合适直接改数值：

| 常量 | 位置 |
|---|---|
| `HUD_POSITION` | `content/HomeVolume.kt`（共享空间控制台） |
| `HUD_WIDTH_DP` / `HUD_HEIGHT_DP` | `content/PlayStage.kt`（共享面板显示尺寸，1020×884） |
| `PLAY_HUD_POSITION` / `PLAY_HUD_WIDTH_DP` / `PLAY_HUD_HEIGHT_DP` | `content/PlayStage.kt`（演奏面板，400×600） |
| `SCOPE_POSITION` | `content/PlayStage.kt`（示波器，820×640） |

排版的原生纹理可以用下面的命令截取：

```bash
pico-cli capture screenshot --spatial --size 1020x884 --layer-id <layer-id>
```

注意：原生纹理截不出共享窗口上沿对面板的裁剪。检查「面板有没有被窗口切掉」必须截场景里的画面。

## 测试

```bash
./gradlew testDebugUnitTest
```

当前 290 个 JVM 用例，覆盖：

- 电路模型与合成器、差频、音量门限（`ThereminCircuitTest` / `HeterodyneSynthTest`）
- 曲库解析、移调、乐句、逐首音准核对（`Song*Test`）
- 音高标尺、示波器音高轴、吸附到标准音（`PitchRulerTest` / `PitchAxisTest` / `PitchSnapTest`）
- 手部模型、天线几何、音高控制方式（`HandModelTest` / `AntennaGeometryTest` / `PitchControlTest`）
- 抓桌、捏边加宽、POWER 手势（`PlayPlacementTest` / `WidthGestureTest` / `SwitchGestureTest`）
- 游戏判定、计分、状态机、音量-高度换算（`game/*Test`）
- 采样器与打击音效（`InstrumentSamplesTest` / `GameHitSoundTest` / `SwitchClickTest`）

试听文件（不需要头显）：

- `build/sample-preview/songs/*.wav`：曲库逐首渲染。
- `build/sample-preview/*.wav`：音色采样、判定音、POWER 咔哒声。

MIDI 工具自带测试：

```bash
python3 tools/midi2song/test_midi2song.py
```

## 真机调试清单

### 启动与共享空间

- [ ] 安装启动，共享空间窗口里是带小桌的特雷门琴，虚拟手演示有声音
- [ ] 面板读数随演示变化；耳机里有声音，每个音有音头；`ThereminAudio` 欠载为 0
- [ ] 演示曲目卡能打开曲目菜单并切换，切换后演示从头播放
- [ ] 控制台的位置、角度和字号在 1.75 米处可读、可点
- [ ] 设置页的音高控制三选一、吸附、音域和两个滑块都能改并记住
- [ ] 退出重进后曲目、音域、吸附、音高控制方式、桌子位姿、宽度都恢复

### 演奏

- [ ] 点「开始演奏」：窗口收起，桌子出现在正前方 0.55 米、高 1.0 米处，追踪显示 `SUPPORTED / STARTED`，背景是真实房间
- [ ] 右手移动：音高随距离变化；手部标记与手掌位置重合
- [ ] 手指微调：手基本不动时音高仍能细调
- [ ] 左手在环上方：音量随高度变化；移到环侧面：静音，面板显示「—」
- [ ] 示波器音高轨迹跟手；竖轴 C2–C6 的 29 个自然音名在 0.6 米处可读
- [ ] 音高标尺：每个半音一道、每个 C 更长、12 个音级颜色不同；手停在 C 的刻度上音名是 C
- [ ] 演奏面板设置页：返回、吸附开关、音高标尺开关、调音滑块都正常
- [ ] 点「结束演奏」回到共享空间

### 空间交互

- [ ] 双手握拳抓桌：上下调高度、前后调距离、两手错开转角度；桌面始终水平
- [ ] 抓住瞬间不跳角度；只调高度 / 距离时朝向不变
- [ ] 捏住琴两侧拉宽 / 收窄；天线跟着侧板走；重进后宽度保持
- [ ] 拉宽后演奏，音高 / 音量关系不跳变
- [ ] 捏 POWER 开关：拨杆、指示灯、静音状态一致；咔哒声能听到
- [ ] 抓桌调到顺手位置，结束再进，桌子恢复

### 游戏模式

- [ ] 控制台「游戏模式」进入 Stage；没有示波器；游戏面板 + 3D 跑道
- [ ] 跑道可读：音符从远处滑到判定线，颜色与音高标尺一致
- [ ] 真实演奏：右手跟目标环，音符与距离对应
- [ ] 简单演奏：右手在跑道哪一格就发哪个音
- [ ] 音量面：抬够高度才判定；音准对但音量不足会提示「音量不足」
- [ ] 三档难度各弹一遍；手抖不应因单帧跳变被判失误
- [ ] 打击音效三种可区分；倒计时和连击里程碑音能听到
- [ ] 飘字是正的、数字不重叠；光效量感合适；「减少震动 / 闪光」明显减半
- [ ] 结算页评级 / 得分 / 连击正确；「再来一次」和「结束游戏」正常
- [ ] 调整模式：抓桌、加宽、设置可用；开始后锁定

### 音频与性能

- [ ] 音频延迟可接受；日志欠载为 0，否则调大缓冲区
- [ ] 冷启动约 10 秒，之后约 2 秒；帧率稳定
- [ ] 重新开放二胡 / 小提琴 / 笛子时，音准和录音音域提示正常

## 实现约束

- **窗口最小化必须在 Stage 打开之后调用**，否则 SDK 抛
  `IllegalStateException: There is no stage open`。
- **附件面板里不要用 `SegmentControl`**：真机上它会让整个附件面板不显示（模拟器正常，日志无异常）。
  并排三选一用 `ChoiceChip`，开关用 `SwitchRow`。
- **附件面板的高度必须贴着内容**：给的高度明显大于内容时，内容会被顶到面板外，而不是垂直居中。
  共享面板受窗口上沿限制，总高锁在 520dp。
- **真机创建网格是搭建场景的主要开销**（冷启动每种约 0.5 秒），所以只用四种单位网格，靠缩放得到部件。
- **Stage 沉浸度锁定 100**：`Mixed` 下沉浸度控制整个 Stage 虚拟内容的不透明度，
  系统旋钮或默认 50 都会让琴和面板变淡。
- **面板位置不跟桌子走**：演奏 HUD 挂在 Stage 场景根上，抓桌时面板不会跟着移动或转向。
- 示波器每 33 ms 拷一次快照（约 150 KB/s 的分配），真机掉帧时可以改成复用缓冲。
