plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.plugin.compose")
}

val persistentStore = System.getenv("GROK_SIGNING_STORE_PATH").orEmpty()
val persistentStorePassword = System.getenv("GROK_SIGNING_STORE_PASSWORD").orEmpty()
val persistentAlias = System.getenv("GROK_SIGNING_KEY_ALIAS").orEmpty()
val persistentKeyPassword = System.getenv("GROK_SIGNING_KEY_PASSWORD").orEmpty()
val persistentSigning = listOf(persistentStore,persistentStorePassword,persistentAlias,persistentKeyPassword)
require(persistentSigning.all { it.isBlank() } || persistentSigning.all { it.isNotBlank() }) { "Persistent signing configuration incomplete" }
val usePersistentSigning = persistentSigning.all { it.isNotBlank() }

android {
    namespace = "com.suncli.groksocial"
    compileSdk = 35

    defaultConfig {
        applicationId = "com.suncli.lianyu"
        minSdk = 26
        targetSdk = 35
        testInstrumentationRunner = "com.suncli.groksocial.accessibility.CaptureRegressionInstrumentation"
        versionCode = 51
        versionName = "2.0.0-rc2"
    }

    // OPPO Find X7 uses arm64; keep a separate x86_64 APK for emulator smoke tests.
    splits {
        abi {
            isEnable = true
            reset()
            include("arm64-v8a", "x86_64")
            isUniversalApk = false
        }
    }
    buildFeatures { compose = true }

    signingConfigs {
        if (usePersistentSigning) {
            create("persistentTest") {
                storeFile = file(persistentStore)
                storeType = "PKCS12"
                storePassword = persistentStorePassword
                keyAlias = persistentAlias
                keyPassword = persistentKeyPassword
            }
        }
    }
    buildTypes {
        debug {
            if (usePersistentSigning) signingConfig = signingConfigs.getByName("persistentTest")
        }
        release {
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"), "proguard-rules.pro")
        }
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
    implementation(project(":core:feature-api"))
    implementation("com.microsoft.onnxruntime:onnxruntime-android:1.24.3")
    implementation(platform("androidx.compose:compose-bom:2024.12.01"))
    implementation("androidx.activity:activity-compose:1.9.3")
    implementation("androidx.compose.ui:ui")
    implementation("androidx.compose.ui:ui-tooling-preview")
    implementation("androidx.compose.material3:material3")
    implementation("androidx.compose.material:material-icons-extended")
    implementation("androidx.lifecycle:lifecycle-runtime-ktx:2.8.7")
    implementation("androidx.core:core-ktx:1.15.0")
    implementation("org.jetbrains.kotlinx:kotlinx-coroutines-android:1.9.0")
    implementation("com.google.mlkit:text-recognition-chinese:16.0.1")
    implementation("com.google.mlkit:image-labeling:17.0.9")
    implementation("com.alphacephei:vosk-android:0.3.75@aar")
    implementation("net.java.dev.jna:jna:5.18.1@aar")
    implementation("com.google.ai.edge.litertlm:litertlm-android:0.21.0")
    implementation("com.google.guava:guava:33.7.2-android")
    debugImplementation("androidx.compose.ui:ui-tooling")
    testImplementation("junit:junit:4.13.2")
}