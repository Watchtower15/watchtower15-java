package com.watchtower15;

import com.watchtower15.api.WatchTower15ServicesAsync;
import com.watchtower15.api.models.MeView;
import java.util.Map;
import java.util.concurrent.CompletableFuture;
import org.jspecify.annotations.Nullable;

/** The async twin of the client: every call answers with a future. */
public interface WatchTower15ClientAsync extends WatchTower15ServicesAsync {
    /** The calls of the signed-in key's own identity. */
    default CompletableFuture<MeView> me() {
        return me(null);
    }

    /** As above, with the call's own options. */
    CompletableFuture<MeView> me(@Nullable RequestOptions options);

    /** As above, with the status, headers and request id. */
    CompletableFuture<RawResponse<MeView>> meWithRawResponse(@Nullable RequestOptions options);

    /** As <code>request</code>, with the status, headers and request id. */
    CompletableFuture<RawResponse<JsonObject>> requestWithRawResponse(
            String method, String path, Map<String, ?> params, @Nullable RequestOptions options);

    /** As the sync client's <code>request</code>: the envelope, in a future. */
    CompletableFuture<JsonObject> request(
            String method, String path, Map<String, ?> params, @Nullable RequestOptions options);

    /** As above, with no params and no options. */
    default CompletableFuture<JsonObject> request(String method, String path) {
        return request(method, path, Map.of(), null);
    }

    /** As above, with no options. */
    default CompletableFuture<JsonObject> request(
            String method, String path, Map<String, ?> params) {
        return request(method, path, params, null);
    }
}
