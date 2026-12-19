plugins {
    alias(libs.plugins.android.library)
}

android {
    namespace = "japreader.core"
    compileSdk {
        version = release(37) { minorApiLevel = 2 }
    }
    buildToolsVersion = "37.0.0"
    defaultConfig {
        minSdk = 26
    }
    testOptions {
        unitTests.isIncludeAndroidResources = true
    }
}

dependencies {
    api(libs.kotlinx.serialization.json)
    implementation(libs.kuromoji.ipadic)
    testImplementation(libs.junit)
    testImplementation(libs.robolectric)
    testImplementation(libs.androidx.test.core)
}

// Core tests read testdata/ (tools/fetch-test-data.sh) and the exported Yomitan rules.
tasks.withType<Test>().configureEach {
    systemProperty("japreader.root", rootProject.projectDir.absolutePath)
    maxHeapSize = "3g"
    testLogging { events("passed", "skipped", "failed"); showStandardStreams = true }
}
