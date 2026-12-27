plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.android)
    alias(libs.plugins.kotlin.compose)
}

// A release is signed with a key that isn't in this repository: GitHub's build gets it from the repository's secrets.
// Without it (a fork, or your own machine) Android's debug key signs the app. It runs, but can't update a release.
val releaseKey = System.getenv("AWO_KEYSTORE")?.takeIf { it.isNotBlank() }

android {
    namespace = "app.awo"
    compileSdk = 36

    defaultConfig {
        applicationId = "app.awo"
        minSdk = 34          // Android 14
        targetSdk = 36
        versionCode = providers.gradleProperty("awo.version").get().toInt()
        versionName = "0.1.$versionCode"
        buildConfigField("long", "BUILT", "${System.currentTimeMillis()}L")
    }

    // One fixed key for every release, so a new APK always installs over the old one and keeps its data.
    signingConfigs {
        if (releaseKey != null) create("release") {
            storeFile = file(releaseKey)
            storePassword = System.getenv("AWO_KEYSTORE_PASSWORD")
            keyAlias = "awo"
            keyPassword = System.getenv("AWO_KEYSTORE_PASSWORD")
        }
    }

    buildTypes {
        // Shrunk: a quarter of the size to download on the phone, and faster Compose. Names are kept readable.
        release {
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"), "proguard-rules.pro")
            signingConfig = signingConfigs.getByName(if (releaseKey != null) "release" else "debug")
            ndk { abiFilters += "arm64-v8a" }      // every phone since Android 14, near enough. A debug build also runs on an emulator
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    kotlinOptions {
        jvmTarget = "17"
    }
    packaging { resources.excludes += setOf("META-INF/DEPENDENCIES", "META-INF/LICENSE*", "META-INF/NOTICE*", "META-INF/*.md", "META-INF/INDEX.LIST", "META-INF/versions/9/OSGI-INF/MANIFEST.MF") }
    // The models are read straight from the APK, so they stay uncompressed in it
    androidResources { noCompress += "tflite" }
    buildFeatures {
        compose = true
        buildConfig = true
    }
}

dependencies {
    implementation(libs.androidx.core.ktx)
    implementation(libs.androidx.lifecycle.runtime.ktx)
    implementation(libs.androidx.activity.compose)
    implementation(libs.androidx.lifecycle.viewmodel.compose)
    implementation(libs.androidx.lifecycle.runtime.compose)
    implementation(libs.androidx.exifinterface)
    implementation(libs.androidx.work)         // saving many photos, also while the app is away
    implementation(libs.mlkit.labels)          // what is in a photo; the model is inside the app
    implementation(libs.mlkit.faces)           // faces, also inside the app
    implementation(libs.mlkit.nano)            // Gemini Nano, which the phone itself runs (behind a switch)
    implementation(libs.litert)                // runs portrait blur's models on the phone (tools/models.py); 1.4, the Java API: 2.x needs Kotlin 2.3+
    implementation(libs.anthropic)             // online smart (off unless switched on)
    implementation(platform(libs.androidx.compose.bom))
    implementation(libs.androidx.ui)
    implementation(libs.androidx.ui.graphics)
    implementation(libs.androidx.ui.tooling.preview)
    implementation(libs.androidx.material3)
    debugImplementation(libs.androidx.ui.tooling)
    testImplementation(libs.junit)
    testImplementation(libs.org.json)          // Android's own org.json is a stub on the JVM
}

// Say what went wrong in the log, not only where.
tasks.withType<Test>().configureEach { testLogging { exceptionFormat = org.gradle.api.tasks.testing.logging.TestExceptionFormat.FULL } }
