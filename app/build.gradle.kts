import java.util.Properties

// Valores locais, nunca versionados: local.properties ou variaveis de ambiente.
val localProps = Properties().apply {
    rootProject.file("local.properties").takeIf { it.isFile }?.inputStream()?.use { load(it) }
}
val termuxSshPubKey: String = (localProps.getProperty("termux.sshPubKey") ?: System.getenv("TERMUX_SSH_PUBKEY") ?: "")
    .trim().replace("\\", "").replace("\"", "")

plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.android)
    id("com.google.dagger.hilt.android")
    alias(libs.plugins.ksp)
}

android {
    namespace = "com.centralis.launcher"
    compileSdk = 36

    defaultConfig {
        applicationId = "com.centralis.launcher"
        minSdk = 24
        targetSdk = 35
        versionCode = 1
        versionName = "1.0.0"

        buildConfigField("String", "TERMUX_SSH_PUBKEY", "\"$termuxSshPubKey\"")

        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"


        // The Topway A133 runs armeabi-v7a only; x86_64 is kept for the emulator. Dropping the
        // other ABIs keeps the native libs from bloating the APK.
        // `-Pcentralis.abi=armeabi-v7a` builds a head-unit-only APK (~45 MB smaller).
        ndk {
            val only = (project.findProperty("centralis.abi") as String?)?.split(',')?.map { it.trim() }
            abiFilters += only ?: listOf("armeabi-v7a", "x86_64")
        }
    }

    buildTypes {
        debug {
            isDebuggable = true
        }
        // Head-unit build: non-debuggable (full ART/Compose optimizations) but without R8, and
        // signed with the debug key so it installs over existing debug builds keeping all data.
        create("car") {
            initWith(getByName("debug"))
            isDebuggable = false
            isMinifyEnabled = false
            isShrinkResources = false
            signingConfig = signingConfigs.getByName("debug")
            matchingFallbacks += listOf("release", "debug")
        }
        release {
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(
                getDefaultProguardFile("proguard-android-optimize.txt"),
                "proguard-rules.pro"
            )
        }
    }

    lint {
        abortOnError = false
    }

    packaging {
        jniLibs {
            // that ABI is never packaged (abiFilters), the merge task just needs a tie-break.
            pickFirsts += "lib/x86/libonnxruntime.so"
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_11
        targetCompatibility = JavaVersion.VERSION_11
        isCoreLibraryDesugaringEnabled = true
    }

    kotlinOptions {
        jvmTarget = "11"
    }

    buildFeatures {
        compose = true
        buildConfig = true
    }

    composeOptions {
        kotlinCompilerExtensionVersion = "1.5.15"
    }

    testOptions {
        unitTests {
            isIncludeAndroidResources = true
            isReturnDefaultValues = true
        }
    }

    androidResources {
        noCompress += listOf("ogg", "webp")
    }
}

dependencies {
    coreLibraryDesugaring("com.android.tools:desugar_jdk_libs_nio:2.1.4")

    // Web radio player.
    implementation("androidx.media3:media3-exoplayer:1.11.0")
    implementation("androidx.media3:media3-common:1.11.0")

    implementation(libs.androidx.core.ktx)
    implementation(libs.androidx.appcompat)
    implementation(libs.material)
    implementation(libs.androidx.activity)

    implementation(platform("androidx.compose:compose-bom:2024.12.01"))
    implementation("androidx.compose.ui:ui")
    implementation("androidx.compose.ui:ui-graphics")
    implementation("androidx.compose.ui:ui-tooling-preview")
    implementation("androidx.compose.material3:material3")
    implementation("androidx.compose.material:material-icons-extended")
    implementation("androidx.compose.foundation:foundation")
    implementation("androidx.activity:activity-compose:1.8.2")
    implementation("androidx.lifecycle:lifecycle-viewmodel-compose:2.7.0")
    implementation("androidx.lifecycle:lifecycle-runtime-compose:2.7.0")

    implementation("com.google.dagger:hilt-android:2.48.1")
    implementation("androidx.hilt:hilt-navigation-compose:1.1.0")
    ksp("com.google.dagger:hilt-compiler:2.48.1")

    implementation("androidx.datastore:datastore-preferences:1.0.0")
    implementation("io.coil-kt:coil-compose:2.5.0")
    // Applies the Compose baseline profiles on the device, so lists are compiled ahead of time instead of interpreted.
    implementation("androidx.profileinstaller:profileinstaller:1.3.1")

    // HTTP client
    implementation("com.squareup.okhttp3:okhttp:4.12.0")

    implementation("org.jetbrains.kotlinx:kotlinx-coroutines-android:1.7.3")


    testImplementation(libs.junit)
    testImplementation("org.jetbrains.kotlinx:kotlinx-coroutines-test:1.7.3")
    testImplementation("org.json:json:20240303")
}
