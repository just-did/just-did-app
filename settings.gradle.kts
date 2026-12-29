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
plugins {
    id("org.gradle.toolchains.foojay-resolver-convention") version "1.0.0"
}
// CI resolves exclusively from official repositories without rewriting this DSL.
val officialRepositories = providers.gradleProperty("jdUseOfficialRepositories").orNull
require(officialRepositories == null || officialRepositories == "true" || officialRepositories == "false") {
    "jdUseOfficialRepositories must be true or false"
}
dependencyResolutionManagement {
    repositoriesMode.set(RepositoriesMode.FAIL_ON_PROJECT_REPOS)
    repositories {
        // 1. 在这里添加你的国内镜像源
        if (officialRepositories != "true") {
            maven("https://maven.aliyun.com/repository/google") {
                content {
                    includeGroupByRegex("androidx.*")
                    includeGroupByRegex("com\\.android.*")
                    includeGroupByRegex("com\\.google.*")
                }
            }
        }
        google()
        mavenCentral()
        if (officialRepositories != "true") {
            maven("https://maven.aliyun.com/repository/central")
            maven("https://maven.aliyun.com/repository/public")
        }
        gradlePluginPortal()
    }
}

rootProject.name = "JustDid"
include(":app")
 