import java.util.Properties

plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
    id("org.jetbrains.kotlin.plugin.compose")
    id("org.jetbrains.kotlin.plugin.serialization")
}

// Release signing is configured from environment variables (used by GitHub Actions)
// or from a local keystore.properties file. If neither is present, the release
// build falls back to the debug signing key so local builds still work.
val keystorePropsFile = rootProject.file("keystore.properties")
val keystoreProps = Properties().apply {
    if (keystorePropsFile.exists()) load(keystorePropsFile.inputStream())
}

fun cfg(env: String, prop: String): String? =
    System.getenv(env) ?: keystoreProps.getProperty(prop)

val releaseStoreFile = cfg("KEYSTORE_FILE", "storeFile")
val hasReleaseSigning = releaseStoreFile != null && file(releaseStoreFile).exists()

// On a tag build (CI), derive the version from the tag "vX.Y.Z" so publishing a
// release needs no code edits. Locally, fall back to a base version.
val tagVersion = System.getenv("GITHUB_REF_NAME")
    ?.removePrefix("v")
    ?.takeIf { Regex("""\d+\.\d+\.\d+""").matches(it) }
val appVersionName = tagVersion ?: "1.0.6"
val appVersionCode = appVersionName.split(".").let {
    it[0].toInt() * 10000 + it[1].toInt() * 100 + it[2].toInt()
}

android {
    namespace = "com.yogev.youtubeupdater"
    compileSdk = 35

    defaultConfig {
        applicationId = "com.yogev.youtubeupdater"
        minSdk = 26
        targetSdk = 31
        versionCode = appVersionCode
        versionName = appVersionName
        vectorDrawables { useSupportLibrary = true }

        // No GitHub token is embedded here. A token compiled into a published APK
        // is extractable by anyone who downloads it. The app stays well under the
        // unauthenticated 60/h limit by throttling fetches (see UpdateRepository);
        // 304s only spare the rate limit for authenticated requests (see Http.kt).
        // Users who want the higher limit can set their own token in Settings.
    }

    signingConfigs {
        if (hasReleaseSigning) {
            create("release") {
                storeFile = file(releaseStoreFile!!)
                storePassword = cfg("KEYSTORE_PASSWORD", "storePassword")
                keyAlias = cfg("KEY_ALIAS", "keyAlias")
                keyPassword = cfg("KEY_PASSWORD", "keyPassword")
            }
        }
    }

    buildTypes {
        debug {
            // Installs next to the released app, which is signed with another key.
            applicationIdSuffix = ".debug"
        }
        release {
            isMinifyEnabled = false
            proguardFiles(
                getDefaultProguardFile("proguard-android-optimize.txt"),
                "proguard-rules.pro"
            )
            signingConfig = if (hasReleaseSigning) {
                signingConfigs.getByName("release")
            } else {
                signingConfigs.getByName("debug")
            }
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    kotlinOptions {
        jvmTarget = "17"
    }
    buildFeatures {
        compose = true
        buildConfig = true
    }
    lint {
        // targetSdk 31 is intentional (sideloaded app, avoids the POST_NOTIFICATIONS
        // runtime permission on API 33+). This is only a Google Play requirement.
        disable += "ExpiredTargetSdkVersion"
    }
    packaging {
        resources {
            excludes += "/META-INF/{AL2.0,LGPL2.1}"
        }
    }
}

dependencies {
    implementation("androidx.core:core-ktx:1.13.1")
    implementation("androidx.activity:activity-compose:1.9.2")
    implementation("androidx.lifecycle:lifecycle-runtime-ktx:2.8.6")
    implementation("androidx.lifecycle:lifecycle-runtime-compose:2.8.6")
    implementation("androidx.lifecycle:lifecycle-viewmodel-compose:2.8.6")

    val composeBom = platform("androidx.compose:compose-bom:2024.09.02")
    implementation(composeBom)
    implementation("androidx.compose.ui:ui")
    implementation("androidx.compose.ui:ui-tooling-preview")
    implementation("androidx.compose.material3:material3")
    implementation("androidx.compose.material:material-icons-extended")
    debugImplementation("androidx.compose.ui:ui-tooling")

    implementation("androidx.work:work-runtime-ktx:2.9.1")

    implementation("com.squareup.okhttp3:okhttp:4.12.0")
    implementation("org.jetbrains.kotlinx:kotlinx-serialization-json:1.7.3")
    implementation("org.jetbrains.kotlinx:kotlinx-coroutines-android:1.8.1")

    testImplementation("junit:junit:4.13.2")
    testImplementation("org.jetbrains.kotlinx:kotlinx-coroutines-test:1.8.1")
}
