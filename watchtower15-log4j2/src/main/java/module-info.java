import org.jspecify.annotations.NullMarked;

/** The WatchTower15 Log4j 2 appender. */
@NullMarked
module com.watchtower15.log4j2 {
    requires transitive com.watchtower15;
    requires transitive org.apache.logging.log4j.core;

    exports com.watchtower15.log4j2;

    // log4j-core's plugin builder makes the builder's fields accessible (D30, Review 3 I2): a
    // qualified open adds no exported surface.
    opens com.watchtower15.log4j2 to
            org.apache.logging.log4j.core;
}
