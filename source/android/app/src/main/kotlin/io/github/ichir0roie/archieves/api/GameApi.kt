package io.github.ichir0roie.archieves.api

// ゲームの記録の口

suspend fun ArchievesApi.gameYears(): List<Int> = get("games/years")

// API の既定の 100 件で切れないよう、Web と同じく上限を広げる
suspend fun ArchievesApi.gamesOfYear(year: Int): List<GameRead> = get("games", "year" to year, "limit" to 10_000)

suspend fun ArchievesApi.gameScoresOfYear(year: Int): List<GameScoreSummary> = get("games/scores", "year" to year)

suspend fun ArchievesApi.gameSheet(gameId: Int): GameSheetRead = get("games/$gameId/sheet")

/**
 * ゲームの記録を丸ごと保存する。id が無ければ作り、あれば丸ごと上書きする。同じ client_key のゲームが
 * あれば上書きするので、応答を受け取れずに送り直しても二重にならない。読んだあとにほかの画面・端末で
 * 変わっていたら 409、消えていたら 404
 */
suspend fun ArchievesApi.saveGameSheet(sheet: GameSheetWrite): GameSheetRead = put("games/sheet", sheet)

/** ゴミ箱へ移す */
suspend fun ArchievesApi.deleteGame(gameId: Int): Unit = delete("games/$gameId")

suspend fun ArchievesApi.deletedGames(
    skip: Int,
    limit: Int,
): List<GameRead> = get("trash/games", "skip" to skip, "limit" to limit)

suspend fun ArchievesApi.restoreGame(gameId: Int): GameRead = post("games/$gameId/restore")

/** ゲームに書いた場所。最後に使った場所が先 */
suspend fun ArchievesApi.recentPlaces(): List<String> = get("games/places")

// ---- コメント。空にするときは消す ----

suspend fun ArchievesApi.gameComments(gameId: Int): GameComments = get("games/$gameId/comments")

suspend fun ArchievesApi.saveGameComment(
    gameId: Int,
    body: String?,
): Unit = saveComment("games/$gameId/comment", body)

suspend fun ArchievesApi.saveRoundComment(
    roundId: Int,
    body: String?,
): Unit = saveComment("rounds/$roundId/comment", body)

suspend fun ArchievesApi.saveEndComment(
    endId: Int,
    body: String?,
): Unit = saveComment("ends/$endId/comment", body)

private suspend fun ArchievesApi.saveComment(
    path: String,
    body: String?,
) {
    if (body == null) delete(path) else put<CommentWrite, Unit>(path, CommentWrite(body))
}

// ---- AI コメント ----

/** 画面から頼んだ AI コメントの進み具合 */
suspend fun ArchievesApi.aiCommentState(gameId: Int): AiCommentStateRead = get("games/$gameId/ai-comment/state")

/** AI コメントを API に書かせる(あれば書き直させる)。書くのは裏で、進み具合は aiCommentState で読む */
suspend fun ArchievesApi.requestAiComment(gameId: Int): AiCommentStateRead = post("games/$gameId/ai-comment/request")

suspend fun ArchievesApi.deleteAiComment(gameId: Int): Unit = delete("games/$gameId/ai-comment")

// ---- 公開 ----

/** スコアの公開ページに出すゲーム。持ち主が見せないもの・無いもの・消したものは、区別されずに外れる */
suspend fun ArchievesApi.sharedScores(gameIds: List<Int>): List<SharedGameRead> = get("public/scores", "game_ids" to gameIds)
