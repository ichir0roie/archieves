import { defineAuth } from "@aws-amplify/backend";

/**
 * Define and configure your auth resource
 * @see https://docs.amplify.aws/gen2/build-a-backend/auth
 */
export const auth = defineAuth({
  loginWith: {
    email: true,
  },

  // 認証アプリの二段階認証。使うかは本人が設定の画面(components/TwoFactorAuth.tsx)で決める
  multifactor: {
    mode: "OPTIONAL",
    totp: true,
  },

  userAttributes: {
    preferredUsername: {
      mutable: true,
      required: false,
    },
  },
});
