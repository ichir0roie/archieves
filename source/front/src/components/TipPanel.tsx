"use client";

import { useState } from "react";
import ApiErrorAlert from "@/components/ApiErrorAlert";
import Modal from "@/components/Modal";
import { addTip, toErrorDetails, type ErrorDetails, type FinancesRead } from "@/lib/api";
import { formatUsd } from "@/lib/formatUsd";
import { useT } from "@/lib/text";

const AMOUNTS = [1, 3, 5, 10, 20];

type Props = {
  /** 本人が今月に足したおひねり(ドル) */
  myTipUsd: number;
  onAdded: (finances: FinancesRead) => void;
};

/** おひねりの枠。払っても使えるものは変わらないので、収支の画面にだけ置き、ほかの画面では誘わない */
export default function TipPanel({ myTipUsd, onAdded }: Props) {
  const T = useT();
  const texts = T.finances.tip;
  const [amount, setAmount] = useState<number | null>(null);
  const [busy, setBusy] = useState(false);
  const [error, setError] = useState<ErrorDetails | null>(null);

  async function add(amountUsd: number) {
    setBusy(true);
    setError(null);
    try {
      onAdded(await addTip(amountUsd));
      setAmount(null);
    } catch (e) {
      setError(toErrorDetails(e));
    }
    setBusy(false);
  }

  return (
    <section className="TipPanel panel stack">
      <h2>{texts.title}</h2>
      <p className="small">{texts.description}</p>
      <div className="TipAmounts">
        {AMOUNTS.map((value) => (
          <button
            key={value}
            type="button"
            onClick={() => {
              setError(null);
              setAmount(value);
            }}
          >
            {formatUsd(T, value)}
          </button>
        ))}
      </div>
      {myTipUsd > 0 && <p className="small">{texts.thisMonth(formatUsd(T, myTipUsd))}</p>}
      {amount !== null && (
        <Modal
          title={texts.title}
          onClose={() => setAmount(null)}
          actions={
            <>
              <button
                type="button"
                disabled={busy}
                onClick={() => setAmount(null)}
              >
                {T.cancel}
              </button>
              <button
                type="button"
                className="primary"
                disabled={busy}
                onClick={() => add(amount)}
              >
                {texts.add}
              </button>
            </>
          }
        >
          {error && <ApiErrorAlert error={error} />}
          <p>{texts.confirm(formatUsd(T, amount))}</p>
        </Modal>
      )}
    </section>
  );
}
