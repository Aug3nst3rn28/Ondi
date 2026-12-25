import org.jetbrains.kotlin.gradle.dsl.JvmTarget

// Plain Kotlin on purpose: no Android imports, so its tests run in about a second.
plugins {
    alias(libs.plugins.kotlin.jvm)
}

java {
    sourceCompatibility = JavaVersion.VERSION_17
    targetCompatibility = JavaVersion.VERSION_17
}

kotlin {
    compilerOptions { jvmTarget.set(JvmTarget.JVM_17) }
}

dependencies {
    api(libs.kotlinx.coroutines.core)
    testImplementation(libs.junit4)
    // Runs the text reader's models in the tests. The app has the Android one.
    testImplementation(libs.onnxruntime.jvm)
}
