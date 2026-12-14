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
        // live-updates-compat, which JitPack builds from its tags in tigerduck-app's own repo; it
        // takes no uploads. Exclusive both ways: nothing else is looked up on JitPack, and the
        // group nowhere else, so another repository cannot stand in for it.
        exclusiveContent {
            forRepository { maven("https://jitpack.io") }
            filter { includeGroup("com.github.tigerduck-app") }
        }
    }
}

rootProject.name = "IslandCheck"
include(":app")