package com.watchtower15.internal;

import com.watchtower15.errors.ConfigurationException;
import com.watchtower15.internal.json.OpenEnum;
import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import org.jspecify.annotations.Nullable;

/**
 * A query string by PHP's rule: keys sorted, unset and null left out, a list as <code>name[]=v
 * </code>, a boolean as 1 or 0, an instant as epoch milliseconds, everything percent-encoded as
 * <code>rawurlencode</code> does.
 */
public final class Query implements QueryWriter {
    private final Map<String, Object> pairs = new TreeMap<>();

    /** An empty query. */
    public Query() {}

    @Override
    public void put(String name, @Nullable Object value) {
        if (value == null) {
            pairs.remove(name);
        } else {
            pairs.put(name, value);
        }
    }

    /** Whether nothing was put. */
    public boolean isEmpty() {
        return pairs.isEmpty();
    }

    /** The query string, without the leading question mark. */
    @Override
    public String toString() {
        List<String> parts = new ArrayList<>();
        for (Map.Entry<String, Object> pair : pairs.entrySet()) {
            String key = encode(pair.getKey());
            Object value = pair.getValue();
            if (value instanceof Iterable<?> list) {
                for (Object item : list) {
                    if (item != null) {
                        parts.add(key + "[]=" + scalar(pair.getKey(), item));
                    }
                }
            } else {
                parts.add(key + "=" + scalar(pair.getKey(), value));
            }
        }
        return String.join("&", parts);
    }

    private static String scalar(String name, Object value) {
        if (value instanceof Boolean b) {
            return b ? "1" : "0";
        }
        if (value instanceof Instant i) {
            return Long.toString(i.toEpochMilli());
        }
        if (value instanceof OpenEnum e) {
            return encode(e.value());
        }
        if (value instanceof String s) {
            return encode(s);
        }
        if (value instanceof Double || value instanceof Float) {
            double d = ((Number) value).doubleValue();
            if (Double.isNaN(d) || Double.isInfinite(d)) {
                throw new ConfigurationException("the parameter " + name + " is not a number");
            }
            return BigDecimal.valueOf(d).stripTrailingZeros().toPlainString();
        }
        if (value instanceof Number n) {
            return n.toString();
        }
        throw new ConfigurationException(
                "the parameter "
                        + name
                        + " must be a string, a number, a boolean, an instant, an enum or a list of them");
    }

    /** RFC 3986 as <code>rawurlencode</code>: every byte outside <code>A-Za-z0-9-_.~</code>. */
    public static String encode(String text) {
        StringBuilder out = new StringBuilder();
        for (byte b : text.getBytes(StandardCharsets.UTF_8)) {
            int c = b & 0xff;
            if ((c >= 'A' && c <= 'Z')
                    || (c >= 'a' && c <= 'z')
                    || (c >= '0' && c <= '9')
                    || c == '-'
                    || c == '_'
                    || c == '.'
                    || c == '~') {
                out.append((char) c);
            } else {
                out.append('%').append("0123456789ABCDEF".charAt(c >> 4));
                out.append("0123456789ABCDEF".charAt(c & 15));
            }
        }
        return out.toString();
    }
}
