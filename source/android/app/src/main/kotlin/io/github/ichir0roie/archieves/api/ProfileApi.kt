package io.github.ichir0roie.archieves.api

import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put

// プロフィール・ランキング・公開のスコアの口

/** 名前の最大の長さ。API の app/core/names.py の MAX_USER_NAME_LENGTH と揃える */
const val MAX_PROFILE_NAME_LENGTH = 50

/** ニックネームの最大の長さ。API の app/core/names.py の MAX_NICKNAME_LENGTH と揃える */
const val MAX_NICKNAME_LENGTH = 100

/** 公開範囲(API の Visibility)。並べる順 */
const val VISIBILITY_PRIVATE: Visibility = "private"
val VISIBILITIES: List<Visibility> = listOf(VISIBILITY_PRIVATE, "organization", "public")

/**
 * プロフィールの設定の画面で書く欄。
 *
 * @property nickname null なら消す
 */
data class ProfileWrite(
    val name: String,
    val nickname: String?,
    val profileVisibility: Visibility,
    val rankingVisibility: Visibility,
    val scoreVisibility: Visibility,
    val diaryVisibility: Visibility,
)

/** 本人の名前・ニックネーム・公開範囲を書き換える。送った欄だけが書かれるので、画面に無い欄(地域)は送らない */
suspend fun ArchievesApi.updateMe(profile: ProfileWrite): MeRead =
    patch(
        path = "users/me",
        body =
            buildJsonObject {
                put("name", profile.name)
                put("nickname", profile.nickname)
                put("profile_visibility", profile.profileVisibility)
                put("ranking_visibility", profile.rankingVisibility)
                put("score_visibility", profile.scoreVisibility)
                put("diary_visibility", profile.diaryVisibility)
            },
    )

/**
 * 利用者のプロフィール(基本情報・所属・直近の集計・スコア・日記)。持ち主の公開範囲が見せる分だけが載る。
 *
 * @throws ApiException 本人に公開されていないプロフィールは 403
 */
suspend fun ArchievesApi.userProfile(userId: Int): UserProfile = get("public/users/$userId/profile")

/** ランキングの順位の基準(API の RankingMetric)。並べる順 */
const val METRIC_TOTAL_SCORE = "total_score"
const val METRIC_AVERAGE_ROUND_SCORE = "average_round_score"
const val METRIC_AVERAGE_POINT_SCORE = "average_point_score"
val RANKING_METRICS: List<String> = listOf(METRIC_TOTAL_SCORE, METRIC_AVERAGE_ROUND_SCORE, METRIC_AVERAGE_POINT_SCORE)

/**
 * ランキングの絞り込み。null の欄では絞らない。
 *
 * @property start 数える最初の日(yyyy-MM-dd)
 * @property end 数える最後の日(yyyy-MM-dd)。この日も数える
 * @property matchId その試合のゲームだけを数える
 */
data class RankingQuery(
    val metric: String = METRIC_TOTAL_SCORE,
    val start: String? = null,
    val end: String? = null,
    val bowType: String? = null,
    val distanceM: Int? = null,
    val matchId: String? = null,
    val organizationId: Int? = null,
)

/** 選んだ基準で、高い順に並べた利用者 */
suspend fun ArchievesApi.ranking(query: RankingQuery): List<UserRanking> =
    get(
        "public/ranking",
        "metric" to query.metric,
        "start" to query.start,
        "end" to query.end,
        "bow_type" to query.bowType,
        "distance_m" to query.distanceM,
        "match_id" to query.matchId,
        "organization_id" to query.organizationId,
    )
