"use client";

import { useState, type FormEvent } from "react";
import ApiErrorAlert from "@/components/ApiErrorAlert";
import Field from "@/components/Field";
import { saveMonthlyCost, toErrorDetails, type ErrorDetails, type FinancesRead } from "@/lib/api";
import { useT } from "@/lib/text";

type Props = {
  finances: FinancesRead;
  onSaved: (finances: FinancesRead) => void;
};

const COSTS = ["aws_usd", "fee_usd", "maintenance_usd"] as const;
type Costs = Record<(typeof COSTS)[number], string>;

const NO_COSTS: Costs = { aws_usd: "", fee_usd: "", maintenance_usd: "" };

/** 管理者が、終わった月の費用を入れて収支を公開する欄。公開した月を選ぶと、入れた額を直せる */
export default function MonthlyCostForm({ finances, onSaved }: Props) {
  const T = useT();
  const texts = T.finances;
  const [month, setMonth] = useState("");
  const [costs, setCosts] = useState(NO_COSTS);
  const [saving, setSaving] = useState(false);
  const [error, setError] = useState<ErrorDetails | null>(null);

  function chooseMonth(next: string) {
    const saved = finances.months.find((row) => row.month === next);
    setMonth(next);
    if (saved) {
      setCosts({
        aws_usd: String(saved.aws_usd),
        fee_usd: String(saved.fee_usd),
        maintenance_usd: String(saved.maintenance_usd),
      });
    }
  }

  async function save(e: FormEvent) {
    e.preventDefault();
    setSaving(true);
    setError(null);
    try {
      onSaved(await saveMonthlyCost(month, costs));
      setMonth("");
      setCosts(NO_COSTS);
    } catch (reason) {
      setError(toErrorDetails(reason));
    }
    setSaving(false);
  }

  return (
    <form
      className="MonthlyCostForm panel stack"
      onSubmit={save}
    >
      <h2>{texts.form.title}</h2>
      <p className="muted small">{texts.form.description}</p>
      {error && <ApiErrorAlert error={error} />}
      <Field label={texts.form.month}>
        {(id) => (
          <input
            id={id}
            type="month"
            required
            value={month}
            onChange={(e) => chooseMonth(e.target.value)}
          />
        )}
      </Field>
      {COSTS.map((cost) => (
        <Field
          key={cost}
          label={texts.form.usd(texts.items[cost])}
        >
          {(id) => (
            <input
              id={id}
              type="number"
              min="0"
              step="0.01"
              required
              value={costs[cost]}
              onChange={(e) => setCosts({ ...costs, [cost]: e.target.value })}
            />
          )}
        </Field>
      ))}
      <button
        type="submit"
        className="primary block"
        disabled={saving}
      >
        {texts.form.save}
      </button>
    </form>
  );
}
