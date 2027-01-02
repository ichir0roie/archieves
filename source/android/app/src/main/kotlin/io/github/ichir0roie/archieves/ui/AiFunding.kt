package io.github.ichir0roie.archieves.ui

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import io.github.ichir0roie.archieves.R
import io.github.ichir0roie.archieves.api.AiFunding

/**
 * AI に頼むボタンのそばに出す、費用が何から出るか。無料で使える人には何も出さない。
 *
 * @param funding 次の 1 回の費用の出どころ
 * @param freeRemaining 今月の無料の残りの回数
 * @param raisesToUsd 次の 1 回で月額が上がるときの、上がった後の月額(ドル)
 * @param limitReached 今月使える分を使い切った
 */
@Composable
fun AiFundingNote(
    funding: AiFunding?,
    freeRemaining: Int,
    raisesToUsd: Int?,
    limitReached: Boolean,
) {
    val nav = LocalNav.current
    when {
        limitReached -> {
            Text(
                text = stringResource(R.string.ai_funding_limit_reached),
                style = MaterialTheme.typography.bodySmall,
            )
            TextButton(onClick = { nav.go(Route.Settings) }) { Text(stringResource(R.string.ai_funding_open_settings)) }
        }
        raisesToUsd != null ->
            Text(
                text = stringResource(R.string.ai_funding_raises, formatUsd(raisesToUsd.toDouble())),
                style = MaterialTheme.typography.bodySmall,
            )
        funding == "free" -> Muted(pluralStringResource(R.plurals.ai_funding_free, freeRemaining, freeRemaining))
        funding == "organization" -> Muted(stringResource(R.string.ai_funding_organization))
        funding == "subscription" -> Muted(stringResource(R.string.ai_funding_subscription))
    }
}
