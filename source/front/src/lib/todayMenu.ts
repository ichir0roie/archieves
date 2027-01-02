export type TodayMenuBlock =
  | { type: "text"; text: string }
  | { type: "list"; items: string[] };

export type TodayMenuSection = {
  /** 見出しより前に書かれた文なら null */
  heading: string | null;
  /** goal は目立たせ、flow は射つ順の番号を付ける */
  kind: "goal" | "flow" | "other";
  blocks: TodayMenuBlock[];
};

// AI への書き方の指示(source/back/app/agent/today_menu.md・records.md)の見出しと揃える
const KIND_BY_HEADING: Record<string, TodayMenuSection["kind"]> = {
  今日の目標: "goal",
  練習の流れ: "flow",
};

/**
 * 今日のメニューの本文(【見出し】と「・」の箇条書き)を、見出しごとに分ける。
 * 本人の AI は違う形でも書けるので、読み取れない行は捨てずに文として残す
 */
export function parseTodayMenu(body: string): TodayMenuSection[] {
  const sections: TodayMenuSection[] = [];
  let current: TodayMenuSection = { heading: null, kind: "other", blocks: [] };

  for (const rawLine of body.split(/\r?\n/)) {
    const line = rawLine.trim();
    if (line === "") continue;

    const heading = /^【(.+)】$/.exec(line)?.[1];
    if (heading !== undefined) {
      if (current.heading !== null || current.blocks.length > 0) sections.push(current);
      current = { heading, kind: KIND_BY_HEADING[heading] ?? "other", blocks: [] };
      continue;
    }

    const last = current.blocks.at(-1);
    if (line.startsWith("・")) {
      const item = line.slice(1).trim();
      if (last?.type === "list") last.items.push(item);
      else current.blocks.push({ type: "list", items: [item] });
    } else if (last?.type === "text") {
      last.text += `\n${line}`;
    } else {
      current.blocks.push({ type: "text", text: line });
    }
  }
  sections.push(current);
  return sections;
}

/** 練習の流れの一項目を、距離と本数(最初の文)と、その補足に分ける */
export function splitFlowStep(item: string): { lead: string; detail: string } {
  const end = item.indexOf("。");
  if (end === -1) return { lead: item, detail: "" };
  return { lead: item.slice(0, end), detail: item.slice(end + 1).trim() };
}

/** 今日のメニューの日付(API は日本時間で決める)。YYYY-MM-DD */
export function todayInJapan(): string {
  // sv-SE の日付は YYYY-MM-DD の形になる
  return new Intl.DateTimeFormat("sv-SE", { timeZone: "Asia/Tokyo" }).format(new Date());
}
