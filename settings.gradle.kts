pluginManagement {
    includeBuild("build-logic")
}

rootProject.name = "watchtower15-java"

dependencyResolutionManagement {
    repositoriesMode.set(RepositoriesMode.FAIL_ON_PROJECT_REPOS)
    repositories {
        mavenCentral()
    }
}

include(
    ":watchtower15-java",
    ":watchtower15-logback",
    ":watchtower15-log4j2",
    ":watchtower15-micrometer",
    ":watchtower15-spring-boot-starter",
    ":watchtower15-bom",
    ":integration-tests",
    ":module-path-test",
)

// The conformance runner lives outside java/, so it is never in the public split (D35); it joins the build once it exists.
val conformanceRunner = file("../conformance/runners/java")
if (conformanceRunner.isDirectory) {
    include(":conformance-runner")
    project(":conformance-runner").projectDir = conformanceRunner
}
