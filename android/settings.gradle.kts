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

rootProject.name = "Sightings"

include(":app")
include(":core:data", ":core:ui")
include(":feature:auth", ":feature:feed", ":feature:sighting")
// Added as they are built: :feature:capture, :feature:profile,
// :feature:lists, :feature:messages, :feature:dashboard
