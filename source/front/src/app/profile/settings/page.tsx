"use client";

import { useEffect, useState } from "react";
import Link from "next/link";
import { useRouter } from "next/navigation";
import ApiErrorAlert from "@/components/ApiErrorAlert";
import Combobox from "@/components/Combobox";
import Field from "@/components/Field";
import BackButton from "@/components/BackButton";
import PageHeader from "@/components/PageHeader";
import VisibilityFields from "@/components/VisibilityFields";
import {
  MeRead,
  MyOrganizationRead,
  OrganizationSummary,
  Visibility,
  chooseMyOrganization,
  getMyOrganization,
  searchOrganizations,
  toErrorDetails,
  updateMyUser,
  type ErrorDetails,
} from "@/lib/api";
import {
  getCurrentAppUser,
  refreshCurrentAppUser,
  updateCachedAppUser,
} from "@/lib/auth/currentUser";
import { useT } from "@/lib/text";

// API の app/schemas/organization.py の MAX_ORGANIZATION_NAME_LENGTH
const MAX_ORGANIZATION_NAME_LENGTH = 100;

/** 所属の欄に出す名前。申請中ならその組織、無ければ今の所属 */
function chosenOrganizationName(mine: MyOrganizationRead | null): string {
  return mine?.requested_organization?.name ?? mine?.organization?.name ?? "";
}

export default function Page() {
  const T = useT();
  const router = useRouter();
  const [userId, setUserId] = useState<number | null>(null);
  const [name, setName] = useState("");
  const [nickname, setNickname] = useState("");
  const [organizationInputValue, setOrganizationInputValue] = useState("");
  const [myOrganization, setMyOrganization] = useState<MyOrganizationRead | null>(null);
  const [organizationOptions, setOrganizationOptions] = useState<OrganizationSummary[]>([]);
  const [profileVisibility, setProfileVisibility] = useState<Visibility>("private");
  const [rankingVisibility, setRankingVisibility] = useState<Visibility>("private");
  const [scoreVisibility, setScoreVisibility] = useState<Visibility>("private");
  const [diaryVisibility, setDiaryVisibility] = useState<Visibility>("private");

  const [loading, setLoading] = useState(true);
  const [saving, setSaving] = useState(false);
  const [error, setError] = useState<ErrorDetails | null>(null);

  function applyUser(user: MeRead) {
    setName(user.name);
    setNickname(user.nickname ?? "");
    setProfileVisibility(user.profile_visibility);
    setRankingVisibility(user.ranking_visibility);
    setScoreVisibility(user.score_visibility);
    setDiaryVisibility(user.diary_visibility);
  }

  useEffect(() => {
    let cancelled = false;

    async function load() {
      setLoading(true);
      setError(null);
      try {
        // 登録(行が無ければ作る)を兼ねる。キャッシュの名前・管理者のフラグもここで新しくする
        const { user } = await refreshCurrentAppUser();
        if (cancelled) return;
        setUserId(user.id);
        applyUser(user);
        const mine = await getMyOrganization();
        if (cancelled) return;
        setMyOrganization(mine);
        setOrganizationInputValue(chosenOrganizationName(mine));
      } catch (e) {
        if (!cancelled) setError(toErrorDetails(e));
      } finally {
        if (!cancelled) setLoading(false);
      }
    }

    load();
    return () => {
      cancelled = true;
    };
  }, []);

  useEffect(() => {
    const text = organizationInputValue.trim();
    if (text === "") {
      setOrganizationOptions([]);
      return;
    }
    let cancelled = false;
    const timer = setTimeout(async () => {
      try {
        const results = await searchOrganizations(text);
        if (!cancelled) setOrganizationOptions(results);
      } catch {
        if (!cancelled) setOrganizationOptions([]);
      }
    }, 300);
    return () => {
      cancelled = true;
      clearTimeout(timer);
    };
  }, [organizationInputValue]);

  /** 所属の欄を変えたときだけ送る。変えていないのに送ると、出している申請を触ってしまう */
  async function saveOrganization() {
    const text = organizationInputValue.trim();
    if (text === chosenOrganizationName(myOrganization)) return;
    setMyOrganization(await chooseMyOrganization(text === "" ? null : text));
  }

  async function handleSave() {
    setSaving(true);
    setError(null);
    try {
      // 読み込みに失敗していたら、ここで登録(行が無ければ作る)してから書く
      if (userId === null) setUserId((await getCurrentAppUser()).id);
      await saveOrganization();
      const updated = await updateMyUser({
        name,
        nickname: nickname || null,
        profile_visibility: profileVisibility,
        ranking_visibility: rankingVisibility,
        score_visibility: scoreVisibility,
        diary_visibility: diaryVisibility,
      });
      applyUser(updated);
      await updateCachedAppUser(updated);
      router.push("/");
    } catch (e) {
      setError(toErrorDetails(e));
    } finally {
      setSaving(false);
    }
  }

  return (
    <div className="page">
      <PageHeader title={T.profile.settings.title} />
      {loading ? (
        <p className="status empty">{T.loading}</p>
      ) : (
        <div className="panel stack">
          {error && <ApiErrorAlert error={error} />}

          <Field
            label={T.profile.settings.name}
            required
          >
            {(id) => (
              <input
                id={id}
                type="text"
                value={name}
                onChange={(e) => setName(e.target.value)}
                required
              />
            )}
          </Field>
          <Field label={T.profile.settings.nickname}>
            {(id) => (
              <input
                id={id}
                type="text"
                value={nickname}
                onChange={(e) => setNickname(e.target.value)}
              />
            )}
          </Field>
          <Field
            label={T.profile.settings.organization}
            hint={T.profile.settings.organizationHint}
          >
            {(id) => (
              <Combobox
                id={id}
                value={organizationInputValue}
                maxLength={MAX_ORGANIZATION_NAME_LENGTH}
                onInput={setOrganizationInputValue}
                onSelect={(option) => setOrganizationInputValue(option.label)}
                options={organizationOptions.map((organization) => ({
                  id: organization.id,
                  label: organization.name,
                }))}
              />
            )}
          </Field>
          {myOrganization?.requested_organization && (
            <p
              className="OrganizationRequest small"
              role="status"
            >
              {T.profile.settings.organizationRequested(
                myOrganization.requested_organization.name,
                myOrganization.organization?.name ?? null,
              )}
            </p>
          )}
          {myOrganization?.is_manager && myOrganization.organization && (
            <Link href={`/organization/${myOrganization.organization.id}`}>
              {T.profile.settings.manageMembers(myOrganization.pending_requests)}
            </Link>
          )}
          <VisibilityFields
            profileVisibility={profileVisibility}
            rankingVisibility={rankingVisibility}
            scoreVisibility={scoreVisibility}
            diaryVisibility={diaryVisibility}
            onChangeProfileVisibility={setProfileVisibility}
            onChangeRankingVisibility={setRankingVisibility}
            onChangeScoreVisibility={setScoreVisibility}
            onChangeDiaryVisibility={setDiaryVisibility}
          />

          <button
            type="button"
            className="primary large block"
            onClick={handleSave}
            disabled={saving || !name}
          >
            {saving ? T.saving : T.save}
          </button>
        </div>
      )}
      <BackButton />
    </div>
  );
}
