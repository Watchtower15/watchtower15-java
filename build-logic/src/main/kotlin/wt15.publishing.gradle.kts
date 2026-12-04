plugins {
    `maven-publish`
}

val publicationName = "maven"

publishing {
    repositories {
        maven {
            name = "staging"
            url = uri(rootProject.layout.projectDirectory.dir("build/staging-deploy"))
        }
    }
    publications.withType<MavenPublication>().configureEach {
        pom {
            url.set("https://github.com/watchtower15/watchtower15-java")
            licenses {
                license {
                    name.set("MIT License")
                    url.set("https://opensource.org/license/mit")
                }
            }
            developers {
                developer {
                    name.set("WatchTower15")
                    email.set("contact@watchtower15.com")
                    organization.set("WatchTower15 Incorporated")
                }
            }
            scm {
                connection.set("scm:git:https://github.com/watchtower15/watchtower15-java.git")
                developerConnection.set("scm:git:https://github.com/watchtower15/watchtower15-java.git")
                url.set("https://github.com/watchtower15/watchtower15-java")
            }
        }
    }
}
