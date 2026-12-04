plugins {
    `java-library`
}

val wt15 = extensions.create<Wt15Extension>("wt15")
wt15.modular.convention(false)

java {
    withSourcesJar()
    withJavadocJar()
}

tasks.withType<JavaCompile>().configureEach {
    options.release.set(17)
    options.encoding = "UTF-8"
    options.compilerArgs.add("-parameters")
    options.compilerArgumentProviders.add(CommandLineArgumentProvider {
        val off = wt15.lintOff.getOrElse(emptyList())
        val lint = if (off.isEmpty()) "-Xlint:all" else "-Xlint:all," + off.joinToString(",") { "-$it" }
        listOf(lint, "-Werror") + wt15.extraCompilerArgs.getOrElse(emptyList())
    })
}

tasks.withType<Javadoc>().configureEach {
    options.encoding = "UTF-8"
    (options as StandardJavadocDocletOptions).apply {
        charSet = "UTF-8"
        docEncoding = "UTF-8"
        // javadoc otherwise writes its run date into every page, so the jar would differ on every build (D3).
        addBooleanOption("notimestamp", true)
    }
}

tasks.withType<AbstractArchiveTask>().configureEach {
    isPreserveFileTimestamps = false
    isReproducibleFileOrder = true
}

val junitVersion = Wt15Sets.version(project, "junit")

dependencies {
    "testImplementation"(platform("org.junit:junit-bom:$junitVersion"))
    "testImplementation"("org.junit.jupiter:junit-jupiter")
    "testRuntimeOnly"("org.junit.platform:junit-platform-launcher")
}

tasks.withType<Test>().configureEach {
    useJUnitPlatform()
    // The skeleton's version test reads gradle.properties from the build's root.
    workingDir = rootProject.projectDir
}
