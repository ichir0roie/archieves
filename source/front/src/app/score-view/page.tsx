"use client";

import Link from "next/link";
import { Suspense, useEffect, useRef, useState } from "react";
import { useRouter, useSearchParams } from "next/navigation";
import AiCommentPanel from "@/components/AiCommentPanel";
import ApiErrorAlert from "@/components/ApiErrorAlert";
import ArrowMap, { hasPosition } from "@/components/ArrowMap";
import CommentField from "@/components/CommentField";
import BackButton from "@/components/BackButton";
import GameConditionList from "@/components/GameConditionList";
import DeleteConfirmModal from "@/components/DeleteConfirmModal";
import PageHeader from "@/components/PageHeader";
import RoundScoreSheet from "@/components/RoundScoreSheet";
import SettingsMenu, { type SettingsMenuItem } from "@/components/SettingsMenu";
import {
  deleteEndComment,
  deleteGame,
  deleteGameAiComment,
  deleteGameComment,
  deleteRoundComment,
  getGameSheet,
  getLatestGameSheet,
  listGameComments,
  requestAiComment,
  saveEndComment,
  saveGameComment,
  saveRoundComment,
  toErrorDetails,
  type EndSheetRead,
  type ErrorDetails,
  type GameComments,
  type GameSheetRead,
  type PointRead,
  type RoundSheetRead,
} from "@/lib/api";
import { getCurrentUser } from "@/lib/auth/currentUser";
import { SCORE_CARD_PATH } from "@/lib/destinations";
import { NO_CONDITIONS, type GameConditions } from "@/lib/score/conditions";
import { matchPath } from "@/lib/score/match";
import { countRings, totalScore } from "@/lib/score/scoreFunctions";
import { ScoreManager } from "@/lib/score/scoreManager";
import { useAiCommentState } from "@/lib/score/useAiCommentState";
import { useLoad } from "@/hooks/useLoad";
import { useEndPhotoBackgrounds } from "@/lib/photo/endPhotoBackground";
import { PHOTO_SENT_EVENT } from "@/lib/photo/photoUploader";
import { useOnResume } from "@/hooks/useOnResume";
import { useT } from "@/lib/text";

/** 画面に出すコメントの文。ラウンド・エンドは id ごと */
type CommentTexts = {
  game: string | null;
  rounds: Record<number, string>;
  ends: Record<number, string>;
};

const NO_COMMENTS: CommentTexts = { game: null, rounds: {}, ends: {} };

function toCommentTexts(comments: GameComments): CommentTexts {
  return {
    game: comments.game?.body ?? null,
    rounds: Object.fromEntries(comments.rounds.map((c) => [c.round_id, c.body])),
    ends: Object.fromEntries(comments.ends.map((c) => [c.end_id, c.body])),
  };
}

function sheetCommentTexts(sheet: GameSheetRead): CommentTexts {
  const rounds: Record<number, string> = {};
  const ends: Record<number, string> = {};
  for (const round of sheet.rounds) {
    if (round.comment !== null) rounds[round.id] = round.comment;
    for (const end of round.ends) {
      if (end.comment !== null) ends[end.id] = end.comment;
    }
  }
  return { game: sheet.comment, rounds, ends };
}

/** コメントを付ける場所 */
type CommentPlace =
  | { kind: "game"; gameId: number }
  | { kind: "round"; roundId: number }
  | { kind: "end"; endId: number };

/** API に書けなかったコメント */
type FailedComment = {
  place: CommentPlace;
  /** 場所の名前(「ラウンド 1 エンド 2」など) */
  title: string;
  /** 書こうとした文。null は消そうとした */
  body: string | null;
};

function placeKey(place: CommentPlace): string {
  if (place.kind === "game") return "game";
  return place.kind === "round" ? `round:${place.roundId}` : `end:${place.endId}`;
}

function commentAt(comments: CommentTexts, place: CommentPlace): string | null {
  if (place.kind === "game") return comments.game;
  if (place.kind === "round") return comments.rounds[place.roundId] ?? null;
  return comments.ends[place.endId] ?? null;
}

function withCommentAt(
  comments: CommentTexts,
  place: CommentPlace,
  body: string | null,
): CommentTexts {
  if (place.kind === "game") return { ...comments, game: body };
  if (place.kind === "round") {
    return { ...comments, rounds: withBody(comments.rounds, place.roundId, body) };
  }
  return { ...comments, ends: withBody(comments.ends, place.endId, body) };
}

function writeComment(place: CommentPlace, body: string | null): Promise<unknown> {
  if (place.kind === "game") {
    return body === null ? deleteGameComment(place.gameId) : saveGameComment(place.gameId, body);
  }
  if (place.kind === "round") {
    return body === null ? deleteRoundComment(place.roundId) : saveRoundComment(place.roundId, body);
  }
  return body === null ? deleteEndComment(place.endId) : saveEndComment(place.endId, body);
}

function withBody(bodies: Record<number, string>, id: number, body: string | null) {
  const next = { ...bodies };
  if (body === null) delete next[id];
  else next[id] = body;
  return next;
}

/** ラウンドの一エンドと、そこに記録した矢。 */
type ViewEnd = {
  end: EndSheetRead;
  points: Array<PointRead>;
};

/** 点数表に描くゲームの一ラウンド。 */
type ViewRound = {
  round: RoundSheetRead;
  ends: Array<ViewEnd>;
};

export default function Page() {
  const T = useT();
  return (
    <Suspense
      fallback={
        <div className="page">
          <p className="status empty">{T.loading}</p>
        </div>
      }
    >
      <ScoreViewContent />
    </Suspense>
  );
}

function ScoreViewContent() {
  const T = useT();
  // コメントの書き込みは置き場所(ゲーム・ラウンド・エンド)ごとに順に流す。続けて書き換えたときに、
  // 古い書き込みが後から着いて新しい文を上書きしないように
  // 書けたら true になる
  const commentWrites = useRef(new Map<string, Promise<boolean>>());
  // 画面での操作(コメント・編集・削除)の失敗。読み込みの失敗は loaded.error
  const [actionError, setActionError] = useState<ErrorDetails | null>(null);
  // 書けなかったコメント。書き直せるまで画面に残す。キーは placeKey
  const [failedComments, setFailedComments] = useState<Record<string, FailedComment>>({});
  const hasFailedComments = Object.keys(failedComments).length > 0;
  // 右上の設定から選んだ削除の確かめ
  const [confirming, setConfirming] = useState<"game" | "aiComment" | null>(null);
  // ゲームを消して一覧へ移るまでの間。画面に戻っても読み直さない(消したゲームを読みに行く)
  const [deleting, setDeleting] = useState(false);
  // 上げると読み直す(画面に戻ったとき・再試行)
  const [reloadKey, setReloadKey] = useState(0);
  const searchParams = useSearchParams();
  const requestedId = searchParams.get("gameId");
  const router = useRouter();

  const loaded = useLoad(async () => {
    if (!requestedId) {
      throw new Error(T.profile.scoreView.noGame);
    }
    // 裏で書いているコメントが API に届いてから読む。でないと押したばかりのコメントが古い文に戻る
    await Promise.all(commentWrites.current.values());
    // ラウンド・エンド・矢・コメントを一度の要求で読む(ラウンドやエンドごとに呼ぶと、矢の多いゲームで要求が並ぶ)
    // 書けなかったコメントが残っている間は、読み直せなくてもホームへ戻さない(文が画面ごと消える)
    const read = hasFailedComments ? getLatestGameSheet : getGameSheet;
    const sheet = await read(Number(requestedId));
    return {
      gameId: sheet.id,
      matchId: sheet.match_id,
      aiComment: sheet.ai_comment,
      place: sheet.place,
      conditions: {
        venue: sheet.venue,
        weather: sheet.weather,
        windSpeed: sheet.wind_speed,
        windDirection: sheet.wind_direction,
      },
      rounds: sheet.rounds.map((round) => ({
        round,
        ends: round.ends.map((end) => ({
          end,
          points: end.points,
        })),
      })),
      comments: sheetCommentTexts(sheet),
    };
  }, [requestedId, reloadKey]);
  const gameId = loaded.data?.gameId ?? null;
  const matchId = loaded.data?.matchId ?? null;
  const rounds = loaded.data?.rounds ?? null;
  const error = actionError ?? loaded.error;
  // 写真モードで撮ったゲーム。元の写真の一覧と、写真を見ての補正へ行ける
  const hasPhotos = rounds?.some((viewRound) => viewRound.ends.some((viewEnd) => viewEnd.end.has_photo)) ?? false;
  // エンドの的のモーダルに敷く、補正した荒い画像。一覧は URL だけで、画像は開いたエンドの分だけ読む
  const endPhoto = useEndPhotoBackgrounds(hasPhotos ? gameId : null);

  const [aiCommentState, setAiCommentState] = useAiCommentState(gameId, reloadKey, reload);

  // コメントは押した時点で画面に出す(API には裏で書く)ので、読んだものとは別に持つ。読み直したら読んだものに戻す
  const [comments, setComments] = useState<CommentTexts>(NO_COMMENTS);
  const [commentsLoadedFrom, setCommentsLoadedFrom] = useState(loaded.data);
  if (commentsLoadedFrom !== loaded.data) {
    setCommentsLoadedFrom(loaded.data);
    setComments(loaded.data?.comments ?? NO_COMMENTS);
  }

  function reload() {
    setActionError(null);
    setReloadKey((key) => key + 1);
  }

  // 終了から来る途中で閉じた・裏に回したときは、読み込みが失敗・途中のまま、あるいは古いまま戻るので読み直す。
  // 前の読み込みは待たない(裏に回る前の読み込みが止まったまま返らないことがある)。useLoad が古い応答を捨てる
  useOnResume(() => {
    if (!deleting) reload();
  });

  // 終了した直後は、写真の受け付けより先にゲームを読むことがある。そのままだと写真への入口が出ないので、
  // 写真を送り終えたら読み直す
  useEffect(() => {
    if (hasPhotos || deleting) return;
    const onSent = () => setReloadKey((key) => key + 1);
    window.addEventListener(PHOTO_SENT_EVENT, onSent);
    return () => window.removeEventListener(PHOTO_SENT_EVENT, onSent);
  }, [hasPhotos, deleting]);

  /**
   * コメントを、押した時点で画面に出し、API へは裏で書く(書き終わるまで待たせない)。空の文は消す。
   * 書けなかったときは、画面のコメントを書けている所に戻し、書けなかった文を「もう一度保存」と一緒に残す。
   */
  function saveCommentInBackground(place: CommentPlace, title: string, next: string | null) {
    const key = placeKey(place);
    setActionError(null);
    forgetFailedComment(key);
    setComments((current) => withCommentAt(current, place, next));
    const queued: Promise<boolean> = (commentWrites.current.get(key) ?? Promise.resolve(true))
      .then(() => writeComment(place, next))
      .then(
        () => true,
        async (e) => {
          // 同じ場所に続けて書いていれば、その文で置き換わるので、こちらの失敗は知らせない
          if (commentWrites.current.get(key) !== queued) return false;
          setActionError(toErrorDetails(e));
          setFailedComments((current) => ({
            ...current,
            [key]: { place, title, body: next },
          }));
          if (gameId === null) return false;
          try {
            const saved = commentAt(toCommentTexts(await listGameComments(gameId)), place);
            if (commentWrites.current.get(key) !== queued) return false;
            setComments((current) => withCommentAt(current, place, saved));
          } catch {
            // 読み直せなくても、書けなかった文は出ている
          }
          return false;
        },
      );
    commentWrites.current.set(key, queued);
  }

  function forgetFailedComment(key: string) {
    setFailedComments((current) => {
      if (!(key in current)) return current;
      const rest = { ...current };
      delete rest[key];
      return rest;
    });
  }

  function onSaveComment(place: CommentPlace, title: string, body: string) {
    const next = body.length === 0 ? null : body;
    if (next === commentAt(comments, place)) return;
    saveCommentInBackground(place, title, next);
  }

  async function onSaveGameComment(body: string) {
    if (gameId === null) return;
    onSaveComment({ kind: "game", gameId }, T.profile.scoreView.gameTitle, body);
  }

  async function onSaveRoundComment(roundId: number, body: string) {
    onSaveComment({ kind: "round", roundId }, placeTitle(roundId, null), body);
  }

  async function onSaveEndComment(endId: number, body: string) {
    onSaveComment({ kind: "end", endId }, placeTitle(null, endId), body);
  }

  /** 書けなかったコメントに付ける、ラウンド・エンドの名前 */
  function placeTitle(roundId: number | null, endId: number | null): string {
    for (const { round, ends } of rounds ?? []) {
      if (round.id === roundId) return T.profile.scoreView.roundTitle(round.number);
      const found = ends.find((viewEnd) => viewEnd.end.id === endId);
      if (found) return T.profile.scoreView.endMapTitle(round.number, found.end.number);
    }
    return T.profile.scoreView.comment;
  }

  // 入力の画面は手元のキャッシュから開く。ここで API から丸ごと読んでキャッシュを作り直し、
  // いちばん最後のエンドに戻る。photoReview なら、写真を見ての補正として最初のエンドから開く
  async function editGame(photoReview: boolean = false) {
    if (gameId === null) return;
    setActionError(null);
    try {
      const { userId } = await getCurrentUser();
      if (
        ScoreManager.hasUnsavedCache(userId) &&
        !window.confirm(T.profile.scoreView.discardUnsaved)
      ) {
        return;
      }
      // 裏で書いているコメントが API に届いてから読む。でないと編集の保存で、そのコメントを消してしまう
      const written = await Promise.all(commentWrites.current.values());
      // 画面を移ると、書けなかったコメントの文は消える
      if (
        written.includes(false) &&
        !window.confirm(T.profile.scoreView.failedComment.discardConfirm)
      ) {
        return;
      }
      await ScoreManager.startEditing(userId, gameId, photoReview);
      router.push(SCORE_CARD_PATH);
    } catch (e) {
      setActionError(toErrorDetails(e));
    }
  }

  async function onRequestAiComment() {
    if (gameId === null) return;
    setActionError(null);
    try {
      setAiCommentState(await requestAiComment(gameId));
    } catch (e) {
      setActionError(toErrorDetails(e));
    }
  }

  async function onDeleteAiComment() {
    if (gameId === null) return;
    await deleteGameAiComment(gameId);
    setConfirming(null);
    reload();
  }

  async function onDeleteGame() {
    if (gameId === null) return;
    setDeleting(true);
    try {
      await deleteGame(gameId);
    } catch (e) {
      setDeleting(false);
      throw e;
    }
    // 消したゲームを「入力中のゲームを続ける」に残さない
    const { userId } = await getCurrentUser();
    ScoreManager.forgetGame(userId, gameId);
    router.push("/score-log");
  }

  const settingsItems: SettingsMenuItem[] =
    gameId === null
      ? []
      : [
          ...(loaded.data?.aiComment
            ? [
                {
                  label: T.profile.scoreView.ai.delete,
                  className: "AiCommentDelete",
                  onSelect: () => setConfirming("aiComment"),
                },
              ]
            : []),
          {
            label: T.profile.scoreView.deleteGame,
            className: "DeleteGameButton",
            onSelect: () => setConfirming("game"),
          },
        ];

  function endComment(endId: number): string | null {
    return comments.ends[endId] ?? null;
  }

  function roundComment(roundId: number): string | null {
    return comments.rounds[roundId] ?? null;
  }

  return (
    <div className="page wide">
      <PageHeader
        title={T.profile.scoreView.title}
        actions={
          gameId !== null && (
            <>
              <span className="ScoreViewGameId muted small">{T.profile.scoreView.gameId(gameId)}</span>
              <SettingsMenu items={settingsItems} />
            </>
          )
        }
      />
      {matchId !== null && (
        <Link
          className="ScoreViewMatch"
          href={matchPath(matchId)}
        >
          {T.match.title}: {T.match.result.title}
        </Link>
      )}
      {error && <ApiErrorAlert error={error} />}
      {Object.entries(failedComments).map(([key, failed]) => (
        <div
          key={key}
          className="FailedComment panel stack tight"
          role="alert"
        >
          <b>{T.profile.scoreView.failedComment.title(failed.title)}</b>
          <p className="pre-wrap">{failed.body ?? T.profile.scoreView.failedComment.deleting}</p>
          <div className="row">
            <button
              type="button"
              onClick={() => {
                setActionError(null);
                commentWrites.current.delete(key);
                forgetFailedComment(key);
              }}
            >
              {T.profile.scoreView.failedComment.discard}
            </button>
            <button
              type="button"
              className="primary"
              onClick={() => saveCommentInBackground(failed.place, failed.title, failed.body)}
            >
              {T.profile.scoreView.failedComment.retry}
            </button>
          </div>
        </div>
      ))}
      {loaded.error && rounds === null && (
        <button
          type="button"
          className="primary"
          onClick={reload}
        >
          {T.retry}
        </button>
      )}
      {rounds === null ? (
        !loaded.error && <p className="status empty">{T.loading}</p>
      ) : (
        <>
          {rounds.length === 0 && (
            <p className="status empty">{T.profile.scoreView.noScores}</p>
          )}
          {rounds.map((viewRound) => (
            <RoundScoreSheet
              key={viewRound.round.id}
              round={viewRound.round}
              roundComment={roundComment(viewRound.round.id)}
              endComment={endComment}
              onSaveRoundComment={onSaveRoundComment}
              onSaveEndComment={onSaveEndComment}
              endPhoto={endPhoto}
            />
          ))}
          {rounds.length > 0 && (
            <GameSummary
              rounds={rounds}
              place={loaded.data?.place ?? null}
              conditions={loaded.data?.conditions ?? NO_CONDITIONS}
              comment={comments.game}
              onSaveComment={onSaveGameComment}
              onEdit={() => editGame()}
            />
          )}
          {gameId !== null && hasPhotos && (
            <div className="GamePhotos stack tight">
              <button
                type="button"
                className="ReviewWithPhotosButton block"
                onClick={() => editGame(true)}
              >
                {T.profile.scoreView.reviewWithPhotos}
              </button>
              <Link
                className="GamePhotosLink"
                href={`/score-view/photos?gameId=${gameId}`}
              >
                {T.profile.scoreView.photos}
              </Link>
            </div>
          )}
          <AiCommentPanel
            aiComment={loaded.data?.aiComment ?? null}
            state={aiCommentState}
            onRequest={onRequestAiComment}
          />
        </>
      )}
      {confirming === "game" && (
        <DeleteConfirmModal
          title={T.profile.scoreView.deleteConfirmTitle}
          message={T.profile.scoreView.deleteConfirm}
          onClose={() => setConfirming(null)}
          onConfirm={onDeleteGame}
        />
      )}
      {confirming === "aiComment" && (
        <DeleteConfirmModal
          title={T.profile.scoreView.ai.delete}
          message={T.profile.scoreView.ai.deleteConfirm}
          onClose={() => setConfirming(null)}
          onConfirm={onDeleteAiComment}
        />
      )}
      <BackButton />
    </div>
  );
}

/** ゲーム全体の合計点・X・10・M の本数とコメント、的の集計、編集に戻るボタン。それぞれ別の枠 */
function GameSummary({
  rounds,
  place,
  conditions,
  comment,
  onSaveComment,
  onEdit,
}: {
  rounds: Array<ViewRound>;
  place: string | null;
  conditions: GameConditions;
  comment: string | null;
  onSaveComment: (body: string) => Promise<void>;
  onEdit: () => void;
}) {
  const T = useT();
  const points = rounds.flatMap((viewRound) =>
    viewRound.ends.flatMap((viewEnd) => viewEnd.points),
  );
  const { x, ten, miss } = countRings(points);
  const items = [
    { label: T.profile.scoreView.gameTotal, value: totalScore(points) },
    { label: T.profile.scoreView.countX, value: x },
    { label: T.profile.scoreView.countTen, value: ten },
    { label: T.profile.scoreView.countMiss, value: miss },
  ];

  return (
    <>
      <div className="GameComment GameSummary panel view-comment-block">
        <div className="view-summary">
          {items.map((item) => (
            <div key={item.label}>
              <div className="muted small">{item.label}</div>
              <div className="view-summary-value">{item.value}</div>
            </div>
          ))}
          <CommentField
            iconOnly
            title={T.profile.scoreView.gameTitle}
            body={comment}
            onSave={onSaveComment}
          />
        </div>
        <GameConditionList
          place={place}
          conditions={conditions}
        />
        {comment && <p className="CommentText view-comment-text">{comment}</p>}
      </div>
      {points.some(hasPosition) && (
        <div className="ArrowMapPanel panel">
          <ArrowMap points={points} />
        </div>
      )}
      <button type="button" className="EditGameButton block" onClick={onEdit}>
        {T.profile.scoreView.edit}
      </button>
    </>
  );
}
