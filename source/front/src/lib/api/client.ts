import { fetchAuthSession } from 'aws-amplify/auth';
import { isMockAuth } from '../auth/config';
import { toDateOnly } from '../toDateOnly';
import { getT } from '../text';
import { clearCachedAppUser } from '../storage';
import { MAX_ERROR_MESSAGE_LENGTH, MAX_ERROR_PATH_LENGTH } from '../support';
import type {
  AccessTokenCreate,
  AccessTokenCreated,
  AccessTokenRead,
  AdminErrorReportRead,
  AdminFeedbackRead,
  AdminOrganizationRead,
  AdminPendingCounts,
  AiBillingRead,
  AiSettingRead,
  FinancesRead,
  AiUsageReport,
  AnnouncementRead,
  BowType,
  DiaryCreate,
  DiaryRead,
  DiaryUpdate,
  EndCommentRead,
  EndPhotoRead,
  EndRead,
  EndScoreSummary,
  ErrorReportCreate,
  FeedbackCreate,
  FeedbackRead,
  FeedbackReply,
  GameComments,
  GameCommentRead,
  GameRead,
  GameScoreSummary,
  ImportResult,
  ImportSource,
  MatchCreate,
  MatchDetail,
  MatchRead,
  MatchUpdate,
  MyOrganizationRead,
  OrganizationCreate,
  OrganizationMembersRead,
  OrganizationRead,
  OrganizationSummary,
  OrganizationUpdate,
  PhotoUploadCreate,
  PhotoUploadRead,
  DisplayUploadRead,
  PhotoAnalysisWrite,
  PointRead,
  RankingMetric,
  RoundCommentRead,
  RoundRead,
  RoundScoreSummary,
  SharedGameRead,
  ScoreAnalysis,
  ScoreStatistics,
  PracticeGoalRead,
  PracticeGoalWrite,
  SightMarkRead,
  SightMarkWrite,
  TodayMenuRead,
  TodayMenuStateRead,
  GameKindOptions,
  GameSheetRead,
  AiCommentStateRead,
  GameSheetWrite,
  MeRead,
  UserCreate,
  UserProfile,
  UserRanking,
  UserUpdate,
  Venue,
  Weather,
  WindDirection,
  WindSpeed,
} from './schemas';

// ブラウザは API を直に叩かず、同じ origin の route handler(src/app/api/v1)が流す
const API_BASE_URL = '/api/v1';

export class ApiError extends Error {
  constructor(
    public readonly status: number,
    message: string,
    public readonly method: string,
    public readonly url: string,
    public readonly responseBody?: unknown,
  ) {
    super(message);
    this.name = 'ApiError';
  }
}

/** Everything needed to show what request failed and how, for on-screen debugging. */
export interface ErrorDetails {
  message: string;
  method?: string;
  url?: string;
  status?: number;
  body?: unknown;
}

export function toErrorDetails(e: unknown): ErrorDetails {
  if (e instanceof ApiError) {
    return {
      message: e.message,
      method: e.method,
      url: e.url,
      status: e.status,
      body: e.responseBody,
    };
  }
  if (e instanceof Error) {
    return { message: e.message };
  }
  return { message: getT().api.failed };
}

/**
 * 期限の切れかけた Cognito のトークンを更新して、クッキーに書き戻させる。
 * route handler はクッキーのトークンを読むだけで更新しないので、送る前にここで更新する。
 */
async function refreshSession(forceRefresh = false): Promise<void> {
  if (isMockAuth()) return;
  try {
    await fetchAuthSession({ forceRefresh });
  } catch {
    // ログインしていなければ route handler が 401 を返す
  }
}

// API の app/core/errors.py の CURRENT_USER_NOT_REGISTERED。本人の行が無い(登録の前、または db から
// 消えた)ときの 404 で、他人の行が無いときの "User not found" とは分けてある
const CURRENT_USER_NOT_REGISTERED = 'Current user not registered';

/** ホームへ戻すときに投げるイベント。ApiErrorRedirect が受けてホームへ移る */
export const API_ERROR_REDIRECT_EVENT = 'archieves:api-error-redirect';

// 入力の不備(422)・重なり(409)は画面で知らせて直させるので、集積には送るがホームへは戻さない
const STAY_ON_PAGE_STATUSES = [409, 422];

/**
 * エラーの集積に送る。送れなくても何もしない(送る処理のエラーをまた送らないよう、request を通さない)。
 * 画面を離れても届くよう keepalive を付ける
 */
export function sendErrorReport(report: ErrorReportCreate): void {
  const body: ErrorReportCreate = {
    ...report,
    page_path: report.page_path.slice(0, MAX_ERROR_PATH_LENGTH),
    api_path: report.api_path?.slice(0, MAX_ERROR_PATH_LENGTH),
    message: report.message?.slice(0, MAX_ERROR_MESSAGE_LENGTH),
  };
  fetch(`${API_BASE_URL}/error-reports`, {
    method: 'POST',
    headers: { 'Content-Type': 'application/json' },
    body: JSON.stringify(body),
    keepalive: true,
  }).catch(() => {
    // 送れなかったエラーは捨てる
  });
}

interface ErrorHandling {
  /** 呼ぶ画面が受けて扱うステータス(エラーではない)。集積に送らず、ホームへも戻さない */
  expectedStatuses?: ReadonlyArray<number>;
  /** STAY_ON_PAGE_STATUSES のほかに、集積には送るが画面に残すステータス。'all' ならどれでも残す */
  stayOnPageStatuses?: ReadonlyArray<number> | 'all';
}

/**
 * 書いた文・記録を送る要求。どのステータスで失敗しても画面に残す(ホームへ戻すと、書いたものが画面ごと消える)。
 * 呼ぶ画面は、失敗を知らせて送り直せるようにする
 */
const KEEP_INPUT: ErrorHandling = { stayOnPageStatuses: 'all' };

/**
 * API のエラーを集積に送り、画面で扱わないものはホームへ戻させる。ログインの切れ(401)と登録の前の 404 は
 * AuthGate が扱うので、どちらもしない
 */
function handleApiError(error: ApiError, handling: ErrorHandling) {
  if (error.status === 401 || error.message === CURRENT_USER_NOT_REGISTERED) return;
  if (handling.expectedStatuses?.includes(error.status)) return;
  sendErrorReport({
    kind: 'api',
    status_code: error.status,
    page_path: window.location.pathname,
    method: error.method,
    api_path: error.url,
    message: error.message,
  });
  const stays =
    handling.stayOnPageStatuses === 'all' ||
    STAY_ON_PAGE_STATUSES.includes(error.status) ||
    (handling.stayOnPageStatuses?.includes(error.status) ?? false);
  if (!stays) {
    window.dispatchEvent(new Event(API_ERROR_REDIRECT_EVENT));
  }
}

async function toApiError(
  response: Response,
  method: string,
  url: string,
  handling: ErrorHandling = {},
): Promise<ApiError> {
  const body = await response.json().catch(() => null);
  const message =
    (body && typeof body === 'object' && 'detail' in body && String(body.detail)) ||
    response.statusText;
  if (response.status === 404 && message === CURRENT_USER_NOT_REGISTERED) {
    // キャッシュでは登録済みでも、API に本人の行が無い。キャッシュを消すと AuthGate が確かめ直し、
    // 登録の画面へ送る
    clearCachedAppUser();
  }
  const error = new ApiError(response.status, message, method, url, body);
  handleApiError(error, handling);
  return error;
}

async function request<T>(path: string, init?: RequestInit, handling?: ErrorHandling): Promise<T> {
  const method = init?.method ?? 'GET';
  const url = `${API_BASE_URL}${path}`;
  const send = () =>
    fetch(url, {
      ...init,
      headers: {
        'Content-Type': 'application/json',
        ...init?.headers,
      },
    });
  await refreshSession();
  let response = await send();
  // Amplify は期限の 5 秒前まで更新しないので、切れかけのトークンが route handler に着く間に切れて 401 になることがある。
  // 強制的に更新して一度だけ送り直す(ログインしていなければもう一度 401 になる)
  if (response.status === 401 && !isMockAuth()) {
    await refreshSession(true);
    response = await send();
  }

  if (!response.ok) {
    throw await toApiError(response, method, url, handling);
  }

  if (response.status === 204) {
    return undefined as T;
  }

  return (await response.json()) as T;
}

/** 一覧の読む範囲。続きを読む一覧(hooks/usePagedList.ts)が渡す */
export interface PageQuery {
  skip: number;
  limit: number;
}

function pageQueryString({ skip, limit }: PageQuery): string {
  return new URLSearchParams({ skip: String(skip), limit: String(limit) }).toString();
}

export function healthCheck(): Promise<{ status: string }> {
  return request('/health');
}

/**
 * API の実行環境と db の接続を温める(components/ApiWarmUp.tsx が 1 分ごとに呼ぶ)。
 * 画面の操作ではないので、失敗しても何もしない。request を通すと、エラーを集積に送ってホームへ戻してしまう
 */
export async function warmUpApi(): Promise<void> {
  await refreshSession();
  try {
    await fetch(`${API_BASE_URL}/warm-up`);
  } catch {
    // 電波の無い所などで届かなくても、次の回に任せる
  }
}

/** Finds or creates the signed-in user's row, keyed off their Cognito sub. */
export function ensureCurrentUser(user: UserCreate): Promise<MeRead> {
  return request('/users/me/ensure', {
    method: 'POST',
    body: JSON.stringify(user),
  });
}

export function getMyUser(): Promise<MeRead> {
  return request('/users/me');
}

/** 本人のアカウントと記録をすべて消す。Cognito の利用者は消さない(lib/auth/currentUser.ts の deleteCurrentAccount) */
export function deleteMyUser(): Promise<void> {
  return request('/users/me', { method: 'DELETE' });
}

/** 本人の基本情報(名前・ニックネーム・所属・地域)と公開範囲を書き換える。 */
export function updateMyUser(user: UserUpdate): Promise<MeRead> {
  return request('/users/me', {
    method: 'PATCH',
    body: JSON.stringify(user),
  });
}

/**
 * 利用者のプロフィール(基本情報・所属・直近の集計・スコア・日記)。持ち主の公開範囲が見せる分だけが載る。
 * 本人に公開されていないプロフィールは 403 になる。画面が受けて「非公開」と出す
 */
export function getUserProfile(userId: number): Promise<UserProfile> {
  return request(`/public/users/${userId}/profile`, undefined, { expectedStatuses: [403] });
}

/** 名前が q で始まる組織。打っている間の候補に出すだけなので、読めなくても画面に残す */
export function searchOrganizations(q: string, limit?: number): Promise<OrganizationSummary[]> {
  const query = new URLSearchParams();
  query.set('q', q);
  if (limit !== undefined) query.set('limit', String(limit));
  return request(`/organizations/search?${query.toString()}`, undefined, KEEP_INPUT);
}

export function createOrganization(organization: OrganizationCreate): Promise<OrganizationRead> {
  return request('/organizations', {
    method: 'POST',
    body: JSON.stringify(organization),
  });
}

/** 本人の所属と、承認を待っている組織 */
export function getMyOrganization(): Promise<MyOrganizationRead> {
  return request('/users/me/organization');
}

/** 所属を名前で選ぶ。今ある組織なら承認を待ち、まだ無い組織なら作って入る。null なら抜ける */
export function chooseMyOrganization(name: string | null): Promise<MyOrganizationRead> {
  return request('/users/me/organization', {
    method: 'PUT',
    body: JSON.stringify({ name }),
  });
}

/** 組織のメンバーと、承認を待っている申請。組織を管理する人と管理者だけが読める(ほかは null) */
export async function getOrganizationMembers(
  organizationId: number,
): Promise<OrganizationMembersRead | null> {
  try {
    return await request(`/organizations/${organizationId}/members`, undefined, {
      expectedStatuses: [403],
    });
  } catch (error) {
    if (error instanceof ApiError && error.status === 403) return null;
    throw error;
  }
}

// ほかの管理する人が先に片付けた(404)、管理から外された(403)ときは、画面に残して知らせる
const MEMBER_HANDLING = { stayOnPageStatuses: [403, 404] };

export function approveOrganizationRequest(
  organizationId: number,
  requestId: number,
): Promise<OrganizationMembersRead> {
  return request(
    `/organizations/${organizationId}/requests/${requestId}/approve`,
    { method: 'POST' },
    MEMBER_HANDLING,
  );
}

export function rejectOrganizationRequest(
  organizationId: number,
  requestId: number,
): Promise<OrganizationMembersRead> {
  return request(
    `/organizations/${organizationId}/requests/${requestId}`,
    { method: 'DELETE' },
    MEMBER_HANDLING,
  );
}

/** 組織を管理する人にする・外す */
export function setOrganizationManager(
  organizationId: number,
  userId: number,
  isManager: boolean,
): Promise<OrganizationMembersRead> {
  return request(
    `/organizations/${organizationId}/members/${userId}`,
    {
      method: 'PATCH',
      body: JSON.stringify({ is_manager: isManager }),
    },
    MEMBER_HANDLING,
  );
}

export function removeOrganizationMember(
  organizationId: number,
  userId: number,
): Promise<OrganizationMembersRead> {
  return request(
    `/organizations/${organizationId}/members/${userId}`,
    { method: 'DELETE' },
    MEMBER_HANDLING,
  );
}

/** 組織のサブスクと請求。組織を管理する人でも管理者でもなければ null */
export async function getOrganizationAiBilling(
  organizationId: number,
): Promise<AiBillingRead | null> {
  try {
    return await request(`/organizations/${organizationId}/ai-subscription`, undefined, {
      expectedStatuses: [403],
    });
  } catch (error) {
    if (error instanceof ApiError && error.status === 403) return null;
    throw error;
  }
}

export function saveOrganizationAiSubscription(
  organizationId: number,
  maxUsd: number,
): Promise<AiBillingRead> {
  return request(
    `/organizations/${organizationId}/ai-subscription`,
    {
      method: 'PUT',
      body: JSON.stringify({ max_usd: maxUsd }),
    },
    MEMBER_HANDLING,
  );
}

export function cancelOrganizationAiSubscription(organizationId: number): Promise<AiBillingRead> {
  return request(
    `/organizations/${organizationId}/ai-subscription`,
    { method: 'DELETE' },
    MEMBER_HANDLING,
  );
}

export function getOrganization(organizationId: number): Promise<OrganizationRead> {
  return request(`/organizations/${organizationId}`);
}

/** 管理者の組織の一覧。所属している利用者の数が付く */
export function listAdminOrganizations(): Promise<AdminOrganizationRead[]> {
  return request('/admin/organizations');
}

/** 管理者が組織を直す。送った欄だけを書き、null は空にする */
export function updateOrganization(
  organizationId: number,
  organization: OrganizationUpdate,
): Promise<AdminOrganizationRead> {
  return request(`/admin/organizations/${organizationId}`, {
    method: 'PATCH',
    body: JSON.stringify(organization),
  });
}

export function createGame(
  recordedAt: Date = new Date(),
  gameSize?: number,
  bowType?: string,
): Promise<GameRead> {
  return request('/games', {
    method: 'POST',
    body: JSON.stringify({
      recorded_at: toDateOnly(recordedAt),
      game_size: gameSize,
      bow_type: bowType,
    }),
  });
}

export function getGame(gameId: number): Promise<GameRead> {
  return request(`/games/${gameId}`);
}

/**
 * 入力の画面が手元に溜めたゲームの記録を一度に保存する。id が無ければ作り、あれば丸ごと上書きする。
 * 読んだあとにほかの画面・端末で変わっていたら 409、消えていたら 404。どちらも入力の画面が受けて、
 * どうするかを尋ねる(lib/score/scoreManager.ts の SheetConflictError)
 */
export function saveGameSheet(sheet: GameSheetWrite): Promise<GameSheetRead> {
  return request(
    '/games/sheet',
    {
      method: 'PUT',
      body: JSON.stringify(sheet),
    },
    { ...KEEP_INPUT, expectedStatuses: [404, 409] },
  );
}

/** ゲームの記録(ラウンド・エンド・矢・コメント)を丸ごと読む。 */
export function getGameSheet(gameId: number): Promise<GameSheetRead> {
  return request(`/games/${gameId}/sheet`);
}

/**
 * 入力の画面が、手元の記録より新しいものが API に無いかを確かめるために読む。読めなくても手元の記録で
 * 続けられるので画面に残す。消えたゲーム(404)は呼ぶ側が扱う
 */
export function getLatestGameSheet(gameId: number, signal?: AbortSignal): Promise<GameSheetRead> {
  return request(
    `/games/${gameId}/sheet`,
    { signal },
    { ...KEEP_INPUT, expectedStatuses: [404] },
  );
}

/**
 * 写真の置き場の URL を、ブラウザが開ける形にする。S3 の署名付き URL(http で始まる)はそのまま、
 * 手元の置き場の API の道は、この画面の route handler(クッキーのログインを付けて流す)を指す
 */
export function photoFileUrl(url: string): string {
  return /^https?:\/\//.test(url) ? url : `${API_BASE_URL}${url}`;
}

/**
 * 写真の送りと処理は、どの画面でも裏で流す。失敗しても今の画面から離さず(集積には送る)、
 * 画面に戻ったときに送り直す
 */
const PHOTO_QUEUE_HANDLING: ErrorHandling = { stayOnPageStatuses: 'all' };

/**
 * エンドの写真を受け付けてもらい、元の写真と表示の画像を送る先を受け取る。撮り直しなら前の写真と置き換わる。
 * 送る先(S3 の署名付き URL)は、渡した大きさと同じ大きさの本文だけを通す。
 * エンドがゴミ箱の中なら 404、消えて戻らないなら 410。どちらも送り係が扱う(lib/photo/photoUploader.ts)
 */
export function startPhotoUpload(
  endId: number,
  contentType: PhotoUploadCreate['content_type'],
  contentLength: PhotoUploadCreate['content_length'],
  displayContentLength: PhotoUploadCreate['display_content_length'],
): Promise<PhotoUploadRead> {
  return request(
    `/ends/${endId}/photo`,
    {
      method: 'POST',
      body: JSON.stringify({
        content_type: contentType,
        content_length: contentLength,
        display_content_length: displayContentLength,
      }),
    },
    { ...PHOTO_QUEUE_HANDLING, expectedStatuses: [404, 410] },
  );
}

/** 表示の画像を作り直して送る先を受け取る(手で的を合わせ直したときなど) */
export function startDisplayUpload(photoId: number, contentLength: number): Promise<DisplayUploadRead> {
  return request(
    `/photos/${photoId}/display`,
    {
      method: 'POST',
      body: JSON.stringify({ content_length: contentLength }),
    },
    PHOTO_QUEUE_HANDLING,
  );
}

/**
 * 元の写真・表示の画像を置き場へ送る。失敗しても集積に送らず、ホームへも戻さない(電波の無い所で撮ることがあり、
 * 画面に戻ったときに送り直す)。S3 の署名付き URL へは、ログインを付けずに直に送る
 */
export async function uploadPhotoFile(
  url: string,
  headers: Record<string, string>,
  file: Blob,
): Promise<void> {
  if (!/^https?:\/\//.test(url)) await refreshSession();
  const response = await fetch(photoFileUrl(url), { method: 'PUT', headers, body: file });
  if (!response.ok) {
    throw new ApiError(response.status, response.statusText, 'PUT', url);
  }
}

/** 置き場の写真を読む(手で的を合わせ直すときに、元の写真を処理し直す) */
export async function downloadPhotoFile(url: string): Promise<Blob> {
  if (!/^https?:\/\//.test(url)) await refreshSession();
  const response = await fetch(photoFileUrl(url));
  if (!response.ok) {
    throw new ApiError(response.status, response.statusText, 'GET', url);
  }
  return response.blob();
}

/**
 * ブラウザで処理した結果を書いてもらう。元の写真と表示の画像は先に送っておく。
 * 409 は送り終える前に書いたもので、送り直してから書き直す
 */
export function savePhotoAnalysis(photoId: number, analysis: PhotoAnalysisWrite): Promise<EndPhotoRead> {
  return request(
    `/photos/${photoId}/analysis`,
    {
      method: 'PUT',
      body: JSON.stringify(analysis),
    },
    { ...PHOTO_QUEUE_HANDLING, expectedStatuses: [409] },
  );
}

/** ゲームのエンドの写真を、ラウンド・エンドの順に */
export function listGamePhotos(gameId: number): Promise<EndPhotoRead[]> {
  return request(`/games/${gameId}/photos`);
}

/** 試合を作る。参加する人は、返った id で同じ設定のゲームを始める */
export function createMatch(match: MatchCreate): Promise<MatchRead> {
  return request(
    '/matches',
    {
      method: 'POST',
      body: JSON.stringify(match),
    },
    KEEP_INPUT,
  );
}

/** 試合のタイトル・内容を直す。作った人だけ(ほかの人は 403) */
export function updateMatch(matchId: string, match: MatchUpdate): Promise<MatchRead> {
  return request(
    `/matches/${matchId}`,
    {
      method: 'PATCH',
      body: JSON.stringify(match),
    },
    KEEP_INPUT,
  );
}

/** 試合を消す。作った人だけ。参加した人のゲームは残り、試合から外れる */
export function deleteMatch(matchId: string): Promise<void> {
  return request(`/matches/${matchId}`, { method: 'DELETE' });
}

/** 自分が作った試合と、自分のゲームがある試合。開いた日時の新しい順 */
export function listMyMatches(page: PageQuery): Promise<MatchRead[]> {
  return request(`/matches?${pageQueryString(page)}`);
}

/**
 * 試合の設定と、作った人・参加した人には結果(ほかの人は result が null)。
 * 打ち間違えた id(404)は画面で知らせる
 */
export function getMatch(matchId: string): Promise<MatchDetail> {
  return request(`/matches/${matchId}`, undefined, { expectedStatuses: [404] });
}

/** ゲームを論理削除する。ラウンド・エンド・矢も一緒に消える。 */
export function deleteGame(gameId: number): Promise<void> {
  return request(`/games/${gameId}`, { method: 'DELETE' });
}

/** 論理削除したゲーム。消した日が新しい順。 */
export function listDeletedGames(page: PageQuery): Promise<GameRead[]> {
  return request(`/trash/games?${pageQueryString(page)}`);
}

/** 論理削除したゲームを、配下のラウンド・エンド・点ごと戻す。 */
export function restoreGame(gameId: number): Promise<GameRead> {
  return request(`/games/${gameId}/restore`, { method: 'POST' });
}

/** 本人のゲーム。作った順 */
export function listGames(): Promise<GameRead[]> {
  return request('/games');
}

/** 本人のその年(recorded_at)のゲーム全部。既定の 100 件で切れないよう上限を広げる */
export function listGamesOfYear(year: number): Promise<GameRead[]> {
  return request(`/games?year=${year}&limit=10000`);
}

/** 本人のその年のゲームごとの合計点・エンド平均・ポイント平均 */
export function listGameScoresOfYear(year: number): Promise<GameScoreSummary[]> {
  return request(`/games/scores?year=${year}`);
}

/**
 * スコアの公開ページに出すゲーム。ログインしていなくても読める。持ち主のスコアの公開範囲が
 * 見せないもの・無いもの・消したものは、区別されずに外れる。日付の古い順
 */
export function listSharedScores(gameIds: ReadonlyArray<number>): Promise<SharedGameRead[]> {
  const query = new URLSearchParams();
  for (const id of gameIds) query.append('game_ids', String(id));
  return request(`/public/scores?${query}`);
}

/** 本人のゲームのある年。新しい年が先 */
/**
 * ゲームに書いた場所。最後に使った場所が先。入力の候補に出すだけなので、読めなくても画面に残す
 * (ホームへ戻すと、候補のためにゲームを始められなくなる)
 */
export function listRecentPlaces(): Promise<string[]> {
  return request('/games/places', undefined, { stayOnPageStatuses: [500, 502, 503, 504] });
}

export function listGameYears(): Promise<number[]> {
  return request('/games/years');
}

/** Rounds within a single game, in creation order. */
export function listRounds(gameId: number): Promise<RoundRead[]> {
  return request(`/games/${gameId}/rounds`);
}

export interface CreateRoundParams {
  number: number;
  endSize: number;
  roundSize?: number;
  distanceM: number;
  targetType: string;
  recordedAt?: Date;
}

export function createRound(gameId: number, params: CreateRoundParams): Promise<RoundRead> {
  return request(`/games/${gameId}/rounds`, {
    method: 'POST',
    body: JSON.stringify({
      number: params.number,
      recorded_at: toDateOnly(params.recordedAt ?? new Date()),
      end_size: params.endSize,
      round_size: params.roundSize,
      distance_m: params.distanceM,
      target_type: params.targetType,
    }),
  });
}

export function deleteRound(roundId: number): Promise<void> {
  return request(`/rounds/${roundId}`, { method: 'DELETE' });
}

/** Ends within a single round, in creation order. */
export function listEnds(roundId: number): Promise<EndRead[]> {
  return request(`/rounds/${roundId}/ends`);
}

export function createEnd(roundId: number, number: number, recordedAt: Date = new Date()): Promise<EndRead> {
  return request(`/rounds/${roundId}/ends`, {
    method: 'POST',
    body: JSON.stringify({ number, recorded_at: toDateOnly(recordedAt) }),
  });
}

export function deleteEnd(endId: number): Promise<void> {
  return request(`/ends/${endId}`, { method: 'DELETE' });
}

/** Points (arrows) within a single end, in creation order. */
export function listPoints(endId: number): Promise<PointRead[]> {
  return request(`/ends/${endId}/points`);
}

export interface CreatePointParams {
  number: number;
  score: number;
  x: number;
  y: number;
  recordedAt?: Date;
}

export function createPoint(endId: number, params: CreatePointParams): Promise<PointRead> {
  return request(`/ends/${endId}/points`, {
    method: 'POST',
    body: JSON.stringify({
      number: params.number,
      score: params.score,
      x: params.x,
      y: params.y,
      recorded_at: toDateOnly(params.recordedAt ?? new Date()),
    }),
  });
}

export function deletePoint(pointId: number): Promise<void> {
  return request(`/points/${pointId}`, { method: 'DELETE' });
}

/**
 * Every comment under one game - its own, its rounds' and its ends' - so a
 * whole score sheet can be annotated from a single request.
 */
export function listGameComments(gameId: number): Promise<GameComments> {
  return request(`/games/${gameId}/comments`, undefined, KEEP_INPUT);
}

/** Writes the game's comment, replacing the one already there if any. */
export function saveGameComment(gameId: number, body: string): Promise<GameCommentRead> {
  return request(
    `/games/${gameId}/comment`,
    {
      method: 'PUT',
      body: JSON.stringify({ body }),
    },
    KEEP_INPUT,
  );
}

export function deleteGameComment(gameId: number): Promise<void> {
  return request(`/games/${gameId}/comment`, { method: 'DELETE' }, KEEP_INPUT);
}

/**
 * 画面から頼んだ AI コメントの進み具合。書いている間くり返し読むので、失敗しても何もせず null を返す。
 * request を通すと、エラーを集積に送ってホームへ戻してしまう
 */
export async function getAiCommentState(gameId: number): Promise<AiCommentStateRead | null> {
  await refreshSession();
  try {
    const response = await fetch(`${API_BASE_URL}/games/${gameId}/ai-comment/state`);
    return response.ok ? ((await response.json()) as AiCommentStateRead) : null;
  } catch {
    return null;
  }
}

/** AI コメントを API に書かせる(あれば書き直させる)。書くのは裏で、進み具合は getAiCommentState で読む。 */
export function requestAiComment(gameId: number): Promise<AiCommentStateRead> {
  return request(`/games/${gameId}/ai-comment/request`, { method: 'POST' });
}

/** ゲームの AI コメントを消す。本文は API の側か本人の AI(トークン)が書き、画面からは書かない。 */
export function deleteGameAiComment(gameId: number): Promise<void> {
  return request(`/games/${gameId}/ai-comment`, { method: 'DELETE' });
}

/** Writes the round's comment, replacing the one already there if any. */
export function saveRoundComment(roundId: number, body: string): Promise<RoundCommentRead> {
  return request(
    `/rounds/${roundId}/comment`,
    {
      method: 'PUT',
      body: JSON.stringify({ body }),
    },
    KEEP_INPUT,
  );
}

export function deleteRoundComment(roundId: number): Promise<void> {
  return request(`/rounds/${roundId}/comment`, { method: 'DELETE' }, KEEP_INPUT);
}

/** Writes the end's comment, replacing the one already there if any. */
export function saveEndComment(endId: number, body: string): Promise<EndCommentRead> {
  return request(
    `/ends/${endId}/comment`,
    {
      method: 'PUT',
      body: JSON.stringify({ body }),
    },
    KEEP_INPUT,
  );
}

export function deleteEndComment(endId: number): Promise<void> {
  return request(`/ends/${endId}/comment`, { method: 'DELETE' }, KEEP_INPUT);
}

/** /statistics(本人の記録の集計)に共通の、期間と種別の絞り込み。 */
export interface StatisticsQuery {
  /** "yyyy-mm-dd" date; inclusive lower bound on `recorded_at`. */
  start?: string;
  /** "yyyy-mm-dd" date; inclusive upper bound on `recorded_at`. */
  end?: string;
  /** ゲームの種別で絞る。/statistics だけが使い、未指定の欄は絞らない */
  bowType?: string;
  distanceM?: number;
  targetType?: string;
  endSize?: number;
  roundSize?: number;
  gameSize?: number;
  place?: string;
  venue?: Venue;
  weather?: Weather;
  windSpeed?: WindSpeed;
  windDirection?: WindDirection;
}

function statisticsQueryString(params?: StatisticsQuery): string {
  const query = new URLSearchParams();
  if (params?.start) query.set('start', params.start);
  if (params?.end) query.set('end', params.end);
  if (params?.bowType) query.set('bow_type', params.bowType);
  if (params?.distanceM !== undefined) query.set('distance_m', String(params.distanceM));
  if (params?.targetType) query.set('target_type', params.targetType);
  if (params?.endSize !== undefined) query.set('end_size', String(params.endSize));
  if (params?.roundSize !== undefined) query.set('round_size', String(params.roundSize));
  if (params?.gameSize !== undefined) query.set('game_size', String(params.gameSize));
  if (params?.place) query.set('place', params.place);
  if (params?.venue) query.set('venue', params.venue);
  if (params?.weather) query.set('weather', params.weather);
  if (params?.windSpeed) query.set('wind_speed', params.windSpeed);
  if (params?.windDirection) query.set('wind_direction', params.windDirection);
  const qs = query.toString();
  return qs ? `?${qs}` : '';
}

/** 統計の絞り込みに選べる種別の値(本人の記録にあるもの)。 */
export function getGameKindOptions(): Promise<GameKindOptions> {
  return request('/statistics/game-kinds');
}

/** Per-round score aggregation (total/average of its points). */
export function listRoundScores(params?: StatisticsQuery): Promise<RoundScoreSummary[]> {
  return request(`/statistics/rounds${statisticsQueryString(params)}`);
}

/** Min/max/average/median of round totals within a period. */
export function getRoundScoreStatistics(params?: StatisticsQuery): Promise<ScoreStatistics> {
  return request(`/statistics/rounds/summary${statisticsQueryString(params)}`);
}

/** Per-end score aggregation (total/average of its points). */
export function listEndScores(params?: StatisticsQuery): Promise<EndScoreSummary[]> {
  return request(`/statistics/ends${statisticsQueryString(params)}`);
}

/** Min/max/average/median of end totals within a period. */
export function getEndScoreStatistics(params?: StatisticsQuery): Promise<ScoreStatistics> {
  return request(`/statistics/ends/summary${statisticsQueryString(params)}`);
}

/** Min/max/average/median of individual point (arrow) scores within a period. */
export function getPointScoreStatistics(params?: StatisticsQuery): Promise<ScoreStatistics> {
  return request(`/statistics/points/summary${statisticsQueryString(params)}`);
}

/** 改善のための分析(点の内訳・矢の集まり方・エンドの順・状況ごと) */
export function getScoreAnalysis(params?: StatisticsQuery): Promise<ScoreAnalysis> {
  return request(`/statistics/analysis${statisticsQueryString(params)}`);
}

/** Filters for /public/ranking: a metric, a period, an event (bow type / distance), an organization and/or a region. */
export interface RankingQuery {
  metric?: RankingMetric;
  start?: string;
  end?: string;
  bowType?: BowType;
  distanceM?: number;
  /** その試合のゲームだけを数える */
  matchId?: string;
  organizationId?: number;
  regionId?: number;
}

/** 他のアプリのエクスポートファイルを、その種類(source)に合わせて本人の記録として取り込む。 */
export async function importExportFile(source: ImportSource, file: File): Promise<ImportResult> {
  const method = 'POST';
  const url = `${API_BASE_URL}/import`;
  const formData = new FormData();
  formData.append('source', source);
  formData.append('file', file);

  await refreshSession();
  const response = await fetch(url, {
    method,
    body: formData,
  });

  if (!response.ok) {
    // 400 は取り込めないファイル。画面で知らせて選び直させる
    throw await toApiError(response, method, url, { stayOnPageStatuses: [400] });
  }

  return (await response.json()) as ImportResult;
}

/** 本人の記録の SQLite のファイル。ファイル名は応答の Content-Disposition から取る。 */
export async function exportRecords(): Promise<{ blob: Blob; filename: string }> {
  const method = 'GET';
  const url = `${API_BASE_URL}/export/records.db`;

  await refreshSession();
  const response = await fetch(url, { method });

  if (!response.ok) {
    throw await toApiError(response, method, url);
  }

  const disposition = response.headers.get('Content-Disposition') ?? '';
  const filename = /filename="([^"]+)"/.exec(disposition)?.[1] ?? 'records.db';
  return { blob: await response.blob(), filename };
}

/** Users ranked by the chosen metric (total score by default), high to low. */
export function listUserRanking(params?: RankingQuery): Promise<UserRanking[]> {
  const query = new URLSearchParams();
  if (params?.metric) query.set('metric', params.metric);
  if (params?.start) query.set('start', params.start);
  if (params?.end) query.set('end', params.end);
  if (params?.bowType) query.set('bow_type', params.bowType);
  if (params?.distanceM !== undefined) query.set('distance_m', String(params.distanceM));
  if (params?.matchId !== undefined) query.set('match_id', params.matchId);
  if (params?.organizationId !== undefined) {
    query.set('organization_id', String(params.organizationId));
  }
  if (params?.regionId !== undefined) query.set('region_id', String(params.regionId));
  const qs = query.toString();
  return request(`/public/ranking${qs ? `?${qs}` : ''}`);
}

/** 自分の日記。新しい順。year は日本時間の年。limit を省くと全部。 */
export function listDiaries(params?: { year?: number; limit?: number }): Promise<DiaryRead[]> {
  const query = new URLSearchParams();
  if (params?.year !== undefined) query.set('year', String(params.year));
  if (params?.limit !== undefined) query.set('limit', String(params.limit));
  const qs = query.toString();
  return request(`/diaries${qs ? `?${qs}` : ''}`);
}

/** 日記のある年(日本時間)。新しい年が先。 */
export function listDiaryYears(): Promise<number[]> {
  return request('/diaries/years');
}

export function createDiary(diary: DiaryCreate): Promise<DiaryRead> {
  return request(
    '/diaries',
    {
      method: 'POST',
      body: JSON.stringify(diary),
    },
    KEEP_INPUT,
  );
}

/** 日記の本文を書き換える。書いた日時は変わらない。 */
export function updateDiary(diaryId: number, diary: DiaryUpdate): Promise<DiaryRead> {
  return request(
    `/diaries/${diaryId}`,
    {
      method: 'PATCH',
      body: JSON.stringify(diary),
    },
    KEEP_INPUT,
  );
}

export function deleteDiary(diaryId: number): Promise<void> {
  return request(`/diaries/${diaryId}`, { method: 'DELETE' }, KEEP_INPUT);
}

/** 自分が意見箱に送った内容と、その返信。新しい順。 */
/**
 * 照準の目盛り帳は、ゲームを始める画面・記入画面の脇で読み書きする。失敗しても、始めかけ・入力の途中の
 * ゲームから離れさせない
 */
const SIGHT_MARK_HANDLING: ErrorHandling = { stayOnPageStatuses: [500, 502, 503, 504] };

/** 照準の目盛り帳。弓・距離ごとに、新しい日が先 */
export function listSightMarks(): Promise<SightMarkRead[]> {
  return request('/sight-marks', undefined, SIGHT_MARK_HANDLING);
}

/** 弓・距離・日の行を書く。同じ日の行があれば上書きする */
export function saveSightMark(mark: SightMarkWrite): Promise<SightMarkRead> {
  return request(
    '/sight-marks',
    {
      method: 'PUT',
      body: JSON.stringify(mark),
    },
    SIGHT_MARK_HANDLING,
  );
}

export function deleteSightMark(sightMarkId: number): Promise<void> {
  return request(`/sight-marks/${sightMarkId}`, { method: 'DELETE' });
}

/** 練習の目標はホームにも出す。読めなくても、ホームはそのまま使えるようにする */
const PRACTICE_GOAL_HANDLING: ErrorHandling = { stayOnPageStatuses: [500, 502, 503, 504] };

/** 週の射数の目標と、今週・今月の射数 */
export function getPracticeGoal(): Promise<PracticeGoalRead> {
  return request('/practice-goal', undefined, PRACTICE_GOAL_HANDLING);
}

/** 今週からの目標を決める。null ならやめる */
export function savePracticeGoal(goal: PracticeGoalWrite): Promise<PracticeGoalRead> {
  return request(
    '/practice-goal',
    {
      method: 'PUT',
      body: JSON.stringify(goal),
    },
    PRACTICE_GOAL_HANDLING,
  );
}

/** 今日のメニュー(目標と注意点)と、頼んだ分の進み具合 */
export function getTodayMenu(): Promise<TodayMenuStateRead> {
  return request('/today-menu');
}

/** 今日のメニューを、書いている間くり返し読む。失敗しても何もせず null を返す(getAiCommentState と同じ) */
export async function pollTodayMenu(): Promise<TodayMenuStateRead | null> {
  await refreshSession();
  try {
    const response = await fetch(`${API_BASE_URL}/today-menu`);
    return response.ok ? ((await response.json()) as TodayMenuStateRead) : null;
  } catch {
    return null;
  }
}

/**
 * 今日のメニューを書かせる(一日一つ)。書くのは裏で、進み具合は pollTodayMenu で読む。
 * もう書いてある・別のタブで先に頼んでいたなど、今は頼めないとき(409)は、今の状態を返す
 */
export async function requestTodayMenu(): Promise<TodayMenuStateRead> {
  try {
    return await request('/today-menu/request', { method: 'POST' }, { expectedStatuses: [409] });
  } catch (error) {
    if (error instanceof ApiError && error.status === 409) return getTodayMenu();
    throw error;
  }
}

/** 前の日までのメニュー。before(その日は含まない)より前を、新しい順に */
export function listPastMenus(params: { before: string; limit: number }): Promise<TodayMenuRead[]> {
  const query = new URLSearchParams({ before: params.before, limit: String(params.limit) });
  return request(`/today-menus?${query}`);
}

export function listFeedbacks(): Promise<FeedbackRead[]> {
  return request('/feedbacks');
}

export function createFeedback(feedback: FeedbackCreate): Promise<FeedbackRead> {
  return request(
    '/feedbacks',
    {
      method: 'POST',
      body: JSON.stringify(feedback),
    },
    KEEP_INPUT,
  );
}

/**
 * 全員の意見と、送った利用者。新しい順。管理者だけが読める(ほかは 403)。
 * 続きを読めなくても、書きかけの返信を失わないよう画面に残す
 */
export function listAllFeedbacks(page: PageQuery): Promise<AdminFeedbackRead[]> {
  return request(`/admin/feedbacks?${pageQueryString(page)}`, undefined, KEEP_INPUT);
}

/** 意見に返信を書く(書き直しもこれ)。管理者だけが使える。 */
export function replyToFeedback(feedbackId: number, reply: FeedbackReply): Promise<AdminFeedbackRead> {
  return request(
    `/admin/feedbacks/${feedbackId}/reply`,
    {
      method: 'PUT',
      body: JSON.stringify(reply),
    },
    KEEP_INPUT,
  );
}

/** 直近のお知らせ(API が件数を絞る)。新しい順。 */
export function listAnnouncements(): Promise<AnnouncementRead[]> {
  return request('/announcements');
}

export function listErrorReports(page: PageQuery): Promise<AdminErrorReportRead[]> {
  return request(`/admin/error-reports?${pageQueryString(page)}`);
}

export function resolveErrorReport(errorReportId: number): Promise<AdminErrorReportRead> {
  return request(`/admin/error-reports/${errorReportId}/resolve`, { method: 'PUT' });
}

/** Claude API の費用。month(YYYY-MM。省けば今月)の利用者ごとの内訳が付く。管理者だけが読める */
export function getAiUsage(month?: string): Promise<AiUsageReport> {
  return request(`/admin/ai-usage${month === undefined ? '' : `?month=${month}`}`);
}

/** 記録を送ることへの本人の同意と、無料枠の残り、サブスク */
export function getAiSetting(): Promise<AiSettingRead> {
  return request('/users/me/ai');
}

export function saveAiConsent(consented: boolean): Promise<AiSettingRead> {
  return request('/users/me/ai', {
    method: 'PUT',
    body: JSON.stringify({ consented }),
  });
}

/** サブスクを申し込む・上限を変える・解約を取り消す */
export function saveAiSubscription(maxUsd: number): Promise<AiSettingRead> {
  return request('/users/me/ai/subscription', {
    method: 'PUT',
    body: JSON.stringify({ max_usd: maxUsd }),
  });
}

export function cancelAiSubscription(): Promise<AiSettingRead> {
  return request('/users/me/ai/subscription', { method: 'DELETE' });
}

/** 運営の収支。管理者が費用を入れた月だけが並ぶ */
export function getFinances(): Promise<FinancesRead> {
  return request('/finances');
}

/** 管理者が、終わった月(YYYY-MM)の費用を入れて収支を公開する */
export function saveMonthlyCost(
  month: string,
  costs: { aws_usd: string; fee_usd: string; maintenance_usd: string },
): Promise<FinancesRead> {
  return request(`/admin/finances/${month}`, {
    method: 'PUT',
    body: JSON.stringify(costs),
  });
}

export function addTip(amountUsd: number): Promise<FinancesRead> {
  return request('/users/me/tips', {
    method: 'POST',
    body: JSON.stringify({ amount_usd: amountUsd }),
  });
}

export function getPendingCounts(): Promise<AdminPendingCounts> {
  return request('/admin/pending-counts');
}

/** 本人が発行したトークン(Claude Code などに渡す)。期限の切れたものも含む。新しい順。 */
export function listAccessTokens(): Promise<AccessTokenRead[]> {
  return request('/access-tokens');
}

/** トークンを発行する。平文(token)はこの応答にしか載らない。 */
export function createAccessToken(token: AccessTokenCreate): Promise<AccessTokenCreated> {
  return request(
    '/access-tokens',
    {
      method: 'POST',
      body: JSON.stringify(token),
    },
    // 発行できる数を越えたら 409。画面で知らせて、古いものを消させる
    { stayOnPageStatuses: [409] },
  );
}

/** トークンを失効させる。 */
export function deleteAccessToken(accessTokenId: number): Promise<void> {
  return request(`/access-tokens/${accessTokenId}`, { method: 'DELETE' });
}
