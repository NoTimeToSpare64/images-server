package com.example.imageserver.storage;

import org.springframework.boot.health.contributor.AbstractHealthIndicator;
import org.springframework.boot.health.contributor.Health;
import org.springframework.stereotype.Component;

import java.nio.file.Files;
import java.nio.file.Path;

/**
 * Health component {@code imageStorage} (GET /actuator/health, details for administrators only):
 * DOWN when the storage directory is missing or not writable. Reports the directory, the number of
 * stored files (originals and all versions) and the free disk space.
 */
@Component
public class ImageStorageHealthIndicator extends AbstractHealthIndicator {

    private final ImageStorage storage;

    public ImageStorageHealthIndicator(ImageStorage storage) {
        super("Image storage health check failed");
        this.storage = storage;
    }

    @Override
    protected void doHealthCheck(Health.Builder builder) throws Exception {
        Path root = storage.root();
        builder.withDetail("location", root.toString());
        if (!Files.isDirectory(root)) {
            builder.down().withDetail("error", "Storage directory does not exist");
            return;
        }
        if (!Files.isWritable(root)) {
            builder.down().withDetail("error", "Storage directory is not writable");
            return;
        }
        builder.up()
                .withDetail("files", storage.countFiles())
                .withDetail("freeBytes", Files.getFileStore(root).getUsableSpace());
    }
}
