plugins {
    java
    application
}

// -Psmoke.version=<v>, -Psmoke.source=registry|checkout, -Psmoke.staging=<the staging folder of `pack`>. There is no verification file: the smoke resolves what was
// just published, and the Gradle home it runs in is empty (the recipe sets it under /tmp).
val version = providers.gradleProperty("smoke.version").get()
val source = providers.gradleProperty("smoke.source").getOrElse("registry")
val staging = providers.gradleProperty("smoke.staging").getOrElse("/sdks/java/build/staging-deploy")
val bootVersion = "4.2.0"

repositories {
    // com.watchtower15 comes from the named source alone; every other module comes from Central alone.
    exclusiveContent {
        forRepository {
            if (source == "checkout") maven { url = uri(staging) } else mavenCentral()
        }
        filter { includeGroup("com.watchtower15") }
    }
    mavenCentral()
}

dependencies {
    implementation(platform("com.watchtower15:watchtower15-bom:$version"))
    implementation("com.watchtower15:watchtower15-java")
    implementation("com.watchtower15:watchtower15-logback")
    implementation("com.watchtower15:watchtower15-log4j2")
    implementation("com.watchtower15:watchtower15-micrometer")
    implementation("com.watchtower15:watchtower15-spring-boot-starter")
    implementation(platform("org.springframework.boot:spring-boot-dependencies:$bootVersion"))
    implementation("org.springframework.boot:spring-boot-starter")
    implementation("org.springframework.boot:spring-boot-micrometer-metrics")
    implementation("org.apache.logging.log4j:log4j-core")
    implementation("io.micrometer:micrometer-core")
}

tasks.compileJava { options.release.set(17) }

application { mainClass.set("com.watchtower15.smoke.Smoke") }
