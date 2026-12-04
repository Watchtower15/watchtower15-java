import org.jspecify.annotations.NullMarked;

/** The WatchTower15 Logback appender. */
@NullMarked
module com.watchtower15.logback {
    requires transitive com.watchtower15;
    requires transitive ch.qos.logback.classic;
    requires transitive ch.qos.logback.core;

    exports com.watchtower15.logback;
}
