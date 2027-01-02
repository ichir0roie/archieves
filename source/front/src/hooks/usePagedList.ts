import { useEffect, useRef, useState } from "react";
import { toErrorDetails, type ErrorDetails, type PageQuery } from "@/lib/api";

/** 一度に読む件数 */
const PAGE_SIZE = 50;

interface PagedListState<T> {
  items: Array<T> | null;
  error: ErrorDetails | null;
  /** まだ続きがある */
  hasMore: boolean;
}

interface PagedList<T extends { id: number | string }> extends PagedListState<T> {
  loading: boolean;
  loadMore: () => void;
  /** 一件を、書き換えた応答で差し替える */
  replace: (item: T) => void;
  /** 一件を一覧から外す(戻した・消したもの) */
  remove: (id: T["id"]) => void;
}

interface Options {
  /** 変わると、読み終えた件数の分を先頭から読み直す */
  reloadKey?: number;
}

/**
 * 件数の多くなる一覧を、先頭から少しずつ読む。続きは loadMore(components/LoadMoreButton.tsx)で読む。
 * 読んでいる間に先頭に増えた行で同じ行がもう一度届くことがあるので、id で重なりを除く。
 */
export function usePagedList<T extends { id: number | string }>(
  loadPage: (page: PageQuery) => Promise<Array<T>>,
  { reloadKey = 0 }: Options = {},
): PagedList<T> {
  const [state, setState] = useState<PagedListState<T>>({
    items: null,
    error: null,
    hasMore: false,
  });
  const [loading, setLoading] = useState(true);
  const load = useRef(loadPage);
  load.current = loadPage;
  // 読み直しより前に始めた読み込みの応答を捨てるための番号
  const generation = useRef(0);
  const loadedCount = useRef(0);
  // 差し替えた行は、API の並びで後ろへ動くことがある(対応済みにしたエラー)。その分だけ手前から読み、読み飛ばしを防ぐ
  const replacedIds = useRef(new Set<T["id"]>());
  loadedCount.current = state.items?.length ?? 0;

  async function read(page: PageQuery, isReload: boolean) {
    const current = ++generation.current;
    setLoading(true);
    try {
      const rows = await load.current(page);
      if (current !== generation.current) return;
      if (isReload) replacedIds.current.clear();
      setState((previous) => {
        const kept = isReload ? [] : (previous.items ?? []);
        const seen = new Set(kept.map((item) => item.id));
        return {
          items: [...kept, ...rows.filter((row) => !seen.has(row.id))],
          error: null,
          hasMore: rows.length === page.limit,
        };
      });
      setLoading(false);
    } catch (e) {
      if (current !== generation.current) return;
      setState((previous) => ({ ...previous, error: toErrorDetails(e) }));
      setLoading(false);
    }
  }

  useEffect(() => {
    void read({ skip: 0, limit: Math.max(PAGE_SIZE, loadedCount.current) }, true);
    return () => {
      generation.current += 1;
    };
    // read は毎回作り直す関数。読み直すのは reloadKey が変わったときだけ
  }, [reloadKey]);

  function loadMore() {
    if (loading) return;
    const skip = Math.max(loadedCount.current - replacedIds.current.size, 0);
    void read({ skip, limit: PAGE_SIZE }, false);
  }

  function replace(item: T) {
    replacedIds.current.add(item.id);
    setState((previous) => ({
      ...previous,
      items: previous.items?.map((row) => (row.id === item.id ? item : row)) ?? null,
    }));
  }

  function remove(id: T["id"]) {
    setState((previous) => ({
      ...previous,
      items: previous.items?.filter((row) => row.id !== id) ?? null,
    }));
  }

  return {
    ...state,
    loading,
    loadMore,
    replace,
    remove,
  };
}
