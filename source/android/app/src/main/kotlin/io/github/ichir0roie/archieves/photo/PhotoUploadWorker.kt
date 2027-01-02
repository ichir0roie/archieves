package io.github.ichir0roie.archieves.photo

import android.content.Context
import androidx.work.BackoffPolicy
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingWorkPolicy
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkRequest
import androidx.work.WorkerParameters
import io.github.ichir0roie.archieves.ArchievesApplication
import io.github.ichir0roie.archieves.state.SessionState
import kotlinx.coroutines.flow.first
import java.util.concurrent.TimeUnit

/** 写真の送りの予約の名前。同じ名前の予約は一つだけ残る */
const val PHOTO_UPLOAD_WORK = "photo-upload"

/** これだけ続けて送れなければ、予約をやめる。次にアプリを開いたとき・ゲームを終了したときに予約し直す */
private const val MAX_RUN_ATTEMPTS = 8

/**
 * 終了したゲームの写真を送る仕事。アプリを閉じたあとも、電波のある所で OS が起こす。
 * 送るのは、画面から送るのと同じ Photos.upload(同じログイン・同じ API の口を使い、二重には送らない)
 */
class PhotoUploadWorker(
    context: Context,
    parameters: WorkerParameters,
) : CoroutineWorker(context, parameters) {
    override suspend fun doWork(): Result {
        val container = (applicationContext as? ArchievesApplication)?.container ?: return Result.success()
        val photos = container.photos ?: return Result.success()
        // 起こされた直後は、端末のログインを確かめている途中
        val session = container.session.state.first { it !is SessionState.Starting }
        // サインアウトしている間は送れない。入り直したときに、Photos.open が送り直す
        if (session !is SessionState.SignedIn) return Result.success()
        return when {
            photos.upload() -> Result.success()
            runAttemptCount + 1 >= MAX_RUN_ATTEMPTS -> Result.failure()
            else -> Result.retry()
        }
    }
}

/** 写真の送りを WorkManager に予約する。電波のある所でだけ動かし、送れなければ間を空けてやり直す */
class WorkManagerUploads(
    private val context: Context,
) : UploadScheduler {
    override fun schedule() {
        val request =
            OneTimeWorkRequestBuilder<PhotoUploadWorker>()
                .setConstraints(Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).build())
                .setBackoffCriteria(BackoffPolicy.EXPONENTIAL, WorkRequest.DEFAULT_BACKOFF_DELAY_MILLIS, TimeUnit.MILLISECONDS)
                .build()
        // 前の予約が送っている途中でも、送りかけの一枚は Photos.upload が送り終える
        WorkManager.getInstance(context).enqueueUniqueWork(PHOTO_UPLOAD_WORK, ExistingWorkPolicy.REPLACE, request)
    }
}
