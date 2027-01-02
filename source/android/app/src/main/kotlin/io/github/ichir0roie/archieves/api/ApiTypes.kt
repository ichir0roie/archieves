// source/back の `python -m tools.dump_kotlin_types` が openapi.json から作る。手で直さない
package io.github.ichir0roie.archieves.api

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

@Serializable
data class AiCommentRead(
    @SerialName("game_id")
    val gameId: Int,
    val body: String,
    val author: String,
    @SerialName("updated_at")
    val updatedAt: String,
)

/** white / black / red / orange / yellow / green / blue / purple / pink */
typealias ArrowColor = String

@Serializable
data class EndSheetRead(
    val id: Int,
    val number: Int,
    @SerialName("recorded_at")
    val recordedAt: String,
    val comment: String? = null,
    val points: List<PointRead>,
    @SerialName("has_photo")
    val hasPhoto: Boolean,
)

@Serializable
data class GameRead(
    @SerialName("recorded_at")
    val recordedAt: String,
    @SerialName("game_size")
    val gameSize: Int? = null,
    @SerialName("bow_type")
    val bowType: String? = null,
    @SerialName("arrow_diameter_mm")
    val arrowDiameterMm: Int? = null,
    @SerialName("all_in")
    val allIn: Boolean,
    val backfilled: Boolean,
    @SerialName("nock_color")
    val nockColor: String? = null,
    @SerialName("fletch_color")
    val fletchColor: ArrowColor? = null,
    val place: String? = null,
    val venue: Venue? = null,
    val weather: Weather? = null,
    @SerialName("wind_speed")
    val windSpeed: WindSpeed? = null,
    @SerialName("wind_direction")
    val windDirection: WindDirection? = null,
    @SerialName("user_id")
    val userId: Int,
    val id: Int,
    @SerialName("match_id")
    val matchId: String? = null,
    @SerialName("deleted_at")
    val deletedAt: String? = null,
)

@Serializable
data class GameScoreSummary(
    @SerialName("game_id")
    val gameId: Int,
    @SerialName("total_score")
    val totalScore: Int,
    @SerialName("end_average")
    val endAverage: Double? = null,
    @SerialName("point_average")
    val pointAverage: Double? = null,
)

@Serializable
data class GameSheetRead(
    val id: Int,
    @SerialName("client_key")
    val clientKey: String? = null,
    @SerialName("user_id")
    val userId: Int,
    @SerialName("recorded_at")
    val recordedAt: String,
    @SerialName("game_size")
    val gameSize: Int? = null,
    @SerialName("bow_type")
    val bowType: String? = null,
    @SerialName("arrow_diameter_mm")
    val arrowDiameterMm: Int? = null,
    @SerialName("all_in")
    val allIn: Boolean,
    val backfilled: Boolean,
    @SerialName("nock_color")
    val nockColor: String? = null,
    @SerialName("fletch_color")
    val fletchColor: ArrowColor? = null,
    val place: String? = null,
    val venue: Venue? = null,
    val weather: Weather? = null,
    @SerialName("wind_speed")
    val windSpeed: WindSpeed? = null,
    @SerialName("wind_direction")
    val windDirection: WindDirection? = null,
    @SerialName("match_id")
    val matchId: String? = null,
    val comment: String? = null,
    @SerialName("ai_comment")
    val aiComment: AiCommentRead? = null,
    val revision: String,
    val rounds: List<RoundSheetRead>,
)

@Serializable
data class PointRead(
    val number: Int,
    val score: Int,
    val x: Double? = null,
    val y: Double? = null,
    @SerialName("recorded_at")
    val recordedAt: String,
    @SerialName("shot_at")
    val shotAt: String? = null,
    val id: Int,
    @SerialName("end_id")
    val endId: Int,
    @SerialName("user_id")
    val userId: Int,
    @SerialName("x_cm")
    val xCm: Double? = null,
    @SerialName("y_cm")
    val yCm: Double? = null,
)

@Serializable
data class RoundSheetRead(
    val id: Int,
    val number: Int,
    @SerialName("recorded_at")
    val recordedAt: String,
    @SerialName("end_size")
    val endSize: Int,
    @SerialName("round_size")
    val roundSize: Int? = null,
    @SerialName("distance_m")
    val distanceM: Int,
    @SerialName("target_type")
    val targetType: String,
    val comment: String? = null,
    val ends: List<EndSheetRead>,
)

/** outdoor / indoor */
typealias Venue = String

/** sunny / cloudy / rain / snow */
typealias Weather = String

/** head / tail / left / right / shifting */
typealias WindDirection = String

/** calm / light / moderate / strong */
typealias WindSpeed = String
