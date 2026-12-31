"use client";

import Link from "next/link";
import { useState } from "react";
import ApiErrorAlert from "@/components/ApiErrorAlert";
import Modal from "@/components/Modal";
import { toErrorDetails, type AiBillingRead, type ErrorDetails } from "@/lib/api";
import { FINANCES_PATH } from "@/lib/destinations";
import { formatMonth } from "@/lib/formatMonth";
import { formatUsd } from "@/lib/formatUsd";
import { useT } from "@/lib/text";

type Props = {
  billing: AiBillingRead;
  payer: "user" | "organization";
  /** 申し込む・上限を変える・解約を取り消す */
  onSave: (maxUsd: number) => Promise<void>;
  onCancel: () => Promise<void>;
};

/** AI の利用のサブスクの枠。本人の設定と、組織を管理する人の画面で使う */
export default function AiPlan({ billing, payer, onSave, onCancel }: Props) {
  const T = useT();
  const texts = T.settings.ai.plan;
  const { plan, price, invoices, accepts_subscription: canSubscribe } = billing;
  const [open, setOpen] = useState<"save" | "cancel" | null>(null);
  // 申し込むときは、本人が選ぶまで決めない(黙って高い上限にしない)
  const [maxUsd, setMaxUsd] = useState<number | null>(null);
  const [busy, setBusy] = useState(false);
  const [error, setError] = useState<ErrorDetails | null>(null);

  if (!canSubscribe && plan === null && invoices.length === 0) return null;

  const usd = (value: number) => formatUsd(T, value);
  const lowest = usd(price.tiers[0].monthly_usd);
  const highest = usd(price.tiers[price.tiers.length - 1].monthly_usd);
  const maxTier = price.tiers.find((tier) => tier.monthly_usd === plan?.max_usd);
  const saveLabel = plan === null ? texts.subscribe : plan.is_ending ? texts.resume : T.save;

  function openSave() {
    setMaxUsd(plan?.max_usd ?? null);
    setError(null);
    setOpen("save");
  }

  function openCancel() {
    setError(null);
    setOpen("cancel");
  }

  async function run(action: () => Promise<void>) {
    setBusy(true);
    setError(null);
    try {
      await action();
      setOpen(null);
    } catch (e) {
      setError(toErrorDetails(e));
    }
    setBusy(false);
  }

  return (
    <section className="AiPlan panel stack">
      <h2>{texts.title[payer]}</h2>
      {plan === null ? (
        <p className="small">{texts.lead[payer](lowest, highest)}</p>
      ) : (
        <>
          <dl className="amounts">
            <div>
              <dt>{texts.total(formatMonth(T, plan.month))}</dt>
              <dd className="total">{usd(plan.total_usd)}</dd>
            </div>
            {payer === "organization" && (
              <div>
                <dt>{texts.users}</dt>
                <dd>{texts.userCount(plan.user_count)}</dd>
              </div>
            )}
            <div>
              <dt>{texts.uses}</dt>
              <dd>{texts.useCount(plan.uses)}</dd>
            </div>
            <div>
              <dt>{texts.limit[payer]}</dt>
              <dd>
                {usd(plan.max_usd)}
                {maxTier && ` (${texts.tier(maxTier.max_uses)})`}
              </dd>
            </div>
          </dl>
          {plan.is_ending && <p className="small">{texts.ending(formatMonth(T, plan.month))}</p>}
        </>
      )}
      {canSubscribe && (
        <button
          type="button"
          className={plan === null || plan.is_ending ? "primary block" : "block"}
          onClick={openSave}
        >
          {plan === null ? texts.open(lowest) : plan.is_ending ? texts.resume : texts.changeLimit}
        </button>
      )}
      {plan !== null && !plan.is_ending && (
        <button
          type="button"
          className="block"
          onClick={openCancel}
        >
          {texts.cancel}
        </button>
      )}

      {invoices.length > 0 && (
        <div className="stack tight">
          <h3>{texts.invoices}</h3>
          <div className="AiInvoices row-list">
            {invoices.map((invoice) => (
              <div key={invoice.month}>
                <span className="main">
                  <span>{formatMonth(T, invoice.month)}</span>
                  <span className="muted small">
                    {payer === "organization" && `${texts.userCount(invoice.user_count)} · `}
                    {texts.useCount(invoice.uses)}
                  </span>
                </span>
                <span className="side">{usd(invoice.total_usd)}</span>
              </div>
            ))}
          </div>
        </div>
      )}
      <Link href={FINANCES_PATH}>{T.finances.link}</Link>

      {open === "save" && (
        <Modal
          title={plan === null ? texts.title[payer] : texts.changeLimit}
          onClose={() => setOpen(null)}
          actions={
            <>
              <button
                type="button"
                disabled={busy}
                onClick={() => setOpen(null)}
              >
                {T.cancel}
              </button>
              <button
                type="button"
                className="primary"
                disabled={busy || maxUsd === null}
                onClick={() => maxUsd !== null && run(() => onSave(maxUsd))}
              >
                {saveLabel}
              </button>
            </>
          }
        >
          <div className="stack">
            {error && <ApiErrorAlert error={error} />}
            <p className="small">{texts.choose[payer]}</p>
            <div className="AiPlanTiers row-list">
              {price.tiers.map((tier) => (
                <button
                  key={tier.monthly_usd}
                  type="button"
                  aria-pressed={tier.monthly_usd === maxUsd}
                  onClick={() => setMaxUsd(tier.monthly_usd)}
                >
                  <span className="main">{texts.tier(tier.max_uses)}</span>
                  <span className="side">{texts.monthly(usd(tier.monthly_usd))}</span>
                </button>
              ))}
            </div>
            <ul className="AiPlanTerms small">
              {texts.terms[payer]({
                lowest,
                freeUses: price.free_uses,
                commentsPerDay: price.max_comments_per_day,
                menusPerDay: price.max_menus_per_day,
              }).map((term) => (
                <li key={term}>{term}</li>
              ))}
            </ul>
          </div>
        </Modal>
      )}

      {open === "cancel" && plan !== null && (
        <Modal
          title={texts.cancel}
          onClose={() => setOpen(null)}
          actions={
            <>
              <button
                type="button"
                disabled={busy}
                onClick={() => setOpen(null)}
              >
                {T.cancel}
              </button>
              <button
                type="button"
                className="danger"
                disabled={busy}
                onClick={() => run(onCancel)}
              >
                {texts.cancel}
              </button>
            </>
          }
        >
          {error && <ApiErrorAlert error={error} />}
          <p>{texts.cancelConfirm(formatMonth(T, plan.month))}</p>
        </Modal>
      )}
    </section>
  );
}
