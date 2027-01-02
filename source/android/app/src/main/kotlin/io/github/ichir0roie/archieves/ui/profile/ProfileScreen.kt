package io.github.ichir0roie.archieves.ui.profile

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material3.AssistChip
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.compose.viewModel
import io.github.ichir0roie.archieves.AppContainer
import io.github.ichir0roie.archieves.R
import io.github.ichir0roie.archieves.api.ScoreStatistics
import io.github.ichir0roie.archieves.api.UserProfile
import io.github.ichir0roie.archieves.api.me
import io.github.ichir0roie.archieves.api.userProfile
import io.github.ichir0roie.archieves.state.Attempt
import io.github.ichir0roie.archieves.state.LoadFailure
import io.github.ichir0roie.archieves.state.Loadable
import io.github.ichir0roie.archieves.state.SessionState
import io.github.ichir0roie.archieves.ui.LoadStatus
import io.github.ichir0roie.archieves.ui.LocalApp
import io.github.ichir0roie.archieves.ui.LocalNav
import io.github.ichir0roie.archieves.ui.Muted
import io.github.ichir0roie.archieves.ui.Page
import io.github.ichir0roie.archieves.ui.Panel
import io.github.ichir0roie.archieves.ui.Route
import io.github.ichir0roie.archieves.ui.ScreenModel
import io.github.ichir0roie.archieves.ui.SectionTitle
import io.github.ichir0roie.archieves.ui.diary.DiaryCell
import io.github.ichir0roie.archieves.ui.formatDate
import io.github.ichir0roie.archieves.ui.formatDateTime
import io.github.ichir0roie.archieves.ui.oneDecimal
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

/**
 * プロフィールの画面に出すもの。
 *
 * @property refreshing 引いて読み直している
 * @property isPrivate 本人に公開されていないプロフィール(API の 403)。壊れたのではないので、失敗にしない
 * @property isMe ログインしている本人のプロフィール
 * @property unregistered API に本人の行が無い。プロフィールの登録へ送る
 */
data class ProfileView(
    val profile: UserProfile? = null,
    val loading: Boolean = true,
    val refreshing: Boolean = false,
    val failure: LoadFailure? = null,
    val isPrivate: Boolean = false,
    val isMe: Boolean = false,
    val unregistered: Boolean = false,
)

/** @param userId null なら本人 */
class ProfileModel(
    app: AppContainer,
    private val userId: Int?,
) : ScreenModel(app) {
    val view = MutableStateFlow(ProfileView())
    private var job: Job? = null
    private var stale = false

    init {
        load()
    }

    /** @param refreshing 引いて読み直した。印を出す */
    fun load(refreshing: Boolean = false) {
        job?.cancel()
        view.update { it.copy(loading = true, refreshing = refreshing, failure = null) }
        job =
            viewModelScope.launch {
                val myId = (app.session.state.value as? SessionState.SignedIn)?.me?.id
                val id = userId ?: myId ?: readMyId() ?: return@launch
                when (val result = app.calls.attempt("プロフィールを読めなかった") { app.api.userProfile(id) }) {
                    is Attempt.Done ->
                        view.value =
                            ProfileView(
                                profile = result.value,
                                loading = false,
                                isMe = userId == null || id == myId,
                            )
                    is Attempt.Failed ->
                        if (result.status == 403) {
                            // 読めなかった人の前に出していたものは、出したままにしない
                            view.value = ProfileView(loading = false, isPrivate = true)
                        } else {
                            view.update { it.copy(loading = false, refreshing = false, failure = result.failure) }
                        }
                }
            }
    }

    /** 端末に本人の行を覚えていないとき(圏外で初めて開いたあと・登録の前)に、API で確かめる */
    private suspend fun readMyId(): Int? =
        when (val me = app.calls.attempt("本人の行を読めなかった") { app.api.me() }) {
            is Attempt.Done -> {
                app.session.setMe(me.value)
                me.value.id
            }
            is Attempt.Failed -> {
                view.update {
                    it.copy(
                        loading = false,
                        refreshing = false,
                        failure = me.failure,
                        unregistered = me.failure == LoadFailure.NOT_REGISTERED,
                    )
                }
                null
            }
        }

    /** 設定の画面へ行く。戻ったら、変えた名前・所属を読み直す */
    fun leaveForSettings() {
        stale = true
    }

    fun refreshIfStale() {
        if (!stale) return
        stale = false
        load()
    }
}

/**
 * プロフィール。名前・所属と、直近のゲームの集計、持ち主が見せているスコアと日記。
 *
 * @param userId null なら、ログインしている本人
 */
@Composable
fun ProfileScreen(userId: Int?) {
    val app = LocalApp.current
    val nav = LocalNav.current
    val model = viewModel(key = "profile-$userId") { ProfileModel(app, userId) }
    val view by model.view.collectAsStateWithLifecycle()
    val profile = view.profile
    val list = rememberLazyListState()
    LaunchedEffect(view.unregistered) {
        if (view.unregistered) nav.replace(Route.ProfileSettings)
    }
    LaunchedEffect(model) { model.refreshIfStale() }
    Page(
        title = stringResource(R.string.nav_profile),
        actions = {
            if (view.isMe) {
                IconButton(
                    onClick = {
                        model.leaveForSettings()
                        nav.go(Route.ProfileSettings)
                    },
                ) {
                    Icon(
                        imageVector = Icons.Filled.Settings,
                        contentDescription = stringResource(R.string.profile_to_settings),
                    )
                }
            }
        },
    ) { padding ->
        PullToRefreshBox(
            isRefreshing = view.refreshing,
            onRefresh = { model.load(refreshing = true) },
            modifier = Modifier.padding(padding),
        ) {
            LazyColumn(
                state = list,
                modifier = Modifier.fillMaxSize(),
                contentPadding = PaddingValues(16.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                if (profile == null || view.failure != null) {
                    item {
                        LoadStatus(
                            loadable = Loadable(profile, view.loading, view.failure),
                            onRetry = model::load,
                        )
                    }
                }
                if (view.isPrivate) {
                    item { Text(stringResource(R.string.profile_private)) }
                }
                if (profile != null) {
                    item(key = "card") {
                        ProfileCard(
                            profile = profile,
                            onOpenOrganization = { nav.go(Route.Organization(it)) },
                        )
                    }
                    item(key = "rounds") { StatCard(stringResource(R.string.profile_stat_round), profile.rounds) }
                    item(key = "ends") { StatCard(stringResource(R.string.profile_stat_end), profile.ends) }
                    item(key = "points") { StatCard(stringResource(R.string.profile_stat_point), profile.points) }
                    // スコア・日記は、持ち主の公開範囲が見せないとき API が null を返す。そのときは欄ごと出さない
                    profile.recentGameIds?.let { gameIds ->
                        item(key = "scores") {
                            RecentScores(
                                count = gameIds.size,
                                onOpen = { nav.go(Route.SharedScores(gameIds)) },
                            )
                        }
                    }
                    profile.recentDiaries?.let { diaries ->
                        item(key = "diaries") {
                            SectionTitle(
                                text = stringResource(R.string.profile_recent_diaries),
                                modifier = Modifier.padding(top = 8.dp),
                            )
                        }
                        if (diaries.isEmpty()) {
                            item { Muted(stringResource(R.string.profile_no_diaries)) }
                        }
                        items(diaries, key = { "diary-${it.id}" }) { diary ->
                            DiaryCell(
                                diary = diary,
                                date = formatDateTime(diary.createdAt),
                            )
                        }
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun ProfileCard(
    profile: UserProfile,
    onOpenOrganization: (Int) -> Unit,
) {
    val start = profile.periodStart
    val end = profile.periodEnd
    Panel {
        FlowRow(
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            itemVerticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                text = profile.user.name,
                style = MaterialTheme.typography.titleLarge,
                fontWeight = FontWeight.Bold,
            )
            profile.user.nickname?.takeIf { it.isNotEmpty() }?.let {
                Muted(stringResource(R.string.profile_nickname_value, it))
            }
        }
        profile.user.organization?.let { organization ->
            AssistChip(
                onClick = { onOpenOrganization(organization.id) },
                label = { Text(organization.name) },
            )
        }
        Muted(
            if (start != null && end != null) {
                pluralStringResource(
                    R.plurals.profile_period,
                    profile.gameCount,
                    profile.gameCount,
                    formatDate(start),
                    formatDate(end),
                )
            } else {
                stringResource(R.string.profile_no_games)
            },
        )
    }
}

/** 整数はそのまま、小数は一桁で出す。無ければ「-」 */
@Composable
private fun statText(value: Double?): String =
    when {
        value == null -> stringResource(R.string.none)
        value % 1.0 == 0.0 -> value.toLong().toString()
        else -> oneDecimal(value)
    }

/** 平均を大きく、最小・最大・中央値・件数をその下に並べる */
@Composable
private fun StatCard(
    title: String,
    stats: ScoreStatistics,
) {
    Panel {
        Text(
            text = title,
            style = MaterialTheme.typography.labelLarge,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Row(
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.Bottom,
        ) {
            Text(
                text = statText(stats.average),
                style = MaterialTheme.typography.headlineMedium,
                fontWeight = FontWeight.Bold,
            )
            Muted(
                text = stringResource(R.string.profile_stat_average),
                modifier = Modifier.padding(bottom = 6.dp),
            )
        }
        Row(Modifier.fillMaxWidth()) {
            Metric(R.string.profile_stat_min, statText(stats.min?.toDouble()))
            Metric(R.string.profile_stat_max, statText(stats.max?.toDouble()))
            Metric(R.string.profile_stat_median, statText(stats.median))
            Metric(R.string.profile_stat_count, stats.count.toString())
        }
    }
}

@Composable
private fun RowScope.Metric(
    label: Int,
    value: String,
) {
    Column(Modifier.weight(1f)) {
        Muted(stringResource(label))
        Text(value)
    }
}

@Composable
private fun RecentScores(
    count: Int,
    onOpen: () -> Unit,
) {
    Panel {
        SectionTitle(stringResource(R.string.profile_recent_scores))
        if (count == 0) {
            Muted(stringResource(R.string.profile_no_games))
        } else {
            Button(
                onClick = onOpen,
                modifier = Modifier.fillMaxWidth(),
            ) { Text(pluralStringResource(R.plurals.profile_open_recent_scores, count, count)) }
        }
    }
}
