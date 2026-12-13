import java.io.File

plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.compose)
    alias(libs.plugins.kotlin.serialization)
}

val configuredTargetSdk = providers.gradleProperty("codex.targetSdk").orNull?.toIntOrNull() ?: 28
val sideloadKeystore: File = rootProject.file("keystore/codex-sideload.jks")

android {
    namespace = "app.codex"
    compileSdk {
        version = release(37) {
            minorApiLevel = 1
        }
    }

    defaultConfig {
        // Locked to 7 bytes ("app.cdx") so Termux Bionic ELF relocation paths
        // ("app.cdx/files/tx" = 16 bytes, "app.cdx/cache/tx" = 16 bytes) match the
        // exact byte length of upstream "com.termux/files" / "com.termux/cache"
        // while keeping <files>/tx physically isolated from <files>/ubuntu.
        applicationId = "app.cdx"
        minSdk = 26
        targetSdk = configuredTargetSdk
        versionCode = 10000
        versionName = "1.0.0"

        ndk {
            abiFilters += listOf("arm64-v8a")
        }

        buildConfigField("String", "UPSTREAM_CODEX_TAG", "\"rust-v0.177.4\"")
        buildConfigField("int", "CONFIGURED_TARGET_SDK", configuredTargetSdk.toString())
    }

    signingConfigs {
        create("release") {
            val envStore = System.getenv("CODEX_KEYSTORE")?.takeIf { it.isNotBlank() }?.let { File(it) }
            if (envStore != null && envStore.isFile) {
                storeFile = envStore
                storePassword = System.getenv("CODEX_KEYSTORE_PASSWORD").orEmpty()
                keyAlias = System.getenv("CODEX_KEY_ALIAS").orEmpty()
                keyPassword = System.getenv("CODEX_KEY_PASSWORD").orEmpty()
            } else if (sideloadKeystore.isFile) {
                storeFile = sideloadKeystore
                storePassword = "android"
                keyAlias = "codex"
                keyPassword = "android"
            }
            enableV1Signing = false
            enableV2Signing = true
            enableV3Signing = true
        }
    }

    buildTypes {
        release {
            isMinifyEnabled = true
            isShrinkResources = true
            signingConfig = signingConfigs.getByName("release")
            proguardFiles(
                getDefaultProguardFile("proguard-android-optimize.txt"),
                "proguard-rules.pro",
            )
        }
        debug {
            isMinifyEnabled = false
        }
        create("benchmark") {
            initWith(buildTypes.getByName("release"))
            signingConfig = signingConfigs.getByName("debug")
            matchingFallbacks += listOf("release")
            isDebuggable = false
        }
    }

    androidResources {
        // AGP must store runtime .tgz / .xz / .tar archives uncompressed so streaming
        // extraction reads directly from APK zip entries without double decompression.
        noCompress += listOf("tgz", "xz", "tar", "ttf")
        localeFilters += listOf("en", "zh-rCN")
    }

    packaging {
        jniLibs {
            // Required so libtawcroot.so and Termux native libs are extracted to nativeLibraryDir
            // with executable permissions for PRoot / Proroot / TAWCROOT v8 execve().
            useLegacyPackaging = true
        }
        resources {
            excludes += setOf(
                "META-INF/LICENSE*",
                "META-INF/NOTICE*",
                "META-INF/DEPENDENCIES",
                "META-INF/*.kotlin_module",
            )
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

    testOptions {
        unitTests.isReturnDefaultValues = true
    }
}

dependencies {
    implementation(project(":codex-protocol"))
    implementation(project(":core-i18n"))
    implementation(project(":core-runtime"))
    implementation(project(":core-render"))
    implementation(project(":core-terminal"))

    implementation(platform(libs.compose.bom))
    implementation(libs.compose.ui)
    implementation(libs.compose.ui.graphics)
    implementation(libs.compose.ui.tooling.preview)
    implementation(libs.compose.foundation)
    implementation(libs.compose.material3)
    implementation(libs.compose.material3.adaptive)
    implementation(libs.haze)
    implementation(libs.haze.glass)
    implementation(libs.graphics.shapes)
    implementation(libs.icons.lucide)

    implementation(libs.core.ktx)
    implementation(libs.activity.compose)
    implementation(libs.lifecycle.runtime.compose)
    implementation(libs.lifecycle.viewmodel.compose)
    implementation(libs.androidx.navigation3.runtime)
    implementation(libs.androidx.navigation3.ui)
    implementation(libs.lifecycle.viewmodel.navigation3)
    implementation(libs.browser)
    implementation(libs.profileinstaller)
    implementation(libs.kotlinx.coroutines.android)
    implementation(libs.kotlinx.serialization.json)

    debugImplementation(libs.compose.ui.tooling)
    testImplementation(libs.junit)
}
