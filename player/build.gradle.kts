plugins {
    kotlin("jvm")
    kotlin("plugin.compose")
    kotlin("plugin.serialization")
    id("org.jetbrains.compose")
}

// Plejer na VLC-u (libVLC preko vlcj): video crta VLC (HW dekodiranje, HDR), kontrole i titlove crta Compose.
dependencies {
    api(project(":api"))
    api("com.squareup.okhttp3:okhttp:4.12.0")
    api("uk.co.caprica:vlcj:4.8.3")
    implementation(compose.desktop.currentOs)
    api("org.jetbrains.kotlinx:kotlinx-coroutines-swing:1.10.2")
    implementation(compose.material3)
    implementation(compose.materialIconsExtended)
}

// proba: gradlew :player:probaj --args="http://127.0.0.1:8696 movie 63"
tasks.register<JavaExec>("probaj") {
    classpath = sourceSets["main"].runtimeClasspath
    mainClass.set("kb.player.DevMainKt")
    systemProperty("skiko.data.path", rootProject.file(".skiko").absolutePath)
    jvmArgs("-Dfile.encoding=UTF-8")
}

