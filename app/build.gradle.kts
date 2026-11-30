plugins {
    alias(libs.plugins.android)
    alias(libs.plugins.compose)
}
android {
    namespace = "ua.olex.files"
    compileSdk { version = release(37) { minorApiLevel = 1 } }
    defaultConfig {
        applicationId = "ua.olex.files"
        minSdk = 35
        targetSdk = 37
        ndk { abiFilters += "arm64-v8a" }
        val code = (System.getenv("GITHUB_RUN_NUMBER") ?: "1").toLong()
        require(code in 1..2100000000)
        versionCode = code.toInt()
        versionName = code.toString()
        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
    }
    buildFeatures { compose = true }
    testOptions { unitTests.isIncludeAndroidResources = true }
    buildTypes {
        release {
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"), "proguard-rules.pro")
        }
    }
    lint {
        warningsAsErrors = true
        // Use the owner's pinned versions and arm64-only device configuration.
        disable += setOf("GradleDependency", "AndroidGradlePluginVersion", "NewerVersionAvailable", "ChromeOsAbiSupport", "UseKtx")
    }
}
dependencies {
    implementation(project(":family"))
    implementation(project(":core:fs"))
    implementation(project(":core:ops"))
    implementation(project(":core:archive"))
    implementation(project(":core:apps"))
    implementation(project(":core:network"))
    implementation(libs.shizuku.provider)
    implementation(libs.lifecycle.runtime.compose)
    implementation(libs.lifecycle.viewmodel.compose)
    implementation(libs.coroutines.android)
    implementation(libs.core.ktx)
    implementation(platform(libs.compose.bom))
    testImplementation(libs.junit)
    testImplementation(libs.coroutines.test)
    testImplementation(testFixtures(project(":core:fs")))
    testImplementation(libs.robolectric)
    testImplementation(platform(libs.compose.bom))
    testImplementation(libs.compose.ui.test.junit4)
    debugImplementation(libs.compose.ui.test.manifest)
    androidTestImplementation(libs.androidx.junit)
    androidTestImplementation(libs.test.runner)
    androidTestImplementation(libs.coroutines.android)
}

