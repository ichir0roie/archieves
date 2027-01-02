package io.github.ichir0roie.archieves.ui.home

import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.ListItem
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import io.github.ichir0roie.archieves.R
import io.github.ichir0roie.archieves.ui.LocalApp
import io.github.ichir0roie.archieves.ui.LocalNav
import io.github.ichir0roie.archieves.ui.Page
import io.github.ichir0roie.archieves.ui.Route

/** 下のバーに並ばない行き先。Web のメニュー(lib/destinations.ts)と同じ順に並べる */
private val DESTINATIONS: List<Pair<Int, Route>> =
    listOf(
        R.string.nav_today_menu to Route.TodayMenu,
        R.string.nav_match to Route.MatchList,
        R.string.nav_goal to Route.Goal,
        R.string.nav_sight_marks to Route.SightMarks,
        R.string.nav_profile to Route.Profile(),
        R.string.nav_ranking to Route.Ranking(),
        R.string.nav_announcements to Route.Announcements,
        R.string.nav_guide to Route.Guide,
        R.string.nav_feedback to Route.Feedback,
        R.string.nav_settings to Route.Settings,
    )

/** 下のバーに並ばない行き先の一覧 */
@Composable
fun MoreScreen() {
    val app = LocalApp.current
    val nav = LocalNav.current
    Page(
        title = stringResource(R.string.nav_more),
        onBack = null,
    ) { padding ->
        LazyColumn(Modifier.padding(padding).fillMaxSize()) {
            items(DESTINATIONS) { (label, route) ->
                ListItem(onClick = { nav.go(route) }) { Text(stringResource(label)) }
            }
            item {
                HorizontalDivider()
                ListItem(onClick = app.session::signOut) { Text(stringResource(R.string.sign_out)) }
            }
        }
    }
}
