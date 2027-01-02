import { CognitoJwtVerifier } from "aws-jwt-verify";

/** 確かめた ID トークンと、その利用者 */
export type VerifiedUser = {
  token: string;
  sub: string;
  username: string | null;
  email: string | null;
};

/** Cognito の ID トークンを確かめるもの。clientIds は、画面とアプリのクライアント */
export function createIdTokenVerifier(userPoolId: string, clientIds: string[]) {
  return CognitoJwtVerifier.create({
    userPoolId,
    tokenUse: "id",
    clientId: clientIds,
  });
}

export type IdTokenVerifier = ReturnType<typeof createIdTokenVerifier>;

/**
 * 署名・期限・クライアントが合わないトークンは null(サインインしていない扱い)。
 * 公開鍵の取得の失敗などもここに来るので、理由は残す
 */
export async function verifyIdToken(verifier: IdTokenVerifier, token: string): Promise<VerifiedUser | null> {
  try {
    const claims = await verifier.verify(token);
    return {
      token,
      sub: claims.sub,
      username: typeof claims["cognito:username"] === "string" ? claims["cognito:username"] : null,
      email: typeof claims.email === "string" ? claims.email : null,
    };
  } catch (e) {
    console.warn("Cognito のトークンを確かめられなかった", e);
    return null;
  }
}
