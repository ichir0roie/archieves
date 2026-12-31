import { terms as t } from "./terms";

/** 運営の収支とおひねり(app/finances/page.tsx) */
export const finances = {
  title: "運営の収支",
  link: "運営の収支を見る",
  description: "このサービスに入ったお金と、かかったお金です。単位は US ドルで、月が終わったあとに公開します。",
  empty: "公開した月はまだありません",
  items: {
    subscription_usd: "サブスク",
    tip_usd: "おひねり",
    ai_usd: "AI(Anthropic)",
    aws_usd: "サーバー(AWS)",
    fee_usd: "決済の手数料",
    maintenance_usd: "運用保守",
  },
  left: "残った額",
  short: "足りなかった額",
  tip: {
    title: "おひねり",
    description: "気が向いたらどうぞ。サーバー・AI・運用保守に使います。払っても払わなくても、使える機能は変わりません。",
    confirm: (amount: string) => `今月の請求に、おひねり ${amount} を足します。`,
    add: "おひねりを足す",
    thisMonth: (amount: string) => `今月のおひねり ${amount}。ありがとうございます。`,
  },
  form: {
    title: "月の費用を入れる",
    description: `終わった月の費用を入れると、その月の収支をみんなに公開します。公開した月を選ぶと直せます。サブスク・おひねり・AI の額は${t.record}から数えます。`,
    month: "月",
    usd: (item: string) => `${item}(ドル)`,
    save: "保存して公開する",
  },
};
