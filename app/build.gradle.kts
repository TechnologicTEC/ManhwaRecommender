import java.util.Properties

plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.compose)
    alias(libs.plugins.kotlin.serialization)
}

// Release signing. The key and its password never live in the repository: they come from
// %USERPROFILE%\.manhwarec\keystore.properties (made by scripts/make-signing-key.ps1), else a
// git-ignored keystore.properties next to settings.gradle.kts, else environment variables.
// Without them, assembleRelease still builds, but the APK is unsigned and can't be installed.
val signingProps = Properties().apply {
    val f = listOf(File(System.getProperty("user.home"), ".manhwarec/keystore.properties"), rootProject.file("keystore.properties"))
        .firstOrNull { it.exists() }
    f?.inputStream()?.use { load(it) }
}
fun signingValue(key: String, env: String): String? =
    signingProps.getProperty(key)?.takeIf { it.isNotBlank() } ?: providers.environmentVariable(env).orNull

android {
    namespace = "com.manhwarec.app"
    compileSdk {
        version = release(37) { minorApiLevel = 2 }
    }

    defaultConfig {
        applicationId = "com.manhwarec.app"
        minSdk = 26
        targetSdk = 37
        versionCode = 7
        versionName = "2.2.1"
        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
    }

    signingConfigs {
        val store = signingValue("storeFile", "MR_KEYSTORE")
        if (store != null) create("release") {
            storeFile = file(store)
            storePassword = signingValue("storePassword", "MR_KEYSTORE_PASSWORD")
            keyAlias = signingValue("keyAlias", "MR_KEY_ALIAS") ?: "manhwarec"
            // A PKCS12 keystore (keytool's default) has one password for the store and the key.
            keyPassword = signingValue("keyPassword", "MR_KEY_PASSWORD") ?: storePassword
        }
    }

    buildTypes {
        // A separate app id, so a debug build (and the UI tests) can sit beside the installed release
        // with its own, empty library.
        debug {
            applicationIdSuffix = ".debug"
        }
        release {
            // R8 removes unused code and makes the rest faster (Compose especially).
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"), "proguard-rules.pro")
            signingConfig = signingConfigs.findByName("release")
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }

    buildFeatures {
        compose = true
    }

    // English only: leave out libraries' strings in other languages.
    androidResources {
        localeFilters += listOf("en")
    }

    packaging {
        resources {
            excludes += setOf(
                "META-INF/androidx/**/LICENSE.txt",
                "META-INF/*.version",
                "META-INF/version-control-info.textproto",
                "META-INF/INDEX.LIST",
                "META-INF/io.netty.versions.properties",
            )
        }
    }
}

dependencies {
    implementation(project(":shared"))
    implementation(libs.androidx.core.ktx)
    implementation(libs.androidx.activity.compose)
    implementation(platform(libs.androidx.compose.bom))
    implementation(libs.androidx.compose.ui)
    implementation(libs.androidx.compose.ui.tooling.preview)
    implementation(libs.androidx.compose.material3)
    implementation(libs.androidx.compose.material.icons.core)
    implementation(libs.androidx.lifecycle.runtime.compose)
    implementation(libs.androidx.navigation.compose)
    implementation(libs.androidx.work.runtime.ktx)
    implementation(libs.coil.compose)
    implementation(libs.coil.network.okhttp)
    implementation(libs.vico.compose)
    implementation(libs.vico.compose.m3)
    debugImplementation(libs.androidx.compose.ui.tooling)
    debugImplementation(libs.androidx.compose.ui.test.manifest)
    androidTestImplementation(platform(libs.androidx.compose.bom))
    androidTestImplementation(libs.androidx.compose.ui.test.junit4)
    androidTestImplementation(libs.androidx.test.runner)
    androidTestImplementation(libs.androidx.test.ext.junit)
}
