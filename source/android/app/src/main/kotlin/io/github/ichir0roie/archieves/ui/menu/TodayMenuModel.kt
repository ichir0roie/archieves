package io.github.ichir0roie.archieves.ui.menu

import androidx.lifecycle.viewModelScope
import io.github.ichir0roie.archieves.AppContainer
import io.github.ichir0roie.archieves.api.TodayMenuRead
import io.github.ichir0roie.archieves.api.TodayMenuStateRead
import io.github.ichir0roie.archieves.api.pastMenus
import io.github.ichir0roie.archieves.api.requestTodayMenu
import io.github.ichir0roie.archieves.api.saveAiConsent
import io.github.ichir0roie.archieves.api.todayMenu
import io.github.ichir0roie.archieves.data.storeKey
import io.github.ichir0roie.archieves.state.Attempt
import io.github.ichir0roie.archieves.state.LoadFailure
import io.github.ichir0roie.archieves.state.Loadable
import io.github.ichir0roie.archieves.ui.Paged
import io.github.ichir0roie.archieves.ui.ScreenModel
import io.github.ichir0roie.archieves.ui.parseInstant
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import java.time.ZoneId

/** 書いている間に、進み具合を読み直す間隔 */
const val MENU_POLL_INTERVAL_MS = 5_000L

private const val PAST_PAGE_SIZE = 30

// この端末で見た今日の分。読み終わる前や圏外でも出す
private val TODAY_MENU_CACHE = storeKey<TodayMenuStateRead?>("today-menu") { null }

// 今日のメニューの日付は、API が日本時間で決める
private val JAPAN = ZoneId.of("Asia/Tokyo")

val TodayMenuStateRead.writing: Boolean get() = status == "pending" || status == "running"

/**
 * 今日のメニュー。書かせるのはボタン(ask・start)だけで、開いただけでは頼まない。
 *
 * @param quiet ホーム。開いたときに読めなくても、失敗を知らせない
 * @param withPast 前の日までのメニューも読む
 */
class TodayMenuModel(
    app: AppContainer,
    private val quiet: Boolean,
    private val withPast: Boolean,
) : ScreenModel(app) {
    val state = MutableStateFlow(Loadable<TodayMenuStateRead>())

    /** 頼んでいる・同意を送っている間 */
    val requesting = MutableStateFlow(false)
    val requestFailure = MutableStateFlow<LoadFailure?>(null)

    /** ホームのボタンを押した日。日付が変わったら、押す前の見た目に戻す */
    val pressedDate = MutableStateFlow<String?>(null)

    val past = MutableStateFlow(Paged<TodayMenuRead>())

    private var loadJob: Job? = null
    private var pollJob: Job? = null
    private var pastJob: Job? = null

    private var started = false

    /** past がどの日より前を並べているか */
    private var pastToday: String? = null

    init {
        viewModelScope.launch {
            val cached = app.userId?.let { app.store.load(it, TODAY_MENU_CACHE) }
            if (cached != null && cached.menuDate == todayInJapan()) {
                state.update { if (it.value == null) it.copy(value = cached) else it }
            }
        }
    }

    /** 日本時間の今日(yyyy-MM-dd)。時計が読めなければ null */
    private fun todayInJapan(): String? = parseInstant(app.clock().instant)?.atZone(JAPAN)?.toLocalDate()?.toString()

    /**
     * 画面が出た・戻ったとき。日付が変わっていることがあるので読み直す。
     * 二度目からは、前に読んだものを出したまま静かに読む
     */
    fun resume() {
        if (!started || state.value.failure != null) load() else poll()
        started = true
    }

    fun load() {
        loadJob?.cancel()
        state.update { it.copy(loading = true, failure = null) }
        loadJob =
            viewModelScope.launch {
                when (val result = app.calls.attempt("今日のメニューを読めなかった") { app.api.todayMenu() }) {
                    is Attempt.Done -> accept(result.value)
                    is Attempt.Failed -> state.update { it.copy(loading = false, failure = result.failure.takeUnless { quiet }) }
                }
            }
        if (past.value.failure != null) retryPast()
    }

    /** 書いている間の読み直し。失敗しても何も知らせない(次の回でまた読む) */
    fun poll() {
        if (pollJob?.isActive == true || state.value.loading) return
        pollJob =
            viewModelScope.launch {
                val result = app.calls.attempt("今日のメニューの進み具合を読めなかった") { app.api.todayMenu() }
                if (result is Attempt.Done) accept(result.value)
            }
    }

    private fun accept(next: TodayMenuStateRead) {
        state.value = Loadable(next)
        val userId = app.userId
        if (userId != null) viewModelScope.launch { app.store.save(userId, TODAY_MENU_CACHE, next) }
        // 開いたまま日付が変わったら、前の日までの分も最初から読み直す
        if (withPast && next.menuDate != pastToday) readPast(today = next.menuDate, before = next.menuDate)
    }

    private fun request(
        onDone: (TodayMenuStateRead?) -> Unit = {},
        action: suspend () -> TodayMenuStateRead,
    ) {
        if (requesting.value) return
        requesting.value = true
        requestFailure.value = null
        viewModelScope.launch {
            when (val result = app.calls.attempt("今日のメニューを頼めなかった", action)) {
                is Attempt.Done -> {
                    accept(result.value)
                    onDone(result.value)
                }
                is Attempt.Failed -> {
                    requestFailure.value = result.failure
                    onDone(null)
                }
            }
            requesting.value = false
        }
    }

    fun ask() = request { app.api.requestTodayMenu() }

    /** ホームの一押しで書かせる。開いたままの間に状態が変わっていることがあるので、読み直してから頼む */
    fun start() =
        request(onDone = { pressedDate.value = it?.menuDate }) {
            val current = app.api.todayMenu()
            // 月額が上がる人には、頼む前に額を見せる(ボタンは TodayMenuPanel が出す)
            val asksNow = current.menu == null && current.canRequest && current.raisesToUsd == null
            if (asksNow) app.api.requestTodayMenu() else current
        }

    /** 記録を送ることに同意する。頼むのは、同意のあとに出るボタンで(費用が何から出るかを見せてから) */
    fun agree() =
        request {
            // 応答(AI の設定)は使わない。同意のあとの状態は todayMenu で読み直す
            app.api.saveAiConsent(consented = true)
            app.api.todayMenu()
        }

    fun loadMorePast() {
        val today = pastToday ?: return
        val last = past.value.items?.lastOrNull() ?: return
        if (!past.value.loading) readPast(today, before = last.menuDate)
    }

    /** 読めなかった所から、もう一度読む */
    fun retryPast() {
        val today = pastToday ?: return
        readPast(today, before = past.value.items?.lastOrNull()?.menuDate ?: today)
    }

    /**
     * @param today この日より前を並べる
     * @param before この日より前を読む。today と同じなら先頭から読み直し、違えば続きに足す
     */
    private fun readPast(
        today: String,
        before: String,
    ) {
        pastJob?.cancel()
        pastToday = today
        val keep = before != today
        past.update { if (keep) it.copy(loading = true, failure = null) else Paged(loading = true) }
        pastJob =
            viewModelScope.launch {
                when (val result = app.calls.attempt("前の日までのメニューを読めなかった") { app.api.pastMenus(before, PAST_PAGE_SIZE) }) {
                    is Attempt.Done ->
                        past.update { paged ->
                            Paged(
                                items = paged.items.orEmpty() + result.value,
                                hasMore = result.value.size == PAST_PAGE_SIZE,
                            )
                        }
                    is Attempt.Failed -> past.update { it.copy(loading = false, failure = result.failure) }
                }
            }
    }
}
