package com.watchtower15.internal;

import com.watchtower15.http.TransportResponse;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;

/** Logs an operation's <code>Deprecation</code> and <code>Sunset</code> headers once. */
final class DeprecationNotices {
    private final Set<String> seen = ConcurrentHashMap.newKeySet();
    private final System.Logger logger;

    DeprecationNotices(System.Logger logger) {
        this.logger = logger;
    }

    void check(String operation, TransportResponse response) {
        String deprecation = response.header("deprecation").orElse(null);
        String sunset = response.header("sunset").orElse(null);
        if ((deprecation == null && sunset == null) || !seen.add(operation)) {
            return;
        }
        StringBuilder text = new StringBuilder("WatchTower15 operation ").append(operation);
        text.append(" is deprecated");
        if (deprecation != null) {
            text.append(" (Deprecation: ").append(clean(deprecation)).append(')');
        }
        if (sunset != null) {
            text.append(", it sunsets ").append(clean(sunset));
        }
        logger.log(System.Logger.Level.WARNING, text.toString());
    }

    private static String clean(String header) {
        StringBuilder out = new StringBuilder();
        for (int i = 0; i < header.length() && out.length() < 100; i++) {
            char c = header.charAt(i);
            out.append(c < 0x20 || c > 0x7e ? '?' : c);
        }
        return out.toString();
    }
}
