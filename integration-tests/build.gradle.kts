plugins {
    id("wt15.java-library")
    id("wt15.checks")
}

val logbackVersion = Wt15Sets.version(project, "logback")
val log4jVersion = Wt15Sets.version(project, "log4j2")
val micrometerVersion = Wt15Sets.version(project, "micrometer")
val bootVersion = Wt15Sets.version(project, "spring-boot")

dependencies {
    testImplementation(platform("org.springframework.boot:spring-boot-dependencies:$bootVersion"))
    testImplementation(project(":watchtower15-java"))
    testImplementation(project(":watchtower15-logback"))
    testImplementation(project(":watchtower15-log4j2"))
    testImplementation(project(":watchtower15-micrometer"))
    testImplementation(project(":watchtower15-spring-boot-starter"))
    testImplementation("ch.qos.logback:logback-classic:$logbackVersion")
    testImplementation("org.apache.logging.log4j:log4j-core:$log4jVersion")
    testImplementation("io.micrometer:micrometer-core:$micrometerVersion")
    testImplementation("org.springframework.boot:spring-boot-autoconfigure")
    testImplementation("org.springframework.boot:spring-boot-test")
    testImplementation("org.assertj:assertj-core")
    testImplementation("org.springframework.boot:spring-boot-micrometer-metrics")
}

// The live suite needs the stack and the credentials SDK 10's script mints: it runs only when the recipe's
// `integration` names it (-Pwt15.live), so a plain `check` compiles it and skips it.
tasks.test {
    onlyIf { providers.gradleProperty("wt15.live").isPresent }
    // A live run is never up to date.
    outputs.upToDateWhen { false }
    testLogging {
        showStandardStreams = true
        events("passed", "failed", "skipped")
    }
}
