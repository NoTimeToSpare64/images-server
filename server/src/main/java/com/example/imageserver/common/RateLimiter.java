package com.example.imageserver.common;

import java.time.Duration;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicInteger;

/**
 * At most {@code max} actions per key (e.g. an IP address) per fixed time window. Kept in memory,
 * so it starts over after a restart; good enough to slow down spam, not a security boundary.
 */
public class RateLimiter {

    /** Bounds the memory used; when exceeded, all windows simply start over. */
    private static final int MAX_TRACKED_KEYS = 10_000;

    private record Window(long number, AtomicInteger count) {
    }

    private final Map<String, Window> windows = new ConcurrentHashMap<>();
    private final int max;
    private final long windowMillis;

    public RateLimiter(int max, Duration window) {
        this.max = max;
        this.windowMillis = window.toMillis();
    }

    /** Counts one action for this key; false when the key is over the limit in the current window. */
    public boolean tryAcquire(String key, long nowMillis) {
        long number = nowMillis / windowMillis;
        if (windows.size() > MAX_TRACKED_KEYS) {
            windows.clear();
        }
        Window window = windows.compute(key, (k, current) ->
                current != null && current.number() == number ? current : new Window(number, new AtomicInteger()));
        return window.count().incrementAndGet() <= max;
    }
}
