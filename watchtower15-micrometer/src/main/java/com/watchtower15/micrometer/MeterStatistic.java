package com.watchtower15.micrometer;

/**
 * A statistic of a meter that a {@link MeterSelection} asks to be sent, each a key and a charge.
 */
public enum MeterStatistic {
    /** A counter's increase, or a timer's or summary's event count: <code>count</code>. */
    COUNT("count"),
    /** A timer's total time in milliseconds, or a summary's total amount: <code>sum</code>. */
    SUM("sum"),
    /** A timer's or summary's total divided by its count: <code>mean</code>, a level. */
    MEAN("mean"),
    /** The largest value of the step: <code>max</code>, a level. */
    MAX("max"),
    /** A long task timer's running tasks: <code>active</code>, a level. */
    ACTIVE("active"),
    /** A long task timer's total running time in milliseconds: <code>duration</code>. */
    DURATION("duration");

    private final String suffix;

    MeterStatistic(String suffix) {
        this.suffix = suffix;
    }

    /** The suffix the statistic adds to the selection's key. */
    public String suffix() {
        return suffix;
    }
}
