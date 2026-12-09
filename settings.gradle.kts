pluginManagement {
    repositories {
        mavenCentral()
        gradlePluginPortal()
    }
}

dependencyResolutionManagement {
    repositories {
        mavenCentral()
    }
}

rootProject.name = "DARKROOM_ANDROID"

include(":core", ":engine", ":cli", ":inject", ":studio")
