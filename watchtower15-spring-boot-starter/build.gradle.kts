plugins {
    id("wt15.java-library")
    id("wt15.checks")
    id("wt15.publishing")
}

wt15 {
    // spring-boot-configuration-processor claims only some annotations (D32).
    lintOff.add("processing")
}

val bootVersion = Wt15Sets.version(project, "spring-boot")

dependencies {
    // The starter's tests run on one Boot line's own managed versions, never overridden (D33).
    compileOnly(platform("org.springframework.boot:spring-boot-dependencies:$bootVersion"))
    annotationProcessor(platform("org.springframework.boot:spring-boot-dependencies:$bootVersion"))
    testImplementation(platform("org.springframework.boot:spring-boot-dependencies:$bootVersion"))
    api(project(":watchtower15-java"))
    compileOnly("org.springframework.boot:spring-boot-autoconfigure")
    compileOnly("org.springframework.boot:spring-boot-actuator")
    compileOnly(project(":watchtower15-logback"))
    compileOnly(project(":watchtower15-log4j2"))
    compileOnly(project(":watchtower15-micrometer"))
    compileOnly("ch.qos.logback:logback-classic")
    compileOnly("org.apache.logging.log4j:log4j-core")
    compileOnly("io.micrometer:micrometer-core")
    compileOnly("org.springframework.boot:spring-boot-micrometer-metrics")
    compileOnly("org.springframework:spring-test")
    annotationProcessor("org.springframework.boot:spring-boot-configuration-processor")
    testImplementation("org.springframework.boot:spring-boot-autoconfigure")
    testImplementation("org.springframework.boot:spring-boot-test")
    testImplementation("org.springframework.boot:spring-boot-actuator-autoconfigure")
    testImplementation("org.assertj:assertj-core")
    testImplementation(project(":watchtower15-logback"))
    testImplementation(project(":watchtower15-log4j2"))
    testImplementation(project(":watchtower15-micrometer"))
    testImplementation("ch.qos.logback:logback-classic")
    testImplementation("org.apache.logging.log4j:log4j-core")
    testImplementation("io.micrometer:micrometer-core")
    testImplementation("org.springframework.boot:spring-boot-micrometer-metrics")
    testImplementation("org.springframework.boot:spring-boot-micrometer-metrics-test")
    testImplementation("org.springframework:spring-test")
    testImplementation("tools.jackson.core:jackson-databind")
}

// The processor merges additional-spring-configuration-metadata.json, which it finds in the
// resources output only when that is built first.
tasks.named("compileJava") { inputs.files(tasks.named("processResources")) }

tasks.jar {
    manifest {
        attributes("Automatic-Module-Name" to "com.watchtower15.spring.boot")
    }
}

publishing {
    publications {
        create<MavenPublication>("maven") {
            from(components["java"])
            artifactId = "watchtower15-spring-boot-starter"
            pom {
                name.set("watchtower15-spring-boot-starter")
                description.set("The WatchTower15 SDK for Java: Spring Boot auto-configuration for the client, the aggregator, the log appenders and the Micrometer registry.")
            }
        }
    }
}
