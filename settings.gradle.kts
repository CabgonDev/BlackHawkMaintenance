// Opcional: accessors tipados
enableFeaturePreview("TYPESAFE_PROJECT_ACCESSORS")

pluginManagement {
    includeBuild("build-logic")

    repositories {
        google {
            content {
                includeGroupByRegex("com\\.android.*")
                includeGroupByRegex("com\\.google.*")
                includeGroupByRegex("androidx.*")
            }
        }
        gradlePluginPortal()
        mavenCentral()
    }
}

plugins {
    id("com.android.application") version "9.5.3" apply false

    // Kotlin 2.5.0 is paired with the repository's KSP and Room versions.
    id("org.jetbrains.kotlin.android") version "2.5.0" apply false

    // Google services
    id("com.google.gms.google-services") version "4.6.0" apply false
    id("org.gradle.toolchains.foojay-resolver-convention") version "1.0.0"
}

dependencyResolutionManagement {
    repositoriesMode.set(RepositoriesMode.FAIL_ON_PROJECT_REPOS)
    repositories {
        google()
        mavenCentral()
        maven(url = "https://jitpack.io") // por PhotoView
    }
}

rootProject.name = "BlackHawkMaintenance"
include(":app")
