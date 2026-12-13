pluginManagement { repositories { google(); mavenCentral(); gradlePluginPortal() } }
dependencyResolutionManagement {
    repositoriesMode.set(RepositoriesMode.FAIL_ON_PROJECT_REPOS)
    repositories { google(); mavenCentral() }
    // Fallback if vani/gradle/ did not get uploaded
    if (!file("gradle/libs.versions.toml").exists()) {
        versionCatalogs { create("libs") { from(files("libs.versions.toml")) } }
    }
}
rootProject.name = "Vani"
include(":app")
