package com.watchtower15.internal;

import com.watchtower15.errors.ConfigurationException;
import java.net.URI;
import java.net.URISyntaxException;
import java.util.Locale;
import java.util.Set;

/**
 * Base URLs: <code>https</code>, or <code>http</code> for <code>localhost</code>, <code>127.0.0.1
 * </code> and <code>[::1]</code> only; no user-info, query or fragment; a trailing slash dropped.
 */
public final class Urls {
    private static final Set<String> LOOPBACK = Set.of("localhost", "127.0.0.1", "[::1]", "::1");

    private Urls() {}

    /** The URL of an option, checked and without a trailing slash. */
    public static String base(String value, String option) {
        String url = value.strip();
        URI uri;
        try {
            uri = new URI(url);
        } catch (URISyntaxException e) {
            throw new ConfigurationException(option + " is not a URL");
        }
        String scheme = uri.getScheme();
        String host = uri.getHost();
        if (scheme == null || host == null) {
            throw new ConfigurationException(option + " is not a URL");
        }
        boolean loopback = LOOPBACK.contains(host.toLowerCase(Locale.ROOT));
        if (!scheme.equalsIgnoreCase("https") && !(scheme.equalsIgnoreCase("http") && loopback)) {
            throw new ConfigurationException(
                    option
                            + " must use https (http is accepted for localhost, 127.0.0.1 and [::1] only)");
        }
        if (uri.getUserInfo() != null
                || uri.getRawQuery() != null
                || uri.getRawFragment() != null
                || url.contains("?")
                || url.contains("#")) {
            throw new ConfigurationException(
                    option + " must not carry user-info, a query or a fragment");
        }
        int end = url.length();
        while (end > 0 && url.charAt(end - 1) == '/') {
            end--;
        }
        return url.substring(0, end);
    }
}
