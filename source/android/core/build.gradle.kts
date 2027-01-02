plugins {
    alias(libs.plugins.kotlin.jvm)
    alias(libs.plugins.kotlin.serialization)
}

// Android の部品に依らないモジュール。iOS を再開するときに Kotlin Multiplatform へ変えて共有するので、
// main では android.*・java.* を使わない
java {
    sourceCompatibility = JavaVersion.VERSION_17
    targetCompatibility = JavaVersion.VERSION_17
}

kotlin {
    explicitApi()
    compilerOptions {
        jvmTarget = org.jetbrains.kotlin.gradle.dsl.JvmTarget.JVM_17
        allWarningsAsErrors = true
    }
}

dependencies {
    testImplementation(libs.junit)
    testImplementation(libs.kotlinx.serialization.json)
}

// Web と同じ結果になるかを確かめるデータ
val testdata = rootProject.layout.projectDirectory.dir("../testdata")
tasks.test {
    inputs.dir(testdata).withPathSensitivity(PathSensitivity.RELATIVE)
    systemProperty("archieves.testdata", testdata.asFile.canonicalPath)
}
