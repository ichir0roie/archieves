import type { Texts } from "./text";

/** ドルの額。料金は 1 ドル単位なので小数を省き、AI の一回分のような細かい額はセントの下まで出す(digits で変えられる) */
export function formatUsd(T: Texts, usd: number, digits = 3): string {
  return new Intl.NumberFormat(T.intlLocale, {
    style: "currency",
    currency: "USD",
    currencyDisplay: "narrowSymbol",
    minimumFractionDigits: Number.isInteger(usd) ? 0 : 2,
    maximumFractionDigits: digits,
  }).format(usd);
}
