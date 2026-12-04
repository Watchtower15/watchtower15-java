package com.watchtower15.internal.logs;

import java.util.function.Consumer;
import org.jspecify.annotations.Nullable;

/** Where the pipe's reports go: <code>System.Logger</code> at WARNING, or a test's sink. */
public final class LogReports {
    private static final System.Logger LOG = System.getLogger("com.watchtower15.logs");
    private static volatile @Nullable Consumer<String> sink;

    private LogReports() {}

    /** Replaces the sink; null restores the logger. */
    public static void use(@Nullable Consumer<String> replacement) {
        sink = replacement;
    }

    /** Makes one report. */
    public static void warn(String message) {
        Consumer<String> s = sink;
        if (s != null) {
            s.accept(message);
        } else {
            LOG.log(System.Logger.Level.WARNING, message);
        }
    }
}
