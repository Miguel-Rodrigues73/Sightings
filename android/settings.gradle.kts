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
include(":feature:auth", ":feature:feed")
// Added as they are built: :feature:sighting, :feature:capture, :feature:profile,
// :feature:lists, :feature:messages, :feature:dashboard
