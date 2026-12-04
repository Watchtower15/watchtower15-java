package com.watchtower15.internal;

import java.util.List;

/** One row of the operation table. */
public final class OperationSpec {
    private final String id;
    private final String method;
    private final String path;
    private final List<String> pathNames;
    private final List<String> queryNames;
    private final List<String> bodyNames;
    private final boolean paged;
    private final String retryPolicy;
    private final List<String> scopes;
    private final int successStatus;
    private final String shape;
    private final String accessor;
    private final String methodName;

    /** Builds a row; the generated table calls it. */
    @SuppressWarnings("checkstyle:ParameterNumber")
    public OperationSpec(
            String id,
            String method,
            String path,
            List<String> pathNames,
            List<String> queryNames,
            List<String> bodyNames,
            boolean paged,
            String retryPolicy,
            List<String> scopes,
            int successStatus,
            String shape,
            String accessor,
            String methodName) {
        this.id = id;
        this.method = method;
        this.path = path;
        this.pathNames = List.copyOf(pathNames);
        this.queryNames = List.copyOf(queryNames);
        this.bodyNames = List.copyOf(bodyNames);
        this.paged = paged;
        this.retryPolicy = retryPolicy;
        this.scopes = List.copyOf(scopes);
        this.successStatus = successStatus;
        this.shape = shape;
        this.accessor = accessor;
        this.methodName = methodName;
    }

    /** The operation id. */
    public String id() {
        return id;
    }

    /** The HTTP method. */
    public String method() {
        return method;
    }

    /** The path template. */
    public String path() {
        return path;
    }

    /** The path parameter names, in path order. */
    public List<String> pathNames() {
        return pathNames;
    }

    /** The query parameter names, sorted. */
    public List<String> queryNames() {
        return queryNames;
    }

    /** The body property names. */
    public List<String> bodyNames() {
        return bodyNames;
    }

    /** Whether the operation pages. */
    public boolean paged() {
        return paged;
    }

    /** The retry policy: read, idempotent_write or connect_only. */
    public String retryPolicy() {
        return retryPolicy;
    }

    /** The scopes the operation needs. */
    public List<String> scopes() {
        return scopes;
    }

    /** The success status. */
    public int successStatus() {
        return successStatus;
    }

    /** The success shape: data, page or empty. */
    public String shape() {
        return shape;
    }

    /** The client accessor of the operation's area. */
    public String accessor() {
        return accessor;
    }

    /** The method name on the service. */
    public String methodName() {
        return methodName;
    }
}
