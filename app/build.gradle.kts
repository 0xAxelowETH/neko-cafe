import java.util.Properties

plugins {
    // Kotlin is compiled by AGP itself (built-in Kotlin, AGP 9+).
    id("com.android.application")
}

/**
 * Release signing key, from keystore.properties in the project root (never commit it) or from
 * environment variables (for CI). Without one, release builds fall back to the debug key and
 * are only fit for testing. See README: "Signing a release".
 */
val releaseSigning: Map<String, String>? = run {
    val file = rootProject.file("keystore.properties")
    val values = if (file.isFile) {
        val p = Properties().apply { file.inputStream().use { load(it) } }
        mapOf(
            "storeFile" to p.getProperty("storeFile"),
            "storePassword" to p.getProperty("storePassword"),
            "keyAlias" to p.getProperty("keyAlias"),
            "keyPassword" to p.getProperty("keyPassword"),
        )
    } else {
        mapOf(
            "storeFile" to System.getenv("NEKO_KEYSTORE"),
            "storePassword" to System.getenv("NEKO_KEYSTORE_PASSWORD"),
            "keyAlias" to System.getenv("NEKO_KEY_ALIAS"),
            "keyPassword" to System.getenv("NEKO_KEY_PASSWORD"),
        )
    }
    if (values.values.all { !it.isNullOrBlank() }) values.mapValues { it.value!! } else null
}

android {
    namespace = "com.nekocafe.terminal"
    // Newest APIs to compile against (Android 17). Runtime behavior follows targetSdk below.
    compileSdk = 37

    defaultConfig {
        applicationId = "com.nekocafe.terminal"
        minSdk = 24
        // Deliberately 28: with targetSdk >= 29 Android forbids
        // executing programs stored in the app's data directory ($PREFIX/bin).
        targetSdk = 28
        versionCode = 4
        versionName = "1.3"
    }

    externalNativeBuild {
        cmake {
            path = file("src/main/cpp/CMakeLists.txt")
            version = "3.22.1"
        }
    }

    signingConfigs {
        if (releaseSigning != null) {
            create("release") {
                storeFile = rootProject.file(releaseSigning.getValue("storeFile"))
                storePassword = releaseSigning.getValue("storePassword")
                keyAlias = releaseSigning.getValue("keyAlias")
                keyPassword = releaseSigning.getValue("keyPassword")
            }
        }
    }

    buildTypes {
        release {
            isMinifyEnabled = false
            signingConfig = if (releaseSigning != null) {
                signingConfigs.getByName("release")
            } else {
                logger.warn("Neko Cafe: no release key configured, signing the release APK with the debug key (testing only)")
                signingConfigs.getByName("debug")
            }
        }
    }

    packaging {
        jniLibs {
            // Extract native libraries to the app's lib folder on install: the shell loads
            // libnekoexec.so through LD_PRELOAD, which needs a real file path.
            useLegacyPackaging = true
        }
    }

    compileOptions {
        // Built-in Kotlin uses targetCompatibility as Kotlin's jvmTarget too.
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }

    lint {
        disable += "ExpiredTargetSdkVersion"
        // The app is English-only by design, and its screens are built from code.
        disable += "SetTextI18n"
        abortOnError = false
    }
}

dependencies {
    testImplementation("junit:junit:4.13.2")
}
