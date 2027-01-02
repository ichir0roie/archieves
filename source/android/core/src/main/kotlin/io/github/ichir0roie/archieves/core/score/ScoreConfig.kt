package io.github.ichir0roie.archieves.core.score

import kotlinx.serialization.Serializable

// ゲームの設定の決まり。Web の source/front/src/lib/score/scoreConfig.ts と、API の app/core/scoring.py・
// target_types.py と揃える

public const val MIN_GAME_SIZE: Int = 1
public const val MAX_GAME_SIZE: Int = 100
public const val MIN_ROUND_SIZE: Int = 1
public const val MAX_ROUND_SIZE: Int = 100
public const val MIN_END_SIZE: Int = 1
public const val MAX_END_SIZE: Int = 100
public const val MIN_DISTANCE_M: Int = 1
public const val MAX_DISTANCE_M: Int = 100
public const val MIN_ARROW_DIAMETER_MM: Int = 1
public const val MAX_ARROW_DIAMETER_MM: Int = 30
public const val MIN_TARGET_SIZE_CM: Int = 10
public const val MAX_TARGET_SIZE_CM: Int = 200
public const val MAX_COMMENT_LENGTH: Int = 1000

public const val DEFAULT_GAME_SIZE: Int = 2
public const val DEFAULT_ROUND_SIZE: Int = 6
public const val DEFAULT_END_SIZE: Int = 6
public const val DEFAULT_DISTANCE_M: Int = 70
public const val DEFAULT_ARROW_DIAMETER_MM: Int = 5
public const val DEFAULT_TARGET_TYPE: String = "122cm"
public const val DEFAULT_BOW_TYPE: String = "recurve"
public const val COMPOUND_BOW: String = "compound"

/** 弓の種類を自由入力の名前で持つときの長さ。API の BOW_TYPE_MAX_LENGTH と揃える */
public const val BOW_TYPE_MAX_LENGTH: Int = 20

/** 場所の名前の長さ。API の app/core/places.py の PLACE_MAX_LENGTH と揃える */
public const val PLACE_MAX_LENGTH: Int = 50

/** 設定の画面に並べる弓。表示名は app の文言 */
public val BOW_TYPES: List<String> = listOf(DEFAULT_BOW_TYPE, COMPOUND_BOW, "barebow")

/** 設定の画面に並べる的。122cm は屋外のリカーブ、80cm は屋外の短い距離とコンパウンド、40cm は屋内 18m */
public val TARGET_TYPES: List<String> = listOf(DEFAULT_TARGET_TYPE, "80cm", "40cm")

public val DISTANCE_PRESETS_M: List<Int> = listOf(18, 30, 50, 60, 70, 90)

private val SIZE_CM = Regex("""^(\d+(?:\.\d+)?)cm$""")

/** その他の的の名前。大きさは名前から読む(targetSizeCm) */
public fun customTargetType(sizeCm: Int): String = "${sizeCm}cm"

/** 的の直径(cm)。読めない名前(取り込んだ古い記録の "unknown" など)は既定の的にする */
public fun targetSizeCm(targetType: String): Double =
    SIZE_CM
        .find(targetType)
        ?.groupValues
        ?.get(1)
        ?.toDouble() ?: targetSizeCm(DEFAULT_TARGET_TYPE)

private fun isSelectableTargetType(targetType: String): Boolean =
    targetType in TARGET_TYPES ||
        targetType.removeSuffix("cm").toIntOrNull()?.let {
            customTargetType(it) == targetType && it in MIN_TARGET_SIZE_CM..MAX_TARGET_SIZE_CM
        } == true

/** インナー10 で採点する弓か。コンパウンドは X の輪だけが 10 点。設定では選ばせず、弓の種類で決める */
public fun isInnerTenBow(bowType: String?): Boolean = bowType == COMPOUND_BOW

/** 矢の羽根の色(API の ArrowColor)。画面に並べる順 */
public val ARROW_COLORS: List<String> = listOf("green", "orange", "pink", "yellow", "red", "blue", "purple", "white", "black")

private val NOCK_COLOR = Regex("^#[0-9a-f]{6}$")

/** ノックの色(#rrggbb、小文字)か。API の NOCK_COLOR_PATTERN と同じ */
public fun isNockColor(value: String): Boolean = NOCK_COLOR.matches(value)

// 屋内外・天気・風の選択肢。並べる順。API の app/core/conditions.py と揃える
public const val INDOOR: String = "indoor"
public const val CALM: String = "calm"
public val VENUES: List<String> = listOf("outdoor", INDOOR)
public val WEATHERS: List<String> = listOf("sunny", "cloudy", "rain", "snow")
public val WIND_SPEEDS: List<String> = listOf(CALM, "light", "moderate", "strong")
public val WIND_DIRECTIONS: List<String> = listOf("head", "tail", "left", "right", "shifting")

/** ゲームをした時の屋内外・天気・風。選ばなければ null */
@Serializable
public data class GameConditions(
    val venue: String? = null,
    val weather: String? = null,
    val windSpeed: String? = null,
    /** 的に向かう射手から見た、風の来る方 */
    val windDirection: String? = null,
) {
    val isValid: Boolean
        get() =
            (venue == null || venue in VENUES) &&
                (weather == null || weather in WEATHERS) &&
                (windSpeed == null || windSpeed in WIND_SPEEDS) &&
                (windDirection == null || windDirection in WIND_DIRECTIONS)

    /** 選び直したことで意味を失う欄を消す。屋内なら天気と風、無風なら風の向き */
    public fun withoutMeaningless(): GameConditions =
        when {
            venue == INDOOR -> GameConditions(venue = INDOOR)
            windSpeed == CALM -> copy(windDirection = null)
            else -> this
        }
}

/**
 * ゲームの入れ方。TARGET は的を押す、NUMBER_PAD は数字のボタンで点数だけ、PHOTO はエンドごとに的の写真を撮り、
 * 写真を見ながら矢を直す。始めるときに決め、途中では変えない
 */
public enum class InputMode {
    TARGET,
    NUMBER_PAD,
    PHOTO,
}

/** 始める前の設定の画面で決める、ゲームの形。ゲームの中のラウンドは同じ設定にする */
@Serializable
public data class RoundSetup(
    /** BOW_TYPES のどれか、またはその他で入力した名前 */
    val bowType: String = DEFAULT_BOW_TYPE,
    val distanceM: Int = DEFAULT_DISTANCE_M,
    val targetType: String = DEFAULT_TARGET_TYPE,
    /** 1 エンドの矢の数 */
    val endSize: Int = DEFAULT_END_SIZE,
    /** 1 ラウンドのエンドの数 */
    val roundSize: Int = DEFAULT_ROUND_SIZE,
    /** ゲームのラウンドの数 */
    val gameSize: Int = DEFAULT_GAME_SIZE,
    val arrowDiameterMm: Int = DEFAULT_ARROW_DIAMETER_MM,
    /** インサイドアウト */
    val allIn: Boolean = false,
    /**
     * 矢のノック・羽根の色。写真モードで、同じ的のほかの人の矢と自分の矢を見分ける。ノックは矢の写真から
     * 測った色(#rrggbb)で、写真モードはこれが無いと始められない
     */
    val nockColor: String? = null,
    val fletchColor: String? = null,
    /** ゲームをした場所の名前。次のゲームも同じ場所で始める */
    val place: String? = null,
    val conditions: GameConditions = GameConditions(),
) {
    /** API が受ける設定か。端末に残した前回の設定は、決まりが変わる前のものかもしれない */
    val isValid: Boolean
        get() =
            bowType.isNotBlank() &&
                bowType.length <= BOW_TYPE_MAX_LENGTH &&
                distanceM in MIN_DISTANCE_M..MAX_DISTANCE_M &&
                isSelectableTargetType(targetType) &&
                endSize in MIN_END_SIZE..MAX_END_SIZE &&
                roundSize in MIN_ROUND_SIZE..MAX_ROUND_SIZE &&
                gameSize in MIN_GAME_SIZE..MAX_GAME_SIZE &&
                arrowDiameterMm in MIN_ARROW_DIAMETER_MM..MAX_ARROW_DIAMETER_MM &&
                (nockColor == null || isNockColor(nockColor)) &&
                (fletchColor == null || fletchColor in ARROW_COLORS) &&
                (place == null || (place.isNotBlank() && place.length <= PLACE_MAX_LENGTH)) &&
                conditions.isValid
}

/** 設定で小さくできる数の下限。記録した矢・エンド・ラウンドの数より小さくはできない */
public data class SetupMinSizes(
    val endSize: Int = MIN_END_SIZE,
    val roundSize: Int = MIN_ROUND_SIZE,
    val gameSize: Int = MIN_GAME_SIZE,
)
