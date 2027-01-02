import { useEffect, useState, type RefCallback } from "react";

/**
 * 要素の幅(px)。グラフを実際の幅で描き、スマホで軸の文字が縮んで読めなくならないようにする。
 * 測るまでは fallback を返す
 */
export function useElementWidth<E extends HTMLElement>(fallback: number): [RefCallback<E>, number] {
  // 要素があとから描かれることもある(データを読み終えたあとなど)ので、ref でなく state で受ける
  const [element, setElement] = useState<E | null>(null);
  const [width, setWidth] = useState(fallback);

  useEffect(() => {
    if (element === null) return;
    const observer = new ResizeObserver(([entry]) => {
      if (entry.contentRect.width > 0) setWidth(entry.contentRect.width);
    });
    observer.observe(element);
    return () => observer.disconnect();
  }, [element]);

  return [setElement, width];
}
