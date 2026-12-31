"use client";

import { useState } from "react";
import ApiErrorAlert from "@/components/ApiErrorAlert";
import Modal from "@/components/Modal";
import { useLoad } from "@/hooks/useLoad";
import {
  approveOrganizationRequest,
  getOrganizationMembers,
  rejectOrganizationRequest,
  removeOrganizationMember,
  setOrganizationManager,
  toErrorDetails,
  type ErrorDetails,
  type OrganizationMembersRead,
} from "@/lib/api";
import { formatDateTime } from "@/lib/formatDateTime";
import { useT } from "@/lib/text";

type Props = { organizationId: number };

/** 組織に入る人を決める枠。組織を管理する人と管理者にだけ出る(ほかの人には何も出さない) */
export default function OrganizationMembers({ organizationId }: Props) {
  const T = useT();
  const texts = T.profile.organization;
  const loaded = useLoad(() => getOrganizationMembers(organizationId), [organizationId]);
  // 変えたあとは、読み直さずに応答で差し替える
  const [changed, setChanged] = useState<OrganizationMembersRead | null>(null);
  const [removing, setRemoving] = useState<{ userId: number; name: string } | null>(null);
  const [busy, setBusy] = useState(false);
  const [error, setError] = useState<ErrorDetails | null>(null);
  const data = changed ?? loaded.data;

  async function run(action: () => Promise<OrganizationMembersRead>) {
    setBusy(true);
    setError(null);
    try {
      setChanged(await action());
    } catch (e) {
      setError(toErrorDetails(e));
    }
    setRemoving(null);
    setBusy(false);
  }

  function nameOf(person: { user_name: string; user_nickname: string | null }): string {
    return person.user_nickname
      ? `${person.user_name} ${T.profile.view.nickname(person.user_nickname)}`
      : person.user_name;
  }

  if (loaded.error) return <ApiErrorAlert error={loaded.error} />;
  if (data === null) return null;

  return (
    <div className="OrganizationMembers stack">
      {error && <ApiErrorAlert error={error} />}
      <section className="OrganizationRequests stack tight">
        <h2>{texts.requests}</h2>
        <p className="muted small">{texts.membersNote}</p>
        {data.requests.length === 0 ? (
          <p className="status empty">{texts.noRequests}</p>
        ) : (
          <div className="row-list">
            {data.requests.map((request) => (
              <div key={request.id}>
                <span className="main">
                  <span>{nameOf(request)}</span>
                  <span className="muted small">
                    {texts.requestedAt(formatDateTime(request.created_at))}
                  </span>
                </span>
                <button
                  type="button"
                  disabled={busy}
                  onClick={() => run(() => rejectOrganizationRequest(organizationId, request.id))}
                >
                  {texts.reject}
                </button>
                <button
                  type="button"
                  className="primary"
                  disabled={busy}
                  onClick={() => run(() => approveOrganizationRequest(organizationId, request.id))}
                >
                  {texts.approve}
                </button>
              </div>
            ))}
          </div>
        )}
      </section>

      <section className="stack tight">
        <h2>{texts.members(data.members.length)}</h2>
        {data.members.length === 0 ? (
          <p className="status empty">{texts.noMembers}</p>
        ) : (
          <div className="row-list">
            {data.members.map((member) => (
              <div key={member.user_id}>
                <span className="main">
                  <span>{nameOf(member)}</span>
                  {member.is_manager && <span className="muted small">{texts.manager}</span>}
                </span>
                <button
                  type="button"
                  disabled={busy}
                  onClick={() =>
                    run(() =>
                      setOrganizationManager(organizationId, member.user_id, !member.is_manager),
                    )
                  }
                >
                  {member.is_manager ? texts.unmakeManager : texts.makeManager}
                </button>
                <button
                  type="button"
                  disabled={busy}
                  onClick={() => setRemoving({ userId: member.user_id, name: member.user_name })}
                >
                  {texts.remove}
                </button>
              </div>
            ))}
          </div>
        )}
      </section>

      {removing && (
        <Modal
          title={texts.removeTitle}
          onClose={() => setRemoving(null)}
          actions={
            <>
              <button
                type="button"
                disabled={busy}
                onClick={() => setRemoving(null)}
              >
                {T.cancel}
              </button>
              <button
                type="button"
                className="danger"
                disabled={busy}
                onClick={() => run(() => removeOrganizationMember(organizationId, removing.userId))}
              >
                {texts.remove}
              </button>
            </>
          }
        >
          <p>{texts.removeConfirm(removing.name)}</p>
        </Modal>
      )}
    </div>
  );
}
