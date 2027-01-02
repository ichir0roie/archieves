import { terms as t } from "./terms";

/** 今日のメニュー(app/today-menu/page.tsx)と、ホームのボタン。 */
export const todayMenu = {
  title: "今日のメニュー",
  lead: `押すと、直近の${t.record}と${t.diary}から AI が書きます`,
  writing: "AI が今日のメニューを書いています。1〜3 分ほどで出ます。この画面を離れても続きます",
  rewriting: "AI が書き直しています。1〜3 分ほどで変わります",
  failed: "AI が今日のメニューを書けませんでした",
  write: "AI に書いてもらう",
  rewrite: "書き直してもらう",
  author: (author: string, date: string) => `${author} · ${date}`,
  needsConsent: `AI に書いてもらうには、${t.record}と${t.diary}を Anthropic に送ることへの同意が要ります。`,
  openConsent: `${t.settings}で確かめる`,
  empty: "今日のメニューはまだありません。",
  emptyLead: `直近の${t.record}と${t.diary}から、今日の目標・気をつけること・練習の流れを AI がまとめます。`,
  howToTitle: "自分の AI に書いてもらう",
  howTo: `${t.settings}の「AI のトークン」でつないだ Claude・ChatGPT などの AI に「今日のメニューを書いて」と頼むと、直近の${t.record}と${t.diary}をもとに書いて、ここに出します。`,
  openSettings: `${t.settings}を開く`,
};
