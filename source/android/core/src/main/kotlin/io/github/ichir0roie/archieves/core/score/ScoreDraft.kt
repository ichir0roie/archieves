package io.github.ichir0roie.archieves.core.score

import kotlinx.serialization.Serializable

// 入力の途中のゲーム。Web の source/front/src/lib/score/scoreManager.ts と同じ決まりで動かす

@Serializable
public data class SheetPoint(
    val number: Int,
    /** 矢の入った帯(X_SCORE〜MISS_SCORE) */
    val score: Int,
    /** 的に対する割合(中心が 0.5)。数字だけで入れた矢は null */
    val x: Double? = null,
    val y: Double? = null,
    /** yyyy-MM-dd */
    val recordedAt: String,
    /** 入れた時刻(ISO 8601) */
    val shotAt: String? = null,
    /** API の id。まだ送っていなければ null */
    val id: Int? = null,
)

@Serializable
public data class SheetEnd(
    val number: Int,
    val recordedAt: String,
    val comment: String? = null,
    val points: List<SheetPoint> = emptyList(),
    val id: Int? = null,
    /** 写真モードで写真を撮ったエンド。矢がまだ無くても、空のエンドとして捨てない。手元だけの欄 */
    val hasPhoto: Boolean = false,
    /** 写真の推測を矢として入れた。全部の矢を外したエンドに、推測を入れ直さないための印。手元だけ */
    val estimatesApplied: Boolean = false,
) {
    val total: Int get() = points.sumOf { scoreToInt(it.score) }

    /** 矢もコメントも写真も無い(開けただけ) */
    internal val isBlank: Boolean get() = points.isEmpty() && comment.isNullOrBlank() && !hasPhoto
}

@Serializable
public data class SheetRound(
    val number: Int,
    val recordedAt: String,
    val endSize: Int,
    /** 取り込んだ古い記録は null */
    val roundSize: Int? = null,
    val distanceM: Int,
    val targetType: String,
    val comment: String? = null,
    val ends: List<SheetEnd> = emptyList(),
    val id: Int? = null,
) {
    /** 矢もコメントも無い(開けただけ) */
    internal val isBlank: Boolean get() = comment.isNullOrBlank() && ends.all { it.isBlank }
}

/**
 * 入力の画面が端末に持つ、ゲームの記録。API の GameSheetWrite と同じ中身で、id が null のものはまだ API に無い
 */
@Serializable
public data class Sheet(
    /** API が同じゲームを二重に作らないための印。送り直しても同じ値を送る */
    val clientKey: String?,
    val recordedAt: String,
    val gameSize: Int?,
    val bowType: String?,
    /** 矢の直径(mm)。null は既定の太さ */
    val arrowDiameterMm: Int?,
    val allIn: Boolean,
    val rounds: List<SheetRound> = emptyList(),
    val id: Int? = null,
    /**
     * 読んだ・保存したときの API の記録の目印。保存のときに送り、そのあとにほかの画面・端末で変わっていたら、
     * API が上書きせずに断る。まだ保存していないゲームは null
     */
    val revision: String? = null,
    val nockColor: String? = null,
    val fletchColor: String? = null,
    val place: String? = null,
    val conditions: GameConditions = GameConditions(),
    /**
     * あとから入力: スコアの一覧で日付を決めて入れたゲーム。ラウンド・エンド・矢の日付は recordedAt に、
     * 矢の時刻はその日の 0 時にそろえる
     */
    val backfilled: Boolean = false,
    /** 試合のゲームなら、その試合の id */
    val matchId: String? = null,
    val comment: String? = null,
)

/** 矢を入れた時。core は時計を持たないので、app が渡す */
public data class ShotTime(
    /** 手元の時間帯での日付(yyyy-MM-dd) */
    val date: String,
    /** ISO 8601 */
    val instant: String,
)

public enum class CommentTarget {
    GAME,
    ROUND,
    END,
}

/**
 * 写真モードの段階。RECORD はエンドごとに撮って、推測した矢をその場で直しながら次のエンドへ進む。
 * REVIEW は撮ったゲームをスコアの画面から開き直し、最初のエンドから写真を見て矢を直す
 */
public enum class PhotoPhase {
    RECORD,
    REVIEW,
}

/** ゲームの中のエンドの位置 */
@Serializable
public data class EndPosition(
    val roundIndex: Int,
    val endIndex: Int,
)

/** 写真から推測した矢の位置(的に対する割合) */
public data class ArrowEstimate(
    val x: Double,
    val y: Double,
)

/** 参加する試合。ゲームの日付を試合の日にそろえる */
public data class MatchStart(
    val id: String,
    val recordedAt: String,
)

/**
 * 入力の画面の状態。操作は新しい状態を返し、もとの状態は変えない。
 *
 * データが消える操作は矢を外すものだけで、それも restorePoint で戻せる。エンドの行き来は位置を動かすだけ。
 * エンドが満ちても次のエンドへは自動で進まない(goForwardEnd で進む)。
 */
@Serializable
public data class ScoreDraft(
    val sheet: Sheet,
    val roundIndex: Int = 0,
    val endIndex: Int = 0,
    /** 数字のボタンで点数だけを入れるゲーム。始めるときに決め、途中では変えない */
    val numberPad: Boolean = false,
    /** 外した矢の控え。キーは「ラウンドの位置:エンドの位置」。そのエンドに新しく矢を入れると捨てる */
    val undone: Map<String, List<SheetPoint>> = emptyMap(),
    /** API に送っていない変更がある */
    val dirty: Boolean = false,
    /** 写真モードのゲームなら、その段階 */
    val photoPhase: PhotoPhase? = null,
) {
    init {
        require(roundIndex in sheet.rounds.indices && endIndex in sheet.rounds[roundIndex].ends.indices) {
            "開いているエンドが無い"
        }
    }

    public companion object {
        /**
         * 設定の画面から新しいゲームを始める。
         *
         * @param backfillDate あとから入力の日付(yyyy-MM-dd)。記録の日付・時刻をその日にそろえる
         * @param match 参加する試合。setup の数は試合に合わせたもの
         */
        public fun start(
            clientKey: String,
            setup: RoundSetup,
            inputMode: InputMode,
            today: String,
            backfillDate: String? = null,
            match: MatchStart? = null,
        ): ScoreDraft {
            val date = backfillDate ?: match?.recordedAt ?: today
            // ラウンド・エンドの日付は、あとから入力ならその日、ほかは始めた日
            val roundDate = backfillDate ?: today
            val round =
                SheetRound(
                    number = 1,
                    recordedAt = roundDate,
                    endSize = setup.endSize,
                    roundSize = setup.roundSize,
                    distanceM = setup.distanceM,
                    targetType = setup.targetType,
                    ends = listOf(SheetEnd(1, roundDate)),
                )
            val sheet =
                Sheet(
                    clientKey = clientKey,
                    recordedAt = date,
                    gameSize = setup.gameSize,
                    bowType = setup.bowType,
                    arrowDiameterMm = setup.arrowDiameterMm,
                    allIn = setup.allIn,
                    rounds = listOf(round),
                    nockColor = setup.nockColor,
                    fletchColor = setup.fletchColor,
                    place = setup.place,
                    conditions = setup.conditions,
                    backfilled = backfillDate != null,
                    matchId = match?.id,
                )
            return ScoreDraft(
                sheet = sheet,
                numberPad = inputMode == InputMode.NUMBER_PAD,
                photoPhase = if (inputMode == InputMode.PHOTO) PhotoPhase.RECORD else null,
            )
        }

        /**
         * 保存したゲームの編集を始める。いちばん後ろのエンドを開き、続きを入れられるようにする。
         * photoReview なら、写真モードの補正として最初のエンドを開く。写真モードで撮っている途中のゲームは、
         * 撮影に戻して、最後に撮ったエンドの次を開く
         *
         * @param saved API から読んだ記録
         */
        public fun edit(
            saved: Sheet,
            today: String,
            photoReview: Boolean = false,
        ): ScoreDraft {
            val sheet = opened(saved, today)
            val photoRecording = !photoReview && isPhotoRecording(sheet)
            val roundIndex = if (photoReview) 0 else sheet.rounds.lastIndex
            val draft =
                ScoreDraft(
                    sheet = sheet,
                    roundIndex = roundIndex,
                    endIndex = if (photoReview) 0 else sheet.rounds[roundIndex].ends.lastIndex,
                    // 保存したゲームの編集は的で入れる(記録に入れ方を持たないため)
                    numberPad = false,
                    photoPhase =
                        when {
                            photoReview -> PhotoPhase.REVIEW
                            photoRecording -> PhotoPhase.RECORD
                            else -> null
                        },
                )
            return if (photoReview) draft else draft.openTail(today)
        }

        /**
         * 写真モードで撮ったゲーム。写真があり、矢の入ったエンドはどれも写真を撮ってある。入れ方は記録に
         * 持たないので、保存したゲームを開き直すときは記録の形から決める
         */
        private fun isPhotoRecording(sheet: Sheet): Boolean {
            val ends = sheet.rounds.flatMap { it.ends }
            return ends.any { it.hasPhoto } && ends.all { it.hasPhoto || it.points.isEmpty() }
        }

        /** どのラウンドにもエンドがあるようにする(開いているエンドが要る) */
        private fun opened(
            sheet: Sheet,
            today: String,
        ): Sheet {
            val date = if (sheet.backfilled) sheet.recordedAt else today
            val rounds =
                sheet.rounds
                    .ifEmpty {
                        listOf(
                            SheetRound(
                                number = 1,
                                recordedAt = date,
                                endSize = DEFAULT_END_SIZE,
                                roundSize = DEFAULT_ROUND_SIZE,
                                distanceM = DEFAULT_DISTANCE_M,
                                targetType = DEFAULT_TARGET_TYPE,
                            ),
                        )
                    }.map { if (it.ends.isEmpty()) it.copy(ends = listOf(SheetEnd(1, date))) else it }
            return sheet.copy(rounds = rounds)
        }
    }

    // ---- 今の位置 ----

    val round: SheetRound get() = sheet.rounds[roundIndex]
    val end: SheetEnd get() = round.ends[endIndex]
    val points: List<SheetPoint> get() = end.points
    val position: EndPosition get() = EndPosition(roundIndex, endIndex)

    private val undoneKey: String get() = "$roundIndex:$endIndex"
    private val currentUndone: List<SheetPoint> get() = undone[undoneKey].orEmpty()

    /** ゲームのいちばん後ろのエンドを見ている */
    private val isAtTail: Boolean get() = roundIndex == sheet.rounds.lastIndex && endIndex == round.ends.lastIndex

    // ---- ゲームの形 ----

    val gameSize: Int get() = sheet.gameSize ?: DEFAULT_GAME_SIZE
    val roundSize: Int get() = round.roundSize ?: DEFAULT_ROUND_SIZE
    val endSize: Int get() = round.endSize
    val arrowDiameterMm: Int get() = sheet.arrowDiameterMm ?: DEFAULT_ARROW_DIAMETER_MM

    /** あとから入力のゲームなら、その日付(yyyy-MM-dd) */
    val backfillDate: String? get() = if (sheet.backfilled) sheet.recordedAt else null

    /** どれかのエンドに写真がある */
    val hasPhotos: Boolean get() = sheet.rounds.any { round -> round.ends.any { it.hasPhoto } }

    /** 端末に置く写真を、ゲームごとに分けるキー */
    val photoQueueKey: String get() = sheet.clientKey ?: "game:${sheet.id}"

    val isEndFull: Boolean get() = points.size >= endSize

    /** ラウンドの最後のエンドまで矢が埋まった */
    val isRoundFull: Boolean
        get() = round.ends.size >= roundSize && endIndex == roundSize - 1 && isEndFull

    /** 最後のエンドまで来て、矢が埋まった */
    val isGameComplete: Boolean
        get() = isAtTail && isEndFull && round.ends.size >= roundSize && sheet.rounds.size >= gameSize

    val canBackPoint: Boolean get() = points.isNotEmpty()
    val canForwardPoint: Boolean get() = currentUndone.isNotEmpty() && !isEndFull
    val canBackEnd: Boolean get() = roundIndex > 0 || endIndex > 0

    /**
     * 後ろにエンドがあれば進める。いちばん後ろでは、矢が空でも次を開ける(撃たなかったエンドを飛ばせる)。
     * ゲームの最後のエンドからは進めない
     */
    val canForwardEnd: Boolean
        get() = !isAtTail || round.ends.size < roundSize || sheet.rounds.size < gameSize

    val roundTotal: Int get() = round.ends.sumOf { it.total }

    /** 今のラウンドのエンドごとの合計。矢の無いエンド(まだ開いていないものも)は null */
    val endTotals: List<Int?>
        get() =
            List(maxOf(roundSize, round.ends.size)) { index ->
                round.ends.getOrNull(index)?.takeIf { it.points.isNotEmpty() }?.total
            }

    /** 入れた矢の数 */
    val arrowCount: Int get() = sheet.rounds.sumOf { round -> round.ends.sumOf { it.points.size } }

    /** 今のラウンドの的での、点数の決まり */
    val rules: ScoringRules get() = rulesOf(round)

    private fun rulesOf(round: SheetRound): ScoringRules =
        ScoringRules(
            arrowRatio = arrowDiameterMm / (targetSizeCm(round.targetType) * 10),
            allIn = sheet.allIn,
            innerTen = isInnerTenBow(sheet.bowType),
        )

    // ---- ゲームの設定 ----

    /** 設定のシートに出す今の設定。ラウンドごとの値(距離・的・数)は今のラウンドのもの */
    val gameSetup: RoundSetup
        get() =
            RoundSetup(
                bowType = sheet.bowType ?: DEFAULT_BOW_TYPE,
                distanceM = round.distanceM,
                targetType = round.targetType,
                endSize = endSize,
                roundSize = roundSize,
                gameSize = gameSize,
                arrowDiameterMm = arrowDiameterMm,
                allIn = sheet.allIn,
                nockColor = sheet.nockColor,
                fletchColor = sheet.fletchColor,
                place = sheet.place,
                conditions = sheet.conditions,
            )

    /** 最後のラウンドの、末尾の開けただけのエンドの数 */
    private val blankTailEnds: Int get() = sheet.rounds.last().ends.asReversed().takeWhile { it.isBlank }.size

    /**
     * 設定で小さくできる数の下限。記録した矢・エンド・ラウンドの数。最後のラウンドの末尾の開けただけの
     * エンドと、開けただけの最後のラウンドは数えない(設定を小さくしたら外す。applySetup)
     */
    val setupMinSizes: SetupMinSizes
        get() {
            val rounds = sheet.rounds
            val endCounts = rounds.map { it.ends.size }.toMutableList()
            endCounts[endCounts.lastIndex] -= blankTailEnds
            return SetupMinSizes(
                endSize = maxOf(MIN_END_SIZE, rounds.maxOf { round -> round.ends.maxOfOrNull { it.points.size } ?: 0 }),
                roundSize = maxOf(MIN_ROUND_SIZE, endCounts.max()),
                gameSize = maxOf(MIN_GAME_SIZE, rounds.size - if (rounds.last().isBlank) 1 else 0),
            )
        }

    /**
     * ゲームの設定を変える。変えた値だけを書き、ラウンドごとの値はすべてのラウンドに当てる
     * (ゲームの中のラウンドは同じ設定。取り込んだ古いゲームのラウンドごとに違う値は、変えなければ残す)。
     * 数は setupMinSizes より小さくしない前提。記録済みの矢の点数は、的を変えても付け直さない
     */
    public fun applySetup(
        next: RoundSetup,
        today: String,
    ): ScoreDraft {
        val current = gameSetup
        var rounds =
            sheet.rounds.map {
                it.copy(
                    distanceM = if (next.distanceM != current.distanceM) next.distanceM else it.distanceM,
                    targetType = if (next.targetType != current.targetType) next.targetType else it.targetType,
                    endSize = if (next.endSize != current.endSize) next.endSize else it.endSize,
                    roundSize = if (next.roundSize != current.roundSize) next.roundSize else it.roundSize,
                )
            }
        // 数を小さくして溢れた、開けただけのラウンド・エンドを外し、いちばん後ろのエンドを見る
        var trimmed = false
        if (rounds.size > next.gameSize && rounds.last().isBlank) {
            rounds = rounds.dropLast(1)
            trimmed = true
        }
        val last = rounds.last()
        var ends = last.ends
        while (ends.size > (last.roundSize ?: next.roundSize) && ends.lastOrNull()?.isBlank == true) {
            ends = ends.dropLast(1)
            trimmed = true
        }
        rounds = rounds.dropLast(1) + last.copy(ends = ends)
        val applied =
            sheet.copy(
                bowType = if (next.bowType != current.bowType) next.bowType else sheet.bowType,
                arrowDiameterMm = if (next.arrowDiameterMm != current.arrowDiameterMm) next.arrowDiameterMm else sheet.arrowDiameterMm,
                allIn = next.allIn,
                nockColor = next.nockColor,
                fletchColor = next.fletchColor,
                place = next.place,
                conditions = next.conditions,
                gameSize = if (next.gameSize != current.gameSize) next.gameSize else sheet.gameSize,
                rounds = rounds,
            )
        val opened = opened(applied, today)
        val round = if (trimmed) opened.rounds.lastIndex else roundIndex.coerceAtMost(opened.rounds.lastIndex)
        val lastEnd = opened.rounds[round].ends.lastIndex
        return copy(
            sheet = opened,
            roundIndex = round,
            endIndex = if (trimmed) lastEnd else endIndex.coerceAtMost(lastEnd),
            dirty = true,
        )
    }

    // ---- 矢 ----

    private fun withRound(
        index: Int,
        change: (SheetRound) -> SheetRound,
    ): ScoreDraft {
        val rounds = sheet.rounds.toMutableList().also { it[index] = change(it[index]) }
        return copy(sheet = sheet.copy(rounds = rounds), dirty = true)
    }

    private fun withEndAt(
        at: EndPosition,
        change: (SheetEnd) -> SheetEnd,
    ): ScoreDraft =
        withRound(at.roundIndex) { round ->
            round.copy(ends = round.ends.toMutableList().also { it[at.endIndex] = change(it[at.endIndex]) })
        }

    private fun withEnd(change: (SheetEnd) -> SheetEnd): ScoreDraft = withEndAt(position, change)

    /**
     * 写真モードでは、エンドの矢を高い点数から並べる。写真からは撃った順が分からないので、
     * 点数を高い方から記録する慣わしに合わせる。同じ点数どうしは今の順のまま
     */
    private fun ordered(points: List<SheetPoint>): List<SheetPoint> {
        val sorted = if (photoPhase == null) points else points.sortedByDescending { it.score }
        return sorted.mapIndexed { index, point -> point.copy(number = index + 1) }
    }

    private fun withPoints(
        points: List<SheetPoint>,
        undone: List<SheetPoint>,
    ): ScoreDraft {
        val kept = if (undone.isEmpty()) this.undone - undoneKey else this.undone + (undoneKey to undone)
        return withEnd { it.copy(points = ordered(points)) }.copy(undone = kept)
    }

    /** 矢を一本入れる。エンドが満ちていれば何もしない */
    public fun addPoint(
        score: Int,
        x: Double?,
        y: Double?,
        at: ShotTime,
    ): ScoreDraft {
        if (isEndFull) return this
        // 新しく入れた矢で、このエンドの履歴が分かれる
        return withPoints(points + SheetPoint(0, score, x, y, at.date, at.instant), emptyList())
    }

    /** index 番目の矢を、別の位置・点数に動かす。入れた時刻はそのまま */
    public fun movePoint(
        index: Int,
        score: Int,
        x: Double,
        y: Double,
    ): ScoreDraft {
        val point = points.getOrNull(index) ?: return this
        val moved = points.toMutableList().also { it[index] = point.copy(score = score, x = x, y = y) }
        return withPoints(moved, currentUndone)
    }

    /** index 番目の矢を外す。restorePoint で入れ直せる */
    public fun removePointAt(index: Int): ScoreDraft {
        val point = points.getOrNull(index) ?: return this
        // 入れ直す矢は新しい矢として送る
        return withPoints(points.filterIndexed { at, _ -> at != index }, currentUndone + point.copy(id = null))
    }

    /** 最後の矢を外す */
    public fun removeLastPoint(): ScoreDraft = removePointAt(points.lastIndex)

    /** 外した矢を、同じ点数・位置・時刻で入れ直す */
    public fun restorePoint(): ScoreDraft {
        if (!canForwardPoint) return this
        return withPoints(points + currentUndone.last(), currentUndone.dropLast(1))
    }

    // ---- 写真モード ----

    /** 今のエンドに写真を撮った印を付ける。矢が無くても、保存で空のエンドとして捨てなくなる */
    public fun markPhoto(): ScoreDraft =
        withEnd {
            // 読み込んだエンドは推測を入れた扱いなので、写真の無かったエンドに初めて撮ったら入れられるように戻す
            it.copy(hasPhoto = true, estimatesApplied = it.hasPhoto && it.estimatesApplied)
        }

    /** その位置のエンドに、写真の推測をまだ入れていない(矢も無い) */
    public fun needsEstimatesAt(at: EndPosition): Boolean {
        val end = sheet.rounds.getOrNull(at.roundIndex)?.ends?.getOrNull(at.endIndex) ?: return false
        return !end.estimatesApplied && end.points.isEmpty()
    }

    /**
     * 写真の推測(確からしい順)を、その位置のエンドの矢として点数を付けて入れる。
     * 矢の無いエンドに一度だけ入れ、そのあとは人が直す。全部の矢を外しても入れ直さない
     *
     * @param shotAt 矢に付ける時刻(ISO 8601)
     */
    public fun applyEstimatesAt(
        at: EndPosition,
        estimates: List<ArrowEstimate>,
        shotAt: String,
    ): ScoreDraft {
        if (!needsEstimatesAt(at) || estimates.isEmpty()) return this
        val round = sheet.rounds[at.roundIndex]
        val rules = rulesOf(round)
        return withEndAt(at) { end ->
            val points =
                estimates.take(round.endSize).map {
                    SheetPoint(0, scoreAtPosition(it.x, it.y, rules), it.x, it.y, end.recordedAt, shotAt)
                }
            end.copy(points = ordered(points), estimatesApplied = true)
        }
    }

    /** 今のエンドの矢を外し、写真の推測を入れ直せるようにする(的を合わせ直した・撮り直したあと) */
    public fun resetEstimates(): ScoreDraft =
        withEnd { it.copy(points = emptyList(), estimatesApplied = false) }.copy(undone = undone - undoneKey)

    // ---- エンドの行き来 ----

    /** 前のエンドへ位置を動かす。何も消さない */
    public fun goBackEnd(): ScoreDraft =
        when {
            endIndex > 0 -> copy(endIndex = endIndex - 1)
            roundIndex > 0 -> copy(roundIndex = roundIndex - 1, endIndex = sheet.rounds[roundIndex - 1].ends.lastIndex)
            else -> this
        }

    /** 後ろのエンドへ位置を動かす。いちばん後ろなら、次のエンドを新しく開く(ラウンドが満ちていれば次のラウンド) */
    public fun goForwardEnd(today: String): ScoreDraft =
        when {
            !canForwardEnd -> this
            endIndex < round.ends.lastIndex -> copy(endIndex = endIndex + 1)
            roundIndex < sheet.rounds.lastIndex -> copy(roundIndex = roundIndex + 1, endIndex = 0)
            else -> openNextEnd(today)
        }

    /** いちばん後ろに次のエンドを開き、そこを見る。ラウンドが満ちていれば次のラウンドを開く */
    private fun openNextEnd(today: String): ScoreDraft {
        val date = backfillDate ?: today
        val last = sheet.rounds.last()
        val lastIndex = sheet.rounds.lastIndex
        if (last.ends.size < (last.roundSize ?: DEFAULT_ROUND_SIZE)) {
            return withRound(lastIndex) { it.copy(ends = it.ends + SheetEnd(it.ends.size + 1, date)) }
                .copy(roundIndex = lastIndex, endIndex = last.ends.size)
        }
        if (sheet.rounds.size >= gameSize) return this
        // ゲームの中のラウンドは同じ設定なので、前のラウンドの値を引き継ぐ
        val opened =
            last.copy(
                id = null,
                number = last.number + 1,
                recordedAt = date,
                roundSize = last.roundSize ?: DEFAULT_ROUND_SIZE,
                comment = null,
                ends = listOf(SheetEnd(1, date)),
            )
        return copy(
            sheet = sheet.copy(rounds = sheet.rounds + opened),
            roundIndex = lastIndex + 1,
            endIndex = 0,
            dirty = true,
        )
    }

    /**
     * いちばん後ろのエンドを見ているとき、続きを入れられるようにする。満ちたエンド(撮影では写真を撮ったエンド)で
     * 終わっていれば、次のエンドを開けておく。ゲームの最後のエンドなら開けない。開けただけでは dirty にしない
     */
    private fun openTail(today: String): ScoreDraft {
        val isDone = if (photoPhase == PhotoPhase.RECORD) end.hasPhoto else isEndFull
        return if (isDone && canForwardEnd) openNextEnd(today).copy(dirty = dirty) else this
    }

    // ---- コメント ----

    /** ゲーム・今のラウンド・今のエンドのコメントを書く(あれば置き換える)。空白だけなら消す */
    public fun saveComment(
        target: CommentTarget,
        body: String,
    ): ScoreDraft {
        val text = body.trim().ifEmpty { null }
        return when (target) {
            CommentTarget.GAME -> copy(sheet = sheet.copy(comment = text), dirty = true)
            CommentTarget.ROUND -> withRound(roundIndex) { it.copy(comment = text) }
            CommentTarget.END -> withEnd { it.copy(comment = text) }
        }
    }

    // ---- 送る ----

    /**
     * API に送る記録。末尾の、矢もコメントも無いエンド・ラウンドは外す(開けただけのエンドを、点数表に
     * 空の行として残さない)
     */
    public fun sheetToSend(): Sheet {
        val rounds = sheet.rounds.toMutableList()
        while (rounds.isNotEmpty()) {
            val last = rounds.last()
            when {
                last.ends.lastOrNull()?.isBlank == true -> rounds[rounds.lastIndex] = last.copy(ends = last.ends.dropLast(1))
                // JDK の List.removeLast は古い Android に無いので使わない
                last.ends.isEmpty() && last.comment.isNullOrBlank() -> rounds.removeAt(rounds.lastIndex)
                else -> break
            }
        }
        return sheet.copy(rounds = rounds)
    }

    /** 残すものが何も無い */
    val isEmpty: Boolean get() = sheetToSend().rounds.isEmpty() && sheet.comment.isNullOrBlank()

    /**
     * 保存の応答の id を、手元の同じ位置のものに当てる。送らなかった末尾は API で消えた(またはまだ無い)ので
     * id を外し、次の保存で作り直させる
     */
    public fun applySaved(saved: Sheet): ScoreDraft {
        val rounds =
            sheet.rounds.mapIndexed { roundIndex, round ->
                val savedRound = saved.rounds.getOrNull(roundIndex)
                round.copy(
                    id = savedRound?.id,
                    ends =
                        round.ends.mapIndexed { endIndex, end ->
                            val savedEnd = savedRound?.ends?.getOrNull(endIndex)
                            end.copy(
                                id = savedEnd?.id,
                                points =
                                    end.points.mapIndexed { pointIndex, point ->
                                        point.copy(id = savedEnd?.points?.getOrNull(pointIndex)?.id)
                                    },
                            )
                        },
                )
            }
        return copy(
            // 入力の途中に試合が消されると、API は試合から外して保存する。外れたことを手元にも写す
            sheet = sheet.copy(id = saved.id, revision = saved.revision, matchId = saved.matchId, rounds = rounds),
            dirty = false,
        )
    }

    // ---- ほかの画面・端末で変わったとき ----

    /** 手元の記録を捨て、API から読んだ記録に替える。見ていたエンドが無くなれば、いちばん後ろを開く */
    public fun adopt(
        latest: Sheet,
        today: String,
    ): ScoreDraft {
        val sheet = opened(latest, today)
        val kept = sheet.rounds.getOrNull(roundIndex)?.ends?.getOrNull(endIndex) != null
        val round = if (kept) roundIndex else sheet.rounds.lastIndex
        val adopted =
            copy(
                sheet = sheet,
                roundIndex = round,
                endIndex = if (kept) endIndex else sheet.rounds[round].ends.lastIndex,
                undone = emptyMap(),
                dirty = false,
            )
        return if (kept) adopted else adopted.openTail(today)
    }

    /**
     * 手元の記録で上書きできるようにする。API の今の記録をもとにしたことにし、API から消えている
     * ラウンド・エンド・矢は id を外して作り直させる
     */
    public fun rebaseOnto(latest: Sheet): ScoreDraft {
        val latestRounds = latest.rounds.associateBy { it.id }
        val rounds =
            sheet.rounds.map { round ->
                val latestRound = round.id?.let(latestRounds::get)
                val latestEnds = latestRound?.ends.orEmpty().associateBy { it.id }
                round.copy(
                    id = latestRound?.id,
                    ends =
                        round.ends.map { end ->
                            val latestEnd = end.id?.let(latestEnds::get)
                            val pointIds = latestEnd?.points.orEmpty().mapNotNull { it.id }.toSet()
                            end.copy(
                                id = latestEnd?.id,
                                points = end.points.map { if (it.id in pointIds) it else it.copy(id = null) },
                            )
                        },
                )
            }
        return copy(sheet = sheet.copy(revision = latest.revision, rounds = rounds), dirty = true)
    }

    /**
     * 手元の記録を、元のゲームから切り離して新しいゲームにする。
     *
     * @param photoEnds 端末に写真のあるエンド。置き場の写真は元のゲームのもので、移せない
     * @param keepMatch 元のゲームが消えている。残っているなら、同じ試合に二つ並ばないよう試合から外す
     */
    public fun detach(
        clientKey: String,
        photoEnds: Set<EndPosition>,
        keepMatch: Boolean,
    ): ScoreDraft {
        val rounds =
            sheet.rounds.mapIndexed { roundIndex, round ->
                round.copy(
                    id = null,
                    ends =
                        round.ends.mapIndexed { endIndex, end ->
                            end.copy(
                                id = null,
                                hasPhoto = EndPosition(roundIndex, endIndex) in photoEnds,
                                points = end.points.map { it.copy(id = null) },
                            )
                        },
                )
            }
        return copy(
            sheet =
                sheet.copy(
                    id = null,
                    clientKey = clientKey,
                    revision = null,
                    matchId = if (keepMatch) sheet.matchId else null,
                    rounds = rounds,
                ),
            dirty = true,
        )
    }
}
