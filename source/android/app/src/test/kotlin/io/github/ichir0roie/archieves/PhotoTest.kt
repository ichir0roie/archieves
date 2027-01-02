package io.github.ichir0roie.archieves

import android.graphics.Bitmap
import android.graphics.Color
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.test.hasScrollAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.onAllNodesWithContentDescription
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onLast
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performScrollToNode
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.unit.dp
import androidx.room3.Room
import androidx.test.ext.junit.runners.AndroidJUnit4
import io.github.ichir0roie.archieves.core.score.InputMode
import io.github.ichir0roie.archieves.core.score.PhotoPhase
import io.github.ichir0roie.archieves.core.score.RoundSetup
import io.github.ichir0roie.archieves.core.score.ScoreDraft
import io.github.ichir0roie.archieves.core.vision.ANALYZER_VERSION
import io.github.ichir0roie.archieves.core.vision.AnalyzeOptions
import io.github.ichir0roie.archieves.data.LocalDatabase
import io.github.ichir0roie.archieves.data.START_SETUP
import io.github.ichir0roie.archieves.data.StartSetup
import io.github.ichir0roie.archieves.photo.AnalyzedPhoto
import io.github.ichir0roie.archieves.photo.CaptureError
import io.github.ichir0roie.archieves.photo.PhotoEnvironment
import io.github.ichir0roie.archieves.photo.PhotoPicker
import io.github.ichir0roie.archieves.photo.PhotoSource
import io.github.ichir0roie.archieves.photo.PhotoStore
import io.github.ichir0roie.archieves.photo.PhotoUnreadableException
import io.github.ichir0roie.archieves.photo.QueuedAnalysis
import io.github.ichir0roie.archieves.photo.QueuedEstimate
import io.github.ichir0roie.archieves.photo.QueuedPhoto
import io.github.ichir0roie.archieves.photo.analyzePhotoFile
import kotlinx.coroutines.launch
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.boolean
import kotlinx.serialization.json.double
import kotlinx.serialization.json.int
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.junit.After
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import java.io.ByteArrayOutputStream
import java.io.File
import kotlin.math.min

/** 自分の矢のノックの色。source/testdata の two-nock-colors・four-arrows の緑のノック */
private const val NOCK_GREEN = "#3cff28"

/** source/testdata の写真(1200x1600 の PNG)。テストは source/android/app で動く */
private fun fixture(name: String): ByteArray = File("../../testdata/photos/$name.png").readBytes()

/** 小さな JPEG(表示の画像の代わり) */
private fun smallJpeg(): ByteArray {
    val bitmap = Bitmap.createBitmap(64, 64, Bitmap.Config.ARGB_8888)
    bitmap.eraseColor(Color.rgb(90, 140, 90))
    return ByteArrayOutputStream().also { bitmap.compress(Bitmap.CompressFormat.JPEG, 80, it) }.toByteArray()
}

/** カメラ・写真の選択の代わり。next に入れた写真を、撮れた・選べた写真として渡す */
class FakePhotoSource(
    private val store: PhotoStore,
) : PhotoSource {
    /** 次に撮る・選ぶ写真。null なら、撮らずに戻った */
    var next: ByteArray? = null
    var taken = 0
    var picked = 0

    @Composable
    override fun rememberPicker(
        onPhoto: (File) -> Unit,
        onFailure: (CaptureError) -> Unit,
    ): PhotoPicker {
        val photo by rememberUpdatedState(onPhoto)
        return remember {
            object : PhotoPicker {
                private fun deliver() {
                    val bytes = next ?: return
                    photo(store.newCaptureFile().also { it.writeBytes(bytes) })
                }

                override fun takePhoto() {
                    taken += 1
                    deliver()
                }

                override fun pickImage() {
                    picked += 1
                    deliver()
                }
            }
        }
    }
}

/** API の EndPhotoRead */
private fun endPhoto(
    id: Int,
    endId: Int,
    status: String = "processed",
    estimates: String = "[]",
    alignment: String = "null",
): String {
    val processed = status == "processed"
    return """{"id":$id,"end_id":$endId,"status":"$status","width":1200,"height":1600,"rectified":$processed,
        "display_extent":${if (processed) "0.25" else "null"},"estimates":$estimates,"alignment_points":$alignment,
        "aligned_manually":false,"analyzer_version":${if (processed) "\"android-1\"" else "null"},"error":null,
        "created_at":"2026-12-27T10:00:00","processed_at":${if (processed) "\"2026-12-27T10:00:05\"" else "null"},
        "original_url":"photos/$id/file?kind=original",
        "display_url":${if (processed) "\"photos/$id/file?kind=display\"" else "null"}}"""
}

/** 写真を受け付けたときの応答(元の写真と表示の画像を送る先) */
private fun uploadStarted(
    id: Int,
    endId: Int,
    originalUrl: String = "photos/$id/file?key=o$id",
    displayUrl: String = "photos/$id/file?key=d$id",
) = """{"photo":${endPhoto(id, endId, status = "uploading")},"upload_url":"$originalUrl",
    "upload_headers":{"Content-Type":"image/png"},
    "display":{"display_key":"d$id","upload_url":"$displayUrl","upload_headers":{"Content-Type":"image/jpeg"}}}"""

/** 写真モードで撮ったゲーム 3 の点数表(エンドは 6・7。矢は 3 本 × 2 エンド) */
private fun photoSheet(points: List<String> = listOf(point(1, 11), point(2, 10), point(3, 9), point(4, 7), point(5, 4), point(6, 0))): String =
    points
        .foldIndexed(SHEET_3) { index, sheet, point -> sheet.replace("%${index + 1}", point) }
        .replace("\"has_photo\":false", "\"has_photo\":true")
        .replace("\"nock_color\":null", "\"nock_color\":\"$NOCK_GREEN\"")

/** 写真モードのテストの土台。写真の置き場はメモリの上の db とテスト用のフォルダ、カメラは偽物 */
abstract class PhotoHarness : AppHarness() {
    private val context = RuntimeEnvironment.getApplication()
    private val database = Room.inMemoryDatabaseBuilder<LocalDatabase>(context).build()
    val photoRoot = File(context.filesDir, "photos")
    val photoStore = PhotoStore(database.photoDao(), photoRoot)
    val camera = FakePhotoSource(photoStore)

    /** アプリを閉じたあとの送りを予約した回数 */
    var scheduled = 0

    /** 写真の処理。入れ替えなければ、本物の処理をする */
    var analyze: suspend (File, AnalyzeOptions) -> AnalyzedPhoto = ::analyzePhotoFile

    /** 処理に渡された設定 */
    val analyzed = mutableListOf<AnalyzeOptions>()

    val draft: ScoreDraft? get() = app.drafts.state.value.draft
    val queued: List<QueuedPhoto> get() = checkNotNull(app.photos).queue.queued.value

    /** 端末に残っている写真のフォルダ(撮りかけのファイルの置き場は除く) */
    val photoDirs: List<String> get() = photoRoot.listFiles().orEmpty().map { it.name }.filter { it != "capture" }

    init {
        photoEnvironment =
            PhotoEnvironment(
                store = photoStore,
                uploads = { scheduled += 1 },
                source = camera,
                cacheDir = File(context.cacheDir, "photos"),
                analyze = { file, options ->
                    synchronized(analyzed) { analyzed += options }
                    analyze(file, options)
                },
            )
    }

    @After
    fun closeDatabase() = database.close()

    /** 決めた結果を返す、処理の代わり */
    fun analyzeAs(
        estimates: List<QueuedEstimate> = listOf(QueuedEstimate(0.5, 0.5, 0.9)),
        rectified: Boolean = true,
    ) {
        val jpeg = smallJpeg()
        analyze = { _, options ->
            AnalyzedPhoto(
                analysis =
                    QueuedAnalysis(
                        analyzerVersion = ANALYZER_VERSION,
                        width = 1200,
                        height = 1600,
                        rectified = rectified,
                        displayExtent = if (rectified) 0.25 else null,
                        estimates = if (rectified) estimates else emptyList(),
                        alignmentPoints = options.alignment?.map { listOf(it.x, it.y) },
                    ),
                display = jpeg,
                preview = jpeg,
            )
        }
    }

    /** 画面を見ない条件を待つ。待つ間も、画面とメインのスレッドの処理を進める */
    fun wait(
        seconds: Int = 10,
        until: () -> Boolean,
    ) = compose.waitUntil(seconds * 1000L) {
        compose.waitForIdle()
        until()
    }

    fun shown(text: String): Boolean = compose.onAllNodesWithText(text).fetchSemanticsNodes().isNotEmpty()

    fun labelled(label: String): Boolean = compose.onAllNodesWithContentDescription(label).fetchSemanticsNodes().isNotEmpty()

    /** 前に始めたときの設定を入れておく(3 本 × 2 エンド × 1 ラウンド) */
    fun rememberSetup(
        inputMode: InputMode,
        nockColor: String? = NOCK_GREEN,
    ) {
        val round =
            RoundSetup(
                endSize = 3,
                roundSize = 2,
                gameSize = 1,
                nockColor = nockColor,
            )
        store.values[USER_ID to START_SETUP.name] = StartSetup(round, inputMode)
    }

    /** 写真モードのゲームを始める */
    fun startPhotoGame() {
        rememberSetup(InputMode.PHOTO)
        start()
        tap("ゲーム開始")
        see("ゲーム設定")
        tap("ゲーム開始")
        see("ラウンド 1/1")
    }

    /** 終了したゲームの保存と、エンド 6・7 の写真の受け付け・送り先・結果の書き込みの応答を決める */
    fun acceptUploads() {
        server.responses["PUT games/sheet"] = photoSheet()
        for ((id, endId) in listOf(11 to 6, 12 to 7)) {
            server.responses["POST ends/$endId/photo"] = uploadStarted(id, endId)
            server.responses["PUT photos/$id/file?key=o$id"] = ""
            server.responses["PUT photos/$id/file?key=d$id"] = ""
            server.responses["PUT photos/$id/analysis"] = endPhoto(id, endId)
        }
    }

    fun scrollTo(text: String) {
        compose.onNode(hasScrollAction()).performScrollToNode(hasText(text))
    }

    /** スコアの一覧から、ゲーム 3 の点数表を開く */
    fun openSheet() {
        start()
        tap("スコア")
        tap("27日")
        see("風が強かった")
    }

    fun json(text: String): JsonObject = Json.parseToJsonElement(text).jsonObject
}

/** 写真モード(撮影・推測・補正・写真の送り・元の写真の一覧・矢の色登録) */
@RunWith(AndroidJUnit4::class)
@Config(sdk = [36], qualifiers = JAPANESE)
class PhotoTest : PhotoHarness() {
    @Test
    fun `設定から写真モードで始めて撮ると、推測した矢が一度だけ入り、終了のあとに写真を送る`() {
        acceptUploads()
        rememberSetup(InputMode.TARGET)
        start()
        tap("ゲーム開始")
        see("ゲーム設定")
        compose.onNodeWithText("写真").performScrollTo()
        tap("写真")
        tap("ゲーム開始")
        see("ラウンド 1/1")
        see("撮影")
        see("このエンドの写真はまだありません")
        assertEquals(PhotoPhase.RECORD, draft?.photoPhase)
        screenshot("photo-empty-ja")

        // 撮ると端末で処理して、推測した矢を入れる(緑のノックが 4 本。エンドは 3 本まで)
        camera.next = fixture("four-arrows")
        tap("写真を撮る")
        wait(90) { draft?.points?.size == 3 }
        see("推測した矢 3 本")
        assertTrue(draft?.end?.hasPhoto == true)
        assertEquals(NOCK_GREEN, analyzed.single().nockColor)
        assertEquals(122.0, analyzed.single().targetDiameterCm)
        // 補正した写真を、的の後ろと隅の小さな絵に出す
        wait(30) { labelled("写真を大きく見る") }
        screenshot("photo-capture-ja")

        // 推測は一度だけ入れる。人が全部外したエンドには、押すまで入れ直さない
        repeat(3) { tapLabel("1本目の矢を外す") }
        compose.waitForIdle()
        assertEquals(0, draft?.points?.size)
        tap("推測した矢を入れる")
        assertEquals(3, draft?.points?.size)

        // 撮り直すと、前の写真とその推測で入れた矢を捨てる(緑のノックは 2 本)
        camera.next = fixture("two-nock-colors")
        tap("撮り直す")
        wait(90) { draft?.points?.size == 2 && shown("推測した矢 2/3 本") }
        assertEquals(1, queued.size)
        assertEquals(1, photoDirs.size)
        val estimated = checkNotNull(draft).points
        assertEquals(0.499, estimated.first().x ?: 0.0, 0.01)
        assertEquals(0.498, estimated.first().y ?: 0.0, 0.01)

        // 足りない矢は、的を押して足す
        compose.onNodeWithTag("target").performTouchInput {
            val diameter = min(width, height) - 24.dp.toPx() * 2
            down(Offset(width / 2f, height - 24.dp.toPx() - diameter * 0.2f))
            up()
        }
        assertEquals(3, draft?.points?.size)

        // 次のエンドへ進めて、そのまま撮る。写真は進めた先のエンドに付く
        camera.next = fixture("no-arrows")
        tap("次のエンドを撮る")
        wait(90) { draft?.endIndex == 1 && shown("矢を見つけられませんでした。的を押して入れてください") }
        assertEquals(listOf(0, 1), queued.map { it.endIndex })
        assertEquals(3, camera.taken)
        assertTrue(queued.all { it.endId == null })
        // まだ送らない
        assertFalse(server.paths.any { it.contains("photo") })

        tapLabel("終了")
        see("風が強かった")
        // 終了したら、撮ったエンドの id を付けて、撮った順に送る
        wait(30) { "PUT photos/12/analysis" in server.paths }
        wait { queued.isEmpty() && photoDirs.isEmpty() }
        assertEquals(1, scheduled)
        assertEquals(
            listOf(
                "POST ends/6/photo",
                "PUT photos/11/file?key=o11",
                "PUT photos/11/file?key=d11",
                "PUT photos/11/analysis",
                "POST ends/7/photo",
                "PUT photos/12/file?key=o12",
                "PUT photos/12/file?key=d12",
                "PUT photos/12/analysis",
            ),
            server.paths.filter { it.startsWith("POST ends/") || it.startsWith("PUT photos/") },
        )
        // 撮ったままの写真と、補正した表示の画像を送る
        val original = fixture("two-nock-colors")
        assertArrayEquals(original, server.uploads["PUT photos/11/file?key=o11"])
        val display = checkNotNull(server.uploads["PUT photos/11/file?key=d11"])
        val started = json(server.bodyOf("POST ends/6/photo"))
        assertEquals("image/png", started.getValue("content_type").jsonPrimitive.content)
        assertEquals(original.size, started.getValue("content_length").jsonPrimitive.int)
        assertEquals(display.size, started.getValue("display_content_length").jsonPrimitive.int)
        val written = json(server.bodyOf("PUT photos/11/analysis"))
        assertEquals("d11", written.getValue("display_key").jsonPrimitive.content)
        assertEquals(ANALYZER_VERSION, written.getValue("analyzer_version").jsonPrimitive.content)
        assertEquals(1200, written.getValue("width").jsonPrimitive.int)
        assertEquals(1600, written.getValue("height").jsonPrimitive.int)
        assertTrue(written.getValue("rectified").jsonPrimitive.boolean)
        assertEquals(0.25, written.getValue("display_extent").jsonPrimitive.double, 0.0)
        assertEquals(2, written.getValue("estimates").jsonArray.size)
        assertEquals(3, written.getValue("homography").jsonArray.size)
        assertEquals(JsonNull, written.getValue("alignment_points"))
        assertEquals(0, json(server.bodyOf("PUT photos/12/analysis")).getValue("estimates").jsonArray.size)

        // 記録には、推測した矢と足した矢が入っている
        val ends =
            json(server.bodyOf("PUT games/sheet"))
                .getValue("rounds")
                .jsonArray
                .single()
                .jsonObject
                .getValue("ends")
                .jsonArray
        assertEquals(listOf(3, 0), ends.map { it.jsonObject.getValue("points").jsonArray.size })
    }

    @Test
    fun `読めない写真は撮り直してもらい、終了しても送らない`() {
        acceptUploads()
        startPhotoGame()
        // 画像でないファイルは、置かずに断る
        camera.next = "写真ではない".toByteArray()
        tap("写真を選ぶ")
        see("写真を読み込めませんでした")
        assertEquals(1, camera.picked)
        assertTrue(queued.isEmpty())
        assertFalse(draft?.end?.hasPhoto == true)

        // 置けたが処理で読めなかった写真は、撮り直してもらう
        analyze = { _, _ -> throw PhotoUnreadableException("壊れた写真") }
        camera.next = fixture("no-target")
        tap("写真を撮る")
        see("写真を読めませんでした。撮り直してください")
        see("撮り直す")
        assertTrue(queued.single().unreadable)
        screenshot("photo-unreadable-ja")

        // 的を見つけられなかった写真は、隅に出して手で入れてもらう
        analyzeAs(rectified = false)
        tap("撮り直す")
        see("的を見つけられませんでした。撮り直すか、「的を合わせる」で的を手で合わせてください")
        assertEquals(0, draft?.points?.size)

        // 読めなかった写真に戻して終了すると、写真は捨てる
        analyze = { _, _ -> throw PhotoUnreadableException("壊れた写真") }
        tap("撮り直す")
        see("写真を読めませんでした。撮り直してください")
        tapLabel("終了")
        see("風が強かった")
        wait { queued.isEmpty() && photoDirs.isEmpty() }
        assertFalse(server.paths.any { it.startsWith("POST ends/") })
    }

    @Test
    fun `圏外で送れなかった写真は端末に残り、次の機会に署名付きの送り先へ送る`() {
        acceptUploads()
        server.responses["POST ends/6/photo"] =
            uploadStarted(11, 6, "https://storage.test/original-11?sig=1", "https://storage.test/display-11?sig=2")
        server.responses["PUT https://storage.test/original-11?sig=1"] = ""
        server.responses["PUT https://storage.test/display-11?sig=2"] = ""
        server.unreachable += "POST ends/6/photo"
        analyzeAs()
        startPhotoGame()
        camera.next = fixture("no-target")
        tap("写真を撮る")
        wait { draft?.points?.size == 1 }
        see("推測した矢 1/3 本")

        tapLabel("終了")
        see("風が強かった")
        // 送れなかったことを出し、写真は端末に残す。アプリを閉じても送れるよう、予約もしてある
        see("写真を送れませんでした(残り 1 枚)。電波のある所で送り直します")
        screenshot("photo-upload-status-ja")
        assertEquals(6, queued.single().endId)
        assertEquals(1, photoDirs.size)
        assertEquals(1, scheduled)

        // 電波が戻ったら、予約した仕事が同じ口から送る
        server.unreachable.clear()
        app.scope.launch { checkNotNull(app.photos).upload() }
        wait { "PUT photos/11/analysis" in server.paths }
        wait { queued.isEmpty() && photoDirs.isEmpty() }
        assertFalse(shown("写真を送れませんでした(残り 1 枚)。電波のある所で送り直します"))
        // 置き場の署名付き URL へは、ログインを付けずに直に送る(FakeServer が確かめる)
        assertArrayEquals(fixture("no-target"), server.uploads["PUT https://storage.test/original-11?sig=1"])
        assertNotNull(server.uploads["PUT https://storage.test/display-11?sig=2"])
    }

    @Test
    fun `撮ったエンドがゴミ箱の中なら、戻すまで端末で待たせる`() {
        acceptUploads()
        // 受け付けが 404 を返す(エンドがゴミ箱の中)
        server.responses.remove("POST ends/6/photo")
        analyzeAs()
        startPhotoGame()
        camera.next = fixture("no-target")
        tap("写真を撮る")
        wait { draft?.points?.size == 1 }
        tapLabel("終了")
        see("風が強かった")
        wait { queued.singleOrNull()?.endMissing == true }
        // 待たせている写真は、送り待ちの数に出さない
        compose.waitForIdle()
        assertFalse(shown("写真を送っています(残り 1 枚)。アプリを閉じても、続きを送ります"))
        assertFalse(shown("写真を送れませんでした(残り 1 枚)。電波のある所で送り直します"))

        // ゲームをゴミ箱から戻したら、送り直す
        server.responses["POST ends/6/photo"] = uploadStarted(11, 6)
        app.notifyGamesChanged()
        wait { "PUT photos/11/analysis" in server.paths }
        wait { queued.isEmpty() && photoDirs.isEmpty() }
    }

    @Test
    fun `入力の途中のゲームを捨てると、撮った写真も消える`() {
        analyzeAs()
        startPhotoGame()
        camera.next = fixture("no-target")
        tap("写真を撮る")
        wait { draft?.points?.size == 1 }
        assertEquals(1, photoDirs.size)

        tapLabel("閉じる")
        see("入力の途中のゲームがあります")
        tap("捨てる")
        see("入力の途中のゲームを捨てますか？ 入れた矢は戻せません")
        compose.onAllNodesWithText("捨てる").onLast().performClick()
        wait { queued.isEmpty() && photoDirs.isEmpty() }
        assertNull(draft)
    }

    @Test
    fun `ゲームの設定でノックの色を変えると、端末の写真を処理し直す`() {
        analyzeAs()
        startPhotoGame()
        camera.next = fixture("no-target")
        tap("写真を撮る")
        wait { draft?.points?.size == 1 }
        assertEquals(listOf<String?>(NOCK_GREEN), analyzed.map { it.nockColor })

        app.drafts.applySetup(checkNotNull(draft).gameSetup.copy(nockColor = "#ff7800"))
        wait { analyzed.size == 2 && queued.single().analyzedWith?.nockColor == "#ff7800" }
        assertEquals("#ff7800", analyzed.last().nockColor)
        // 推測を入れ終えたエンドの矢は、処理し直しても変えない
        assertEquals(1, draft?.points?.size)
    }

    @Test
    fun `写真を見て補正すると、置き場の写真を的に敷き、直した矢を送る`() {
        server.responses["games/3/sheet"] = photoSheet()
        server.responses["PUT games/sheet"] = photoSheet()
        server.responses["games/3/photos"] =
            "[${endPhoto(11, 6, estimates = """[{"x":0.5,"y":0.5,"confidence":0.9}]""")},${endPhoto(12, 7, status = "uploading")}]"
        server.files["photos/11/file?kind=display"] = smallJpeg()
        openSheet()
        scrollTo("写真を見て補正する")
        tap("写真を見て補正する")
        see("ラウンド 1/1")
        see("補正")
        assertEquals(PhotoPhase.REVIEW, draft?.photoPhase)
        // 最初のエンドから、送り終えた写真を的の後ろに敷いて出す。保存した矢は、推測で入れ直さない
        wait { labelled("写真を大きく見る") }
        see("推測した矢 1/3 本")
        assertEquals(3, draft?.points?.size)
        assertTrue("photos/11/file?kind=display" in server.paths)
        screenshot("photo-review-ja")

        // 写真を大きく見る
        tapLabel("写真を大きく見る")
        wait { compose.onAllNodesWithTag("photo-viewer").fetchSemanticsNodes().isNotEmpty() }
        screenshotWithWindows("photo-viewer-ja")
        // 記入の画面にも「閉じる」があるので、写真の方は印で押す
        compose.onNodeWithTag("photo-viewer-close").performClick()

        tapLabel("3本目の矢を外す")
        tapLabel("終了")
        see("風が強かった")
        val ends =
            json(server.bodyOf("PUT games/sheet"))
                .getValue("rounds")
                .jsonArray
                .single()
                .jsonObject
                .getValue("ends")
                .jsonArray
        assertEquals(listOf(2, 3), ends.map { it.jsonObject.getValue("points").jsonArray.size })
        // 補正では撮らないので、送る写真は無い
        assertFalse(server.paths.any { it.startsWith("POST ends/") })
    }

    @Test
    fun `的を手で合わせ直すと、置き場の写真を処理し直して、推測し直した矢で置き換える`() {
        // source/testdata の photos.json で、四本の矢を見つける 4 点
        val alignment = "[[0.5151398052152057,0.3580101319509897],[0.6470578599043313,0.46726091016316107]," +
            "[0.5134051282051282,0.5771807692307692],[0.3817167353884416,0.4586773512664441]]"
        val realigned = """[{"x":0.62,"y":0.45,"confidence":0.7},{"x":0.5,"y":0.5,"confidence":0.7}]"""
        server.responses["games/3/sheet"] = photoSheet()
        server.responses["games/3/photos"] = "[${endPhoto(11, 6, alignment = alignment)}]"
        server.files["photos/11/file?kind=display"] = smallJpeg()
        server.files["photos/11/file?kind=original"] = fixture("four-arrows")
        server.responses["POST photos/11/display"] =
            """{"display_key":"d11b","upload_url":"photos/11/file?key=d11b","upload_headers":{"Content-Type":"image/jpeg"}}"""
        server.responses["PUT photos/11/file?key=d11b"] = ""
        server.responses["PUT photos/11/analysis"] = endPhoto(11, 6, estimates = realigned, alignment = alignment)
        openSheet()
        scrollTo("写真を見て補正する")
        tap("写真を見て補正する")
        see("補正")
        tap("的を合わせる")
        // 元の写真を読んで、前に合わせた 4 点から始める
        wait(30) { compose.onAllNodesWithTag("alignment-frame").fetchSemanticsNodes().isNotEmpty() }
        see("保存して補正し直す")
        screenshotWithWindows("photo-alignment-ja")
        // 点の無い所をなぞると全体が動く。行って戻れば、4 点は元のまま
        compose.onNodeWithTag("alignment-frame").performTouchInput {
            down(Offset(20f, 20f))
            moveBy(Offset(40f, 30f))
            moveBy(Offset(-40f, -30f))
            up()
        }

        tap("保存して補正し直す")
        // 矢が入っているエンドでは、置き換えるかを聞く
        see("合わせ直した的で推測し直した矢で、このエンドの矢を置き換えますか?")
        tap("置き換える")
        wait(120) { "PUT photos/11/analysis" in server.paths }
        wait { draft?.points?.size == 2 }
        assertEquals(listOf(0.5, 0.62), checkNotNull(draft).points.mapNotNull { it.x }.sorted())
        // 端末で処理し直した結果と、作り直した表示の画像を送る
        val written = json(server.bodyOf("PUT photos/11/analysis"))
        assertEquals("d11b", written.getValue("display_key").jsonPrimitive.content)
        assertEquals(4, written.getValue("estimates").jsonArray.size)
        val sent = written.getValue("alignment_points").jsonArray.map { point -> point.jsonArray.map { it.jsonPrimitive.double } }
        assertEquals(0.515, sent[0][0], 0.005)
        assertEquals(0.358, sent[0][1], 0.005)
        assertEquals(NOCK_GREEN, analyzed.single().nockColor)
        val display = checkNotNull(server.uploads["PUT photos/11/file?key=d11b"])
        assertEquals(display.size, json(server.bodyOf("POST photos/11/display")).getValue("content_length").jsonPrimitive.int)
        // 合わせ終えたら、入力の画面に戻る
        see("推測した矢 2/3 本")
    }

    @Test
    fun `元の写真の一覧を出し、結果の無い写真は端末で処理して書く`() {
        analyzeAs()
        server.responses["games/3/sheet"] = photoSheet()
        server.responses["games/3/photos"] = "[${endPhoto(11, 6)},${endPhoto(12, 7, status = "uploading")}]"
        server.files["photos/11/file?kind=display"] = smallJpeg()
        server.files["photos/11/file?kind=original"] = fixture("four-arrows")
        server.files["photos/12/file?kind=original"] = fixture("no-target")
        server.files["photos/12/file?kind=display"] = smallJpeg()
        server.responses["POST photos/12/display"] =
            """{"display_key":"d12","upload_url":"photos/12/file?key=d12","upload_headers":{"Content-Type":"image/jpeg"}}"""
        server.responses["PUT photos/12/file?key=d12"] = ""
        server.responses["PUT photos/12/analysis"] = endPhoto(12, 7)
        openSheet()
        scrollTo("元の写真")
        tap("元の写真")
        see("ラウンド 1 エンド 1")
        see("ラウンド 1 エンド 2")
        // 元の写真は送ったが結果の無い写真(別の端末で撮ったなど)は、ここで処理して結果を書く
        wait(30) { "PUT photos/12/analysis" in server.paths }
        assertEquals("d12", json(server.bodyOf("PUT photos/12/analysis")).getValue("display_key").jsonPrimitive.content)
        assertEquals(NOCK_GREEN, analyzed.single().nockColor)
        wait { "photos/11/file?kind=display" in server.paths && "photos/12/file?kind=display" in server.paths }
        assertFalse(shown("まだ処理していません"))
        compose.waitForIdle()
        screenshot("photo-list-ja")

        // 押すと、元の写真を画面いっぱいに出す
        tap("ラウンド 1 エンド 1")
        wait(30) { compose.onAllNodesWithTag("photo-viewer").fetchSemanticsNodes().isNotEmpty() }
        assertTrue("photos/11/file?kind=original" in server.paths)
        screenshotWithWindows("photo-original-ja")
        tapLabel("閉じる")
        see("ラウンド 1 エンド 2")
    }

    @Test
    fun `写真の無いゲームの点数表は、写真を読みに行かない`() {
        openSheet()
        compose.waitForIdle()
        assertFalse("games/3/photos" in server.paths)
        assertFalse(shown("元の写真"))
        assertFalse(shown("写真を見て補正する"))
    }

    @Test
    fun `写真が置き場に一枚も無ければ、一覧は無いことを出す`() {
        server.responses["games/3/sheet"] = photoSheet()
        server.responses["games/3/photos"] = "[]"
        openSheet()
        scrollTo("元の写真")
        tap("元の写真")
        see("このゲームには写真がありません")
    }

    @Test
    fun `矢の色登録で、押したノックの色を登録して写真モードを始める`() {
        rememberSetup(InputMode.PHOTO, nockColor = null)
        start()
        tap("ゲーム開始")
        see("ゲーム設定")
        compose.onNodeWithText("写真モードで始めるには、先に「矢の色登録」でノックの色を登録してください").performScrollTo()
        see("写真モードで始めるには、先に「矢の色登録」でノックの色を登録してください")
        compose.onNodeWithText("矢の色登録").performScrollTo()
        tap("矢の色登録")
        see("自分の矢のノックが写るように、矢の写真を撮ってください")
        screenshotWithWindows("photo-nock-start-ja")

        camera.next = fixture("two-nock-colors")
        tap("矢を撮る")
        wait(30) { compose.onAllNodesWithTag("nock-frame").fetchSemanticsNodes().isNotEmpty() }
        see("押した所の色が、ここに並びます")

        /** 写真の (x, y)(px)を押す。写真は枠に収めて出ている */
        fun press(
            x: Float,
            y: Float,
        ) {
            compose.onNodeWithTag("nock-frame").performTouchInput {
                val scale = min(width / 1200f, height / 1600f)
                val at = Offset((width - 1200 * scale) / 2 + x * scale, (height - 1600 * scale) / 2 + y * scale)
                down(at)
                up()
            }
        }
        // 緑のノックを二本押す(source/testdata の photos.json の nockSamples の所)
        press(687.2f, 970.7f)
        see("1 か所の平均を登録します")
        press(621.6f, 1057.3f)
        see("2 か所の平均を登録します")
        // 橙のノックを押し間違えたら、印をもう一度押して消す
        press(782.0f, 931.5f)
        see("3 か所の平均を登録します")
        screenshotWithWindows("photo-nock-ja")
        press(782.0f, 931.5f)
        see("2 か所の平均を登録します")
        // 拡大しても、全体に戻せる
        tapLabel("拡大する")
        tap("全体")

        tap("登録")
        wait { labelled("登録したノックの色 $NOCK_GREEN") }
        assertFalse(shown("写真モードで始めるには、先に「矢の色登録」でノックの色を登録してください"))
        tap("ゲーム開始")
        see("ラウンド 1/1")
        assertEquals(NOCK_GREEN, draft?.sheet?.nockColor)
        assertEquals(PhotoPhase.RECORD, draft?.photoPhase)
    }
}

/** 英語・暗い画面・大きな文字でも崩れないこと */
@RunWith(AndroidJUnit4::class)
@Config(sdk = [36], qualifiers = ENGLISH_DARK, fontScale = 1.5f)
class PhotoDarkTest : PhotoHarness() {
    @Test
    fun `暗い画面・大きな文字でも、撮影と的を合わせる画面が収まる`() {
        analyzeAs(
            estimates = listOf(QueuedEstimate(0.5, 0.5, 0.9), QueuedEstimate(0.42, 0.6, 0.8)),
        )
        rememberSetup(InputMode.PHOTO)
        start()
        tap("Start game")
        tap("Start game")
        see("No photo for this end yet")
        screenshot("photo-empty-en-dark")
        camera.next = fixture("four-arrows")
        tap("Take a photo")
        wait { draft?.points?.size == 2 }
        see("2/3 arrows estimated")
        wait { labelled("View photo larger") }
        screenshot("photo-capture-en-dark")

        tap("Align target")
        wait(30) { compose.onAllNodesWithTag("alignment-frame").fetchSemanticsNodes().isNotEmpty() }
        screenshotWithWindows("photo-alignment-en-dark")
        tap("Cancel")
        see("Retake")
    }
}
