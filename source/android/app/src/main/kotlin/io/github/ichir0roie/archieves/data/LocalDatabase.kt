package io.github.ichir0roie.archieves.data

import android.content.Context
import android.util.Log
import androidx.room3.AutoMigration
import androidx.room3.Dao
import androidx.room3.Database
import androidx.room3.Entity
import androidx.room3.Index
import androidx.room3.PrimaryKey
import androidx.room3.Query
import androidx.room3.Room
import androidx.room3.RoomDatabase
import androidx.room3.Upsert
import io.github.ichir0roie.archieves.core.score.ScoreDraft
import kotlinx.serialization.DeserializationStrategy
import kotlinx.serialization.SerializationException
import kotlinx.serialization.json.Json

private const val TAG = "LocalDatabase"

/** 入力の途中のゲーム。利用者ごとに一つ。中身は ScoreDraft の JSON(API へも丸ごと一度に送る形なので、表に分けない) */
@Entity(tableName = "drafts")
data class DraftRow(
    @PrimaryKey val userId: String,
    val json: String,
    val updatedAt: Long,
)

/** 設定・前回の選び方など、小さな値。name は StoreKey の名前 */
@Entity(
    tableName = "stored_values",
    primaryKeys = ["userId", "name"],
)
data class ValueRow(
    val userId: String,
    val name: String,
    val json: String,
)

/**
 * 写真モードで撮った写真の、送り終えるまでの控え。画像はファイルに置き(photo/PhotoStore.kt)、ここには
 * どのエンドの写真か・処理の結果・送りの進み具合だけを持つ。処理の設定と結果は JSON(画面で引く欄ではない)
 *
 * @property gameKey どのゲームの写真か(ScoreDraft.photoQueueKey)
 * @property endId 撮ったエンドの id。ゲームを終了したときに付け、付いた写真を送る。終了するまでは null
 * @property takenAt 撮った時刻(エポックからのミリ秒)。送る順
 * @property unreadable 写真を読めなかった(撮り直してもらう)。送らない
 * @property endMissing 送ろうとしたら、撮ったエンドがゴミ箱の中だった。ゲームを戻せば送れるので残す
 */
@Entity(
    tableName = "queued_photos",
    indices = [Index("userId", "gameKey")],
)
data class PhotoRow(
    @PrimaryKey val id: String,
    val userId: String,
    val gameKey: String,
    val roundIndex: Int,
    val endIndex: Int,
    val endId: Int?,
    val contentType: String,
    val takenAt: Long,
    val settingsJson: String,
    val analysisJson: String?,
    val analyzedWithJson: String?,
    val unreadable: Boolean,
    val endMissing: Boolean,
)

@Dao
interface PhotoDao {
    @Query("SELECT * FROM queued_photos WHERE userId = :userId ORDER BY takenAt, id")
    suspend fun photos(userId: String): List<PhotoRow>

    @Query("SELECT * FROM queued_photos WHERE id = :id")
    suspend fun photo(id: String): PhotoRow?

    /** どの利用者のものも。行の無くなった写真のファイルを片付けるときに使う */
    @Query("SELECT id FROM queued_photos")
    suspend fun ids(): List<String>

    @Upsert
    suspend fun put(row: PhotoRow)

    @Query("DELETE FROM queued_photos WHERE id = :id")
    suspend fun delete(id: String)

    @Query("DELETE FROM queued_photos WHERE userId = :userId")
    suspend fun deleteAll(userId: String)
}

@Dao
interface LocalDao {
    @Query("SELECT * FROM drafts WHERE userId = :userId")
    suspend fun draft(userId: String): DraftRow?

    @Upsert
    suspend fun putDraft(row: DraftRow)

    @Query("DELETE FROM drafts WHERE userId = :userId")
    suspend fun deleteDraft(userId: String)

    @Query("SELECT json FROM stored_values WHERE userId = :userId AND name = :name")
    suspend fun value(
        userId: String,
        name: String,
    ): String?

    @Upsert
    suspend fun putValue(row: ValueRow)

    @Query("DELETE FROM stored_values WHERE userId = :userId")
    suspend fun deleteValues(userId: String)
}

// バージョン 2 で queued_photos を足した。前の形(schemas の 1.json)との違いは表が増えただけなので、
// 移し替えは Room に作らせる。drafts には送っていないゲームが入っているので、作り直しにはしない
@Database(
    entities = [DraftRow::class, ValueRow::class, PhotoRow::class],
    version = 2,
    autoMigrations = [AutoMigration(from = 1, to = 2)],
)
abstract class LocalDatabase : RoomDatabase() {
    abstract fun dao(): LocalDao

    abstract fun photoDao(): PhotoDao

    companion object {
        fun open(context: Context): LocalDatabase = Room.databaseBuilder<LocalDatabase>(context, "archieves.db").build()
    }
}

class RoomLocalStore(
    database: LocalDatabase,
    private val now: () -> Long = System::currentTimeMillis,
) : LocalStore {
    private val dao = database.dao()
    private val photoDao = database.photoDao()

    // 後のバージョンが足した欄を、前のバージョンに戻したアプリでも読み飛ばせるようにする
    private val json = Json { ignoreUnknownKeys = true }

    override suspend fun loadDraft(userId: String): ScoreDraft? = dao.draft(userId)?.json?.let { decode(ScoreDraft.serializer(), it) }

    override suspend fun saveDraft(
        userId: String,
        draft: ScoreDraft,
    ) = dao.putDraft(DraftRow(userId, json.encodeToString(draft), now()))

    override suspend fun deleteDraft(userId: String) = dao.deleteDraft(userId)

    override suspend fun <T> load(
        userId: String,
        key: StoreKey<T>,
    ): T = dao.value(userId, key.name)?.let { decode(key.serializer, it) } ?: key.default()

    override suspend fun <T> save(
        userId: String,
        key: StoreKey<T>,
        value: T,
    ) = dao.putValue(ValueRow(userId, key.name, json.encodeToString(key.serializer, value)))

    override suspend fun clear(userId: String) {
        dao.deleteDraft(userId)
        dao.deleteValues(userId)
        // 画像のファイルは、行が無くなったものとして次に開いたときに片付く(photo/PhotoStore.kt の sweep)
        photoDao.deleteAll(userId)
    }

    /** 読めない行(決まりを変える前のアプリが書いたもの)は、無いものとして扱う */
    private fun <T> decode(
        serializer: DeserializationStrategy<T>,
        text: String,
    ): T? =
        try {
            json.decodeFromString(serializer, text)
        } catch (e: SerializationException) {
            Log.w(TAG, "端末の記録を読めなかった", e)
            null
        } catch (e: IllegalArgumentException) {
            Log.w(TAG, "端末の記録を読めなかった", e)
            null
        }
}
