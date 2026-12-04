plugins {
    `java-platform`
    id("wt15.publishing")
}

dependencies {
    constraints {
        api(project(":watchtower15-java"))
        api(project(":watchtower15-logback"))
        api(project(":watchtower15-log4j2"))
        api(project(":watchtower15-micrometer"))
        api(project(":watchtower15-spring-boot-starter"))
    }
}

publishing {
    publications {
        create<MavenPublication>("maven") {
            from(components["javaPlatform"])
            artifactId = "watchtower15-bom"
            pom {
                name.set("watchtower15-bom")
                description.set("The WatchTower15 SDK for Java: the bill of materials that keeps its five artifacts at one version.")
            }
        }
    }
}
