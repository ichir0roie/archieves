package io.github.ichir0roie.archieves.auth

/** local のログイン。Cognito を通さず、テスト用の API のモックの利用者になる */
class MockAuth : Auth {
    private var signedIn = true

    override suspend fun isSignedIn(): Boolean = signedIn

    // テスト用の API のモックの利用者(source/back の mock の sub)と同じ名前にしておく
    override suspend fun account(): Account? = if (signedIn) Account("local-dev-user", "local-dev-user@example.com") else null

    override suspend fun signIn(
        email: String,
        password: String,
    ): SignInResult {
        signedIn = true
        return SignInResult.Done
    }

    override suspend fun confirmCode(code: String): SignInResult = SignInResult.Done

    override suspend fun signOut() {
        signedIn = false
    }

    override suspend fun idToken(): String {
        if (!signedIn) throw SignInRequiredException()
        return "mock-token-local-dev-user"
    }

    override val twoFactor: TwoFactor? = null

    override val accounts: Accounts? = null

    // モックの利用者には、消す相手がいない
    override suspend fun deleteUser(): Boolean = true
}
