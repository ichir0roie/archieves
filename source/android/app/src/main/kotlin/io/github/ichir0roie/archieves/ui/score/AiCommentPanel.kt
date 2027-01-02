package io.github.ichir0roie.archieves.ui.score

import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import io.github.ichir0roie.archieves.R
import io.github.ichir0roie.archieves.api.AiCommentRead
import io.github.ichir0roie.archieves.api.AiCommentStateRead
import io.github.ichir0roie.archieves.ui.AiFundingNote
import io.github.ichir0roie.archieves.ui.Muted
import io.github.ichir0roie.archieves.ui.Panel
import io.github.ichir0roie.archieves.ui.SectionTitle
import io.github.ichir0roie.archieves.ui.formatDateTime

/**
 * スコアの画面の最後に出す、AI の指摘・改善点。ゲームを終えると API が自動で書かせる。ボタンは、書き直しと、
 * 自動で書かれなかったゲームのため。本人の AI(Claude Code など)もトークンで書く。消すのは画面の右上のメニューから。
 * コメントが無く、AI の利用に同意していない人には何も出さない(機能があることも見せない)。
 *
 * @param state AI コメントの進み具合。読めていなければ null
 */
@Composable
fun AiCommentPanel(
    aiComment: AiCommentRead?,
    state: AiCommentStateRead?,
    onRequest: () -> Unit,
) {
    val writing = isWritingAiComment(state)
    val canRequest = state?.canRequest ?: false
    // 本人の AI が書いたあとは、前の失敗を知らせても直すことが無い
    val failed = state?.status == "failed" && (aiComment == null || canRequest)
    // コメントがあれば、書き直せないことまでは知らせない
    val limitReached = (state?.limitReached ?: false) && aiComment == null && !writing
    if (aiComment == null && !writing && !failed && !canRequest && !limitReached) return
    Panel {
        SectionTitle(stringResource(R.string.score_sheet_ai_comment))
        if (aiComment != null) {
            Text(aiComment.body)
            Muted(stringResource(R.string.ai_comment_author, aiComment.author, formatDateTime(aiComment.updatedAt)))
        }
        if (writing) {
            Muted(
                text = stringResource(if (aiComment != null) R.string.ai_comment_rewriting else R.string.ai_comment_writing),
                modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite },
            )
        }
        if (failed) Muted(stringResource(R.string.ai_comment_failed))
        if (canRequest) {
            OutlinedButton(onClick = onRequest) {
                Text(stringResource(if (aiComment != null) R.string.ai_comment_rewrite else R.string.ai_comment_write))
            }
        }
        if (state != null && (canRequest || limitReached)) {
            AiFundingNote(
                funding = state.funding,
                freeRemaining = state.freeRemaining,
                raisesToUsd = state.raisesToUsd,
                limitReached = state.limitReached,
            )
        }
    }
}
