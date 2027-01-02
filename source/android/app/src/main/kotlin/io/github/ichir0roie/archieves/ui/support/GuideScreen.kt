package io.github.ichir0roie.archieves.ui.support

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringArrayResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import io.github.ichir0roie.archieves.R
import io.github.ichir0roie.archieves.ui.LocalNav
import io.github.ichir0roie.archieves.ui.Page
import io.github.ichir0roie.archieves.ui.Panel
import io.github.ichir0roie.archieves.ui.Route
import io.github.ichir0roie.archieves.ui.SectionTitle

/**
 * 使い方の節。見出しと、箇条書きの文。
 * Web の「ホーム画面に追加(インストール)」の節は、ブラウザから入れる人のためのものなので、アプリには出さない
 */
private val SECTIONS: List<Pair<Int, Int>> =
    listOf(
        R.string.support_guide_record_title to R.array.support_guide_record_items,
        R.string.support_guide_review_title to R.array.support_guide_review_items,
        R.string.support_guide_export_title to R.array.support_guide_export_items,
        R.string.support_guide_help_title to R.array.support_guide_help_items,
    )

/** 使い方。記録・見返しの流れ。API は叩かない */
@Composable
fun GuideScreen() {
    val nav = LocalNav.current
    Page(title = stringResource(R.string.nav_guide)) { padding ->
        Column(
            modifier = Modifier.padding(padding).fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            for ((title, items) in SECTIONS) {
                Panel {
                    SectionTitle(
                        text = stringResource(title),
                        modifier = Modifier.semantics { heading() },
                    )
                    for (item in stringArrayResource(items)) {
                        Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                            Text(
                                text = "・",
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                            Text(item)
                        }
                    }
                    if (title == R.string.support_guide_help_title) {
                        OutlinedButton(onClick = { nav.go(Route.Feedback) }) {
                            Text(stringResource(R.string.support_guide_open_feedback))
                        }
                    }
                }
            }
        }
    }
}
