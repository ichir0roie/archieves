package io.github.ichir0roie.archieves.ui

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.consumeWindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.List
import androidx.compose.material.icons.filled.DateRange
import androidx.compose.material.icons.filled.Home
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.Menu
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.navigation3.rememberViewModelStoreNavEntryDecorator
import androidx.navigation3.runtime.entryProvider
import androidx.navigation3.runtime.rememberSaveableStateHolderNavEntryDecorator
import androidx.navigation3.ui.NavDisplay
import io.github.ichir0roie.archieves.AppContainer
import io.github.ichir0roie.archieves.R
import io.github.ichir0roie.archieves.state.SessionState
import io.github.ichir0roie.archieves.ui.analysis.AnalysisScreen
import io.github.ichir0roie.archieves.ui.diary.DiaryListScreen
import io.github.ichir0roie.archieves.ui.diary.DiaryScreen
import io.github.ichir0roie.archieves.ui.entry.GameSetupScreen
import io.github.ichir0roie.archieves.ui.entry.ScoreEntryScreen
import io.github.ichir0roie.archieves.ui.goal.GoalScreen
import io.github.ichir0roie.archieves.ui.home.HomeScreen
import io.github.ichir0roie.archieves.ui.home.MoreScreen
import io.github.ichir0roie.archieves.ui.match.MatchListScreen
import io.github.ichir0roie.archieves.ui.match.MatchNewScreen
import io.github.ichir0roie.archieves.ui.match.MatchScreen
import io.github.ichir0roie.archieves.ui.menu.TodayMenuScreen
import io.github.ichir0roie.archieves.ui.photo.GamePhotosScreen
import io.github.ichir0roie.archieves.ui.profile.OrganizationScreen
import io.github.ichir0roie.archieves.ui.profile.ProfileRegistrationScreen
import io.github.ichir0roie.archieves.ui.profile.ProfileScreen
import io.github.ichir0roie.archieves.ui.profile.ProfileSettingsScreen
import io.github.ichir0roie.archieves.ui.profile.RankingScreen
import io.github.ichir0roie.archieves.ui.profile.SharedScoreScreen
import io.github.ichir0roie.archieves.ui.score.ScoreLogScreen
import io.github.ichir0roie.archieves.ui.score.ScoreSheetScreen
import io.github.ichir0roie.archieves.ui.score.TrashScreen
import io.github.ichir0roie.archieves.ui.settings.FinancesScreen
import io.github.ichir0roie.archieves.ui.settings.SettingsScreen
import io.github.ichir0roie.archieves.ui.sight.SightMarksScreen
import io.github.ichir0roie.archieves.ui.support.AnnouncementsScreen
import io.github.ichir0roie.archieves.ui.support.FeedbackScreen
import io.github.ichir0roie.archieves.ui.support.GuideScreen

@Composable
fun App(app: AppContainer) {
    val session by app.session.state.collectAsStateWithLifecycle()
    Surface(
        modifier = Modifier.fillMaxSize(),
        color = MaterialTheme.colorScheme.background,
    ) {
        CompositionLocalProvider(LocalApp provides app) {
            when (val state = session) {
                SessionState.Starting ->
                    Box(contentAlignment = Alignment.Center) { CircularProgressIndicator() }
                is SessionState.SignedOut -> SignInScreen(state.signIn, app.session)
                // 人が替わったら、開いていた画面と、画面ごとの状態を捨てる
                is SessionState.SignedIn ->
                    key(state.account.userId) {
                        // 本人の行がまだ無い人は、名前を登録するまで中へ入れない(Web の AuthGate と同じ)
                        if (state.unregistered) ProfileRegistrationScreen() else Main()
                    }
            }
        }
    }
}

private class Tab(
    val route: Route,
    val label: Int,
    val icon: ImageVector,
)

private val TABS =
    listOf(
        Tab(Route.Home, R.string.nav_home, Icons.Filled.Home),
        Tab(Route.ScoreLog, R.string.nav_score_log, Icons.AutoMirrored.Filled.List),
        Tab(Route.Analysis, R.string.nav_analysis, Icons.Filled.Info),
        Tab(Route.Diary, R.string.nav_diary, Icons.Filled.DateRange),
        Tab(Route.More, R.string.nav_more, Icons.Filled.Menu),
    )

/** ログインしたあとの画面。下のバーと、開いている画面 */
@Composable
private fun Main() {
    val nav = rememberNavigator()
    CompositionLocalProvider(LocalNav provides nav) {
        Scaffold(
            bottomBar = {
                // 下のバーは、そこに並ぶ画面でだけ出す。入力の画面などは、画面全体を使う
                if (nav.current in TOP_LEVEL_ROUTES) {
                    NavigationBar {
                        for (tab in TABS) {
                            NavigationBarItem(
                                selected = nav.current == tab.route,
                                onClick = { nav.switchTo(tab.route) },
                                icon = {
                                    Icon(
                                        imageVector = tab.icon,
                                        contentDescription = null,
                                    )
                                },
                                label = { Text(stringResource(tab.label)) },
                            )
                        }
                    }
                }
            },
            // 上と横の余白は、中の画面の枠(Page)が取る
            contentWindowInsets = WindowInsets(0),
        ) { padding ->
            NavDisplay(
                backStack = nav.stack,
                onBack = nav::back,
                modifier = Modifier.padding(padding).consumeWindowInsets(padding),
                entryDecorators =
                    listOf(
                        rememberSaveableStateHolderNavEntryDecorator(),
                        // 画面ごとの ScreenModel を、その画面が戻る操作で消えるまで残す
                        rememberViewModelStoreNavEntryDecorator(),
                    ),
                entryProvider =
                    entryProvider {
                        entry<Route.Home> { HomeScreen() }
                        entry<Route.ScoreLog> { ScoreLogScreen() }
                        entry<Route.Analysis> { AnalysisScreen() }
                        entry<Route.Diary> { DiaryScreen() }
                        entry<Route.More> { MoreScreen() }
                        entry<Route.GameSetup> { GameSetupScreen(it) }
                        entry<Route.ScoreEntry> { ScoreEntryScreen() }
                        entry<Route.ScoreSheet> { ScoreSheetScreen(it.gameId) }
                        entry<Route.GamePhotos> { GamePhotosScreen(it.gameId) }
                        entry<Route.Trash> { TrashScreen() }
                        entry<Route.TodayMenu> { TodayMenuScreen() }
                        entry<Route.Goal> { GoalScreen() }
                        entry<Route.SightMarks> { SightMarksScreen() }
                        entry<Route.DiaryList> { DiaryListScreen() }
                        entry<Route.MatchList> { MatchListScreen() }
                        entry<Route.MatchNew> { MatchNewScreen() }
                        entry<Route.Match> { MatchScreen(it.matchId) }
                        entry<Route.Ranking> { RankingScreen(it.matchId) }
                        entry<Route.SharedScores> { SharedScoreScreen(it.gameIds) }
                        entry<Route.Profile> { ProfileScreen(it.userId) }
                        entry<Route.ProfileSettings> { ProfileSettingsScreen() }
                        entry<Route.Organization> { OrganizationScreen(it.organizationId) }
                        entry<Route.Announcements> { AnnouncementsScreen() }
                        entry<Route.Guide> { GuideScreen() }
                        entry<Route.Feedback> { FeedbackScreen() }
                        entry<Route.Settings> { SettingsScreen() }
                        entry<Route.Finances> { FinancesScreen() }
                    },
            )
        }
    }
}

/** まだ作っていない画面 */
@Composable
fun ComingSoon(
    title: Int,
    topLevel: Boolean,
) {
    val nav = LocalNav.current
    Page(
        title = stringResource(title),
        onBack = if (topLevel) null else nav::back,
    ) { padding ->
        Text(
            text = stringResource(R.string.coming_soon),
            modifier = Modifier.padding(padding).padding(16.dp),
        )
    }
}
