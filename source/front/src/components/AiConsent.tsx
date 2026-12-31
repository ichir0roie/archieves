"use client";

import { useEffect, useRef, useState } from "react";
import AiPlan from "@/components/AiPlan";
import ApiErrorAlert from "@/components/ApiErrorAlert";
import ExternalLink from "@/components/ExternalLink";
import { useLoad } from "@/hooks/useLoad";
import {
  cancelAiSubscription,
  getAiSetting,
  saveAiConsent,
  saveAiSubscription,
  toErrorDetails,
  type AiSettingRead,
  type ErrorDetails,
} from "@/lib/api";
import { legalLinks } from "@/lib/legalLinks";
import { useLocale, useT } from "@/lib/text";

/**
 * 設定画面の、記録を Anthropic に送って AI に書かせることに同意する・取り消す枠と、無料枠の残り・サブスク。
 */
export default function AiConsent() {
  const T = useT();
  const privacyPolicyUrl = legalLinks(useLocale()).privacyPolicy;
  const loaded = useLoad(getAiSetting, []);
  const [saved, setSaved] = useState<AiSettingRead | null>(null);
  const [saving, setSaving] = useState(false);
  const [error, setError] = useState<ErrorDetails | null>(null);
  const setting = saved ?? loaded.data;

  async function save(consented: boolean) {
    setSaving(true);
    setError(null);
    try {
      setSaved(await saveAiConsent(consented));
    } catch (e) {
      setError(toErrorDetails(e));
    }
    setSaving(false);
  }

  // 今日のメニューから /settings#ai で来たとき、この枠は読み込みのあとに出るので、ブラウザは飛べない
  const section = useRef<HTMLElement>(null);
  const loadedSetting = loaded.data !== null;
  useEffect(() => {
    if (loadedSetting && window.location.hash === "#ai") section.current?.scrollIntoView();
  }, [loadedSetting]);

  if (setting === null) return null;
  // 同意していない人には、まだ売らない。申し込んだあとで同意を取り消した人は、解約できるように出す
  const showsPlan = setting.consented || setting.billing.plan !== null;

  return (
    <>
      <section
        ref={section}
        id="ai"
        className="AiConsent panel stack"
      >
        <h2>{T.settings.ai.title}</h2>
        <p className="muted small">{T.settings.ai.description}</p>
        <p className="small">{T.settings.ai.sent}</p>
        <ExternalLink href={privacyPolicyUrl}>{T.legal.privacyPolicy}</ExternalLink>
        {setting.complimentary ? (
          <p className="AiAllowance small">{T.settings.ai.complimentary}</p>
        ) : (
          <p className="AiAllowance small">
            {T.settings.ai.free(setting.free_limit, setting.free_remaining)}
            {setting.organization_subscribes && ` ${T.settings.ai.organizationPays}`}
          </p>
        )}
        {setting.consented && <p className="small">{T.settings.ai.consented}</p>}
        {error && <ApiErrorAlert error={error} />}
        <button
          type="button"
          className={setting.consented ? "block" : "primary block"}
          disabled={saving}
          onClick={() => save(!setting.consented)}
        >
          {setting.consented ? T.settings.ai.withdraw : T.settings.ai.consent}
        </button>
      </section>
      {showsPlan && (
        <AiPlan
          billing={setting.billing}
          payer="user"
          onSave={async (limit) => setSaved(await saveAiSubscription(limit))}
          onCancel={async () => setSaved(await cancelAiSubscription())}
        />
      )}
    </>
  );
}
