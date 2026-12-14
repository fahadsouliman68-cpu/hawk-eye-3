plugins {
    id("com.android.library")
    id("org.jetbrains.kotlin.android")
}

android {
    namespace = "game.hawkeye.vision"
    compileSdk = 36

    defaultConfig {
        minSdk = 29
        consumerProguardFiles("consumer-rules.pro")
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }

}

kotlin {
    compilerOptions {
        jvmTarget.set(org.jetbrains.kotlin.gradle.dsl.JvmTarget.JVM_17)
    }
}

dependencies {
    implementation("androidx.core:core-ktx:1.18.0")
    api("androidx.camera:camera-core:1.6.2")
    api("androidx.camera:camera-camera2:1.6.2")
    api("androidx.camera:camera-lifecycle:1.6.2")
    api("androidx.camera:camera-view:1.6.2")
    api("com.google.mediapipe:tasks-vision:0.10.35")
}
