package io.github.ichir0roie.archieves.ui.match

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.input.rememberTextFieldState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.compose.viewModel
import io.github.ichir0roie.archieves.AppContainer
import io.github.ichir0roie.archieves.R
import io.github.ichir0roie.archieves.api.createMatch
import io.github.ichir0roie.archieves.core.score.RoundSetup
import io.github.ichir0roie.archieves.state.Attempt
import io.github.ichir0roie.archieves.state.LoadFailure
import io.github.ichir0roie.archieves.ui.ErrorText
import io.github.ichir0roie.archieves.ui.LocalApp
import io.github.ichir0roie.archieves.ui.LocalNav
import io.github.ichir0roie.archieves.ui.Page
import io.github.ichir0roie.archieves.ui.Panel
import io.github.ichir0roie.archieves.ui.Route
import io.github.ichir0roie.archieves.ui.ScreenModel
import io.github.ichir0roie.archieves.ui.SectionTitle
import io.github.ichir0roie.archieves.ui.entry.GameSetupFields
import io.github.ichir0roie.archieves.ui.entry.SetupPart
import io.github.ichir0roie.archieves.ui.entry.rememberSetupForm
import io.github.ichir0roie.archieves.ui.message
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.launch

class MatchNewModel(
    app: AppContainer,
) : ScreenModel(app) {
    val busy = MutableStateFlow(false)
    val failure = MutableStateFlow<LoadFailure?>(null)

    /** 作れた試合の id。画面はこれを見て試合の画面へ移る */
    val created = MutableStateFlow<String?>(null)

    /** @param setup 揃える数(ラウンド数・エンド数・矢数)だけを使う */
    fun create(
        title: String,
        description: String,
        setup: RoundSetup,
    ) {
        if (busy.value) return
        busy.value = true
        failure.value = null
        viewModelScope.launch {
            val result =
                app.calls.attempt("試合を作れなかった") {
                    app.api.createMatch(
                        title = title.trim(),
                        description = description.trim(),
                        endSize = setup.endSize,
                        roundSize = setup.roundSize,
                        gameSize = setup.gameSize,
                    )
                }
            when (result) {
                is Attempt.Done -> created.value = result.value.id
                is Attempt.Failed -> {
                    failure.value = result.failure
                    busy.value = false
                }
            }
        }
    }
}

/**
 * 試合を作る画面。試合はここでだけ作る。作ったら試合の画面へ移り、そこで QR を出し、
 * 作った人もほかの人と同じく「この試合に参加」から自分のゲームを始める
 */
@Composable
fun MatchNewScreen() {
    val app = LocalApp.current
    val nav = LocalNav.current
    val drafts by app.drafts.state.collectAsStateWithLifecycle()
    // 端末から前の設定を読み終えるまで待つ(読む前の既定の値で欄を作ると、あとから差し替わらない)
    if (!drafts.loaded) return

    val model = viewModel { MatchNewModel(app) }
    val busy by model.busy.collectAsStateWithLifecycle()
    val failure by model.failure.collectAsStateWithLifecycle()
    val created by model.created.collectAsStateWithLifecycle()
    val title = rememberTextFieldState()
    val description = rememberTextFieldState()
    // 揃える数の欄。弓・距離などの欄は出さず、数だけを使う。ふだんの数(前回の設定)から始める
    val form = rememberSetupForm(drafts.setup.round)
    val setup = form.parse()

    // 戻るで作る画面に戻さない(もう一度押すと、同じ試合が二つできる)
    LaunchedEffect(created) {
        created?.let { nav.replace(Route.Match(it)) }
    }

    Page(
        title = stringResource(R.string.match_create_title),
        bottomBar = {
            Button(
                onClick = { setup?.let { model.create(title.text.toString(), description.text.toString(), it) } },
                enabled = setup != null && !busy,
                modifier = Modifier.navigationBarsPadding().fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp),
            ) { Text(stringResource(if (busy) R.string.match_saving else R.string.match_create_submit)) }
        },
    ) { padding ->
        Column(
            modifier = Modifier.padding(padding).verticalScroll(rememberScrollState()).padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            Panel {
                MatchInfoFields(
                    title = title,
                    description = description,
                    enabled = !busy,
                )
            }
            SectionTitle(stringResource(R.string.match_create_sizes))
            Panel {
                GameSetupFields(
                    form = form,
                    part = SetupPart.SIZES,
                )
            }
            failure?.let {
                ErrorText(
                    text = stringResource(if (it == LoadFailure.OFFLINE) it.message else R.string.match_create_failed),
                    modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite },
                )
            }
        }
    }
}
