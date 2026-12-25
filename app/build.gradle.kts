plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
}

// The only number to change for a new version. Pushing it to GitHub publishes the update.
val appVersion = "1.7"

// The private signing key, which only GitHub has. Without it, builds use the shared debug key.
val signingKey: String? = System.getenv("SIGNING_KEY_FILE")

android {
    namespace = "com.shadowsiul.pandalauncher"
    compileSdk = 35

    defaultConfig {
        applicationId = "com.shadowsiul.pandalauncher"
        minSdk = 26
        targetSdk = 35
        // 1.7 becomes 10700 and 1.7.2 becomes 10702, so it always goes up with the version.
        versionCode = appVersion.split(".").map { it.toInt() }.let { it[0] * 10000 + it[1] * 100 + (it.getOrNull(2) ?: 0) }
        versionName = appVersion
    }

    signingConfigs {
        // A shared debug key, so builds from any machine install over each other. Not for Play Store releases.
        getByName("debug") {
            storeFile = file("debug.keystore")
            storePassword = "android"
            keyAlias = "androiddebugkey"
            keyPassword = "android"
        }
        if (signingKey != null) create("private") {
            storeFile = file(signingKey)
            storePassword = System.getenv("SIGNING_PASSWORD")
            keyAlias = "panda"
            keyPassword = System.getenv("SIGNING_PASSWORD")
        }
    }

    buildTypes {
        release {
            signingConfig = signingConfigs.getByName(if (signingKey != null) "private" else "debug")
        }
    }

    lint { checkReleaseBuilds = false } // Same checks as before, when only debug builds were made.

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    kotlinOptions { jvmTarget = "17" }
}

dependencies {
    testImplementation("junit:junit:4.13.2")
    testImplementation("org.json:json:20240303")
}
