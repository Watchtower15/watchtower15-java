package com.watchtower15.micrometer;

import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import org.jspecify.annotations.Nullable;

/**
 * One meter the registry sends: its name, the key it is sent under, the tags that select series and
 * the statistics. Every selected series of a step is summed into one point per statistic; tag
 * values never leave the application.
 */
public final class MeterSelection {
    private final String name;
    private final @Nullable String key;
    private final Map<String, String> tags;
    private final List<MeterStatistic> statistics;

    private MeterSelection(
            String name,
            @Nullable String key,
            Map<String, String> tags,
            List<MeterStatistic> statistics) {
        this.name = name;
        this.key = key;
        this.tags = Collections.unmodifiableMap(new LinkedHashMap<>(tags));
        this.statistics = List.copyOf(statistics);
    }

    /** A selection of the meter with this name, under a key made from the name. */
    public static MeterSelection named(String name) {
        Objects.requireNonNull(name, "name");
        return new MeterSelection(name, null, Map.of(), List.of());
    }

    /** The same selection under this key. */
    public MeterSelection key(String key) {
        return new MeterSelection(name, key, tags, statistics);
    }

    /** The same selection limited to series that carry this tag with exactly this value. */
    public MeterSelection tag(String tagName, String value) {
        Map<String, String> next = new LinkedHashMap<>(tags);
        next.put(tagName, value);
        return new MeterSelection(name, key, next, statistics);
    }

    /** The same selection with these tags added. */
    public MeterSelection tags(Map<String, String> more) {
        Map<String, String> next = new LinkedHashMap<>(tags);
        next.putAll(more);
        return new MeterSelection(name, key, next, statistics);
    }

    /** The same selection sending these statistics; the default is one a meter type has. */
    public MeterSelection statistics(MeterStatistic... chosen) {
        return new MeterSelection(name, key, tags, List.of(chosen));
    }

    /** The meter's name. */
    public String name() {
        return name;
    }

    /**
     * The key the selection sends under: the given one, else the name with other characters made
     * <code>_</code>.
     */
    public String effectiveKey() {
        if (key != null) {
            return key;
        }
        StringBuilder out = new StringBuilder(name.length());
        for (int i = 0; i < name.length(); i++) {
            char c = name.charAt(i);
            boolean ok =
                    (c >= 'a' && c <= 'z')
                            || (c >= 'A' && c <= 'Z')
                            || (c >= '0' && c <= '9')
                            || c == '.'
                            || c == '_'
                            || c == '-';
            out.append(ok ? c : '_');
        }
        return out.toString();
    }

    /** The tags a series must carry. */
    public Map<String, String> tagFilter() {
        return tags;
    }

    /** The statistics asked for; empty means the type's default. */
    public List<MeterStatistic> requestedStatistics() {
        return new ArrayList<>(statistics);
    }

    @Override
    public boolean equals(@Nullable Object other) {
        if (this == other) {
            return true;
        }
        if (!(other instanceof MeterSelection that)) {
            return false;
        }
        return name.equals(that.name)
                && Objects.equals(key, that.key)
                && tags.equals(that.tags)
                && statistics.equals(that.statistics);
    }

    @Override
    public int hashCode() {
        return Objects.hash(name, key, tags, statistics);
    }

    @Override
    public String toString() {
        return "MeterSelection{name=" + name + ", key=" + effectiveKey() + ", tags=" + tags + "}";
    }
}
