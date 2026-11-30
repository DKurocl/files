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
    // The fixtures live once, at the repository root, and the JVM tests read them there. The device tests need
    // only the RAR ones (and the expectations); Android's asset merger also refuses names such as plain.tar and plain.tar.gz together.
    sourceSets["androidTest"].assets.srcDir("build/fixture-assets")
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

val copyFixtureAssets = tasks.register<Copy>("copyFixtureAssets") {
    from("../../testdata/archives") { include("rar*.rar", "expected.json") }
    into(layout.buildDirectory.dir("fixture-assets"))
}
tasks.configureEach { if (name.endsWith("AndroidTestAssets")) dependsOn(copyFixtureAssets) }
