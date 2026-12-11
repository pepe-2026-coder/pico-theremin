# 游戏模式设计（已与需求方对齐）

> 状态：阶段 1（纯 Kotlin 内核 + 单测）和阶段 2（接线 + 场景/面板）已完成，并已在模拟器上跑通整条链路。
> 阶段 3 只剩真机手感调参（音高带位置/尺寸、三档容差、目标环好不好跟）。
> 最近一次对齐：2026-12-12。改动前请先确认本文件是否已随实现更新。

## 一句话

共享控制台点「游戏模式」→ 进 Full Space → 前方一块 KTV 式**音高带**，音符从远处流到判定线，
右手按音高**标尺上的目标环**去对准音高；只判音准（音分），不判起音时刻、v1 不判左手音量；
一首曲子结束给得分与结算，可重来或退出。

## 已对齐的决策

| 决策点 | 结论 |
|---|---|
| 音高带形态 | **前方大屏（KTV 式）**：一块 2D 面板画谱面，和现有示波器同一套做法 |
| 判定口径 | **只判音准**，三档容差（宽松 / 标准 / 严格）；不判起音时刻、不判左手音量 |
| 进入流程 | 控制台「游戏模式」→ Stage 内**准备页**（曲目 / 难度 / 提示）→ 3-2-1 → 演奏 → 结算页 |
| 曲目与音域 | 用控制台当前选中的曲子，**沿用当前音域**；放不下时准备页提示去设置里放宽 |
| 实施顺序 | 先写纯 Kotlin 内核 + 单测（只加新文件）；等另外两个在开发的功能落盘后再接共有文件 |

## 玩法与界面

### 流程

```
共享控制台「游戏模式」
  → Stage 准备页：曲名 / 难度三选一 / 右手手势提示 / 开始
  → 3-2-1 倒计时（音高带已经在流动，第一颗音在倒计时结束时正好到判定线）
  → 演奏：音准判定 + 连击 + 实时得分
  → 结算页：评级 / 得分 / 完美·良好·失误 / 最大连击 / 平均音分偏差
  → 再来一次 | 结束游戏（回共享空间）
```

### 空间布局

```
                   （远）
      ┌────────── 音高带（大屏，KTV 式）──────────┐
      │  ●        ●     ●       ●                 │  音符从远处滑向判定线
      │      ●        ●       ●                   │  颜色 = 12 音级色板（和音高标尺一致）
      ├────────────────────┬──────────────────────┤
                   判定线（黄铜亮条）
   [游戏面板]                                        ✋手部标记 + 音高标尺 + 目标环 ○ + 手→目标连线
                                                     特雷门琴（小桌）
                   （你）
```

- **谱面是显示，不是手的位置**：横轴 = 音高（高音在左、低音在右，和手往右音变低一致），纵深 = 时间。
- **右手引导**：音高标尺的连线上，目标音高的位置放一个目标环（错音级配色），
  再从手部标记拉一条连线到目标环；面板同时显示下一个音和「靠近 / 远离天线」。
- 游戏模式**隐藏示波器**（减少干扰），保留手部标记、测距线、音高标尺。
- **演奏中禁用抓桌**，避免桌子在游戏里被拧走。
- 游戏面板复用现有控制台视觉（`ConsoleUi`），三页：准备 / 演奏 / 结算。

### 判定

- 目标音高 = 谱面音高 + 当前音域的移调量（复用 `Song.transposition`）。
- 判定窗口 = `[音开始 + 0.12s, 音结束 − 滑音时长]`：跳过起音和滑音段，不判起点时刻。
- 玩家音高 = 浮点 MIDI 音符号；`音分误差 = (玩家音高 − 目标音高) × 100`。
- 每个音在判定段里攒采样（无手 / 出界算无效帧），**音结束时再一起做 120ms 中值平滑和评级**。
  不在每帧实时平滑：短音开头的平滑窗口还没攒够历史，会把 1 拍的音误判成失误（用真实《小星星》跑测试时踩到过）。
- 判定段开头留的 120ms 已经覆盖 80ms 追踪/音频延迟，所以判定不再单独挪采样，避免重复扣时间；
  面板上的实时「偏高/偏低」读数仍按 80ms 延迟补偿取「过去的玩家音高」。
- 单音评级（三档只改容差）：

  | 档位 | 完美：平均 \|音分\| ≤ | 良好：平均 \|音分\| ≤ | 完美/良好要求的在容差内样本比例 |
  |---|---|---|---|
  | 宽松 | 30¢ | 80¢ | 85% / 60% |
  | 标准 | 20¢ | 50¢ | 85% / 60% |
  | 严格 | 10¢ | 30¢ | 85% / 60% |

  有效帧不到一半 → 失误。
- 连击：完美/良好 +1、失误清零；单音得分 × `min(1 + 0.05 × 连击, 2)`。
- 评级：完美 + 良好占比 S ≥ 90%、A ≥ 75%、B ≥ 60%、其余 C。
- 最好成绩：按曲子存 SharedPreferences（和 `PlayPlacement` 同一套做法，阶段 2 加）。

### v1 不做（留接口）

- 不判起音时刻/节奏；不判左手音量（`GameSession` 预留音量目标与容差参数）。
- 没有伴奏/示范音（要加就是另一路合成器，单独做）。
- 不做多首曲目管理，沿用曲库当前选中曲。

## 代码结构

### 阶段 1：纯 Kotlin 内核（不依赖 Android，可直接跑 JVM 单测）

| 文件 | 职责 |
|---|---|
| `game/GameDifficulty.kt` | 三档容差 |
| `game/PitchJudge.kt` | 音分换算、采样平滑缓冲、延迟、单音评级 |
| `game/LaneLayout.kt` | 音高带横轴换算（音高 ↔ 0..1） |
| `game/GameSession.kt` | 状态机、时钟、判定窗口、连击/计分/结算 |
| `game/GameHud.kt` | 面板 / 音高带要的不可变快照（Compose 只读它） |
| `game/GameCommand.kt` | 面板动作请求（开始 / 重来 / 结束 / 换难度） |
| `game/GameController.kt` | 一局的生命周期、命令、时钟；Android 侧 `GameSystem` 只做很薄的适配 |
| `content/GamePanel.kt` | 准备 / 倒计时 / 演奏 / 结算四页 |
| `content/GameLane.kt` | KTV 式音高带大屏（Compose Canvas） |

### 阶段 2：场景与界面（等并发功能落盘后）

| 文件 | 性质 | 职责 |
|---|---|---|
| `content/GameSystem.kt` | 新增 | 每帧驱动 GameSession、更新谱面/引导、30fps 回写面板状态 |
| `content/GamePanel.kt` | 新增 | 准备 / 演奏 / 结算三页 |
| `content/GameLane.kt` | 新增 | 音高带（大屏面板）绘制与滚动 |
| `content/ThereminSession.kt` | 小改 | 游戏模式状态、面板 id、GameSystem 用的 refs |
| `content/PlayStage.kt` | 小改 | 按模式挂游戏面板、构建音高带、注册 GameSystem |
| `content/HudPanel.kt` | 小改 | 「游戏模式」卡片从不可点改成可点并启动 Stage |
| `content/ThereminScene.kt` | 小改 | 暴露单位网格/色板，目标环复用（避免多建网格） |
| `AGENTS.md` / `README.md` | 文档 | 游戏模式说明 + 真机清单 |

### 并发隔离

当前工作区有两组未提交改动（左手音量判定 + 手部标记/八度配色；抓桌转向）。
它们正在改 `ThereminSystem / HudPanel / ThereminScene / PlayPlacement / AGENTS / README`，
因此：

- 阶段 1 **只加新文件**，不碰任何共享文件。
- 阶段 2 开工前先确认那两组改动已提交，再对共享文件做小切口改动。
- 游戏每帧逻辑用独立注册的 `GameSystem`，**不改 `ThereminSystem.kt`**。

### 阶段 1 验证记录（已完成）

- `game/` 包 35 个 JVM 用例全绿（`--rerun-tasks` 强制重跑过，不是缓存）。
- 用真实的《小星星》跑完整局：理想演奏 42 个音全完美、评级 S；±30 音分均匀抖动下 0 失误。
- 这轮测试抓到一个真实 bug：判定原来按帧实时平滑，1 拍的短音开头平滑窗口攒不够历史，
  会把小星星 42 个音里的 36 个误判成失误。改成「判定段采样攒到音结束再一起平滑评级」后修好，
  并留了回归用例 `a short note is not hurt by the smoothing window at its start`。
- 目标环换算（[GameTargets]）反解距离与电路回算误差 < 5 音分，保证环落在音高标尺对应的那一格。

## 阶段 2 接线清单（等两组改动提交后执行）

| 文件 | 改动 |
|---|---|
| `ThereminSession.kt` | 加 `gameMode: MutableState<Boolean>`、`gameHud: MutableState<GameHud?>`、`gameLane: MutableState<GameLaneFrame?>`、`pendingCommand: GameCommand?`、`GAME_PANEL_ID` / `LANE_PANEL_ID` |
| `HomeVolume.kt` | `registerSystem<ThereminSystem>()` 旁边加 `registerSystem<GameSystem>()`；Stage 关闭时 `gameMode = false` |
| `PlayStage.kt` | `gameMode` 时挂大屏音高带面板（约 1200×460dp，正前方，具体位置真机调）+ 游戏面板（复用演奏面板位置）；`initial` 里调 `buildGameMarkers(refs)` 搭目标环和手→目标连线 |
| `HudPanel.kt` | 「游戏模式」卡片：`onClick` 里 `gameMode = true` 再 `openStage`，副标题从「即将开放」改成「跟着音高线演奏」；「开始演奏」按钮里 `gameMode = false` |
| `ThereminScene.kt` | `ThereminSceneRefs` 暴露 `unitMeshes` / `rigMaterials`（`UnitMeshes`、`RigMaterials` 改 `internal`）；游戏标记复用它，不再新建网格 |
| `content/GameSystem.kt` | 新增：每帧读手部音高 → `GameSession.update` → 更新目标环位置 → 30fps 回写 `gameHud` / `gameLane`；消费面板命令 |
| `content/GameMarkers.kt` | 新增：目标环（torus）+ 手→目标连线（cylinder），颜色跟目标音级走 |

面板命令：

```kotlin
sealed interface GameCommand {
    data object Start : GameCommand
    data object Restart : GameCommand
    data object Exit : GameCommand
    data class SetDifficulty(val difficulty: GameDifficulty) : GameCommand
}
```

可选的一行改动：`ThereminSystem.updateGrab` 前加 `!ThereminSession.gameMode.value`，游戏里禁用抓桌（不着急，见风险）。

## 验证

1. 阶段 1：`./gradlew testDebugUnitTest -Pkotlin.compiler.execution.strategy=in-process`（中文路径必须加该参数）。
2. 阶段 2：`assembleDebug` + 模拟器；音高带/面板用 `pico-cli capture screenshot --spatial` 截图检查排版。
3. 模拟器没有手部追踪：加一个**调试用自动演奏**（用当前音高带的目标音高喂判定），验证「全对=满分、乱按=失误」。
4. 真机清单：音高带可读性、目标环好不好跟、三档容差手感、游戏结束回到共享空间。

## 模拟器验证记录（阶段 2 完成后）

用 `pico-cli interact query/perform` 点面板按钮 + `capture screenshot --spatial` 截图，在模拟器上走通：

1. 共享控制台「游戏模式」→ 进 Stage：左边游戏面板（曲目 / 宽松·标准·严格 / 开始 / 结束游戏），
   右上音高带（READY 时只有判定线和八度参考线）。
2. 点「开始」→ 3-2-1 倒计时 → 演奏页：目标音、得分、连击、进度、下一个音；音高带上音符按音级配色
   从远处滑到判定线，判定线上有目标环（模拟器没有手，所以面板显示"等待手部信号"、全失误）。
3. 一首结束→结算页：评级 C、得分 0、完美/良好/失误 42/0/0、最大连击 0、平均偏差 —（无手时的预期结果）；
   「再来一次」回到倒计时；「结束游戏」回共享空间。
4. 「开始演奏」自由演奏模式不受影响；游戏模式可以再次进入。

第一次截图发现的两个问题已修：准备页的 `songTimeAt` 把"面板已经开了一会儿"当成曲子正在播放
（音高带在 READY 就有音符和目标环），以及音高带一开始 1200×460dp、离得太近，和游戏面板叠在一起。
现在音高带是 1000×400dp、位置 `(0.30, 0.78, -0.62)`（桌面本地坐标），和游戏面板错开。

## 风险与待真机确认

- **容差手感**：默认音域下 C4–G4 一带约 10–13 音分/毫米,±20 音分只有 1.5 毫米余量;
  手部追踪精度不够时「完美」可能很难拿。三档容差和 120ms 平滑都是常量,真机先试再调。
- **音高带可读性**：大屏距离、字号、颜色对比需要在头显里看一眼;面板位置常量先按演奏面板推。
- **目标环理解成本**：环在标尺连线上,只有手在感应范围内才显示;手不在范围时要靠面板提示。

