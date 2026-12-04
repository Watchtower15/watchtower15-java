package com.watchtower15.testing;

import com.watchtower15.SdkClock;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.locks.ReentrantLock;

/**
 * A clock a test moves: every wait is recorded and moves the time by its length without sleeping.
 */
public final class FakeClock implements SdkClock {
    private final ReentrantLock lock = new ReentrantLock();
    private Instant now;
    private long nanos;
    private final List<Duration> waits = new ArrayList<>();

    /** A clock at the given instant. */
    public FakeClock(Instant start) {
        this.now = start;
    }

    /** A clock at 2026-01-01T00:00:00Z. */
    public FakeClock() {
        this(Instant.parse("2026-01-01T00:00:00Z"));
    }

    @Override
    public Instant now() {
        lock.lock();
        try {
            return now;
        } finally {
            lock.unlock();
        }
    }

    @Override
    public long nanoTime() {
        lock.lock();
        try {
            return nanos;
        } finally {
            lock.unlock();
        }
    }

    @Override
    public void sleep(Duration duration) {
        record(duration);
    }

    @Override
    public CompletableFuture<Void> delay(Duration duration) {
        record(duration);
        return CompletableFuture.completedFuture(null);
    }

    /** Moves the time without recording a wait. */
    public void advance(Duration duration) {
        lock.lock();
        try {
            now = now.plus(duration);
            nanos += duration.toNanos();
        } finally {
            lock.unlock();
        }
    }

    /** The waits recorded, in order. */
    public List<Duration> waits() {
        lock.lock();
        try {
            return Collections.unmodifiableList(new ArrayList<>(waits));
        } finally {
            lock.unlock();
        }
    }

    private void record(Duration duration) {
        lock.lock();
        try {
            waits.add(duration);
        } finally {
            lock.unlock();
        }
        advance(duration);
    }
}
