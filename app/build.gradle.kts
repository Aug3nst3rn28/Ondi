import org.jetbrains.kotlin.gradle.dsl.JvmTarget

plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.compose)
    alias(libs.plugins.kotlin.serialization)
    alias(libs.plugins.ksp)
    alias(libs.plugins.hilt)
}

android {
    namespace = "my.ondi"
    compileSdk {
        version = release(libs.versions.compileSdk.get().toInt()) { minorApiLevel = libs.versions.compileSdkMinor.get().toInt() }
    }
    defaultConfig {
        applicationId = "my.ondi"
        minSdk = libs.versions.minSdk.get().toInt()
        targetSdk = libs.versions.targetSdk.get().toInt()
        versionCode = 2
        versionName = "1.1.0"
        // Whether this version can detect payments. The lite one can't.
        buildConfigField("boolean", "CAPTURE", "true")
    }
    // The languages in res/values, values-ms and values-zh. Without this, the libraries bring their words in every other one too.
    androidResources { localeFilters += listOf("en", "ms", "zh-rCN") }
    // Both build types share one id and one key, so switching between them on your phone keeps your records.
    buildTypes {
        release {
            // What phones run on. The text reader is most of the app's size, and it comes once for each of these.
            ndk { abiFilters += listOf("arm64-v8a", "armeabi-v7a") }
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"), "proguard-rules.pro")
            // This computer's debug key, so Android Studio can put the small version straight on your phone. Use a key of your own before publishing.
            signingConfig = signingConfigs.getByName("debug")
        }
        // The APK to share. Google Play Protect blocks a downloaded app that can read notifications, so this one can't:
        // src/lite/AndroidManifest.xml takes the listener out, and CAPTURE hides what leads to it.
        create("lite") {
            initWith(getByName("release"))
            ndk { abiFilters += listOf("arm64-v8a", "armeabi-v7a") }
            versionNameSuffix = "-lite"
            buildConfigField("boolean", "CAPTURE", "false")
            matchingFallbacks += "release"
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
    packaging {
        resources.excludes += "/META-INF/{AL2.0,LGPL2.1}"
        // Compressed, which makes the download much smaller. Android unpacks them when it installs the app.
        jniLibs.useLegacyPackaging = true
    }
}

kotlin {
    compilerOptions { jvmTarget.set(JvmTarget.JVM_17) }
}

dependencies {
    implementation(project(":data"))

    implementation(libs.androidx.core.ktx)
    implementation(libs.androidx.activity.compose)
    implementation(platform(libs.androidx.compose.bom))
    implementation(libs.androidx.compose.animation)
    implementation(libs.androidx.compose.foundation)
    implementation(libs.androidx.compose.material3)
    implementation(libs.androidx.compose.ui)
    implementation(libs.androidx.compose.ui.tooling.preview)
    debugImplementation(libs.androidx.compose.ui.tooling)

    implementation(libs.androidx.lifecycle.runtime.compose)
    implementation(libs.androidx.lifecycle.runtime.ktx)
    implementation(libs.androidx.lifecycle.viewmodel.navigation3)
    implementation(libs.androidx.navigation3.runtime)
    implementation(libs.androidx.navigation3.ui)
    implementation(libs.kotlinx.serialization.core)

    implementation(libs.hilt.android)
    ksp(libs.hilt.compiler)
    implementation(libs.androidx.hilt.viewmodel.compose)

    implementation(libs.androidx.camera.core)
    implementation(libs.androidx.camera.camera2)
    implementation(libs.androidx.camera.lifecycle)
    implementation(libs.androidx.camera.view)
    // The bundled variant. The "play-services" one downloads its model on first use, which breaks offline.
    implementation(libs.mlkit.text.recognition)
    // Runs the second text reader. Nothing in it can go online, unlike newer versions.
    implementation(libs.onnxruntime.android)
    implementation(libs.kotlinx.coroutines.android)

    testImplementation(libs.junit4)
}
