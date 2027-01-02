import java.util.Properties

plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
    id("org.jetbrains.kotlin.plugin.compose")
    id("org.jetbrains.kotlin.plugin.serialization")
    id("com.google.devtools.ksp")
}

// Signing keys live outside the repo, like OpenBanners Overlay. The release key is the OpenBanners key (it signs the
// GitHub/F-Droid APKs and is the upload key for Google Play): ~/.config/openbanners-signing/keystore.properties
// (storeFile, storePassword, keyAlias, keyPassword) or, on CI, the SIGNING_* environment variables. Without it,
// release builds fall back to the local test key, and without that they are unsigned.
fun signingProps(dir: String) = Properties().apply {
    val f = File(System.getProperty("user.home"), ".config/$dir/keystore.properties")
    if (f.exists()) f.inputStream().use { load(it) }
}
val testSigning = signingProps("openbanners-app-test-signing")
val releaseSigning = signingProps("openbanners-signing").apply {
    if (getProperty("storeFile") == null) System.getenv("SIGNING_STORE_FILE")?.let {
        setProperty("storeFile", it)
        setProperty("storePassword", System.getenv("SIGNING_STORE_PASSWORD") ?: "")
        setProperty("keyAlias", System.getenv("SIGNING_KEY_ALIAS") ?: "")
        setProperty("keyPassword", System.getenv("SIGNING_KEY_PASSWORD") ?: "")
    }
}

android {
    namespace = "org.openbanners.app"
    compileSdk = 36

    defaultConfig {
        applicationId = "org.openbanners.app"
        minSdk = 26
        targetSdk = 36
        // Release = tag vN with versionCode N (Overlay's scheme); the version shown is the same number.
        versionCode = 38
        versionName = versionCode.toString()
        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
    }

    // F-Droid rejects the Google dependency-info block in APKs; the AAB keeps it for Play's SDK Index.
    dependenciesInfo {
        includeInApk = false
        includeInBundle = true
    }

    signingConfigs {
        create("release") {
            if (releaseSigning.getProperty("storeFile") != null) {
                storeFile = file(releaseSigning.getProperty("storeFile"))
                storePassword = releaseSigning.getProperty("storePassword")
                keyAlias = releaseSigning.getProperty("keyAlias")
                keyPassword = releaseSigning.getProperty("keyPassword")
            }
        }
        create("test") {
            if (testSigning.getProperty("storeFile") != null) {
                storeFile = file(testSigning.getProperty("storeFile"))
                storePassword = testSigning.getProperty("storePassword")
                keyAlias = testSigning.getProperty("keyAlias")
                keyPassword = testSigning.getProperty("keyPassword")
            }
        }
    }

    buildTypes {
        release {
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"), "proguard-rules.pro")
            signingConfig = when {
                releaseSigning.getProperty("storeFile") != null -> signingConfigs.getByName("release")
                testSigning.getProperty("storeFile") != null -> signingConfigs.getByName("test")
                else -> null
            }
        }
        // The release build (R8, shrunk resources) signed with the debug key and installed next to the debug app,
        // to try the shrunk build on a device without a release key. App Links don't verify for it.
        create("staging") {
            initWith(getByName("release"))
            applicationIdSuffix = ".staging"
            versionNameSuffix = "-staging"
            signingConfig = signingConfigs.getByName("debug")
            matchingFallbacks += listOf("release")
        }
    }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    buildFeatures {
        compose = true
        buildConfig = true
    }
    lint {
        // lintVital takes many minutes on this laptop; run :app:lintRelease by hand when needed.
        checkReleaseBuilds = false
    }
    testOptions {
        unitTests.isReturnDefaultValues = true
        // Robolectric renders the screens for NavigationContractTest.
        unitTests.isIncludeAndroidResources = true
        unitTests.all { it.maxHeapSize = "1536m" }
    }
    packaging {
        // WebRTC's native library is ~11 MB per ABI uncompressed; stored compressed it adds ~4-5.4 MB per ABI
        // to the APK (extracted at install) instead of ~43 MB for all four ABIs.
        jniLibs { useLegacyPackaging = true }
    }
    dependenciesInfo {
        includeInApk = false
        includeInBundle = false
    }
}

kotlin {
    compilerOptions {
        jvmTarget.set(org.jetbrains.kotlin.gradle.dsl.JvmTarget.JVM_17)
    }
}

ksp {
    arg("room.schemaLocation", "${projectDir}/schemas")
}

dependencies {
    val composeBom = platform("androidx.compose:compose-bom:2025.08.00")
    implementation(composeBom)
    implementation("androidx.compose.ui:ui")
    implementation("androidx.compose.ui:ui-tooling-preview")
    implementation("androidx.compose.material3:material3")
    implementation("androidx.compose.material3:material3-window-size-class")
    implementation("androidx.compose.material3:material3-adaptive-navigation-suite")
    implementation("androidx.compose.material:material-icons-extended")
    implementation("androidx.compose.material3.adaptive:adaptive:1.1.0")
    implementation("androidx.compose.material3.adaptive:adaptive-layout:1.1.0")
    implementation("androidx.compose.material3.adaptive:adaptive-navigation:1.1.0")
    debugImplementation("androidx.compose.ui:ui-tooling")

    implementation("androidx.core:core-ktx:1.16.0")
    implementation("androidx.activity:activity-compose:1.10.1")
    implementation("androidx.lifecycle:lifecycle-runtime-compose:2.9.2")
    implementation("androidx.lifecycle:lifecycle-viewmodel-compose:2.9.2")
    implementation("androidx.navigation:navigation-compose:2.9.3")
    implementation("androidx.browser:browser:1.9.0")
    implementation("androidx.core:core-splashscreen:1.0.1")

    implementation("androidx.room:room-runtime:2.7.2")
    implementation("androidx.room:room-ktx:2.7.2")
    ksp("androidx.room:room-compiler:2.7.2")

    implementation("com.squareup.okhttp3:okhttp:4.12.0")
    implementation("org.jetbrains.kotlinx:kotlinx-serialization-json:1.9.0")
    implementation("org.jetbrains.kotlinx:kotlinx-coroutines-android:1.10.2")
    implementation("io.coil-kt.coil3:coil-compose:3.3.0")
    implementation("io.coil-kt.coil3:coil-network-okhttp:3.3.0")
    implementation("org.osmdroid:osmdroid-android:6.1.20")
    // Banner Together live rooms: WebRTC data channels (Google's libwebrtc, packaged by Stream, Maven Central).
    implementation("io.getstream:stream-webrtc-android:1.3.10")

    testImplementation("junit:junit:4.13.2")
    testImplementation("org.jetbrains.kotlinx:kotlinx-coroutines-test:1.10.2")
    testImplementation("com.squareup.okhttp3:mockwebserver:4.12.0")
    // Navigation contract (docs/navigation-contract.json): every page rendered with a faked API on the JVM.
    testImplementation("org.robolectric:robolectric:4.16")
    testImplementation(composeBom)
    testImplementation("androidx.compose.ui:ui-test-junit4")
    // On-device check of real WebRTC (Banner Together): ./gradlew :app:connectedDebugAndroidTest
    androidTestImplementation("androidx.test:runner:1.6.2")
    androidTestImplementation("androidx.test.ext:junit:1.2.1")
    // Split layout checks (ListDetailSplitUiTest).
    androidTestImplementation(composeBom)
    androidTestImplementation("androidx.compose.ui:ui-test-junit4")
    debugImplementation("androidx.compose.ui:ui-test-manifest")
}
