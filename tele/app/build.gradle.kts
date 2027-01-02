import java.io.File

plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
    id("org.jetbrains.kotlin.plugin.compose")
    id("org.jetbrains.kotlin.plugin.serialization")
    id("app.cash.paparazzi")
}

android {
    namespace = "io.lucarne.tv"
    compileSdk = 35

    defaultConfig {
        applicationId = "io.lucarne.tv"
        minSdk = 26
        targetSdk = 35
        versionCode = 13
        versionName = "3.0"
        // Clés facultatives : ~/.gradle/gradle.properties ou -P. Sans elles, l'appli marche ; chacun saisit la sienne dans les Réglages.
        fun key(name: String) = "\"" + (project.findProperty(name) as String? ?: "").trim() + "\""
        buildConfigField("String", "TMDB_API_KEY", key("tmdbKey"))
        buildConfigField("String", "FOOTBALLDATA_KEY", key("footballDataKey"))
        buildConfigField("String", "APISPORTS_KEY", key("apiSportsKey"))
        buildConfigField("String", "TWITCH_CLIENT_ID", key("twitchClientId"))
        buildConfigField("String", "GOOGLE_ID", key("googleId")); buildConfigField("String", "GOOGLE_SECRET", key("googleSecret"))
    }

    // Une version par famille de boîtiers ; ce qui change entre les deux est dans data/Boitier.kt.
    flavorDimensions += "boitier"
    productFlavors {
        create("shield") {
            dimension = "boitier"
            versionNameSuffix = " SHIELD"
            // Le système de la SHIELD tube est en 32 bits, et la Pro accepte les deux.
            ndk { abiFilters += "armeabi-v7a" }
            buildConfigField("boolean", "LIGHT", "false")
            buildConfigField("String", "DEVICE", "\"shield\"")
        }
        create("googletv") {
            dimension = "boitier"
            versionNameSuffix = " Google TV"
            ndk { abiFilters += listOf("armeabi-v7a", "arm64-v8a") }
            buildConfigField("boolean", "LIGHT", "false")
            buildConfigField("String", "DEVICE", "\"googletv\"")
        }
        create("freebox") {
            dimension = "boitier"
            versionNameSuffix = " Freebox Pop"
            // Android y tourne en 32 bits : un seul jeu de bibliothèques, un fichier plus léger.
            ndk { abiFilters += "armeabi-v7a" }
            buildConfigField("boolean", "LIGHT", "false")
            buildConfigField("String", "DEVICE", "\"freebox\"")
        }
        // Téléphones et pliants : même moteur, autre interface (src/mobile).
        create("mobile") {
            dimension = "boitier"
            versionCode = 14; versionName = "3.0.1"
            versionNameSuffix = " Fold"
            ndk { abiFilters += "arm64-v8a" }
            buildConfigField("boolean", "LIGHT", "false")
            buildConfigField("String", "DEVICE", "\"mobile\"")
        }
    }

    // Ce que les trois boîtiers ont en commun et que le téléphone remplace : la racine de l'interface.
    for (b in listOf("shield", "googletv", "freebox")) sourceSets.getByName(b).java.srcDir("src/tele/java")

    // Clé de signature hors du dépôt : lucarneStore, lucarneStorePassword. Sans elle, l'APK est signé avec la clé de débogage.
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

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    kotlinOptions { jvmTarget = "17" }
    buildFeatures { compose = true; buildConfig = true }
}

dependencies {
    val composeBom = platform("androidx.compose:compose-bom:2025.02.00")
    implementation(composeBom)
    implementation("androidx.compose.ui:ui")
    implementation("androidx.compose.foundation:foundation")
    implementation("androidx.tv:tv-material:1.0.0")
    implementation("androidx.activity:activity-compose:1.9.3")
    implementation("androidx.lifecycle:lifecycle-runtime-compose:2.8.7")
    implementation("androidx.lifecycle:lifecycle-viewmodel-compose:2.8.7")
    implementation("androidx.navigation:navigation-compose:2.8.9")
    implementation("androidx.datastore:datastore-preferences:1.1.1")
    // Profils de compilation (Compose + baseline-prof.txt de l'appli) installés même sans Play Store ;
    // sur Fire OS la compilation de fond passe rarement : on la lance aussi après chaque installation (cmd package compile)
    implementation("androidx.profileinstaller:profileinstaller:1.4.1")

    implementation("androidx.media3:media3-exoplayer:1.8.0")
    implementation("androidx.media3:media3-exoplayer-hls:1.8.0")
    implementation("androidx.media3:media3-ui:1.8.0")
    // Décodeur audio FFmpeg (AC3, E-AC3, DTS, TrueHD…) : du son même quand la TV ne décode pas la piste du film
    implementation("org.jellyfin.media3:media3-ffmpeg-decoder:1.8.0+1")

    implementation("com.squareup.okhttp3:okhttp:4.12.0")
    implementation("org.jetbrains.kotlinx:kotlinx-serialization-json:1.7.3")
    implementation("org.jetbrains.kotlinx:kotlinx-coroutines-android:1.9.0")
    implementation("io.coil-kt:coil-compose:2.7.0")

    // Chromecast, sur le téléphone seulement
    "mobileImplementation"("com.google.android.gms:play-services-cast-framework:22.0.0")

    testImplementation("junit:junit:4.13.2")
}

// Audit, rang 3 : rapports du compilateur Compose (stabilité des classes, fonctions sautables) avec -PcomposeReports
composeCompiler {
    if (project.hasProperty("composeReports")) {
        reportsDestination = layout.buildDirectory.dir("compose-reports")
        metricsDestination = layout.buildDirectory.dir("compose-reports")
    }
}
