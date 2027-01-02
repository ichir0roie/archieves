package io.github.ichir0roie.archieves

import io.github.ichir0roie.archieves.api.ArchievesApi
import io.github.ichir0roie.archieves.auth.Auth
import io.github.ichir0roie.archieves.billing.Billing
import io.github.ichir0roie.archieves.billing.NoBilling
import io.github.ichir0roie.archieves.core.score.ShotTime
import io.github.ichir0roie.archieves.data.INPUT_SETTINGS
import io.github.ichir0roie.archieves.data.InputSettings
import io.github.ichir0roie.archieves.data.LocalStore
import io.github.ichir0roie.archieves.photo.PhotoEnvironment
import io.github.ichir0roie.archieves.photo.Photos
import io.github.ichir0roie.archieves.state.Calls
import io.github.ichir0roie.archieves.state.Drafts
import io.github.ichir0roie.archieves.state.Session
import io.github.ichir0roie.archieves.state.SessionState
import io.github.ichir0roie.archieves.state.Stored
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import java.time.Instant
import java.time.ZoneId
import java.time.temporal.ChronoUnit
import java.util.UUID

/** 端末の時計での今 */
fun deviceTime(): ShotTime {
    val now = Instant.now().truncatedTo(ChronoUnit.MILLIS)
    return ShotTime(now.atZone(ZoneId.systemDefault()).toLocalDate().toString(), now.toString())
}

/**
 * アプリに一つずつのもの。画面は LocalApp から受け取り、Amplify・Ktor・Room に直に触らない。
 *
 * @param scope アプリが生きている間のもの。画面を離れても続ける処理(端末への保存・記録の送信)に使う
 * @param billing アプリ内の支払い。つなぐまでは、何も請求しない NoBilling
 * @param photoEnvironment 写真モードが端末に求めるもの(写真の置き場・カメラ)。渡さなければ写真モードは撮れない
 */
class AppContainer(
    val auth: Auth,
    val api: ArchievesApi,
    val store: LocalStore,
    val scope: CoroutineScope,
    val clock: () -> ShotTime = ::deviceTime,
    newClientKey: () -> String = { UUID.randomUUID().toString() },
    val billing: Billing = NoBilling,
    photoEnvironment: PhotoEnvironment? = null,
) {
    val session = Session(auth, api, store, scope)
    val calls: Calls get() = session.calls

    /** ゲームを足した・変えた・消したたびに進む番号。ゲームを並べる画面は、これが進んだら読み直す */
    val gamesChanged = MutableStateFlow(0)

    val drafts =
        Drafts(
            store = store,
            api = api,
            calls = calls,
            scope = scope,
            clock = clock,
            newClientKey = newClientKey,
            onGamesChanged = ::notifyGamesChanged,
        )

    /** 入力の画面の好み(ズーム・感度・利き手) */
    val inputSettings = Stored(store, scope, INPUT_SETTINGS, InputSettings::isValid)

    /** 写真モード。撮った写真を端末に置いて処理し、ゲームを終了したあとに送る */
    val photos: Photos? =
        photoEnvironment?.let {
            Photos(
                environment = it,
                api = api,
                drafts = drafts,
                scope = scope,
                clock = clock,
                gamesChanged = gamesChanged,
            )
        }

    init {
        photos?.let { drafts.photos = it.queue }
        scope.launch {
            session.state
                .map { (it as? SessionState.SignedIn)?.account?.userId }
                .distinctUntilChanged()
                .collect {
                    // 前の人の写真を、次の人の入力の途中のゲームと突き合わせない
                    photos?.open(null)
                    inputSettings.open(it)
                    drafts.open(it)
                    photos?.open(it)
                }
        }
    }

    fun notifyGamesChanged() = gamesChanged.update { it + 1 }

    /** ログインしている利用者の id。していなければ null */
    val userId: String? get() = (session.state.value as? SessionState.SignedIn)?.account?.userId
}
