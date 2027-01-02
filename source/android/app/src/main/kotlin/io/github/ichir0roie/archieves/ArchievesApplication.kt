package io.github.ichir0roie.archieves

import android.app.Application
import io.github.ichir0roie.archieves.api.ArchievesApi
import io.github.ichir0roie.archieves.auth.Auth
import io.github.ichir0roie.archieves.auth.CognitoAuth
import io.github.ichir0roie.archieves.auth.MockAuth
import io.ktor.client.engine.okhttp.OkHttp

class ArchievesApplication : Application() {
    lateinit var auth: Auth
        private set
    lateinit var api: ArchievesApi
        private set

    override fun onCreate() {
        super.onCreate()
        check(BuildConfig.SITE_URL.isNotEmpty()) {
            "つなぐ先が無い。.claude/scripts/android-environment.sh を回してからビルドし直す"
        }
        auth =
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
        api = ArchievesApi(OkHttp.create(), BuildConfig.SITE_URL, auth::idToken)
    }
}
