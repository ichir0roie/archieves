package io.github.ichir0roie.archieves

import android.app.Application
import android.content.Intent
import androidx.compose.ui.test.onAllNodesWithText
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

private const val DELETED_GAMES =
    """[{"recorded_at":"2026-12-01","game_size":1,"bow_type":"recurve","arrow_diameter_mm":5,"all_in":false,
    "backfilled":false,"nock_color":null,"fletch_color":null,"place":null,"venue":null,"weather":null,
    "wind_speed":null,"wind_direction":null,"user_id":1,"id":8,"match_id":null,"deleted_at":"2026-12-30"}]"""

/** スコアの一覧(あとから入力・月の開閉・公開 URL の共有)と、ゴミ箱 */
@RunWith(AndroidJUnit4::class)
@Config(sdk = [36], qualifiers = JAPANESE)
class ScoreLogTest : AppHarness() {
    private fun openLog() {
        start()
        tap("スコア")
        see("2026年")
    }

    private fun gone(text: String) {
        compose.waitUntil(10_000) { compose.onAllNodesWithText(text).fetchSemanticsNodes().isEmpty() }
    }

    @Test
    fun `あとから入力は、日付を選んでゲーム設定へ進む`() {
        openLog()
        tapLabel("あとから入力")
        screenshotWithWindows("score-log-backfill-ja")
        tap("次へ")
        see("あとから入力: 2027/01/02 の記録")
    }

    @Test
    fun `月を押すと、その月のゲームを畳む`() {
        openLog()
        see("27日")
        tap("12月")
        gone("27日")
        see("3日")
        tap("12月")
        see("27日")
    }

    @Test
    fun `スコアを全体公開していれば、月のゲームの公開 URL を共有できる`() {
        server.responses["users/me"] = server.responses.getValue("users/me").replace(""""score_visibility":"private"""", """"score_visibility":"public"""")
        openLog()
        tapLabel("12月のスコアの公開URLを共有")
        val chooser = shadowOf(ApplicationProvider.getApplicationContext<Application>()).nextStartedActivity
        assertEquals(Intent.ACTION_CHOOSER, chooser.action)
        val send = checkNotNull(chooser.getParcelableExtra(Intent.EXTRA_INTENT, Intent::class.java))
        assertEquals("https://example.com/score-share?ids=3,2", send.getStringExtra(Intent.EXTRA_TEXT))
        screenshot("score-log-share-ja")
    }

    @Test
    fun `公開していなければ、共有のボタンを出さない`() {
        openLog()
        see("12月")
        assertTrue(compose.onAllNodesWithText("12月のスコアの公開URLを共有").fetchSemanticsNodes().isEmpty())
        assertNull(shadowOf(ApplicationProvider.getApplicationContext<Application>()).nextStartedActivity)
    }

    @Test
    fun `ゴミ箱のゲームを戻すと、一覧から外れる`() {
        server.responses["trash/games?skip=0&limit=50"] = DELETED_GAMES
        server.responses["POST games/8/restore"] = DELETED_GAMES.trim('[', ']').replace(""""deleted_at":"2026-12-30"""", """"deleted_at":null""")
        openLog()
        tapLabel("ゴミ箱")
        see("2026/12/01")
        see("削除日 2026/12/30")
        screenshot("trash-ja")
        tap("戻す")
        see("削除したゲームはありません")
        assertTrue("POST games/8/restore" in server.paths)
    }

    @Test
    fun `戻せなかったら、知らせて一覧に残す`() {
        server.responses["trash/games?skip=0&limit=50"] = DELETED_GAMES
        openLog()
        tapLabel("ゴミ箱")
        tap("戻す")
        see("戻せませんでした。見つかりませんでした。消されたか、見られない設定になっています")
        see("2026/12/01")
    }

    @Test
    fun `ゴミ箱が空`() {
        server.responses["trash/games?skip=0&limit=50"] = "[]"
        openLog()
        tapLabel("ゴミ箱")
        see("削除したゲームはありません")
    }
}
