package io.github.ichir0roie.archieves.ui

import android.content.Context
import android.content.Intent

/** 文(URL など)を、端末の共有の窓からほかのアプリへ渡す */
fun Context.shareText(
    text: String,
    title: String,
) {
    val send =
        Intent(Intent.ACTION_SEND)
            .setType("text/plain")
            .putExtra(Intent.EXTRA_TEXT, text)
            .putExtra(Intent.EXTRA_TITLE, title)
    startActivity(Intent.createChooser(send, title))
}

/** スコアの公開ページ(ログインしていなくても開ける)の URL。Web の lib/scoreShare.ts と同じ形 */
fun scoreShareUrl(
    siteUrl: String,
    gameIds: List<Int>,
): String = "${siteUrl.trimEnd('/')}/score-share?ids=${gameIds.joinToString(",")}"
