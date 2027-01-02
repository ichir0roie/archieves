package io.github.ichir0roie.archieves.auth

import android.content.Context
import android.util.Base64
import android.util.Log
import com.amplifyframework.auth.AuthException
import com.amplifyframework.auth.AuthUserAttributeKey
import com.amplifyframework.auth.MFAType
import com.amplifyframework.auth.cognito.AWSCognitoAuthPlugin
import com.amplifyframework.auth.cognito.AWSCognitoAuthSession
import com.amplifyframework.auth.cognito.MFAPreference
import com.amplifyframework.auth.cognito.UserMFAPreference
import com.amplifyframework.auth.cognito.exceptions.service.CodeExpiredException
import com.amplifyframework.auth.cognito.exceptions.service.CodeMismatchException
import com.amplifyframework.auth.cognito.exceptions.service.EnableSoftwareTokenMFAException
import com.amplifyframework.auth.cognito.exceptions.service.FailedAttemptsLimitExceededException
import com.amplifyframework.auth.cognito.exceptions.service.InvalidParameterException
import com.amplifyframework.auth.cognito.exceptions.service.InvalidPasswordException
import com.amplifyframework.auth.cognito.exceptions.service.LimitExceededException
import com.amplifyframework.auth.cognito.exceptions.service.PasswordResetRequiredException
import com.amplifyframework.auth.cognito.exceptions.service.TooManyRequestsException
import com.amplifyframework.auth.cognito.exceptions.service.UserNotConfirmedException
import com.amplifyframework.auth.cognito.exceptions.service.UserNotFoundException
import com.amplifyframework.auth.cognito.exceptions.service.UsernameExistsException
import com.amplifyframework.auth.exceptions.NotAuthorizedException
import com.amplifyframework.auth.exceptions.SessionExpiredException
import com.amplifyframework.auth.exceptions.SignedOutException
import com.amplifyframework.auth.options.AuthSignUpOptions
import com.amplifyframework.auth.result.AuthSignInResult
import com.amplifyframework.auth.result.step.AuthSignInStep
import com.amplifyframework.core.configuration.AmplifyOutputs
import com.amplifyframework.kotlin.core.Amplify
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonObject
import java.io.IOException
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException
import kotlin.coroutines.suspendCoroutine

private const val TAG = "CognitoAuth"

// 認証アプリに出る発行元の名前。Web(lib/text の appName)と同じにする
private const val TOTP_ISSUER = "Archieves"

/**
 * Cognito のログイン(Amplify)。トークンの保存と取り直しは Amplify がする
 *
 * @param plugin 二段階認証の設定の読み書きは Amplify.Auth に無く、Cognito のプラグインにだけある
 */
class CognitoAuth(
    private val plugin: AWSCognitoAuthPlugin,
) : Auth {
    override suspend fun isSignedIn(): Boolean =
        try {
            Amplify.Auth.fetchAuthSession().isSignedIn
        } catch (e: AuthException) {
            Log.w(TAG, "端末のログインを読めなかった", e)
            false
        }

    override suspend fun account(): Account? =
        try {
            Account(Amplify.Auth.getCurrentUser().userId, email().orEmpty())
        } catch (e: AuthException) {
            Log.w(TAG, "端末のログインを読めなかった", e)
            null
        }

    /** 端末に残っている ID トークンの中のメールアドレス。圏外でも読める。読めなければ null */
    private suspend fun email(): String? =
        try {
            val token = (Amplify.Auth.fetchAuthSession() as AWSCognitoAuthSession).userPoolTokensResult.value?.idToken
            val payload = token?.split(".")?.getOrNull(1)?.let { Base64.decode(it, Base64.URL_SAFE) }
            payload?.let { (Json.parseToJsonElement(it.decodeToString()) as? JsonObject)?.get("email") as? JsonPrimitive }?.content
        } catch (e: AuthException) {
            Log.w(TAG, "ID トークンを読めなかった", e)
            null
        } catch (e: IllegalArgumentException) {
            // Base64・JSON として読めないトークン
            Log.w(TAG, "ID トークンを読めなかった", e)
            null
        }

    override suspend fun signIn(
        email: String,
        password: String,
    ): SignInResult =
        try {
            // 期限が切れたログインは Amplify の中では残っていて、そのままだと入り直しを断られる
            if (isSignedIn()) Amplify.Auth.signOut()
            Amplify.Auth.signIn(email.trim(), password).toResult()
        } catch (e: NotAuthorizedException) {
            failed(SignInFailure.BAD_CREDENTIALS, e)
        } catch (e: UserNotFoundException) {
            failed(SignInFailure.BAD_CREDENTIALS, e)
        } catch (e: UserNotConfirmedException) {
            failed(SignInFailure.NOT_CONFIRMED, e)
        } catch (e: PasswordResetRequiredException) {
            failed(SignInFailure.RESET_REQUIRED, e)
        } catch (e: AuthException) {
            failed(SignInFailure.UNAVAILABLE, e)
        }

    override suspend fun confirmCode(code: String): SignInResult =
        try {
            Amplify.Auth.confirmSignIn(code.trim()).toResult()
        } catch (e: CodeMismatchException) {
            failed(SignInFailure.BAD_CODE, e)
        } catch (e: NotAuthorizedException) {
            failed(SignInFailure.CODE_SESSION_EXPIRED, e)
        } catch (e: AuthException) {
            failed(SignInFailure.UNAVAILABLE, e)
        }

    override suspend fun signOut() {
        Amplify.Auth.signOut()
    }

    override suspend fun idToken(): String {
        val session =
            try {
                Amplify.Auth.fetchAuthSession() as AWSCognitoAuthSession
            } catch (e: AuthException) {
                throw IOException("ログインの状態を読めなかった", e)
            }
        val tokens = session.userPoolTokensResult
        tokens.value?.idToken?.let { return it }
        when (val error = tokens.error) {
            is SignedOutException, is SessionExpiredException, is NotAuthorizedException ->
                throw SignInRequiredException(error)
            // 圏外など。ログインは残っているので、通信の失敗として扱う
            else -> throw IOException("ID トークンを取れなかった", error)
        }
    }

    override val twoFactor: TwoFactor = CognitoTwoFactor()

    override suspend fun deleteUser(): Boolean =
        try {
            Amplify.Auth.deleteUser()
            true
        } catch (e: AuthException) {
            Log.w(TAG, "利用者を消せなかった", e)
            false
        }

    override val accounts: Accounts = CognitoAccounts()

    private inner class CognitoAccounts : Accounts {
        override suspend fun create(
            email: String,
            password: String,
        ): AccountResult =
            account("アカウントを作れなかった") {
                val address = email.trim()
                val options = AuthSignUpOptions.builder().userAttribute(AuthUserAttributeKey.email(), address).build()
                Amplify.Auth.signUp(address, password, options)
            }

        override suspend fun confirm(
            email: String,
            code: String,
        ): AccountResult = account("アカウントを確かめられなかった") { Amplify.Auth.confirmSignUp(email.trim(), code.trim()) }

        override suspend fun resendCode(email: String): AccountResult =
            account("確認のコードを送り直せなかった") { Amplify.Auth.resendSignUpCode(email.trim()) }

        override suspend fun requestReset(email: String): AccountResult =
            account("パスワードを作り直すコードを送れなかった") { Amplify.Auth.resetPassword(email.trim()) }

        override suspend fun reset(
            email: String,
            code: String,
            newPassword: String,
        ): AccountResult = account("パスワードを作り直せなかった") { Amplify.Auth.confirmResetPassword(email.trim(), newPassword, code.trim()) }

        private suspend fun account(
            what: String,
            call: suspend () -> Unit,
        ): AccountResult =
            try {
                call()
                AccountResult.DONE
            } catch (e: AuthException) {
                Log.w(TAG, what, e)
                when (e) {
                    is UsernameExistsException -> AccountResult.EMAIL_TAKEN
                    is InvalidPasswordException -> AccountResult.BAD_PASSWORD
                    // メールアドレスの形でない。パスワードの長さは、送る前に画面が確かめる
                    is InvalidParameterException -> AccountResult.BAD_EMAIL
                    is CodeMismatchException -> AccountResult.BAD_CODE
                    is CodeExpiredException -> AccountResult.CODE_EXPIRED
                    is LimitExceededException, is TooManyRequestsException, is FailedAttemptsLimitExceededException ->
                        AccountResult.TOO_MANY
                    else -> AccountResult.FAILED
                }
            }
    }

    private inner class CognitoTwoFactor : TwoFactor {
        override suspend fun isEnabled(): Boolean? =
            try {
                mfaPreference().enabled?.contains(MFAType.TOTP) == true
            } catch (e: AuthException) {
                Log.w(TAG, "二段階認証の設定を読めなかった", e)
                null
            }

        override suspend fun startSetup(): TwoFactorSetup? =
            try {
                val details = Amplify.Auth.setUpTOTP()
                val uri = details.getSetupURI(TOTP_ISSUER, email() ?: details.username)
                TwoFactorSetup(details.sharedSecret, uri.toString())
            } catch (e: AuthException) {
                Log.w(TAG, "二段階認証の設定を始められなかった", e)
                null
            }

        override suspend fun enable(code: String): TwoFactorResult =
            try {
                Amplify.Auth.verifyTOTPSetup(code.trim())
                updateTotp(MFAPreference.PREFERRED)
                TwoFactorResult.DONE
            } catch (e: CodeMismatchException) {
                wrongCode(e)
            } catch (e: EnableSoftwareTokenMFAException) {
                wrongCode(e)
            } catch (e: AuthException) {
                Log.w(TAG, "二段階認証を有効にできなかった", e)
                TwoFactorResult.FAILED
            }

        override suspend fun disable(): Boolean =
            try {
                updateTotp(MFAPreference.DISABLED)
                true
            } catch (e: AuthException) {
                Log.w(TAG, "二段階認証を無効にできなかった", e)
                false
            }

        private fun wrongCode(cause: AuthException): TwoFactorResult {
            Log.w(TAG, "二段階認証のコードが違う", cause)
            return TwoFactorResult.WRONG_CODE
        }
    }

    private suspend fun mfaPreference(): UserMFAPreference =
        suspendCoroutine { continuation ->
            plugin.fetchMFAPreference(
                { continuation.resume(it) },
                { continuation.resumeWithException(it) },
            )
        }

    private suspend fun updateTotp(totp: MFAPreference): Unit =
        suspendCoroutine { continuation ->
            plugin.updateMFAPreference(
                sms = null,
                totp = totp,
                email = null,
                onSuccess = { continuation.resume(Unit) },
                onError = { continuation.resumeWithException(it) },
            )
        }

    private fun AuthSignInResult.toResult(): SignInResult =
        when {
            isSignedIn -> SignInResult.Done
            nextStep.signInStep == AuthSignInStep.CONFIRM_SIGN_IN_WITH_TOTP_CODE -> SignInResult.CodeRequired
            else -> SignInResult.Failed(SignInFailure.FINISH_ON_WEB)
        }

    private fun failed(
        reason: SignInFailure,
        cause: AuthException,
    ): SignInResult {
        Log.w(TAG, "ログインできなかった: $reason", cause)
        return SignInResult.Failed(reason)
    }

    companion object {
        /** アプリの起動ごとに一度だけ呼べる */
        fun configure(
            context: Context,
            region: String,
            userPoolId: String,
            clientId: String,
        ): CognitoAuth {
            val outputs =
                buildJsonObject {
                    put("version", "1")
                    putJsonObject("auth") {
                        put("aws_region", region)
                        put("user_pool_id", userPoolId)
                        put("user_pool_client_id", clientId)
                    }
                }
            val plugin = AWSCognitoAuthPlugin()
            Amplify.addPlugin(plugin)
            Amplify.configure(AmplifyOutputs.fromString(outputs.toString()), context)
            return CognitoAuth(plugin)
        }
    }
}
