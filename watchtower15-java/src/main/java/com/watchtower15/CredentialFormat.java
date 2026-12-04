package com.watchtower15;

import java.nio.charset.StandardCharsets;
import java.util.Optional;
import java.util.zip.CRC32;

/**
 * The shapes of the three credentials, checked locally so a wrong or truncated one never reaches a
 * host.
 */
public final class CredentialFormat {
    private static final String BASE62 =
            "0123456789ABCDEFGHIJKLMNOPQRSTUVWXYZabcdefghijklmnopqrstuvwxyz";
    static final String API_KEY_PREFIX = "wt15ak_";
    static final String METRICS_TOKEN_PREFIX = "wt15ms_";
    static final String LOGS_TOKEN_PREFIX = "wt15ls_";

    /** What a credential is, by its prefix. */
    public enum Kind {
        /** An API key. */
        API_KEY("an API key", "apiKey", "WT15_API_KEY"),
        /** A metric source token. */
        METRICS_TOKEN("a metric source token", "metricsToken", "WT15_METRICS_TOKEN"),
        /** A log source token. */
        LOGS_TOKEN("a log source token", "logsToken", "WT15_LOGS_TOKEN");

        private final String noun;
        private final String option;
        private final String variable;

        Kind(String noun, String option, String variable) {
            this.noun = noun;
            this.option = option;
            this.variable = variable;
        }

        /** The builder option the kind belongs in. */
        public String option() {
            return option;
        }

        /** The environment variable the kind belongs in. */
        public String variable() {
            return variable;
        }

        String noun() {
            return noun;
        }

        /** The kind without its article, for a refusal. */
        public String noun2() {
            return noun.substring(noun.indexOf(' ') + 1);
        }
    }

    private CredentialFormat() {}

    private static String checksum(String body) {
        CRC32 crc = new CRC32();
        crc.update(body.getBytes(StandardCharsets.US_ASCII));
        long number = crc.getValue();
        StringBuilder out = new StringBuilder();
        while (number > 0) {
            out.insert(0, BASE62.charAt((int) (number % 62)));
            number /= 62;
        }
        while (out.length() < 6) {
            out.insert(0, '0');
        }
        return out.toString();
    }

    private static boolean isHex64(String value, int from, int to) {
        if (to - from != 64) {
            return false;
        }
        for (int i = from; i < to; i++) {
            char c = value.charAt(i);
            if (!((c >= '0' && c <= '9') || (c >= 'a' && c <= 'f'))) {
                return false;
            }
        }
        return true;
    }

    /**
     * Whether the value is an API key: <code>wt15ak_</code>, 64 lower-case hex characters and a
     * base62 checksum of them.
     */
    public static boolean isApiKey(String value) {
        return value.length() == 77
                && value.startsWith(API_KEY_PREFIX)
                && isHex64(value, 7, 71)
                && checksum(value.substring(7, 71)).equals(value.substring(71));
    }

    /**
     * Whether the value is a metric source token: <code>wt15ms_</code> and 64 lower-case hex
     * characters.
     */
    public static boolean isMetricsToken(String value) {
        return value.length() == 71
                && value.startsWith(METRICS_TOKEN_PREFIX)
                && isHex64(value, 7, 71);
    }

    /**
     * Whether the value is a log source token: <code>wt15ls_</code> and 64 lower-case hex
     * characters.
     */
    public static boolean isLogsToken(String value) {
        return value.length() == 71 && value.startsWith(LOGS_TOKEN_PREFIX) && isHex64(value, 7, 71);
    }

    /** What the value is by its prefix, or empty when the prefix is none of the three. */
    public static Optional<Kind> kindOf(String value) {
        if (value.startsWith(API_KEY_PREFIX)) {
            return Optional.of(Kind.API_KEY);
        }
        if (value.startsWith(METRICS_TOKEN_PREFIX)) {
            return Optional.of(Kind.METRICS_TOKEN);
        }
        if (value.startsWith(LOGS_TOKEN_PREFIX)) {
            return Optional.of(Kind.LOGS_TOKEN);
        }
        return Optional.empty();
    }

    /**
     * A masked form: the prefix, an ellipsis and four characters (an API key's are the four before
     * its checksum); a value with no known prefix shows nothing of itself.
     */
    public static String mask(String value) {
        Optional<Kind> kind = kindOf(value);
        if (kind.isEmpty()) {
            return "…";
        }
        if (kind.get() == Kind.API_KEY) {
            return API_KEY_PREFIX
                    + "…"
                    + (value.length() >= 17
                            ? value.substring(value.length() - 10, value.length() - 6)
                            : "");
        }
        return value.substring(0, 7)
                + "…"
                + (value.length() >= 11 ? value.substring(value.length() - 4) : "");
    }

    /** A sentence naming what a value is, for a value given in the wrong place. */
    public static String describe(String value) {
        Optional<Kind> kind = kindOf(value);
        return kind.map(k -> k.noun() + " (" + mask(value) + ")")
                .orElse("an unrecognised value (…)");
    }
}
