import { defineBackend } from "@aws-amplify/backend";
import { auth } from "./auth/resource";

const backend = defineBackend({
  auth,
});
const { cfnUserPool } = backend.auth.resources.cfnResources;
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
