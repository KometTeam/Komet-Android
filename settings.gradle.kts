pluginManagement {
    repositories {
        google()
        mavenCentral()
        gradlePluginPortal()
    }
    plugins {
        id("com.android.application") version "8.11.1" apply false
        id("com.android.library") version "8.11.1" apply false
        id("org.jetbrains.kotlin.android") version "2.2.20" apply false
        id("org.jetbrains.kotlin.plugin.compose") version "2.2.20" apply false
        id("org.jetbrains.kotlin.plugin.serialization") version "2.2.20" apply false
        id("com.google.devtools.ksp") version "2.2.20-2.0.4" apply false
    }
}

dependencyResolutionManagement {
    repositoriesMode.set(RepositoriesMode.FAIL_ON_PROJECT_REPOS)
    repositories {
        google()
        mavenCentral()
        maven {
            url = uri("external/kolibri-sdk/bindings/kotlin/android/build/repo")
            content { includeGroup("kolibri") }
        }
    }
}

rootProject.name = "Komet"
include(":app")
include(":kometcrypto")
include(":opus")

project(":kometcrypto").projectDir = file("native/kometcrypto")
project(":opus").projectDir = file("native/opus")
