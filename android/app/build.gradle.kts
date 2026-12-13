import java.util.Properties

plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
}

// Rooms server: each group deploys its own Cloudflare Worker (see AGENTS.md) and sets
// roomsServer=wss://... in android/local.properties (gitignored) or with -ProomsServer=...
val roomsServer: String = (project.findProperty("roomsServer") as String?)
    ?: Properties().apply { rootProject.file("local.properties").takeIf { it.exists() }?.inputStream()?.use { load(it) } }
        .getProperty("roomsServer")
    ?: ""

android {
    namespace = "com.gbalink.online"
    compileSdk = 35

    defaultConfig {
        applicationId = "com.gbalink.online"
        minSdk = 24
        targetSdk = 35
        versionCode = 4
        versionName = "1.2.0"
        ndk { abiFilters += listOf("arm64-v8a", "armeabi-v7a", "x86_64") }
        resourceConfigurations += listOf("en", "es") // only ship the languages the app speaks
        buildConfigField("String", "ROOMS_SERVER", "\"$roomsServer\"")
    }

    buildFeatures { buildConfig = true }

    signingConfigs {
        // Fixed key: apps signed with another key can't update an existing install. Point this at your own keystore.
        create("sideload") {
            storeFile = file(System.getProperty("user.home") + "/.config/.android/debug.keystore")
            storePassword = "android"
            keyAlias = "androiddebugkey"
            keyPassword = "android"
        }
    }

    buildTypes {
        release {
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"))
            // Firmado con la clave debug para instalar directamente (sideload)
            signingConfig = signingConfigs.getByName("sideload")
        }
    }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    kotlinOptions { jvmTarget = "17" }
    packaging { jniLibs { useLegacyPackaging = false } }
}

dependencies {
    implementation("androidx.appcompat:appcompat:1.7.0")
    implementation("com.squareup.okhttp3:okhttp:4.12.0")
}

// Refuse to build an APK that can't reach any rooms server.
tasks.matching { it.name.startsWith("pre") && it.name.endsWith("Build") }.configureEach {
    doFirst {
        if (!roomsServer.startsWith("wss://") || "YOUR" in roomsServer)
            throw GradleException("Set roomsServer=wss://<your-worker>.<your-subdomain>.workers.dev in android/local.properties (see AGENTS.md)")
    }
}
