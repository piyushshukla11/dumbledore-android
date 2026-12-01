pluginManagement {
    repositories {
        google()
        mavenCentral()
        gradlePluginPortal()
    }
}

dependencyResolutionManagement {
    repositoriesMode.set(RepositoriesMode.FAIL_ON_PROJECT_REPOS)
    repositories {
        google()
        mavenCentral()
    }
}

rootProject.name = "dumbledore-android"

// The protocol library is plain Kotlin and builds anywhere with a JDK.
include(":core")

// The app needs the Android SDK. Without one (ANDROID_HOME, ANDROID_SDK_ROOT or a
// local.properties file) only the library is built, so `./gradlew :core:test` still works.
val hasAndroidSdk = System.getenv("ANDROID_HOME") != null ||
    System.getenv("ANDROID_SDK_ROOT") != null ||
    file("local.properties").exists()
if (hasAndroidSdk) {
    include(":app")
}
