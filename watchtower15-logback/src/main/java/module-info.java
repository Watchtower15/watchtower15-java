import org.jspecify.annotations.NullMarked;

/** The WatchTower15 Logback appender. */
@NullMarked
module com.watchtower15.logback {
    requires com.watchtower15;
    requires ch.qos.logback.classic;

    exports com.watchtower15.logback;
}
