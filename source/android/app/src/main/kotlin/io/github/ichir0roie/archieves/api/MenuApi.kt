package io.github.ichir0roie.archieves.api

// 今日のメニューの口

/** 今日(API が日本時間で決める)のメニューと、頼んだ分の進み具合 */
suspend fun ArchievesApi.todayMenu(): TodayMenuStateRead = get("today-menu")

/**
 * 今日のメニューを書かせる(一日一つ)。書くのは裏で、進み具合は todayMenu で読む。
 * もう書いてある・別の端末で先に頼んでいたなど、今は頼めないとき(409)は、今の状態を返す
 */
suspend fun ArchievesApi.requestTodayMenu(): TodayMenuStateRead =
    try {
        post<TodayMenuStateRead>("today-menu/request")
    } catch (e: ApiException) {
        if (e.status == 409) todayMenu() else throw e
    }

/** 前の日までのメニュー。before(yyyy-MM-dd。その日は含まない)より前を、新しい順に */
suspend fun ArchievesApi.pastMenus(
    before: String,
    limit: Int,
): List<TodayMenuRead> = get("today-menus", "before" to before, "limit" to limit)
