plugins {
    id("wt15.java-library")
    id("wt15.checks")
    id("wt15.publishing")
}

val micrometerVersion = Wt15Sets.version(project, "micrometer")

dependencies {
    api(project(":watchtower15-java"))
    compileOnly("io.micrometer:micrometer-core:$micrometerVersion")
    testImplementation("io.micrometer:micrometer-core:$micrometerVersion")
}

tasks.jar {
    manifest {
        attributes("Automatic-Module-Name" to "com.watchtower15.micrometer")
    }
}

publishing {
    publications {
        create<MavenPublication>("maven") {
            from(components["java"])
            artifactId = "watchtower15-micrometer"
            pom {
                name.set("watchtower15-micrometer")
                description.set("The WatchTower15 SDK for Java: a Micrometer registry that publishes meters to WatchTower15.")
            }
        }
    }
}
