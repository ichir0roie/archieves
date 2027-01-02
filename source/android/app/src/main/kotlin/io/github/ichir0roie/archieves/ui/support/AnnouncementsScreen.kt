package io.github.ichir0roie.archieves.ui.support

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.Text
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import io.github.ichir0roie.archieves.AppContainer
import io.github.ichir0roie.archieves.R
import io.github.ichir0roie.archieves.api.AnnouncementRead
import io.github.ichir0roie.archieves.api.announcements
import io.github.ichir0roie.archieves.state.Loadable
import io.github.ichir0roie.archieves.ui.LoadStatus
import io.github.ichir0roie.archieves.ui.LocalApp
import io.github.ichir0roie.archieves.ui.Muted
import io.github.ichir0roie.archieves.ui.Page
import io.github.ichir0roie.archieves.ui.Panel
import io.github.ichir0roie.archieves.ui.ScreenModel
import io.github.ichir0roie.archieves.ui.formatDateTime
import kotlinx.coroutines.flow.MutableStateFlow

class AnnouncementsModel(
    app: AppContainer,
) : ScreenModel(app) {
    val announcements = MutableStateFlow(Loadable<List<AnnouncementRead>>())

    init {
        load()
    }

    fun load() {
        announcements.load("お知らせを読めなかった") { app.api.announcements() }
    }
}

/** 直近のお知らせ。新しい順 */
@Composable
fun AnnouncementsScreen() {
    val app = LocalApp.current
    val model = viewModel { AnnouncementsModel(app) }
    val announcements by model.announcements.collectAsStateWithLifecycle()
    val locale = LocalConfiguration.current.locales[0]
    Page(title = stringResource(R.string.nav_announcements)) { padding ->
        val value = announcements.value
        PullToRefreshBox(
            // 初めの読み込みは LoadStatus が出す
            isRefreshing = announcements.loading && value != null,
            onRefresh = model::load,
            modifier = Modifier.padding(padding),
        ) {
            LazyColumn(
                modifier = Modifier.fillMaxSize(),
                contentPadding = PaddingValues(16.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                if (value == null || announcements.failure != null) {
                    item(key = "status") { LoadStatus(announcements, onRetry = model::load) }
                }
                if (value != null && value.isEmpty()) {
                    item(key = "empty") { Text(stringResource(R.string.support_announcements_empty)) }
                }
                items(value.orEmpty(), key = { it.id }) { announcement ->
                    Panel {
                        Muted(formatDateTime(announcement.publishedAt, locale))
                        Text(announcement.body)
                    }
                }
            }
        }
    }
}
