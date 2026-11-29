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
        // libadb-android (built-in Wireless-debugging pairing for one-tap Shizuku setup)
        maven("https://jitpack.io") { content { includeGroupByRegex("com[.]github[.]MuntashirAkon.*") } }
    }
}
rootProject.name = "ViewOnceWiFi"
include(":app")
