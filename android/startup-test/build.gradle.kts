plugins {
    alias(libs.plugins.android.application)
}

android {
    namespace = "me.kavishdevar.librepods.startuptest"
    compileSdk = 37

    defaultConfig {
        applicationId = "me.kavishdevar.librepods.startuptest"
        minSdk = 33
        targetSdk = 37
    }
}

// This is a separate emulator test harness. The app never depends on it.
androidComponents.beforeVariants(androidComponents.selector().withBuildType("release")) {
    it.enable = false
}
