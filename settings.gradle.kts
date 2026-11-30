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

rootProject.name = "JarvisAssistant"

include(
    ":app",
    ":core:model",
    ":core:ui",
    ":core:network",
    ":core:security",
    ":core:database",
    ":core:permissions",
    ":ai-engine",
    ":voice-engine",
    ":wake-word-engine",
    ":vision-engine",
    ":memory-engine",
    ":notification-engine",
    ":device-control",
    ":automation-engine",
    ":assistant-service",
    ":feature:home",
    ":feature:conversation",
    ":feature:routines",
    ":feature:memory",
    ":feature:integrations",
    ":feature:settings",
)
