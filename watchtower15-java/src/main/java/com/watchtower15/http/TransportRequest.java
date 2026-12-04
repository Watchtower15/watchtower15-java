package com.watchtower15.http;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.jspecify.annotations.Nullable;

/** One HTTP request, in the SDK's own terms. */
public final class TransportRequest {
    private final String method;
    private final String url;
    private final Map<String, List<String>> headers;
    private final byte @Nullable [] body;

    /** A request; the headers are copied. */
    public TransportRequest(
            String method, String url, Map<String, List<String>> headers, byte @Nullable [] body) {
        this.method = method;
        this.url = url;
        Map<String, List<String>> copy = new LinkedHashMap<>();
        headers.forEach((k, v) -> copy.put(k, new ArrayList<>(v)));
        this.headers = copy;
        this.body = body == null ? null : body.clone();
    }

    /** The HTTP method. */
    public String method() {
        return method;
    }

    /** The absolute URL. */
    public String url() {
        return url;
    }

    /** The headers. */
    public Map<String, List<String>> headers() {
        return headers;
    }

    /** The body, or null when there is none. */
    public byte @Nullable [] body() {
        return body == null ? null : body.clone();
    }

    @Override
    public String toString() {
        return method + " " + url;
    }
}
