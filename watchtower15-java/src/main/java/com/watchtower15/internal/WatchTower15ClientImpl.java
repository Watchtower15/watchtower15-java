package com.watchtower15.internal;

import com.watchtower15.JsonObject;
import com.watchtower15.RequestOptions;
import com.watchtower15.WatchTower15Client;
import com.watchtower15.WatchTower15ClientAsync;
import com.watchtower15.api.models.MeView;
import com.watchtower15.ingest.IngestServices;
import com.watchtower15.ingest.LogsPublisher;
import com.watchtower15.ingest.MetricsPublisher;
import com.watchtower15.internal.generated.GeneratedServices;
import com.watchtower15.internal.generated.GeneratedServicesAsync;
import com.watchtower15.internal.generated.MeViewCodec;
import com.watchtower15.internal.generated.OperationTable;
import java.util.Map;
import java.util.concurrent.CompletableFuture;
import org.jspecify.annotations.Nullable;

/** The client: the generated areas over one runner, and the hand-written <code>me()</code>. */
public class WatchTower15ClientImpl extends GeneratedServices implements WatchTower15Client {
    private final ClientConfig config;
    private final OperationRunner runner;
    private final Async async;
    private final IngestServices ingest;

    /** Builds a client over a checked configuration. */
    public WatchTower15ClientImpl(ClientConfig config) {
        this(config, new OperationRunner(config));
    }

    /** For the fakes, which give their own runner. */
    protected WatchTower15ClientImpl(ClientConfig config, OperationRunner runner) {
        super(runner);
        this.config = config;
        this.runner = runner;
        this.async = new Async(runner);
        this.ingest =
                new IngestServices(
                        new MetricsPublisher(runner.sender()), new LogsPublisher(runner.sender()));
    }

    @Override
    public IngestServices ingest() {
        return ingest;
    }

    @Override
    public MeView me() {
        return runner.send(
                OperationTable.PUBLIC_ME_VIEW, new String[0], null, MeViewCodec.INSTANCE, null);
    }

    @Override
    public JsonObject request(
            String method, String path, Map<String, ?> params, @Nullable RequestOptions options) {
        return runner.request(method, path, params, options);
    }

    @Override
    public WatchTower15ClientAsync async() {
        return async;
    }

    @Override
    public void close() {
        // The transport a client was given stays its giver's; the default transport is made in row
        // 4.2.
    }

    @Override
    public String toString() {
        return "WatchTower15Client{" + config + "}";
    }

    private static final class Async extends GeneratedServicesAsync
            implements WatchTower15ClientAsync {
        private final OperationRunner runner;

        Async(OperationRunner runner) {
            super(runner);
            this.runner = runner;
        }

        @Override
        public CompletableFuture<MeView> me() {
            return runner.sendAsync(
                    OperationTable.PUBLIC_ME_VIEW, new String[0], null, MeViewCodec.INSTANCE, null);
        }

        @Override
        public CompletableFuture<JsonObject> request(
                String method,
                String path,
                Map<String, ?> params,
                @Nullable RequestOptions options) {
            return runner.requestAsync(method, path, params, options);
        }
    }
}
