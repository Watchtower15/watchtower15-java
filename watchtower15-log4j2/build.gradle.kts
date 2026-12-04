plugins {
    id("wt15.java-library")
    id("wt15.checks")
    id("wt15.publishing")
}

wt15 {
    modular.set(true)
    // javac's `module` lint flags the terminal digits of `watchtower15` and `log4j2` in the module name (the name is the contract's).
    lintOff.add("module")
    // The plugin processor claims only Log4j's annotations, so javac's `processing` lint would warn for the rest (D32).
    lintOff.add("processing")
    // Log4j's processor sees the core's generated sources through the module path: javac must not compile them implicitly (its processing warning is an error under -Werror).
    extraCompilerArgs.addAll("-Alog4j.graalvm.groupId=com.watchtower15", "-Alog4j.graalvm.artifactId=watchtower15-log4j2", "-implicit:none")
}

val log4jVersion = Wt15Sets.version(project, "log4j2")

dependencies {
    api(project(":watchtower15-java"))
    compileOnly("org.apache.logging.log4j:log4j-core:$log4jVersion")
    annotationProcessor("org.apache.logging.log4j:log4j-core:$log4jVersion")
    testImplementation("org.apache.logging.log4j:log4j-core:$log4jVersion")
}

publishing {
    publications {
        create<MavenPublication>("maven") {
            from(components["java"])
            artifactId = "watchtower15-log4j2"
            pom {
                name.set("watchtower15-log4j2")
                description.set("The WatchTower15 SDK for Java: a Log4j 2 appender that ships log lines to WatchTower15.")
            }
        }
    }
}
