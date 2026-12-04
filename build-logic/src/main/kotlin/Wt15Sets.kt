import org.gradle.api.Project
import org.gradle.api.artifacts.VersionCatalogsExtension

/** The `-Pwt15.set` switch (D33): `lowest` or `newest` (the default). */
object Wt15Sets {
    fun set(project: Project): String {
        val value = project.providers.gradleProperty("wt15.set").orElse("newest").get()
        require(value == "lowest" || value == "newest") { "wt15.set must be lowest or newest, not '$value'" }
        return value
    }

    /** The version of `<name>-<set>` in gradle/libs.versions.toml. */
    fun version(project: Project, name: String): String {
        val catalog = project.extensions.getByType(VersionCatalogsExtension::class.java).named("libs")
        return catalog.findVersion("$name-${set(project)}").get().requiredVersion
    }

    /** `-Pwt15.analysis=full` turns on the analysis (D32): Error Prone, NullAway, doclint, Spotless, japicmp. */
    fun fullAnalysis(project: Project): Boolean =
        project.providers.gradleProperty("wt15.analysis").orElse("").get() == "full"
}
