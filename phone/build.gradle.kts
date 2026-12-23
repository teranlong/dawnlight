plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.android)
    alias(libs.plugins.kotlin.compose)
    alias(libs.plugins.kotlin.serialization)
}

// Play upload key: from environment variables; without them release builds are unsigned.
val uploadKeystore: String? = System.getenv("DAWNLIGHT_KEYSTORE")

android {
    namespace = "com.dawnlight.smartalarm.phone"
    compileSdk = 36

    defaultConfig {
        // Must match the watch app (and share its signing key) for the Wear Data Layer to connect them.
        applicationId = "io.github.teranlong.dawnlight"
        minSdk = 33
        targetSdk = 36
        versionCode = System.getenv("DAWNLIGHT_VERSION_CODE")?.toInt() ?: 1
        versionName = "1.0.0"
    }
    signingConfigs {
        if (uploadKeystore != null) {
            create("release") {
                storeFile = rootProject.file(uploadKeystore)
                storePassword = System.getenv("DAWNLIGHT_KEYSTORE_PASSWORD")
                keyAlias = System.getenv("DAWNLIGHT_KEY_ALIAS")
                keyPassword = System.getenv("DAWNLIGHT_KEY_PASSWORD")
            }
        }
    }
    buildTypes {
        release {
            signingConfig = signingConfigs.findByName("release")
        }
        debug {
            applicationIdSuffix = ".debug"
            versionNameSuffix = "-debug"
        }
    }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    buildFeatures { compose = true }
    packaging { resources.excludes += "/META-INF/{AL2.0,LGPL2.1}" }
}

kotlin {
    compilerOptions { jvmTarget.set(org.jetbrains.kotlin.gradle.dsl.JvmTarget.JVM_17) }
}

dependencies {
    implementation(project(":shared"))
    implementation(libs.androidx.core.ktx)
    implementation(libs.androidx.activity.compose)
    implementation(platform(libs.compose.bom))
    implementation(libs.compose.ui)
    implementation(libs.compose.material3)
    implementation(libs.lifecycle.runtime.compose)
    implementation(libs.play.services.wearable)
}
