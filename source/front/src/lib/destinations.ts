import type { Texts } from "@/lib/text";

/** 点数の入力の画面。設定・スコアの画面から入り、ホームの「続ける」から戻る */
export const SCORE_CARD_PATH = "/game/score-card";

export interface Destination {
  href: string;
  /** T.nav のキー */
  label: keyof Texts["nav"];
  /** 管理者にだけ出す */
  adminOnly?: boolean;
}

/**
 * 試合: 一覧(MATCH_LIST_PATH。コード・QR で探す入口もここ)、作る画面(MATCH_NEW_PATH。試合はここでだけ作る)、
 * 一つの試合の画面(MATCH_PATH。?id=<試合の id>。概要・参加・QR・結果)
 */
export const MATCH_LIST_PATH = "/match/list";
export const MATCH_NEW_PATH = "/match/new";
export const MATCH_PATH = "/match";

/** 運営の収支。ほかの人は設定の画面から開き、メニューには管理者(毎月の費用を入れる)にだけ出す */
export const FINANCES_PATH = "/finances";

/** 練習の目標の画面。メニューのほか、ホームの今週の目標からも開く */
export const GOAL_PATH = "/goal";

/** 今日のメニュー。ホームでは行き先の一覧に入れず、その上で書かせて中身も出す(components/HomeTodayMenu.tsx) */
export const TODAY_MENU: Destination = { href: "/today-menu", label: "todayMenu" };

/** ホームでは大きなボタンにし、ほかの行き先と分けて出す */
export const START_GAME: Destination = { href: "/game/setup", label: "startGame" };

/** メニュー(Nav)とホームのボタンに並べる行き先。この順に並べる */
export const DESTINATIONS: ReadonlyArray<Destination> = [
  START_GAME,
  TODAY_MENU,
  { href: MATCH_LIST_PATH, label: "match" },
  { href: "/score-log", label: "scoreLog" },
  { href: "/analysis", label: "analysis" },
  { href: GOAL_PATH, label: "goal" },
  { href: "/diary", label: "diary" },
  { href: "/profile/me", label: "profile" },
  { href: "/ranking", label: "ranking" },
  { href: "/announcements", label: "announcements" },
  { href: "/guide", label: "guide" },
  { href: "/feedback", label: "feedback" },
  { href: "/settings", label: "settings" },
  { href: "/admin/feedbacks", label: "adminFeedback", adminOnly: true },
  { href: "/admin/error-reports", label: "adminErrorReports", adminOnly: true },
  { href: "/admin/organizations", label: "adminOrganizations", adminOnly: true },
  { href: "/admin/ai-usage", label: "adminAiUsage", adminOnly: true },
  { href: FINANCES_PATH, label: "adminFinances", adminOnly: true },
];

/** ログインしていない人のメニューに並べる行き先(lib/auth/openPaths.ts の、ログインなしで開ける画面) */
export const SIGNED_OUT_DESTINATIONS: ReadonlyArray<Destination> = DESTINATIONS.filter((destination) =>
  ["/ranking", "/guide"].includes(destination.href),
);

/** isAdmin でない人には adminOnly の行き先を除く */
export function destinationsFor(isAdmin: boolean): Array<Destination> {
  return DESTINATIONS.filter((destination) => isAdmin || !destination.adminOnly);
}
