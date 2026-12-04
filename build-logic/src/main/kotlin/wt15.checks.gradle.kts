import com.diffplug.gradle.spotless.SpotlessExtension
import net.ltgt.gradle.errorprone.errorprone

plugins {
    java
}

val catalog = extensions.getByType<VersionCatalogsExtension>().named("libs")

if (Wt15Sets.fullAnalysis(project)) {
    apply(plugin = "net.ltgt.errorprone")
    apply(plugin = "com.diffplug.spotless")

    dependencies {
        "errorprone"(catalog.findLibrary("errorprone-core").get())
        "errorprone"(catalog.findLibrary("nullaway").get())
    }

    tasks.withType<JavaCompile>().configureEach {
        options.errorprone {
            // The generated sources are SDK 10's byte-exact output: their style is the emitter's, never a tool's.
            excludedPaths.set(".*/src/generated/.*")
            // The seam's declarations throw until rows 4.1 to 5.3 fill them (D34): a stub is not a method to forbid calling.
            disable("DoNotCallSuggester")
            error("NullAway")
            option("NullAway:OnlyNullMarked", "true")
            option("NullAway:JSpecifyMode", "true")
        }
    }

    tasks.withType<Javadoc>().configureEach {
        (options as StandardJavadocDocletOptions).apply {
            addBooleanOption("Xdoclint:all,-missing", true)
            addBooleanOption("Werror", true)
        }
    }

    // japicmp (D32): the API of this build against the fixed baseline release, `wt15.apiBaseline`, empty at 1.0.0.
    val apiBaseline = providers.gradleProperty("wt15.apiBaseline").orElse("").get().trim()
    if (apiBaseline.isEmpty()) {
        val noBaseline = tasks.register("japicmp") {
            group = "verification"
            description = "japicmp has no baseline release to compare with."
            doLast { println("japicmp: no baseline") }
        }
        tasks.named("check") { dependsOn(noBaseline) }
    } else {
        apply(plugin = "me.champeau.gradle.japicmp")
        val baseline = configurations.create("japicmpBaseline") {
            isTransitive = false
        }
        dependencies {
            baseline("${project.group}:${project.name}:$apiBaseline")
        }
        val compare = tasks.register<me.champeau.gradle.japicmp.JapicmpTask>("japicmp") {
            group = "verification"
            description = "Fails on an incompatible change against release $apiBaseline."
            oldClasspath.from(baseline)
            newClasspath.from(tasks.named("jar"))
            onlyBinaryIncompatibleModified.set(true)
            failOnModification.set(true)
            ignoreMissingClasses.set(true)
            txtOutputFile.set(layout.buildDirectory.file("reports/japicmp.txt"))
        }
        tasks.named("check") { dependsOn(compare) }
    }

    configure<SpotlessExtension> {
        java {
            target("src/main/java/**/*.java", "src/test/java/**/*.java")
            googleJavaFormat(catalog.findVersion("google-java-format").get().requiredVersion).aosp()
        }
    }
}
