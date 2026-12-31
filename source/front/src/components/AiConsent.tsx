"use client";

import { useEffect, useRef, useState } from "react";
import ApiErrorAlert from "@/components/ApiErrorAlert";
import ExternalLink from "@/components/ExternalLink";
import { useLoad } from "@/hooks/useLoad";
import {
  getAiSetting,
  saveAiConsent,
  toErrorDetails,
  type AiSettingRead,
  type ErrorDetails,
} from "@/lib/api";
import { legalLinks } from "@/lib/legalLinks";
import { useLocale, useT } from "@/lib/text";

/**
 * 設定画面の、記録を Anthropic に送って AI に書かせることに同意する・取り消す枠。
 * AI の利用を開けていない人には出さない。開けていたのを閉じたあとも、同意が残っていれば取り消せるように出す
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

  if (setting === null || (!setting.available && !setting.consented)) return null;

  return (
    <section
      ref={section}
      id="ai"
      className="AiConsent panel stack"
    >
      <h2>{T.settings.ai.title}</h2>
      <p className="muted small">{T.settings.ai.description}</p>
      <p className="small">{T.settings.ai.sent}</p>
      <ExternalLink href={privacyPolicyUrl}>{T.legal.privacyPolicy}</ExternalLink>
      {!setting.available && <p className="small">{T.settings.ai.unavailable}</p>}
      {setting.available && setting.consented && (
        <p className="small">{T.settings.ai.consented}</p>
      )}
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
  );
}
