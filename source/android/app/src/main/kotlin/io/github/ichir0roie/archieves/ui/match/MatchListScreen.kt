package io.github.ichir0roie.archieves.ui.match

import android.content.Context
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.text.input.TextFieldLineLimits
import androidx.compose.foundation.text.input.rememberTextFieldState
import androidx.compose.material3.Button
import androidx.compose.material3.ExtendedFloatingActionButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.LifecycleResumeEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.compose.viewModel
import io.github.ichir0roie.archieves.AppContainer
import io.github.ichir0roie.archieves.R
import io.github.ichir0roie.archieves.api.MatchRead
import io.github.ichir0roie.archieves.api.myMatches
import io.github.ichir0roie.archieves.state.Loadable
import io.github.ichir0roie.archieves.ui.ErrorText
import io.github.ichir0roie.archieves.ui.LoadMoreButton
import io.github.ichir0roie.archieves.ui.LoadStatus
import io.github.ichir0roie.archieves.ui.LocalApp
import io.github.ichir0roie.archieves.ui.LocalNav
import io.github.ichir0roie.archieves.ui.Muted
import io.github.ichir0roie.archieves.ui.Page
import io.github.ichir0roie.archieves.ui.PagedLoader
import io.github.ichir0roie.archieves.ui.Panel
import io.github.ichir0roie.archieves.ui.Route
import io.github.ichir0roie.archieves.ui.ScreenModel
import io.github.ichir0roie.archieves.ui.entry.matchTitle
import io.github.ichir0roie.archieves.ui.formatDateTime
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.launch

/** QR を読んだあとの知らせ */
enum class ScanNotice(
    val message: Int,
) {
    NOT_MATCH(R.string.match_scan_not_match),
    UNAVAILABLE(R.string.match_scan_unavailable),
}

/** 自分が作った試合と、参加した試合の一覧。QR の読み取りもここで待つ(向きを変えても、読んだ結果を落とさない) */
class MatchListModel(
    app: AppContainer,
) : ScreenModel(app) {
    val matches =
        PagedLoader(
            scope = viewModelScope,
            calls = app.calls,
            what = "試合の一覧を読めなかった",
            idOf = MatchRead::id,
        ) { skip, limit -> app.api.myMatches(skip, limit) }

    val scanning = MutableStateFlow(false)
    val notice = MutableStateFlow<ScanNotice?>(null)

    /** QR から読めた試合。画面はこれを見て参加の設定へ移り、移ったら consumeScanned で消す */
    val scannedMatchId = MutableStateFlow<String?>(null)

    /** @param context アプリのもの。読み取りの画面は別のタスクで開くので、画面(Activity)を掴まない */
    fun scan(
        scanner: MatchScanner,
        context: Context,
    ) {
        if (scanning.value) return
        scanning.value = true
        notice.value = null
        viewModelScope.launch {
            when (val result = scanner.scan(context)) {
                is ScanResult.Read -> {
                    val matchId = matchIdFromQr(result.text)
                    if (matchId != null) scannedMatchId.value = matchId else notice.value = ScanNotice.NOT_MATCH
                }
                ScanResult.Cancelled -> Unit
                ScanResult.Unavailable -> notice.value = ScanNotice.UNAVAILABLE
            }
            scanning.value = false
        }
    }

    fun consumeScanned() {
        scannedMatchId.value = null
    }
}

/**
 * 試合の入口。QR・コードで試合を探す、試合を作る、自分が作った・参加した試合を開く
 */
@Composable
fun MatchListScreen() {
    val app = LocalApp.current
    val nav = LocalNav.current
    val context = LocalContext.current
    val scanner = LocalMatchScanner.current
    val model = viewModel { MatchListModel(app) }
    val paged by model.matches.state.collectAsStateWithLifecycle()
    val scanning by model.scanning.collectAsStateWithLifecycle()
    val notice by model.notice.collectAsStateWithLifecycle()
    val scannedMatchId by model.scannedMatchId.collectAsStateWithLifecycle()
    val matches = paged.items

    // 開いたとき・ほかの画面や裏から戻ったときに読む(ほかの人の記録でゲームの数が増えていく)
    LifecycleResumeEffect(model) {
        model.matches.reload()
        onPauseOrDispose {}
    }
    // アプリの中で読むのは参加するときなので、試合の画面を飛ばして参加の設定へ行く
    LaunchedEffect(scannedMatchId) {
        scannedMatchId?.let {
            model.consumeScanned()
            nav.go(Route.GameSetup(matchId = it))
        }
    }

    Page(
        title = stringResource(R.string.match_list_title),
        floatingActionButton = {
            ExtendedFloatingActionButton(onClick = { nav.go(Route.MatchNew) }) { Text(stringResource(R.string.match_create_title)) }
        },
    ) { padding ->
        PullToRefreshBox(
            // 初めの読み込みは LoadStatus が出す
            isRefreshing = paged.loading && matches != null,
            onRefresh = model.matches::reload,
            modifier = Modifier.padding(padding),
        ) {
            LazyColumn(
                modifier = Modifier.fillMaxSize(),
                // 最後の行が、右下のボタンに隠れないようにする
                contentPadding = PaddingValues(start = 16.dp, top = 16.dp, end = 16.dp, bottom = 96.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                item(key = "find") {
                    FindPanel(
                        notice = notice,
                        scanEnabled = !scanning,
                        onScan = { model.scan(scanner, context.applicationContext) },
                        onOpen = { nav.go(Route.Match(it)) },
                    )
                }
                if (matches == null || paged.failure != null) {
                    item(key = "status") {
                        LoadStatus(
                            loadable = Loadable(matches, paged.loading && matches == null, paged.failure),
                            onRetry = model.matches::reload,
                        )
                    }
                }
                if (matches != null && matches.isEmpty() && !paged.hasMore && paged.failure == null) {
                    item(key = "empty") { Muted(stringResource(R.string.match_list_empty)) }
                }
                items(matches.orEmpty(), key = { "match-${it.id}" }) { match ->
                    MatchCard(
                        match = match,
                        onClick = { nav.go(Route.Match(match.id)) },
                    )
                }
                if (paged.hasMore) {
                    item(key = "more") {
                        LoadMoreButton(
                            loading = paged.loading,
                            onClick = model.matches::loadMore,
                        )
                    }
                }
            }
        }
    }
}

/**
 * 試合を探す。QR を読むか、コード(参加の URL でもよい)を打つ。QR を読めない端末でも、コードの欄は
 * いつも使える
 */
@Composable
private fun FindPanel(
    notice: ScanNotice?,
    scanEnabled: Boolean,
    onScan: () -> Unit,
    onOpen: (String) -> Unit,
) {
    val code = rememberTextFieldState()
    val matchId = matchIdFromQr(code.text.toString())
    Panel {
        Button(
            onClick = onScan,
            enabled = scanEnabled,
            modifier = Modifier.fillMaxWidth(),
        ) { Text(stringResource(R.string.match_scan_open)) }
        notice?.let {
            ErrorText(
                text = stringResource(it.message),
                modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite },
            )
        }
        Row(
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            OutlinedTextField(
                state = code,
                label = { Text(stringResource(R.string.match_find_label)) },
                lineLimits = TextFieldLineLimits.SingleLine,
                keyboardOptions =
                    KeyboardOptions(
                        capitalization = KeyboardCapitalization.Characters,
                        autoCorrectEnabled = false,
                        imeAction = ImeAction.Go,
                    ),
                onKeyboardAction = { matchId?.let(onOpen) },
                modifier = Modifier.weight(1f),
            )
            OutlinedButton(
                onClick = { matchId?.let(onOpen) },
                enabled = matchId != null,
            ) { Text(stringResource(R.string.match_find_open)) }
        }
    }
}

/** 一覧の一枚。押すと試合の画面へ行く */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun MatchCard(
    match: MatchRead,
    onClick: () -> Unit,
) {
    Panel(onClick = onClick) {
        Text(
            text = matchTitle(match.id, match.title),
            style = MaterialTheme.typography.titleMedium,
            fontWeight = FontWeight.Bold,
        )
        Muted(formatDateTime(match.heldAt))
        if (match.organizedByMe || match.myGameCount > 0) {
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                if (match.organizedByMe) MatchTag(stringResource(R.string.match_list_organizer))
                if (match.myGameCount > 0) MatchTag(stringResource(R.string.match_list_participant, match.myGameCount))
            }
        }
        match.description?.let {
            Text(
                text = it,
                maxLines = 3,
                overflow = TextOverflow.Ellipsis,
            )
        }
        Muted(
            listOfNotNull(
                matchArrowSummary(match.endSize, match.roundSize, match.gameSize),
                matchGameCount(match.gameCount),
                match.organizer?.name,
            ).joinToString(" / "),
        )
    }
}
