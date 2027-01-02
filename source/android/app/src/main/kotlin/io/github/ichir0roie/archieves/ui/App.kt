package io.github.ichir0roie.archieves.ui

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier

/** 画面が起こす操作。AppViewModel の関数に結ぶ */
class AppActions(
    val signIn: (email: String, password: String) -> Unit = { _, _ -> },
    val confirmCode: (String) -> Unit = {},
    val signOut: () -> Unit = {},
    val loadLog: (year: Int?) -> Unit = {},
    val openGame: (Int) -> Unit = {},
    val closeGame: () -> Unit = {},
)

@Composable
fun App(
    state: AppState,
    actions: AppActions,
) {
    Surface(
        modifier = Modifier.fillMaxSize(),
        color = MaterialTheme.colorScheme.background,
    ) {
        when (state) {
            AppState.Starting ->
                Box(contentAlignment = Alignment.Center) { CircularProgressIndicator() }
            is AppState.SignedOut -> SignInScreen(state.signIn, actions)
            is AppState.SignedIn ->
                if (state.openGame == null) {
                    ScoreLogScreen(state.log, actions)
                } else {
                    BackHandler(onBack = actions.closeGame)
                    ScoreSheetScreen(state.openGame, actions)
                }
        }
    }
}
