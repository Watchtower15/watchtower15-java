plugins {
    `java-library`
    `maven-publish`
}

group = providers.gradleProperty("group").get()
version = providers.gradleProperty("version").get()

repositories {
    mavenCentral()
}

java {
    withSourcesJar()
    withJavadocJar()
}

tasks.withType<JavaCompile>().configureEach {
    options.release.set(17)
    options.encoding = "UTF-8"
}

dependencies {
    testImplementation(platform("org.junit:junit-bom:5.11.4"))
    testImplementation("org.junit.jupiter:junit-jupiter")
    testRuntimeOnly("org.junit.platform:junit-platform-launcher")
}

tasks.test {
    useJUnitPlatform()
}

publishing {
    publications {
        create<MavenPublication>("maven") {
            from(components["java"])
            artifactId = "watchtower15-java"
            pom {
                name.set("watchtower15-java")
                description.set("The WatchTower15 SDK for Java")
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
    repositories {
        maven {
            name = "staging"
            url = uri(layout.buildDirectory.dir("staging-deploy"))
        }
    }
}
