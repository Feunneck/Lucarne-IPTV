import org.jetbrains.compose.desktop.application.dsl.TargetFormat

plugins {
    kotlin("jvm") version "2.2.21"
    kotlin("plugin.serialization") version "2.2.21"
    id("org.jetbrains.compose") version "1.10.3"
    id("org.jetbrains.kotlin.plugin.compose") version "2.2.21"
}

/** La logique (catalogue, regroupements, guide, profils, sport, M3U…) est celle de l'appli Android : ces fichiers-là sont compilés tels quels. */
val android = file("../tele/app/src/main/java/io/lucarne/tv")
val propres = listOf("Secret", "Boitier", "HomeProvider", "Updates", "Compilation", "CrashLog", "Timeshift", "Reminders", "PrefsBackup", "WatchNext", "QualityOrder", "DemoDessin", "Lecture", "Commande")
val partage by tasks.registering(Sync::class) {
    from(android) {
        include("data/*.kt"); exclude(propres.map { "data/$it.kt" })
        include("ui/Choix.kt", "ui/Format.kt", "ui/GuideJours.kt", "ui/Minuterie.kt", "ui/TwitchEtat.kt", "ui/TraktEtat.kt", "v2/Model.kt", "v2/AccueilData.kt", "v2/DecouvrirData.kt")
    }
    into(layout.buildDirectory.dir("partage/io/lucarne/tv"))
}
kotlin { jvmToolchain(21); sourceSets.main { kotlin.srcDir(layout.buildDirectory.dir("partage")) } }
tasks.named("compileKotlin") { dependsOn(partage) }

dependencies {
    implementation(compose.desktop.currentOs)
    implementation("org.jetbrains.androidx.navigation:navigation-compose:2.9.2")
    implementation("androidx.datastore:datastore-preferences-core:1.1.7")
    implementation("com.squareup.okhttp3:okhttp:4.12.0")
    implementation("org.jetbrains.kotlinx:kotlinx-serialization-json:1.9.0")
    implementation("org.jetbrains.kotlinx:kotlinx-coroutines-swing:1.10.2")
    implementation("io.coil-kt.coil3:coil-compose:3.3.0")
    implementation("io.coil-kt.coil3:coil-network-okhttp:3.3.0")
    implementation("org.json:json:20250517")
    implementation("com.google.code.gson:gson:2.13.1")
    implementation("net.java.dev.jna:jna-platform:5.17.0")
    implementation("org.jmdns:jmdns:3.6.1")
    runtimeOnly("org.slf4j:slf4j-nop:2.0.17")
    testImplementation(kotlin("test-junit"))
}

tasks.test { useJUnit(); testLogging { events("failed", "passed", "skipped"); exceptionFormat = org.gradle.api.tasks.testing.logging.TestExceptionFormat.FULL }; maxHeapSize = "2g"; systemProperty("java.awt.headless", "true"); System.getenv("CAPTURES")?.let { systemProperty("captures", it) } }

/** La vraie fenêtre, pilotée à la souris et au clavier, contre le faux fournisseur ; les images vont dans essai/. */
tasks.register<JavaExec>("essaiReel") { classpath = sourceSets.test.get().runtimeClasspath; mainClass = "io.lucarne.tv.EssaiFenetreKt"; jvmArgs("-Dstdout.encoding=UTF-8", "-Dfile.encoding=UTF-8"); javaLauncher = javaToolchains.launcherFor { languageVersion = JavaLanguageVersion.of(21) }; workingDir = file("essai").apply { mkdirs() } }

compose.desktop.application {
    mainClass = "io.lucarne.tv.MainKt"
    jvmArgs("-Xmx1600m", "-XX:+UseSerialGC", "-XX:MinHeapFreeRatio=15", "-XX:MaxHeapFreeRatio=30", "-Dfile.encoding=UTF-8")
    nativeDistributions {
        targetFormats(TargetFormat.Msi)
        packageName = "Lucarne"; packageVersion = "3.0.0"; vendor = "Lucarne"; description = "Lucarne, lecteur IPTV"
        modules("java.naming", "java.sql", "java.management", "jdk.unsupported", "jdk.crypto.ec", "jdk.accessibility")
        // libmpv-2.dll y est déposé avant l'empaquetage (voir .github/workflows/windows.yml)
        appResourcesRootDir = layout.projectDirectory.dir("ressources")
        windows { iconFile = file("icones/lucarne.ico"); perUserInstall = true; shortcut = true; menu = true; menuGroup = "Lucarne"; upgradeUuid = "7d0c3c0e-5a0b-4f7e-9f5c-2b6f1c9f4a31" }
    }
}
