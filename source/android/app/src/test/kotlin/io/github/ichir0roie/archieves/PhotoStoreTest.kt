package io.github.ichir0roie.archieves

import android.content.ContentValues
import android.content.Context
import android.database.sqlite.SQLiteDatabase
import android.os.Looper
import androidx.room3.Room
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.work.Configuration
import androidx.work.ListenableWorker
import androidx.work.NetworkType
import androidx.work.WorkInfo
import androidx.work.WorkManager
import androidx.work.testing.SynchronousExecutor
import androidx.work.testing.TestListenableWorkerBuilder
import androidx.work.testing.WorkManagerTestInitHelper
import io.github.ichir0roie.archieves.core.score.InputMode
import io.github.ichir0roie.archieves.core.score.RoundSetup
import io.github.ichir0roie.archieves.core.score.ScoreDraft
import io.github.ichir0roie.archieves.data.LocalDatabase
import io.github.ichir0roie.archieves.data.RoomLocalStore
import io.github.ichir0roie.archieves.data.START_SETUP
import io.github.ichir0roie.archieves.data.StartSetup
import io.github.ichir0roie.archieves.photo.AnalysisSettings
import io.github.ichir0roie.archieves.photo.PHOTO_UPLOAD_WORK
import io.github.ichir0roie.archieves.photo.PhotoStore
import io.github.ichir0roie.archieves.photo.PhotoUploadWorker
import io.github.ichir0roie.archieves.photo.QueuedAnalysis
import io.github.ichir0roie.archieves.photo.QueuedEstimate
import io.github.ichir0roie.archieves.photo.QueuedPhoto
import io.github.ichir0roie.archieves.photo.WorkManagerUploads
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import java.io.File
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit

private const val SCHEMAS = "schemas/io.github.ichir0roie.archieves.data.LocalDatabase"

/** 写真の置き場(Room の行とファイル)・db の移し替え・送りの予約 */
@RunWith(AndroidJUnit4::class)
@Config(sdk = [36])
class PhotoStoreTest {
    private val context: Context = ApplicationProvider.getApplicationContext()

    private fun photo(
        id: String,
        userId: String = USER_ID,
        endId: Int? = null,
    ) = QueuedPhoto(
        id = id,
        userId = userId,
        gameKey = "client-key-1",
        roundIndex = 0,
        endIndex = 1,
        endId = endId,
        contentType = "image/jpeg",
        takenAt = 1_000,
        settings = AnalysisSettings(nockColor = "#3cff28", targetDiameterCm = 122.0),
    )

    /** バージョン 1 のアプリが作った db を、書き出してある形(schemas の 1.json)のとおりに作る */
    private fun createVersion1(name: String): SQLiteDatabase {
        val schema =
            Json
                .parseToJsonElement(File("$SCHEMAS/1.json").readText())
                .jsonObject
                .getValue("database")
                .jsonObject
        val file = context.getDatabasePath(name)
        checkNotNull(file.parentFile).mkdirs()
        val database = SQLiteDatabase.openOrCreateDatabase(file, null)
        for (entity in schema.getValue("entities").jsonArray) {
            val table = entity.jsonObject.getValue("tableName").jsonPrimitive.content
            database.execSQL(entity.jsonObject.getValue("createSql").jsonPrimitive.content.replace("\${TABLE_NAME}", table))
        }
        for (query in schema.getValue("setupQueries").jsonArray) {
            database.execSQL(query.jsonPrimitive.content)
        }
        database.version = 1
        return database
    }

    @Test
    fun `バージョン 1 の db を開いても、入力の途中のゲームと設定が残る`() =
        runBlocking {
            val draft =
                ScoreDraft.start(
                    clientKey = "client-key-1",
                    setup = RoundSetup(endSize = 3, roundSize = 2, gameSize = 1),
                    inputMode = InputMode.TARGET,
                    today = "2027-01-02",
                )
            val setup = StartSetup(RoundSetup(endSize = 3, nockColor = "#3cff28"), InputMode.PHOTO)
            createVersion1("migrate.db").use { old ->
                old.insertOrThrow(
                    "drafts",
                    null,
                    ContentValues().apply {
                        put("userId", USER_ID)
                        put("json", Json.encodeToString(draft))
                        put("updatedAt", 123L)
                    },
                )
                old.insertOrThrow(
                    "stored_values",
                    null,
                    ContentValues().apply {
                        put("userId", USER_ID)
                        put("name", START_SETUP.name)
                        put("json", Json.encodeToString(START_SETUP.serializer, setup))
                    },
                )
            }

            val database = Room.databaseBuilder<LocalDatabase>(context, "migrate.db").build()
            try {
                val store = RoomLocalStore(database)
                assertEquals(draft, store.loadDraft(USER_ID))
                assertEquals(123L, database.dao().draft(USER_ID)?.updatedAt)
                assertEquals(setup, store.load(USER_ID, START_SETUP))
                // 足した表に、写真を置ける
                val photos = PhotoStore(database.photoDao(), File(context.filesDir, "migrated-photos"))
                val captured = photos.newCaptureFile().also { it.writeBytes(byteArrayOf(1, 2, 3)) }
                photos.add(photo("p1"), captured)
                assertEquals(listOf("p1"), photos.list(USER_ID).map { it.id })
            } finally {
                database.close()
            }
            // 移し替えたあとの形は、書き出してあるバージョン 2 の形と同じ
            val expected =
                Json
                    .parseToJsonElement(File("$SCHEMAS/2.json").readText())
                    .jsonObject
                    .getValue("database")
                    .jsonObject
                    .getValue("identityHash")
                    .jsonPrimitive
                    .content
            SQLiteDatabase.openDatabase(context.getDatabasePath("migrate.db").path, null, SQLiteDatabase.OPEN_READONLY).use { migrated ->
                assertEquals(2, migrated.version)
                migrated.rawQuery("SELECT identity_hash FROM room_master_table", null).use { cursor ->
                    assertTrue(cursor.moveToFirst())
                    assertEquals(expected, cursor.getString(0))
                }
            }
        }

    @Test
    fun `写真の行とファイルを置き、書き換え、消せる`() =
        runBlocking {
            val database = Room.inMemoryDatabaseBuilder<LocalDatabase>(context).build()
            val root = File(context.filesDir, "store-photos")
            val photos = PhotoStore(database.photoDao(), root)
            try {
                val captured = photos.newCaptureFile().also { it.writeBytes(byteArrayOf(1, 2, 3)) }
                photos.add(photo("p1"), captured)
                assertFalse(captured.exists())
                assertArrayEquals(byteArrayOf(1, 2, 3), photos.original("p1").readBytes())

                // 処理の結果と画像を足す
                val analysis =
                    QueuedAnalysis(
                        analyzerVersion = "android-1",
                        width = 1200,
                        height = 1600,
                        rectified = true,
                        displayExtent = 0.25,
                        homography = listOf(listOf(1.0, 0.0, 0.0), listOf(0.0, 1.0, 0.0), listOf(0.0, 0.0, 1.0)),
                        estimates = listOf(QueuedEstimate(0.5, 0.5, 0.9)),
                    )
                photos.update("p1", display = byteArrayOf(4), preview = byteArrayOf(5)) {
                    it.copy(analysis = analysis, analyzedWith = it.settings, endId = 6)
                }
                val stored = checkNotNull(photos.get("p1"))
                assertEquals(analysis, stored.analysis)
                assertTrue(stored.isAnalysisCurrent())
                assertTrue(stored.isWaitingToSend)
                assertArrayEquals(byteArrayOf(4), photos.display("p1").readBytes())
                assertArrayEquals(byteArrayOf(5), photos.preview("p1").readBytes())
                // ゲームの設定が変われば、処理し直す
                assertFalse(stored.isAnalysisCurrent(stored.settings.copy(nockColor = "#ff7800")))

                // 消えた写真は、書き戻さない
                photos.delete("p1")
                assertNull(photos.update("p1", display = byteArrayOf(6)) { it.copy(unreadable = true) })
                assertNull(photos.get("p1"))
                assertFalse(File(root, "p1").exists())

                // アカウントを消すと行が消え、残ったファイルは次に開いたときに片付ける。古い撮りかけも捨てる
                photos.add(photo("p2", endId = 7), photos.newCaptureFile().also { it.writeBytes(byteArrayOf(7)) })
                photos.add(photo("p3", userId = "user-2"), photos.newCaptureFile().also { it.writeBytes(byteArrayOf(8)) })
                val stale = photos.newCaptureFile().also { it.writeBytes(byteArrayOf(9)) }
                val fresh = photos.newCaptureFile().also { it.writeBytes(byteArrayOf(9)) }
                RoomLocalStore(database).clear(USER_ID)
                assertTrue(photos.list(USER_ID).isEmpty())
                photos.sweep(now = stale.lastModified() + 2)
                assertTrue(stale.exists())
                stale.setLastModified(stale.lastModified() - 25L * 60 * 60 * 1000)
                photos.sweep(now = fresh.lastModified() + 2)
                assertFalse(File(root, "p2").exists())
                assertTrue(photos.original("p3").exists())
                assertFalse(stale.exists())
                assertTrue(fresh.exists())
            } finally {
                database.close()
            }
        }

    @Test
    fun `写真の送りは、電波のある所で動く一つの予約にまとまる`() {
        WorkManagerTestInitHelper.initializeTestWorkManager(
            context,
            Configuration.Builder().setExecutor(SynchronousExecutor()).build(),
        )
        val uploads = WorkManagerUploads(context)
        uploads.schedule()
        uploads.schedule()

        val works = WorkManager.getInstance(context).getWorkInfosForUniqueWork(PHOTO_UPLOAD_WORK).get()
        val waiting = works.filter { !it.state.isFinished }
        assertEquals(1, waiting.size)
        // 電波が無い間は、動かさずに待たせる
        assertEquals(WorkInfo.State.ENQUEUED, waiting.single().state)
        assertEquals(NetworkType.CONNECTED, waiting.single().constraints.requiredNetworkType)
    }

    @Test
    fun `予約した仕事は、送る写真が無ければそのまま終える`() {
        val worker = TestListenableWorkerBuilder<PhotoUploadWorker>(context).build()
        // アプリの処理はメインのスレッドで進むので、仕事は別のスレッドで待たせ、こちらでメインを回す
        val executor = Executors.newSingleThreadExecutor()
        try {
            val result = executor.submit<ListenableWorker.Result> { runBlocking { worker.doWork() } }
            val deadline = System.currentTimeMillis() + 20_000
            while (!result.isDone && System.currentTimeMillis() < deadline) {
                shadowOf(Looper.getMainLooper()).idle()
                Thread.sleep(10)
            }
            assertEquals(ListenableWorker.Result.success(), result.get(1, TimeUnit.SECONDS))
        } finally {
            executor.shutdownNow()
        }
    }
}
