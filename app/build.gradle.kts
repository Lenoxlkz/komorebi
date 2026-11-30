plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.ksp)
    // Built-in Kotlin (AGP 9) compiles Kotlin; this plugin adds the Compose
    // compiler and aligns the built-in KGP to 2.4.21.
    alias(libs.plugins.kotlin.compose)
    alias(libs.plugins.ktlint)
}

android {
    namespace = "app.komorebi"
    // Compile against Android 17 with QPR extension level 2 (37.2): required by the
    // AAR metadata of the stable Compose stack (compose 1.13 needs >= 37.1).
    compileSdk {
        version = release(37) {
            minorApiLevel = 2
        }
    }

    defaultConfig {
        applicationId = "app.komorebi"
        minSdk = 26
        targetSdk = 37
        // #23: 1.0.0 closes the beta — pure numeric tags are the updater's
        // contract (#17 parses `v1.0.0`; dashes would be ignored).
        versionCode = 2
        versionName = "1.0.0"
    }

    signingConfigs {
        // Beta signing (#23, DECISIONS D-010): the keystore is committed on
        // purpose — releases must keep certificate continuity for the
        // in-app updater (AppUpdateVerifier compares certificates), and a
        // key that lived only in CI secrets would be lost to a recycled
        // sandbox. Rotate for production.
        create("release") {
            storeFile = rootProject.file("release/komorebi-beta.keystore")
            storePassword = "komorebi-beta-2026"
            keyAlias = "komorebi-beta"
            keyPassword = "komorebi-beta-2026"
        }
    }

    buildTypes {
        release {
            signingConfig = signingConfigs.getByName("release")
            // Weight budget (spec §2): R8 full mode + resource shrinking (see gradle.properties).
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(
                getDefaultProguardFile("proguard-android-optimize.txt"),
                "proguard-rules.pro",
            )
        }
    }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    buildFeatures {
        compose = true
        // §11: BuildConfig.VERSION_NAME feeds the never-downgrade compare.
        buildConfig = true
    }
    testOptions {
        unitTests {
            // Robolectric (#4 DAO tests) needs the merged resources.
            isIncludeAndroidResources = true
        }
    }
}

ksp {
    // Room schema export: v1 gets frozen into the repo and committed (spec §6).
    arg("room.schemaLocation", "$projectDir/schemas")
}

dependencies {
    implementation(libs.androidx.core.ktx)
    implementation(libs.androidx.lifecycle.runtime.ktx)
    implementation(libs.androidx.lifecycle.viewmodel.compose)
    implementation(libs.androidx.activity.compose)

    implementation(platform(libs.androidx.compose.bom))
    implementation(libs.androidx.compose.ui)
    implementation(libs.androidx.compose.ui.tooling.preview)
    implementation(libs.androidx.compose.material3)
    implementation(libs.androidx.compose.material.icons)
    implementation(libs.androidx.navigation.compose)
    implementation(libs.androidx.webkit)
    implementation(libs.androidx.room.runtime)
    implementation(libs.androidx.room.ktx)
    ksp(libs.androidx.room.compiler)
    implementation(libs.androidx.datastore.preferences)
    implementation(libs.coil.compose)
    implementation(libs.coil.network.okhttp)
    // §3 video: Media3 on platform MediaCodec — no native libs (§2).
    implementation(libs.media3.exoplayer)
    implementation(libs.media3.exoplayer.hls)
    implementation(libs.media3.ui)
    implementation(libs.okhttp)
    implementation(libs.androidx.work.runtime)
    // §2/§14 (#22): installs the baseline profile on device.
    implementation(libs.androidx.profileinstaller)

    debugImplementation(libs.androidx.compose.ui.tooling)

    testImplementation(libs.robolectric)
    testImplementation(libs.androidx.test.ext.junit)
    testImplementation(libs.kotlinx.coroutines.test)
    testImplementation(libs.androidx.work.testing)
    testImplementation(libs.okhttp.mockwebserver)
    testImplementation(libs.org.json)
    testImplementation(libs.androidx.compose.ui.test.junit4)
    debugImplementation(libs.androidx.compose.ui.test.manifest)
}

tasks.withType<Test>().configureEach {
    testLogging {
        events("failed")
        exceptionFormat = org.gradle.api.tasks.testing.logging.TestExceptionFormat.FULL
    }
}
