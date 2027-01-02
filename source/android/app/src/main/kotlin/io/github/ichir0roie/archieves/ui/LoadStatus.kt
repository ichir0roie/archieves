package io.github.ichir0roie.archieves.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import io.github.ichir0roie.archieves.R
import io.github.ichir0roie.archieves.state.LoadFailure
import io.github.ichir0roie.archieves.state.Loadable

/** 読み込み中の印と、失敗したときの知らせ・やり直し。どちらでもなければ何も出さない */
@Composable
fun LoadStatus(
    loadable: Loadable<*>,
    onRetry: () -> Unit,
) {
    val failure = loadable.failure
    if (!loadable.loading && failure == null) return
    Column(
        modifier = Modifier.fillMaxWidth().padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        if (failure == null) {
            CircularProgressIndicator()
        } else {
            Text(
                text =
                    stringResource(failure.message),
                color = MaterialTheme.colorScheme.error,
            )
            OutlinedButton(onClick = onRetry) { Text(stringResource(R.string.retry)) }
        }
    }
}

/** 失敗の知らせの文 */
val LoadFailure.message: Int
    get() =
        when (this) {
            LoadFailure.OFFLINE -> R.string.load_offline
            LoadFailure.NOT_REGISTERED -> R.string.load_not_registered
            LoadFailure.UNAVAILABLE -> R.string.load_unavailable
            LoadFailure.REJECTED, LoadFailure.SERVER -> R.string.load_server
        }
