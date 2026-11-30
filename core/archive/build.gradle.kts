plugins { alias(libs.plugins.android.library) }

android {
    namespace = "ua.olex.files.archive"
    compileSdk { version = release(37) { minorApiLevel = 1 } }
    defaultConfig {
        minSdk = 35
        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
    }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    testOptions {
        unitTests.isIncludeAndroidResources = true
        unitTests.all { it.environment("LC_ALL", "C.UTF-8"); it.jvmArgs("-Dsun.jnu.encoding=UTF-8", "-Dfile.encoding=UTF-8") }
    }
    // The fixtures live once, at the repository root, and are read by both the JVM tests and the device tests.
    sourceSets["androidTest"].assets.srcDir("../../testdata/archives")
    lint {
        warningsAsErrors = true
        disable += setOf("GradleDependency", "AndroidGradlePluginVersion", "NewerVersionAvailable", "ChromeOsAbiSupport", "UseKtx")
    }
}

dependencies {
    api(project(":core:ops"))
    implementation(libs.commons.compress)
    implementation(libs.xz)
    implementation(libs.zip4j)
    implementation(libs.libarchive)
    testImplementation(libs.junit)
    testImplementation("org.json:json:20250517")
    testImplementation(libs.coroutines.test)
    androidTestImplementation(libs.androidx.junit)
    androidTestImplementation(libs.test.runner)
}
