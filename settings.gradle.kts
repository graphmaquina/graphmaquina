pluginManagement { includeBuild("graphmaquina-gradle-plugin") }

rootProject.name = "graphmaquina"
include("graphmaquina-core", "graphmaquina-processor", "graphmaquina-codegen", "graphmaquina-example",
        "graphmaquina-maven-plugin", "graphmaquina-test")
// Fray's Gradle plugin is third-party code that runs while the build is configured, so the build that holds the signing
// key leaves its module out. That build runs no tests; every other one runs the Fray tests with the unit tests.
if (!providers.environmentVariable("SIGNING_KEY").isPresent) {
    include("graphmaquina-fray")
}

dependencyResolutionManagement {
    repositoriesMode = RepositoriesMode.FAIL_ON_PROJECT_REPOS
    repositories { mavenCentral() }
}
