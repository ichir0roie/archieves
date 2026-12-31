"use client";

import { useState } from "react";
import ApiErrorAlert from "@/components/ApiErrorAlert";
import BackButton from "@/components/BackButton";
import MonthlyCostForm from "@/components/MonthlyCostForm";
import PageHeader from "@/components/PageHeader";
import TipPanel from "@/components/TipPanel";
import { useLoad } from "@/hooks/useLoad";
import { getFinances, type FinancesRead } from "@/lib/api";
import { useCachedAppUser } from "@/hooks/useCachedAppUser";
import { formatMonth } from "@/lib/formatMonth";
import { formatUsd } from "@/lib/formatUsd";
import { useT } from "@/lib/text";

const INCOMES = ["subscription_usd", "tip_usd"] as const;
const COSTS = ["ai_usd", "aws_usd", "fee_usd", "maintenance_usd"] as const;

/** 運営の収支。入った額と出た額を月ごとにみんなに見せ、おひねりもここで受ける */
export default function Page() {
  const T = useT();
  const texts = T.finances;
  const isAdmin = useCachedAppUser()?.isAdmin ?? false;
  const loaded = useLoad(getFinances, []);
  // 変えたあとは、読み直さずに応答で差し替える
  const [changed, setChanged] = useState<FinancesRead | null>(null);
  const finances = changed ?? loaded.data;
  const usd = (value: number) => formatUsd(T, value, 2);

  return (
    <div className="Finances page">
      <PageHeader title={texts.title} />
      <p className="muted small">{texts.description}</p>
      {loaded.error && <ApiErrorAlert error={loaded.error} />}
      {loaded.loading && !finances && <p className="status empty">{T.loading}</p>}
      {finances && (
        <>
          {finances.months.length === 0 && <p className="status empty">{texts.empty}</p>}
          {finances.months.map((month) => (
            <section
              key={month.month}
              className="FinanceMonth panel stack"
            >
              <h2>{formatMonth(T, month.month)}</h2>
              <dl className="amounts">
                {INCOMES.map((item) => (
                  <div key={item}>
                    <dt>{texts.items[item]}</dt>
                    <dd>{usd(month[item])}</dd>
                  </div>
                ))}
                {COSTS.map((item) => (
                  <div key={item}>
                    <dt>{texts.items[item]}</dt>
                    <dd>{usd(month[item] === 0 ? 0 : -month[item])}</dd>
                  </div>
                ))}
                <div className="balance">
                  <dt>{month.balance_usd < 0 ? texts.short : texts.left}</dt>
                  <dd className="total">{usd(month.balance_usd)}</dd>
                </div>
              </dl>
            </section>
          ))}
          {finances.accepts_tips && (
            <TipPanel
              myTipUsd={finances.my_tip_usd}
              onAdded={setChanged}
            />
          )}
          {isAdmin && (
            <MonthlyCostForm
              finances={finances}
              onSaved={setChanged}
            />
          )}
        </>
      )}
      <BackButton />
    </div>
  );
}
