import { defineBackend } from "@aws-amplify/backend";
import { auth } from "./auth/resource";

const backend = defineBackend({
  auth,
});
const { cfnUserPool } = backend.auth.resources.cfnResources;
// Android アプリのクライアント。画面のものと分け、漏れ・不具合のときに片方だけ止められるようにする
const androidClient = backend.auth.resources.userPool.addClient("AndroidClient", {
  authFlows: { userSrp: true },
  disableOAuth: true,
  preventUserExistenceErrors: true,
});
// route handler(src/app/api/v1)が ID トークンの宛先として確かめ、scripts/android-environment.mjs がアプリに渡す
backend.addOutput({
  custom: { android_user_pool_client_id: androidClient.userPoolClientId },
});
// 長さだけを求め、文字の種類は求めない(NIST SP 800-63B)。変える前に決めたパスワードはそのまま使える
cfnUserPool.policies = {
  passwordPolicy: {
    minimumLength: 12,
    requireLowercase: false,
    requireNumbers: false,
    requireSymbols: false,
    requireUppercase: false,
    temporaryPasswordValidityDays: 20,
  },
};
// 本番の利用者を、スタックの削除や作り直しで失わない。手元の sandbox・develop は消せるままにする
if (process.env.AWS_BRANCH === "main") {
  cfnUserPool.deletionProtection = "ACTIVE";
}
