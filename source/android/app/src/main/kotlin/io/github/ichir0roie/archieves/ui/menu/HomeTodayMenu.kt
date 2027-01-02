package io.github.ichir0roie.archieves.ui.menu

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedCard
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import io.github.ichir0roie.archieves.R
import io.github.ichir0roie.archieves.ui.LocalApp
import io.github.ichir0roie.archieves.ui.LocalNav
import io.github.ichir0roie.archieves.ui.Muted
import io.github.ichir0roie.archieves.ui.Route

/**
 * ホームの「今日のメニュー」。今日の分があればそのまま出し、無ければ、押すとその場で AI に書かせるボタンを出す。
 * すぐには書かせられないとき(同意がまだ・月額が上がるなど)は、押したあとに案内を出す。
 * 今日の分は自分で読み、アプリに戻ったときに読み直す
 */
@Composable
fun HomeTodayMenu() {
    val app = LocalApp.current
    val nav = LocalNav.current
    val model =
        viewModel(key = "home-today-menu") {
            TodayMenuModel(
                app = app,
                quiet = true,
                withPast = false,
            )
        }
    val state by model.state.collectAsStateWithLifecycle()
    val requesting by model.requesting.collectAsStateWithLifecycle()
    val requestFailure by model.requestFailure.collectAsStateWithLifecycle()
    val pressedDate by model.pressedDate.collectAsStateWithLifecycle()
    val value = state.value
    TodayMenuRefresh(model, writing = value?.writing == true)

    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        requestFailure?.let { RequestFailure(it) }
        // 今日の分が無く、書いてもいなければ、ボタンを押した日だけ中身(頼めない理由・頼むボタン)を出す
        val shown = value?.takeIf { it.menu != null || it.writing || it.status == "failed" || it.menuDate == pressedDate }
        if (shown != null) {
            TodayMenuPanel(
                state = shown,
                requesting = requesting,
                onAsk = model::ask,
                onAgree = model::agree,
                withTitle = true,
            )
            if (shown.menu != null) {
                TextButton(
                    onClick = { nav.go(Route.TodayMenu) },
                    modifier = Modifier.align(Alignment.End),
                ) { Text(stringResource(R.string.menu_open_past)) }
            }
        } else {
            StartButton(
                // 今日の分があるか分かるまでは、押せるようにしない
                busy = requesting || (state.loading && value == null),
                onClick = model::start,
            )
        }
    }
}

@Composable
private fun StartButton(
    busy: Boolean,
    onClick: () -> Unit,
) {
    val scheme = MaterialTheme.colorScheme
    OutlinedCard(
        onClick = onClick,
        enabled = !busy,
        modifier = Modifier.fillMaxWidth(),
        // 待っている間も、薄くしない(中の印で待ちを知らせる)
        colors =
            CardDefaults.outlinedCardColors(
                containerColor = scheme.surface,
                contentColor = scheme.onSurface,
                disabledContainerColor = scheme.surface,
                disabledContentColor = scheme.onSurface,
            ),
        border = BorderStroke(2.dp, scheme.primary),
    ) {
        Column(
            modifier = Modifier.fillMaxWidth().padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Text(
                text = stringResource(R.string.nav_today_menu),
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.Bold,
            )
            if (busy) {
                CircularProgressIndicator(
                    modifier = Modifier.size(20.dp),
                    strokeWidth = 2.dp,
                )
            } else {
                Muted(stringResource(R.string.menu_lead))
            }
        }
    }
}
