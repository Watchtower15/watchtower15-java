import org.gradle.api.provider.ListProperty
import org.gradle.api.provider.Property

/** What a module tells the convention plugins (D30, D32). */
abstract class Wt15Extension {
    /** Lint keys turned off for this module's javac, beside the others kept: `module` for the core (D30), `processing` for a processor module (D32). */
    abstract val lintOff: ListProperty<String>

    /** Extra javac options of the module, such as the Log4j plugin processor's. */
    abstract val extraCompilerArgs: ListProperty<String>

    /** Whether the module has a `module-info.java` (so Javadoc and javac run on the module path). */
    abstract val modular: Property<Boolean>
}
