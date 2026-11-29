package com.example.imageserver.image;

import io.micrometer.core.instrument.Counter;
import io.micrometer.core.instrument.Gauge;
import io.micrometer.core.instrument.MeterRegistry;
import io.micrometer.core.instrument.Timer;
import org.springframework.stereotype.Component;

import java.util.function.Supplier;

/**
 * Custom Micrometer metrics, visible under /actuator/metrics (and /actuator/prometheus):
 * <ul>
 *     <li>{@code images.uploaded} (counter, tag {@code source=single|bulk}): images created</li>
 *     <li>{@code images.deleted} (counter): images deleted</li>
 *     <li>{@code images.count} (gauge): total number of images in the database</li>
 *     <li>{@code images.processing} (timer, tag {@code operation=upload|replace|reprocess|variants}):
 *     time spent analyzing an image and creating its versions</li>
 * </ul>
 * The counters only count committed changes.
 */
@Component
public class ImageMetrics {

    public enum UploadSource { SINGLE, BULK }

    private final MeterRegistry registry;
    private final Counter uploadedSingle;
    private final Counter uploadedBulk;
    private final Counter deleted;

    public ImageMetrics(MeterRegistry registry, ImageRepository images) {
        this.registry = registry;
        this.uploadedSingle = Counter.builder("images.uploaded").tag("source", "single")
                .description("Images uploaded").register(registry);
        this.uploadedBulk = Counter.builder("images.uploaded").tag("source", "bulk")
                .description("Images uploaded").register(registry);
        this.deleted = Counter.builder("images.deleted").description("Images deleted").register(registry);
        // A plain count(*) on the primary key; only evaluated when the metric is read
        Gauge.builder("images.count", images::count).strongReference(true)
                .description("Total number of images").register(registry);
    }

    void uploaded(UploadSource source) {
        (source == UploadSource.BULK ? uploadedBulk : uploadedSingle).increment();
    }

    void deleted() {
        deleted.increment();
    }

    <T> T timeProcessing(String operation, Supplier<T> work) {
        return Timer.builder("images.processing").tag("operation", operation)
                .description("Time to analyze an image and create its versions")
                .register(registry)
                .record(work);
    }
}
