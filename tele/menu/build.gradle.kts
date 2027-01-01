import java.io.File

plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
    id("org.jetbrains.kotlin.plugin.compose")
    id("app.cash.paparazzi")
}

android {
    namespace = "io.lucarne.menu"
    compileSdk = 35
    defaultConfig {
        applicationId = "io.lucarne.menu"
        minSdk = 26
        targetSdk = 35
        versionCode = 1
        versionName = "1.0"
        // Facultatif : l'identifiant d'une appli Twitch (dev.twitch.tv). Sans lui, chacun saisit le sien dans les réglages du menu.
        buildConfigField("String", "TWITCH_CLIENT_ID", "\"" + (project.findProperty("twitchClientId") as String? ?: "").trim() + "\"")
    }
    // La même clé que l'appli : c'est ce qui autorise le menu à lui demander les nouveautés.
    val store = (project.findProperty("lucarneStore") as String?)?.let { File(it) }?.takeIf { it.exists() }
    signingConfigs {
        if (store != null) create("release") {
            storeFile = store
            storePassword = project.findProperty("lucarneStorePassword") as String?
            keyAlias = "lucarne"
            keyPassword = project.findProperty("lucarneStorePassword") as String?
        }
    }
    buildTypes {
        release {
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"), "proguard-rules.pro")
            signingConfig = signingConfigs.findByName("release") ?: signingConfigs.getByName("debug")
        }
    }
    compileOptions { sourceCompatibility = JavaVersion.VERSION_17; targetCompatibility = JavaVersion.VERSION_17 }
    kotlinOptions { jvmTarget = "17" }
    buildFeatures { compose = true; buildConfig = true }
}

dependencies {
    implementation(platform("androidx.compose:compose-bom:2025.02.00"))
    implementation("androidx.compose.ui:ui")
    implementation("androidx.compose.foundation:foundation")
    implementation("androidx.activity:activity-compose:1.9.3")
    implementation("androidx.lifecycle:lifecycle-runtime-compose:2.8.7")
    implementation("androidx.profileinstaller:profileinstaller:1.4.1")
    implementation("com.squareup.okhttp3:okhttp:4.12.0")
    implementation("org.jetbrains.kotlinx:kotlinx-coroutines-android:1.9.0")
    implementation("io.coil-kt:coil-compose:2.7.0")
    testImplementation("junit:junit:4.13.2")
}
