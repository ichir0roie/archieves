package io.github.ichir0roie.archieves.ui.sight

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.ExtendedFloatingActionButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.compose.viewModel
import io.github.ichir0roie.archieves.AppContainer
import io.github.ichir0roie.archieves.R
import io.github.ichir0roie.archieves.api.SightMarkRead
import io.github.ichir0roie.archieves.api.SightMarkWrite
import io.github.ichir0roie.archieves.api.deleteSightMark
import io.github.ichir0roie.archieves.api.saveSightMark
import io.github.ichir0roie.archieves.api.sightMarks
import io.github.ichir0roie.archieves.state.Attempt
import io.github.ichir0roie.archieves.state.LoadFailure
import io.github.ichir0roie.archieves.state.Loadable
import io.github.ichir0roie.archieves.ui.LoadStatus
import io.github.ichir0roie.archieves.ui.LocalApp
import io.github.ichir0roie.archieves.ui.Muted
import io.github.ichir0roie.archieves.ui.Page
import io.github.ichir0roie.archieves.ui.Panel
import io.github.ichir0roie.archieves.ui.ScreenModel
import io.github.ichir0roie.archieves.ui.formatDate
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

/** 開いている、照準を書く窓 */
sealed interface SightMarkEdit {
    /** 新しい弓・距離。弓と距離も選ばせる */
    data object Add : SightMarkEdit

    /**
     * 決まった弓・距離の、新しい値。
     *
     * @property initialValue 欄の初めの値(前の値から少しだけ直すことが多い)
     */
    data class Write(
        val bowType: String,
        val distanceM: Int,
        val initialValue: String?,
    ) : SightMarkEdit

    /** 書いた行の直し。弓・距離・日は変えさせず、消すこともできる */
    data class Fix(
        val mark: SightMarkRead,
    ) : SightMarkEdit
}

/** 書く・消すの送信の具合 */
data class SightMarkSending(
    val sending: Boolean = false,
    val failure: LoadFailure? = null,
)

/**
 * 照準の目盛り帳。一覧の画面と、ゲーム設定の照準の行(SightMarkLine)が使う。
 *
 * @param readAlways 控えが無くても API から読む(一覧の画面)。照準の行は、控えのある人(書いたことのある人)
 *   だけ読み直す(ゲームは API を叩かずに始められるようにしてあるので、書いていない人には何も読まない)
 */
class SightMarksModel(
    app: AppContainer,
    private val readAlways: Boolean,
) : ScreenModel(app) {
    val marks = MutableStateFlow(Loadable<List<SightMarkRead>>())
    val editing = MutableStateFlow<SightMarkEdit?>(null)
    val sending = MutableStateFlow(SightMarkSending())
    private var job: Job? = null

    init {
        if (readAlways) open()
    }

    /** 控えをすぐに出し、裏で API から読み直す */
    fun open() {
        viewModelScope.launch {
            val cached = app.userId?.let { app.store.load(it, SIGHT_MARKS) }.orEmpty()
            // 一覧の画面は、控えが空でも「まだ何も書いていません」を出さず、読めるまで待つ
            if (cached.isNotEmpty() || !readAlways) marks.update { it.copy(value = cached) }
            if (cached.isNotEmpty() || readAlways) reload()
        }
    }

    fun reload() {
        job?.cancel()
        job =
            marks.load("照準の目盛り帳を読めなかった") {
                app.api.sightMarks().also { read -> app.userId?.let { app.store.save(it, SIGHT_MARKS, read) } }
            }
    }

    fun edit(edit: SightMarkEdit) {
        sending.value = SightMarkSending()
        editing.value = edit
    }

    /** 送っている間は閉じない(結果を見せられなくなる) */
    fun close() {
        if (!sending.value.sending) editing.value = null
    }

    fun save(mark: SightMarkWrite) = send("照準を書けなかった") { app.api.saveSightMark(mark) }

    fun delete(mark: SightMarkRead) = send("照準を消せなかった") { app.api.deleteSightMark(mark.id) }

    private fun send(
        what: String,
        call: suspend () -> Unit,
    ) {
        if (sending.value.sending) return
        sending.value = SightMarkSending(sending = true)
        viewModelScope.launch {
            when (val result = app.calls.attempt(what, call)) {
                is Attempt.Done -> {
                    editing.value = null
                    sending.value = SightMarkSending()
                    reload()
                }
                is Attempt.Failed -> sending.value = SightMarkSending(failure = result.failure)
            }
        }
    }
}

/** 照準の目盛り帳。弓の種類と距離ごとに、今の値と前の値を出す */
@Composable
fun SightMarksScreen() {
    val app = LocalApp.current
    val model = viewModel { SightMarksModel(app, readAlways = true) }
    val marks by model.marks.collectAsStateWithLifecycle()
    val value = marks.value
    Page(
        title = stringResource(R.string.nav_sight_marks),
        floatingActionButton = {
            if (value != null) {
                ExtendedFloatingActionButton(onClick = { model.edit(SightMarkEdit.Add) }) { Text(stringResource(R.string.sight_add)) }
            }
        },
    ) { padding ->
        PullToRefreshBox(
            // 初めの読み込みは LoadStatus が出す
            isRefreshing = marks.loading && value != null,
            onRefresh = model::reload,
            modifier = Modifier.padding(padding),
        ) {
            LazyColumn(
                modifier = Modifier.fillMaxSize(),
                // 下は、右下のボタンが最後の行に被らないだけ空ける
                contentPadding = PaddingValues(start = 16.dp, top = 16.dp, end = 16.dp, bottom = 96.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                item { Muted(stringResource(R.string.sight_description)) }
                if (value == null || marks.failure != null) {
                    item { LoadStatus(marks, onRetry = model::reload) }
                }
                if (value != null && value.isEmpty()) {
                    item { Text(stringResource(R.string.sight_empty)) }
                }
                for (bow in groupSightMarks(value.orEmpty())) {
                    item(key = "bow-${bow.bowType}") {
                        Text(
                            text = bowLabel(bow.bowType),
                            style = MaterialTheme.typography.titleMedium,
                            modifier = Modifier.padding(top = 8.dp),
                        )
                    }
                    items(bow.distances, key = { "${bow.bowType}-${it.distanceM}" }) { distance ->
                        SightMarkCard(
                            distance = distance,
                            onUpdate = {
                                model.edit(SightMarkEdit.Write(bow.bowType, distance.distanceM, distance.latest.value))
                            },
                            onEdit = { model.edit(SightMarkEdit.Fix(it)) },
                        )
                    }
                }
            }
        }
    }
    SightMarkDialog(model)
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun SightMarkCard(
    distance: SightMarkDistance,
    onUpdate: () -> Unit,
    onEdit: (SightMarkRead) -> Unit,
) {
    Panel {
        Row(
            horizontalArrangement = Arrangement.spacedBy(12.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                text = stringResource(R.string.setup_distance_value, distance.distanceM),
                fontWeight = FontWeight.SemiBold,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Text(
                text = distance.latest.value,
                style = MaterialTheme.typography.titleLarge,
                fontWeight = FontWeight.Bold,
                modifier = Modifier.weight(1f),
            )
            OutlinedButton(onClick = onUpdate) { Text(stringResource(R.string.sight_update)) }
        }
        HorizontalDivider()
        for (mark in listOf(distance.latest) + distance.older) {
            val date = formatDate(mark.recordedOn)
            FlowRow(
                modifier =
                    Modifier
                        .fillMaxWidth()
                        .clickable(onClickLabel = stringResource(R.string.sight_edit, date, mark.value)) { onEdit(mark) }
                        .heightIn(min = 48.dp)
                        .padding(vertical = 4.dp),
                horizontalArrangement = Arrangement.spacedBy(12.dp),
                verticalArrangement = Arrangement.Center,
            ) {
                Text(
                    text = date,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Text(mark.value)
                mark.note?.let {
                    Text(
                        text = it,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
        }
    }
}
