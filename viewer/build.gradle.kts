import org.jetbrains.compose.desktop.application.dsl.TargetFormat

plugins {
    kotlin("jvm")
    kotlin("plugin.compose")
    kotlin("plugin.serialization")
    id("org.jetbrains.compose")
}

// Tribe Play Plejer: samo gledanje (laptop) — nalazi servere u mreži, pregled biblioteke kao na TV-u, VLC plejer.
dependencies {
    implementation(project(":player"))
    implementation(compose.desktop.currentOs)
    implementation(compose.material3)
    implementation(compose.materialIconsExtended)
}

compose.desktop {
    application {
        mainClass = "kb.viewer.MainKt"
        jvmArgs += listOf("-Dfile.encoding=UTF-8", "-Xmx512m")
        nativeDistributions {
            targetFormats(TargetFormat.Msi, TargetFormat.Exe)
            packageName = "TribePlayPlejer"
            packageVersion = providers.gradleProperty("tribeplay.version").get()
            description = "Tribe Play Plejer"
            vendor = "Tribe Play"
            includeAllModules = true
            appResourcesRootDir.set(rootProject.file("vlc-runtime"))
            windows {
                iconFile.set(rootProject.file("desktop/icons/icon.ico"))
                menuGroup = "Tribe Play"
                shortcut = true
                menu = true
                dirChooser = true
                upgradeUuid = "8d3e21a4-6f0b-4c59-b7e2-3a91c5d07f42"
            }
        }
    }
}

// „ć" u korisničkom imenu lomi skiko iz %USERPROFILE%\.skiko → držimo ga pod projektom
val skikoDir = rootProject.file(".skiko").absolutePath
tasks.withType<JavaExec>().configureEach { systemProperty("skiko.data.path", skikoDir) }

