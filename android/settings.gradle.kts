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
include(":feature:auth", ":feature:feed", ":feature:sighting", ":feature:profile", ":feature:capture")
// Added as they are built:
// :feature:lists, :feature:messages, :feature:dashboard
