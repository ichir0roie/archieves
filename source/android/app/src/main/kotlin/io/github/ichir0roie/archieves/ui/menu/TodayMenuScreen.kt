package io.github.ichir0roie.archieves.ui.menu

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material.icons.filled.KeyboardArrowUp
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import io.github.ichir0roie.archieves.R
import io.github.ichir0roie.archieves.api.TodayMenuRead
import io.github.ichir0roie.archieves.state.LoadFailure
import io.github.ichir0roie.archieves.ui.ErrorText
import io.github.ichir0roie.archieves.ui.LoadMoreButton
import io.github.ichir0roie.archieves.ui.LoadStatus
import io.github.ichir0roie.archieves.ui.LocalApp
import io.github.ichir0roie.archieves.ui.Muted
import io.github.ichir0roie.archieves.ui.Page
import io.github.ichir0roie.archieves.ui.SectionTitle
import io.github.ichir0roie.archieves.ui.message

/** 今日のメニュー。直近の練習と日記から AI が書いた、今日の目標と気をつけること。下に前の日までの分を並べる */
@Composable
fun TodayMenuScreen() {
    val app = LocalApp.current
    val model =
        viewModel {
            TodayMenuModel(
                app = app,
                quiet = false,
                withPast = true,
            )
        }
    val state by model.state.collectAsStateWithLifecycle()
    val requesting by model.requesting.collectAsStateWithLifecycle()
    val requestFailure by model.requestFailure.collectAsStateWithLifecycle()
    val past by model.past.collectAsStateWithLifecycle()
    val value = state.value
    TodayMenuRefresh(model, writing = value?.writing == true)
    Page(title = stringResource(R.string.nav_today_menu)) { padding ->
        PullToRefreshBox(
            // 初めの読み込みは LoadStatus が出す
            isRefreshing = state.loading && value != null,
            onRefresh = model::load,
            modifier = Modifier.padding(padding),
        ) {
            LazyColumn(
                modifier = Modifier.fillMaxSize(),
                contentPadding = PaddingValues(16.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                requestFailure?.let { failure ->
                    item(key = "request-failure") { RequestFailure(failure) }
                }
                if (value == null || state.failure != null) {
                    item(key = "status") { LoadStatus(state, onRetry = model::load) }
                }
                if (value != null) {
                    item(key = "today") {
                        TodayMenuPanel(
                            state = value,
                            requesting = requesting,
                            onAsk = model::ask,
                            onAgree = model::agree,
                        )
                    }
                    val menus = past.items.orEmpty()
                    if (menus.isNotEmpty()) {
                        item(key = "past-title") {
                            SectionTitle(
                                text = stringResource(R.string.menu_past_title),
                                modifier = Modifier.padding(top = 16.dp),
                            )
                        }
                        items(menus, key = { it.menuDate }) { PastMenu(it) }
                    }
                    val pastFailure = past.failure
                    if (pastFailure != null) {
                        item(key = "past-failure") { PastFailure(pastFailure, onRetry = model::retryPast) }
                    } else if (past.hasMore) {
                        item(key = "past-more") { LoadMoreButton(past.loading, model::loadMorePast) }
                    }
                }
            }
        }
    }
}

/** 前の日のメニュー。日付と目標の一行だけを出し、押すと本文を開く */
@Composable
private fun PastMenu(menu: TodayMenuRead) {
    val locale = LocalConfiguration.current.locales[0]
    var open by rememberSaveable { mutableStateOf(false) }
    Card(
        modifier = Modifier.fillMaxWidth(),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
    ) {
        Row(
            modifier =
                Modifier
                    .fillMaxWidth()
                    .clickable(
                        onClickLabel = stringResource(if (open) R.string.close else R.string.menu_expand),
                        role = Role.Button,
                        onClick = { open = !open },
                    ).padding(horizontal = 16.dp, vertical = 12.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column(Modifier.weight(1f)) {
                Muted(formatMenuDate(menu.menuDate, locale))
                // 開くと、目標は本文の先頭に出る
                if (!open) {
                    Text(
                        text = menuSummary(menu.body),
                        fontWeight = FontWeight.SemiBold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
            Icon(
                imageVector = if (open) Icons.Filled.KeyboardArrowUp else Icons.Filled.KeyboardArrowDown,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        AnimatedVisibility(open) {
            Box(Modifier.padding(start = 8.dp, end = 8.dp, bottom = 8.dp)) { TodayMenuBody(menu.body) }
        }
    }
}

@Composable
private fun PastFailure(
    failure: LoadFailure,
    onRetry: () -> Unit,
) {
    Column(
        modifier = Modifier.fillMaxWidth().padding(8.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        ErrorText(stringResource(failure.message))
        OutlinedButton(onClick = onRetry) { Text(stringResource(R.string.retry)) }
    }
}
