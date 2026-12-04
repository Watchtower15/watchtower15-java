plugins {
    id("wt15.java-library")
    id("wt15.checks")
    id("wt15.publishing")
}

wt15 {
    // javac's `module` lint names both the qualified export's unseen target and the terminal digits of `watchtower15` (D30).
    lintOff.add("module")
}

dependencies {
    api(libs.jspecify)
    implementation("com.fasterxml.jackson.core:jackson-core:${Wt15Sets.version(project, "jackson-core")}")
}

publishing {
    publications {
        create<MavenPublication>("maven") {
            from(components["java"])
            artifactId = "watchtower15-java"
            pom {
                name.set("watchtower15-java")
                description.set("The WatchTower15 SDK for Java: the API client, the ingest publishers, the metrics aggregator and the log shipper.")
            }
        }
    }
}
