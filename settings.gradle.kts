// 配置 Gradle 插件与依赖的仓库、仓库优先策略和 app 模块入口。

pluginManagement {
    repositories {
        // 插件解析限制 Google 仓库的组范围，业务依赖由下方的仓库策略统一管理。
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
// 禁止模块自行追加仓库，避免子项目解析到不同来源的依赖。
dependencyResolutionManagement {
    repositoriesMode.set(RepositoriesMode.FAIL_ON_PROJECT_REPOS)
    repositories {
        google()
        mavenCentral()
    }
}

rootProject.name = "Hushtape"
include(":app")
