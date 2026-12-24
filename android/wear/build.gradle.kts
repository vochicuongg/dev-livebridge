import java.util.Properties

plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
}

// Round 484: Wear OS companion for Galaxy Watch FE (Wear OS 5 / API 34).
// Same applicationId as the phone app so the Wearable Data Layer pairs them.
// Built separately: gradlew :wear:assembleRelease — the phone APK build
// (:app) is untouched.
val keystorePropertiesFile = rootProject.file("key.properties")
val keystoreProperties = Properties().apply {
    if (keystorePropertiesFile.exists()) {
        keystorePropertiesFile.inputStream().use(::load)
    }
}
val hasReleaseSigning = keystorePropertiesFile.exists()

android {
    namespace = "com.locnall.kimgisa.wear"
    // Round 486: androidx.core 1.17.0 requires compiling against API 36+
    // (same core-ktx the phone app already builds with via
    // flutter.compileSdkVersion). compileSdk only — minSdk 30 / targetSdk 35
    // unchanged, so Watch FE runtime behaviour does not change.
    compileSdk = 36

    defaultConfig {
        applicationId = "com.locnall.KimGiSa"
        minSdk = 30
        targetSdk = 35
        // Round 490: version synced with the phone app (pubspec),
        // same Play listing; bumped together every release.
        val pubspec = rootProject.file("../pubspec.yaml").readText()
        val version = Regex("version:\\s*(\\S+)").find(pubspec)?.groupValues?.get(1)
            ?: "1.0.490"
        versionName = version.substringBefore("+")
        versionCode = version.substringAfter("+", "490").toIntOrNull() ?: 490
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_11
        targetCompatibility = JavaVersion.VERSION_11
    }
    kotlinOptions {
        jvmTarget = JavaVersion.VERSION_11.toString()
    }

    signingConfigs {
        if (hasReleaseSigning) {
            create("release") {
                keyAlias = keystoreProperties.getProperty("keyAlias")?.trim()
                keyPassword = keystoreProperties.getProperty("keyPassword")?.trim()
                storeFile = rootProject.file(keystoreProperties.getProperty("storeFile")?.trim() ?: "")
                storePassword = keystoreProperties.getProperty("storePassword")?.trim()
            }
        }
    }
    buildTypes {
        release {
            if (hasReleaseSigning) {
                signingConfig = signingConfigs.getByName("release")
            }
            isMinifyEnabled = false
        }
    }
}

dependencies {
    implementation("androidx.core:core-ktx:1.17.0")
    implementation("com.google.android.gms:play-services-wearable:19.0.0")
    implementation("androidx.work:work-runtime-ktx:2.10.0")
}
