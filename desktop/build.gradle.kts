import org.jetbrains.compose.desktop.application.dsl.TargetFormat

plugins {
    kotlin("jvm")
    kotlin("plugin.compose")
    id("org.jetbrains.compose")
}

dependencies {
    implementation(project(":core"))
    implementation(project(":player"))
    implementation(compose.desktop.currentOs)
    implementation(compose.material3)
    implementation(compose.materialIconsExtended)
}

compose.desktop {
    application {
        mainClass = "kb.desktop.MainKt"
        jvmArgs += listOf("-Dfile.encoding=UTF-8", "-Xmx768m")
        nativeDistributions {
            targetFormats(TargetFormat.Msi)
            packageName = "TribePlay"
            packageVersion = providers.gradleProperty("tribeplay.version").get()
            description = "Tribe Play media server"
            vendor = "Tribe Play"
            includeAllModules = true
            // VLC (libvlc + dodaci) za ugrađeni plejer → <app>\vlc preko compose.application.resources.dir
            appResourcesRootDir.set(rootProject.file("vlc-runtime"))
            windows {
                iconFile.set(project.file("icons/icon.ico"))
                menuGroup = "Tribe Play"
                upgradeUuid = "5b0f7c1e-3a52-4c7e-9d1a-6f2e8b4a9c11"
            }
        }
    }
}

// „ć" u korisničkom imenu lomi učitavanje skiko DLL-a iz %USERPROFILE%\.skiko → držimo ga pod projektom
val skikoDir = rootProject.file(".skiko").absolutePath
tasks.withType<JavaExec>().configureEach { systemProperty("skiko.data.path", skikoDir) }

// Alat: iz icons/icon.svg pravi PNG-ove i icon.ico
tasks.register<JavaExec>("genIcon") {
    group = "kb"
    classpath = sourceSets["main"].runtimeClasspath
    mainClass.set("kb.desktop.tools.IconGenKt")
    args(project.file("icons").absolutePath, project.file("src/main/resources").absolutePath,
        rootProject.file("core/src/main/resources").absolutePath, rootProject.file("tv/src/main/res").absolutePath)
}

// Alat: slike ekrana za README (folder slike). -Pdemo=<folder probne biblioteke> -Pport=<port za probni server>
tasks.register<JavaExec>("snapshots") {
    group = "kb"
    classpath = sourceSets["main"].runtimeClasspath
    mainClass.set("kb.desktop.tools.SnapshotsKt")
    args(rootProject.file("slike").absolutePath,
        providers.gradleProperty("demo").getOrElse(rootProject.file("_snapshots/_data").absolutePath), providers.gradleProperty("port").getOrElse(""))
    jvmArgs("-Dfile.encoding=UTF-8")
}
