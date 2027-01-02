package io.github.ichir0roie.archieves.data

import io.github.ichir0roie.archieves.core.score.InputMode
import io.github.ichir0roie.archieves.core.score.RoundSetup
import io.github.ichir0roie.archieves.core.score.ScoreDraft
import kotlinx.serialization.KSerializer
import kotlinx.serialization.Serializable
import kotlinx.serialization.serializer

/** 設定の画面で最後に始めたときの選び方。次のゲームも同じ設定から始める */
@Serializable
data class StartSetup(
    val round: RoundSetup = RoundSetup(),
    val inputMode: InputMode = InputMode.TARGET,
)

/**
 * 入力の画面の好み。記録でなく端末ごとの好みなので、ゲームの設定とは分けて持つ。
 *
 * @property lensZoom 的を押しているあいだのズームの倍率
 * @property aimDivisor 狙う点は、指の動きの 1/aimDivisor だけ動く
 * @property lensSizePercent ズームの直径。入力の枠の横幅に対する %
 * @property alwaysShowSight 押していないあいだも、ズームの中央の位置にサイトを出しておく
 * @property leftHanded 数字のボタンを左手の側に寄せる
 * @property padSpreadPercent 数字のボタンの、親指の付け根からの距離。既定の並びに対する %
 */
@Serializable
data class InputSettings(
    val lensZoom: Int = 4,
    val aimDivisor: Int = 3,
    val lensSizePercent: Int = 50,
    val alwaysShowSight: Boolean = false,
    val leftHanded: Boolean = false,
    val padSpreadPercent: Int = 100,
) {
    val isValid: Boolean
        get() =
            lensZoom in LENS_ZOOMS &&
                aimDivisor in AIM_DIVISORS &&
                lensSizePercent in LENS_SIZE_PERCENTS &&
                padSpreadPercent in PAD_SPREAD_PERCENTS

    companion object {
        val LENS_ZOOMS = 1..10
        val AIM_DIVISORS = 1..10
        val LENS_SIZE_PERCENTS = 10..90
        val PAD_SPREAD_PERCENTS = 50..115
    }
}

/**
 * 端末に置く値の名前と形。
 *
 * @property default 端末に無い・読めないときの値
 */
class StoreKey<T>(
    val name: String,
    val serializer: KSerializer<T>,
    val default: () -> T,
)

inline fun <reified T> storeKey(
    name: String,
    noinline default: () -> T,
): StoreKey<T> = StoreKey(name, serializer(), default)

/**
 * 端末に置くもの。利用者(ログインの id)ごとに分ける。
 * 入力は矢を入れるたびにここへ書き、圏外でも、アプリが落ちても続きから入れられるようにする
 */
interface LocalStore {
    /** 入力の途中のゲーム。無ければ null */
    suspend fun loadDraft(userId: String): ScoreDraft?

    suspend fun saveDraft(
        userId: String,
        draft: ScoreDraft,
    )

    suspend fun deleteDraft(userId: String)

    /** 設定・前回の選び方など、小さな値 */
    suspend fun <T> load(
        userId: String,
        key: StoreKey<T>,
    ): T

    suspend fun <T> save(
        userId: String,
        key: StoreKey<T>,
        value: T,
    )

    /** その利用者のものを全部消す(アカウントを消したとき) */
    suspend fun clear(userId: String)
}

/** 前に始めたときの設定 */
val START_SETUP: StoreKey<StartSetup> = storeKey("start-setup") { StartSetup() }

val INPUT_SETTINGS: StoreKey<InputSettings> = storeKey("input-settings") { InputSettings() }
