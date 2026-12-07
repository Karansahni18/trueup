package com.karan.trueup.auth.support;

import org.springframework.stereotype.Component;

import java.time.Clock;
import java.time.Duration;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Counts how often something happened in a fixed window of time, in memory.
 * Good for one server. With several servers each keeps its own count, so the durable limits
 * (account lock-out, codes per hour) live in the database and do not depend on this class.
 */
@Component
public class RateLimiter {

    private static final int CLEANUP_THRESHOLD = 20_000;

    private record Window(long startedAtMillis, long lengthMillis, int count) {

        boolean isOver(long now) {
            return now - startedAtMillis >= lengthMillis;
        }
    }

    private final ConcurrentHashMap<String, Window> windows = new ConcurrentHashMap<>();
    private final Clock clock;

    public RateLimiter(Clock clock) {
        this.clock = clock;
    }

    /** Counts one more. Returns false if that goes over the limit. */
    public boolean tryAcquire(String key, int limit, Duration window) {
        return record(key, window) <= limit;
    }

    /** Counts one more and throws if that goes over the limit. */
    public void check(String key, int limit, Duration window) {
        if (!tryAcquire(key, limit, window)) {
            throw new TooManyRequestsException(secondsLeft(key));
        }
    }

    /** Counts one more and returns the new total for the current window. */
    public int record(String key, Duration window) {
        long now = clock.millis();
        if (windows.size() > CLEANUP_THRESHOLD) {
            windows.values().removeIf(w -> w.isOver(now));
        }
        return windows.compute(key, (k, current) -> current == null || current.isOver(now)
                ? new Window(now, window.toMillis(), 1)
                : new Window(current.startedAtMillis(), current.lengthMillis(), current.count() + 1)).count();
    }

    /** True if the limit has already been reached, without counting anything. */
    public boolean isBlocked(String key, int limit) {
        Window window = windows.get(key);
        return window != null && !window.isOver(clock.millis()) && window.count() >= limit;
    }

    public long secondsLeft(String key) {
        Window window = windows.get(key);
        if (window == null) {
            return 1;
        }
        long left = window.startedAtMillis() + window.lengthMillis() - clock.millis();
        return Math.max(1, (left + 999) / 1000);
    }

    public void reset(String key) {
        windows.remove(key);
    }
}
