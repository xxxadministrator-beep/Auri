plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
    id("org.jetbrains.kotlin.plugin.compose")
}

kotlin {
    compilerOptions {
        jvmTarget.set(org.jetbrains.kotlin.gradle.dsl.JvmTarget.JVM_17)
    }
}

android {
    namespace = "com.example.calmbuds"
    compileSdk = 37
    buildToolsVersion = "36.0.0"

    defaultConfig {
        // NOTE: Kept as "com.example.calmbuds" so existing v2.1.1 users can overwrite-upgrade cleanly.
        // Before submitting to app stores (MI/OPPO/vivo/Huawei/Coolapk), migrate once to a unique
        // reverse-domain ID (e.g. "app.auri.headset") and lock your permanent release keystore.
        applicationId = "com.example.calmbuds"
        minSdk = 28 // Android 9+ required for DynamicsProcessing API
        targetSdk = 37
        versionCode = 22
        versionName = "2.2.5"
    }

    signingConfigs {
        val ks = rootProject.file("keystore/calmbuds-release.jks")
        val storePass = System.getenv("CALMBUDS_STORE_PASS")
        val keyPass = System.getenv("CALMBUDS_KEY_PASS")
        if (ks.exists() && !storePass.isNullOrBlank() && !keyPass.isNullOrBlank()) {
            create("release") {
                storeFile = ks
                storePassword = storePass
                keyAlias = System.getenv("CALMBUDS_KEY_ALIAS") ?: "calmbuds"
                keyPassword = keyPass
            }
        }
    }

    buildTypes {
        release {
            isMinifyEnabled = true
            isShrinkResources = true
            signingConfigs.findByName("release")?.let { releaseSigning ->
                signingConfig = releaseSigning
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
    }

    buildFeatures {
        compose = true
    }
}

dependencies {
    implementation("androidx.core:core-ktx:1.13.1")
    implementation("androidx.lifecycle:lifecycle-runtime-ktx:2.8.6")
    implementation("androidx.lifecycle:lifecycle-viewmodel-ktx:2.8.6")
    implementation("androidx.activity:activity-compose:1.9.2")

    implementation(platform("androidx.compose:compose-bom:2024.09.02"))
    implementation("androidx.compose.ui:ui")
    implementation("androidx.compose.ui:ui-graphics")
    implementation("androidx.compose.ui:ui-tooling-preview")
    implementation("androidx.compose.material3:material3")

    implementation("org.jetbrains.kotlinx:kotlinx-coroutines-android:1.9.0")

    debugImplementation("androidx.compose.ui:ui-tooling")
}
