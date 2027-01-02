import type { todayMenu as ja } from "../ja/todayMenu";
import { terms as t } from "./terms";

/** Today's menu (app/today-menu/page.tsx) and its button on the home screen. */
export const todayMenu: typeof ja = {
  title: "Today's menu",
  lead: "Tap and AI writes it from your recent records and diary",
  writing: "AI is writing today's menu. It takes 1-3 minutes and continues if you leave this screen",
  failed: "AI could not write today's menu",
  write: "Ask AI to write it",
  author: (author: string, date: string) => `${author} · ${date}`,
  needsConsent: "To have AI write it, you need to agree to sending your records and diary to Anthropic.",
  openConsent: `Review in ${t.settings}`,
  empty: "There is no menu for today yet.",
  emptyLead: "AI sums up today's goals, points to watch and practice steps from your recent records and diary. One menu a day.",
  pastTitle: "Earlier menus",
  openPast: "See earlier menus",
  morePast: "Show more",
  howToTitle: "Ask your own AI to write it",
  howTo: `Connect an AI such as Claude or ChatGPT with "AI tokens" in ${t.settings} and ask it to "write today's menu". It uses your recent scores and diary, and the menu appears here.`,
  openSettings: `Open ${t.settings}`,
};
