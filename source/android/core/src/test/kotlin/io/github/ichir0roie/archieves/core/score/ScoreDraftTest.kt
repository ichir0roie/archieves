package io.github.ichir0roie.archieves.core.score

import kotlinx.serialization.json.Json
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

class ScoreDraftTest {
    private val day = "2027-01-02"
    private val at = ShotTime(day, "2027-01-02T01:00:00Z")

    /** 2 本 × 2 エンド × 2 ラウンド */
    private fun start(setup: RoundSetup = RoundSetup(endSize = 2, roundSize = 2, gameSize = 2)) =
        ScoreDraft.start("key", setup, InputMode.TARGET, today = day)

    private fun ScoreDraft.add(vararg scores: Int) = scores.fold(this) { draft, score -> draft.addPoint(score, null, null, at) }

    private fun ScoreDraft.scores() = points.map { it.score }

    @Test
    fun `矢はエンドが満ちるまで入り、番号は入れた順に付く`() {
        val draft = start().add(10, 9, 8)
        assertEquals(listOf(10, 9), draft.scores())
        assertEquals(listOf(1, 2), draft.points.map { it.number })
        assertEquals(day, draft.points[0].recordedAt)
        assertEquals(at.instant, draft.points[0].shotAt)
        assertTrue(draft.isEndFull)
        assertFalse(draft.isRoundFull)
        // 満ちても、次のエンドへは自動で進まない
        assertEquals(0, draft.endIndex)
    }

    @Test
    fun `外した矢は入れ直せて、新しく入れると控えを捨てる`() {
        val removed = start().add(X_SCORE, 7).removeLastPoint()
        assertEquals(listOf(X_SCORE), removed.scores())
        assertTrue(removed.canForwardPoint)
        assertEquals(listOf(X_SCORE, 7), removed.restorePoint().scores())
        assertFalse(removed.restorePoint().canForwardPoint)

        val added = removed.add(3)
        assertEquals(listOf(X_SCORE, 3), added.scores())
        assertFalse(added.canForwardPoint)
        assertEquals(added, added.restorePoint())
    }

    @Test
    fun `途中の矢を外すと番号を詰め、動かしても時刻は変えない`() {
        val draft = start(RoundSetup(endSize = 3)).add(10, 9, 8).removePointAt(1)
        assertEquals(listOf(10, 8), draft.scores())
        assertEquals(listOf(1, 2), draft.points.map { it.number })
        assertEquals(listOf(10, 8, 9), draft.restorePoint().scores())

        val moved = draft.movePoint(0, 6, 0.4, 0.6)
        assertEquals(SheetPoint(1, 6, 0.4, 0.6, day, at.instant), moved.points[0])
        // 控えは残る
        assertTrue(moved.canForwardPoint)
        assertEquals(draft, draft.movePoint(5, 6, 0.4, 0.6))
        assertEquals(draft, draft.removePointAt(5))
    }

    @Test
    fun `エンドを進めるとラウンドも開き、最後のエンドからは進めない`() {
        var draft = start()
        assertFalse(draft.canBackEnd)
        // 矢が空でも次を開ける
        draft = draft.goForwardEnd(day)
        assertEquals(0 to 1, draft.roundIndex to draft.endIndex)
        assertEquals(2, draft.end.number)
        draft = draft.add(5, 5)
        assertTrue(draft.isRoundFull)
        assertFalse(draft.isGameComplete)

        draft = draft.goForwardEnd("2027-01-03")
        assertEquals(1 to 0, draft.roundIndex to draft.endIndex)
        assertEquals(2, draft.round.number)
        assertEquals("2027-01-03", draft.round.recordedAt)
        assertEquals(draft.sheet.rounds[0].copy(number = 2, recordedAt = "2027-01-03", ends = draft.round.ends), draft.round)

        draft = draft.goForwardEnd(day).add(1, MISS_SCORE)
        assertTrue(draft.isGameComplete)
        assertFalse(draft.canForwardEnd)
        assertEquals(draft, draft.goForwardEnd(day))
        assertEquals(4, draft.arrowCount)
    }

    @Test
    fun `エンドを戻っても何も消えず、戻った先から前へ進める`() {
        val tail = start().add(10, 9).goForwardEnd(day).add(8).goForwardEnd(day)
        assertEquals(1 to 0, tail.roundIndex to tail.endIndex)
        val back = tail.goBackEnd()
        assertEquals(0 to 1, back.roundIndex to back.endIndex)
        assertEquals(listOf(8), back.scores())
        val first = back.goBackEnd()
        assertEquals(listOf(10, 9), first.scores())
        assertEquals(first, first.goBackEnd())
        assertEquals(tail, first.goForwardEnd(day).goForwardEnd(day))
        // 控えはエンドごとに持つ
        val removed = first.removeLastPoint().goForwardEnd(day)
        assertFalse(removed.canForwardPoint)
        assertTrue(removed.goBackEnd().canForwardPoint)
    }

    @Test
    fun `合計は X を 10 点に数え、矢の無いエンドは空ける`() {
        val draft = start().add(X_SCORE, 9).goForwardEnd(day)
        assertEquals(19, draft.roundTotal)
        assertEquals(listOf(19, null), draft.endTotals)
    }

    @Test
    fun `点数の決まりは、的の大きさ・矢の太さ・弓で決まる`() {
        val recurve = start(RoundSetup(arrowDiameterMm = 6, targetType = "40cm", allIn = true)).rules
        assertEquals(ScoringRules(arrowRatio = 0.015, allIn = true, innerTen = false), recurve)
        assertTrue(start(RoundSetup(bowType = "compound")).rules.innerTen)
    }

    @Test
    fun `コメントは前後の空白を落とし、空なら消す`() {
        val draft = start().saveComment(CommentTarget.END, "  風  ").saveComment(CommentTarget.ROUND, "後半")
        assertEquals("風", draft.end.comment)
        assertEquals("後半", draft.round.comment)
        assertNull(draft.saveComment(CommentTarget.END, " ").end.comment)
        assertEquals("後半", draft.saveComment(CommentTarget.END, " ").round.comment)
    }

    @Test
    fun `送る記録から、末尾の開けただけのエンドとラウンドを外す`() {
        assertTrue(start().isEmpty)
        assertTrue(start().goForwardEnd(day).goForwardEnd(day).isEmpty)

        val draft = start().add(7).goForwardEnd(day).goForwardEnd(day)
        assertEquals(2, draft.sheet.rounds.size)
        val sent = draft.sheetToSend()
        assertEquals(1, sent.rounds.size)
        assertEquals(listOf(listOf(7)), sent.rounds[0].ends.map { end -> end.points.map { it.score } })
        // 手元には残すので、続けて入れられる
        assertEquals(listOf(9), draft.add(9).scores())

        // 途中の空のエンドと、コメントだけのエンド・ラウンドは残す
        val skipped = start().goForwardEnd(day).saveComment(CommentTarget.END, "雨で中止")
        assertEquals(2, skipped.sheetToSend().rounds[0].ends.size)
        assertFalse(skipped.isEmpty)
        val roundOnly = start().saveComment(CommentTarget.ROUND, "練習")
        assertEquals(listOf(0), roundOnly.sheetToSend().rounds.map { it.ends.size })
    }

    @Test
    fun `端末に置いて読み直しても同じ状態になる`() {
        val draft = start().add(10, 9).goForwardEnd(day).add(8).removeLastPoint()
        val json = Json.encodeToString(ScoreDraft.serializer(), draft)
        assertEquals(draft, Json.decodeFromString(ScoreDraft.serializer(), json))
        // 開いているエンドの無い記録は読まない
        val broken = json.replace("\"endIndex\":1", "\"endIndex\":5")
        assertThrows(IllegalArgumentException::class.java) {
            assertNull(Json.decodeFromString(ScoreDraft.serializer(), broken))
        }
    }

    @Test
    fun `設定は API が受ける範囲だけを通す`() {
        assertTrue(RoundSetup().isValid)
        assertTrue(RoundSetup(targetType = "60cm", distanceM = 100).isValid)
        // その他の弓は、名前で持つ
        assertTrue(RoundSetup(bowType = "longbow", nockColor = "#ff7a00", fletchColor = "pink", place = "市営の射場").isValid)
        for (setup in listOf(
            RoundSetup(bowType = " "),
            RoundSetup(bowType = "a".repeat(BOW_TYPE_MAX_LENGTH + 1)),
            RoundSetup(nockColor = "red"),
            RoundSetup(fletchColor = "gold"),
            RoundSetup(place = " "),
            RoundSetup(conditions = GameConditions(venue = "space")),
            RoundSetup(distanceM = 0),
            RoundSetup(targetType = "5cm"),
            RoundSetup(targetType = "060cm"),
            RoundSetup(targetType = "unknown"),
            RoundSetup(endSize = 101),
            RoundSetup(roundSize = 0),
            RoundSetup(gameSize = 0),
            RoundSetup(arrowDiameterMm = 31),
        )) {
            assertFalse(setup.toString(), setup.isValid)
        }
        assertEquals(80.0, targetSizeCm("80cm"), 0.0)
        assertEquals(122.0, targetSizeCm("unknown"), 0.0)
    }

    @Test
    fun `屋内なら天気と風を、無風なら風の向きを消す`() {
        val windy = GameConditions("outdoor", "rain", "strong", "left")
        assertEquals(windy, windy.withoutMeaningless())
        assertEquals(GameConditions("outdoor", "rain", "calm"), windy.copy(windSpeed = "calm").withoutMeaningless())
        assertEquals(GameConditions("indoor"), windy.copy(venue = "indoor").withoutMeaningless())
    }

    @Test
    fun `あとから入力は日付をその日にそろえ、試合のゲームは試合の日にする`() {
        val backfill = ScoreDraft.start("key", RoundSetup(), InputMode.NUMBER_PAD, day, backfillDate = "2026-12-24")
        assertTrue(backfill.numberPad)
        assertTrue(backfill.sheet.backfilled)
        assertEquals("2026-12-24", backfill.backfillDate)
        assertEquals("2026-12-24", backfill.sheet.recordedAt)
        assertEquals("2026-12-24", backfill.round.recordedAt)
        // 次のエンドも、開いた日でなくその日
        assertEquals("2026-12-24", backfill.goForwardEnd(day).end.recordedAt)

        val match = ScoreDraft.start("key", RoundSetup(), InputMode.PHOTO, day, match = MatchStart("m1", "2027-01-05"))
        assertEquals("m1", match.sheet.matchId)
        assertEquals("2027-01-05", match.sheet.recordedAt)
        assertNull(match.backfillDate)
        assertEquals(PhotoPhase.RECORD, match.photoPhase)
        assertFalse(match.dirty)
    }

    /** API から読んだ、2 本 × 2 エンド × 2 ラウンドのゲーム。1 ラウンド目の 1 エンド目だけ入れてある */
    private fun saved(vararg scores: Int = intArrayOf(10, 9)): Sheet {
        val points = scores.mapIndexed { index, score -> SheetPoint(index + 1, score, null, null, day, at.instant, id = 100 + index) }
        val end = SheetEnd(1, day, points = points, id = 10, estimatesApplied = true)
        val round = SheetRound(1, day, endSize = 2, roundSize = 2, distanceM = 70, targetType = "122cm", ends = listOf(end), id = 1)
        return Sheet("key", day, gameSize = 2, bowType = "recurve", arrowDiameterMm = 5, allIn = false, rounds = listOf(round), id = 7, revision = "r1")
    }

    @Test
    fun `保存したゲームは、いちばん後ろの続きから開く`() {
        // 満ちたエンドで終わっていれば、次のエンドを開けておく
        val full = ScoreDraft.edit(saved(), day)
        assertEquals(0 to 1, full.roundIndex to full.endIndex)
        assertFalse(full.dirty)
        assertNull(full.photoPhase)
        // 開けただけのエンドは送らない
        assertEquals(saved(), full.sheetToSend())

        val half = ScoreDraft.edit(saved(10), day)
        assertEquals(0 to 0, half.roundIndex to half.endIndex)
        assertEquals(listOf(10), half.scores())

        // ラウンドもエンドも無い記録(コメントだけのゲーム)でも開ける
        val blank = ScoreDraft.edit(saved().copy(rounds = emptyList(), comment = "雨で中止"), day)
        assertEquals(1, blank.round.number)
        assertFalse(blank.isEmpty)
        assertTrue(blank.copy(sheet = blank.sheet.copy(comment = null)).isEmpty)
    }

    @Test
    fun `設定を変えると全部のラウンドに当たり、開けただけの末尾は外す`() {
        // 1 ラウンド目の 2 エンド目を開けただけ
        val draft = start().add(10, 9).goForwardEnd(day)
        assertEquals(SetupMinSizes(endSize = 2, roundSize = 1, gameSize = 1), draft.setupMinSizes)
        assertEquals(RoundSetup(endSize = 2, roundSize = 2, gameSize = 2), draft.gameSetup)

        val next = draft.gameSetup.copy(distanceM = 30, targetType = "80cm", roundSize = 1, gameSize = 1, place = "学校")
        val applied = draft.applySetup(next, day)
        assertEquals(1, applied.round.ends.size)
        assertEquals(0 to 0, applied.roundIndex to applied.endIndex)
        assertEquals(30 to "80cm", applied.round.distanceM to applied.round.targetType)
        assertEquals("学校", applied.sheet.place)
        assertEquals(next, applied.gameSetup)
        assertTrue(applied.isGameComplete)
        assertTrue(applied.dirty)
        // 記録済みの矢の点数は付け直さない
        assertEquals(listOf(10, 9), applied.scores())

        // 2 ラウンド目を開けただけ。途中の空のエンドは数える
        val second = draft.goForwardEnd(day)
        assertEquals(SetupMinSizes(endSize = 2, roundSize = 2, gameSize = 1), second.setupMinSizes)
        val single = second.applySetup(second.gameSetup.copy(gameSize = 1), day)
        assertEquals(1, single.sheet.rounds.size)
        assertEquals(0 to 1, single.roundIndex to single.endIndex)

        // 大きくするぶんには、今の位置のまま
        val grown = second.goBackEnd().goBackEnd().applySetup(second.gameSetup.copy(endSize = 3), day)
        assertEquals(0 to 0, grown.roundIndex to grown.endIndex)
        assertEquals(listOf(3, 3), grown.sheet.rounds.map { it.endSize })
        assertFalse(grown.isEndFull)
    }

    @Test
    fun `保存の応答の id を同じ位置に当て、送らなかった末尾は id を外す`() {
        val draft = ScoreDraft.edit(saved(), day).add(8)
        assertTrue(draft.dirty)
        val response =
            draft.sheetToSend().let { sent ->
                val ends = sent.rounds[0].ends
                val second = ends[1].copy(id = 11, points = ends[1].points.map { it.copy(id = 102) })
                sent.copy(revision = "r2", matchId = null, rounds = listOf(sent.rounds[0].copy(ends = listOf(ends[0], second))))
            }
        val applied = draft.applySaved(response)
        assertFalse(applied.dirty)
        assertEquals("r2", applied.sheet.revision)
        assertEquals(11, applied.end.id)
        assertEquals(listOf(102), applied.points.map { it.id })

        // 外した矢を入れ直すと、新しい矢として送る
        val restored = applied.removeLastPoint().restorePoint()
        assertEquals(listOf<Int?>(null), restored.points.map { it.id })
        // 次のエンドを開けたまま保存すると、そのエンドには id が付かない
        val opened = applied.goForwardEnd(day)
        assertNull(opened.applySaved(response).end.id)
    }

    @Test
    fun `ほかの所で変わった記録に替える・上書きする・切り離す`() {
        val mine = ScoreDraft.edit(saved(), day).add(8).removeLastPoint()
        val latest = saved(7, 6).let { it.copy(revision = "r2", rounds = it.rounds.map { round -> round.copy(ends = round.ends.map { end -> end.copy(id = 20) }) }) }

        // 読み直す: 手元の変更も控えも捨てる。見ていたエンドが無くなれば、いちばん後ろを開く
        val adopted = mine.adopt(latest, day)
        assertFalse(adopted.dirty)
        assertFalse(adopted.canForwardPoint)
        assertEquals("r2", adopted.sheet.revision)
        assertEquals(0 to 1, adopted.roundIndex to adopted.endIndex)
        assertEquals(listOf(7, 6), adopted.goBackEnd().scores())

        // 上書きする: API から消えているエンド・矢は作り直させる
        val rebased = mine.add(8).rebaseOnto(latest)
        assertTrue(rebased.dirty)
        assertEquals("r2", rebased.sheet.revision)
        assertEquals(1, rebased.sheet.rounds[0].id)
        assertEquals(listOf<Int?>(null, null), rebased.sheet.rounds[0].ends.map { it.id })
        assertEquals(listOf<Int?>(null, null), rebased.sheet.rounds[0].ends[0].points.map { it.id })
        val same = mine.rebaseOnto(saved().copy(revision = "r3"))
        assertEquals(listOf(100, 101), same.sheet.rounds[0].ends[0].points.map { it.id })

        // 別のゲームにする
        val matched = mine.copy(sheet = mine.sheet.copy(matchId = "m1"))
        val detached = matched.detach("key-2", setOf(EndPosition(0, 0)), keepMatch = false)
        assertEquals(Triple<Int?, String?, String?>(null, "key-2", null), Triple(detached.sheet.id, detached.sheet.clientKey, detached.sheet.revision))
        assertNull(detached.sheet.matchId)
        assertEquals("m1", matched.detach("key-2", emptySet(), keepMatch = true).sheet.matchId)
        assertEquals(listOf(true, false), detached.sheet.rounds[0].ends.map { it.hasPhoto })
        assertTrue(detached.sheet.rounds.all { round -> round.id == null && round.ends.all { end -> end.id == null && end.points.all { it.id == null } } })
    }

    @Test
    fun `写真の推測は矢の無いエンドに一度だけ入り、高い点数から並ぶ`() {
        val draft = ScoreDraft.start("key", RoundSetup(endSize = 3), InputMode.PHOTO, day).markPhoto()
        assertTrue(draft.end.hasPhoto)
        assertTrue(draft.hasPhotos)
        // 写真を撮ったエンドは、矢が無くても送る
        assertEquals(1, draft.sheetToSend().rounds[0].ends.size)
        val here = draft.position
        assertTrue(draft.needsEstimatesAt(here))

        val estimates = listOf(ArrowEstimate(0.5, 0.9), ArrowEstimate(0.5, 0.5), ArrowEstimate(0.7, 0.5), ArrowEstimate(0.1, 0.1))
        val filled = draft.applyEstimatesAt(here, estimates, at.instant)
        // エンドの矢の数まで。X、7 点、3 点
        assertEquals(listOf(X_SCORE, 7, 3), filled.scores())
        assertEquals(listOf(1, 2, 3), filled.points.map { it.number })
        assertEquals(at.instant, filled.points[0].shotAt)

        // 全部外しても入れ直さない。的を合わせ直したら入れ直せる
        val emptied = filled.removeLastPoint().removeLastPoint().removeLastPoint()
        assertFalse(emptied.needsEstimatesAt(here))
        assertEquals(emptied, emptied.applyEstimatesAt(here, estimates, at.instant))
        assertTrue(emptied.resetEstimates().needsEstimatesAt(here))
        assertFalse(emptied.resetEstimates().canForwardPoint)

        // 手で足した矢も、点数の順に入る
        assertEquals(listOf(10, 7, 3), filled.removePointAt(0).addPoint(10, 0.52, 0.5, at).scores())

        // 写真を撮ったエンドで終わるゲームは、撮影に戻して次のエンドを開く
        val reopened = ScoreDraft.edit(filled.sheetToSend(), day)
        assertEquals(PhotoPhase.RECORD, reopened.photoPhase)
        assertEquals(0 to 1, reopened.roundIndex to reopened.endIndex)
        val review = ScoreDraft.edit(filled.sheetToSend(), day, photoReview = true)
        assertEquals(PhotoPhase.REVIEW, review.photoPhase)
        assertEquals(0 to 0, review.roundIndex to review.endIndex)
    }
}
