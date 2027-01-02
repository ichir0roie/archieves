package io.github.ichir0roie.archieves.auth

/** local のログイン。Cognito を通さず、テスト用の API のモックの利用者になる */
class MockAuth : Auth {
    private var signedIn = true

    override suspend fun isSignedIn(): Boolean = signedIn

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
}
