plugins {
    kotlin("jvm")
    kotlin("plugin.serialization")
}

// Zajednički DTO-ovi između servera (core) i TV aplikacije.
dependencies {
    api("org.jetbrains.kotlinx:kotlinx-serialization-json:1.9.0")
}

kotlin { jvmToolchain(17) }

// KB_VERSION za sve module: pravi se iz tribeplay.version (gradle.properties)
val appVersion = providers.gradleProperty("tribeplay.version")
val genVersion = tasks.register("genVersion") {
    val v = appVersion
    val out = layout.buildDirectory.dir("generated/version")
    inputs.property("version", v)
    outputs.dir(out)
    doLast {
        val f = out.get().file("kb/core/Version.kt").asFile
        f.parentFile.mkdirs()
        f.writeText("package kb.core\n\nconst val KB_VERSION = \"${v.get()}\"\n")
    }
}
kotlin.sourceSets["main"].kotlin.srcDir(genVersion)
