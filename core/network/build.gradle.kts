plugins { alias(libs.plugins.android.library) }

android {
    namespace = "ua.olex.files.network"
    compileSdk { version = release(37) { minorApiLevel = 1 } }
    defaultConfig { minSdk = 35 }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    testOptions {
        unitTests.isIncludeAndroidResources = true
        unitTests.all { it.environment("LC_ALL", "C.UTF-8"); it.jvmArgs("-Dsun.jnu.encoding=UTF-8", "-Dfile.encoding=UTF-8") }
    }
    packaging {
        resources.excludes += setOf("META-INF/versions/**", "META-INF/*.kotlin_module", "META-INF/DEPENDENCIES", "META-INF/LICENSE*", "META-INF/NOTICE*", "META-INF/INDEX.LIST", "META-INF/MANIFEST.MF")
    }
    lint {
        warningsAsErrors = true
        // Flagged inside BouncyCastle's own jar (a TLS helper Files never calls); Files' own TLS uses OkHttp's default trust.
        disable += setOf("TrustAllX509TrustManager", "GradleDependency", "AndroidGradlePluginVersion", "NewerVersionAvailable", "ChromeOsAbiSupport", "UseKtx")
    }
}

dependencies {
    api(project(":core:fs"))
    implementation(libs.okhttp)
    implementation(libs.sshj)
    implementation(libs.smbj)
    implementation(libs.bc.prov)
    implementation(libs.bc.pkix)
    implementation(libs.slf4j.api)
    runtimeOnly(libs.slf4j.nop)
    testImplementation(libs.junit)
    testImplementation(libs.robolectric)
    testImplementation(testFixtures(project(":core:fs")))
    testImplementation(libs.sshd.core)
    testImplementation(libs.sshd.sftp)
    testImplementation(libs.tomcat.embed)
    testImplementation(libs.slf4j.nop)
}
