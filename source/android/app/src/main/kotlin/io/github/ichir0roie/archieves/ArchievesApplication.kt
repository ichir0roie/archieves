package io.github.ichir0roie.archieves

import android.app.Application
import io.github.ichir0roie.archieves.api.ArchievesApi
import io.github.ichir0roie.archieves.auth.CognitoAuth
import io.github.ichir0roie.archieves.auth.MockAuth
import io.github.ichir0roie.archieves.data.LocalDatabase
import io.github.ichir0roie.archieves.data.RoomLocalStore
import io.github.ichir0roie.archieves.photo.PhotoEnvironment
import io.github.ichir0roie.archieves.photo.PhotoStore
import io.github.ichir0roie.archieves.photo.WorkManagerUploads
import io.github.ichir0roie.archieves.ui.photo.SystemPhotoSource
import io.ktor.client.engine.okhttp.OkHttp
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import java.io.File

class ArchievesApplication : Application() {
    lateinit var container: AppContainer
        private set

    override fun onCreate() {
        super.onCreate()
        check(BuildConfig.SITE_URL.isNotEmpty()) {
            "つなぐ先が無い。.claude/scripts/android-environment.sh を回してからビルドし直す"
        }
        val auth =
            if (BuildConfig.MOCK_AUTH) {
                MockAuth()
            } else {
                CognitoAuth.configure(
                    context = this,
                    region = BuildConfig.COGNITO_REGION,
                    userPoolId = BuildConfig.COGNITO_USER_POOL_ID,
                    clientId = BuildConfig.COGNITO_CLIENT_ID,
                )
            }
        val database = LocalDatabase.open(this)
        // 送る前の写真は、OS が空きを作るために消すキャッシュには置かない
        val photoStore = PhotoStore(database.photoDao(), File(filesDir, "photos"))
        container =
            AppContainer(
                auth = auth,
                api = ArchievesApi(OkHttp.create(), BuildConfig.SITE_URL, auth::idToken),
                store = RoomLocalStore(database),
                // 一つの処理が落ちても、ほかを止めない
                scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate),
                photoEnvironment =
                    PhotoEnvironment(
                        store = photoStore,
                        uploads = WorkManagerUploads(this),
                        source = SystemPhotoSource(photoStore),
                        cacheDir = File(cacheDir, "photos"),
                    ),
            )
    }
}
