package com.watchtower15.internal;

import com.watchtower15.internal.json.JsonWriter;

/** What the runner asks of a generated Params: its query pairs and its body. */
public interface OperationParams {
    /** Writes the query pairs that are set. */
    void writeQuery(QueryWriter query);

    /** Whether the operation has a body. */
    boolean hasBody();

    /** Writes the body object. */
    void writeBody(JsonWriter out);

    /** A copy with a new page; only a paged operation that takes <code>page</code> has it. */
    default OperationParams withPage(long page) {
        throw new UnsupportedOperationException();
    }

    /** A copy with a new cursor; only a paged operation that takes <code>cursor</code> has it. */
    default OperationParams withCursor(String cursor) {
        throw new UnsupportedOperationException();
    }
}
