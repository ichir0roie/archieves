package io.github.ichir0roie.archieves.ui.photo

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import io.github.ichir0roie.archieves.R
import io.github.ichir0roie.archieves.photo.UploadStatus
import io.github.ichir0roie.archieves.ui.LocalApp

/** 送り待ちの写真があるか(PhotoUploadStatus が何かを出すか) */
@Composable
fun hasPhotosToSend(): Boolean {
    val photos = LocalApp.current.photos ?: return false
    val status by photos.status.collectAsStateWithLifecycle(UploadStatus())
    return status.remaining > 0
}

/**
 * 終了したゲームの写真を送っている間、残りの数を出す。送り待ちが無ければ何も出さない。
 * 撮ったエンドがゴミ箱の中で待たせている写真は、数に入れない。
 * 写真モードの入力の画面には置かない(撮るボタンと重なる。送るのは続ける)
 */
@Composable
fun PhotoUploadStatus(modifier: Modifier = Modifier) {
    val photos = LocalApp.current.photos ?: return
    val status by photos.status.collectAsStateWithLifecycle(UploadStatus())
    if (status.remaining == 0) return
    Surface(
        color = if (status.failed) MaterialTheme.colorScheme.errorContainer else MaterialTheme.colorScheme.secondaryContainer,
        shape = MaterialTheme.shapes.medium,
        modifier = modifier.fillMaxWidth().semantics { liveRegion = LiveRegionMode.Polite },
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 16.dp, vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            if (!status.failed) {
                CircularProgressIndicator(
                    modifier = Modifier.size(20.dp),
                    strokeWidth = 2.dp,
                )
            }
            Text(
                text = stringResource(if (status.failed) R.string.photo_upload_failed else R.string.photo_uploading, status.remaining),
                style = MaterialTheme.typography.bodyMedium,
            )
        }
    }
}
