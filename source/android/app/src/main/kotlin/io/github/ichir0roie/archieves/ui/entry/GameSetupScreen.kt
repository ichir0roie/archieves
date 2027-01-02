package io.github.ichir0roie.archieves.ui.entry

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import io.github.ichir0roie.archieves.AppContainer
import io.github.ichir0roie.archieves.R
import io.github.ichir0roie.archieves.api.MatchDetail
import io.github.ichir0roie.archieves.api.match
import io.github.ichir0roie.archieves.core.score.InputMode
import io.github.ichir0roie.archieves.core.score.MatchStart
import io.github.ichir0roie.archieves.data.StartSetup
import io.github.ichir0roie.archieves.state.LoadFailure
import io.github.ichir0roie.archieves.state.Loadable
import io.github.ichir0roie.archieves.ui.Choices
import io.github.ichir0roie.archieves.ui.ConfirmDialog
import io.github.ichir0roie.archieves.ui.ErrorText
import io.github.ichir0roie.archieves.ui.Field
import io.github.ichir0roie.archieves.ui.LoadStatus
import io.github.ichir0roie.archieves.ui.LocalApp
import io.github.ichir0roie.archieves.ui.LocalNav
import io.github.ichir0roie.archieves.ui.Muted
import io.github.ichir0roie.archieves.ui.Page
import io.github.ichir0roie.archieves.ui.Panel
import io.github.ichir0roie.archieves.ui.Route
import io.github.ichir0roie.archieves.ui.ScreenModel
import io.github.ichir0roie.archieves.ui.SectionTitle
import io.github.ichir0roie.archieves.ui.formatDate
import io.github.ichir0roie.archieves.ui.formatDateTime
import io.github.ichir0roie.archieves.ui.parseInstant
import io.github.ichir0roie.archieves.ui.photo.NockColorRegistration
import kotlinx.coroutines.flow.MutableStateFlow
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.DateTimeParseException

/** 参加する試合を読む */
class GameSetupModel(
    app: AppContainer,
    private val matchId: String?,
) : ScreenModel(app) {
    val match = MutableStateFlow(Loadable<MatchDetail>())

    init {
        load()
    }

    fun load() {
        // 無い試合(消された・コードの打ち違い)は画面で知らせるので、エラーの集積に送らない
        if (matchId != null) match.load("参加する試合を読めなかった", setOf(404)) { app.api.match(matchId) }
    }
}

/** あとから入力の日付(yyyy-MM-dd)として使えるか。無い日と、今日より後の日は弾く */
internal fun isBackfillDate(
    value: String?,
    today: String,
): Boolean =
    value != null &&
        try {
            LocalDate.parse(value).toString() == value && value <= today
        } catch (_: DateTimeParseException) {
            false
        }

/** 試合のタイトル。付けていなければ「試合 <コード>」 */
@Composable
fun matchTitle(
    id: String,
    title: String?,
): String = title ?: stringResource(R.string.match_badge, id)

/** 試合のゲームの日付(yyyy-MM-dd)。試合の日時の、手元の時間帯での日付にそろえる */
private fun matchRecordedAt(match: MatchDetail): String? =
    parseInstant(match.heldAt)?.atZone(ZoneId.systemDefault())?.toLocalDate()?.toString()

/**
 * 新しいゲームを始める前の設定。前に始めたときの設定から始める。
 * 試合の画面から来たときは、その試合のゲームを始める(数は試合のもの)。
 * スコアの一覧から日付を決めて来たときは、あとから入力にする
 */
@Composable
fun GameSetupScreen(route: Route.GameSetup) {
    val app = LocalApp.current
    val nav = LocalNav.current
    val state by app.drafts.state.collectAsStateWithLifecycle()
    // 端末から前の設定を読み終えるまで待つ(読む前の既定の値で欄を作ると、あとから差し替わらない)
    if (!state.loaded) return

    val model = viewModel { GameSetupModel(app, route.matchId) }
    val loadedMatch by model.match.collectAsStateWithLifecycle()
    val match = loadedMatch.value
    // 試合のゲームの日付は試合の日にするので、試合に参加するときは使わない
    val backfillDate = route.backfillDate?.takeIf { route.matchId == null && isBackfillDate(it, app.clock().date) }

    val form = rememberSetupForm(state.setup.round)
    var inputMode by rememberSaveable { mutableStateOf(state.setup.inputMode) }
    var confirming by rememberSaveable { mutableStateOf(false) }
    var registering by rememberSaveable { mutableStateOf(false) }
    // 試合の数を欄に当てる
    LaunchedEffect(match?.id) {
        if (match != null) form.setSizes(match.endSize, match.roundSize, match.gameSize)
    }

    // 読めない欄があれば null。開始もここで止める
    val setup = form.parse()
    // 写真モードは、写真の矢から自分の矢を見分けるノックの色が要る。登録するまで始めさせない
    val needsNockColor = inputMode == InputMode.PHOTO && setup != null && setup.nockColor == null
    // 試合に参加するなら、試合を読めるまで始めさせない
    val canStart = setup != null && !needsNockColor && (route.matchId == null || match != null)

    fun start() {
        if (setup == null || !canStart) return
        val joined =
            match?.let {
                MatchStart(it.id, matchRecordedAt(it) ?: app.clock().date)
            }
        val sized = if (match == null) setup else setup.copy(endSize = match.endSize, roundSize = match.roundSize, gameSize = match.gameSize)
        app.drafts.start(StartSetup(sized, inputMode), backfillDate, joined)
        // 戻るで設定に戻さない(始めたゲームは、ホームの知らせから続ける・捨てる)
        nav.replace(Route.ScoreEntry)
    }

    Page(
        title =
            if (route.matchId != null) {
                stringResource(R.string.match_setup_title, matchTitle(route.matchId, match?.title))
            } else {
                stringResource(R.string.setup_title)
            },
        // 欄が長いので、開始はどこまで送っても押せるよう画面の下に留める
        bottomBar = {
            Button(
                onClick = {
                    // 入力の途中のゲームの、送っていない記録は端末にしか無い。始めると捨てるので確かめる
                    if (state.draft?.dirty == true) confirming = true else start()
                },
                enabled = canStart,
                modifier = Modifier.navigationBarsPadding().fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp),
            ) {
                Text(stringResource(if (route.matchId != null) R.string.match_setup_start else R.string.setup_start))
            }
        },
    ) { padding ->
        Column(
            modifier = Modifier.padding(padding).verticalScroll(rememberScrollState()).padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            val inputModeField: @Composable () -> Unit = {
                InputModeField(
                    inputMode = inputMode,
                    onChange = { inputMode = it },
                    needsNockColor = needsNockColor,
                )
            }
            if (route.matchId != null) {
                SectionTitle(stringResource(R.string.match_setup_match_section))
                when {
                    match != null -> MatchPanel(match)
                    loadedMatch.failure == LoadFailure.UNAVAILABLE -> ErrorText(stringResource(R.string.match_setup_not_found))
                    else -> LoadStatus(loadedMatch, model::load)
                }
                if (match != null) {
                    Panel {
                        SectionTitle(stringResource(R.string.match_setup_sizes_section))
                        GameSetupFields(
                            form = form,
                            sizesFixed = true,
                            part = SetupPart.SIZES,
                        )
                    }
                }
                SectionTitle(stringResource(R.string.match_setup_gear_section))
                Panel {
                    Muted(stringResource(R.string.match_shared_note))
                    GameSetupFields(
                        form = form,
                        part = SetupPart.GEAR,
                        onRegisterNockColor = { registering = true },
                    )
                    inputModeField()
                }
            } else {
                if (backfillDate != null) {
                    Panel {
                        Text(
                            text = stringResource(R.string.setup_backfill, formatDate(backfillDate)),
                            fontWeight = FontWeight.Bold,
                        )
                        Muted(stringResource(R.string.setup_backfill_hint))
                    }
                }
                GameSetupFields(
                    form = form,
                    onRegisterNockColor = { registering = true },
                )
                inputModeField()
            }
        }
    }

    if (confirming) {
        ConfirmDialog(
            message = stringResource(R.string.setup_discard_unsaved),
            confirmLabel = stringResource(R.string.setup_discard_unsaved_confirm),
            onConfirm = {
                confirming = false
                start()
            },
            onDismiss = { confirming = false },
        )
    }
    if (registering) {
        NockColorRegistration(
            onClose = { registering = false },
            onSave = {
                form.nockColor = it
                registering = false
            },
        )
    }
}

/** 入れ方(的・数字だけ・写真)。前回の選び方を覚えておき、普段は触らずに始められるようにする */
@Composable
private fun InputModeField(
    inputMode: InputMode,
    onChange: (InputMode) -> Unit,
    needsNockColor: Boolean,
) {
    val hint =
        when (inputMode) {
            InputMode.TARGET -> R.string.setup_mode_target_hint
            InputMode.NUMBER_PAD -> R.string.setup_mode_numbers_hint
            InputMode.PHOTO -> R.string.setup_mode_photo_hint
        }
    Field(
        label = stringResource(R.string.setup_input_mode),
        hint = stringResource(hint) + "\n" + stringResource(R.string.setup_input_mode_note),
    ) {
        Choices(
            options =
                listOf(
                    InputMode.TARGET to stringResource(R.string.setup_mode_target),
                    InputMode.NUMBER_PAD to stringResource(R.string.setup_mode_numbers),
                    InputMode.PHOTO to stringResource(R.string.setup_mode_photo),
                ),
            selected = inputMode,
            onSelect = onChange,
        )
        if (needsNockColor) ErrorText(stringResource(R.string.setup_photo_needs_nock_color))
    }
}

/** 参加する試合の名前・日時・数 */
@Composable
private fun MatchPanel(match: MatchDetail) {
    Panel {
        Text(
            text = matchTitle(match.id, match.title),
            style = MaterialTheme.typography.titleMedium,
            fontWeight = FontWeight.Bold,
        )
        // タイトルのある試合は、どの試合かを確かめられるように、コードも出す
        if (match.title != null) Muted(stringResource(R.string.match_badge, match.id))
        Muted(formatDateTime(match.heldAt))
        Muted(
            pluralStringResource(
                R.plurals.setup_summary,
                match.endSize * match.roundSize * match.gameSize,
                match.endSize * match.roundSize * match.gameSize,
                match.endSize,
                match.roundSize,
                match.gameSize,
            ),
        )
    }
}
