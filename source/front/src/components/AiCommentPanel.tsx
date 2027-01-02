"use client";

import AiFundingNote from "@/components/AiFundingNote";
import type { AiCommentRead, AiCommentStateRead } from "@/lib/api";
import { formatDateTime } from "@/lib/formatDateTime";
import { isWritingAiComment } from "@/lib/score/useAiCommentState";
import { useT } from "@/lib/text";

type Props = {
  aiComment: AiCommentRead | null;
  /** AI コメントの進み具合。読めていなければ null */
  state: AiCommentStateRead | null;
  onRequest: () => void;
};

/**
 * スコアの画面の最後に出す、AI の指摘・改善点。ゲームを終えると API が自動で書かせる。ボタンは、書き直しと、
 * 自動で書かれなかったゲームのため。本人の AI(Claude Code など)もトークンで書く。消すのは画面の右上の設定から。
 * コメントが無く、AI の利用に同意していない人には何も出さない(機能があることも見せない)
 */
export default function AiCommentPanel({ aiComment, state, onRequest }: Props) {
  const T = useT();
  const texts = T.profile.scoreView.ai;
  const writing = isWritingAiComment(state);
  const canRequest = state?.can_request ?? false;
  // 本人の AI が書いたあとは、前の失敗を知らせても直すことが無い
  const failed = state?.status === "failed" && (aiComment === null || canRequest);

  // コメントがあれば、書き直せないことまでは知らせない
  const limitReached = (state?.limit_reached ?? false) && aiComment === null && !writing;

  if (aiComment === null && !writing && !failed && !canRequest && !limitReached) return null;
  return (
    <section className="AiComment panel stack tight">
      <h2>{texts.title}</h2>
      {aiComment && (
        <>
          <p className="AiCommentText pre-wrap">{aiComment.body}</p>
          <span className="muted small">
            {texts.author(aiComment.author, formatDateTime(aiComment.updated_at))}
          </span>
        </>
      )}
      {writing && (
        <p
          className="AiCommentWriting muted small"
          role="status"
        >
          {aiComment ? texts.rewriting : texts.writing}
        </p>
      )}
      {failed && <p className="AiCommentFailed muted small">{texts.failed}</p>}
      {canRequest && (
        <button
          type="button"
          className="AiCommentRequest"
          onClick={onRequest}
        >
          {aiComment ? texts.rewrite : texts.write}
        </button>
      )}
      {state && (canRequest || limitReached) && <AiFundingNote state={state} />}
    </section>
  );
}
