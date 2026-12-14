pluginManagement {
    repositories {
        google()
        mavenCentral()
        gradlePluginPortal()
    }
}

dependencyResolutionManagement {
    repositoriesMode = RepositoriesMode.FAIL_ON_PROJECT_REPOS
    repositories {
        google()
        mavenCentral()
        // live-updates-compat is published through JitPack. Scoped to its group, so no other
        // dependency is ever looked up there.
        maven("https://jitpack.io") {
            content { includeGroup("com.github.tigerduck-app") }
        }
    }
}

rootProject.name = "IslandCheck"
include(":app")