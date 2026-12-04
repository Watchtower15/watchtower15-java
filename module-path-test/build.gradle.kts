plugins {
    id("wt15.java-library")
    id("wt15.checks")
}

// The module-path test (§3.6): the five jars, jackson-core, JSpecify, Logback, Log4j2 and Micrometer on the module path.
val modulePath: Configuration by configurations.creating {
    isCanBeConsumed = false
    isCanBeResolved = true
}

val logbackVersion = Wt15Sets.version(project, "logback")
val log4jVersion = Wt15Sets.version(project, "log4j2")
val micrometerVersion = Wt15Sets.version(project, "micrometer")

dependencies {
    modulePath(project(":watchtower15-java"))
    modulePath(project(":watchtower15-logback"))
    modulePath(project(":watchtower15-log4j2"))
    modulePath(project(":watchtower15-micrometer"))
    modulePath(project(":watchtower15-spring-boot-starter"))
    modulePath("ch.qos.logback:logback-classic:$logbackVersion")
    modulePath("org.apache.logging.log4j:log4j-core:$log4jVersion")
    modulePath("io.micrometer:micrometer-core:$micrometerVersion")
}

tasks.test {
    val files = modulePath.incoming.files
    inputs.files(files)
    jvmArgumentProviders.add(CommandLineArgumentProvider {
        listOf("-Dwt15.modulePath=" + files.files.joinToString(File.pathSeparator) { it.absolutePath })
    })
}
