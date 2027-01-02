package io.github.ichir0roie.archieves.api

// 練習の目標(週の射数)の口。今週・今月は API が日本時間で決める

suspend fun ArchievesApi.practiceGoal(): PracticeGoalRead = get("practice-goal")

/**
 * 今週からの目標を決める。前の週の目標と達成は変わらない。
 *
 * @param weeklyArrows null ならやめる
 */
suspend fun ArchievesApi.savePracticeGoal(weeklyArrows: Int?): PracticeGoalRead = put("practice-goal", PracticeGoalWrite(weeklyArrows))
