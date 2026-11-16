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

rootProject.name = "emptor"
include(":app", ":collect", ":engine", ":contracts-kotlin")
include(":collect-preview")
project(":collect-preview").projectDir = file("collect/preview")
