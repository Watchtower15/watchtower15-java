plugins {
    id("wt15.java-library")
    id("wt15.checks")
}

dependencies {
    testImplementation(project(":watchtower15-java"))
}
