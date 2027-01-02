package io.github.ichir0roie.archieves.ui.match

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.input.rememberTextFieldState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.LifecycleResumeEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.compose.viewModel
import io.github.ichir0roie.archieves.AppContainer
import io.github.ichir0roie.archieves.R
import io.github.ichir0roie.archieves.api.MatchDetail
import io.github.ichir0roie.archieves.api.MatchEntry
import io.github.ichir0roie.archieves.api.MatchStatistics
import io.github.ichir0roie.archieves.api.deleteMatch
import io.github.ichir0roie.archieves.api.match
import io.github.ichir0roie.archieves.api.updateMatch
import io.github.ichir0roie.archieves.state.Attempt
import io.github.ichir0roie.archieves.state.LoadFailure
import io.github.ichir0roie.archieves.state.Loadable
import io.github.ichir0roie.archieves.state.SessionState
import io.github.ichir0roie.archieves.ui.ConfirmDialog
import io.github.ichir0roie.archieves.ui.DraftCard
import io.github.ichir0roie.archieves.ui.ErrorText
import io.github.ichir0roie.archieves.ui.LoadStatus
import io.github.ichir0roie.archieves.ui.LocalApp
import io.github.ichir0roie.archieves.ui.LocalNav
import io.github.ichir0roie.archieves.ui.Muted
import io.github.ichir0roie.archieves.ui.Page
import io.github.ichir0roie.archieves.ui.Panel
import io.github.ichir0roie.archieves.ui.Route
import io.github.ichir0roie.archieves.ui.ScreenModel
import io.github.ichir0roie.archieves.ui.SectionTitle
import io.github.ichir0roie.archieves.ui.entry.bowLabel
import io.github.ichir0roie.archieves.ui.entry.matchTitle
import io.github.ichir0roie.archieves.ui.formatDateTime
import io.github.ichir0roie.archieves.ui.message
import io.github.ichir0roie.archieves.ui.oneDecimal
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlin.math.floor

/**
 * 作った人がタイトル・内容を直す窓の状態。
 *
 * @property failure 送れなかった。窓は開いたままにして知らせる
 */
data class MatchInfoEdit(
    val saving: Boolean = false,
    val failure: LoadFailure? = null,
)

class MatchModel(
    app: AppContainer,
    private val matchId: String,
) : ScreenModel(app) {
    val match = MutableStateFlow(Loadable<MatchDetail>())

    /** 直す窓を開いている間だけ入る */
    val editing = MutableStateFlow<MatchInfoEdit?>(null)
    val deleting = MutableStateFlow(false)
    val deleteFailure = MutableStateFlow<LoadFailure?>(null)

    /** 消せた。画面はこれを見て一覧へ移る */
    val deleted = MutableStateFlow(false)
    private var job: Job? = null

    fun reload() {
        job?.cancel()
        match.update { it.copy(loading = true, failure = null) }
        job =
            viewModelScope.launch {
                // 無い試合(消された・コードの打ち違い)は画面で知らせるので、エラーの集積に送らない
                when (val result = app.calls.attempt("試合を読めなかった", setOf(404)) { app.api.match(matchId) }) {
                    is Attempt.Done -> match.value = Loadable(result.value)
                    is Attempt.Failed ->
                        match.update {
                            // 見ている間に消された試合は、前に読んだ中身を出したままにしない
                            if (result.failure == LoadFailure.UNAVAILABLE) {
                                Loadable(failure = result.failure)
                            } else {
                                it.copy(loading = false, failure = result.failure)
                            }
                        }
                }
            }
    }

    fun openEdit() {
        editing.value = MatchInfoEdit()
    }

    fun closeEdit() {
        if (editing.value?.saving != true) editing.value = null
    }

    fun saveInfo(
        title: String,
        description: String,
    ) {
        if (editing.value?.saving != false) return
        editing.value = MatchInfoEdit(saving = true)
        viewModelScope.launch {
            when (val result = app.calls.attempt("試合を直せなかった") { app.api.updateMatch(matchId, title.trim(), description.trim()) }) {
                is Attempt.Done -> {
                    val updated = result.value
                    match.update { it.copy(value = it.value?.copy(title = updated.title, description = updated.description)) }
                    editing.value = null
                }
                is Attempt.Failed -> editing.value = MatchInfoEdit(failure = result.failure)
            }
        }
    }

    fun delete() {
        if (deleting.value) return
        deleting.value = true
        deleteFailure.value = null
        viewModelScope.launch {
            when (val result = app.calls.attempt("試合を消せなかった") { app.api.deleteMatch(matchId) }) {
                is Attempt.Done -> {
                    // 参加した人のゲームが試合から外れる(スコアの画面の、試合へのリンクが消える)
                    app.notifyGamesChanged()
                    deleted.value = true
                }
                is Attempt.Failed -> {
                    deleteFailure.value = result.failure
                    deleting.value = false
                }
            }
        }
    }
}

/**
 * 一つの試合の画面。概要・参加・QR と、結果(順位と集計)を出す。
 * 共有の URL・QR はここを指す。作った人には右上のメニューから編集・削除を出す
 */
@Composable
fun MatchScreen(matchId: String) {
    val app = LocalApp.current
    val nav = LocalNav.current
    val model = viewModel(key = "match-$matchId") { MatchModel(app, matchId) }
    val loadable by model.match.collectAsStateWithLifecycle()
    val editing by model.editing.collectAsStateWithLifecycle()
    val deleting by model.deleting.collectAsStateWithLifecycle()
    val deleteFailure by model.deleteFailure.collectAsStateWithLifecycle()
    val deleted by model.deleted.collectAsStateWithLifecycle()
    val session by app.session.state.collectAsStateWithLifecycle()
    val drafts by app.drafts.state.collectAsStateWithLifecycle()
    var sharing by rememberSaveable { mutableStateOf(false) }
    var confirmingDelete by rememberSaveable { mutableStateOf(false) }
    val match = loadable.value
    val myId = (session as? SessionState.SignedIn)?.me?.id
    // この試合の、入力の途中のゲーム。QR を見せに試合の画面へ戻っても、ここから続けられる
    val draft = drafts.draft?.takeIf { it.sheet.matchId == matchId }

    // 開いたとき・自分のゲームを終えて戻ったとき・裏から戻ったときに読む(ほかの人の記録が増えていく)
    LifecycleResumeEffect(model) {
        model.reload()
        onPauseOrDispose {}
    }
    LaunchedEffect(deleted) {
        if (deleted) nav.finishTo(Route.MatchList)
    }

    Page(
        title = match?.let { matchTitle(it.id, it.title) } ?: stringResource(R.string.entry_match_badge),
        actions = {
            if (match?.organizedByMe == true) {
                OrganizerMenu(
                    enabled = !deleting,
                    onEdit = model::openEdit,
                    onDelete = { confirmingDelete = true },
                )
            }
        },
    ) { padding ->
        PullToRefreshBox(
            // 初めの読み込みは LoadStatus が出す
            isRefreshing = loadable.loading && match != null,
            onRefresh = model::reload,
            modifier = Modifier.padding(padding),
        ) {
            LazyColumn(
                modifier = Modifier.fillMaxSize(),
                contentPadding = PaddingValues(16.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                if (loadable.failure == LoadFailure.UNAVAILABLE) {
                    item(key = "not-found") {
                        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            ErrorText(stringResource(R.string.match_setup_not_found))
                            OutlinedButton(
                                onClick = { nav.finishTo(Route.MatchList) },
                                modifier = Modifier.fillMaxWidth(),
                            ) { Text(stringResource(R.string.match_detail_to_list)) }
                        }
                    }
                } else if (match == null || loadable.failure != null) {
                    item(key = "status") { LoadStatus(loadable, onRetry = model::reload) }
                }
                deleteFailure?.let { failure ->
                    item(key = "delete-failed") {
                        ErrorText(
                            text = stringResource(if (failure == LoadFailure.OFFLINE) failure.message else R.string.match_delete_failed),
                            modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite },
                        )
                    }
                }
                if (match == null) return@LazyColumn
                item(key = "summary") {
                    MatchSummary(
                        match = match,
                        onOpenOrganizer = { nav.go(Route.Profile(it)) },
                    )
                }
                if (draft != null) {
                    item(key = "draft") { DraftCard(draft) }
                }
                item(key = "actions") {
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Button(
                            onClick = { nav.go(Route.GameSetup(matchId = match.id)) },
                            modifier = Modifier.fillMaxWidth(),
                        ) { Text(stringResource(R.string.match_detail_join)) }
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            OutlinedButton(
                                onClick = { sharing = true },
                                modifier = Modifier.weight(1f),
                            ) { Text(stringResource(R.string.match_share_open)) }
                            OutlinedButton(
                                onClick = { nav.go(Route.Ranking(matchId = match.id)) },
                                modifier = Modifier.weight(1f),
                            ) { Text(stringResource(R.string.match_result_ranking)) }
                        }
                    }
                }
                item(key = "result-title") { SectionTitle(stringResource(R.string.match_result_title)) }
                val entries = match.result.entries
                if (entries.isEmpty()) {
                    item(key = "result-empty") { Muted(stringResource(R.string.match_result_empty)) }
                    return@LazyColumn
                }
                item(key = "statistics") { StatisticsPanel(match.result.statistics) }
                items(entries, key = { "entry-${it.gameId}" }) { entry ->
                    val mine = myId != null && entry.user.id == myId
                    StandingRow(
                        entry = entry,
                        mine = mine,
                        clickLabel =
                            when {
                                mine -> stringResource(R.string.match_result_open_score)
                                entry.user.profileVisible -> stringResource(R.string.match_result_open_profile)
                                else -> null
                            },
                        onClick =
                            when {
                                mine -> ({ nav.go(Route.ScoreSheet(entry.gameId)) })
                                entry.user.profileVisible -> ({ nav.go(Route.Profile(entry.user.id)) })
                                else -> null
                            },
                    )
                }
                item(key = "tie-note") { Muted(stringResource(R.string.match_result_tie_note)) }
            }
        }
    }

    if (sharing && match != null) {
        MatchShareSheet(
            matchId = match.id,
            onDismiss = { sharing = false },
            title = match.title,
        )
    }
    if (confirmingDelete && match != null) {
        ConfirmDialog(
            title = stringResource(R.string.match_info_delete_title),
            message = stringResource(R.string.match_info_delete_confirm, matchTitle(match.id, match.title)),
            confirmLabel = stringResource(R.string.delete),
            onConfirm = {
                confirmingDelete = false
                model.delete()
            },
            onDismiss = { confirmingDelete = false },
        )
    }
    val edit = editing
    if (edit != null && match != null) {
        MatchInfoDialog(
            match = match,
            edit = edit,
            onDismiss = model::closeEdit,
            onSave = model::saveInfo,
        )
    }
}

/** 作った人だけに出す、右上のメニュー(編集・削除) */
@Composable
private fun OrganizerMenu(
    enabled: Boolean,
    onEdit: () -> Unit,
    onDelete: () -> Unit,
) {
    var open by remember { mutableStateOf(false) }
    IconButton(
        onClick = { open = true },
        enabled = enabled,
    ) {
        Icon(
            imageVector = Icons.Filled.MoreVert,
            contentDescription = stringResource(R.string.match_menu),
        )
    }
    DropdownMenu(
        expanded = open,
        onDismissRequest = { open = false },
    ) {
        DropdownMenuItem(
            text = { Text(stringResource(R.string.match_info_edit_title)) },
            onClick = {
                open = false
                onEdit()
            },
        )
        DropdownMenuItem(
            text = { Text(stringResource(R.string.match_info_delete_title)) },
            onClick = {
                open = false
                onDelete()
            },
        )
    }
}

/** 試合のコード・作った人・内容と、日時・揃える矢の数 */
@Composable
private fun MatchSummary(
    match: MatchDetail,
    onOpenOrganizer: (Int) -> Unit,
) {
    Panel {
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            // タイトルを付けた試合でも、共有・参加に使うコードは見せる
            Muted(
                text = stringResource(R.string.match_badge, match.id),
                modifier = Modifier.weight(1f),
            )
            Muted(matchGameCount(match.gameCount))
        }
        match.organizer?.let { organizer ->
            Row(
                horizontalArrangement = Arrangement.spacedBy(4.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Muted(stringResource(R.string.match_organizer))
                if (organizer.profileVisible) {
                    Text(
                        text = organizer.name,
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.primary,
                        modifier =
                            Modifier.clickable(
                                onClickLabel = stringResource(R.string.match_result_open_profile),
                                role = Role.Button,
                            ) { onOpenOrganizer(organizer.id) },
                    )
                } else {
                    Text(
                        text = organizer.name,
                        style = MaterialTheme.typography.bodyMedium,
                    )
                }
            }
        }
        match.description?.let { Text(it) }
        LabeledValue(stringResource(R.string.match_held_at), formatDateTime(match.heldAt))
        LabeledValue(stringResource(R.string.match_arrows), matchArrowSummary(match.endSize, match.roundSize, match.gameSize))
    }
}

@Composable
private fun LabeledValue(
    label: String,
    value: String,
) {
    Column(Modifier.semantics(mergeDescendants = true) {}) {
        Muted(label)
        Text(value)
    }
}

/** 整数ならそのまま、小数なら一桁で出す。無ければ「-」 */
@Composable
private fun formatStatistic(value: Double?): String =
    when {
        value == null -> stringResource(R.string.none)
        value == floor(value) -> value.toLong().toString()
        else -> oneDecimal(value)
    }

/** 合計点の集計(件数・平均・標準偏差・中央値・最高・最低) */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun StatisticsPanel(statistics: MatchStatistics) {
    val items =
        listOf(
            R.string.match_result_count to statistics.count.toString(),
            R.string.match_result_average to formatStatistic(statistics.average),
            R.string.match_result_standard_deviation to formatStatistic(statistics.standardDeviation),
            R.string.match_result_median to formatStatistic(statistics.median),
            R.string.match_result_max to formatStatistic(statistics.max?.toDouble()),
            R.string.match_result_min to formatStatistic(statistics.min?.toDouble()),
        )
    Panel {
        FlowRow(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
            maxItemsInEachRow = 3,
        ) {
            for ((label, value) in items) {
                Column(
                    modifier = Modifier.weight(1f).semantics(mergeDescendants = true) {},
                ) {
                    Muted(stringResource(label))
                    Text(
                        text = value,
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.Bold,
                    )
                }
            }
        }
    }
}

/**
 * 結果の一行(ゲームごと)。自分の行は色を変え、押すと自分のスコアへ行く。ほかの人の行は、
 * プロフィールを公開していればプロフィールへ行く
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun StandingRow(
    entry: MatchEntry,
    mine: Boolean,
    clickLabel: String?,
    onClick: (() -> Unit)?,
) {
    val colors =
        CardDefaults.cardColors(
            containerColor = if (mine) MaterialTheme.colorScheme.secondaryContainer else MaterialTheme.colorScheme.surface,
            contentColor = if (mine) MaterialTheme.colorScheme.onSecondaryContainer else MaterialTheme.colorScheme.onSurface,
        )
    val content: @Composable () -> Unit = {
        Row(
            modifier = Modifier.fillMaxWidth().semantics(mergeDescendants = true) {}.padding(horizontal = 16.dp, vertical = 12.dp),
            horizontalArrangement = Arrangement.spacedBy(12.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            val rank = stringResource(R.string.match_result_rank, entry.rank)
            Text(
                text = entry.rank.toString(),
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.Bold,
                textAlign = TextAlign.Center,
                modifier = Modifier.widthIn(min = 28.dp).semantics { contentDescription = rank },
            )
            Column(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(2.dp),
            ) {
                Text(
                    text = entry.user.name,
                    fontWeight = if (mine) FontWeight.Bold else FontWeight.Normal,
                )
                // 弓と距離は人ごとに違うので、だれの点かを読めるよう並べる
                Text(
                    text =
                        stringResource(
                            R.string.match_result_gear,
                            entry.bowType?.let { bowLabel(it) } ?: stringResource(R.string.none),
                            entry.distanceM,
                        ),
                    style = MaterialTheme.typography.bodySmall,
                )
                val counts =
                    listOf(
                        stringResource(R.string.match_result_ten, entry.tenCount),
                        stringResource(R.string.match_result_x, entry.xCount),
                        stringResource(R.string.match_result_miss, entry.missCount),
                        stringResource(R.string.match_result_deviation, oneDecimal(entry.deviationScore)),
                    )
                FlowRow(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    for (count in counts) {
                        Text(
                            text = count,
                            style = MaterialTheme.typography.bodySmall,
                        )
                    }
                }
            }
            val total = stringResource(R.string.match_result_total, entry.totalScore)
            Text(
                text = entry.totalScore.toString(),
                style = MaterialTheme.typography.titleLarge,
                fontWeight = FontWeight.Bold,
                modifier = Modifier.semantics { contentDescription = total },
            )
        }
    }
    if (onClick == null) {
        Card(
            modifier = Modifier.fillMaxWidth(),
            colors = colors,
        ) { content() }
    } else {
        Card(
            onClick = onClick,
            // 読み上げに、押すと何が開くかを足す(押したときの動きは Card のもの)
            modifier = Modifier.fillMaxWidth().semantics { onClick(label = clickLabel, action = null) },
            colors = colors,
        ) { content() }
    }
}

/** 作った人が試合のタイトル・内容を直す窓。送れなければ、開いたまま知らせる */
@Composable
private fun MatchInfoDialog(
    match: MatchDetail,
    edit: MatchInfoEdit,
    onDismiss: () -> Unit,
    onSave: (title: String, description: String) -> Unit,
) {
    val title = rememberTextFieldState(match.title.orEmpty())
    val description = rememberTextFieldState(match.description.orEmpty())
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.match_info_edit_title)) },
        text = {
            Column(
                modifier = Modifier.verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                edit.failure?.let {
                    ErrorText(
                        text = stringResource(if (it == LoadFailure.OFFLINE) it.message else R.string.match_save_failed),
                        modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite },
                    )
                }
                MatchInfoFields(
                    title = title,
                    description = description,
                    enabled = !edit.saving,
                )
            }
        },
        confirmButton = {
            TextButton(
                onClick = { onSave(title.text.toString(), description.text.toString()) },
                enabled = !edit.saving,
            ) { Text(stringResource(if (edit.saving) R.string.match_saving else R.string.save)) }
        },
        dismissButton = {
            TextButton(
                onClick = onDismiss,
                enabled = !edit.saving,
            ) { Text(stringResource(R.string.cancel)) }
        },
    )
}
