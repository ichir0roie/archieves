package io.github.ichir0roie.archieves.ui

import android.util.Log
import androidx.compose.runtime.Composable
import androidx.compose.ui.platform.UriHandler
import androidx.compose.ui.res.stringResource
import io.github.ichir0roie.archieves.R

private const val TAG = "Legal"

// 利用規約などの本文は、GitHub のファイルが正本(Web の lib/legalLinks.ts と同じ)。本番は main から作るので、main を指す
private const val REPOSITORY_FILES_URL = "https://github.com/ichir0roie/archieves/blob/main"

/** @param language 画面に出している言語(ja・en)。本文は言語ごとにある */
class LegalLinks(
    language: String,
) {
    val termsOfService = "$REPOSITORY_FILES_URL/legal/terms.$language.md"
    val privacyPolicy = "$REPOSITORY_FILES_URL/legal/privacy.$language.md"
    val license = "$REPOSITORY_FILES_URL/LICENSE"
}

@Composable
fun legalLinks(): LegalLinks = LegalLinks(stringResource(R.string.legal_language))

/** 外のページをブラウザで開く。開けるアプリが無ければ false */
fun UriHandler.openExternal(url: String): Boolean =
    try {
        openUri(url)
        true
    } catch (e: IllegalArgumentException) {
        Log.w(TAG, "開けなかった: $url", e)
        false
    }
