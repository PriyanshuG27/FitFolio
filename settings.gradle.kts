pluginManagement {
    repositories {
        google {
            content {
                includeGroupByRegex("com\\.android.*")
                includeGroupByRegex("com\\.google.*")
                includeGroupByRegex("androidx.*")
            }
        }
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

rootProject.name = "FitFolio"

// Milestone 1A-1D Phase 1 MVP modules
include(":app")
include(":core:model")
include(":core:scoring")
include(":core:database")
include(":core:ml")
include(":core:ui")
include(":feature:wardrobe")
include(":feature:morningfeed")
