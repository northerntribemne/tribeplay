pluginManagement {
    repositories {
        gradlePluginPortal()
        google()
        mavenCentral()
    }
}

dependencyResolutionManagement {
    repositories {
        google()
        mavenCentral()
    }
}

rootProject.name = "KucniBioskop"
include(":api", ":core", ":player", ":desktop", ":viewer", ":tv", ":phone")


