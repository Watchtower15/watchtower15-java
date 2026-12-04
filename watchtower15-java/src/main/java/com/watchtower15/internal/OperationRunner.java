package com.watchtower15.internal;

import com.watchtower15.RawResponse;
import com.watchtower15.RequestOptions;
import com.watchtower15.api.AsyncPage;
import com.watchtower15.api.Page;
import com.watchtower15.internal.json.Codec;
import java.util.concurrent.CompletableFuture;
import org.jspecify.annotations.Nullable;

/** Runs the operations the generated services name: the one seam to the transport. */
public final class OperationRunner {
    private final ClientConfig config;

    /** A runner over a client's configuration. */
    public OperationRunner(ClientConfig config) {
        this.config = config;
    }

    /** The configuration the runner works under. */
    public ClientConfig config() {
        return config;
    }

    /** The scan waiter of this client. */
    public ScanWaiter scanWaiter() {
        throw new UnsupportedOperationException();
    }

    /** Runs a call that answers with data. */
    public <T> T send(
            OperationSpec spec,
            String[] path,
            @Nullable OperationParams params,
            Codec<T> codec,
            @Nullable RequestOptions options) {
        throw new UnsupportedOperationException();
    }

    /** Runs a paged call. */
    public <T> Page<T> page(
            OperationSpec spec,
            String[] path,
            @Nullable OperationParams params,
            Codec<T> item,
            @Nullable RequestOptions options) {
        throw new UnsupportedOperationException();
    }

    /** Runs a call that answers with no content. */
    public void sendEmpty(
            OperationSpec spec,
            String[] path,
            @Nullable OperationParams params,
            @Nullable RequestOptions options) {
        throw new UnsupportedOperationException();
    }

    /** As send, with the status, headers and request id. */
    public <T> RawResponse<T> sendRaw(
            OperationSpec spec,
            String[] path,
            @Nullable OperationParams params,
            Codec<T> codec,
            @Nullable RequestOptions options) {
        throw new UnsupportedOperationException();
    }

    /** As page, with the status, headers and request id. */
    public <T> RawResponse<Page<T>> pageRaw(
            OperationSpec spec,
            String[] path,
            @Nullable OperationParams params,
            Codec<T> item,
            @Nullable RequestOptions options) {
        throw new UnsupportedOperationException();
    }

    /** As sendEmpty, with the status, headers and request id. */
    public RawResponse<Void> sendEmptyRaw(
            OperationSpec spec,
            String[] path,
            @Nullable OperationParams params,
            @Nullable RequestOptions options) {
        throw new UnsupportedOperationException();
    }

    /** As send, on the async surface. */
    public <T> CompletableFuture<T> sendAsync(
            OperationSpec spec,
            String[] path,
            @Nullable OperationParams params,
            Codec<T> codec,
            @Nullable RequestOptions options) {
        throw new UnsupportedOperationException();
    }

    /** As page, on the async surface. */
    public <T> CompletableFuture<AsyncPage<T>> pageAsync(
            OperationSpec spec,
            String[] path,
            @Nullable OperationParams params,
            Codec<T> item,
            @Nullable RequestOptions options) {
        throw new UnsupportedOperationException();
    }

    /** As sendEmpty, on the async surface. */
    public CompletableFuture<Void> sendEmptyAsync(
            OperationSpec spec,
            String[] path,
            @Nullable OperationParams params,
            @Nullable RequestOptions options) {
        throw new UnsupportedOperationException();
    }

    /** As sendRaw, on the async surface. */
    public <T> CompletableFuture<RawResponse<T>> sendRawAsync(
            OperationSpec spec,
            String[] path,
            @Nullable OperationParams params,
            Codec<T> codec,
            @Nullable RequestOptions options) {
        throw new UnsupportedOperationException();
    }

    /** As pageRaw, on the async surface. */
    public <T> CompletableFuture<RawResponse<AsyncPage<T>>> pageRawAsync(
            OperationSpec spec,
            String[] path,
            @Nullable OperationParams params,
            Codec<T> item,
            @Nullable RequestOptions options) {
        throw new UnsupportedOperationException();
    }

    /** As sendEmptyRaw, on the async surface. */
    public CompletableFuture<RawResponse<Void>> sendEmptyRawAsync(
            OperationSpec spec,
            String[] path,
            @Nullable OperationParams params,
            @Nullable RequestOptions options) {
        throw new UnsupportedOperationException();
    }
}
