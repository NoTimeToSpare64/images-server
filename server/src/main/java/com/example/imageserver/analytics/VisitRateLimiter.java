package com.example.imageserver.analytics;

import org.springframework.stereotype.Component;

import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicInteger;

/** At most app.analytics.max-events-per-minute recorded visits per IP address (fixed one-minute window). */
@Component
class VisitRateLimiter {

    /** Bounds the memory used; when exceeded, all windows simply start over. */
    private static final int MAX_TRACKED_ADDRESSES = 10_000;

    private record Window(long minute, AtomicInteger count) {
    }

    private final Map<String, Window> windows = new ConcurrentHashMap<>();
    private final AnalyticsProperties properties;

    VisitRateLimiter(AnalyticsProperties properties) {
        this.properties = properties;
    }

    boolean tryAcquire(String ip, long nowMillis) {
        long minute = nowMillis / 60_000;
        if (windows.size() > MAX_TRACKED_ADDRESSES) {
            windows.clear();
        }
        Window window = windows.compute(ip, (key, current) ->
                current != null && current.minute() == minute ? current : new Window(minute, new AtomicInteger()));
        return window.count().incrementAndGet() <= properties.maxEventsPerMinute();
    }
}
