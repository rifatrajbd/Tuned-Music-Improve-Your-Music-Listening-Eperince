import java.util.Properties

plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.android)
    alias(libs.plugins.kotlin.compose)
    alias(libs.plugins.kotlin.serialization)
    alias(libs.plugins.ksp)
    alias(libs.plugins.hilt)
}

// Release signing secrets, loaded from an untracked secrets.properties (or env vars in CI).
// When absent — e.g. a fresh clone with no keystore — the release build falls back to the
// debug key so the project still compiles for everyone.
val secretsFile = rootProject.file("secrets.properties")
val secrets = Properties().apply { if (secretsFile.exists()) secretsFile.inputStream().use { load(it) } }
fun secret(key: String): String? = secrets.getProperty(key) ?: System.getenv(key)
val releaseKeystore = secret("RELEASE_KEYSTORE_FILE")?.let { rootProject.file(it) }
val hasReleaseSigning = releaseKeystore?.exists() == true

android {
    namespace = "com.tunedplus.music"
    compileSdk = 35

    defaultConfig {
        applicationId = "com.tunedplus.music"
        minSdk = 26
        targetSdk = 35
        versionCode = 7
        versionName = "0.7.0"

        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"

        // Default self-hosted squid.wtf backend that fronts Qobuz / Tidal / Amazon (FLAC).
        // Override in local secrets.properties -> SONORA_SQUID_BASE_URL for your own instance.
        val squidBase = providers.gradleProperty("SONORA_SQUID_BASE_URL").getOrElse("https://squid.wtf/")
        buildConfigField("String", "SQUID_BASE_URL", "\"$squidBase\"")

        val jiosaavnBase = providers.gradleProperty("SONORA_JIOSAAVN_BASE_URL").getOrElse("https://saavn-api.nandanvarma.com/")
        buildConfigField("String", "JIOSAAVN_BASE_URL", "\"$jiosaavnBase\"")
    }

    signingConfigs {
        if (hasReleaseSigning) {
            create("release") {
                storeFile = releaseKeystore
                storePassword = secret("RELEASE_KEYSTORE_PASSWORD")
                keyAlias = secret("RELEASE_KEY_ALIAS")
                keyPassword = secret("RELEASE_KEY_PASSWORD")
            }
        }
    }

    buildTypes {
        release {
            // Signed with the real upload keystore when secrets.properties is present; otherwise
            // falls back to the debug key so a keystore-less clone still builds. Minify is off for
            // now to avoid R8 stripping NewPipeExtractor's reflection until shrink rules are verified.
            isMinifyEnabled = false
            isShrinkResources = false
            signingConfig = if (hasReleaseSigning)
                signingConfigs.getByName("release")
            else
                signingConfigs.getByName("debug")
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"), "proguard-rules.pro")
        }
        debug {
            applicationIdSuffix = ".debug"
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    kotlinOptions {
        jvmTarget = "17"
        // Material 3 Expressive components (loading indicator, wavy progress, button groups…)
        freeCompilerArgs += listOf(
            "-opt-in=androidx.compose.material3.ExperimentalMaterial3Api",
            "-opt-in=androidx.compose.material3.ExperimentalMaterial3ExpressiveApi",
        )
    }
    buildFeatures {
        compose = true
        buildConfig = true
    }
    packaging {
        resources {
            excludes += "/META-INF/{AL2.0,LGPL2.1}"
        }
    }
}

dependencies {
    implementation(libs.androidx.core.ktx)
    implementation(libs.androidx.lifecycle.runtime.ktx)
    implementation(libs.androidx.lifecycle.viewmodel.compose)
    implementation(libs.androidx.lifecycle.runtime.compose)
    implementation(libs.androidx.activity.compose)

    // Compose
    implementation(platform(libs.androidx.compose.bom))
    implementation(libs.androidx.ui)
    implementation(libs.androidx.ui.graphics)
    implementation(libs.androidx.ui.tooling.preview)
    implementation(libs.androidx.material3)
    implementation(libs.androidx.navigation.compose)
    implementation(libs.androidx.palette)
    debugImplementation(libs.androidx.ui.tooling)

    // Media3 / ExoPlayer
    implementation(libs.androidx.media3.exoplayer)
    implementation(libs.androidx.media3.session)
    implementation(libs.androidx.media3.ui)
    implementation(libs.androidx.media3.common)
    implementation(libs.androidx.media3.datasource.okhttp)

    // Room
    implementation(libs.androidx.room.runtime)
    implementation(libs.androidx.room.ktx)
    ksp(libs.androidx.room.compiler)

    // DataStore (settings)
    implementation(libs.androidx.datastore.preferences)

    // Hilt
    implementation(libs.hilt.android)
    ksp(libs.hilt.compiler)
    implementation(libs.androidx.hilt.navigation.compose)

    // Image loading
    implementation(libs.coil.compose)

    // Networking
    implementation(libs.retrofit)
    implementation(libs.retrofit.kotlinx.serialization)
    implementation(libs.okhttp)
    implementation(libs.okhttp.logging)
    implementation(libs.kotlinx.serialization.json)
    implementation(libs.kotlinx.coroutines.android)

    // YouTube Music extraction (InnerTube client-spoof handled by the library)
    implementation(libs.newpipe.extractor)
}
