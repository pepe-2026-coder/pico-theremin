package com.example.theremin.content

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.keyframes
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.theremin.audio.NoteNames
import com.example.theremin.audio.PitchRange
import com.example.theremin.audio.SongLibrary
import com.example.theremin.game.GameDifficulty
import com.example.theremin.game.GameDynamics
import com.example.theremin.game.GameHud
import com.example.theremin.game.GamePlayMode
import com.example.theremin.game.GameRating
import com.example.theremin.game.GameSession
import com.pico.spatial.ui.design.Button
import com.pico.spatial.ui.design.ButtonDefaults
import com.pico.spatial.ui.design.PicoTheme
import com.pico.spatial.ui.design.Text
import kotlinx.coroutines.delay
import java.util.Locale
import kotlin.math.abs
import kotlin.math.ceil

/** 游戏面板尺寸:比演奏面板高一点,多一行"演奏模式"选择。 */
internal const val GAME_PANEL_WIDTH_DP = 420
internal const val GAME_PANEL_HEIGHT_DP = 540

/** 主按钮 / 次按钮高度。 */
private val GAME_PRIMARY_HEIGHT = 64.dp
private val GAME_SECONDARY_HEIGHT = 48.dp
private val DIFFICULTY_HEIGHT = 44.dp

/** 准备页曲目卡的高度(两行:曲名 + 作曲家/速度)。 */
private val SONG_SELECT_HEIGHT = 58.dp

/** 曲目选择页每一行的高度和行间距。 */
private val SONG_ROW_HEIGHT = 46.dp
private val SONG_ROW_SPACING = 5.dp

/**
 * 游戏面板:准备 / 曲目选择 / 倒计时 / 演奏 / 结算五页,和演奏面板同一块位置、同一套控制台视觉。
 *
 * 面板只读 [GameHud] 快照,动作全部走回调 —— 状态机在 [GameSession] 里,
 * 面板不自己算游戏进度。曲目选择页是准备页的子页:只在准备页能进,开局或进调整模式时自动收起。
 */
@Composable
fun GamePanel(
    hud: GameHud,
    adjusting: Boolean,
    playMode: GamePlayMode,
    onStart: () -> Unit,
    onRestart: () -> Unit,
    onExit: () -> Unit,
    onDifficulty: (GameDifficulty) -> Unit,
    onPlayMode: (GamePlayMode) -> Unit,
    onSongSelected: (String) -> Unit,
    onAdjustStart: () -> Unit,
    onAdjustDone: () -> Unit,
) {
    // 准备页里点曲目卡进入的"曲目选择页"。它只是面板内部的一页,不动游戏状态机;
    // 选了曲子写回 ThereminSession.songId,GameSystem 下一帧就按新曲子重建这一局。
    var pickingSong by remember { mutableStateOf(false) }
    // 开局 / 结算 / 进调整模式时一律收起,免得回来时停在选择页上
    LaunchedEffect(hud.phase, adjusting) {
        if (hud.phase != GameSession.Phase.READY || adjusting) pickingSong = false
    }
    InstrumentTheme {
        ConsolePanel(horizontal = 20.dp, top = 18.dp, bottom = 18.dp) {
            if (adjusting) {
                // 调整模式里的"设置"子页:和自由演奏的设置页一样可以调
                var settings by remember { mutableStateOf(false) }
                if (settings) {
                    AdjustSettingsPage(onBack = { settings = false })
                } else {
                    AdjustPage(
                        hud = hud,
                        onSettings = { settings = true },
                        onDone = onAdjustDone,
                        onExit = onExit,
                    )
                }
            } else {
                when (hud.phase) {
                    GameSession.Phase.READY -> if (pickingSong) {
                        SongPickerPage(
                            onBack = { pickingSong = false },
                            onPick = { id ->
                                onSongSelected(id)
                                pickingSong = false
                            },
                        )
                    } else {
                        ReadyPage(
                            hud,
                            playMode,
                            onStart,
                            onExit,
                            onDifficulty,
                            onPlayMode,
                            onOpenSongs = { pickingSong = true },
                            onAdjustStart,
                        )
                    }
                    GameSession.Phase.COUNTDOWN -> CountdownPage(hud, playMode, onExit)
                    GameSession.Phase.PLAYING -> PlayingPage(hud, playMode, onRestart, onExit)
                    GameSession.Phase.FINISHED -> SummaryPage(hud, playMode, onRestart, onExit)
                }
            }
        }
    }
}

/**
 * 一次性"弹一下"的缩放:只在 [trigger] 变化时重播。
 *
 * 面板每 33ms 收到一份新快照,数值没变时 LaunchedEffect 的 key 不变、动画不会被重启,
 * 所以 1.0 → [peak] → 1.0 一定能完整跑完,并在 [duration] ms 内回到 1f 静止。
 * [trigger] 为 null(比如连击断了、分数还是 0)时只把缩放复位。
 */
@Composable
private fun rememberPopScale(
    trigger: Int?,
    peak: Float,
    duration: Int = 260,
    peakAt: Int = 70,
): Float {
    val scale = remember { Animatable(1f) }
    LaunchedEffect(trigger) {
        scale.snapTo(1f)
        if (trigger == null) return@LaunchedEffect
        scale.animateTo(1f, keyframes {
            durationMillis = duration
            peak at peakAt
        })
    }
    return scale.value
}

/** 准备页:曲目、难度、手势提示、开始。 */
@Composable
private fun ColumnScope.ReadyPage(
    hud: GameHud,
    playMode: GamePlayMode,
    onStart: () -> Unit,
    onExit: () -> Unit,
    onDifficulty: (GameDifficulty) -> Unit,
    onPlayMode: (GamePlayMode) -> Unit,
    onOpenSongs: () -> Unit,
    onAdjustStart: () -> Unit,
) {
    ConsoleHeader(
        eyebrow = "ARCADE MODE",
        title = "游戏模式",
        trailing = { StatusPill(if (hud.playable) "准备" else "音域不足", live = false) },
    )

    Spacer(Modifier.height(10.dp))
    // 曲目卡:点一下跳到曲目选择页(不是下拉菜单),选完回这一页
    SongSelectCard(hud, onClick = onOpenSongs)

    Spacer(Modifier.height(10.dp))
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        GameDifficulty.entries.forEach { difficulty ->
            DifficultyButton(
                difficulty = difficulty,
                selected = difficulty == hud.difficulty,
                modifier = Modifier.weight(1f).height(DIFFICULTY_HEIGHT),
                onClick = { onDifficulty(difficulty) },
            )
        }
    }

    Spacer(Modifier.height(8.dp))
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        GamePlayMode.entries.forEach { mode ->
            ModeButton(
                mode = mode,
                selected = mode == playMode,
                modifier = Modifier.weight(1f).height(DIFFICULTY_HEIGHT),
                onClick = { onPlayMode(mode) },
            )
        }
    }

    Spacer(Modifier.height(8.dp))
    Text(
        text = "难度只影响音准容差:宽松 ±30 / 标准 ±20 / 严格 ±10 音分",
        style = consoleCaptionStyle(),
        color = ConsoleColor.muted,
        maxLines = 1,
    )
    Text(
        text = if (playMode == GamePlayMode.REAL) {
            "真实演奏:音高按手到天线的距离,右手跟着标尺上的目标环找音"
        } else {
            "简单演奏:右手横移到音符所在的那一栏,手在哪一栏就发哪个音"
        },
        style = consoleCaptionStyle(),
        color = ConsoleColor.dim,
        maxLines = 2,
    )
    Text(
        text = "左手抬音量面够到音符块才算击中 · 只判音准和音量",
        style = consoleCaptionStyle(),
        color = ConsoleColor.muted,
        maxLines = 1,
    )
    if (!hud.playable) {
        Spacer(Modifier.height(6.dp))
        Text(
            text = "当前音域放不下这首曲子:点「调整模式 → 设置」在这里改音域",
            style = consoleCaptionStyle(),
            color = ConsoleColor.danger,
            maxLines = 2,
        )
    }

    Spacer(Modifier.weight(1f))

    Button(
        onClick = onStart,
        enabled = hud.playable,
        modifier = Modifier.fillMaxWidth().height(GAME_PRIMARY_HEIGHT),
        size = ButtonDefaults.Max,
        shape = RoundedCornerShape(18.dp),
        colors = ButtonDefaults.buttonColors(
            containerColor = ConsoleColor.brass,
            contentColor = ConsoleColor.onBrass,
        ),
        contentPadding = PaddingValues(horizontal = 20.dp),
    ) {
        Glyph(GlyphKind.Play, Modifier.size(14.dp), color = ConsoleColor.onBrass)
        Spacer(Modifier.width(12.dp))
        Text(
            text = "开始",
            style = PicoTheme.typography.titleLarge.copy(fontWeight = FontWeight.SemiBold, letterSpacing = 0.5.sp),
            color = ConsoleColor.onBrass,
        )
        Spacer(Modifier.weight(1f))
        Text(
            text = "3-2-1",
            modifier = Modifier.clearAndSetSemantics { },
            style = PicoTheme.typography.labelSmall.copy(letterSpacing = 2.sp),
            color = ConsoleColor.onBrass.copy(alpha = 0.55f),
        )
    }
    Spacer(Modifier.height(8.dp))
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        AdjustButton(onAdjustStart, Modifier.weight(1f).height(GAME_SECONDARY_HEIGHT))
        ExitButton(onExit, Modifier.weight(1f).height(GAME_SECONDARY_HEIGHT))
    }
    Spacer(Modifier.height(8.dp))
    FootHint(hud.hint.ifBlank { "开始后设置会锁定 · 想改先点「调整模式」" }, hud.trackingOk)
}

/**
 * 准备页的曲目卡:曲名 + 作曲家/速度 + 曲库序号,点一下跳到曲目选择页。
 *
 * 和共享控制台的曲目卡长得一样,但这里是**整页跳转**而不是下拉菜单 —— 演奏时手在头显里点,
 * 一页大按钮比一层浮层好点,也看得更清楚哪首放不下当前音域。
 */
@Composable
private fun SongSelectCard(hud: GameHud, onClick: () -> Unit) {
    val songs = ThereminSession.songs.value
    val current = SongLibrary.select(songs, ThereminSession.songId.value)
    val index = songs.indexOfFirst { it.id == current?.id }
    // 放不下当前音域时直接写在这张卡上,免得选完回准备页才发现开始按钮是灰的
    val subtitle = when {
        current == null -> "曲库为空 · 点开查看说明"
        !hud.playable -> "音域不足 · 去控制台设置页放宽音域"
        else -> String.format(Locale.US, "%s · %.0f BPM", current.composer ?: "本地曲库", current.bpm)
    }
    ClickableSurface(
        onClick = onClick,
        modifier = Modifier.fillMaxWidth().height(SONG_SELECT_HEIGHT),
    ) {
        Row(
            modifier = Modifier.fillMaxSize().padding(horizontal = 14.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Box(
                modifier = Modifier
                    .size(30.dp)
                    .clip(CircleShape)
                    .background(ConsoleColor.brass.copy(alpha = 0.12f)),
                contentAlignment = Alignment.Center,
            ) {
                Glyph(GlyphKind.Note, Modifier.size(15.dp), color = ConsoleColor.brassBright)
            }
            Spacer(Modifier.width(10.dp))
            Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.Center) {
                Text(
                    text = current?.title ?: "曲库为空",
                    style = PicoTheme.typography.titleMedium.copy(fontWeight = FontWeight.SemiBold),
                    color = ConsoleColor.ivory,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Spacer(Modifier.height(2.dp))
                Text(
                    text = subtitle,
                    style = consoleCaptionStyle(),
                    color = if (current != null && !hud.playable) ConsoleColor.danger else ConsoleColor.muted,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            Text(
                text = if (index >= 0) {
                    String.format(Locale.US, "%02d / %02d", index + 1, songs.size)
                } else {
                    "—"
                },
                style = PicoTheme.typography.labelSmall.copy(letterSpacing = 0.6.sp),
                color = ConsoleColor.muted,
                maxLines = 1,
            )
            if (songs.isNotEmpty()) {
                Spacer(Modifier.width(8.dp))
                Glyph(GlyphKind.ChevronRight, Modifier.size(12.dp), color = ConsoleColor.brass)
            }
        }
    }
}

/**
 * 曲目选择页:一页列出整个曲库,点一首换曲目并回准备页。
 *
 * 放不下的曲子也能选(选中后准备页会提示去放宽音域),但每首右边标出「音域不足」;
 * 选中的那首是实心黄铜,和准备页的难度/演奏模式按钮同一套语言。
 * 列表用 weight + verticalScroll:眼下 8 首正好排满,曲库再长也不会把底部提示挤掉。
 */
@Composable
private fun ColumnScope.SongPickerPage(
    onBack: () -> Unit,
    onPick: (String) -> Unit,
) {
    val songs = ThereminSession.songs.value
    val currentId = SongLibrary.select(songs, ThereminSession.songId.value)?.id
    val lowMidi = ThereminSession.lowMidi.value
    val highMidi = ThereminSession.highMidi.value

    Row(
        modifier = Modifier.fillMaxWidth().height(56.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        ClickableSurface(
            onClick = onBack,
            modifier = Modifier.width(96.dp).height(56.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxSize().padding(horizontal = 16.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Glyph(GlyphKind.ChevronLeft, Modifier.size(13.dp), color = ConsoleColor.brass)
                Spacer(Modifier.width(8.dp))
                Text(
                    text = "返回",
                    style = PicoTheme.typography.titleSmall.copy(fontWeight = FontWeight.SemiBold),
                    color = ConsoleColor.ivory,
                    maxLines = 1,
                )
            }
        }
        Spacer(Modifier.width(14.dp))
        Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.Center) {
            Eyebrow("SONG SELECT")
            Spacer(Modifier.height(3.dp))
            Text("选择曲目", style = consoleTitleStyle(), color = ConsoleColor.ivory, maxLines = 1)
        }
        // 当前音域放右上角:它决定每首曲子能不能弹,面板里没别处能看到
        StatusPill(
            label = "${NoteNames.nameOf(lowMidi)} – ${NoteNames.nameOf(highMidi)}",
            live = false,
        )
    }

    Spacer(Modifier.height(8.dp))

    if (songs.isEmpty()) {
        Column(
            modifier = Modifier.weight(1f).fillMaxWidth(),
            verticalArrangement = Arrangement.Center,
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Text(
                text = "曲库为空",
                style = consoleSectionStyle(),
                color = ConsoleColor.ivory,
                maxLines = 1,
            )
            Spacer(Modifier.height(4.dp))
            Text(
                text = "没有可演奏的曲子 · 请安装完整曲库",
                style = consoleCaptionStyle(),
                color = ConsoleColor.muted,
                maxLines = 1,
            )
        }
    } else {
        Column(
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth()
                .verticalScroll(rememberScrollState()),
            verticalArrangement = Arrangement.spacedBy(SONG_ROW_SPACING),
        ) {
            songs.forEachIndexed { index, song ->
                SongPickRow(
                    index = index,
                    title = song.title,
                    subtitle = String.format(
                        Locale.US,
                        "%s · %.0f BPM · %d 个音",
                        song.composer ?: "本地曲库",
                        song.bpm,
                        song.notes.size,
                    ),
                    selected = song.id == currentId,
                    playable = song.transposition(lowMidi, highMidi) != null,
                    onClick = { onPick(song.id) },
                )
            }
        }
    }

    Spacer(Modifier.height(6.dp))
    FootHint("点一首换曲目 · 音域在控制台设置页调整")
}

/** 曲目选择页的一行:序号 + 曲名/作曲家 + 状态(已选 / 音域不足)。 */
@Composable
private fun SongPickRow(
    index: Int,
    title: String,
    subtitle: String,
    selected: Boolean,
    playable: Boolean,
    onClick: () -> Unit,
) {
    val shape = RoundedCornerShape(CONSOLE_TILE_RADIUS)
    // "选中"和"放不下"是两件事,可能同时成立:选中一首放不下的曲子时不能只剩「已选」,
    // 那样警告被吞掉、看起来一切正常。这里让"音域不足"优先占配色,并且选中与否都标出来。
    val warn = !playable
    val highlight = selected && !warn
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .height(SONG_ROW_HEIGHT)
            .clip(shape)
            .background(
                when {
                    highlight -> Brush.verticalGradient(listOf(ConsoleColor.brassBright, ConsoleColor.brass))
                    selected && warn -> Brush.verticalGradient(listOf(ConsoleColor.dangerSurface, ConsoleColor.surface))
                    else -> Brush.verticalGradient(listOf(ConsoleColor.surfaceRaised, ConsoleColor.surface))
                },
            )
            .border(
                1.dp,
                when {
                    highlight -> ConsoleColor.brassBright.copy(alpha = 0.9f)
                    selected && warn -> ConsoleColor.danger.copy(alpha = 0.8f)
                    warn -> ConsoleColor.danger.copy(alpha = 0.3f)
                    else -> Color.White.copy(alpha = 0.055f)
                },
                shape,
            )
            .clickable(role = Role.Button, onClick = onClick)
            .padding(horizontal = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            text = String.format(Locale.US, "%02d", index + 1),
            style = PicoTheme.typography.labelSmall.copy(
                letterSpacing = 0.4.sp,
                fontFeatureSettings = "tnum",
            ),
            color = when {
                highlight -> ConsoleColor.onBrass.copy(alpha = 0.62f)
                warn -> ConsoleColor.danger.copy(alpha = 0.85f)
                else -> ConsoleColor.muted
            },
            maxLines = 1,
        )
        Spacer(Modifier.width(10.dp))
        Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.Center) {
            Text(
                text = title,
                style = PicoTheme.typography.titleSmall.copy(fontWeight = FontWeight.SemiBold),
                color = when {
                    highlight -> ConsoleColor.onBrass
                    warn -> ConsoleColor.danger
                    else -> ConsoleColor.ivory
                },
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Text(
                text = subtitle,
                style = PicoTheme.typography.labelSmall.copy(fontSize = 11.sp, letterSpacing = 0.1.sp),
                color = when {
                    highlight -> ConsoleColor.onBrass.copy(alpha = 0.9f)
                    warn -> ConsoleColor.danger.copy(alpha = 0.78f)
                    else -> ConsoleColor.muted
                },
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
        val status = when {
            selected && warn -> "已选 · 音域不足"
            selected -> "已选"
            warn -> "音域不足"
            else -> null
        }
        if (status != null) {
            Spacer(Modifier.width(8.dp))
            Text(
                text = status,
                style = PicoTheme.typography.labelSmall.copy(
                    fontWeight = if (highlight) FontWeight.SemiBold else FontWeight.Normal,
                    letterSpacing = 0.1.sp,
                    fontSize = 11.sp,
                ),
                color = when {
                    highlight -> ConsoleColor.onBrass
                    else -> ConsoleColor.danger
                },
                maxLines = 1,
            )
        }
    }
}

/** 倒计时页:3-2-1,同时提示按当前演奏模式把手放好。 */
@Composable
private fun ColumnScope.CountdownPage(hud: GameHud, playMode: GamePlayMode, onExit: () -> Unit) {
    ConsoleHeader(
        eyebrow = "ARCADE MODE",
        title = "准备",
        // 右上角写"难度 · 演奏方式":倒计时是开弹前最后一次确认设置的机会,
        // 原来的静态「3-2-1」和中间的大数字重复。
        trailing = { StatusPill("${hud.difficulty.label} · ${playMode.label}", live = false) },
    )
    Spacer(Modifier.weight(1f))
    Column(Modifier.fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally) {
        // 数字每秒换一次,key 是数字本身:同一秒里的快照更新不会重启弹跳
        val digit = ceil(hud.countdown).toInt().coerceAtLeast(1)
        val digitPop = remember { Animatable(1f) }
        LaunchedEffect(digit) {
            digitPop.snapTo(1.22f)
            digitPop.animateTo(1f, tween(durationMillis = 280, easing = FastOutSlowInEasing))
        }
        // 圆环进度:countdown/3 从满到空。外框尺寸写死 96dp,不跟数字的行高走;
        // 圆环用 matchParentSize 叠在数字后面,不额外撑高面板(页面里两段 weight 空白吸收这点高度)。
        val ring = (hud.countdown / GameSession.COUNTDOWN_SECONDS).coerceIn(0f, 1f)
        Box(Modifier.size(96.dp), contentAlignment = Alignment.Center) {
            Canvas(Modifier.matchParentSize()) {
                val strokeWidth = 6.dp.toPx()
                val radius = size.minDimension * 0.5f - strokeWidth
                drawCircle(ConsoleColor.brass.copy(alpha = 0.14f), radius, style = Stroke(strokeWidth))
                if (ring > 0f) {
                    drawArc(
                        color = ConsoleColor.brassBright,
                        startAngle = -90f,
                        sweepAngle = 360f * ring,
                        useCenter = false,
                        topLeft = Offset(center.x - radius, center.y - radius),
                        size = Size(radius * 2f, radius * 2f),
                        style = Stroke(width = strokeWidth, cap = StrokeCap.Round),
                    )
                }
            }
            Text(
                text = digit.toString(),
                modifier = Modifier.graphicsLayer(scaleX = digitPop.value, scaleY = digitPop.value),
                style = PicoTheme.typography.displayMedium.copy(
                    fontSize = 84.sp,
                    lineHeight = 88.sp,
                    fontWeight = FontWeight.Bold,
                    letterSpacing = 0.sp,
                ),
                color = ConsoleColor.brassBright,
                maxLines = 1,
            )
        }
        Spacer(Modifier.height(6.dp))
        Text(
            // 简单演奏的手势是"右手横移到音符那一栏",不是"放到琴正前方",倒计时提示必须跟着模式走
            text = if (playMode == GamePlayMode.REAL) {
                "右手放到琴正前方 · 左手抬到音量环上方"
            } else {
                "右手横移到音符所在的那一栏 · 左手抬到音量环上方"
            },
            style = consoleCaptionStyle(),
            color = ConsoleColor.dim,
            maxLines = 2,
        )
        Spacer(Modifier.height(4.dp))
        Text(
            text = if (hud.songTitle.isBlank()) "本曲" else "《${hud.songTitle}》",
            style = PicoTheme.typography.labelSmall.copy(letterSpacing = 0.2.sp, fontSize = 12.sp),
            color = ConsoleColor.muted,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
    Spacer(Modifier.weight(1f))
    ExitButton(onExit, Modifier.fillMaxWidth().height(GAME_SECONDARY_HEIGHT))
    Spacer(Modifier.height(8.dp))
    FootHint(hud.hint, hud.trackingOk)
}

/** 演奏页:目标音、音分偏差、得分、连击、进度。 */
@Composable
private fun ColumnScope.PlayingPage(
    hud: GameHud,
    playMode: GamePlayMode,
    onRestart: () -> Unit,
    onExit: () -> Unit,
) {
    val cents = hud.currentCents
    val centsColor = when {
        cents == null -> ConsoleColor.dim
        abs(cents) <= hud.difficulty.perfectCents -> ConsoleColor.lamp
        abs(cents) <= hud.difficulty.goodCents -> ConsoleColor.brassBright
        else -> ConsoleColor.danger
    }
    // 只在数值真的变了时弹:连击断了(0)不弹,分数从 0 开始时也不弹
    val comboPop = rememberPopScale(hud.combo.takeIf { it > 0 }, peak = 1.35f, duration = 260, peakAt = 70)
    val scorePop = rememberPopScale(hud.score.takeIf { it > 0 }, peak = 1.12f, duration = 190, peakAt = 55)
    ConsoleHeader(
        eyebrow = "ARCADE MODE",
        title = "演奏中",
        trailing = { StatusPill(if (hud.combo > 0) "${hud.combo} COMBO" else "待命", live = hud.combo > 0) },
    )

    Spacer(Modifier.height(8.dp))
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .height(92.dp)
            .background(
                Brush.verticalGradient(listOf(ConsoleColor.surfaceRaised, ConsoleColor.surface)),
                RoundedCornerShape(16.dp),
            )
            .padding(horizontal = 14.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f)) {
            Eyebrow("TARGET NOTE", color = ConsoleColor.muted)
            Spacer(Modifier.height(2.dp))
            Row(verticalAlignment = Alignment.Bottom) {
                Text(
                    text = noteName(hud.currentTargetMidi),
                    style = PicoTheme.typography.displayMedium.copy(
                        fontSize = 40.sp,
                        fontWeight = FontWeight.Bold,
                        letterSpacing = 0.sp,
                    ),
                    color = if (hud.currentTargetMidi != null) ConsoleColor.ivory else ConsoleColor.faint,
                    maxLines = 1,
                )
                Spacer(Modifier.width(8.dp))
                Text(
                    text = cents?.let { String.format(Locale.US, "%+.0f¢", it) } ?: "—",
                    style = PicoTheme.typography.titleLarge.copy(fontWeight = FontWeight.SemiBold),
                    color = centsColor,
                    maxLines = 1,
                )
            }
            Text(
                text = directionText(cents, hud.difficulty, hud.currentTargetMidi),
                style = consoleCaptionStyle(),
                color = centsColor,
                maxLines = 1,
            )
        }
        Column(Modifier.width(104.dp), horizontalAlignment = Alignment.End) {
            Eyebrow("SCORE", color = ConsoleColor.muted)
            Text(
                text = String.format(Locale.US, "%,d", hud.score),
                modifier = Modifier.graphicsLayer(scaleX = scorePop, scaleY = scorePop),
                style = PicoTheme.typography.displaySmall.copy(
                    fontSize = 26.sp,
                    fontWeight = FontWeight.Bold,
                    fontFeatureSettings = "tnum",
                ),
                color = ConsoleColor.ivory,
                maxLines = 1,
            )
        }
    }

    Spacer(Modifier.height(8.dp))
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        MetricTile("下一个", noteName(hud.nextTargetMidi), Modifier.weight(1f).height(48.dp))
        ComboTile(hud.combo, comboPop, Modifier.weight(0.6f).height(48.dp))
    }

    Spacer(Modifier.height(8.dp))
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Eyebrow("VOLUME", color = ConsoleColor.muted)
        Spacer(Modifier.width(10.dp))
        VolumeMeter(hud.volumeLevel, hud.targetVolume, Modifier.weight(1f).height(8.dp))
        Spacer(Modifier.width(10.dp))
        Text(
            text = volumeText(hud.volumeLevel, hud.targetVolume),
            style = PicoTheme.typography.labelSmall.copy(letterSpacing = 0.4.sp),
            color = if (hud.targetVolume != null && hud.volumeLevel + GameDynamics.VOLUME_TOLERANCE < hud.targetVolume!!) {
                ConsoleColor.danger
            } else {
                ConsoleColor.muted
            },
            maxLines = 1,
        )
    }

    Spacer(Modifier.height(10.dp))
    ProgressBar(hud.progress, Modifier.fillMaxWidth().height(6.dp))
    Spacer(Modifier.height(4.dp))
    Row(Modifier.fillMaxWidth()) {
        Eyebrow("PROGRESS", color = ConsoleColor.muted)
        Spacer(Modifier.weight(1f))
        Text(
            text = String.format(Locale.US, "%.0f%%", hud.progress * 100f),
            style = PicoTheme.typography.labelSmall.copy(letterSpacing = 0.4.sp),
            color = ConsoleColor.muted,
            maxLines = 1,
        )
    }

    // 上一音的判定 + 还剩几个音:以前要回头看 3D 跑道上的飘字才知道刚才那个音怎么样,
    // 现在面板上直接写出来;剩余音数让玩家心里有数,不至于最后一音突然结束。
    Spacer(Modifier.height(8.dp))
    val judgement = hud.lastJudgement
    val ratingText = when (judgement?.rating) {
        GameRating.PERFECT -> "完美 +${judgement.scoreGain}"
        GameRating.GOOD -> "良好 +${judgement.scoreGain}"
        GameRating.MISS -> "失误"
        null -> "—"
    }
    val ratingColor = when (judgement?.rating) {
        GameRating.PERFECT -> ConsoleColor.lamp
        GameRating.GOOD -> ConsoleColor.brassBright
        GameRating.MISS -> ConsoleColor.danger
        null -> ConsoleColor.muted
    }
    Row(
        modifier = Modifier.fillMaxWidth().heightIn(min = 18.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Eyebrow("上一音", color = ConsoleColor.muted)
        Spacer(Modifier.width(10.dp))
        Text(
            text = ratingText,
            style = PicoTheme.typography.titleSmall.copy(fontWeight = FontWeight.SemiBold),
            color = ratingColor,
            maxLines = 1,
        )
        Spacer(Modifier.weight(1f))
        Text(
            text = "剩余 ${(hud.noteCount - hud.judgedCount).coerceAtLeast(0)} 音",
            style = PicoTheme.typography.labelSmall.copy(letterSpacing = 0.4.sp),
            color = ConsoleColor.muted,
            maxLines = 1,
        )
    }

    Spacer(Modifier.weight(1f))
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        Button(
            onClick = onRestart,
            modifier = Modifier.weight(0.85f).height(GAME_SECONDARY_HEIGHT),
            size = ButtonDefaults.Max,
            shape = RoundedCornerShape(14.dp),
            colors = ButtonDefaults.buttonColors(
                containerColor = ConsoleColor.surface,
                contentColor = ConsoleColor.ivory,
            ),
            contentPadding = PaddingValues(horizontal = 14.dp),
        ) {
            Text(
                text = "重来",
                style = PicoTheme.typography.titleMedium.copy(fontWeight = FontWeight.SemiBold),
                color = ConsoleColor.ivory,
            )
        }
        ExitButton(onExit, Modifier.weight(1.15f).height(GAME_SECONDARY_HEIGHT))
    }
    Spacer(Modifier.height(8.dp))
    FootHint(hud.hint.ifBlank { "${playMode.label} · ${hud.difficulty.label} · 只判音准和音量" }, hud.trackingOk)
}

/** 结算页:评级、得分、完美/良好/失误、连击和平均偏差,可再来一次。 */
@Composable
private fun ColumnScope.SummaryPage(
    hud: GameHud,
    playMode: GamePlayMode,
    onRestart: () -> Unit,
    onExit: () -> Unit,
) {
    val summary = hud.summary
    // 盖章:评级字母一出现就先放大到 1.5 倍,再砸回 1.0(过冲一点),0.3 秒内收尾
    val rankPop = remember { Animatable(1f) }
    LaunchedEffect(summary?.rank) {
        val rank = summary?.rank
        if (rank == null) {
            rankPop.snapTo(1f)
            return@LaunchedEffect
        }
        rankPop.snapTo(1.5f)
        rankPop.animateTo(1f, keyframes {
            durationMillis = 300
            0.92f at 150
            1.04f at 230
        })
    }
    ConsoleHeader(
        eyebrow = "RESULT",
        title = "本曲结束",
        trailing = {
            if (summary != null) {
                // 评级已经在下面用 56sp 的大字盖了章,这里换成"哪首 · 命中率"——
                // 命中率正是决定评级的那个数,以前一处都没显示。
                StatusPill(
                    label = "${hud.songTitle.ifBlank { "本曲" }} · 命中 ${(summary.hitRatio * 100).toInt()}%",
                    live = summary.hitRatio >= 0.75f,
                )
            }
        },
    )

    Spacer(Modifier.height(8.dp))
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.Bottom) {
        Text(
            text = summary?.rank ?: "-",
            modifier = Modifier.graphicsLayer(scaleX = rankPop.value, scaleY = rankPop.value),
            // displaySmall 的行高是 34sp:只改 fontSize 会让 56sp 的字形上下各溢出约 10dp,
            // 压到标题栏和下面那排读数里,所以行高必须一起给(倒计时页的 84sp 数字也是这么处理的)。
            style = PicoTheme.typography.displaySmall.copy(
                fontSize = 56.sp,
                lineHeight = 58.sp,
                fontWeight = FontWeight.Bold,
                letterSpacing = 0.sp,
            ),
            color = ConsoleColor.brassBright,
            maxLines = 1,
        )
        Spacer(Modifier.width(16.dp))
        Column(Modifier.weight(1f)) {
            Eyebrow("FINAL SCORE", color = ConsoleColor.muted)
            Text(
                text = String.format(Locale.US, "%,d", summary?.score ?: 0),
                style = PicoTheme.typography.displaySmall.copy(
                    fontSize = 34.sp,
                    fontWeight = FontWeight.Bold,
                    fontFeatureSettings = "tnum",
                ),
                color = ConsoleColor.ivory,
                maxLines = 1,
            )
        }
    }

    Spacer(Modifier.height(10.dp))
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        MetricTile("完美", (summary?.perfect ?: 0).toString(), Modifier.weight(1f).height(48.dp))
        MetricTile("良好", (summary?.good ?: 0).toString(), Modifier.weight(1f).height(48.dp))
        MetricTile("失误", (summary?.miss ?: 0).toString(), Modifier.weight(1f).height(48.dp))
    }
    Spacer(Modifier.height(8.dp))
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        MetricTile("最大连击", (summary?.maxCombo ?: 0).toString(), Modifier.weight(1f).height(48.dp))
        MetricTile("平均偏差", meanCentsText(summary?.meanAbsCents), Modifier.weight(1f).height(48.dp))
    }

    Spacer(Modifier.weight(1f))
    Button(
        onClick = onRestart,
        modifier = Modifier.fillMaxWidth().height(GAME_PRIMARY_HEIGHT),
        size = ButtonDefaults.Max,
        shape = RoundedCornerShape(18.dp),
        colors = ButtonDefaults.buttonColors(
            containerColor = ConsoleColor.brass,
            contentColor = ConsoleColor.onBrass,
        ),
        contentPadding = PaddingValues(horizontal = 20.dp),
    ) {
        Glyph(GlyphKind.Play, Modifier.size(14.dp), color = ConsoleColor.onBrass)
        Spacer(Modifier.width(12.dp))
        Text(
            text = "再来一次",
            style = PicoTheme.typography.titleLarge.copy(fontWeight = FontWeight.SemiBold, letterSpacing = 0.5.sp),
            color = ConsoleColor.onBrass,
        )
    }
    Spacer(Modifier.height(8.dp))
    ExitButton(onExit, Modifier.fillMaxWidth().height(GAME_SECONDARY_HEIGHT))
    Spacer(Modifier.height(8.dp))
    FootHint(hud.hint.ifBlank { "结束游戏后可换曲目和难度 · 再来一次保持当前设置" }, hud.trackingOk)
}

/**
 * 连击读数格:和 [MetricTile] 同一套尺寸和配色,多两样东西 ——
 *
 * 连击 >0 时数字换成指示灯绿,并在背后叠一层同色低透明度的大字做光晕
 * (不依赖字体 shadow,换渲染后端也还在);数字跟着 [pop] 弹一下。
 */
@Composable
private fun ComboTile(combo: Int, pop: Float, modifier: Modifier = Modifier) {
    val shape = RoundedCornerShape(CONSOLE_TILE_RADIUS)
    val valueStyle = consoleValueStyle().copy(fontWeight = FontWeight.Bold)
    Column(
        modifier = modifier
            .clip(shape)
            .background(Brush.verticalGradient(listOf(ConsoleColor.surfaceRaised, ConsoleColor.surface)))
            .border(1.dp, Color.White.copy(alpha = 0.05f), shape)
            // 和 MetricTile 一样用 6dp:8dp 时整格是 52dp,而调用处给的是 48dp,数字底下会被圆角裁掉
            .padding(horizontal = 14.dp, vertical = 6.dp),
        verticalArrangement = Arrangement.Center,
    ) {
        Text(
            text = "连击",
            style = PicoTheme.typography.labelSmall.copy(letterSpacing = 0.6.sp),
            color = ConsoleColor.muted,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
        Spacer(Modifier.height(2.dp))
        Box {
            if (combo > 0) {
                Text(
                    text = combo.toString(),
                    modifier = Modifier.graphicsLayer(
                        scaleX = pop * 1.16f,
                        scaleY = pop * 1.16f,
                        alpha = 0.28f,
                    ),
                    style = valueStyle,
                    color = ConsoleColor.lamp,
                    maxLines = 1,
                )
            }
            Text(
                text = combo.toString(),
                modifier = Modifier.graphicsLayer(scaleX = pop, scaleY = pop),
                style = valueStyle,
                color = if (combo > 0) ConsoleColor.lamp else ConsoleColor.ivory,
                maxLines = 1,
            )
        }
    }
}

/** 演奏模式:真实演奏 / 简单演奏。 */
@Composable
private fun ModeButton(
    mode: GamePlayMode,
    selected: Boolean,
    modifier: Modifier,
    onClick: () -> Unit,
) {
    Button(
        onClick = onClick,
        modifier = modifier,
        size = ButtonDefaults.Max,
        shape = RoundedCornerShape(13.dp),
        colors = ButtonDefaults.buttonColors(
            containerColor = if (selected) ConsoleColor.brass else ConsoleColor.surface,
            contentColor = if (selected) ConsoleColor.onBrass else ConsoleColor.ivory,
        ),
        contentPadding = PaddingValues(horizontal = 6.dp),
    ) {
        Text(
            text = mode.label,
            style = PicoTheme.typography.titleSmall.copy(fontWeight = FontWeight.SemiBold),
            color = if (selected) ConsoleColor.onBrass else ConsoleColor.ivory,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

/**
 * 调整模式:和自由演奏完全一样。
 *
 * 游戏里默认锁住抓桌和捏边加宽(中途挪桌子/改宽度会打乱目标环);
 * 这里放开,调好位置、宽度和调音参数,点「调整完成」回到准备页 —— 之后设置就锁死,直到开始下一局。
 */
@Composable
private fun ColumnScope.AdjustPage(
    hud: GameHud,
    onSettings: () -> Unit,
    onDone: () -> Unit,
    onExit: () -> Unit,
) {
    ConsoleHeader(
        eyebrow = "ADJUST MODE",
        title = "调整模式",
        trailing = { StatusPill("可调整", live = true) },
    )
    Spacer(Modifier.height(8.dp))
    Text(
        text = "双手握拳抓住桌面:调高度 / 距离 / 朝向",
        style = consoleCaptionStyle(),
        color = ConsoleColor.dim,
        maxLines = 2,
    )
    Text(
        text = "双手拇指和食指捏住琴左右两侧:拉宽 / 收窄",
        style = consoleCaptionStyle(),
        color = ConsoleColor.dim,
        maxLines = 2,
    )
    Text(
        text = "设置:音域、吸附、音高标尺、虚拟环境、减少震动/闪光、调音",
        style = consoleCaptionStyle(),
        color = ConsoleColor.dim,
        maxLines = 2,
    )

    Spacer(Modifier.weight(1f))

    Button(
        onClick = onSettings,
        modifier = Modifier.fillMaxWidth().height(GAME_SECONDARY_HEIGHT),
        size = ButtonDefaults.Max,
        shape = RoundedCornerShape(14.dp),
        colors = ButtonDefaults.buttonColors(
            containerColor = ConsoleColor.surface,
            contentColor = ConsoleColor.ivory,
        ),
        contentPadding = PaddingValues(horizontal = 16.dp),
    ) {
        Glyph(GlyphKind.Sliders, Modifier.size(14.dp), color = ConsoleColor.brass)
        Spacer(Modifier.width(10.dp))
        Text(
            text = "设置",
            style = PicoTheme.typography.titleMedium.copy(fontWeight = FontWeight.SemiBold),
            color = ConsoleColor.ivory,
        )
    }
    Spacer(Modifier.height(8.dp))
    Button(
        onClick = onDone,
        modifier = Modifier.fillMaxWidth().height(GAME_PRIMARY_HEIGHT),
        size = ButtonDefaults.Max,
        shape = RoundedCornerShape(18.dp),
        colors = ButtonDefaults.buttonColors(
            containerColor = ConsoleColor.brass,
            contentColor = ConsoleColor.onBrass,
        ),
        contentPadding = PaddingValues(horizontal = 20.dp),
    ) {
        Glyph(GlyphKind.Play, Modifier.size(14.dp), color = ConsoleColor.onBrass)
        Spacer(Modifier.width(12.dp))
        Text(
            text = "调整完成",
            style = PicoTheme.typography.titleLarge.copy(fontWeight = FontWeight.SemiBold, letterSpacing = 0.5.sp),
            color = ConsoleColor.onBrass,
        )
    }
    Spacer(Modifier.height(8.dp))
    ExitButton(onExit, Modifier.fillMaxWidth().height(44.dp))
    Spacer(Modifier.height(6.dp))
    FootHint("完成后回到游戏面板,开始时设置锁定", hud.trackingOk)
}

/** 调整模式里的设置页:和自由演奏的设置页同一套控件(音高标尺 / 虚拟环境 / 减少特效 / 线性度 / 明亮度)。 */
@Composable
private fun ColumnScope.AdjustSettingsPage(onBack: () -> Unit) {
    Row(
        modifier = Modifier.fillMaxWidth().height(56.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        ClickableSurface(
            onClick = onBack,
            modifier = Modifier.width(96.dp).height(56.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxSize().padding(horizontal = 16.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Glyph(GlyphKind.ChevronLeft, Modifier.size(13.dp), color = ConsoleColor.brass)
                Spacer(Modifier.width(8.dp))
                Text(
                    text = "返回",
                    style = PicoTheme.typography.titleSmall.copy(fontWeight = FontWeight.SemiBold),
                    color = ConsoleColor.ivory,
                    maxLines = 1,
                )
            }
        }
        Spacer(Modifier.width(14.dp))
        Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.Center) {
            Eyebrow("ADJUST SETTINGS")
            Spacer(Modifier.height(3.dp))
            Text("设置", style = consoleTitleStyle(), color = ConsoleColor.ivory, maxLines = 1)
        }
    }

    Spacer(Modifier.height(10.dp))
    SwitchRow(
        title = "音高标尺",
        description = "右手连线上标出每个标准音的位置,按音级配色",
        checked = ThereminSession.pitchRuler.value,
    ) {
        ThereminSession.pitchRuler.value = it
        PlayPlacement.saveSession()
    }
    SwitchRow(
        title = "减少震动 / 闪光",
        description = "怕晕或怕闪时用:跑道抖动、闪光和粒子减半",
        checked = ThereminSession.reduceJuice.value,
    ) { ThereminSession.reduceJuice.value = it }
    // 只切剧院/真实房间(见 TheaterScene.setVisible),琴、跑道和面板始终清晰
    SwitchRow(
        title = "虚拟环境",
        description = "开 = 剧院场景,关 = 真实房间;琴和跑道始终可见",
        checked = ThereminSession.virtualEnvironment.value,
    ) { ThereminSession.virtualEnvironment.value = it }

    Spacer(Modifier.height(8.dp))
    Row(
        modifier = Modifier.fillMaxWidth().height(16.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text("音域", style = consoleSectionStyle(), color = ConsoleColor.ivory)
        Spacer(Modifier.weight(1f))
        Text("两个音至少隔一个八度", style = consoleCaptionStyle(), color = ConsoleColor.muted)
    }
    Spacer(Modifier.height(4.dp))
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        // 音域以前只能回共享控制台改:Stage 里共享窗口已经被最小化,那条路根本够不着,
        // 而音域放不下曲子会让「开始」直接变灰。在调整模式里补上这两个下拉,现场就能放宽。
        NoteField(
            label = "最低音",
            midi = ThereminSession.lowMidi.value,
            options = PitchRange.MIN_LOW_MIDI..PitchRange.MAX_LOW_MIDI,
            modifier = Modifier.weight(1f),
            height = 44.dp,
        ) { value ->
            val (low, high) = PitchRange.clampLow(value, ThereminSession.highMidi.value)
            ThereminSession.lowMidi.value = low
            ThereminSession.highMidi.value = high
            PlayPlacement.saveSession()
        }
        NoteField(
            label = "最高音",
            midi = ThereminSession.highMidi.value,
            options = PitchRange.MIN_HIGH_MIDI..PitchRange.MAX_HIGH_MIDI,
            modifier = Modifier.weight(1f),
            height = 44.dp,
        ) { value ->
            val (low, high) = PitchRange.clampHigh(ThereminSession.lowMidi.value, value)
            ThereminSession.lowMidi.value = low
            ThereminSession.highMidi.value = high
            PlayPlacement.saveSession()
        }
    }
    Spacer(Modifier.height(4.dp))
    // 吸附会直接影响真实演奏的判定(音分恒为 0),所以在游戏里也要能看见、能改
    SwitchRow(
        title = "吸附到标准音",
        description = "真实演奏时音分恒为 0,判定会明显变容易",
        checked = ThereminSession.pitchSnap.value,
    ) { ThereminSession.setPitchSnap(it) }

    Spacer(Modifier.weight(1f))

    Row(
        modifier = Modifier.fillMaxWidth().height(18.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text("调音", style = consoleSectionStyle(), color = ConsoleColor.ivory)
        Spacer(Modifier.weight(1f))
        Text("拖动即时生效", style = consoleCaptionStyle(), color = ConsoleColor.muted)
    }
    Spacer(Modifier.height(4.dp))
    SliderRow(
        label = "线性度",
        value = ThereminSession.softening.value,
        range = 0f..0.15f,
        valueText = String.format(Locale.US, "%.0f cm", ThereminSession.softening.value * 100f),
    ) { ThereminSession.softening.value = it }
    SliderRow(
        label = "明亮度",
        value = ThereminSession.brightness.value,
        range = 0f..3f,
        valueText = String.format(Locale.US, "%.1f", ThereminSession.brightness.value),
    ) { ThereminSession.brightness.value = it }

    Spacer(Modifier.height(6.dp))
    Text(
        text = "音高控制方式在演奏面板设置页改 · 退出调整后这些设置锁定",
        style = consoleCaptionStyle(),
        color = ConsoleColor.dim,
        maxLines = 1,
    )
}

/** 准备页的「调整模式」次级按钮:图标 + 主文字 + 副说明。 */
@Composable
private fun AdjustButton(onClick: () -> Unit, modifier: Modifier) {
    Button(
        onClick = onClick,
        modifier = modifier,
        size = ButtonDefaults.Max,
        shape = RoundedCornerShape(14.dp),
        colors = ButtonDefaults.buttonColors(
            containerColor = ConsoleColor.surface,
            contentColor = ConsoleColor.ivory,
        ),
        contentPadding = PaddingValues(horizontal = 14.dp),
    ) {
        Glyph(GlyphKind.Sliders, Modifier.size(14.dp), color = ConsoleColor.brass)
        Spacer(Modifier.width(8.dp))
        Column(verticalArrangement = Arrangement.Center) {
            Text(
                text = "调整模式",
                style = PicoTheme.typography.titleSmall.copy(fontWeight = FontWeight.SemiBold),
                color = ConsoleColor.ivory,
                maxLines = 1,
            )
            Text(
                text = "抓桌 · 加宽 · 设置",
                style = PicoTheme.typography.labelSmall.copy(letterSpacing = 0.1.sp, fontSize = 11.sp),
                color = ConsoleColor.muted,
                maxLines = 1,
            )
        }
    }
}

@Composable
private fun DifficultyButton(
    difficulty: GameDifficulty,
    selected: Boolean,
    modifier: Modifier,
    onClick: () -> Unit,
) {
    Button(
        onClick = onClick,
        modifier = modifier,
        size = ButtonDefaults.Max,
        shape = RoundedCornerShape(13.dp),
        colors = ButtonDefaults.buttonColors(
            containerColor = if (selected) ConsoleColor.brass else ConsoleColor.surface,
            contentColor = if (selected) ConsoleColor.onBrass else ConsoleColor.ivory,
        ),
        contentPadding = PaddingValues(horizontal = 6.dp),
    ) {
        Text(
            text = difficulty.label,
            style = PicoTheme.typography.titleSmall.copy(fontWeight = FontWeight.SemiBold),
            color = if (selected) ConsoleColor.onBrass else ConsoleColor.ivory,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

@Composable
private fun ExitButton(onClick: () -> Unit, modifier: Modifier) {
    // 危险动作二次确认:第一次按下把文案换成「再按一次结束」,2.6 秒内不按就回弹。
    // VR 里用手点 48dp 按钮容错本来就差,误触「结束游戏」会直接关掉 Stage、丢掉这一局回到共享空间,
    // 是全篇最贵的一次误触,不能单击就走。
    var armed by remember { mutableStateOf(false) }
    LaunchedEffect(armed) {
        if (armed) {
            delay(2600)
            armed = false
        }
    }
    Button(
        onClick = { if (armed) onClick() else armed = true },
        modifier = modifier,
        size = ButtonDefaults.Max,
        shape = RoundedCornerShape(14.dp),
        colors = ButtonDefaults.buttonColors(
            containerColor = if (armed) ConsoleColor.danger.copy(alpha = 0.9f) else ConsoleColor.dangerSurface,
            contentColor = if (armed) ConsoleColor.onBrass else ConsoleColor.danger,
        ),
        contentPadding = PaddingValues(horizontal = 16.dp),
    ) {
        Glyph(
            GlyphKind.Power,
            Modifier.size(14.dp),
            color = if (armed) ConsoleColor.onBrass else ConsoleColor.danger,
        )
        Spacer(Modifier.width(10.dp))
        Text(
            text = if (armed) "再按一次结束" else "结束游戏",
            style = PicoTheme.typography.titleMedium.copy(fontWeight = FontWeight.SemiBold),
            color = if (armed) ConsoleColor.onBrass else ConsoleColor.danger,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

/**
 * 底部一行小字提示。
 *
 * [ok] 是手部追踪的健康状态:以前这盏灯永远呼吸绿,追踪断了游戏还在持续判失误,
 * 玩家唯一能看到的却是"一切正常"。异常时灯变红、不呼吸。
 */
@Composable
private fun FootHint(text: String, ok: Boolean = true) {
    Row(
        modifier = Modifier.fillMaxWidth().heightIn(min = 14.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Lamp(on = ok, diameter = 6.dp, color = if (ok) ConsoleColor.lamp else ConsoleColor.danger)
        Spacer(Modifier.width(7.dp))
        Text(
            text = text,
            style = PicoTheme.typography.labelSmall.copy(letterSpacing = 0.2.sp, fontSize = 12.sp),
            color = ConsoleColor.muted,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

/** 音量面高度:当前抬起的高度 + 这个音要够到的目标高度(竖线)。 */
@Composable
private fun VolumeMeter(current: Float, target: Float?, modifier: Modifier) {
    Canvas(modifier) {
        val radius = CornerRadius(size.height / 2f)
        drawRoundRect(Color.White.copy(alpha = 0.08f), size = size, cornerRadius = radius)
        val filled = size.width * current.coerceIn(0f, 1f)
        if (filled > 1f) {
            drawRoundRect(
                brush = Brush.horizontalGradient(
                    listOf(ConsoleColor.lamp.copy(alpha = 0.55f), ConsoleColor.lamp),
                ),
                size = Size(filled, size.height),
                cornerRadius = radius,
            )
        }
        if (target != null) {
            val x = size.width * target.coerceIn(0f, 1f)
            drawLine(
                color = ConsoleColor.brassBright,
                start = Offset(x, -2f),
                end = Offset(x, size.height + 2f),
                strokeWidth = 2f,
            )
        }
    }
}

private fun volumeText(current: Float, target: Float?): String =
    if (target == null) {
        String.format(Locale.US, "%.0f%%", current * 100f)
    } else {
        String.format(Locale.US, "%.0f%% / %.0f%%", current * 100f, target * 100f)
    }

/** 进度条:黄铜到亮黄铜的渐变。 */
@Composable
private fun ProgressBar(progress: Float, modifier: Modifier) {
    Canvas(modifier) {
        val radius = CornerRadius(size.height / 2f)
        drawRoundRect(Color.White.copy(alpha = 0.08f), size = size, cornerRadius = radius)
        val filled = size.width * progress.coerceIn(0f, 1f)
        if (filled > 1f) {
            drawRoundRect(
                brush = Brush.horizontalGradient(listOf(ConsoleColor.brass, ConsoleColor.brassBright)),
                size = Size(filled, size.height),
                cornerRadius = radius,
            )
        }
    }
}

private fun noteName(midi: Int?): String = midi?.let { NoteNames.nameOf(it) } ?: "—"

private fun meanCentsText(cents: Float?): String =
    // 这是平均绝对偏差(每个音偏离目标多少音分),不是误差范围,所以不写 ±
    if (cents == null || cents.isNaN()) "—" else String.format(Locale.US, "%.0f¢", cents)

private fun directionText(cents: Float?, difficulty: GameDifficulty, targetMidi: Int?): String = when {
    // 两个音之间本来就没有目标,不要写成"等待手部信号"让玩家以为追踪坏了
    cents == null && targetMidi != null -> "等待手部信号"
    cents == null -> "两音之间 · 准备下一音"
    abs(cents) <= difficulty.perfectCents -> "音准很好"
    cents > 0f -> "偏高 · 远离天线"
    else -> "偏低 · 靠近天线"
}
