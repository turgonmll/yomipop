plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.compose)
}

// One app, YomiPop: the reader plus lookup from any app (popup, tile, auto-popup).
android {
    namespace = "japreader.app"
    compileSdk {
        version = release(37) { minorApiLevel = 2 }
    }
    buildToolsVersion = "37.0.0"
    defaultConfig {
        applicationId = "japreader.app"
        minSdk = 26
        targetSdk = 36
        versionCode = 5
        versionName = "0.4.0"
    }
    buildTypes {
        // What install.sh builds: shrunk and optimised (Compose is much smoother than
        // in a debug build). Signed here with the local debug key; install.sh then signs it
        // with the YomiPop release key when this computer has it (see install.sh).
        release {
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"), "proguard-rules.pro")
            signingConfig = signingConfigs.getByName("debug")
        }
    }
    packaging {
        // Kuromoji's two jars carry the same notice files; keep one copy.
        resources.pickFirsts += listOf("META-INF/CONTRIBUTORS.md", "META-INF/LICENSE.md", "META-INF/NOTICE.md")
    }
    buildFeatures {
        compose = true
    }
}

dependencies {
    implementation(project(":core"))
    implementation(platform(libs.compose.bom))
    implementation(libs.compose.ui)
    implementation(libs.compose.material3)
    implementation(libs.compose.icons)
    testImplementation(libs.junit)
    testImplementation(libs.robolectric)
    implementation(libs.activity.compose)
    implementation(libs.kotlinx.coroutines.android)
}
