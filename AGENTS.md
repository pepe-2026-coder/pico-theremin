# AGENTS.md — 特雷门琴(PICO Spatial)

## 这个项目是什么

PICO OS 6 的 Spatial SDK(Kotlin)应用。一台用代码搭出来的特雷门琴,放在**共享空间**的体积窗口里。
点"开始演奏"时打开 Stage,把空间切到 **Full Space** —— 只有在那里才能拿到手部追踪数据 ——
一张小桌出现在用户正前方 0.55 米、高 1.0 米处(桌沿不压身体),特雷门琴坐在桌上,共享空间窗口被最小化。
用户抓桌调好的位置和角度会记住,下次打开直接摆回来。
用户用裸手演奏:右手控制音高,左手控制音量(取手上离天线最近的部位到天线的距离,手指微调即可精确控制);
双手握拳抓住桌面可以调整桌子的高度、距离和朝向(桌面始终水平)。
点"结束演奏"恢复窗口并关闭 Stage,回到共享空间。

## 为什么是这个结构

- **空间方案**:共享空间拿不到手部/手柄位姿(`HandTrackingProvider` 和 `ControllerTrackingProvider` 都标注了 `@RequiredFullSpace`,
  文档写明"仅在 Full Space 可用")。所以采用"共享空间摆放 + 演奏时进 Full Space"的混合方案。
- **发声与 Android 解耦**:`audio/` 下的电路模型和合成器是纯 Kotlin,可以直接在 JVM 上做单元测试,
  不需要头显就能验证差频、音量、谐波和滑音。
- **场景用代码搭**:全部是 `Entity` + `MeshResource` 基本体,没有编辑器产物,改尺寸只需要改常量。
- **网格共享**:真机上创建网格是搭建场景的主要开销(冷启动每种约 0.5 秒),所以只用四种单位网格,靠缩放得到所有部件;搭建过程逐个实体让出主线程。
- **曲子是数据,演奏是规则**:曲子放在 `assets/songs/` 下的 `.song` 纯文本里,只记音高、时值、力度,和音色解耦(同一首曲子换任何音色都能弹,放不下就整首移调)。滑音、音头、收音、重复音收深、长音渐弱都由 `SongPhrasing` 按固定规则生成 —— 曲子里不记录这些,MIDI 导入的曲子也能听出分句。左手动态将来属于某一次具体演奏(内录),不属于乐谱。
- **桌子摆在哪**:Stage 每次打开都会把坐标原点对齐到用户双脚、−Z 对齐到当时的正前方,所以"相对双脚的位姿"跨次稳定。
  默认距离 0.55 米(桌面进深 0.40 米,再近桌沿就压在肚子上,每次都要手动往外拉);
  抓桌调过之后把位置和角度存进 `theremin` 的 SharedPreferences(`PlayPlacement`),下次打开直接恢复。
- **面板挂在场景里**:用 `AttachmentPanel` 挂到实体上,而不是放在窗口底板上,这样可以控制它的空间位置。
  共享空间只挂**一块**面板(`HudPanel`),内容按 600×480dp 排版,真机上整体放大 1.7 倍显示(1020×816dp,约 0.82m × 0.65m),
  分两页:主界面(开始演奏 / 游戏模式 / 设置入口 / 演示曲目 + 演示开关)和设置页(读数、音域、两个滑块),
  点"设置"和"返回"切换。
  朝向按**观看距离**算(`yawFacingUser`):共享空间里人在 1.75 米外,横移 0.3 米只转 10°;
  演奏时人在 0.55 米,同样的偏移要转 30°,按错了面板会歪到读不了。
  位置和尺寸都是 `HomeVolume.kt` / `PlayStage.kt` 里的常量,真机上调数值就行。
- **附件面板的高度必须贴着内容**:`AttachmentPanel` 给的高度如果明显大于内容,
  内容会被顶到面板外面(标题被裁掉、按钮贴着上边缘),而不是在面板里垂直居中。
  所以面板高度按内容算(排版 600×480,两页都按 480dp 排满,不留空底;显示时用 `ScaledDensity` 放大 1.7 倍)。
- **附件面板会被共享窗口裁掉**:实测共享窗口的内容区约 1500×1750dp,窗口上下沿就是面板的硬边界
  (窗口坐标系里,中心往上 0.70 米、往下 0.70 米)。面板的上沿一旦超过这条线,标题会被整齐切掉,
  面板自己的纹理却是完整的 —— 截 `--layer-id` 原生图看不出来,必须在场景里截。
  所以 2 倍的 1200×960dp 放不下(只能压到天线高度),改成 1.7 倍;桌面也往下挪了 12 厘米,
  给面板留出上方空间,立柱相应缩短到 0.22 米,免得底座落到窗口下沿外面。
- **示波器用 2D 面板而不是 3D 网格**:演奏时右侧的音高轨迹、波形、音量柱都画在 `AttachmentPanel` 的 Canvas 上。
  音高/音量由每帧逻辑写进 `ScopeTrace`,波形由音频线程写,面板每 33 ms 拷一份快照再画。
- **音高标尺画在连线上**:音高只由右手到音高天线的距离决定,所以每个标准音在"天线最近点 → 手"那根连线上都有确定位置。
  刻度就画在连线上(只画到手为止,更低的音在手的另一侧),手停在哪一格就是哪个音;位置由 `PitchRuler` 用
  `ThereminCircuit.distanceForBeatHz` 反解,音域或线性度变了才重算(太密时只留 C)。尺子是一根父节点 +
  最多 64 根刻度子节点,每帧只改父节点一个 Transform;开关在演奏面板的设置页里。
- **面板的视觉语言跟乐器走**:深胡桃木底、黄铜包边、象牙字、绿色指示灯,四角一颗螺丝,顶边一道铜色反光。
  颜色、圆角、标题/读数/脚注的排版都集中在 `content/ConsoleUi.kt`,三块面板共用。
- **录音乐器用真实采样**:二胡、小提琴、笛子是 CC0 的真实单音录音(见 README 的来源表),按音高变速循环播放;
  录音只覆盖各自的音域(面板会显示),没有采样时退回算法合成。采样用 `tools/prepare_instruments.py` 重新生成。
- **附件面板里不用 `SegmentControl`**:真机上它会让整个附件面板不显示(模拟器里正常,日志里没有异常,面板仍在布局)。
  音色选择将来要用 `ToggleButton`;当前 `Timbre.enabled` 只开特雷门琴,所以面板上不显示选择行。

## UI 设计

- **配色**:`ConsoleUi.kt` 里的 `ConsoleColor` —— 深胡桃木底(`#241C16` → `#14100D`)、黄铜(`#C9A35C`)、象牙字(`#F4EBD9`)、
  绿色指示灯(`#7FD07F`)、警示铜红(`#E28C6B`)。黄铜只给主按钮、状态灯和强调数值,其余都收在暖褐色里。
- **共享面板**:排版 600×480dp,真机显示 1020×816dp(约 0.82m × 0.65m,1.75 米外观看),靠 `ScaledDensity` 把整块内容
  按 1.7 倍 density 重新排版渲染,不是拉伸。主页面 = 56 标题 + 76 主按钮 + 56 次按钮 + 曲目卡 64 + 开关 46 + 脚注;
  设置页 = 两行三列读数格(56)+ 音域两个下拉框(56)+ 两个滑块行(56)。内边距 28 / 24 / 20。
- **演奏面板 400×400dp**:两页。演奏页 = 标题 + 大号当前音高(44sp)+ 音量条 + 两格天线读数 + 下沿「设置」「结束演奏」
  + 状态脚注;设置页 = 音高标尺开关 + 线性度/明亮度两个滑块(和共享设置页改的是同一份状态)。
  **示波器 700×400dp**:音高轨迹(带八度参考线和音名)+ 音量柱 + 波形条。
- **状态**:没有声音时主数字显示"静音",示波器标题显示"待命",天线读数显示"—",音量条压暗;
  手在范围内才显示音名、音分、频率和电容。
- **排版规则**:面板内所有间距落在 8dp 格子;眉题 12sp + 2.2sp 字距;标题 28sp;读数 14sp 等宽数字;
  辅助脚注 12–13sp。改布局后先截 `layer-id` 原生图确认排版没被裁,再截一张**场景里的**空间截图确认没被共享窗口的上沿切掉,最后上真机。

## 关键文件

| 文件 | 职责 |
|---|---|
| `Main.kt` | 应用入口:默认体积窗口 + 非默认的演奏 Stage |
| `content/HomeVolume.kt` | 体积窗口:`SpatialView`、面板挂载、注册每帧 System、启动手部追踪并申请权限 |
| `content/ThereminScene.kt` | 用代码搭小桌(桌面、立柱、底座)和特雷门琴(机箱、天线、旋钮、手部标记、测距连线) |
| `content/ThereminSystem.kt` | 每帧逻辑:取手部关节 → 算手到天线的最近距离 → 更新声音和画面 → 双手握拳抓桌(高度、距离、朝向)→ 刷新面板遥测 |
| `content/ConsoleUi.kt` | 三块面板共用的视觉系统:深色主题、木面/黄铜背景、标题、状态灯、读数格、图标和可点卡片 |
| `content/HudPanel.kt` | 共享空间的单块面板,两页:主界面(开始演奏 / 游戏模式 / 设置 / 演示曲目卡 + 演示开关)和设置页(两行三列读数、音域两个下拉框、两个滑块);另有演奏面板,两页:演奏页(大号当前音高、音量条、天线读数、设置、结束演奏)和设置页(音高标尺开关、两个滑块) |
| `content/ScopePanel.kt` | 演奏时右侧的示波器:音高轨迹(横轴时间、竖轴音高)+ 音名/频率 + 音量柱 + 波形条,空状态显示"待命" |
| `content/PlayStage.kt` | 演奏 Stage:在用户身前搭一张小桌(演奏用),挂示波器和紧凑面板,上报生命周期;面板只在 Stage 打开后才声明(否则会飘在共享空间) |
| `content/PlayPlacement.kt` | 小桌的摆放:相对双脚的位置/角度、默认值、范围和 SharedPreferences 记忆(`TablePose` 是纯 Kotlin) |
| `content/ThereminSession.kt` | 进程内共享状态(设置、Stage 是否打开、遥测) |
| `engine/ThereminEngine.kt` | 引擎:取手上离天线最近的部位到两根天线的距离,变成声音参数和遥测 |
| `engine/HandModel.kt` | 手部关节枚举、骨架线段、握拳判断、手到线段/圆环的最近点(纯 Kotlin) |
| `engine/AntennaGeometry.kt` | 天线几何(点到线段、点到圆环、线段到线段的最近点)和整机布局常量(坐标原点在桌面中心) |
| `audio/ThereminCircuit.kt` | 电路仿真:手 → 天线电容 → 可变振荡器频率 → 差频;天线基础电容决定最低音;音量天线 → 增益 |
| `audio/PitchRange.kt` | 可调音域的约束(最低音 A1–C5,最高音 C4–C7,至少隔一个八度) |
| `audio/HeterodyneSynth.kt` | 差拍合成器:距离 → 音高、音量、门限,交给音色合成器;出手范围后静音,从静音回来时直接对齐 |
| `audio/Song.kt` | 一首曲子:音符(MIDI 音高、起始拍、时值、力度)、速度、元数据;按音域移调、按录音音域收窄(纯 Kotlin) |
| `audio/SongParser.kt` | `.song` 文本格式的解析器:音名/MIDI 号、休止、力度、小节线、元数据 |
| `audio/SongPhrasing.kt` | 演奏规则:滑音、音头、收音、重复音收深、长音渐弱(纯 Kotlin) |
| `audio/SongPerformance.kt` | 把一首曲子变成两只手到两根天线的距离;曲子、音域、线性度变了才重算(纯 Kotlin) |
| `audio/SongLibrary.kt` / `SongAssets.kt` | 曲库:解析、排序、挑当前曲子(纯 Kotlin);从 `assets/songs/` 读文件(Android) |
| `audio/Timbre.kt` | 四种音色的定义;没有采样时的算法合成参数(谐波结构、起音/收音、颤音、气息/弓噪声) |
| `audio/InstrumentSamples.kt` | 采样音区与采样器:按音高选音区、变速读取、循环、相邻音区交叉过渡(纯 Kotlin) |
| `audio/InstrumentLibrary.kt` | 从 `assets/instruments/<音色>/` 读取 `manifest.json` 和 16 位单声道 WAV |
| `audio/TimbreVoice.kt` | 音色合成器:有采样时播放录音(音量补偿 + tanh 软限幅),否则特雷门琴用 tanh 整形、二胡/小提琴/笛子用加法合成 |
| `audio/ThereminAudioOutput.kt` | 独立音频线程 + 低延迟 `AudioTrack` |
| `audio/NoteNames.kt` | 频率 ↔ 音名 / 音分 / MIDI 音符号(含浮点音高) |
| `audio/ScopeTrace.kt` | 示波器面板的数据:音高/音量轨迹和波形快照(纯 Kotlin) |
| `audio/PitchRuler.kt` | 音高标尺:标准音 → 右手到音高天线的距离,按距离排好、C 加重、太密时去掉半音(纯 Kotlin) |

## 用到的 SDK 能力

`SpatialView` + `AttachmentPanel`、`System`(每帧更新)、`HandTrackingProvider`(需运行时权限 `com.picovr.permission.HAND_TRACKING`)、
`Stage`(`openStage` / `closeStage` + 生命周期)、`minimizeWindowContainer` / `restoreWindowContainer`(必须在 Stage 打开后调用)、基本体网格、PBR/Unlit 材质、原生 `AudioTrack`。

## UI 规则

所有 2D UI 都用 SpatialUI(`com.pico.spatial.ui.design.*`),根节点包 `PicoTheme`,
颜色和排版走主题角色(`PicoTheme.colorScheme` / `PicoTheme.typography`)。
不要引入 Material / Material3。

## 构建、安装、运行

```bash
./gradlew testDebugUnitTest      # 单元测试(纯 JVM,不需要设备)
./gradlew assembleDebug          # 产物:app/build/outputs/apk/debug/app-debug.apk

pico-cli app install app/build/outputs/apk/debug/app-debug.apk --replace --device <设备ID>
pico-cli app launch com.example.theremin --activity .platform.LaunchActivity --device <设备ID>
pico-cli app logcat --package com.example.theremin --device <设备ID>   # 看 Theremin / ThereminAudio 标签
```

模拟器:`pico-cli emulator start --avd Pico_Emulator_6_3`,用完 `pico-cli emulator stop --avd Pico_Emulator_6_3`。

日志标签:`Theremin`(每 0.5 秒一条:手部来源、差频、音量、距离、追踪状态),
`ThereminAudio`(每 2 秒一条:已写帧数、欠载次数)。

## 已验证与未验证

已在模拟器验证:构建、安装、启动、场景渲染、面板读数、虚拟手演示、音频线程无欠载、
"开始演奏 → Full Space → 追踪 SUPPORTED/STARTED"、"结束演奏 → 回到共享空间"
(模拟器里验证时用的是手柄追踪,之后按需求换成了手部追踪)。

已在真机验证:裸手追踪(音高、音量随手移动)、握拳抓桌(高度、距离、朝向)、
"开始演奏"后窗口最小化、音域下拉框(最低音/最高音,音名标注,默认 C2–C6)。
曲库、`.song` 解析、移调、滑音/音头规则由单元测试覆盖(`Song*Test`),示波器的缓冲由 `ScopeTraceTest` 覆盖;
全部单元测试 127 个,`./gradlew testDebugUnitTest` 全绿;
`tools/midi2song/test_midi2song.py` 覆盖 MIDI 转换。
新控制台(深色木面 + 黄铜)在模拟器上用 `capture screenshot --spatial --layer-id` 逐页截到原生纹理,
主界面、设置页、演奏面板、示波器都逐项看过。真机安装后确认共享面板 600×480 太小,已放大到 1.7 倍
(1020×816dp,约 0.82m × 0.65m);2 倍会顶到共享窗口上沿被裁掉(标题整行消失),所以停在 1.7 倍。
真机上的最终大小、位置和字距还需要用户戴着看一眼。
四种音色的音高、谐波特征、起音和静音由单元测试覆盖;`SamplePreviewTest` 用真实采样把演示曲各渲染一遍
(写到 `app/build/sample-preview/`),检查音准、八度、静音空隙和削波。听感是否像二胡、小提琴、笛子需要人耳判断。

未验证:音频延迟和音质的主观感受、帧率;桌面默认 0.55 米和"记住上次摆放"只验证到编译和单元测试,真机上还没试。

## 下一步

1. 真机调试(见 README 的真机清单):重点看三块面板的位置/角度、示波器的可读性。
2. 游戏模式:乐谱作为目标音高线(前方流动的 3D 音高带),右手侧显示下一个音和"当前手 → 目标位置"的连线;
   判定用音分而不是距离,音量判定可选。
3. 自由演奏的内录:把两只手的音高曲线和音量曲线录成独立的 `.take`(存音高不存距离,换音域回放仍准),
   回放时直接驱动双手。
4. 波形可视化:用动态 `RawMesh` 在场景里画出差频波形。
5. 空间音频:用 `SpatialAudioTrackExtension` 把声音定位到特雷门琴的位置。
6. 替换占位包名 `com.example.theremin`。
