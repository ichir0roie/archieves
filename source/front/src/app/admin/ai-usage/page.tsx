"use client";

import { useState } from "react";
import ApiErrorAlert from "@/components/ApiErrorAlert";
import BackButton from "@/components/BackButton";
import PageHeader from "@/components/PageHeader";
import { useLoad } from "@/hooks/useLoad";
import { getAiUsage } from "@/lib/api";
import { formatMonth } from "@/lib/formatMonth";
import { formatUsd } from "@/lib/formatUsd";
import { useT } from "@/lib/text";

/** 管理者が見る、Claude API の費用。月を押すと、その月の利用者ごとの内訳に変わる */
export default function Page() {
  const T = useT();
  const texts = T.support.adminAiUsage;
  const [month, setMonth] = useState<string | undefined>(undefined);
  const { data: report, loading, error } = useLoad(() => getAiUsage(month), [month]);
  const total = report?.months.find((row) => row.month === report.month) ?? null;
  const number = new Intl.NumberFormat(T.intlLocale);

  return (
    <div className="AdminAiUsage page">
      <PageHeader title={texts.title} />
      <p className="muted small">{texts.description}</p>
      {error && <ApiErrorAlert error={error} />}
      {loading && !report && <p className="status empty">{T.loading}</p>}
      {report && (
        <>
          <section className="AiUsageTotal panel stack tight">
            <h2>{formatMonth(T, report.month)}</h2>
            {total ? (
              <>
                <span className="cost">{formatUsd(T, total.cost_usd)}</span>
                <span className="muted small">
                  {texts.calls(total.calls, total.failed_calls)}
                  {" · "}
                  {texts.tokens(
                    number.format(total.input_tokens),
                    number.format(total.output_tokens),
                  )}
                </span>
                {total.unpriced_calls > 0 && (
                  <span className="small">{texts.unpriced(total.unpriced_calls)}</span>
                )}
              </>
            ) : (
              <p className="muted">{texts.empty}</p>
            )}
          </section>

          {report.users.length > 0 && (
            <section className="stack tight">
              <h2>{texts.byUser}</h2>
              <div className="AiUsageUsers row-list">
                {report.users.map((user) => (
                  <div key={user.user_id ?? "deleted"}>
                    <span className="main">
                      <span>
                        {user.user_id === null
                          ? texts.deletedUser
                          : `${user.user_name} ${texts.userId(user.user_id)}`}
                      </span>
                      <span className="muted small">
                        {texts.kinds(user.game_comments, user.today_menus)}
                      </span>
                    </span>
                    <span className="side">{formatUsd(T, user.cost_usd)}</span>
                  </div>
                ))}
              </div>
            </section>
          )}

          {report.invoices.length > 0 && (
            <section className="stack tight">
              <h2>{texts.invoices}</h2>
              <div className="AiUsageInvoices row-list">
                {report.invoices.map((invoice, index) => (
                  <div key={index}>
                    <span className="main">
                      <span>
                        {invoice.organization_name ?? invoice.user_name ?? texts.deletedUser}
                      </span>
                      <span className="muted small">
                        {texts.invoiceParts(invoice.user_count, invoice.uses)}
                      </span>
                    </span>
                    <span className="side">{formatUsd(T, invoice.total_usd)}</span>
                  </div>
                ))}
              </div>
            </section>
          )}

          <section className="stack tight">
            <h2>{texts.byMonth}</h2>
            {report.months.length === 0 ? (
              <p className="status empty">{texts.noMonths}</p>
            ) : (
              <div className="AiUsageMonths row-list">
                {report.months.map((row) => (
                  <button
                    key={row.month}
                    type="button"
                    aria-pressed={row.month === report.month}
                    onClick={() => setMonth(row.month)}
                  >
                    <span className="main">
                      <span>{formatMonth(T, row.month)}</span>
                      <span className="muted small">
                        {texts.calls(row.calls, row.failed_calls)}
                      </span>
                    </span>
                    <span className="side">{formatUsd(T, row.cost_usd)}</span>
                  </button>
                ))}
              </div>
            )}
          </section>
        </>
      )}
      <BackButton />
    </div>
  );
}
