"use client";

import { useT } from "@/lib/text";

type Props = {
  /** まだ続きがある。無ければ何も出さない */
  hasMore: boolean;
  loading: boolean;
  onClick: () => void;
};

/** 一覧の続きを読むボタン(hooks/usePagedList.ts) */
export default function LoadMoreButton({ hasMore, loading, onClick }: Props) {
  const T = useT();
  if (!hasMore) return null;
  return (
    <button
      type="button"
      className="LoadMoreButton block"
      onClick={onClick}
      disabled={loading}
    >
      {loading ? T.loading : T.loadMore}
    </button>
  );
}
