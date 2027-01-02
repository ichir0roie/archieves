package io.github.ichir0roie.archieves.ui.sight

import androidx.compose.runtime.Composable
import androidx.compose.ui.res.stringResource
import io.github.ichir0roie.archieves.R
import io.github.ichir0roie.archieves.api.SightMarkRead
import io.github.ichir0roie.archieves.core.score.BOW_TYPES
import io.github.ichir0roie.archieves.data.StoreKey
import io.github.ichir0roie.archieves.data.storeKey

// 照準の目盛り帳の決まり。Web の source/front/src/lib/score/sightMarks.ts と揃える

/** 欄の長さ。API の app/core/sight_marks.py と揃える */
const val SIGHT_MARK_VALUE_MAX_LENGTH = 30
const val SIGHT_MARK_NOTE_MAX_LENGTH = 200

/** 新しい弓・距離を足すときの、距離の初めの値(Web の DEFAULT_DISTANCE_M) */
const val DEFAULT_SIGHT_DISTANCE_M = 70

/**
 * 目盛り帳の控え。一覧をすぐに・圏外でも出すのと、ゲーム設定の照準の行が API を叩かずに前回の値を出すのに使う。
 * 空なら、書いたことの無い人
 */
val SIGHT_MARKS: StoreKey<List<SightMarkRead>> = storeKey("sight-marks") { emptyList() }

/** その弓・距離の今の値(いちばん新しい日のもの)。marks は API の並び(新しい日が先) */
fun latestSightMark(
    marks: List<SightMarkRead>,
    bowType: String,
    distanceM: Int,
): SightMarkRead? = marks.firstOrNull { it.bowType == bowType && it.distanceM == distanceM }

/** @property older 前の値。新しい日が先 */
data class SightMarkDistance(
    val distanceM: Int,
    val latest: SightMarkRead,
    val older: List<SightMarkRead>,
)

data class SightMarkBow(
    val bowType: String,
    val distances: List<SightMarkDistance>,
)

/** 目盛り帳を、弓の種類(設定の画面と同じ順。自由入力の弓は後ろ)→ 距離(近い順)にまとめる */
fun groupSightMarks(marks: List<SightMarkRead>): List<SightMarkBow> =
    marks
        .groupBy { it.bowType }
        .entries
        .sortedWith(compareBy({ BOW_TYPES.indexOf(it.key).takeIf { index -> index >= 0 } ?: BOW_TYPES.size }, { it.key }))
        .map { (bowType, ofBow) ->
            SightMarkBow(
                bowType = bowType,
                distances =
                    ofBow
                        .groupBy { it.distanceM }
                        .entries
                        .sortedBy { it.key }
                        .map { (distanceM, ofDistance) -> SightMarkDistance(distanceM, ofDistance.first(), ofDistance.drop(1)) },
            )
        }

/** 弓の種類の表示名。自由入力の弓(Web で書いたもの)は、その名前のまま出す */
@Composable
fun bowLabel(bowType: String): String =
    when (bowType) {
        "recurve" -> stringResource(R.string.bow_recurve)
        "compound" -> stringResource(R.string.bow_compound)
        "barebow" -> stringResource(R.string.bow_barebow)
        else -> bowType
    }
