package com.watchtower15.internal;

import java.nio.charset.StandardCharsets;

/** UTF-8 helpers. */
public final class Utf8 {
    private Utf8() {}

    /** The text cut to at most this many UTF-8 bytes, on a character boundary. */
    public static String cut(String text, int maxBytes) {
        if (text.getBytes(StandardCharsets.UTF_8).length <= maxBytes) {
            return text;
        }
        int bytes = 0;
        int end = 0;
        while (end < text.length()) {
            int cp = text.codePointAt(end);
            int size = cp < 0x80 ? 1 : cp < 0x800 ? 2 : cp < 0x10000 ? 3 : 4;
            if (bytes + size > maxBytes) {
                break;
            }
            bytes += size;
            end += Character.charCount(cp);
        }
        return text.substring(0, end);
    }
}
