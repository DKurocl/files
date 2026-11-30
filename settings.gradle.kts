pluginManagement {
    repositories {
        maven("https://maven-central.storage-download.googleapis.com/maven2/")
        google()
        gradlePluginPortal()
    }
}
dependencyResolutionManagement {
    repositories {
        maven("https://maven-central.storage-download.googleapis.com/maven2/")
        google()
    }
}
rootProject.name = "Files"
include(":app", ":benchmark", ":core:apps", ":core:archive", ":core:fs", ":core:model", ":core:network", ":core:ops", ":family")
