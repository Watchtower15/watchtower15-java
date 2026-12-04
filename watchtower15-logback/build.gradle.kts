plugins {
    id("wt15.java-library")
    id("wt15.checks")
    id("wt15.publishing")
}

wt15 {
    modular.set(true)
    // javac's `module` lint flags the terminal digits of `watchtower15` in the module name (the name is the contract's).
    lintOff.add("module")
}

val logbackVersion = Wt15Sets.version(project, "logback")

dependencies {
    api(project(":watchtower15-java"))
    compileOnly("ch.qos.logback:logback-classic:$logbackVersion")
    testImplementation("ch.qos.logback:logback-classic:$logbackVersion")
}

publishing {
    publications {
        create<MavenPublication>("maven") {
            from(components["java"])
            artifactId = "watchtower15-logback"
            pom {
                name.set("watchtower15-logback")
                description.set("The WatchTower15 SDK for Java: a Logback appender that ships log lines to WatchTower15.")
            }
        }
    }
}
