package io.github.ichir0roie.archieves.auth

import android.content.Context
import android.util.Log
import com.amplifyframework.auth.AuthException
import com.amplifyframework.auth.cognito.AWSCognitoAuthPlugin
import com.amplifyframework.auth.cognito.AWSCognitoAuthSession
import com.amplifyframework.auth.cognito.exceptions.service.CodeMismatchException
import com.amplifyframework.auth.cognito.exceptions.service.PasswordResetRequiredException
import com.amplifyframework.auth.cognito.exceptions.service.UserNotConfirmedException
import com.amplifyframework.auth.cognito.exceptions.service.UserNotFoundException
import com.amplifyframework.auth.exceptions.NotAuthorizedException
import com.amplifyframework.auth.exceptions.SessionExpiredException
import com.amplifyframework.auth.exceptions.SignedOutException
import com.amplifyframework.auth.result.AuthSignInResult
import com.amplifyframework.auth.result.step.AuthSignInStep
import com.amplifyframework.core.configuration.AmplifyOutputs
import com.amplifyframework.kotlin.core.Amplify
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonObject
import java.io.IOException

private const val TAG = "CognitoAuth"

/** Cognito のログイン(Amplify)。トークンの保存と取り直しは Amplify がする */
class CognitoAuth : Auth {
    override suspend fun isSignedIn(): Boolean =
        try {
            Amplify.Auth.fetchAuthSession().isSignedIn
        } catch (e: AuthException) {
            Log.w(TAG, "端末のログインを読めなかった", e)
            false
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
            failed(SignInFailure.FINISH_ON_WEB, e)
        } catch (e: PasswordResetRequiredException) {
            failed(SignInFailure.FINISH_ON_WEB, e)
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
            Amplify.addPlugin(AWSCognitoAuthPlugin())
            Amplify.configure(AmplifyOutputs.fromString(outputs.toString()), context)
            return CognitoAuth()
        }
    }
}
