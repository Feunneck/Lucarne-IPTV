plugins { kotlin("jvm") version "2.2.21"; id("org.jetbrains.compose") version "1.10.3"; id("org.jetbrains.kotlin.plugin.compose") version "2.2.21" }
dependencies { implementation(compose.desktop.currentOs); implementation("net.java.dev.jna:jna:5.17.0"); implementation("net.java.dev.jna:jna-platform:5.17.0") }
compose.desktop.application { mainClass = "MainKt"; jvmArgs("-Djna.library.path=" + (System.getenv("MPV") ?: "")) }
