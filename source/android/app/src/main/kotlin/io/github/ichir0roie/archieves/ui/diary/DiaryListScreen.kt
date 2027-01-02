package io.github.ichir0roie.archieves.ui.diary

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalLocale
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringArrayResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.compose.viewModel
import io.github.ichir0roie.archieves.AppContainer
import io.github.ichir0roie.archieves.R
import io.github.ichir0roie.archieves.api.diariesOfYear
import io.github.ichir0roie.archieves.api.diaryYears
import io.github.ichir0roie.archieves.data.storeKey
import io.github.ichir0roie.archieves.state.Loadable
import io.github.ichir0roie.archieves.ui.LoadStatus
import io.github.ichir0roie.archieves.ui.LocalApp
import io.github.ichir0roie.archieves.ui.Muted
import io.github.ichir0roie.archieves.ui.Page
import io.github.ichir0roie.archieves.ui.ScreenModel
import io.github.ichir0roie.archieves.ui.YearSwitcher
import io.github.ichir0roie.archieves.ui.parseInstant
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.time.format.FormatStyle

/** 閉じてある月(DiaryLog.Month.key)。次に開いたときも同じ開閉で出す */
private val DIARY_LOG_COLLAPSED = storeKey("diary-log-collapsed") { emptyList<String>() }

class DiaryListModel(
    app: AppContainer,
) : ScreenModel(app) {
    val log = MutableStateFlow(Loadable<DiaryLog>())
    val collapsed = MutableStateFlow<Set<String>>(emptySet())
    val editor = DiaryEditor(app, viewModelScope, onChanged = { load(log.value.value?.year) })

    private val userId = app.userId
    private var job: Job? = null

    /** 端末への書き込みを、起こした順に一つずつ通す */
    private val storeWrites = Mutex()

    init {
        load(null)
        viewModelScope.launch {
            val saved = userId?.let { app.store.load(it, DIARY_LOG_COLLAPSED) }.orEmpty()
            // 読み出すまでに開閉していたら、そちらを残す
            if (collapsed.value.isEmpty()) collapsed.value = saved.toSet()
        }
    }

    /** @param year null なら、日記のある一番新しい年 */
    fun load(year: Int?) {
        job?.cancel()
        job = log.load("日記の一覧を読めなかった") { read(year) }
    }

    private suspend fun read(requestedYear: Int?): DiaryLog {
        val years = app.api.diaryYears()
        // 選んでいた年の日記を全部消したら、その年はもう無いので一番新しい年に戻す
        val year = requestedYear?.takeIf { it in years } ?: years.firstOrNull() ?: return DiaryLog(years, null, emptyList())
        return DiaryLog(years, year, diaryMonthsOf(app.api.diariesOfYear(year)))
    }

    fun toggle(key: String) = setCollapsed(collapsed.value.let { if (key in it) it - key else it + key })

    fun collapseAll() = setCollapsed(log.value.value?.months.orEmpty().map { it.key }.toSet())

    fun expandAll() = setCollapsed(emptySet())

    private fun setCollapsed(keys: Set<String>) {
        collapsed.value = keys
        val id = userId ?: return
        app.scope.launch { storeWrites.withLock { app.store.save(id, DIARY_LOG_COLLAPSED, keys.toList()) } }
    }
}

@Composable
fun DiaryListScreen() {
    val app = LocalApp.current
    val model = viewModel { DiaryListModel(app) }
    val log by model.log.collectAsStateWithLifecycle()
    val collapsed by model.collapsed.collectAsStateWithLifecycle()
    Page(title = stringResource(R.string.diary_list_title)) { padding ->
        val value = log.value
        PullToRefreshBox(
            // 初めの読み込みは LoadStatus が出す
            isRefreshing = log.loading && value != null,
            onRefresh = { model.load(value?.year) },
            modifier = Modifier.padding(padding),
        ) {
            LazyColumn(
                modifier = Modifier.fillMaxSize(),
                contentPadding = PaddingValues(16.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                if (value == null || log.failure != null) {
                    item(key = "status") { LoadStatus(log, onRetry = { model.load(value?.year) }) }
                }
                if (value != null) {
                    if (value.year == null) {
                        item(key = "empty") { Muted(stringResource(R.string.diary_empty)) }
                    } else {
                        item(key = "year") { YearSwitcher(value.year, value.olderYear, value.newerYear, model::load) }
                        item(key = "toolbar") {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.End,
                            ) {
                                TextButton(onClick = model::collapseAll) { Text(stringResource(R.string.diary_collapse_all)) }
                                TextButton(onClick = model::expandAll) { Text(stringResource(R.string.diary_expand_all)) }
                            }
                        }
                    }
                    for (month in value.months) {
                        val open = month.key !in collapsed
                        item(key = "month-${month.key}") {
                            MonthTitle(
                                month = month,
                                open = open,
                                onToggle = { model.toggle(month.key) },
                            )
                        }
                        if (open) {
                            items(month.diaries, key = { it.id }) { diary ->
                                DiaryCell(
                                    diary = diary,
                                    date = dayAndTime(diary.createdAt),
                                    onEdit = { model.editor.open(diary) },
                                )
                            }
                        }
                    }
                }
            }
        }
    }
    DiaryEditDialog(model.editor)
}

/** 月の見出しの下に並ぶので、日付は「日 時:分」だけにする */
@Composable
private fun dayAndTime(iso: String): String {
    val at = parseInstant(iso)?.atZone(ZoneId.systemDefault()) ?: return iso
    val time = DateTimeFormatter.ofLocalizedTime(FormatStyle.SHORT).withLocale(LocalLocale.current.platformLocale).format(at)
    return "${stringResource(R.string.score_log_day, at.dayOfMonth)} $time"
}

/** 月の見出し。押すと、その月の日記を閉じる・開く */
@Composable
private fun MonthTitle(
    month: DiaryLog.Month,
    open: Boolean,
    onToggle: () -> Unit,
) {
    Row(
        modifier =
            Modifier
                .fillMaxWidth()
                .clip(MaterialTheme.shapes.small)
                .clickable(
                    onClickLabel = stringResource(if (open) R.string.close else R.string.diary_expand),
                    role = Role.Button,
                    onClick = onToggle,
                ).padding(vertical = 12.dp),
        horizontalArrangement = Arrangement.spacedBy(4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(
            imageVector = if (open) Icons.Filled.KeyboardArrowDown else Icons.AutoMirrored.Filled.KeyboardArrowRight,
            contentDescription = null,
        )
        Text(
            text = month.month?.let { stringArrayResource(R.array.months)[it - 1] } ?: stringResource(R.string.none),
            style = MaterialTheme.typography.titleMedium,
            modifier = Modifier.weight(1f),
        )
        Text(
            text = pluralStringResource(R.plurals.diary_count, month.diaries.size, month.diaries.size),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}
