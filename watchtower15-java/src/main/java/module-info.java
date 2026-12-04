import org.jspecify.annotations.NullMarked;

/**
 * The WatchTower15 SDK for Java: the client, the ingest publishers, the metrics aggregator and the
 * log shipper.
 */
@NullMarked
module com.watchtower15 {
    requires java.net.http;
    requires com.fasterxml.jackson.core;
    requires static transitive org.jspecify;

    exports com.watchtower15;
    exports com.watchtower15.errors;
    exports com.watchtower15.http;
    exports com.watchtower15.api;
    exports com.watchtower15.api.services;
    exports com.watchtower15.api.models;
    exports com.watchtower15.api.params;
    exports com.watchtower15.ingest;
    exports com.watchtower15.metrics;
    exports com.watchtower15.logs;
    exports com.watchtower15.testing;

    // The aggregator's frozen-bucket pipe the Micrometer registry sends through (D24, D30): not
    // part of the 1.0.0 surface.
    exports com.watchtower15.internal.pipe to
            com.watchtower15.micrometer;
}
