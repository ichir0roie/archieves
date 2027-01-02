package io.github.ichir0roie.archieves.api

import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put

// 日記の口

/** 新しい順の、先頭の limit 件 */
suspend fun ArchievesApi.recentDiaries(limit: Int): List<DiaryRead> = get("diaries", "limit" to limit)

/** 日記のある年(日本時間)。新しい年が先 */
suspend fun ArchievesApi.diaryYears(): List<Int> = get("diaries/years")

/** その年(日本時間)の日記の全部。新しい順 */
suspend fun ArchievesApi.diariesOfYear(year: Int): List<DiaryRead> = get("diaries", "year" to year)

/** 書いた日時は、API が受け取った時刻で付ける */
suspend fun ArchievesApi.createDiary(body: String): DiaryRead = post("diaries", DiaryCreate(body))

/** 本文だけを書き換える。書いた日時は変わらない */
suspend fun ArchievesApi.updateDiary(
    diaryId: Int,
    body: String,
): DiaryRead =
    patch<JsonObject, DiaryRead>(
        path = "diaries/$diaryId",
        body = buildJsonObject { put("body", body) },
    )

suspend fun ArchievesApi.deleteDiary(diaryId: Int) = delete("diaries/$diaryId")
