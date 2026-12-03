import org.jetbrains.kotlin.gradle.dsl.JvmTarget
import java.util.Properties

plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.android)
    alias(libs.plugins.kotlin.compose)
    alias(libs.plugins.kotlin.serialization)
}

val computedVersionName = providers.gradleProperty("jamwave.versionName").orNull
    ?.takeIf { it.isNotBlank() }
    ?: providers.exec {
        commandLine("git", "describe", "--tags", "--abbrev=0", "--match", "v*.*.*")
        isIgnoreExitValue = true
    }.standardOutput.asText.orNull
        ?.trim()
        ?.removePrefix("v")
        ?.takeIf { it.matches(Regex("""\d{1,2}\.\d{1,2}\.\d{1,2}""")) }
    ?: "0.0.0"
val versionParts = computedVersionName.split(".").map { it.toIntOrNull() ?: error("Bad version: $computedVersionName") }
require(versionParts.size == 3 && versionParts.all { it in 0..99 }) { "Version must be X.Y.Z with parts 0-99: $computedVersionName" }
val computedVersionCode = (versionParts[0] * 10_000 + versionParts[1] * 100 + versionParts[2]).coerceAtLeast(1)

// Release signing: CI passes the keystore through environment variables; local builds read
// android/keystore.properties (git-ignored). Neither is ever committed.
val keystorePropertiesFile = rootProject.file("keystore.properties")
val keystoreProperties = Properties().apply {
    if (keystorePropertiesFile.isFile) {
        keystorePropertiesFile.inputStream().use { load(it) }
    }
}
val envKeystore = System.getenv("JAMWAVE_KEYSTORE_FILE")?.takeIf { it.isNotBlank() }
val hasReleaseSigning = envKeystore != null || keystorePropertiesFile.isFile

val defaultSyncServerUrl = "https://140-238-245-51.sslip.io"
val webHost = providers.gradleProperty("jamwave.webHost").getOrElse("jamwave.pages.dev")
val defaultWebUrl = "https://$webHost"

android {
    namespace = "com.spongycode.jamwave"
    compileSdk = 36

    defaultConfig {
        applicationId = "com.spongycode.jamwave"
        minSdk = 26
        targetSdk = 36
        versionCode = computedVersionCode
        versionName = computedVersionName

        buildConfigField("String", "DEFAULT_SERVER_URL", "\"$defaultSyncServerUrl\"")
        buildConfigField("String", "DEFAULT_WEB_URL", "\"$defaultWebUrl\"")
        buildConfigField("String", "DEFAULT_WEB_HOST", "\"$webHost\"")
        manifestPlaceholders["webHost"] = webHost
        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
    }

    signingConfigs {
        if (hasReleaseSigning) {
            create("release") {
                if (envKeystore != null) {
                    storeFile = file(envKeystore)
                    storePassword = System.getenv("JAMWAVE_KEYSTORE_PASSWORD")
                    keyAlias = System.getenv("JAMWAVE_KEY_ALIAS")
                    keyPassword = System.getenv("JAMWAVE_KEY_PASSWORD")
                } else {
                    storeFile = file(keystoreProperties.getProperty("storeFile"))
                    storePassword = keystoreProperties.getProperty("storePassword")
                    keyAlias = keystoreProperties.getProperty("keyAlias")
                    keyPassword = keystoreProperties.getProperty("keyPassword")
                }
            }
        }
    }

    buildTypes {
        release {
            isMinifyEnabled = true
            isShrinkResources = true
            if (hasReleaseSigning) {
                signingConfig = signingConfigs.getByName("release")
            }
            proguardFiles(
                getDefaultProguardFile("proguard-android-optimize.txt"),
                "proguard-rules.pro"
            )
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
        isCoreLibraryDesugaringEnabled = true
    }

    kotlin {
        compilerOptions {
            jvmTarget.set(JvmTarget.JVM_17)
        }
    }

    buildFeatures {
        compose = true
        buildConfig = true
    }
}

dependencies {
    coreLibraryDesugaring(libs.desugar.jdk.libs.nio)

    implementation(libs.androidx.core.ktx)
    implementation(libs.androidx.lifecycle.runtime.ktx)
    implementation(libs.androidx.lifecycle.runtime.compose)
    implementation(libs.androidx.activity.compose)

    implementation(platform(libs.androidx.compose.bom))
    implementation(libs.androidx.compose.ui)
    implementation(libs.androidx.compose.ui.graphics)
    implementation(libs.androidx.compose.ui.tooling.preview)
    implementation(libs.androidx.compose.material3)
    implementation(libs.androidx.compose.material.icons.extended)
    debugImplementation(libs.androidx.compose.ui.tooling)

    implementation(libs.androidx.media3.exoplayer)
    implementation(libs.androidx.media3.session)
    implementation(libs.androidx.media3.datasource.okhttp)

    implementation(libs.okhttp)
    implementation(libs.kotlinx.serialization.json)
    implementation(libs.newpipe.extractor)
    implementation(libs.coil.compose)

    testImplementation(libs.junit)
}
