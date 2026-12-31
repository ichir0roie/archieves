import type { Texts } from "./text";

/** month は API の月(YYYY-MM) */
export function formatMonth(T: Texts, month: string): string {
  return new Intl.DateTimeFormat(T.intlLocale, {
    year: "numeric",
    month: "long",
    timeZone: "UTC",
  }).format(new Date(`${month}-01`));
}
