package io.github.ichir0roie.archieves

import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.performTextReplacement
import androidx.test.ext.junit.runners.AndroidJUnit4
import io.github.ichir0roie.archieves.auth.AccountResult
import io.github.ichir0roie.archieves.auth.Accounts
import io.github.ichir0roie.archieves.auth.SignInFailure
import io.github.ichir0roie.archieves.auth.SignInResult
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config

private const val EMAIL = "archer@example.com"
private const val PASSWORD = "correct horse battery"

/** 呼ばれたことを覚え、決めておいた結果を返す */
private class FakeAccounts : Accounts {
    val calls = mutableListOf<String>()
    var created = AccountResult.DONE
    var code = "246810"

    override suspend fun create(
        email: String,
        password: String,
    ): AccountResult {
        calls += "create $email $password"
        return created
    }

    override suspend fun confirm(
        email: String,
        code: String,
    ): AccountResult {
        calls += "confirm $email $code"
        return if (code == this.code) AccountResult.DONE else AccountResult.BAD_CODE
    }

    override suspend fun resendCode(email: String): AccountResult {
        calls += "resend $email"
        return AccountResult.DONE
    }

    override suspend fun requestReset(email: String): AccountResult {
        calls += "request-reset $email"
        return AccountResult.DONE
    }

    override suspend fun reset(
        email: String,
        code: String,
        newPassword: String,
    ): AccountResult {
        calls += "reset $email $code $newPassword"
        return if (code == this.code) AccountResult.DONE else AccountResult.CODE_EXPIRED
    }
}

/** アカウントの作成と、パスワードの作り直し */
@RunWith(AndroidJUnit4::class)
@Config(sdk = [36], qualifiers = JAPANESE)
class SignInTest : AppHarness() {
    private val accounts = FakeAccounts()
    private val signIns = mutableListOf<Pair<String, String>>()

    private fun startSignedOut(onSignIn: (String, String) -> SignInResult = { _, _ -> SignInResult.Done }) {
        start(
            FakeAuth(
                signedIn = false,
                onSignIn = { email, password ->
                    signIns += email to password
                    onSignIn(email, password)
                },
                accounts = accounts,
            ),
        )
        see("サインイン")
    }

    @Test
    fun `アカウントを作り、メールのコードで確かめて入る`() {
        startSignedOut()
        tap("アカウントを作る")
        see("アカウントの作成")
        see("12 文字以上")
        compose.onNodeWithText("メールアドレス").performTextInput(" $EMAIL ")
        compose.onNodeWithText("パスワード").performTextInput("short")
        // 短いパスワードは送らない
        compose.onNodeWithText("アカウントを作る").assertIsNotEnabled()
        compose.onNodeWithText("パスワード").performTextReplacement(PASSWORD)
        screenshot("sign-up-ja")
        tap("アカウントを作る")

        see("$EMAIL に届いた確認コードを入れてください")
        compose.onNodeWithText("確認コード").performTextInput("000000")
        tap("確認する")
        see("コードが違います")
        tap("コードを送り直す")
        see("コードを送り直しました")
        compose.onNodeWithText("確認コード").performTextReplacement("246810")
        screenshot("sign-up-confirm-ja")
        tap("確認する")

        // 確かめたら、入れ直さずにそのまま入る
        see("ゲーム開始")
        assertEquals(
            listOf("create $EMAIL $PASSWORD", "confirm $EMAIL 000000", "resend $EMAIL", "confirm $EMAIL 246810"),
            accounts.calls,
        )
        assertEquals(listOf(EMAIL to PASSWORD), signIns)
    }

    @Test
    fun `もうあるメールアドレスでは作れない`() {
        accounts.created = AccountResult.EMAIL_TAKEN
        startSignedOut()
        tap("アカウントを作る")
        compose.onNodeWithText("メールアドレス").performTextInput(EMAIL)
        compose.onNodeWithText("パスワード").performTextInput(PASSWORD)
        tap("アカウントを作る")
        see("このメールアドレスのアカウントは、もうあります。サインインしてください")
        // 入れたメールアドレスを持ったまま、サインインに戻れる
        tap("サインインに戻る")
        see(EMAIL)
        compose.onNodeWithText("サインイン").assertIsNotEnabled()
    }

    @Test
    fun `パスワードを忘れたら、メールのコードで作り直して入る`() {
        startSignedOut()
        tap("パスワードを忘れた")
        see("パスワードの作り直し")
        compose.onNodeWithText("メールアドレス").performTextInput(EMAIL)
        tap("コードを送る")

        see("$EMAIL に届いたコードと、新しいパスワードを入れてください")
        compose.onNodeWithText("確認コード").performTextInput("111111")
        compose.onNodeWithText("新しいパスワード").performTextInput(PASSWORD)
        screenshot("password-reset-ja")
        tap("パスワードを変える")
        see("コードの期限が切れました。送り直してください")
        tap("コードを送り直す")
        see("コードを送り直しました")
        compose.onNodeWithText("確認コード").performTextReplacement("246810")
        compose.onNodeWithText("パスワードを変える").assertIsEnabled()
        tap("パスワードを変える")

        see("ゲーム開始")
        assertEquals(
            listOf(
                "request-reset $EMAIL",
                "reset $EMAIL 111111 $PASSWORD",
                "request-reset $EMAIL",
                "reset $EMAIL 246810 $PASSWORD",
            ),
            accounts.calls,
        )
        assertEquals(listOf(EMAIL to PASSWORD), signIns)
    }

    @Test
    fun `確認していないアカウントでサインインすると、確認から続ける`() {
        var confirmed = false
        startSignedOut { _, _ -> if (confirmed) SignInResult.Done else SignInResult.Failed(SignInFailure.NOT_CONFIRMED) }
        compose.onNodeWithText("メールアドレス").performTextInput(EMAIL)
        compose.onNodeWithText("パスワード").performTextInput(PASSWORD)
        compose.onNodeWithText("サインイン").performClick()

        see("$EMAIL に届いた確認コードを入れてください")
        assertEquals(listOf("resend $EMAIL"), accounts.calls)
        confirmed = true
        compose.onNodeWithText("確認コード").performTextInput("246810")
        tap("確認する")
        see("ゲーム開始")
        assertEquals(listOf(EMAIL to PASSWORD, EMAIL to PASSWORD), signIns)
    }

    @Test
    fun `パスワードを無効にされていたら、作り直しへ送る`() {
        startSignedOut { _, password -> if (password == PASSWORD) SignInResult.Done else SignInResult.Failed(SignInFailure.RESET_REQUIRED) }
        compose.onNodeWithText("メールアドレス").performTextInput(EMAIL)
        compose.onNodeWithText("パスワード").performTextInput("old password 123")
        compose.onNodeWithText("サインイン").performClick()

        see("$EMAIL に届いたコードと、新しいパスワードを入れてください")
        compose.onNodeWithText("確認コード").performTextInput("246810")
        compose.onNodeWithText("新しいパスワード").performTextInput(PASSWORD)
        tap("パスワードを変える")
        see("ゲーム開始")
        assertEquals(listOf("request-reset $EMAIL", "reset $EMAIL 246810 $PASSWORD"), accounts.calls)
    }

    @Test
    fun `アカウントを作れないログイン(手元のモック)では、入口を出さない`() {
        start(FakeAuth(signedIn = false))
        see("サインイン")
        compose.onAllNodesWithText("アカウントを作る").assertCountEquals(0)
        compose.onAllNodesWithText("パスワードを忘れた").assertCountEquals(0)
        see("利用規約")
    }
}
