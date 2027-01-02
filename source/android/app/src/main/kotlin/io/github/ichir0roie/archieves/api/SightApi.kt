package io.github.ichir0roie.archieves.api

// 照準の目盛り帳の口

/** 弓・距離ごとに、新しい日が先。今の値は、その弓・距離の先頭 */
suspend fun ArchievesApi.sightMarks(): List<SightMarkRead> = get("sight-marks")

/** 弓・距離・日の行を書く。同じ日の行があれば上書きし、日が違えば前の行は残る */
suspend fun ArchievesApi.saveSightMark(mark: SightMarkWrite): SightMarkRead = put("sight-marks", mark)

suspend fun ArchievesApi.deleteSightMark(sightMarkId: Int) = delete("sight-marks/$sightMarkId")
