"use client";

import { useState } from "react";
import AiPlan from "@/components/AiPlan";
import ApiErrorAlert from "@/components/ApiErrorAlert";
import { useLoad } from "@/hooks/useLoad";
import {
  cancelOrganizationAiSubscription,
  getOrganizationAiBilling,
  saveOrganizationAiSubscription,
  type AiBillingRead,
} from "@/lib/api";

type Props = { organizationId: number };

/** 組織が払う AI の利用のサブスク。組織を管理する人と管理者にだけ出る(ほかの人には何も出さない) */
export default function OrganizationAiPlan({ organizationId }: Props) {
  const loaded = useLoad(() => getOrganizationAiBilling(organizationId), [organizationId]);
  // 変えたあとは、読み直さずに応答で差し替える
  const [changed, setChanged] = useState<AiBillingRead | null>(null);
  const billing = changed ?? loaded.data;

  if (loaded.error) return <ApiErrorAlert error={loaded.error} />;
  if (billing === null) return null;
  return (
    <AiPlan
      billing={billing}
      payer="organization"
      onSave={async (limit) => setChanged(await saveOrganizationAiSubscription(organizationId, limit))}
      onCancel={async () => setChanged(await cancelOrganizationAiSubscription(organizationId))}
    />
  );
}
