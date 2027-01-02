// source/back の `python -m tools.dump_kotlin_types` が openapi.json から作る。手で直さない
package io.github.ichir0roie.archieves.api

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

@Serializable
data class AccessTokenCreate(
    val name: String,
    @SerialName("expires_in_days")
    val expiresInDays: Int,
)

@Serializable
data class AccessTokenCreated(
    val id: Int,
    val name: String,
    @SerialName("token_prefix")
    val tokenPrefix: String,
    @SerialName("created_at")
    val createdAt: String,
    @SerialName("expires_at")
    val expiresAt: String,
    val token: String,
)

@Serializable
data class AccessTokenRead(
    val id: Int,
    val name: String,
    @SerialName("token_prefix")
    val tokenPrefix: String,
    @SerialName("created_at")
    val createdAt: String,
    @SerialName("expires_at")
    val expiresAt: String,
)

@Serializable
data class AiBillingRead(
    @SerialName("accepts_subscription")
    val acceptsSubscription: Boolean,
    val price: AiPriceRead,
    val plan: AiPlanRead? = null,
    val invoices: List<AiInvoiceRead>,
)

@Serializable
data class AiCommentRead(
    @SerialName("game_id")
    val gameId: Int,
    val body: String,
    val author: String,
    @SerialName("updated_at")
    val updatedAt: String,
)

@Serializable
data class AiCommentStateRead(
    val status: AiJobStatus? = null,
    @SerialName("can_request")
    val canRequest: Boolean,
    val funding: AiFunding? = null,
    @SerialName("free_remaining")
    val freeRemaining: Int,
    @SerialName("raises_to_usd")
    val raisesToUsd: Int? = null,
    @SerialName("limit_reached")
    val limitReached: Boolean,
)

@Serializable
data class AiCommentWrite(
    val body: String,
)

/** complimentary / free / organization / subscription */
typealias AiFunding = String

@Serializable
data class AiInvoiceRead(
    val month: String,
    @SerialName("user_count")
    val userCount: Int,
    val uses: Int,
    @SerialName("total_usd")
    val totalUsd: Int,
)

/** pending / running / done / failed */
typealias AiJobStatus = String

@Serializable
data class AiPlanRead(
    val month: String,
    @SerialName("user_count")
    val userCount: Int,
    val uses: Int,
    @SerialName("max_usd")
    val maxUsd: Int,
    @SerialName("total_usd")
    val totalUsd: Int,
    @SerialName("is_ending")
    val isEnding: Boolean,
)

@Serializable
data class AiPriceRead(
    @SerialName("free_uses")
    val freeUses: Int,
    val tiers: List<AiPriceTierRead>,
    @SerialName("max_comments_per_day")
    val maxCommentsPerDay: Int,
)

@Serializable
data class AiPriceTierRead(
    @SerialName("max_uses")
    val maxUses: Int? = null,
    @SerialName("monthly_usd")
    val monthlyUsd: Int,
)

@Serializable
data class AiSettingRead(
    val consented: Boolean,
    val complimentary: Boolean,
    @SerialName("free_limit")
    val freeLimit: Int,
    @SerialName("free_remaining")
    val freeRemaining: Int,
    @SerialName("organization_subscribes")
    val organizationSubscribes: Boolean,
    val billing: AiBillingRead,
)

@Serializable
data class AiSettingWrite(
    val consented: Boolean,
)

@Serializable
data class AiSubscriptionWrite(
    @SerialName("max_usd")
    val maxUsd: Int,
)

/** place / venue / weather / wind_speed / wind_direction */
typealias AnalysisCondition = String

@Serializable
data class AnnouncementRead(
    val id: Int,
    @SerialName("published_at")
    val publishedAt: String,
    val body: String,
)

/** white / black / red / orange / yellow / green / blue / purple / pink */
typealias ArrowColor = String

@Serializable
data class ArrowGroup(
    @SerialName("bow_type")
    val bowType: String? = null,
    @SerialName("distance_m")
    val distanceM: Int,
    @SerialName("target_type")
    val targetType: String,
    @SerialName("arrow_count")
    val arrowCount: Int,
    @SerialName("average_score")
    val averageScore: Double,
    @SerialName("positioned_count")
    val positionedCount: Int,
    @SerialName("center_x_cm")
    val centerXCm: Double? = null,
    @SerialName("center_y_cm")
    val centerYCm: Double? = null,
    @SerialName("spread_cm")
    val spreadCm: Double? = null,
    @SerialName("is_off_center")
    val isOffCenter: Boolean? = null,
)

@Serializable
data class Body_import_export_file_api_v1_import_post(
    val source: ImportSource,
    val file: String,
)

@Serializable
data class CommentWrite(
    val body: String,
)

@Serializable
data class ConditionScore(
    val condition: AnalysisCondition,
    val value: String,
    @SerialName("game_count")
    val gameCount: Int,
    @SerialName("arrow_count")
    val arrowCount: Int,
    @SerialName("average_score")
    val averageScore: Double,
)

@Serializable
data class DiaryCreate(
    val body: String,
)

@Serializable
data class DiaryImport(
    val diaries: List<DiaryImportItem>,
)

@Serializable
data class DiaryImportItem(
    val body: String,
    @SerialName("written_at")
    val writtenAt: String,
)

@Serializable
data class DiaryImportResult(
    val imported: List<DiaryRead>,
    val skipped: Int,
)

@Serializable
data class DiaryRead(
    val id: Int,
    @SerialName("user_id")
    val userId: Int,
    val body: String,
    @SerialName("created_at")
    val createdAt: String,
)

@Serializable
data class DiaryUpdate(
    val body: String,
)

@Serializable
data class DisplayUploadCreate(
    @SerialName("content_length")
    val contentLength: Int,
)

@Serializable
data class DisplayUploadRead(
    @SerialName("display_key")
    val displayKey: String,
    @SerialName("upload_url")
    val uploadUrl: String,
    @SerialName("upload_headers")
    val uploadHeaders: Map<String, String>,
)

@Serializable
data class EndCommentRead(
    val body: String,
    val id: Int,
    @SerialName("user_id")
    val userId: Int,
    @SerialName("end_id")
    val endId: Int,
)

@Serializable
data class EndCreate(
    val number: Int,
    @SerialName("recorded_at")
    val recordedAt: String,
)

@Serializable
data class EndOrderScore(
    val number: Int,
    @SerialName("arrow_count")
    val arrowCount: Int,
    @SerialName("average_score")
    val averageScore: Double,
)

@Serializable
data class EndPhotoRead(
    val id: Int,
    @SerialName("end_id")
    val endId: Int,
    val status: String,
    val width: Int? = null,
    val height: Int? = null,
    val rectified: Boolean,
    @SerialName("display_extent")
    val displayExtent: Double? = null,
    val estimates: List<EstimatedArrowRead>,
    @SerialName("alignment_points")
    val alignmentPoints: List<List<Double>>? = null,
    @SerialName("aligned_manually")
    val alignedManually: Boolean,
    @SerialName("analyzer_version")
    val analyzerVersion: String? = null,
    val error: String? = null,
    @SerialName("created_at")
    val createdAt: String,
    @SerialName("processed_at")
    val processedAt: String? = null,
    @SerialName("original_url")
    val originalUrl: String,
    @SerialName("display_url")
    val displayUrl: String? = null,
)

@Serializable
data class EndRead(
    val number: Int,
    @SerialName("recorded_at")
    val recordedAt: String,
    val id: Int,
    @SerialName("round_id")
    val roundId: Int,
    @SerialName("user_id")
    val userId: Int,
)

@Serializable
data class EndScoreSummary(
    @SerialName("end_id")
    val endId: Int,
    @SerialName("round_id")
    val roundId: Int,
    val number: Int,
    @SerialName("recorded_at")
    val recordedAt: String,
    @SerialName("arrow_count")
    val arrowCount: Int,
    @SerialName("total_score")
    val totalScore: Int,
    @SerialName("average_score")
    val averageScore: Double? = null,
)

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
data class EndSheetWrite(
    val id: Int? = null,
    val number: Int,
    @SerialName("recorded_at")
    val recordedAt: String,
    val comment: String? = null,
    val points: List<PointSheetWrite>,
)

@Serializable
data class EndSteadiness(
    @SerialName("end_size")
    val endSize: Int,
    @SerialName("end_count")
    val endCount: Int,
    val average: Double,
    val lower: Double,
    val upper: Double,
)

@Serializable
data class EndUpdate(
    val number: Int? = null,
    @SerialName("recorded_at")
    val recordedAt: String? = null,
)

@Serializable
data class ErrorReportCreate(
    val kind: ErrorReportKind,
    @SerialName("status_code")
    val statusCode: Int,
    @SerialName("page_path")
    val pagePath: String,
    val method: String? = null,
    @SerialName("api_path")
    val apiPath: String? = null,
    val message: String? = null,
)

/** page / api */
typealias ErrorReportKind = String

@Serializable
data class EstimatedArrowRead(
    val x: Double,
    val y: Double,
    val confidence: Double,
)

@Serializable
data class EstimatedArrowWrite(
    val x: Double,
    val y: Double,
    val confidence: Double,
)

@Serializable
data class FeedbackCreate(
    val body: String,
    val email: String? = null,
)

@Serializable
data class FeedbackRead(
    val id: Int,
    @SerialName("user_id")
    val userId: Int,
    val email: String? = null,
    val body: String,
    @SerialName("created_at")
    val createdAt: String,
    val reply: String? = null,
    @SerialName("replied_at")
    val repliedAt: String? = null,
)

@Serializable
data class FinancesRead(
    val months: List<MonthlyFinanceRead>,
    @SerialName("accepts_tips")
    val acceptsTips: Boolean,
    @SerialName("my_tip_usd")
    val myTipUsd: Int,
)

@Serializable
data class GameCommentRead(
    val body: String,
    val id: Int,
    @SerialName("user_id")
    val userId: Int,
    @SerialName("game_id")
    val gameId: Int,
)

@Serializable
data class GameComments(
    val game: GameCommentRead? = null,
    val rounds: List<RoundCommentRead>,
    val ends: List<EndCommentRead>,
)

@Serializable
data class GameCreate(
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
)

@Serializable
data class GameKindOptions(
    @SerialName("bow_types")
    val bowTypes: List<String>,
    @SerialName("distances_m")
    val distancesM: List<Int>,
    @SerialName("target_types")
    val targetTypes: List<String>,
    @SerialName("end_sizes")
    val endSizes: List<Int>,
    @SerialName("round_sizes")
    val roundSizes: List<Int>,
    @SerialName("game_sizes")
    val gameSizes: List<Int>,
    val places: List<String>,
    val venues: List<Venue>,
    val weathers: List<Weather>,
    @SerialName("wind_speeds")
    val windSpeeds: List<WindSpeed>,
    @SerialName("wind_directions")
    val windDirections: List<WindDirection>,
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
data class GameSheetWrite(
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
    val id: Int? = null,
    @SerialName("client_key")
    val clientKey: String? = null,
    @SerialName("match_id")
    val matchId: String? = null,
    val comment: String? = null,
    val rounds: List<RoundSheetWrite>,
    @SerialName("base_revision")
    val baseRevision: String? = null,
    val finished: Boolean,
)

@Serializable
data class GameUpdate(
    @SerialName("recorded_at")
    val recordedAt: String? = null,
    @SerialName("game_size")
    val gameSize: Int? = null,
    @SerialName("bow_type")
    val bowType: String? = null,
    @SerialName("arrow_diameter_mm")
    val arrowDiameterMm: Int? = null,
    @SerialName("all_in")
    val allIn: Boolean? = null,
    val backfilled: Boolean? = null,
    val place: String? = null,
    val venue: Venue? = null,
    val weather: Weather? = null,
    @SerialName("wind_speed")
    val windSpeed: WindSpeed? = null,
    @SerialName("wind_direction")
    val windDirection: WindDirection? = null,
)

@Serializable
data class ImportResult(
    val games: Int,
    val rounds: Int,
    val ends: Int,
    val points: Int,
    val diaries: Int,
    @SerialName("sight_marks")
    val sightMarks: Int,
)

/** android_mytargets / archieves */
typealias ImportSource = String

@Serializable
data class MatchCreate(
    val title: String? = null,
    val description: String? = null,
    @SerialName("game_size")
    val gameSize: Int,
    @SerialName("round_size")
    val roundSize: Int,
    @SerialName("end_size")
    val endSize: Int,
    @SerialName("held_at")
    val heldAt: String? = null,
)

@Serializable
data class MatchDetail(
    @SerialName("game_size")
    val gameSize: Int,
    @SerialName("round_size")
    val roundSize: Int,
    @SerialName("end_size")
    val endSize: Int,
    val id: String,
    @SerialName("held_at")
    val heldAt: String,
    val title: String? = null,
    val description: String? = null,
    val organizer: RankedUser? = null,
    @SerialName("game_count")
    val gameCount: Int,
    @SerialName("organized_by_me")
    val organizedByMe: Boolean,
    @SerialName("my_game_count")
    val myGameCount: Int,
    val result: MatchStanding,
)

@Serializable
data class MatchEntry(
    val rank: Int,
    @SerialName("game_id")
    val gameId: Int,
    val user: RankedUser,
    @SerialName("bow_type")
    val bowType: String? = null,
    @SerialName("distance_m")
    val distanceM: Int,
    @SerialName("total_score")
    val totalScore: Int,
    @SerialName("arrow_count")
    val arrowCount: Int,
    @SerialName("x_count")
    val xCount: Int,
    @SerialName("ten_count")
    val tenCount: Int,
    @SerialName("miss_count")
    val missCount: Int,
    @SerialName("point_average")
    val pointAverage: Double,
    @SerialName("deviation_score")
    val deviationScore: Double,
)

@Serializable
data class MatchRead(
    @SerialName("game_size")
    val gameSize: Int,
    @SerialName("round_size")
    val roundSize: Int,
    @SerialName("end_size")
    val endSize: Int,
    val id: String,
    @SerialName("held_at")
    val heldAt: String,
    val title: String? = null,
    val description: String? = null,
    val organizer: RankedUser? = null,
    @SerialName("game_count")
    val gameCount: Int,
    @SerialName("organized_by_me")
    val organizedByMe: Boolean,
    @SerialName("my_game_count")
    val myGameCount: Int,
)

@Serializable
data class MatchStanding(
    val statistics: MatchStatistics,
    val entries: List<MatchEntry>,
)

@Serializable
data class MatchStatistics(
    val count: Int,
    val average: Double? = null,
    @SerialName("standard_deviation")
    val standardDeviation: Double? = null,
    val median: Double? = null,
    val max: Int? = null,
    val min: Int? = null,
)

@Serializable
data class MatchUpdate(
    val title: String? = null,
    val description: String? = null,
)

@Serializable
data class MeRead(
    val name: String,
    val nickname: String? = null,
    @SerialName("region_id")
    val regionId: Int? = null,
    val id: Int,
    val sub: String? = null,
    @SerialName("organization_id")
    val organizationId: Int? = null,
    @SerialName("is_admin")
    val isAdmin: Boolean,
    @SerialName("profile_visibility")
    val profileVisibility: Visibility,
    @SerialName("ranking_visibility")
    val rankingVisibility: Visibility,
    @SerialName("score_visibility")
    val scoreVisibility: Visibility,
    @SerialName("diary_visibility")
    val diaryVisibility: Visibility,
)

@Serializable
data class MonthlyFinanceRead(
    val month: String,
    @SerialName("subscription_usd")
    val subscriptionUsd: Double,
    @SerialName("tip_usd")
    val tipUsd: Double,
    @SerialName("ai_usd")
    val aiUsd: Double,
    @SerialName("aws_usd")
    val awsUsd: Double,
    @SerialName("fee_usd")
    val feeUsd: Double,
    @SerialName("maintenance_usd")
    val maintenanceUsd: Double,
    @SerialName("balance_usd")
    val balanceUsd: Double,
)

@Serializable
data class MyOrganizationRead(
    val organization: OrganizationSummary? = null,
    @SerialName("is_manager")
    val isManager: Boolean,
    @SerialName("requested_organization")
    val requestedOrganization: OrganizationSummary? = null,
    @SerialName("pending_requests")
    val pendingRequests: Int,
)

@Serializable
data class MyOrganizationWrite(
    val name: String? = null,
)

@Serializable
data class OrganizationCreate(
    val name: String,
    @SerialName("formal_name")
    val formalName: String? = null,
    val description: String? = null,
    @SerialName("homepage_url")
    val homepageUrl: String? = null,
    val location: String? = null,
    @SerialName("parent_organization_id")
    val parentOrganizationId: Int? = null,
)

@Serializable
data class OrganizationMemberRead(
    @SerialName("user_id")
    val userId: Int,
    @SerialName("user_name")
    val userName: String,
    @SerialName("user_nickname")
    val userNickname: String? = null,
    @SerialName("is_manager")
    val isManager: Boolean,
)

@Serializable
data class OrganizationMemberUpdate(
    @SerialName("is_manager")
    val isManager: Boolean,
)

@Serializable
data class OrganizationMembersRead(
    val requests: List<OrganizationRequestRead>,
    val members: List<OrganizationMemberRead>,
)

@Serializable
data class OrganizationRead(
    val name: String,
    @SerialName("formal_name")
    val formalName: String? = null,
    val description: String? = null,
    @SerialName("homepage_url")
    val homepageUrl: String? = null,
    val location: String? = null,
    @SerialName("parent_organization_id")
    val parentOrganizationId: Int? = null,
    val id: Int,
    @SerialName("parent_organization")
    val parentOrganization: OrganizationSummary? = null,
)

@Serializable
data class OrganizationRequestRead(
    val id: Int,
    @SerialName("user_id")
    val userId: Int,
    @SerialName("user_name")
    val userName: String,
    @SerialName("user_nickname")
    val userNickname: String? = null,
    @SerialName("created_at")
    val createdAt: String,
)

@Serializable
data class OrganizationSummary(
    val id: Int,
    val name: String,
)

@Serializable
data class PhotoAnalysisWrite(
    @SerialName("display_key")
    val displayKey: String,
    @SerialName("analyzer_version")
    val analyzerVersion: String,
    val width: Int,
    val height: Int,
    val rectified: Boolean,
    @SerialName("display_extent")
    val displayExtent: Double? = null,
    val homography: List<List<Double>>? = null,
    val estimates: List<EstimatedArrowWrite>,
    @SerialName("alignment_points")
    val alignmentPoints: List<List<Double>>? = null,
)

@Serializable
data class PhotoUploadCreate(
    @SerialName("content_type")
    val contentType: String,
    @SerialName("content_length")
    val contentLength: Int,
    @SerialName("display_content_length")
    val displayContentLength: Int,
)

@Serializable
data class PhotoUploadRead(
    val photo: EndPhotoRead,
    @SerialName("upload_url")
    val uploadUrl: String,
    @SerialName("upload_headers")
    val uploadHeaders: Map<String, String>,
    val display: DisplayUploadRead,
)

@Serializable
data class PointCreate(
    val number: Int,
    val score: Int,
    val x: Double,
    val y: Double,
    @SerialName("recorded_at")
    val recordedAt: String,
    @SerialName("shot_at")
    val shotAt: String? = null,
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
data class PointSheetWrite(
    val id: Int? = null,
    val number: Int,
    val score: Int,
    val x: Double? = null,
    val y: Double? = null,
    @SerialName("recorded_at")
    val recordedAt: String,
    @SerialName("shot_at")
    val shotAt: String? = null,
)

@Serializable
data class PointUpdate(
    val number: Int? = null,
    val score: Int? = null,
    val x: Double? = null,
    val y: Double? = null,
    @SerialName("recorded_at")
    val recordedAt: String? = null,
    @SerialName("shot_at")
    val shotAt: String? = null,
)

@Serializable
data class PracticeGoalRead(
    @SerialName("weekly_arrows")
    val weeklyArrows: Int? = null,
    val week: PracticePeriod,
    val month: PracticePeriod,
    @SerialName("streak_weeks")
    val streakWeeks: Int,
    @SerialName("best_streak_weeks")
    val bestStreakWeeks: Int,
    @SerialName("achieved_weeks")
    val achievedWeeks: Int,
    @SerialName("recent_weeks")
    val recentWeeks: List<PracticeWeek>,
)

@Serializable
data class PracticeGoalWrite(
    @SerialName("weekly_arrows")
    val weeklyArrows: Int? = null,
)

@Serializable
data class PracticePeriod(
    val start: String,
    val end: String,
    val arrows: Int,
    val goal: Int? = null,
)

@Serializable
data class PracticeWeek(
    val start: String,
    val arrows: Int,
    val goal: Int? = null,
    val achieved: Boolean,
)

@Serializable
data class PublicUserRead(
    val id: Int,
    val name: String,
    val nickname: String? = null,
    val organization: OrganizationSummary? = null,
)

@Serializable
data class RankedUser(
    val id: Int,
    val name: String,
    @SerialName("profile_visible")
    val profileVisible: Boolean,
)

@Serializable
data class RoundCommentRead(
    val body: String,
    val id: Int,
    @SerialName("user_id")
    val userId: Int,
    @SerialName("round_id")
    val roundId: Int,
)

@Serializable
data class RoundCreate(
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
)

@Serializable
data class RoundHalves(
    val first: Double,
    val second: Double,
)

@Serializable
data class RoundRead(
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
    val id: Int,
    @SerialName("game_id")
    val gameId: Int,
    @SerialName("user_id")
    val userId: Int,
    @SerialName("deleted_at")
    val deletedAt: String? = null,
)

@Serializable
data class RoundScoreSummary(
    @SerialName("round_id")
    val roundId: Int,
    @SerialName("game_id")
    val gameId: Int,
    val number: Int,
    @SerialName("recorded_at")
    val recordedAt: String,
    @SerialName("arrow_count")
    val arrowCount: Int,
    @SerialName("total_score")
    val totalScore: Int,
    @SerialName("average_score")
    val averageScore: Double? = null,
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

@Serializable
data class RoundSheetWrite(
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
    val id: Int? = null,
    val comment: String? = null,
    val ends: List<EndSheetWrite>,
)

@Serializable
data class RoundUpdate(
    val number: Int? = null,
    @SerialName("recorded_at")
    val recordedAt: String? = null,
    @SerialName("end_size")
    val endSize: Int? = null,
    @SerialName("round_size")
    val roundSize: Int? = null,
    @SerialName("distance_m")
    val distanceM: Int? = null,
    @SerialName("target_type")
    val targetType: String? = null,
)

@Serializable
data class ScoreAnalysis(
    @SerialName("arrow_count")
    val arrowCount: Int,
    val distribution: List<ScoreCount>,
    val groups: List<ArrowGroup>,
    val steadiness: List<EndSteadiness>,
    @SerialName("by_end")
    val byEnd: List<EndOrderScore>,
    val halves: RoundHalves? = null,
    val conditions: List<ConditionScore>,
)

@Serializable
data class ScoreCount(
    val score: Int,
    val count: Int,
)

@Serializable
data class ScoreStatistics(
    val count: Int,
    val total: Int,
    val min: Int? = null,
    val max: Int? = null,
    val average: Double? = null,
    val median: Double? = null,
)

@Serializable
data class SharedGameRead(
    val id: Int,
    @SerialName("owner_name")
    val ownerName: String,
    @SerialName("recorded_at")
    val recordedAt: String,
    @SerialName("bow_type")
    val bowType: String? = null,
    val comment: String? = null,
    val rounds: List<RoundSheetRead>,
)

@Serializable
data class SightMarkRead(
    val id: Int,
    @SerialName("bow_type")
    val bowType: String,
    @SerialName("distance_m")
    val distanceM: Int,
    val value: String,
    val note: String? = null,
    @SerialName("recorded_on")
    val recordedOn: String,
)

@Serializable
data class SightMarkWrite(
    @SerialName("bow_type")
    val bowType: String,
    @SerialName("distance_m")
    val distanceM: Int,
    val value: String,
    val note: String? = null,
    @SerialName("recorded_on")
    val recordedOn: String,
)

@Serializable
data class TipWrite(
    @SerialName("amount_usd")
    val amountUsd: Int,
)

@Serializable
data class TodayMenuRead(
    @SerialName("menu_date")
    val menuDate: String,
    val body: String,
    val author: String,
    @SerialName("updated_at")
    val updatedAt: String,
)

@Serializable
data class TodayMenuStateRead(
    @SerialName("menu_date")
    val menuDate: String,
    val menu: TodayMenuRead? = null,
    val status: AiJobStatus? = null,
    @SerialName("can_request")
    val canRequest: Boolean,
    @SerialName("needs_consent")
    val needsConsent: Boolean,
    val funding: AiFunding? = null,
    @SerialName("free_remaining")
    val freeRemaining: Int,
    @SerialName("raises_to_usd")
    val raisesToUsd: Int? = null,
    @SerialName("limit_reached")
    val limitReached: Boolean,
)

@Serializable
data class TodayMenuWrite(
    val body: String,
)

@Serializable
data class UserCreate(
    val name: String,
    val nickname: String? = null,
    @SerialName("region_id")
    val regionId: Int? = null,
)

@Serializable
data class UserProfile(
    val user: PublicUserRead,
    @SerialName("game_count")
    val gameCount: Int,
    @SerialName("period_start")
    val periodStart: String? = null,
    @SerialName("period_end")
    val periodEnd: String? = null,
    val rounds: ScoreStatistics,
    val ends: ScoreStatistics,
    val points: ScoreStatistics,
    @SerialName("recent_game_ids")
    val recentGameIds: List<Int>? = null,
    @SerialName("recent_diaries")
    val recentDiaries: List<DiaryRead>? = null,
)

@Serializable
data class UserRanking(
    val rank: Int,
    val user: RankedUser,
    val value: Double,
    @SerialName("round_count")
    val roundCount: Int,
    @SerialName("arrow_count")
    val arrowCount: Int,
)

@Serializable
data class UserUpdate(
    val name: String? = null,
    val nickname: String? = null,
    @SerialName("region_id")
    val regionId: Int? = null,
    @SerialName("profile_visibility")
    val profileVisibility: Visibility? = null,
    @SerialName("ranking_visibility")
    val rankingVisibility: Visibility? = null,
    @SerialName("score_visibility")
    val scoreVisibility: Visibility? = null,
    @SerialName("diary_visibility")
    val diaryVisibility: Visibility? = null,
)

/** outdoor / indoor */
typealias Venue = String

/** private / organization / public */
typealias Visibility = String

/** sunny / cloudy / rain / snow */
typealias Weather = String

/** head / tail / left / right / shifting */
typealias WindDirection = String

/** calm / light / moderate / strong */
typealias WindSpeed = String
