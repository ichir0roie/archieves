package io.github.ichir0roie.archieves.api

import io.github.ichir0roie.archieves.core.score.GameConditions
import io.github.ichir0roie.archieves.core.score.Sheet
import io.github.ichir0roie.archieves.core.score.SheetEnd
import io.github.ichir0roie.archieves.core.score.SheetPoint
import io.github.ichir0roie.archieves.core.score.SheetRound

/**
 * 端末の記録を、API に送る形にする。id の無いものは API が新しく作る。
 *
 * @param finished 入力を終えた。API は、終えたゲームにだけ AI コメントを自動で書かせる
 */
fun Sheet.toWrite(finished: Boolean): GameSheetWrite =
    GameSheetWrite(
        id = id,
        clientKey = clientKey,
        baseRevision = revision,
        recordedAt = recordedAt,
        gameSize = gameSize,
        bowType = bowType,
        arrowDiameterMm = arrowDiameterMm,
        allIn = allIn,
        backfilled = backfilled,
        nockColor = nockColor,
        fletchColor = fletchColor,
        place = place,
        venue = conditions.venue,
        weather = conditions.weather,
        windSpeed = conditions.windSpeed,
        windDirection = conditions.windDirection,
        matchId = matchId,
        comment = comment,
        rounds =
            rounds.map { round ->
                RoundSheetWrite(
                    id = round.id,
                    number = round.number,
                    recordedAt = round.recordedAt,
                    endSize = round.endSize,
                    roundSize = round.roundSize,
                    distanceM = round.distanceM,
                    targetType = round.targetType,
                    comment = round.comment,
                    ends =
                        round.ends.map { end ->
                            EndSheetWrite(
                                id = end.id,
                                number = end.number,
                                recordedAt = end.recordedAt,
                                comment = end.comment,
                                points =
                                    end.points.map { point ->
                                        PointSheetWrite(
                                            id = point.id,
                                            number = point.number,
                                            score = point.score,
                                            x = point.x,
                                            y = point.y,
                                            recordedAt = point.recordedAt,
                                            shotAt = point.shotAt,
                                        )
                                    },
                            )
                        },
                )
            },
        finished = finished,
    )

/** API の記録を、端末で持つ形にする(読むだけの欄を落とす) */
fun GameSheetRead.toSheet(): Sheet =
    Sheet(
        id = id,
        clientKey = clientKey,
        revision = revision,
        recordedAt = recordedAt,
        gameSize = gameSize,
        bowType = bowType,
        arrowDiameterMm = arrowDiameterMm,
        allIn = allIn,
        nockColor = nockColor,
        fletchColor = fletchColor,
        place = place,
        conditions = GameConditions(venue, weather, windSpeed, windDirection),
        backfilled = backfilled,
        matchId = matchId,
        comment = comment,
        rounds =
            rounds.map { round ->
                SheetRound(
                    id = round.id,
                    number = round.number,
                    recordedAt = round.recordedAt,
                    endSize = round.endSize,
                    roundSize = round.roundSize,
                    distanceM = round.distanceM,
                    targetType = round.targetType,
                    comment = round.comment,
                    ends =
                        round.ends.map { end ->
                            SheetEnd(
                                id = end.id,
                                number = end.number,
                                recordedAt = end.recordedAt,
                                comment = end.comment,
                                hasPhoto = end.hasPhoto,
                                // 推測を入れた印は API に無い。写真のエンドは保存の前に推測を入れ終えているので、
                                // 保存したエンドは全部入れた扱いにして、矢を全部外したエンドに推測を入れ直さない
                                estimatesApplied = true,
                                points =
                                    end.points.map { point ->
                                        SheetPoint(
                                            id = point.id,
                                            number = point.number,
                                            score = point.score,
                                            x = point.x,
                                            y = point.y,
                                            recordedAt = point.recordedAt,
                                            shotAt = point.shotAt,
                                        )
                                    },
                            )
                        },
                )
            },
    )
