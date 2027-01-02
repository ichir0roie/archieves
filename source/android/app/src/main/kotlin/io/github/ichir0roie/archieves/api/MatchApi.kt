package io.github.ichir0roie.archieves.api

import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put

// 試合の口

/** 試合の概要と結果。無い試合は 404 */
suspend fun ArchievesApi.match(matchId: String): MatchDetail = get("matches/$matchId")

/** 自分が作った試合と、自分のゲームがある試合。開いた日時の新しい順 */
suspend fun ArchievesApi.myMatches(
    skip: Int,
    limit: Int,
): List<MatchRead> = get("matches", "skip" to skip, "limit" to limit)

/**
 * 試合を作る。日時は送らず、API が作った時にする。
 *
 * @param title 空なら付けない(API が null にする)
 * @param description 空なら付けない
 */
suspend fun ArchievesApi.createMatch(
    title: String,
    description: String,
    endSize: Int,
    roundSize: Int,
    gameSize: Int,
): MatchRead =
    post(
        "matches",
        buildJsonObject {
            put("title", title)
            put("description", description)
            put("game_size", gameSize)
            put("round_size", roundSize)
            put("end_size", endSize)
        },
    )

/** 作った人が、試合のタイトル・内容を直す。空で送った欄は消える。ほかの人には 403 */
suspend fun ArchievesApi.updateMatch(
    matchId: String,
    title: String,
    description: String,
): MatchRead =
    patch(
        "matches/$matchId",
        buildJsonObject {
            put("title", title)
            put("description", description)
        },
    )

/** 作った人が試合を消す。参加した人のゲームは残り、試合から外れる */
suspend fun ArchievesApi.deleteMatch(matchId: String): Unit = delete("matches/$matchId")
