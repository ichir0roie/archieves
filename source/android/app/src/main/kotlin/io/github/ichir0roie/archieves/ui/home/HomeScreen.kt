package io.github.ichir0roie.archieves.ui.home

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import io.github.ichir0roie.archieves.R
import io.github.ichir0roie.archieves.state.SessionState
import io.github.ichir0roie.archieves.ui.DraftCard
import io.github.ichir0roie.archieves.ui.LocalApp
import io.github.ichir0roie.archieves.ui.LocalNav
import io.github.ichir0roie.archieves.ui.Muted
import io.github.ichir0roie.archieves.ui.Page
import io.github.ichir0roie.archieves.ui.Route
import io.github.ichir0roie.archieves.ui.goal.PracticeGoalCard
import io.github.ichir0roie.archieves.ui.menu.HomeTodayMenu
import io.github.ichir0roie.archieves.ui.photo.PhotoUploadStatus

/**
 * ホーム。入力の途中のゲームがあれば続きを、無ければゲームを始める大きなボタンを出す。
 * その下に、今日のメニューと、練習の目標を決めた人の今週の進み
 */
@Composable
fun HomeScreen() {
    val app = LocalApp.current
    val nav = LocalNav.current
    val draft by app.drafts.state.collectAsStateWithLifecycle()
    val session by app.session.state.collectAsStateWithLifecycle()
    val name = (session as? SessionState.SignedIn)?.me?.name
    Page(
        title = stringResource(R.string.app_name),
        onBack = null,
    ) { padding ->
        Column(
            modifier = Modifier.padding(padding).fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            Muted(if (name != null) stringResource(R.string.home_welcome, name) else stringResource(R.string.home_tagline))
            // 終了したゲームの写真がまだ送り切れていなければ、ホームでも分かるようにする
            PhotoUploadStatus()
            val current = draft.draft
            if (current != null) {
                DraftCard(current)
            } else if (draft.loaded) {
                Button(
                    onClick = { nav.go(Route.GameSetup()) },
                    modifier = Modifier.fillMaxWidth().heightIn(min = 64.dp),
                ) {
                    Text(
                        text = stringResource(R.string.nav_start_game),
                        style = MaterialTheme.typography.titleMedium,
                    )
                }
            }
            HomeTodayMenu()
            PracticeGoalCard()
        }
    }
}
