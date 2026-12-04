package com.watchtower15.spring.boot;

import java.util.Locale;

/** Reads <code>watchtower15.logs.level</code> as a framework level name. */
final class Levels {
    private Levels() {}

    /** TRACE to ERROR; WatchTower15's own names map onto them, and any other text is TRACE. */
    static String framework(String level) {
        return switch (level.strip().toLowerCase(Locale.ROOT)) {
            case "debug" -> "DEBUG";
            case "info", "notice" -> "INFO";
            case "warn", "warning" -> "WARN";
            case "error", "critical", "alert", "emergency" -> "ERROR";
            default -> "TRACE";
        };
    }
}
