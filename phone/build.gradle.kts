plugins {
    id("com.android.application")
    kotlin("android")
    kotlin("plugin.compose")
}

val appVersion = providers.gradleProperty("tribeplay.version").get()
// 1.2.3 → 10203, uvijek raste sa verzijom
val appVersionCode = appVersion.split(".").map { it.toInt() }.let { (a, b, c) -> a * 10000 + b * 100 + c }

// Server na telefonu: isto jezgro (:core) kao desktop, oko njega Android servis + ekran.
android {
    namespace = "com.kucnibioskop.phone"
    compileSdk = 36

    defaultConfig {
        applicationId = "com.kucnibioskop.server"
        minSdk = 23   // Android 6 (stari tableti, npr. Vivax)
        targetSdk = 34
        versionCode = appVersionCode
        versionName = appVersion
        ndk { abiFilters += setOf("arm64-v8a", "armeabi-v7a") }
    }

    buildTypes {
        release {
            isMinifyEnabled = false
            signingConfig = signingConfigs.getByName("debug")
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
        // java.time / java.nio.file / novije Java kolekcije i na Androidu 6–7
        isCoreLibraryDesugaringEnabled = true
    }

    buildFeatures { compose = true }
    lint { checkReleaseBuilds = false }

    packaging {
        // sqlite native biblioteka ide iz jniLibs (mora biti raspakovana na disk da bi se smjela učitati)
        jniLibs.useLegacyPackaging = true
        resources.excludes += setOf(
            "META-INF/{AL2.0,LGPL2.1}", "META-INF/INDEX.LIST", "META-INF/DEPENDENCIES",
            "META-INF/io.netty.versions.properties", "META-INF/versions/9/previous-compilation-data.bin",
            "META-INF/versions/9/OSGI-INF/MANIFEST.MF",
            "org/sqlite/native/**", // desktop/ostale platforme iz jar-a — ne trebaju
        )
    }
}

kotlin { jvmToolchain(17) }

dependencies {
    implementation(project(":core"))
    coreLibraryDesugaring("com.android.tools:desugar_jdk_libs_nio:2.1.5")

    val bom = platform("androidx.compose:compose-bom:2025.05.00")
    implementation(bom)
    implementation("androidx.compose.ui:ui")
    implementation("androidx.compose.foundation:foundation")
    implementation("androidx.compose.material3:material3")
    implementation("androidx.compose.material:material-icons-extended")
    implementation("androidx.activity:activity-compose:1.10.1")
    implementation("androidx.core:core-ktx:1.16.0")
    implementation("org.jetbrains.kotlinx:kotlinx-coroutines-android:1.10.2")
}
