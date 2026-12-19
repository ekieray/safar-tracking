import java.util.Properties

plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.android)
    alias(libs.plugins.kotlin.compose)
}

val targetAppId = "com.kangekie.safartracking"
val googleServicesFile = file("google-services.json")
if (googleServicesFile.exists()) {
    val content = runCatching { googleServicesFile.readText() }.getOrDefault("")
    val packageMatches = Regex(""""package_name"\s*:\s*"([^"]+)"""")
        .findAll(content)
        .map { it.groupValues[1].trim() }
        .toList()
    if (packageMatches.any { it == targetAppId }) {
        apply(plugin = "com.google.gms.google-services")
    } else {
        val foundDesc = if (packageMatches.isEmpty()) "none" else packageMatches.joinToString(", ")
        logger.warn(
            "[SafarTracking] Skipping com.google.gms.google-services because google-services.json " +
                "has no client matching '$targetAppId' (found package_name: $foundDesc). " +
                "Using programmatic FirebaseOptions fallback."
        )
    }
}

val localProps = Properties().apply {
    val file = rootProject.file("local.properties")
    if (file.exists()) {
        file.inputStream().use { load(it) }
    }
}
val tomtomApiKey: String = listOf("TOMTOM_API_KEY", "MAPS_API_KEY", "MPS_API_KEY")
    .firstNotNullOfOrNull { key ->
        System.getenv(key)?.trim()?.takeIf { it.isNotEmpty() }
            ?: localProps.getProperty(key)?.trim()?.takeIf { it.isNotEmpty() }
    }
    ?: ""
if (tomtomApiKey.isEmpty()) {
    logger.warn(
        "[SafarTracking] TOMTOM_API_KEY is not set in environment variables or local.properties; " +
            "BuildConfig.TOMTOM_API_KEY will be empty."
    )
}
val escapedTomtomApiKey = tomtomApiKey
    .replace("\\", "\\\\")
    .replace("\"", "\\\"")

val keystoreProps = Properties().apply {
    val ksFile = rootProject.file("keystore.properties")
    if (ksFile.exists()) {
        ksFile.inputStream().use { load(it) }
    }
}

fun resolveSigningProp(envKey: String, propKey: String): String? =
    System.getenv(envKey)?.trim()?.takeIf { it.isNotEmpty() }
        ?: keystoreProps.getProperty(propKey)?.trim()?.takeIf { it.isNotEmpty() }

val releaseKeystorePath = resolveSigningProp("ANDROID_KEYSTORE_PATH", "storeFile")
val releaseKeystoreFile = releaseKeystorePath?.let { path ->
    val direct = file(path)
    if (direct.exists()) direct else rootProject.file(path)
}?.takeIf { it.exists() && it.isFile }
val releaseStorePassword = resolveSigningProp("ANDROID_KEYSTORE_PASSWORD", "storePassword")
val releaseKeyAlias = resolveSigningProp("ANDROID_KEY_ALIAS", "keyAlias")
val releaseKeyPassword = resolveSigningProp("ANDROID_KEY_PASSWORD", "keyPassword")
val hasReleaseSigning = releaseKeystoreFile != null &&
    releaseStorePassword != null &&
    releaseKeyAlias != null &&
    releaseKeyPassword != null

android {
    namespace = "com.konvoiku.touring"
    compileSdk = 35

    defaultConfig {
        applicationId = "com.kangekie.safartracking"
        minSdk = 26
        targetSdk = 35
        versionCode = 1
        versionName = "1.0.0"

        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
        vectorDrawables {
            useSupportLibrary = true
        }

        buildConfigField("String", "TOMTOM_API_KEY", "\"$escapedTomtomApiKey\"")

        resourceConfigurations += listOf("id", "in", "en")

        ndk {
            abiFilters += listOf("arm64-v8a", "armeabi-v7a")
        }
    }

    val fixedDebugKeystore = file("debug.keystore")
    signingConfigs {
        getByName("debug") {
            if (fixedDebugKeystore.exists()) {
                storeFile = fixedDebugKeystore
                storePassword = "android"
                keyAlias = "androiddebugkey"
                keyPassword = "android"
            }
        }
        if (hasReleaseSigning) {
            create("release") {
                storeFile = releaseKeystoreFile
                storePassword = releaseStorePassword
                keyAlias = releaseKeyAlias
                keyPassword = releaseKeyPassword
                enableV1Signing = true
                enableV2Signing = true
                enableV3Signing = true
                enableV4Signing = true
            }
        }
    }

    buildTypes {
        debug {
            isDebuggable = true
            isJniDebuggable = false
            isMinifyEnabled = false
            versionNameSuffix = "-debug"
            signingConfig = signingConfigs.getByName("debug")
            buildConfigField("String", "BUILD_ENV", "\"debug\"")
        }
        release {
            // Memaksa android:debuggable=false & BuildConfig.DEBUG=false otomatis lewat AGP
            isDebuggable = false
            isJniDebuggable = false
            isMinifyEnabled = true
            isShrinkResources = true
            signingConfigs.findByName("release")?.let { signingConfig = it }
            proguardFiles(
                getDefaultProguardFile("proguard-android-optimize.txt"),
                "proguard-rules.pro"
            )
            buildConfigField("String", "BUILD_ENV", "\"production\"")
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

    testOptions {
        unitTests.all {
            it.testLogging {
                events("failed")
                exceptionFormat = org.gradle.api.tasks.testing.logging.TestExceptionFormat.FULL
            }
        }
    }

    packaging {
        resources {
            excludes += listOf(
                "/META-INF/{AL2.0,LGPL2.1}",
                "/META-INF/LICENSE*",
                "/META-INF/NOTICE*",
                "/META-INF/*.version",
                "/META-INF/INDEX.LIST",
                "DebugProbesKt.bin",
                "kotlin-tooling-metadata.json"
            )
        }
    }
}

gradle.taskGraph.whenReady {
    val isBuildingRelease = allTasks.any { task ->
        val name = task.name
        (name.startsWith("assemble", ignoreCase = true) ||
            name.startsWith("bundle", ignoreCase = true) ||
            name.startsWith("package", ignoreCase = true)) &&
            name.contains("Release", ignoreCase = true)
    }
    if (isBuildingRelease && !hasReleaseSigning) {
        throw GradleException(
            "Release signing belum dikonfigurasi. Isi android/keystore.properties atau set env " +
                "ANDROID_KEYSTORE_PATH, ANDROID_KEYSTORE_PASSWORD, ANDROID_KEY_ALIAS, dan ANDROID_KEY_PASSWORD."
        )
    }
}

dependencies {
    implementation(libs.androidx.core.ktx)
    implementation(libs.androidx.lifecycle.runtime.ktx)
    implementation(libs.androidx.lifecycle.runtime.compose)
    implementation(libs.androidx.lifecycle.viewmodel.compose)
    implementation(libs.androidx.activity.compose)
    implementation(libs.kotlinx.coroutines.android)
    implementation(libs.kotlinx.coroutines.play.services)

    // Jetpack Compose BOM & Material Design 3
    val composeBom = platform(libs.androidx.compose.bom)
    implementation(composeBom)
    androidTestImplementation(composeBom)

    implementation(libs.androidx.compose.ui)
    implementation(libs.androidx.compose.ui.graphics)
    implementation(libs.androidx.compose.ui.tooling.preview)
    implementation(libs.androidx.compose.material3)
    implementation(libs.androidx.compose.material.icons.extended)

    // Navigation Compose
    implementation(libs.androidx.navigation.compose)

    // TomTom Tile Map Engine (osmdroid) & Fused Location GPS
    implementation(libs.osmdroid.android)
    implementation(libs.play.services.location)

    // Firebase Firestore & Auth (Sinkronisasi Room Konvoi)
    val firebaseBom = platform(libs.firebase.bom)
    implementation(firebaseBom)
    implementation(libs.firebase.firestore.ktx)
    implementation(libs.firebase.auth.ktx)

    // OkHttp WebSocket untuk Radio Transmitter & Receiver Real-Time
    implementation(libs.okhttp)

    // QR Code Generation & Camera Scanner (ZXing + CameraX)
    implementation(libs.zxing.core)
    implementation(libs.androidx.camera.core)
    implementation(libs.androidx.camera.camera2)
    implementation(libs.androidx.camera.lifecycle)
    implementation(libs.androidx.camera.view)
    implementation(libs.guava.android)

    // Testing & Debug Tooling
    testImplementation(libs.junit)
    androidTestImplementation(libs.androidx.junit)
    androidTestImplementation(libs.androidx.espresso.core)
    androidTestImplementation(libs.androidx.compose.ui.test.junit4)
    debugImplementation(libs.androidx.compose.ui.tooling)
    debugImplementation(libs.androidx.compose.ui.test.manifest)
}
