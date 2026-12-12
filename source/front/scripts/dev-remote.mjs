// 手元の画面を、AWS の develop 環境(API・Cognito)に繋いで起こす(npm run dev:remote、VS Code の F5 の「dev」)。
//
// 本番の画面(Amplify)と同じ繋ぎ方をする。route handler(src/app/api/v1)が関数 URL に SigV4 の署名を付け、
// 確かめた利用者と合言葉をヘッダーで渡す。そのために、起こすたびに次を引いて、next dev の環境変数にだけ渡す
// (合言葉も関数 URL もファイルに残さない):
// - 関数 URL(SSM の /archieves/dev/api/function-url)と合言葉(/archieves/dev/api-keys/web、SecureString)
// - develop の user pool の amplify_outputs.json(npx ampx generate outputs。手元の amplify_outputs.json を上書きする)
//
// AWS の資格情報は ARCHIEVES_DEV_AWS_PROFILE(既定 admin)のプロファイル。関数 URL を呼べる権限が要る。
// SSO が切れていたら aws sso login --profile admin をしてから起こし直す。
// 手元の画面(:3100、.next)とは、ポート(:3200)とビルド先(.next-remote)を分ける。
import { execFileSync, spawn } from "node:child_process";
import path from "node:path";
import { fileURLToPath } from "node:url";

const ROOT = path.join(path.dirname(fileURLToPath(import.meta.url)), "..");
const PROFILE = process.env.ARCHIEVES_DEV_AWS_PROFILE ?? "admin";
const PORT = process.env.ARCHIEVES_DEV_REMOTE_PORT ?? "3200";
const PARAMETER_PREFIX = "/archieves/dev";
const AMPLIFY_APP_NAME = "archieves";
const AMPLIFY_BRANCH = "develop";

/** aws CLI の結果(文字)。失敗したら、SSO の切れを疑う知らせを出して止める */
function aws(args) {
  try {
    return execFileSync("aws", [...args, "--profile", PROFILE, "--output", "text"], {
      encoding: "utf-8",
      stdio: ["ignore", "pipe", "pipe"],
    }).trim();
  } catch (e) {
    console.error(`[dev:remote] aws ${args.slice(0, 2).join(" ")} に失敗した。`);
    console.error(`[dev:remote] SSO が切れていれば: aws sso login --profile ${PROFILE}`);
    console.error(String(e.stderr ?? e.message).trim());
    process.exit(1);
  }
}

function parameter(name, decrypt = false) {
  return aws([
    "ssm",
    "get-parameter",
    "--name",
    `${PARAMETER_PREFIX}/${name}`,
    ...(decrypt ? ["--with-decryption"] : []),
    "--query",
    "Parameter.Value",
  ]);
}

// 関数 URL は末尾に / が付いている。route handler は `${API_URL}/api/v1/...` と繋ぐので外す
const apiUrl = parameter("api/function-url").replace(/\/+$/, "");
const apiKey = parameter("api-keys/web", true);
const appId = aws(["amplify", "list-apps", "--query", `apps[?name=='${AMPLIFY_APP_NAME}'].appId`]);
if (!appId || appId === "None") {
  console.error(`[dev:remote] Amplify のアプリ ${AMPLIFY_APP_NAME} が見つからない`);
  process.exit(1);
}

console.log(`[dev:remote] develop 環境の amplify_outputs.json を引く(${AMPLIFY_APP_NAME} / ${AMPLIFY_BRANCH})`);
execFileSync(
  "npx",
  ["ampx", "generate", "outputs", "--app-id", appId, "--branch", AMPLIFY_BRANCH, "--out-dir", ROOT],
  { cwd: ROOT, stdio: "inherit", env: { ...process.env, AWS_PROFILE: PROFILE } },
);

console.log(`[dev:remote] 画面: http://localhost:${PORT}(API: develop 環境の関数 URL)`);
// next dev は .env.local より先に、ここで渡した環境変数を使う(手元の API・モックのログインの設定を上書きする)
const child = spawn("npx", ["next", "dev", "--turbopack", "--port", PORT], {
  cwd: ROOT,
  stdio: "inherit",
  env: {
    ...process.env,
    AWS_PROFILE: PROFILE,
    ARCHIEVES_API_URL: apiUrl,
    ARCHIEVES_API_KEY: apiKey,
    NEXT_PUBLIC_AUTH_MODE: "cognito",
    ARCHIEVES_WEB_DIST_DIR: ".next-remote",
  },
});
for (const signal of ["SIGINT", "SIGTERM"]) {
  process.on(signal, () => child.kill(signal));
}
child.on("exit", (code) => process.exit(code ?? 0));
