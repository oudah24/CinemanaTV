pluginManagement {
    repositories {
        google()
        // Google's copy of Maven Central is asked first: Maven Central's own server refuses GitHub's machines at
        // times (429, "too many requests": builds 120 and 126). Anything the copy lacks still comes from Maven Central.
        maven("https://storage.googleapis.com/maven-central/maven2/")
        mavenCentral()
        gradlePluginPortal()
    }
}
dependencyResolutionManagement {
    repositoriesMode.set(RepositoriesMode.FAIL_ON_PROJECT_REPOS)
    repositories {
        google()
        maven("https://storage.googleapis.com/maven-central/maven2/")      // (see pluginManagement)
        mavenCentral()
    }
}
rootProject.name = "CinemanaTV"
include(":app")
