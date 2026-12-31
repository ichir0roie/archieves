"use client";

import Link from "next/link";
import type { AiCommentStateRead } from "@/lib/api";
import { formatUsd } from "@/lib/formatUsd";
import { useT } from "@/lib/text";

type Props = {
  state: Pick<
    AiCommentStateRead,
    "funding" | "free_remaining" | "raises_to_usd" | "limit_reached"
  >;
};

/** AI に頼むボタンのそばに出す、費用が何から出るか。無料で使える人には何も出さない */
export default function AiFundingNote({ state }: Props) {
  const T = useT();
  const texts = T.settings.ai.funding;

  if (state.limit_reached) {
    return (
      <div className="AiLimitReached stack tight">
        <p className="small">{texts.limitReached}</p>
        <Link href="/settings#ai">{texts.openSettings}</Link>
      </div>
    );
  }
  if (state.raises_to_usd !== null) {
    return (
      <p className="AiFundingNote small">{texts.raises(formatUsd(T, state.raises_to_usd))}</p>
    );
  }
  if (state.funding === null || state.funding === "complimentary") return null;
  return (
    <p className="AiFundingNote muted small">
      {state.funding === "free" ? texts.free(state.free_remaining) : texts[state.funding]}
    </p>
  );
}
