package io.github.ichir0roie.archieves.ui.entry

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.input.InputTransformation
import androidx.compose.foundation.text.input.TextFieldLineLimits
import androidx.compose.foundation.text.input.maxLengthTrim
import androidx.compose.foundation.text.input.rememberTextFieldState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Card
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.addPathNodes
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import io.github.ichir0roie.archieves.R
import io.github.ichir0roie.archieves.core.score.CommentTarget
import io.github.ichir0roie.archieves.core.score.MAX_COMMENT_LENGTH
import io.github.ichir0roie.archieves.core.score.PhotoPhase
import io.github.ichir0roie.archieves.core.score.ScoreDraft
import io.github.ichir0roie.archieves.core.score.scoreToLabel
import io.github.ichir0roie.archieves.core.vision.DISPLAY_MAX_PX
import io.github.ichir0roie.archieves.data.InputSettings
import io.github.ichir0roie.archieves.state.DraftState
import io.github.ichir0roie.archieves.state.Drafts
import io.github.ichir0roie.archieves.state.FinishResult
import io.github.ichir0roie.archieves.state.LoadFailure
import io.github.ichir0roie.archieves.ui.LocalApp
import io.github.ichir0roie.archieves.ui.LocalNav
import io.github.ichir0roie.archieves.ui.RingLine
import io.github.ichir0roie.archieves.ui.Route
import io.github.ichir0roie.archieves.ui.TextDialog
import io.github.ichir0roie.archieves.ui.formatDate
import io.github.ichir0roie.archieves.ui.match.MatchShareSheet
import io.github.ichir0roie.archieves.ui.photo.PhotoCaptureArea
import io.github.ichir0roie.archieves.ui.photo.PhotoCaptureBar
import io.github.ichir0roie.archieves.ui.photo.PhotoEntry
import io.github.ichir0roie.archieves.ui.photo.PhotoTargetOverlay
import io.github.ichir0roie.archieves.ui.photo.rememberEndPhotos
import io.github.ichir0roie.archieves.ui.photo.rememberPhotoEntry
import io.github.ichir0roie.archieves.ui.ringColors
import kotlinx.coroutines.launch

/**
 * 点数を入れる画面。入れた矢は操作のたびに端末に残るので、閉じても・アプリが落ちても続きから入れられる。
 * API には、終了を押したときに丸ごと送る
 */
@Composable
fun ScoreEntryScreen() {
    val app = LocalApp.current
    val nav = LocalNav.current
    val state by app.drafts.state.collectAsStateWithLifecycle()
    val settings by app.inputSettings.value.collectAsStateWithLifecycle()
    val scope = rememberCoroutineScope()
    // 保存済みのゲームの続きは、ほかの所で変わっていないかを確かめてから入れる
    LaunchedEffect(Unit) { app.drafts.resume() }
    val draft = state.draft
    if (draft == null) {
        // 捨てた・送り終えた・ほかの人に替わった。入力するものが無いので閉じる
        LaunchedEffect(state.loaded) { if (state.loaded && nav.current == Route.ScoreEntry) nav.back() }
        return
    }

    fun leaveAfter(result: FinishResult) {
        when (result) {
            // 試合のゲームは、ほかの人と比べられる試合の結果へ
            is FinishResult.Sent -> nav.finishTo(result.matchId?.let { Route.Match(it) } ?: Route.ScoreSheet(result.gameId))
            // 入力するものが無くなったので、上の LaunchedEffect が閉じる
            FinishResult.Discarded, FinishResult.Kept -> Unit
        }
    }

    ScoreEntryContent(
        draft = draft,
        state = state,
        settings = settings,
        actions = app.drafts,
        onClose = nav::back,
        onFinish = { scope.launch { leaveAfter(app.drafts.finish()) } },
        onSaveSettings = app.inputSettings::set,
    )
    state.conflict?.let { kind ->
        SheetConflictDialog(
            kind = kind,
            onChoose = { choice -> scope.launch { leaveAfter(app.drafts.resolveConflict(choice)) } },
            onClose = app.drafts::closeConflict,
        )
    }
}

/** 開いている窓 */
private enum class EntrySheet {
    INPUT_SETTINGS,
    GAME_SETTINGS,
}

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
private fun ScoreEntryContent(
    draft: ScoreDraft,
    state: DraftState,
    settings: InputSettings,
    actions: Drafts,
    onClose: () -> Unit,
    onFinish: () -> Unit,
    onSaveSettings: (InputSettings) -> Unit,
) {
    val busy = state.busy
    var sheet by rememberSaveable { mutableStateOf<EntrySheet?>(null) }
    // 写真モード: 撮った写真は端末で処理し、終了したあとに送る
    val photo = rememberPhotoEntry(draft, busy)
    // 写真モードでない編集では、保存した写真の補正した画像を敷くだけ(撮る・合わせる操作は出さない)
    val background =
        rememberEndPhotos(
            gameId = draft.sheet.id.takeIf { draft.photoPhase == null && draft.hasPhotos },
            maxPx = DISPLAY_MAX_PX,
        )
    Scaffold(
        topBar = {
            TopAppBar(
                title = {
                    Column {
                        Text(stringResource(R.string.entry_round_title, draft.round.number, draft.gameSize))
                        Text(
                            text = stringResource(R.string.score_sheet_round_setting, draft.round.distanceM, draft.round.targetType),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                },
                navigationIcon = {
                    IconButton(onClick = onClose) {
                        Icon(
                            imageVector = Icons.Filled.Close,
                            contentDescription = stringResource(R.string.close),
                        )
                    }
                },
                actions = {
                    IconButton(
                        onClick = { sheet = EntrySheet.GAME_SETTINGS },
                        // 試合のゲームは、ほかの人と同じ数(ラウンド・エンド・矢)で比べるので変えさせない
                        enabled = !busy && draft.sheet.matchId == null,
                    ) {
                        Icon(
                            imageVector = GameSettingsIcon,
                            contentDescription = stringResource(R.string.entry_game_settings),
                        )
                    }
                    IconButton(onClick = { sheet = EntrySheet.INPUT_SETTINGS }) {
                        Icon(
                            imageVector = Icons.Filled.Settings,
                            contentDescription = stringResource(R.string.entry_aim_settings),
                        )
                    }
                },
            )
        },
        bottomBar = { EntryActions(draft, busy, actions, onFinish, photo) },
    ) { padding ->
        Column(Modifier.padding(padding).fillMaxSize()) {
            Badges(draft)
            RoundTotalsBar(draft)
            EndSlots(
                draft = draft,
                enabled = !busy,
                onRemove = actions::removePointAt,
            )
            CommentBar(
                draft = draft,
                enabled = !busy,
                onSave = actions::saveComment,
            )
            when {
                state.checking -> Notice(stringResource(R.string.entry_checking))
                state.sendFailure != null -> Notice(stringResource(state.sendFailure.sendMessage), MaterialTheme.colorScheme.error)
                draft.isGameComplete -> Notice(stringResource(R.string.entry_game_complete))
            }
            photo?.let {
                PhotoCaptureBar(
                    photo = it,
                    draft = draft,
                    enabled = !busy,
                    onForwardEnd = actions::forwardEnd,
                )
            }
            Box(Modifier.weight(1f).fillMaxWidth()) {
                if (draft.numberPad) {
                    NumberPad(
                        enabled = !busy && !draft.isEndFull,
                        rightHanded = !settings.leftHanded,
                        onScore = { actions.addPoint(it, null, null) },
                        spread = settings.padSpreadPercent / 100f,
                    )
                } else if (photo?.needsCapture == true) {
                    PhotoCaptureArea(
                        photo = photo,
                        enabled = !busy,
                    )
                } else {
                    TargetInput(
                        points = draft.points,
                        rules = draft.rules,
                        isEndFull = draft.isEndFull,
                        locked = busy || photo?.processing == true,
                        aim =
                            AimSettings(
                                lensZoom = settings.lensZoom.toFloat(),
                                aimDivisor = settings.aimDivisor.toFloat(),
                                lensSizeRatio = settings.lensSizePercent / 100f,
                                alwaysShowSight = settings.alwaysShowSight,
                            ),
                        onAdd = actions::addPoint,
                        onMove = actions::movePoint,
                        onRemove = actions::removePointAt,
                        photo = if (photo != null) photo.targetPhoto else draft.end.id?.let { background(it) },
                    )
                    photo?.let {
                        PhotoTargetOverlay(
                            photo = it,
                            enabled = !busy,
                        )
                    }
                }
            }
        }
    }
    when (sheet) {
        EntrySheet.INPUT_SETTINGS ->
            InputSettingsSheet(
                settings = settings,
                numberPad = draft.numberPad,
                onClose = { sheet = null },
                onSave = {
                    onSaveSettings(it)
                    sheet = null
                },
            )
        EntrySheet.GAME_SETTINGS ->
            GameSettingsSheet(
                setup = draft.gameSetup,
                minSizes = draft.setupMinSizes,
                onClose = { sheet = null },
                onSave = {
                    actions.applySetup(it)
                    sheet = null
                },
            )
        null -> Unit
    }
    // 送っている間は、✕ や設定も押せないよう画面ごと覆う
    if (state.sending) {
        Dialog(
            onDismissRequest = {},
            properties = DialogProperties(dismissOnBackPress = false, dismissOnClickOutside = false),
        ) {
            Card {
                Row(
                    modifier = Modifier.padding(24.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(16.dp),
                ) {
                    CircularProgressIndicator()
                    Text(stringResource(R.string.entry_finishing))
                }
            }
        }
    }
}

/** あとから入力の日付・写真モードの段階・試合の印。どれも無ければ何も出さない */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun Badges(draft: ScoreDraft) {
    val matchId = draft.sheet.matchId
    // 射ちながら、となりの人に試合の QR・コードを見せられるようにする
    var sharing by rememberSaveable { mutableStateOf(false) }
    val badges =
        listOfNotNull(
            draft.backfillDate?.let { stringResource(R.string.entry_backfill, formatDate(it)) to null },
            when (draft.photoPhase) {
                PhotoPhase.RECORD -> stringResource(R.string.entry_photo_record_badge) to null
                PhotoPhase.REVIEW -> stringResource(R.string.entry_photo_review_badge) to null
                null -> null
            },
            matchId?.let { stringResource(R.string.entry_match_badge) to { sharing = true } },
        )
    if (badges.isEmpty()) return
    val openShare = stringResource(R.string.match_share_open)
    FlowRow(
        modifier = Modifier.padding(horizontal = 16.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        for ((badge, onClick) in badges) {
            Text(
                text = badge,
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.onSecondaryContainer,
                modifier =
                    Modifier
                        .clip(RoundedCornerShape(50))
                        .background(MaterialTheme.colorScheme.secondaryContainer)
                        .then(
                            if (onClick == null) {
                                Modifier
                            } else {
                                Modifier.clickable(
                                    onClickLabel = openShare,
                                    role = Role.Button,
                                    onClick = onClick,
                                )
                            },
                        ).padding(horizontal = 10.dp, vertical = 2.dp),
            )
        }
    }
    if (sharing && matchId != null) {
        MatchShareSheet(
            matchId = matchId,
            onDismiss = { sharing = false },
        )
    }
}

private val LoadFailure.sendMessage: Int
    get() =
        when (this) {
            LoadFailure.OFFLINE -> R.string.entry_send_offline
            LoadFailure.NOT_REGISTERED -> R.string.load_not_registered
            LoadFailure.REJECTED, LoadFailure.UNAVAILABLE, LoadFailure.SERVER -> R.string.entry_send_server
        }

@Composable
private fun Notice(
    text: String,
    color: Color = MaterialTheme.colorScheme.onSurfaceVariant,
) {
    Text(
        text = text,
        color = color,
        style = MaterialTheme.typography.bodySmall,
        modifier = Modifier.padding(horizontal = 16.dp, vertical = 4.dp),
    )
}

/** エンドごとの点数と、今のラウンドの合計点(右端)の一行 */
@Composable
private fun RoundTotalsBar(draft: ScoreDraft) {
    val scroll = rememberScrollState()
    // エンドが多いと横にはみ出すので、今のエンドが見える所まで送る
    LaunchedEffect(draft.roundIndex, draft.endIndex) {
        scroll.animateScrollTo(scroll.maxValue * draft.endIndex / (draft.endTotals.size - 1).coerceAtLeast(1))
    }
    Row(
        modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Row(
            modifier = Modifier.weight(1f).horizontalScroll(scroll),
            horizontalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            draft.endTotals.forEachIndexed { index, total ->
                val current = index == draft.endIndex
                Column(
                    modifier =
                        Modifier
                            .widthIn(min = 40.dp)
                            .clip(RoundedCornerShape(8.dp))
                            .background(if (current) MaterialTheme.colorScheme.primaryContainer else Color.Transparent)
                            .padding(horizontal = 6.dp, vertical = 2.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                ) {
                    Text(
                        text = (index + 1).toString(),
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    Text(
                        text = total?.toString() ?: stringResource(R.string.none),
                        fontWeight = if (current) FontWeight.Bold else FontWeight.Normal,
                    )
                }
            }
        }
        Column(horizontalAlignment = Alignment.End) {
            Text(
                text = stringResource(R.string.entry_round_total),
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Text(
                text = draft.roundTotal.toString(),
                style = MaterialTheme.typography.titleLarge,
                fontWeight = FontWeight.Bold,
            )
        }
    }
}

/**
 * 今のエンドの矢。1 エンドの矢の数だけ枠を並べ、入った矢の枠を押すとその矢を外せる。
 * 枠の数はエンドのあいだ変えない(エンドの途中で、下の的が指の下からずれないように)
 */
@Composable
private fun EndSlots(
    draft: ScoreDraft,
    enabled: Boolean,
    onRemove: (Int) -> Unit,
) {
    Row(
        modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp),
        horizontalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        repeat(maxOf(draft.endSize, draft.points.size)) { index ->
            val point = draft.points.getOrNull(index)
            val shape = CircleShape
            Box(
                modifier =
                    Modifier
                        // 枠は、矢の数が少なくても大きくしすぎない
                        .weight(1f, fill = false)
                        .widthIn(max = 48.dp)
                        .aspectRatio(1f)
                        .clip(shape)
                        .then(
                            if (point == null) {
                                Modifier.border(1.dp, MaterialTheme.colorScheme.outlineVariant, shape)
                            } else {
                                val description = stringResource(R.string.entry_remove_arrow, index + 1)
                                Modifier
                                    .background(ringColors(point.score).first)
                                    .border(1.dp, RingLine, shape)
                                    .clickable(enabled = enabled, role = Role.Button) { onRemove(index) }
                                    .semantics { contentDescription = description }
                            },
                        ),
                contentAlignment = Alignment.Center,
            ) {
                if (point != null) {
                    Text(
                        text = scoreToLabel(point.score),
                        color = ringColors(point.score).second,
                        fontWeight = FontWeight.Bold,
                    )
                }
            }
        }
    }
}

/** エンドのコメントと、ラウンドが満ちたときだけラウンドのコメント */
@Composable
private fun CommentBar(
    draft: ScoreDraft,
    enabled: Boolean,
    onSave: (CommentTarget, String) -> Unit,
) {
    var editing by rememberSaveable { mutableStateOf<CommentTarget?>(null) }
    val titles =
        mapOf(
            CommentTarget.END to stringResource(R.string.comment_end_title, draft.end.number),
            CommentTarget.ROUND to stringResource(R.string.score_sheet_round, draft.round.number),
        )
    val bodies = mapOf(CommentTarget.END to draft.end.comment, CommentTarget.ROUND to draft.round.comment)
    Column(Modifier.padding(horizontal = 8.dp)) {
        // ゲームのコメントは、スコアの画面で書く
        for (target in listOf(CommentTarget.END, CommentTarget.ROUND)) {
            if (target == CommentTarget.ROUND && !draft.isRoundFull && draft.round.comment == null) continue
            val title = titles.getValue(target)
            val body = bodies[target]
            TextButton(
                onClick = { editing = target },
                enabled = enabled,
                modifier = Modifier.fillMaxWidth().heightIn(min = 40.dp),
            ) {
                Text(
                    text = if (body == null) stringResource(R.string.comment_add, title) else "$title: $body",
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f),
                )
            }
        }
    }
    editing?.let { target ->
        TextDialog(
            title = stringResource(R.string.comment_dialog_title, titles.getValue(target)),
            label = stringResource(R.string.score_sheet_comment),
            initial = bodies[target].orEmpty(),
            maxLength = MAX_COMMENT_LENGTH,
            onDismiss = { editing = null },
            onSave = {
                onSave(target, it)
                editing = null
            },
        )
    }
}

/**
 * 終了 / 1矢戻る・進む / 1エンド戻る・進む の一行。途中の保存のボタンは置かない(記録は操作のたびに
 * 端末に残り、終了で送る)。戻る・進むは形と短い添え字を見せ、読み上げには元の文言を渡す
 */
@Composable
private fun EntryActions(
    draft: ScoreDraft,
    busy: Boolean,
    actions: Drafts,
    onFinish: () -> Unit,
    photo: PhotoEntry?,
) {
    val recording = draft.photoPhase == PhotoPhase.RECORD
    Row(
        modifier = Modifier.navigationBarsPadding().fillMaxWidth().padding(horizontal = 8.dp, vertical = 8.dp),
        horizontalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        Step(
            icon = FinishIcon,
            caption = stringResource(R.string.entry_finish),
            description = stringResource(R.string.entry_finish),
            enabled = !busy,
            // 最後のエンドまで埋まったら(撮影なら、最後のエンドの写真を推測し終えたら)、次に押すのは終了
            emphasis = if (draft.isGameComplete || photo?.isRecordComplete(draft) == true) MaterialTheme.colorScheme.tertiary else null,
            onClick = onFinish,
        )
        Step(
            icon = BackOneIcon,
            caption = stringResource(R.string.entry_point_caption),
            description = stringResource(R.string.entry_back_point),
            enabled = !busy && draft.canBackPoint,
            onClick = actions::backPoint,
        )
        Step(
            icon = ForwardOneIcon,
            caption = stringResource(R.string.entry_point_caption),
            description = stringResource(R.string.entry_forward_point),
            enabled = !busy && draft.canForwardPoint,
            onClick = actions::forwardPoint,
        )
        Step(
            icon = BackTwoIcon,
            caption = stringResource(R.string.entry_end_caption),
            description = stringResource(R.string.entry_back_end),
            enabled = !busy && draft.canBackEnd,
            onClick = actions::backEnd,
        )
        Step(
            icon = ForwardTwoIcon,
            caption = stringResource(R.string.entry_end_caption),
            description = stringResource(R.string.entry_forward_end),
            enabled = !busy && draft.canForwardEnd,
            // エンドが満ちたら、次に押すのは「1エンド進む」。撮影では、撮影のバーの「次のエンドを撮る」が進む操作の主になる
            emphasis = if (!recording && draft.isEndFull && !draft.isGameComplete) MaterialTheme.colorScheme.primary else null,
            onClick = actions::forwardEnd,
        )
    }
}

/** @param emphasis 次に押すボタンとして目立たせるときの地の色 */
@Composable
private fun RowScope.Step(
    icon: ImageVector,
    caption: String,
    description: String,
    enabled: Boolean,
    onClick: () -> Unit,
    emphasis: Color? = null,
) {
    val shape = RoundedCornerShape(12.dp)
    val ink =
        when (emphasis) {
            null -> MaterialTheme.colorScheme.onSurface
            MaterialTheme.colorScheme.primary -> MaterialTheme.colorScheme.onPrimary
            else -> MaterialTheme.colorScheme.onTertiary
        }
    Column(
        modifier =
            Modifier
                .weight(1f)
                .heightIn(min = 56.dp)
                .alpha(if (enabled) 1f else 0.4f)
                .clip(shape)
                .background(emphasis ?: MaterialTheme.colorScheme.surfaceVariant)
                .clickable(enabled = enabled, role = Role.Button, onClickLabel = description, onClick = onClick)
                .semantics(mergeDescendants = true) { contentDescription = description }
                .padding(vertical = 6.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center,
    ) {
        CompositionLocalProvider(LocalContentColor provides ink) {
            Icon(
                imageVector = icon,
                contentDescription = null,
                modifier = Modifier.size(20.dp),
            )
            Text(
                text = caption,
                style = MaterialTheme.typography.labelSmall,
            )
        }
    }
}

// ◀ / ▶(矢)と ◀◀ / ▶▶(エンド)、終了の旗。文字の ▶ は端末によって絵文字で出るので、形で描く
private fun stepIcon(vararg paths: String): ImageVector =
    ImageVector
        .Builder(defaultWidth = 24.dp, defaultHeight = 24.dp, viewportWidth = 24f, viewportHeight = 24f)
        .apply { paths.forEach { addPath(pathData = addPathNodes(it), fill = SolidColor(Color.Black)) } }
        .build()

private val BackOneIcon = stepIcon("M17 4l-10 8 10 8z")
private val ForwardOneIcon = stepIcon("M7 4l10 8-10 8z")
private val BackTwoIcon = stepIcon("M22 4l-9 8 9 8z", "M12 4l-9 8 9 8z")
private val ForwardTwoIcon = stepIcon("M2 4l9 8-9 8z", "M12 4l9 8-9 8z")
private val FinishIcon = stepIcon("M4 3h2v18h-2z", "M5 4h13l-3 4.5 3 4.5H5z")

// ゲームの設定の印(的)。外の輪・中の輪・中心
private val GameSettingsIcon =
    stepIcon(
        "M12 2a10 10 0 1 0 0 20 10 10 0 0 0 0-20zm0 2a8 8 0 1 1 0 16 8 8 0 0 1 0-16z",
        "M12 6a6 6 0 1 0 0 12 6 6 0 0 0 0-12zm0 2a4 4 0 1 1 0 8 4 4 0 0 1 0-8z",
        "M12 10.5a1.5 1.5 0 1 0 0 3 1.5 1.5 0 0 0 0-3z",
    )
