import com.android.build.api.dsl.ManagedVirtualDevice
import com.android.build.api.dsl.ApplicationProductFlavor
import org.jetbrains.kotlin.gradle.dsl.JvmTarget
import java.util.Properties

plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.androidx.room)
    alias(libs.plugins.ksp)
    alias(libs.plugins.kotlin.compose)
    alias(libs.plugins.kotlin.serialization)
}

/**
 * つなぐ先。.claude/scripts/android-environment.sh が environments/<環境>.properties に書き出す(git には入れない)。
 * ファイルが無くてもビルドは通し(CI は値を持たない)、起動したときに知らせて止める
 */
fun ApplicationProductFlavor.environmentFields(name: String) {
    val text = providers.fileContents(rootProject.layout.projectDirectory.file("environments/$name.properties")).asText
    val values = Properties().apply { text.orNull?.let { load(it.reader()) } }
    for (field in listOf("SITE_URL", "COGNITO_REGION", "COGNITO_USER_POOL_ID", "COGNITO_CLIENT_ID")) {
        buildConfigField("String", field, "\"${values.getProperty(field).orEmpty()}\"")
    }
    buildConfigField("boolean", "MOCK_AUTH", "false")
}

android {
    namespace = "io.github.ichir0roie.archieves"
    compileSdk {
        version =
            release(37) {
                minorApiLevel = 1
            }
    }

    defaultConfig {
        applicationId = "io.github.ichir0roie.archieves"
        minSdk = 26
        targetSdk = 36
        versionCode = 1
        versionName = "0.1.0"
        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
    }

    // つなぐ先ごとに別のアプリにする(docs/apps/delivery.md の「環境」)。名前とアイコンの色は src/<環境>/res
    flavorDimensions += "environment"
    productFlavors {
        create("local") {
            // Android Studio で開いたとき、はじめに選ばれるものにする
            isDefault = true
            dimension = "environment"
            applicationIdSuffix = ".local"
            versionNameSuffix = "-local"
            // テスト用の API に直につなぐ。端末からは adb reverse で届く(.claude/docs/android.md)
            buildConfigField("String", "SITE_URL", "\"http://127.0.0.1:8081\"")
            for (field in listOf("COGNITO_REGION", "COGNITO_USER_POOL_ID", "COGNITO_CLIENT_ID")) {
                buildConfigField("String", field, "\"\"")
            }
            buildConfigField("boolean", "MOCK_AUTH", "true")
        }
        create("dev") {
            dimension = "environment"
            applicationIdSuffix = ".dev"
            versionNameSuffix = "-dev"
            environmentFields("dev")
        }
        create("prod") {
            dimension = "environment"
            environmentFields("prod")
        }
    }

    buildTypes {
        release {
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"), "proguard-rules.pro")
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
        // Amplify が要る
        isCoreLibraryDesugaringEnabled = true
    }

    buildFeatures {
        buildConfig = true
        compose = true
    }

    lint {
        warningsAsErrors = true
        abortOnError = true
        // 新しいバージョンが出ただけで、関係の無いプルリクを落とさない
        disable += setOf("AndroidGradlePluginVersion", "GradleDependency", "NewerVersionAvailable", "OldTargetApi")
    }

    testOptions {
        unitTests {
            isIncludeAndroidResources = true
            all {
                it.systemProperty("robolectric.graphicsMode", "NATIVE")
                it.systemProperty("robolectric.pixelCopyRenderMode", "hardware")
                it.systemProperty("roborazzi.test.record", "true")
            }
        }
        managedDevices {
            allDevices {
                // 対応する古い OS の側を、軽いイメージ(ATD)のうち一番古い API 30 で確かめる
                create<ManagedVirtualDevice>("api30") {
                    device = "Pixel 2"
                    apiLevel = 30
                    systemImageSource = "aosp-atd"
                    // 付けないと x86 のイメージを選ぶ。そちらだけ別のライセンスへの同意が要る
                    require64Bit = true
                    testedAbi = "x86_64"
                }
            }
        }
    }
}

// 使わない組み合わせは作らない。local は配らず、prod は配る形でだけ動かす
androidComponents {
    beforeVariants { variant ->
        val name = variant.flavorName to variant.buildType
        if (name == "local" to "release" || name == "prod" to "debug") variant.enable = false
    }
}

// 端末の db の形。バージョンを上げるときの移し替えを、ここに残した前の形から作る
room3 {
    schemaDirectory("$projectDir/schemas")
}

kotlin {
    compilerOptions {
        jvmTarget = JvmTarget.JVM_17
        allWarningsAsErrors = true
    }
}

dependencies {
    implementation(project(":core"))
    implementation(platform(libs.androidx.compose.bom))
    implementation(libs.androidx.activity.compose)
    implementation(libs.androidx.compose.material.icons)
    implementation(libs.androidx.compose.material3)
    implementation(libs.androidx.core.ktx)
    implementation(libs.androidx.exifinterface)
    implementation(libs.androidx.lifecycle.viewmodel.compose)
    implementation(libs.androidx.lifecycle.viewmodel.navigation3)
    implementation(libs.androidx.navigation3.runtime)
    implementation(libs.androidx.navigation3.ui)
    implementation(libs.androidx.room.runtime)
    implementation(libs.androidx.work.runtime)
    implementation(libs.amplify.auth.cognito)
    implementation(libs.amplify.core.kotlin)
    implementation(libs.ktor.client.content.negotiation)
    implementation(libs.ktor.client.core)
    implementation(libs.ktor.client.okhttp)
    implementation(libs.kotlinx.serialization.json)
    implementation(libs.ktor.serialization.kotlinx.json)
    implementation(libs.play.services.code.scanner)
    implementation(libs.zxing.core)
    coreLibraryDesugaring(libs.desugar.jdk.libs)
    ksp(libs.androidx.room.compiler)

    testImplementation(platform(libs.androidx.compose.bom))
    testImplementation(libs.androidx.compose.ui.test.junit4)
    testImplementation(libs.androidx.test.ext.junit)
    testImplementation(libs.androidx.work.testing)
    testImplementation(libs.junit)
    testImplementation(libs.kotlinx.coroutines.test)
    testImplementation(libs.ktor.client.mock)
    testImplementation(libs.robolectric)
    testImplementation(libs.roborazzi)
    testImplementation(libs.roborazzi.compose)

    androidTestImplementation(platform(libs.androidx.compose.bom))
    androidTestImplementation(libs.androidx.compose.ui.test.junit4)
    androidTestImplementation(libs.androidx.test.ext.junit)
    androidTestImplementation(libs.androidx.test.runner)
    debugImplementation(libs.androidx.compose.ui.test.manifest)
}
