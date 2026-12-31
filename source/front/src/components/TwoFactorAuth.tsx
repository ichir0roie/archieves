"use client";

import {
  fetchMFAPreference,
  setUpTOTP,
  updateMFAPreference,
  verifyTOTPSetup,
} from "aws-amplify/auth";
import QRCode from "qrcode";
import { useState } from "react";
import ApiErrorAlert from "@/components/ApiErrorAlert";
import Field from "@/components/Field";
import Modal from "@/components/Modal";
import { useLoad } from "@/hooks/useLoad";
import { toErrorDetails, type ErrorDetails } from "@/lib/api";
import { getCurrentUser } from "@/lib/auth/currentUser";
import { useT } from "@/lib/text";

// QR の画像の一辺(px)
const QR_SIZE_PX = 220;
// 打ったコードが違うときに Cognito が返すもの
const WRONG_CODE_ERRORS = ["EnableSoftwareTokenMFAException", "CodeMismatchException"];

interface Setup {
  /** 認証アプリが読む otpauth:// の URI */
  uri: string;
  secret: string;
  qr: string;
}

async function isTotpEnabled(): Promise<boolean> {
  const { enabled } = await fetchMFAPreference();
  return enabled?.includes("TOTP") ?? false;
}

async function startSetup(appName: string): Promise<Setup> {
  const [totp, { email }] = await Promise.all([setUpTOTP(), getCurrentUser()]);
  const uri = totp.getSetupUri(appName, email).toString();
  return {
    uri,
    secret: totp.sharedSecret,
    qr: await QRCode.toDataURL(uri, { width: QR_SIZE_PX, margin: 1 }),
  };
}

/** 設定画面の、認証アプリの二段階認証を設定する・無効にする枠。サインインで求めるのは Authenticator がする */
export default function TwoFactorAuth() {
  const T = useT();
  const loaded = useLoad(isTotpEnabled, []);
  const [changed, setChanged] = useState<boolean | null>(null);
  const [setup, setSetup] = useState<Setup | null>(null);
  const [code, setCode] = useState("");
  const [wrongCode, setWrongCode] = useState(false);
  const [disabling, setDisabling] = useState(false);
  const [busy, setBusy] = useState(false);
  const [actionError, setActionError] = useState<ErrorDetails | null>(null);
  const enabled = changed ?? loaded.data;
  const error = actionError ?? loaded.error;

  async function run(action: () => Promise<void>) {
    setBusy(true);
    setActionError(null);
    setWrongCode(false);
    try {
      await action();
    } catch (e) {
      if (e instanceof Error && WRONG_CODE_ERRORS.includes(e.name)) setWrongCode(true);
      else setActionError(toErrorDetails(e));
    }
    setBusy(false);
  }

  const verify = () =>
    run(async () => {
      await verifyTOTPSetup({ code });
      await updateMFAPreference({ totp: "PREFERRED" });
      setChanged(true);
      setSetup(null);
      setCode("");
    });

  const disable = () =>
    run(async () => {
      await updateMFAPreference({ totp: "DISABLED" });
      setChanged(false);
    }).finally(() => setDisabling(false));

  return (
    <section className="TwoFactorAuth panel stack">
      <h2>{T.settings.twoFactor.title}</h2>
      <p className="muted small">{T.settings.twoFactor.description}</p>
      {error && <ApiErrorAlert error={error} />}
      {enabled === null && !error && <p className="muted small">{T.loading}</p>}

      {enabled === true && (
        <>
          <p>{T.settings.twoFactor.enabled}</p>
          <p className="muted small">{T.settings.twoFactor.lostNote}</p>
          <button
            type="button"
            className="block"
            disabled={busy}
            onClick={() => setDisabling(true)}
          >
            {T.settings.twoFactor.disable}
          </button>
        </>
      )}

      {enabled === false && setup === null && (
        <button
          type="button"
          className="block"
          disabled={busy}
          onClick={() => run(async () => setSetup(await startSetup(T.appName)))}
        >
          {T.settings.twoFactor.setUp}
        </button>
      )}

      {enabled === false && setup !== null && (
        <form
          className="stack"
          onSubmit={(event) => {
            event.preventDefault();
            void verify();
          }}
        >
          <p className="small">{T.settings.twoFactor.scan}</p>
          {/* data: の画像なので next/image は通さない */}
          {/* eslint-disable-next-line @next/next/no-img-element */}
          <img
            className="TwoFactorQr"
            src={setup.qr}
            alt={T.settings.twoFactor.qrAlt}
            width={QR_SIZE_PX}
            height={QR_SIZE_PX}
          />
          <a href={setup.uri}>{T.settings.twoFactor.openApp}</a>
          <div className="stack tight">
            <span className="muted small">{T.settings.twoFactor.secret}</span>
            <code className="TwoFactorSecret">{setup.secret}</code>
          </div>
          <Field
            label={T.settings.twoFactor.code}
            error={wrongCode ? T.settings.twoFactor.wrongCode : null}
          >
            {(id) => (
              <input
                id={id}
                type="text"
                inputMode="numeric"
                autoComplete="one-time-code"
                pattern="[0-9]{6}"
                maxLength={6}
                required
                value={code}
                onChange={(event) => setCode(event.target.value)}
              />
            )}
          </Field>
          <p className="muted small">{T.settings.twoFactor.lostNote}</p>
          <button
            type="submit"
            className="primary block"
            disabled={busy || code.length !== 6}
          >
            {T.settings.twoFactor.verify}
          </button>
        </form>
      )}

      {disabling && (
        <Modal
          title={T.settings.twoFactor.disableTitle}
          onClose={() => setDisabling(false)}
          actions={
            <>
              <button
                type="button"
                disabled={busy}
                onClick={() => setDisabling(false)}
              >
                {T.cancel}
              </button>
              <button
                type="button"
                className="danger"
                disabled={busy}
                onClick={disable}
              >
                {T.settings.twoFactor.disable}
              </button>
            </>
          }
        >
          <p>{T.settings.twoFactor.disableConfirm}</p>
        </Modal>
      )}
    </section>
  );
}
