plugins { alias(libs.plugins.android.library) }

android {
    namespace = "ua.olex.files.fs"
    compileSdk { version = release(37) { minorApiLevel = 1 } }
    defaultConfig { minSdk = 35 }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    buildFeatures { aidl = true }
    testFixtures { enable = true }
    testOptions {
        unitTests.isIncludeAndroidResources = true
        unitTests.all { it.environment("LC_ALL", "C.UTF-8"); it.jvmArgs("-Dsun.jnu.encoding=UTF-8", "-Dfile.encoding=UTF-8") }
    }
    lint {
        warningsAsErrors = true
        disable += setOf("GradleDependency", "AndroidGradlePluginVersion", "NewerVersionAvailable", "ChromeOsAbiSupport", "UseKtx")
    }
}

dependencies {
    api(project(":core:model"))
    api(libs.shizuku.api)
    implementation(libs.shizuku.provider)
    api(libs.coroutines.android)
    testFixturesApi(libs.junit)
    testFixturesApi(project(":core:model"))
    testImplementation(libs.junit)
    testImplementation(libs.robolectric)
}
